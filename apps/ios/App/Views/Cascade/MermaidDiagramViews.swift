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

/// Makes a picture of a whole diagram for the share sheet, at its natural size whatever is on screen.
///
/// The drawn diagram goes into a page of its own that nobody sees. The page comes back as a PDF, which stays sharp at any
/// size, and is drawn from there: web pages can't export an SVG with HTML labels themselves on iOS.
@MainActor
internal final class MermaidPicture: NSObject, WKNavigationDelegate {
    private static let margin: Double = 24

    /// Gives the diagram its natural size and returns its place in the page: left, top, width, height.
    private static let measureScript = """
        (function () {
          var diagram = document.querySelector('#diagram svg');
          if (!diagram) { return []; }
          var size = diagram.viewBox.baseVal;
          diagram.style.width = size.width + 'px';
          diagram.style.height = size.height + 'px';
          var place = diagram.getBoundingClientRect();
          return [place.left, place.top, place.width, place.height];
        })()
        """

    private var loading: CheckedContinuation<Bool, Never>?

    /// The diagram on the canvas colour as a PNG, or `nil` if it can't be made.
    static func png(of diagram: CachedMermaidDiagram, source: String, isDarkMode: Bool) async -> Data? {
        guard diagram.naturalWidth > 0, diagram.naturalHeight > 0 else { return nil }
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = .nonPersistent()
        // The diagram is drawn already.
        configuration.defaultWebpagePreferences.allowsContentJavaScript = false
        // Room for all of it: what a page has to scroll to would be cut off.
        let webView = WKWebView(
            frame: CGRect(x: 0, y: 0, width: diagram.naturalWidth + 100, height: diagram.naturalHeight + 200),
            configuration: configuration
        )
        let html = MermaidDocumentBuilder.buildHtmlDocument(
            source: source,
            isDarkMode: isDarkMode,
            mode: .fullscreenInteractive,
            cachedSvg: diagram.svg,
            cachedNaturalWidth: diagram.naturalWidth,
            cachedNaturalHeight: diagram.naturalHeight
        )
        let page = MermaidPicture()
        guard await page.load(html, into: webView) else { return nil }
        let place = await withCheckedContinuation { (continuation: CheckedContinuation<[Double], Never>) in
            webView.evaluateJavaScript(measureScript) { value, _ in
                continuation.resume(returning: value as? [Double] ?? [])
            }
        }
        guard place.count == 4, place[2] > 0, place[3] > 0, let pdf = try? await webView.pdf() else { return nil }
        let area = CGRect(x: place[0], y: place[1], width: place[2], height: place[3])
            .insetBy(dx: -margin, dy: -margin)
        let background = AntigravityTheme.canvasObsidianUIColor.resolvedColor(
            with: UITraitCollection(userInterfaceStyle: isDarkMode ? .dark : .light)
        )
        return await Task.detached(priority: .userInitiated) {
            draw(area, of: pdf, on: background)
        }.value
    }

    /// Three pixels to a point, at most 4096 pixels long and 12 megapixels in all.
    private nonisolated static func draw(_ area: CGRect, of pdf: Data, on background: UIColor) -> Data? {
        guard let provider = CGDataProvider(data: pdf as CFData),
              let document = CGPDFDocument(provider), document.numberOfPages > 0 else {
            return nil
        }
        let scale = min(
            3,
            4096 / max(area.width, area.height),
            (12_000_000 / (area.width * area.height)).squareRoot()
        )
        let size = CGSize(width: (area.width * scale).rounded(), height: (area.height * scale).rounded())
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        format.preferredRange = .standard
        return UIGraphicsImageRenderer(size: size, format: format).pngData { renderer in
            background.setFill()
            renderer.fill(CGRect(origin: .zero, size: size))
            let context = renderer.cgContext
            context.scaleBy(x: scale, y: scale)
            context.translateBy(x: -area.minX, y: -area.minY)
            // A very tall page comes as several PDF pages, one under the other.
            var top: CGFloat = 0
            for number in 1...document.numberOfPages {
                guard let part = document.page(at: number) else { continue }
                let box = part.getBoxRect(.mediaBox)
                context.saveGState()
                context.translateBy(x: -box.minX, y: top + box.maxY)
                context.scaleBy(x: 1, y: -1)
                context.clip(to: box)
                context.drawPDFPage(part)
                context.restoreGState()
                top += box.height
            }
        }
    }

    private func load(_ html: String, into webView: WKWebView) async -> Bool {
        webView.navigationDelegate = self
        return await withCheckedContinuation { continuation in
            loading = continuation
            webView.loadHTMLString(html, baseURL: nil)
        }
    }

    private func finish(_ didLoad: Bool) {
        loading?.resume(returning: didLoad)
        loading = nil
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        finish(true)
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) {
        finish(false)
    }

    func webView(
        _ webView: WKWebView,
        didFailProvisionalNavigation navigation: WKNavigation!,
        withError error: any Error
    ) {
        finish(false)
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        finish(false)
    }

    func webView(
        _ webView: WKWebView,
        decidePolicyFor navigationAction: WKNavigationAction
    ) async -> WKNavigationActionPolicy {
        navigationAction.request.url?.absoluteString == "about:blank" ? .allow : .cancel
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

    /// The document's own background (`MermaidDocumentBuilder`) is the same colour.
    private var canvasUIColor: UIColor {
        mode == .fullscreenInteractive
            ? AntigravityTheme.canvasObsidianUIColor
            : AntigravityTheme.surfaceCardUIColor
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

// MARK: - Diagram in the conversation (` ```mermaid `)

/// The diagram on the plain surface: drag it sideways if it is wide, or expand it.
internal struct MarkdownMermaidCardView: View {
    let source: String

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @State private var diagramHeight: CGFloat
    @State private var canScrollHorizontally = false
    @State private var atRightEdge = true
    @State private var isRendering = true
    @State private var didFail = false
    @State private var runtimeScriptSource: String?
    @State private var cachedDiagram: CachedMermaidDiagram?
    @State private var fullScreen: FullScreen?
    @Namespace private var mermaidZoomNamespace

    private static let mermaidZoomSourceID = "mermaid-diagram-card"

    private enum FullScreen: String, Identifiable {
        case diagram
        case source

        var id: String { rawValue }
    }

    private static let edgeFade: CGFloat = 34

    init(source: String) {
        self.source = source
        self._diagramHeight = State(
            initialValue: InlineEmbedHeightCache.height(for: Self.heightCacheKey(source)) ?? 220
        )
        self._runtimeScriptSource = State(initialValue: MermaidRuntimeLoader.loadedSourceIfReady())
    }

    private static func heightCacheKey(_ source: String) -> String {
        "mermaid|\(source.count)|\(source.hashValue)"
    }

    private var isDarkMode: Bool {
        colorScheme == .dark
    }

    private var shownHeight: CGFloat {
        min(384, max(148, diagramHeight))
    }

    /// Wider than the reply, or drawn smaller than it is.
    private func isCut(_ diagram: CachedMermaidDiagram) -> Bool {
        diagram.canScrollX || diagram.naturalHeight + 24 > Double(diagram.containerHeight) + 1
    }

    var body: some View {
        let diagram = cachedDiagram ?? RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode)
        Group {
            if didFail {
                VStack(alignment: .leading, spacing: 0) {
                    MarkdownCodeBlockCardView(language: "mermaid", code: source)
                    MarkdownCaption(text: lang.t("This diagram couldn't be drawn", "这张图表无法绘制"))
                }
            } else {
                canvas(diagram)
                    .frame(height: shownHeight)
                    .overlay(alignment: .trailing) {
                        if canScrollHorizontally && !atRightEdge && !isRendering {
                            LinearGradient(
                                colors: [AntigravityTheme.surfaceCard.opacity(0), AntigravityTheme.surfaceCard],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                            .frame(width: Self.edgeFade)
                            .allowsHitTesting(false)
                        }
                    }
                    .overlay {
                        if isRendering && diagram == nil {
                            MarkdownLoadingSurface(name: lang.t("Diagram", "图表"), height: shownHeight)
                        }
                    }
                    .overlay(alignment: .bottomTrailing) {
                        if let diagram, isCut(diagram) {
                            MarkdownExpandCapsule(
                                accessibilityLabel: lang.t("Expand the diagram", "展开图表"),
                                accessibilityIdentifier: "mermaid-expand-fullscreen-pill",
                                action: { fullScreen = .diagram }
                            )
                            // Lines of the diagram don't show through the button.
                            .background(AntigravityTheme.surfaceCard, in: Capsule())
                            .padding(10)
                        }
                    }
                    .markdownSurface()
                    .contextMenu {
                        Button {
                            fullScreen = .source
                        } label: {
                            Label(lang.t("View source", "查看源码"), systemImage: "chevron.left.forwardslash.chevron.right")
                        }
                        Button {
                            MarkdownClipboardHelper.copyText(source)
                        } label: {
                            Label(lang.t("Copy source", "拷贝源码"), systemImage: "doc.on.doc")
                        }
                    }
            }
        }
        .pocketIonZoomTransitionSource(id: Self.mermaidZoomSourceID, in: mermaidZoomNamespace)
        .task(id: "\(source.hashValue)|\(isDarkMode)") {
            if let existing = RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) {
                cachedDiagram = existing
                diagramHeight = existing.containerHeight
                canScrollHorizontally = existing.canScrollX
                atRightEdge = !existing.canScrollX
                isRendering = false
                didFail = false
                return
            }
            cachedDiagram = nil
            didFail = false
            isRendering = true
            if runtimeScriptSource == nil {
                if let loaded = await MermaidRuntimeLoader.loadSource() {
                    runtimeScriptSource = loaded
                } else {
                    didFail = true
                    isRendering = false
                }
            }
        }
        .onChange(of: source) { _, newSource in
            didFail = false
            diagramHeight = InlineEmbedHeightCache.height(for: Self.heightCacheKey(newSource)) ?? 220
        }
        .onChange(of: diagramHeight) { _, newHeight in
            InlineEmbedHeightCache.setHeight(newHeight, for: Self.heightCacheKey(source))
        }
        .fullScreenCover(item: $fullScreen) { shown in
            MermaidFullScreenModalView(
                source: source,
                metadata: MermaidDocumentBuilder.inspect(source),
                cachedDiagram: RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) ?? cachedDiagram,
                runtimeScriptSource: runtimeScriptSource,
                showsSource: shown == .source
            )
            .pocketIonZoomTransitionDestination(sourceID: Self.mermaidZoomSourceID, in: mermaidZoomNamespace)
        }
    }

    @ViewBuilder
    private func canvas(_ diagram: CachedMermaidDiagram?) -> some View {
        if diagram != nil || runtimeScriptSource != nil {
            MermaidInteractiveWebView(
                source: source,
                isDarkMode: isDarkMode,
                mode: .inlineReadablePan,
                cachedDiagram: diagram,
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
                    didFail = false
                },
                onScrollEdgeChange: { canScroll, rightEdge in
                    canScrollHorizontally = canScroll
                    atRightEdge = rightEdge
                },
                onRequestFullscreen: {
                    fullScreen = .diagram
                },
                onError: { _ in
                    didFail = true
                    isRendering = false
                }
            )
        } else {
            Color.clear
        }
    }
}

// MARK: - Unified Fullscreen Interactive Mermaid Zoom Canvas (Board 068)

internal struct MermaidFullScreenModalView: View {
    let source: String
    let metadata: MermaidDiagramMetadata
    let cachedDiagram: CachedMermaidDiagram?
    let runtimeScriptSource: String?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var showCode: Bool
    @State private var didCopy: Bool = false
    @State private var currentZoom: Double = 1.0
    @State private var zoomCommand: MermaidZoomCommand? = nil
    @State private var activeCached: CachedMermaidDiagram?
    @State private var renderError: String? = nil
    @State private var isPreparingShare = false
    @State private var shared: SharedPicture?
    @State private var didFailToShare = false

    private struct SharedPicture: Identifiable {
        let id = UUID()
        let file: URL
        /// Holds the picture under its own name until the share sheet closes.
        let directory: URL
    }

    init(
        source: String,
        metadata: MermaidDiagramMetadata,
        cachedDiagram: CachedMermaidDiagram?,
        runtimeScriptSource: String?,
        showsSource: Bool = false
    ) {
        self._showCode = State(initialValue: showsSource)
        self.source = source
        self.metadata = metadata
        self.cachedDiagram = cachedDiagram
        self.runtimeScriptSource = runtimeScriptSource
        self._activeCached = State(initialValue: cachedDiagram)
    }

    private var isDarkMode: Bool { colorScheme == .dark }

    private var zoomPercentageText: String {
        "\(Int((currentZoom * 100).rounded()))%"
    }

    var body: some View {
        PocketIonDocumentViewerFrame(
            title: lang.t("Diagram", "图表"),
            subtitle: metadata.compactBadge(isChinese: lang == .zhHans),
            titleTruncationMode: .middle,
            closeAccessibilityLabel: lang.t("Close", "关闭"),
            closeAccessibilityIdentifier: "mermaid-fullscreen-done",
            shareAction: drawnDiagram.map { diagram in .action { share(diagram) } } ?? .none,
            shareAccessibilityLabel: lang.t("Share", "分享"),
            shareAccessibilityIdentifier: "mermaid-fullscreen-share",
            topBarPlacement: .dockedAboveContent,
            trailingExtra: { buttons },
            content: {
                if showCode || renderError != nil {
                    sourceText
                } else {
                    canvas
                }
            }
        )
        .sheet(item: $shared) { shown in
            MarkdownShareSheet(items: [shown.file])
                .ignoresSafeArea()
                .onDisappear { try? FileManager.default.removeItem(at: shown.directory) }
        }
        .alert(lang.t("Couldn't share the diagram", "无法分享这张图表"), isPresented: $didFailToShare) {
            Button(lang.t("OK", "好"), role: .cancel) {}
        }
        .antigravityDuoSheetBehavior(disableVerticalBar: true, placement: .centered)
    }

    /// The diagram, while it is what the screen shows.
    private var drawnDiagram: CachedMermaidDiagram? {
        guard !showCode, renderError == nil, let activeCached, !activeCached.svg.isEmpty else { return nil }
        return activeCached
    }

    /// Hands a picture of the whole diagram to the system. Everything happens on the phone.
    private func share(_ diagram: CachedMermaidDiagram) {
        guard !isPreparingShare else { return }
        isPreparingShare = true
        let name = metadata.kind.localizedLabel(isChinese: lang == .zhHans)
            .replacingOccurrences(of: "/", with: "-") + ".png"
        Task {
            defer { isPreparingShare = false }
            guard let png = await MermaidPicture.png(of: diagram, source: source, isDarkMode: isDarkMode),
                  let prepared = await Self.write(png, named: name) else {
                didFailToShare = true
                return
            }
            shared = prepared
        }
    }

    private nonisolated static func write(_ png: Data, named name: String) async -> SharedPicture? {
        await Task.detached(priority: .userInitiated) {
            let directory = FileManager.default.temporaryDirectory
                .appendingPathComponent("agy-share-\(UUID().uuidString)", isDirectory: true)
            let file = directory.appendingPathComponent(name)
            do {
                try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                try png.write(to: file, options: [.atomic, .completeFileProtection])
                return SharedPicture(file: file, directory: directory)
            } catch {
                try? FileManager.default.removeItem(at: directory)
                return nil
            }
        }.value
    }

    /// The source or the diagram; Copy beside the source, where Share is beside the diagram.
    @ViewBuilder
    private var buttons: some View {
        if renderError == nil {
            AntigravityGlassIconButton(
                systemImage: showCode ? "eye" : "chevron.left.forwardslash.chevron.right",
                diameter: 44,
                iconSize: 16,
                accessibilityLabel: showCode ? lang.t("View diagram", "查看图表") : lang.t("View source", "查看源码"),
                accessibilityIdentifier: "mermaid-fullscreen-code-toggle"
            ) {
                withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                    showCode.toggle()
                }
            }
        }
        if showCode || renderError != nil {
            AntigravityGlassIconButton(
                systemImage: didCopy ? "checkmark" : "doc.on.doc",
                diameter: 44,
                iconSize: 16,
                accessibilityLabel: lang.t("Copy source", "拷贝源码"),
                accessibilityIdentifier: "mermaid-fullscreen-copy"
            ) {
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
            }
        }
    }

    private var sourceText: some View {
        ScrollView([.vertical, .horizontal]) {
            Text(verbatim: source)
                .markdownText(.code)
                .foregroundStyle(AntigravityTheme.inkLabel)
                .fixedSize()
                .textSelection(.enabled)
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var canvas: some View {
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
            onZoomChange: { zoom in
                currentZoom = zoom
            },
            onError: { message in
                renderError = message
            }
        )
        .overlay { MermaidDotGridOverlay(isDarkMode: isDarkMode) }
        .ignoresSafeArea(edges: .bottom)
        .overlay(alignment: .bottom) { zoomPill }
    }

    /// `−`, the zoom (tap for 100%), `+`, Fit.
    private var zoomPill: some View {
        HStack(spacing: PocketIonSpacing.s2) {
            Button {
                AntigravityHaptics.selection()
                zoomCommand = MermaidZoomCommand(.zoomOut)
            } label: {
                Image(systemName: "minus")
                    .font(.system(size: 14.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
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
                    .frame(minWidth: 52, minHeight: 44)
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
                    .frame(width: 44, height: 44)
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
                    .frame(height: 44)
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, PocketIonSpacing.s6)
        .frame(height: 48)
        .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
        .padding(.bottom, PocketIonSpacing.s20)
    }
}
