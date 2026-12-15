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
        if mode == .fullscreenInteractive {
            return isDarkMode
                ? UIColor(red: 0x0B / 255.0, green: 0x0C / 255.0, blue: 0x0E / 255.0, alpha: 1)
                : UIColor(red: 0xF6 / 255.0, green: 0xF7 / 255.0, blue: 0xF9 / 255.0, alpha: 1)
        }
        return isDarkMode
            ? UIColor(red: 0x0E / 255.0, green: 0x0F / 255.0, blue: 0x11 / 255.0, alpha: 1)
            : UIColor(red: 0xF9 / 255.0, green: 0xFA / 255.0, blue: 0xFB / 255.0, alpha: 1)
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

// MARK: - Floating Fullscreen Expand Pill (Board 067)

private struct MermaidExpandMorphPill: View {
    let label: String
    let accessibilityLabel: String
    let onTap: () -> Void

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onTap()
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Image(systemName: "arrow.up.left.and.arrow.down.right")
                    .font(.system(size: 13, weight: .semibold))
                Text(label)
                    .font(.system(size: 13, weight: .semibold))
                    .lineLimit(1)
                    .fixedSize()
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(height: 34)
            .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.88))
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier("mermaid-expand-fullscreen-pill")
    }
}

// MARK: - Subtle Dot-Grid Background (Board 068)

private struct MermaidDotGridOverlay: View {
    let isDarkMode: Bool

    var body: some View {
        Canvas(opaque: false, colorMode: .linear, rendersAsynchronously: true) { context, size in
            let spacing: CGFloat = 18
            let dotSize: CGFloat = 1.25
            let dotColor = isDarkMode
                ? Color.white.opacity(0.065)
                : Color.black.opacity(0.065)
            let cols = Int(ceil(size.width / spacing))
            let rows = Int(ceil(size.height / spacing))
            var path = Path()
            for r in 0...rows {
                let y = CGFloat(r) * spacing
                for c in 0...cols {
                    let x = CGFloat(c) * spacing
                    path.addEllipse(in: CGRect(x: x, y: y, width: dotSize, height: dotSize))
                }
            }
            context.fill(path, with: .color(dotColor))
        }
        .allowsHitTesting(false)
    }
}

// MARK: - Offline Interactive Mermaid Diagram Card (` ```mermaid ` — Board 067)

internal struct MarkdownMermaidCardView: View {
    let source: String

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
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
        AntigravityTheme.surfaceObsidian
    }

    var body: some View {
        let activeCached = cachedDiagram ?? RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode)
        let displayingCode = showCode || renderError != nil

        VStack(alignment: .leading, spacing: 0) {
            // Board 067 46pt Card Header
            HStack(spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(systemName: "point.3.connected.trianglepath.dotted")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.ionBlue.glyphColor)
                    Text("Mermaid")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text("· \(metadata.compactBadge(isChinese: isChinese))")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
                .layoutPriority(1)

                Spacer(minLength: PocketIonSpacing.s4)

                HStack(spacing: PocketIonSpacing.s6) {
                    if renderError == nil {
                        Button {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                showCode.toggle()
                            }
                        } label: {
                            Text(showCode ? lang.t("Diagram", "图表") : lang.t("Code", "源码"))
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .padding(.horizontal, PocketIonSpacing.s10)
                                .frame(height: 30)
                                .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                                .overlay(
                                    Capsule()
                                        .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                                )
                        }
                        .buttonStyle(.plain)
                    }

                    Button {
                        AntigravityHaptics.selection()
                        MarkdownClipboardHelper.copyText(source)
                        withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                            didCopy = true
                        }
                        Task { @MainActor in
                            try? await Task.sleep(for: .seconds(1.6))
                            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                didCopy = false
                            }
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.s4) {
                            Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                                .font(.system(size: 11, weight: .semibold))
                            Text(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                                .font(.system(size: 12.5, weight: .semibold))
                        }
                        .foregroundStyle(
                            didCopy
                                ? PocketIonAccentSlot.emerald.textColor
                                : AntigravityTheme.inkReading
                        )
                        .padding(.horizontal, PocketIonSpacing.s10)
                        .frame(height: 30)
                        .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.leading, PocketIonSpacing.s14)
            .padding(.trailing, PocketIonSpacing.s8)
            .frame(height: 46)

            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1)

            if displayingCode {
                VStack(alignment: .leading, spacing: 0) {
                    if renderError != nil {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "info.circle")
                                .font(.system(size: 11.5, weight: .semibold))
                            Text(lang.t("Showing Mermaid source (diagram syntax couldn't be rendered)", "已回退为源码展示（当前图表语法暂无法渲染）"))
                                .font(.system(size: 11.5))
                        }
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .padding(.top, PocketIonSpacing.s10)
                    }
                    ScrollView(.horizontal, showsIndicators: false) {
                        Text(source.isEmpty ? " " : source)
                            .font(.system(size: 12.5, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineSpacing(3)
                            .textSelection(.enabled)
                            .padding(PocketIonSpacing.s14)
                    }
                }
                .background(AntigravityTheme.surfaceCodeBlock)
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

                    // Board 067 46pt right-edge fade cue when wider diagram extends past the viewport
                    if canScrollHorizontally && !atRightEdge && !isRendering {
                        HStack(spacing: 0) {
                            Spacer()
                            LinearGradient(
                                colors: [
                                    canvasBackgroundColor.opacity(0),
                                    canvasBackgroundColor.opacity(0.94),
                                ],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                            .frame(width: 46)
                        }
                        .allowsHitTesting(false)
                    }

                    // Lightweight initial loading indicator while Mermaid JS lays out the diagram
                    if isRendering && activeCached == nil {
                        HStack(spacing: PocketIonSpacing.s8) {
                            PocketIonRingSpinner(
                                size: 15,
                                tint: AntigravityTheme.inkSecondary,
                                respectsShowDelay: false
                            )
                            Text(lang.t("Rendering diagram…", "正在渲染流程图…"))
                                .font(.system(size: 12.5, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(canvasBackgroundColor)
                    }

                    // Board 067 34pt Frosted Glass Expand Pill
                    if !isRendering || activeCached != nil {
                        MermaidExpandMorphPill(
                            label: lang.t("Expand", "全屏缩放"),
                            accessibilityLabel: lang.t("Open fullscreen diagram zoom", "打开全屏缩放画布"),
                            onTap: {
                                showFullScreen = true
                            }
                        )
                        .padding(.trailing, PocketIonSpacing.s10)
                        .padding(.bottom, PocketIonSpacing.s10)
                    }
                }
                .background(canvasBackgroundColor)

                // Board 067 Bottom Pan Hint Bar
                if canScrollHorizontally && !isRendering {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(height: 1)

                    HStack(spacing: PocketIonSpacing.s8) {
                        Text(lang.t("← Drag inside the card", "← 卡片内左右拖动"))
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer(minLength: PocketIonSpacing.s8)
                        Text(lang.t("Text stays 1:1", "文字保持 1:1 清晰"))
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s8)
                }
                #else
                ScrollView(.horizontal, showsIndicators: false) {
                    Text(source)
                        .font(.system(size: 12.5, design: .monospaced))
                        .padding(PocketIonSpacing.s12)
                }
                #endif
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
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

// MARK: - Unified Fullscreen Interactive Mermaid Zoom Canvas (Board 068)

internal struct MermaidFullScreenModalView: View {
    let source: String
    let metadata: MermaidDiagramMetadata
    let cachedDiagram: CachedMermaidDiagram?
    let runtimeScriptSource: String?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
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

    private var canvasBackgroundColor: Color {
        AntigravityTheme.surfaceCodeBlock
    }

    private var zoomPercentageText: String {
        "\(Int((currentZoom * 100).rounded()))%"
    }

    var body: some View {
        ZStack {
            canvasBackgroundColor
                .ignoresSafeArea()

            if showCode || renderError != nil {
                ScrollView([.vertical, .horizontal]) {
                    Text(source)
                        .font(.system(size: 13, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(3.5)
                        .textSelection(.enabled)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.top, 72)
                        .padding(.bottom, PocketIonSpacing.s24)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            } else {
                #if canImport(WebKit) && canImport(UIKit)
                ZStack {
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

                    MermaidDotGridOverlay(isDarkMode: isDarkMode)
                }
                .ignoresSafeArea(edges: .bottom)
                #else
                Text(source)
                    .font(.system(size: 13, design: .monospaced))
                    .padding(PocketIonSpacing.s16)
                #endif
            }

            // Floating Top & Bottom Liquid Glass Chrome (Board 068)
            VStack(spacing: 0) {
                ZStack {
                    Text(lang.t("Diagram", "流程图"))
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    HStack(spacing: PocketIonSpacing.s8) {
                        AntigravityGlassCapsuleButton(
                            title: lang.t("Done", "完成"),
                            foregroundColor: AntigravityTheme.inkReading,
                            height: 40,
                            accessibilityIdentifier: "mermaid-fullscreen-done"
                        ) {
                            dismiss()
                        }

                        Spacer(minLength: PocketIonSpacing.s8)

                        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                            HStack(spacing: PocketIonSpacing.s8) {
                                if renderError == nil {
                                    AntigravityGlassCapsuleButton(
                                        title: showCode ? lang.t("Diagram", "图表") : lang.t("Code", "源码"),
                                        foregroundColor: AntigravityTheme.inkReading,
                                        height: 40,
                                        accessibilityIdentifier: "mermaid-fullscreen-code-toggle"
                                    ) {
                                        withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                            showCode.toggle()
                                        }
                                    }
                                }

                                AntigravityGlassIconButton(
                                    systemImage: didCopy ? "checkmark" : "doc.on.doc",
                                    diameter: 40,
                                    iconSize: 15,
                                    iconTint: didCopy
                                        ? PocketIonAccentSlot.emerald.textColor
                                        : AntigravityTheme.inkReading,
                                    accessibilityLabel: lang.t("Copy Mermaid source", "复制 Mermaid 源码"),
                                    accessibilityIdentifier: "mermaid-fullscreen-copy"
                                ) {
                                    MarkdownClipboardHelper.copyText(source)
                                    withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                        didCopy = true
                                    }
                                    Task { @MainActor in
                                        try? await Task.sleep(for: .seconds(1.5))
                                        withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                            didCopy = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s12)

                Spacer(minLength: 0)

                #if canImport(WebKit) && canImport(UIKit)
                if !showCode && renderError == nil {
                    // Board 068 48pt Floating Glass Bottom Zoom Pill: `−` | `125%` | `+` | divider | `Fit`
                    HStack(spacing: PocketIonSpacing.s2) {
                        Button {
                            AntigravityHaptics.selection()
                            zoomCommand = MermaidZoomCommand(.zoomOut)
                        } label: {
                            Image(systemName: "minus")
                                .font(.system(size: 14.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(width: 40, height: 40)
                                .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Zoom Out", "缩小"))

                        Button {
                            AntigravityHaptics.selection()
                            zoomCommand = MermaidZoomCommand(.reset100)
                        } label: {
                            Text(zoomPercentageText)
                                .font(.system(size: 13, weight: .semibold, design: .monospaced))
                                .monospacedDigit()
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(minWidth: 52, minHeight: 36)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Reset zoom to 100%", "重置缩放到 100%"))

                        Button {
                            AntigravityHaptics.selection()
                            zoomCommand = MermaidZoomCommand(.zoomIn)
                        } label: {
                            Image(systemName: "plus")
                                .font(.system(size: 14.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(width: 40, height: 40)
                                .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Zoom In", "放大"))

                        Rectangle()
                            .fill(AntigravityTheme.glassHairline)
                            .frame(width: 1, height: 22)
                            .padding(.horizontal, PocketIonSpacing.s4)

                        Button {
                            AntigravityHaptics.selection()
                            zoomCommand = MermaidZoomCommand(.fit)
                        } label: {
                            Text(lang.t("Fit", "适配"))
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .padding(.horizontal, PocketIonSpacing.s14)
                                .frame(height: 36)
                                .contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, PocketIonSpacing.s6)
                    .frame(height: 48)
                    .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
                    .padding(.bottom, PocketIonSpacing.s20)
                }
                #endif
            }
        }
        .antigravityDuoSheetBehavior(disableVerticalBar: true, placement: .centered)
    }
}
