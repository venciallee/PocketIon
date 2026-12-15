import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif
#if canImport(WebKit)
import WebKit
#endif

// MARK: - Rendered SVG Cache & Bundled Offline Mermaid.js Runtime

internal struct CachedMermaidDiagram: Sendable {
    let svg: String
    let naturalWidth: Double
    let naturalHeight: Double
    let containerHeight: CGFloat
    let canScrollX: Bool
}

/// Bounded `@MainActor` LRU cache of Mermaid-rendered SVGs keyed by `(source, isDarkMode)`.
/// Eliminates redundant Mermaid JS layouts when scrolling chat history or opening fullscreen.
@MainActor
internal enum RenderedMermaidSVGCache {
    private static var storage: [String: CachedMermaidDiagram] = [:]
    private static var order: [String] = []
    private static let maxEntries = 64

    static func cacheKey(source: String, isDarkMode: Bool) -> String {
        "\(isDarkMode ? "D" : "L")|\(source.count)|\(source.hashValue)"
    }

    static func entry(for source: String, isDarkMode: Bool) -> CachedMermaidDiagram? {
        storage[cacheKey(source: source, isDarkMode: isDarkMode)]
    }

    static func store(_ entry: CachedMermaidDiagram, for source: String, isDarkMode: Bool) {
        let key = cacheKey(source: source, isDarkMode: isDarkMode)
        if storage[key] == nil {
            order.append(key)
            if order.count > maxEntries, let evicted = order.first {
                order.removeFirst()
                storage.removeValue(forKey: evicted)
            }
        }
        storage[key] = entry
    }
}

#if canImport(WebKit) && canImport(UIKit)
/// Asynchronously loads bundled `mermaid.min.js` off the main thread once per app session so
/// Frame 0 startup and scroll rendering never block on disk I/O.
@MainActor
private enum MermaidRuntimeLoader {
    private static var cachedSource: String?
    private static var didAttemptLoad = false
    private static var inFlightTask: Task<String?, Never>?

    static func loadedSourceIfReady() -> String? {
        cachedSource
    }

    static func loadSource() async -> String? {
        if let cachedSource { return cachedSource }
        if didAttemptLoad { return nil }
        if let inFlightTask { return await inFlightTask.value }

        let task = Task.detached(priority: .userInitiated) { () -> String? in
            guard let url = Bundle.main.url(forResource: "mermaid.min", withExtension: "js") else {
                return nil
            }
            return try? String(contentsOf: url, encoding: .utf8)
        }
        inFlightTask = task
        let result = await task.value
        cachedSource = result
        didAttemptLoad = true
        inFlightTask = nil
        return result
    }
}

/// Weak forwarding proxy for `"mermaidBridge"` so pooled `WKWebView` instances never retain
/// transient SwiftUI coordinators.
@MainActor
private final class WeakMermaidScriptMessageHandler: NSObject, WKScriptMessageHandler {
    weak var target: (any WKScriptMessageHandler)?

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(userContentController, didReceive: message)
    }
}

/// Dedicated warm `WKWebView` pool for offline Mermaid diagrams.
/// Injects bundled `mermaid.min.js` once per pooled WebView via `WKUserScript(.atDocumentStart)`
/// so each diagram only loads a tiny ~4 KB HTML payload with zero `file://` CORS friction.
@MainActor
private final class MermaidWKWebViewPool {
    static let shared = MermaidWKWebViewPool()

    private struct PooledEntry {
        let webView: WKWebView
        let messageProxy: WeakMermaidScriptMessageHandler
        let hasRuntimeScript: Bool
    }

    private let sharedDataStore: WKWebsiteDataStore = .nonPersistent()
    private var idlePool: [PooledEntry] = []
    private var activeProxies: [ObjectIdentifier: WeakMermaidScriptMessageHandler] = [:]
    private let maxIdle = 3
    private var memoryWarningObserver: NSObjectProtocol?

    private init() {
        memoryWarningObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.drainIdlePool()
            }
        }
    }

    func acquire(
        runtimeScriptSource: String?,
        coordinator: MermaidInteractiveWebView.Coordinator
    ) -> (webView: WKWebView, hasRuntimeScript: Bool) {
        let entry: PooledEntry
        if let idx = idlePool.lastIndex(where: { runtimeScriptSource == nil || $0.hasRuntimeScript }) {
            entry = idlePool.remove(at: idx)
        } else {
            entry = makeEntry(runtimeScriptSource: runtimeScriptSource)
        }
        entry.messageProxy.target = coordinator
        activeProxies[ObjectIdentifier(entry.webView)] = entry.messageProxy
        entry.webView.navigationDelegate = coordinator
        return (entry.webView, entry.hasRuntimeScript)
    }

    func release(_ webView: WKWebView, hadRuntimeScript: Bool) {
        let id = ObjectIdentifier(webView)
        let proxy = activeProxies.removeValue(forKey: id)
        proxy?.target = nil
        webView.stopLoading()
        webView.navigationDelegate = nil

        if let proxy, idlePool.count < maxIdle {
            webView.loadHTMLString("", baseURL: nil)
            idlePool.append(
                PooledEntry(
                    webView: webView,
                    messageProxy: proxy,
                    hasRuntimeScript: hadRuntimeScript
                )
            )
            return
        }
        webView.configuration.userContentController.removeScriptMessageHandler(forName: "mermaidBridge")
    }

    func drainIdlePool() {
        for entry in idlePool {
            entry.messageProxy.target = nil
            entry.webView.stopLoading()
            entry.webView.configuration.userContentController.removeScriptMessageHandler(forName: "mermaidBridge")
        }
        idlePool.removeAll()
    }

    private func makeEntry(runtimeScriptSource: String?) -> PooledEntry {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = sharedDataStore
        let proxy = WeakMermaidScriptMessageHandler()
        config.userContentController.add(proxy, name: "mermaidBridge")
        if let runtimeScriptSource {
            let userScript = WKUserScript(
                source: runtimeScriptSource,
                injectionTime: .atDocumentStart,
                forMainFrameOnly: true
            )
            config.userContentController.addUserScript(userScript)
        }
        let webView = WKWebView(frame: .zero, configuration: config)
        return PooledEntry(webView: webView, messageProxy: proxy, hasRuntimeScript: runtimeScriptSource != nil)
    }
}

internal enum MermaidZoomAction: Equatable {
    case zoomIn
    case zoomOut
    case fit
    case reset100
}

internal struct MermaidZoomCommand: Equatable {
    let id: UUID
    let action: MermaidZoomAction

    init(_ action: MermaidZoomAction) {
        self.id = UUID()
        self.action = action
    }
}

/// Interactive offline Mermaid `WKWebView` supporting Option A inline readable horizontal pan
/// and fullscreen pinch/zoom + programmatic zoom controls.
internal struct MermaidInteractiveWebView: UIViewRepresentable {
    fileprivate struct ContentSignature: Equatable {
        let source: String
        let isDarkMode: Bool
        let mode: MermaidRenderMode
    }

    let source: String
    let isDarkMode: Bool
    let mode: MermaidRenderMode
    let cachedDiagram: CachedMermaidDiagram?
    let runtimeScriptSource: String?
    var zoomCommand: MermaidZoomCommand? = nil
    var onReady: @MainActor (CachedMermaidDiagram) -> Void
    var onScrollEdgeChange: @MainActor (Bool, Bool) -> Void
    var onZoomChange: @MainActor (Double) -> Void = { _ in }
    var onRequestFullscreen: @MainActor () -> Void = {}
    var onError: @MainActor (String) -> Void

    private var canvasUIColor: UIColor {
        isDarkMode
            ? UIColor(red: 0x0D / 255.0, green: 0x0E / 255.0, blue: 0x12 / 255.0, alpha: 1)
            : UIColor(red: 0xFB / 255.0, green: 0xFC / 255.0, blue: 0xFE / 255.0, alpha: 1)
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(
            hadRuntimeScript: runtimeScriptSource != nil,
            onReady: onReady,
            onScrollEdgeChange: onScrollEdgeChange,
            onZoomChange: onZoomChange,
            onRequestFullscreen: onRequestFullscreen,
            onError: onError
        )
    }

    func makeUIView(context: Context) -> WKWebView {
        let acquired = MermaidWKWebViewPool.shared.acquire(
            runtimeScriptSource: runtimeScriptSource,
            coordinator: context.coordinator
        )
        context.coordinator.hadRuntimeScript = acquired.hasRuntimeScript
        configureScrollBehavior(acquired.webView)
        loadIfNeeded(into: acquired.webView, coordinator: context.coordinator)
        return acquired.webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        context.coordinator.onReady = onReady
        context.coordinator.onScrollEdgeChange = onScrollEdgeChange
        context.coordinator.onZoomChange = onZoomChange
        context.coordinator.onRequestFullscreen = onRequestFullscreen
        context.coordinator.onError = onError
        configureScrollBehavior(uiView)
        loadIfNeeded(into: uiView, coordinator: context.coordinator)

        if let command = zoomCommand, context.coordinator.lastZoomCommandID != command.id {
            context.coordinator.lastZoomCommandID = command.id
            let js: String
            switch command.action {
            case .zoomIn: js = "window.__agyMermaidZoom && window.__agyMermaidZoom.step(0.25);"
            case .zoomOut: js = "window.__agyMermaidZoom && window.__agyMermaidZoom.step(-0.20);"
            case .fit: js = "window.__agyMermaidZoom && window.__agyMermaidZoom.fit();"
            case .reset100: js = "window.__agyMermaidZoom && window.__agyMermaidZoom.reset100();"
            }
            uiView.evaluateJavaScript(js, completionHandler: nil)
        }
    }

    static func dismantleUIView(_ uiView: WKWebView, coordinator: Coordinator) {
        coordinator.lastLoadedSignature = nil
        MermaidWKWebViewPool.shared.release(uiView, hadRuntimeScript: coordinator.hadRuntimeScript)
    }

    private func configureScrollBehavior(_ webView: WKWebView) {
        webView.isOpaque = true
        webView.backgroundColor = canvasUIColor
        webView.scrollView.backgroundColor = canvasUIColor
        if mode == .fullscreenInteractive {
            webView.scrollView.isScrollEnabled = true
            webView.scrollView.bounces = true
            webView.scrollView.alwaysBounceHorizontal = true
            webView.scrollView.alwaysBounceVertical = true
            webView.scrollView.showsHorizontalScrollIndicator = true
            webView.scrollView.showsVerticalScrollIndicator = true
            // Disable native scrollView pinch so the unified crisp-vector pinch + toolbar zoom never double-scales.
            webView.scrollView.pinchGestureRecognizer?.isEnabled = false
        } else {
            // Option A inline card: smooth horizontal pan while vertical drags pass through to chat scroll.
            webView.scrollView.isScrollEnabled = true
            webView.scrollView.bounces = true
            webView.scrollView.alwaysBounceHorizontal = false
            webView.scrollView.alwaysBounceVertical = false
            webView.scrollView.showsVerticalScrollIndicator = false
            webView.scrollView.showsHorizontalScrollIndicator = true
            webView.scrollView.pinchGestureRecognizer?.isEnabled = false
        }
    }

    private func loadIfNeeded(into webView: WKWebView, coordinator: Coordinator) {
        let signature = ContentSignature(
            source: source,
            isDarkMode: isDarkMode,
            mode: mode
        )
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.lastLoadedSignature = signature
        let html = MermaidDocumentBuilder.buildHtmlDocument(
            source: source,
            isDarkMode: isDarkMode,
            mode: mode,
            cachedSvg: cachedDiagram?.svg,
            cachedNaturalWidth: cachedDiagram?.naturalWidth ?? 0,
            cachedNaturalHeight: cachedDiagram?.naturalHeight ?? 0
        )
        webView.loadHTMLString(html, baseURL: nil)
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        var hadRuntimeScript: Bool
        var onReady: @MainActor (CachedMermaidDiagram) -> Void
        var onScrollEdgeChange: @MainActor (Bool, Bool) -> Void
        var onZoomChange: @MainActor (Double) -> Void
        var onRequestFullscreen: @MainActor () -> Void
        var onError: @MainActor (String) -> Void
        fileprivate var lastLoadedSignature: ContentSignature?
        fileprivate var lastZoomCommandID: UUID?

        init(
            hadRuntimeScript: Bool,
            onReady: @escaping @MainActor (CachedMermaidDiagram) -> Void,
            onScrollEdgeChange: @escaping @MainActor (Bool, Bool) -> Void,
            onZoomChange: @escaping @MainActor (Double) -> Void,
            onRequestFullscreen: @escaping @MainActor () -> Void,
            onError: @escaping @MainActor (String) -> Void
        ) {
            self.hadRuntimeScript = hadRuntimeScript
            self.onReady = onReady
            self.onScrollEdgeChange = onScrollEdgeChange
            self.onZoomChange = onZoomChange
            self.onRequestFullscreen = onRequestFullscreen
            self.onError = onError
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "mermaidBridge",
                  let dict = message.body as? [String: Any],
                  let type = dict["type"] as? String else {
                return
            }

            switch type {
            case "ready":
                let natW = (dict["naturalWidth"] as? NSNumber)?.doubleValue ?? 0
                let natH = (dict["naturalHeight"] as? NSNumber)?.doubleValue ?? 0
                let containerH = CGFloat((dict["containerHeight"] as? NSNumber)?.doubleValue ?? 220)
                let canScrollX = (dict["canScrollX"] as? Bool) ?? false
                let atRightEdge = (dict["atRightEdge"] as? Bool) ?? !canScrollX
                let svg = (dict["svg"] as? String) ?? ""
                if let zoom = (dict["zoom"] as? NSNumber)?.doubleValue {
                    onZoomChange(zoom)
                }
                let entry = CachedMermaidDiagram(
                    svg: svg,
                    naturalWidth: natW,
                    naturalHeight: natH,
                    containerHeight: min(384, max(148, ceil(containerH))),
                    canScrollX: canScrollX
                )
                onReady(entry)
                onScrollEdgeChange(canScrollX, atRightEdge)

            case "scroll":
                let canScrollX = (dict["canScrollX"] as? Bool) ?? false
                let atRightEdge = (dict["atRightEdge"] as? Bool) ?? !canScrollX
                onScrollEdgeChange(canScrollX, atRightEdge)

            case "zoom":
                if let zoom = (dict["zoom"] as? NSNumber)?.doubleValue {
                    onZoomChange(zoom)
                }

            case "requestFullscreen":
                onRequestFullscreen()

            case "error":
                let msg = (dict["message"] as? String) ?? "Mermaid render failed"
                onError(msg)

            default:
                break
            }
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            // Strict offline sandbox: only allow the initial `about:blank` / HTML load.
            if navigationAction.navigationType == .other,
               let url = navigationAction.request.url,
               url.absoluteString == "about:blank" {
                return .allow
            }
            return .cancel
        }
    }
}
#endif

// MARK: - Auto-Collapsing Floating Fullscreen Pill (`⤢ 全屏缩放` -> `⤢`)

/// Floating bottom-right fullscreen zoom pill that appears expanded for `2.8s` for instant
/// discoverability, then smoothly springs into a compact circular icon capsule so it never
/// obscures diagram nodes.
private struct MermaidExpandMorphPill: View {
    let label: String
    let accessibilityLabel: String
    let resetToken: String
    let onTap: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool = true

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onTap()
        } label: {
            HStack(spacing: isExpanded ? 5 : 0) {
                Image(systemName: "arrow.up.left.and.arrow.down.right")
                    .font(.system(size: 11.5, weight: .semibold))
                if isExpanded {
                    Text(label)
                        .font(.system(size: 11.5, weight: .semibold))
                        .lineLimit(1)
                        .fixedSize()
                        .transition(.opacity.combined(with: .scale(scale: 0.9, anchor: .trailing)))
                }
            }
            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            .padding(.horizontal, isExpanded ? 11 : 0)
            .frame(minWidth: 32, minHeight: 32)
            .frame(width: isExpanded ? nil : 32, height: 32)
            .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier("mermaid-expand-fullscreen-pill")
        .task(id: resetToken) {
            isExpanded = true
            try? await Task.sleep(for: .seconds(2.8))
            guard !Task.isCancelled else { return }
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                isExpanded = false
            }
        }
    }
}

// MARK: - Offline Interactive Mermaid Diagram Card (` ```mermaid `)

internal struct MarkdownMermaidCardView: View {
    let source: String

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @State private var showCode: Bool = false
    @State private var didCopy: Bool = false
    @State private var diagramHeight: CGFloat
    @State private var canScrollHorizontally: Bool = false
    @State private var atRightEdge: Bool = true
    @State private var isRendering: Bool = true
    @State private var renderError: String? = nil
    @State private var runtimeScriptSource: String?
    @State private var cachedDiagram: CachedMermaidDiagram?
    @State private var showFullScreen: Bool = false

    init(source: String) {
        self.source = source
        let key = "mermaid|\(source.count)|\(source.hashValue)"
        self._diagramHeight = State(initialValue: InlineEmbedHeightCache.height(for: key) ?? 220)
        #if canImport(WebKit) && canImport(UIKit)
        self._runtimeScriptSource = State(initialValue: MermaidRuntimeLoader.loadedSourceIfReady())
        #else
        self._runtimeScriptSource = State(initialValue: nil)
        #endif
    }

    private var heightCacheKey: String {
        "mermaid|\(source.count)|\(source.hashValue)"
    }

    private var isDarkMode: Bool {
        colorScheme == .dark
    }

    private var isChinese: Bool {
        lang == .zhHans
    }

    private var metadata: MermaidDiagramMetadata {
        MermaidDocumentBuilder.inspect(source)
    }

    private var canvasBackgroundColor: Color {
        isDarkMode
            ? Color(red: 0x0D / 255.0, green: 0x0E / 255.0, blue: 0x12 / 255.0)
            : Color(red: 0xFB / 255.0, green: 0xFC / 255.0, blue: 0xFE / 255.0)
    }

    var body: some View {
        let activeCached = cachedDiagram ?? RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode)
        let displayingCode = showCode || renderError != nil

        VStack(alignment: .leading, spacing: 0) {
            // Compact Card Header (no duplicate expand button; floating morph pill owns fullscreen)
            HStack(spacing: 8) {
                HStack(spacing: 6) {
                    Image(systemName: "point.3.connected.trianglepath.dotted")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text("mermaid")
                        .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text(metadata.compactBadge(isChinese: isChinese))
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 6.5)
                        .padding(.vertical, 2)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.12))
                        .clipShape(Capsule())
                        .lineLimit(1)
                }
                .layoutPriority(1)

                Spacer(minLength: 4)

                if renderError == nil {
                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(.easeInOut(duration: 0.16)) {
                            showCode.toggle()
                        }
                    } label: {
                        Text(showCode ? lang.t("Diagram", "图表") : lang.t("Code", "源码"))
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkLabel)
                            .padding(.horizontal, 8.5)
                            .padding(.vertical, 4)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }

                Button {
                    AntigravityHaptics.selection()
                    MarkdownClipboardHelper.copyText(source)
                    withAnimation(.easeInOut(duration: 0.15)) { didCopy = true }
                    Task { @MainActor in
                        try? await Task.sleep(for: .seconds(1.6))
                        withAnimation(.easeInOut(duration: 0.15)) { didCopy = false }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 10.5, weight: .semibold))
                        Text(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                            .font(.system(size: 11.5, weight: .semibold))
                    }
                    .foregroundStyle(didCopy ? AntigravityTheme.statusDone : AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 8.5)
                    .padding(.vertical, 4)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(AntigravityTheme.surfaceSubtleBox)

            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            if displayingCode {
                VStack(alignment: .leading, spacing: 0) {
                    if renderError != nil {
                        HStack(spacing: 6) {
                            Image(systemName: "info.circle")
                                .font(.system(size: 11, weight: .semibold))
                            Text(lang.t("Showing Mermaid source (diagram syntax couldn't be rendered)", "已回退为源码展示（当前图表语法暂无法渲染）"))
                                .font(.system(size: 11))
                        }
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, 12)
                        .padding(.top, 8)
                    }
                    ScrollView(.horizontal, showsIndicators: false) {
                        Text(source.isEmpty ? " " : source)
                            .font(.system(size: 12.5, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineSpacing(2.5)
                            .textSelection(.enabled)
                            .padding(12)
                    }
                }
            } else {
                #if canImport(WebKit) && canImport(UIKit)
                ZStack(alignment: .bottomTrailing) {
                    if activeCached != nil || runtimeScriptSource != nil {
                        MermaidInteractiveWebView(
                            source: source,
                            isDarkMode: isDarkMode,
                            mode: .inlineReadablePan,
                            cachedDiagram: activeCached,
                            runtimeScriptSource: runtimeScriptSource,
                            onReady: { rendered in
                                if !rendered.svg.isEmpty {
                                    RenderedMermaidSVGCache.store(rendered, for: source, isDarkMode: isDarkMode)
                                    cachedDiagram = rendered
                                }
                                if abs(diagramHeight - rendered.containerHeight) > 2 {
                                    diagramHeight = rendered.containerHeight
                                }
                                canScrollHorizontally = rendered.canScrollX
                                atRightEdge = !rendered.canScrollX
                                isRendering = false
                                renderError = nil
                            },
                            onScrollEdgeChange: { canScroll, rightEdge in
                                canScrollHorizontally = canScroll
                                atRightEdge = rightEdge
                            },
                            onRequestFullscreen: {
                                showFullScreen = true
                            },
                            onError: { errMsg in
                                renderError = errMsg
                                isRendering = false
                            }
                        )
                        .frame(height: min(384, max(148, diagramHeight)))
                    } else {
                        Color.clear
                            .frame(height: min(384, max(148, diagramHeight)))
                    }

                    // Soft right-edge fade cue when wider diagram extends past the card viewport
                    if canScrollHorizontally && !atRightEdge && !isRendering {
                        HStack(spacing: 0) {
                            Spacer()
                            LinearGradient(
                                colors: [
                                    canvasBackgroundColor.opacity(0),
                                    canvasBackgroundColor.opacity(0.92),
                                ],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                            .frame(width: 34)
                        }
                        .allowsHitTesting(false)
                    }

                    // Lightweight initial loading indicator while Mermaid JS lays out the diagram
                    if isRendering && activeCached == nil {
                        HStack(spacing: 8) {
                            ProgressView()
                                .controlSize(.small)
                                .tint(AntigravityTheme.accentPeriwinkle)
                            Text(lang.t("Rendering diagram…", "正在渲染流程图…"))
                                .font(.system(size: 12, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(canvasBackgroundColor)
                    }

                    // Auto-collapsing floating fullscreen zoom pill (`⤢ 全屏缩放` -> `⤢` after 2.8s)
                    if !isRendering || activeCached != nil {
                        MermaidExpandMorphPill(
                            label: lang.t("Expand", "全屏缩放"),
                            accessibilityLabel: lang.t("Open fullscreen diagram zoom", "打开全屏缩放画布"),
                            resetToken: "\(source.hashValue)-\(isDarkMode)-\(showCode)",
                            onTap: {
                                showFullScreen = true
                            }
                        )
                        .padding(.trailing, 10)
                        .padding(.bottom, 10)
                    }
                }
                .background(canvasBackgroundColor)
                #else
                ScrollView(.horizontal, showsIndicators: false) {
                    Text(source)
                        .font(.system(size: 12.5, design: .monospaced))
                        .padding(12)
                }
                #endif
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCodeBlock)
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .task(id: "\(source.hashValue)|\(isDarkMode)") {
            if let existing = RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) {
                cachedDiagram = existing
                diagramHeight = existing.containerHeight
                canScrollHorizontally = existing.canScrollX
                atRightEdge = !existing.canScrollX
                isRendering = false
                renderError = nil
                return
            }
            cachedDiagram = nil
            renderError = nil
            isRendering = true
            #if canImport(WebKit) && canImport(UIKit)
            if runtimeScriptSource == nil {
                let loaded = await MermaidRuntimeLoader.loadSource()
                if let loaded {
                    runtimeScriptSource = loaded
                } else {
                    renderError = "Mermaid bundle missing"
                    isRendering = false
                }
            }
            #endif
        }
        .onChange(of: source) { _, newSource in
            showCode = false
            renderError = nil
            let key = "mermaid|\(newSource.count)|\(newSource.hashValue)"
            diagramHeight = InlineEmbedHeightCache.height(for: key) ?? 220
        }
        .onChange(of: diagramHeight) { _, newHeight in
            InlineEmbedHeightCache.setHeight(newHeight, for: heightCacheKey)
        }
        .sheet(isPresented: $showFullScreen) {
            MermaidFullScreenModalView(
                source: source,
                metadata: metadata,
                cachedDiagram: RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) ?? cachedDiagram,
                runtimeScriptSource: runtimeScriptSource
            )
        }
    }
}

// MARK: - Unified Fullscreen Interactive Mermaid Zoom Canvas

internal struct MermaidFullScreenModalView: View {
    let source: String
    let metadata: MermaidDiagramMetadata
    let cachedDiagram: CachedMermaidDiagram?
    let runtimeScriptSource: String?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @State private var showCode: Bool = false
    @State private var didCopy: Bool = false
    @State private var currentZoom: Double = 1.0
    @State private var zoomCommand: MermaidZoomCommand? = nil
    @State private var activeCached: CachedMermaidDiagram?
    @State private var renderError: String? = nil

    init(
        source: String,
        metadata: MermaidDiagramMetadata,
        cachedDiagram: CachedMermaidDiagram?,
        runtimeScriptSource: String?
    ) {
        self.source = source
        self.metadata = metadata
        self.cachedDiagram = cachedDiagram
        self.runtimeScriptSource = runtimeScriptSource
        self._activeCached = State(initialValue: cachedDiagram)
    }

    private var isDarkMode: Bool { colorScheme == .dark }
    private var isChinese: Bool { lang == .zhHans }

    private var canvasBackgroundColor: Color {
        isDarkMode
            ? Color(red: 0x0D / 255.0, green: 0x0E / 255.0, blue: 0x12 / 255.0)
            : Color(red: 0xFB / 255.0, green: 0xFC / 255.0, blue: 0xFE / 255.0)
    }

    private var zoomPercentageText: String {
        "\(Int((currentZoom * 100).rounded()))%"
    }

    var body: some View {
        NavigationStack {
            ZStack(alignment: .bottom) {
                if showCode || renderError != nil {
                    ScrollView([.vertical, .horizontal]) {
                        Text(source)
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineSpacing(3)
                            .textSelection(.enabled)
                            .padding(16)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .background(AntigravityTheme.surfaceCodeBlock)
                } else {
                    #if canImport(WebKit) && canImport(UIKit)
                    MermaidInteractiveWebView(
                        source: source,
                        isDarkMode: isDarkMode,
                        mode: .fullscreenInteractive,
                        cachedDiagram: activeCached,
                        runtimeScriptSource: runtimeScriptSource,
                        zoomCommand: zoomCommand,
                        onReady: { rendered in
                            if !rendered.svg.isEmpty {
                                RenderedMermaidSVGCache.store(rendered, for: source, isDarkMode: isDarkMode)
                                activeCached = rendered
                            }
                        },
                        onScrollEdgeChange: { _, _ in },
                        onZoomChange: { z in
                            currentZoom = z
                        },
                        onError: { err in
                            renderError = err
                        }
                    )
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(canvasBackgroundColor)

                    // Floating Liquid Glass bottom zoom pill (`−` | `适配` | `100%` | `+`)
                    AntigravityGlassEffectGroup(spacing: 8) {
                        HStack(spacing: 4) {
                            Button {
                                AntigravityHaptics.selection()
                                zoomCommand = MermaidZoomCommand(.zoomOut)
                            } label: {
                                Image(systemName: "minus")
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .frame(width: 34, height: 34)
                                    .contentShape(Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(lang.t("Zoom Out", "缩小"))

                            Button {
                                AntigravityHaptics.selection()
                                zoomCommand = MermaidZoomCommand(.fit)
                            } label: {
                                Text(lang.t("Fit", "适配"))
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .padding(.horizontal, 10)
                                    .frame(height: 30)
                                    .background(AntigravityTheme.surfaceElevated.opacity(0.65))
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)

                            Button {
                                AntigravityHaptics.selection()
                                zoomCommand = MermaidZoomCommand(.reset100)
                            } label: {
                                Text("100%")
                                    .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .padding(.horizontal, 8)
                                    .frame(height: 30)
                            }
                            .buttonStyle(.plain)

                            Button {
                                AntigravityHaptics.selection()
                                zoomCommand = MermaidZoomCommand(.zoomIn)
                            } label: {
                                Image(systemName: "plus")
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .frame(width: 34, height: 34)
                                    .contentShape(Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(lang.t("Zoom In", "放大"))
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 5)
                        .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
                    }
                    .padding(.bottom, 18)
                    #else
                    Text(source)
                        .font(.system(size: 13, design: .monospaced))
                        .padding(16)
                    #endif
                }
            }
            .background(canvasBackgroundColor.ignoresSafeArea())
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #endif
            .toolbar {
                ToolbarItem(placement: .principal) {
                    HStack(spacing: 6) {
                        Text("Mermaid \(metadata.kind.localizedLabel(isChinese: isChinese))")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                        if !showCode && renderError == nil {
                            Text(zoomPercentageText)
                                .font(.system(size: 11, weight: .semibold, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(AntigravityTheme.surfaceElevated)
                                .clipShape(Capsule())
                        }
                    }
                }
                ToolbarItemGroup(placement: .topBarLeading) {
                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(.easeInOut(duration: 0.16)) {
                            showCode.toggle()
                        }
                    } label: {
                        Text(showCode ? lang.t("Diagram", "图表") : lang.t("Code", "源码"))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkLabel)
                    }
                    Button {
                        AntigravityHaptics.selection()
                        MarkdownClipboardHelper.copyText(source)
                        didCopy = true
                        Task { @MainActor in
                            try? await Task.sleep(for: .seconds(1.5))
                            didCopy = false
                        }
                    } label: {
                        Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(didCopy ? AntigravityTheme.statusDone : AntigravityTheme.accentPeriwinkle)
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(lang.t("Done", "完成")) { dismiss() }
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
                .antigravityDuoToolbarVisibilityPriority(.high)
            }
        }
        .antigravityDuoSheetBehavior(disableVerticalBar: true, placement: .centered)
    }
}
