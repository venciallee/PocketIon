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
/// Asynchronously loads bundled `mermaid.min.js` off the main thread once per app session and
/// caches a single reusable `WKUserScript` so WebViews never repeat 2.5 MB UTF-16 copies on the
/// main thread.
@MainActor
private enum MermaidRuntimeLoader {
    private static var cachedSource: String?
    private static var cachedUserScript: WKUserScript?
    private static var didAttemptLoad = false
    private static var inFlightTask: Task<String?, Never>?

    static func loadedSourceIfReady() -> String? {
        cachedSource
    }

    static func loadedUserScriptIfReady() -> WKUserScript? {
        cachedUserScript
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
        if let result, cachedUserScript == nil {
            cachedUserScript = WKUserScript(
                source: result,
                injectionTime: .atDocumentStart,
                forMainFrameOnly: true
            )
        }
        didAttemptLoad = true
        inFlightTask = nil
        return result
    }

    static func loadUserScript() async -> WKUserScript? {
        if let cachedUserScript { return cachedUserScript }
        _ = await loadSource()
        return cachedUserScript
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

/// Dedicated two-tier warm `WKWebView` pool for offline Mermaid diagrams sharing a single
/// `WKProcessPool` and `WKWebsiteDataStore`:
/// - `idleDisplayPool` (zero `mermaid.min.js` injection): renders cached SVGs with zero 2.5 MB JS parse.
/// - `idleRenderPool` (single shared `WKUserScript`): cold-renders uncached diagrams.
/// Preserves rendered DOM & `IOSurface` across scroll recycling (evicting only on overflow or memory warning).
@MainActor
private final class MermaidWKWebViewPool {
    static let shared = MermaidWKWebViewPool()

    private struct PooledEntry {
        let webView: WKWebView
        let messageProxy: WeakMermaidScriptMessageHandler
        let hasRuntimeScript: Bool
        var lastSignature: MermaidInteractiveWebView.ContentSignature?
    }

    private final class IdlePooledMermaidGuardDelegate: NSObject, WKNavigationDelegate {
        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            navigationAction.request.url?.absoluteString == "about:blank" ? .allow : .cancel
        }
    }

    private let sharedProcessPool = WKProcessPool()
    private let sharedDataStore: WKWebsiteDataStore = .nonPersistent()
    private let idleGuardDelegate = IdlePooledMermaidGuardDelegate()
    private var idleDisplayPool: [PooledEntry] = []
    private var idleRenderPool: [PooledEntry] = []
    private var activeProxies: [ObjectIdentifier: WeakMermaidScriptMessageHandler] = [:]
    private let maxDisplayIdle = 4
    private let maxRenderIdle = 2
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

    var hasIdleRenderWebView: Bool {
        !idleRenderPool.isEmpty
    }

    func prewarmIdleWebViewsIfNeeded(runtimeUserScript: WKUserScript?) {
        if let runtimeUserScript, idleRenderPool.isEmpty {
            idleRenderPool.append(makeEntry(runtimeUserScript: runtimeUserScript))
        }
        if idleDisplayPool.isEmpty {
            idleDisplayPool.append(makeEntry(runtimeUserScript: nil))
        }
    }

    func acquire(
        needsRuntimeScript: Bool,
        runtimeUserScript: WKUserScript?,
        preferredSignature: MermaidInteractiveWebView.ContentSignature?,
        coordinator: MermaidInteractiveWebView.Coordinator
    ) -> (webView: WKWebView, hasRuntimeScript: Bool, matchedWarmSignature: Bool) {
        let entry: PooledEntry
        var matchedWarmSignature = false

        if let sig = preferredSignature {
            if let idx = idleDisplayPool.lastIndex(where: { $0.lastSignature == sig }) {
                entry = idleDisplayPool.remove(at: idx)
                matchedWarmSignature = true
            } else if let idx = idleRenderPool.lastIndex(where: { $0.lastSignature == sig }) {
                entry = idleRenderPool.remove(at: idx)
                matchedWarmSignature = true
            } else if needsRuntimeScript {
                entry = idleRenderPool.isEmpty
                    ? makeEntry(runtimeUserScript: runtimeUserScript)
                    : idleRenderPool.removeFirst()
            } else {
                entry = idleDisplayPool.isEmpty
                    ? makeEntry(runtimeUserScript: nil)
                    : idleDisplayPool.removeFirst()
            }
        } else if needsRuntimeScript {
            entry = idleRenderPool.isEmpty
                ? makeEntry(runtimeUserScript: runtimeUserScript)
                : idleRenderPool.removeFirst()
        } else {
            entry = idleDisplayPool.isEmpty
                ? makeEntry(runtimeUserScript: nil)
                : idleDisplayPool.removeFirst()
        }

        entry.messageProxy.target = coordinator
        activeProxies[ObjectIdentifier(entry.webView)] = entry.messageProxy
        entry.webView.navigationDelegate = coordinator
        return (entry.webView, entry.hasRuntimeScript, matchedWarmSignature)
    }

    func release(
        _ webView: WKWebView,
        hadRuntimeScript: Bool,
        loadedSignature: MermaidInteractiveWebView.ContentSignature?
    ) {
        let id = ObjectIdentifier(webView)
        let proxy = activeProxies.removeValue(forKey: id)
        proxy?.target = nil
        webView.navigationDelegate = idleGuardDelegate

        guard let proxy else {
            webView.stopLoading()
            webView.configuration.userContentController.removeScriptMessageHandler(forName: "mermaidBridge")
            return
        }

        let entry = PooledEntry(
            webView: webView,
            messageProxy: proxy,
            hasRuntimeScript: hadRuntimeScript,
            lastSignature: loadedSignature
        )
        if hadRuntimeScript {
            if idleRenderPool.count >= maxRenderIdle {
                let evicted = idleRenderPool.removeFirst()
                tearDown(evicted)
            }
            idleRenderPool.append(entry)
        } else {
            if idleDisplayPool.count >= maxDisplayIdle {
                let evicted = idleDisplayPool.removeFirst()
                tearDown(evicted)
            }
            idleDisplayPool.append(entry)
        }
    }

    func drainIdlePool() {
        for entry in idleDisplayPool {
            tearDown(entry)
        }
        idleDisplayPool.removeAll()
        for entry in idleRenderPool {
            tearDown(entry)
        }
        idleRenderPool.removeAll()
    }

    private func tearDown(_ entry: PooledEntry) {
        entry.messageProxy.target = nil
        entry.webView.stopLoading()
        entry.webView.navigationDelegate = nil
        entry.webView.loadHTMLString("", baseURL: nil)
        entry.webView.configuration.userContentController.removeScriptMessageHandler(forName: "mermaidBridge")
    }

    private func makeEntry(runtimeUserScript: WKUserScript?) -> PooledEntry {
        let config = WKWebViewConfiguration()
        config.processPool = sharedProcessPool
        config.websiteDataStore = sharedDataStore
        let proxy = WeakMermaidScriptMessageHandler()
        config.userContentController.add(proxy, name: "mermaidBridge")
        if let runtimeUserScript {
            config.userContentController.addUserScript(runtimeUserScript)
        }
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = idleGuardDelegate
        return PooledEntry(
            webView: webView,
            messageProxy: proxy,
            hasRuntimeScript: runtimeUserScript != nil,
            lastSignature: nil
        )
    }
}

/// Warms bundled `mermaid.min.js` off the main thread and pre-creates pooled Mermaid `WKWebView`s
/// while the UI is idle so WebKit helper processes never cold-spawn mid-scroll when the first
/// Mermaid diagram enters the viewport.
@MainActor
internal enum MermaidWebViewPrewarmer {
    private static var hasPrewarmed = false
    private static var inFlightTask: Task<Void, Never>?

    static func prewarmIfNeeded(
        initialDelayMs: Int = 350,
        isBusy: @escaping @MainActor () -> Bool
    ) async {
        guard !hasPrewarmed else { return }
        if let inFlightTask {
            await inFlightTask.value
            return
        }
        let task = Task { @MainActor in
            defer { inFlightTask = nil }
            let script = await MermaidRuntimeLoader.loadUserScript()
            guard !Task.isCancelled else { return }
            repeat {
                do {
                    try await Task.sleep(for: .milliseconds(initialDelayMs))
                } catch {
                    return
                }
            } while isBusy()
            guard !Task.isCancelled, !hasPrewarmed else { return }
            hasPrewarmed = true
            MermaidWKWebViewPool.shared.prewarmIdleWebViewsIfNeeded(runtimeUserScript: script)
        }
        inFlightTask = task
        await task.value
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
    let runtimeUserScript: WKUserScript?
    var isScrollingActive: (@MainActor () -> Bool)? = nil
    var zoomCommand: MermaidZoomCommand? = nil
    var onReady: @MainActor (CachedMermaidDiagram) -> Void
    var onScrollEdgeChange: @MainActor (Bool, Bool) -> Void
    var onZoomChange: @MainActor (Double) -> Void = { _ in }
    var onRequestFullscreen: @MainActor () -> Void = {}
    var onError: @MainActor (String) -> Void

    private var currentSignature: ContentSignature {
        ContentSignature(source: source, isDarkMode: isDarkMode, mode: mode)
    }

    /// The document's own background (`MermaidDocumentBuilder`) is the same colour.
    private var canvasUIColor: UIColor {
        mode == .fullscreenInteractive
            ? AntigravityTheme.canvasObsidianUIColor
            : AntigravityTheme.surfaceCardUIColor
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(
            hadRuntimeScript: cachedDiagram == nil && runtimeUserScript != nil,
            onReady: onReady,
            onScrollEdgeChange: onScrollEdgeChange,
            onZoomChange: onZoomChange,
            onRequestFullscreen: onRequestFullscreen,
            onError: onError
        )
    }

    func makeUIView(context: Context) -> WKWebView {
        let sig = currentSignature
        let needsRuntime = cachedDiagram == nil
        let acquired = MermaidWKWebViewPool.shared.acquire(
            needsRuntimeScript: needsRuntime,
            runtimeUserScript: needsRuntime ? runtimeUserScript : nil,
            preferredSignature: sig,
            coordinator: context.coordinator
        )
        context.coordinator.hadRuntimeScript = acquired.hasRuntimeScript
        configureScrollBehavior(acquired.webView)
        if acquired.matchedWarmSignature {
            context.coordinator.lastLoadedSignature = sig
            context.coordinator.expectedSignature = sig
            context.coordinator.hasCommittedActiveNavigation = true
            acquired.webView.alpha = 1
            if let cachedDiagram {
                let notifyReady = onReady
                Task { @MainActor in
                    notifyReady(cachedDiagram)
                }
            }
        } else {
            loadIfNeeded(into: acquired.webView, coordinator: context.coordinator)
        }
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
        coordinator.pendingLoadTask?.cancel()
        coordinator.pendingLoadTask = nil
        let loadedSig = coordinator.hasCommittedActiveNavigation ? coordinator.lastLoadedSignature : nil
        coordinator.lastLoadedSignature = nil
        coordinator.expectedSignature = nil
        coordinator.activeNavigation = nil
        coordinator.hasCommittedActiveNavigation = false
        uiView.alpha = 1
        MermaidWKWebViewPool.shared.release(
            uiView,
            hadRuntimeScript: coordinator.hadRuntimeScript,
            loadedSignature: loadedSig
        )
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
        let signature = currentSignature
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.pendingLoadTask?.cancel()
        coordinator.pendingLoadTask = nil
        coordinator.expectedSignature = signature

        let cachedSvg = cachedDiagram?.svg
        let cachedNatW = cachedDiagram?.naturalWidth ?? 0
        let cachedNatH = cachedDiagram?.naturalHeight ?? 0

        if cachedSvg == nil {
            // Hide any previous diagram pixels on a recycled WebView until the new diagram renders.
            webView.alpha = 0
            if !coordinator.hadRuntimeScript, let runtimeUserScript {
                webView.configuration.userContentController.addUserScript(runtimeUserScript)
                coordinator.hadRuntimeScript = true
            }
        } else {
            webView.alpha = 1
        }

        let performLoad: @MainActor () -> Void = {
            guard coordinator.expectedSignature == signature else { return }
            coordinator.lastLoadedSignature = signature
            coordinator.hasCommittedActiveNavigation = false
            webView.stopLoading()
            let html = MermaidDocumentBuilder.buildHtmlDocument(
                source: signature.source,
                isDarkMode: signature.isDarkMode,
                mode: signature.mode,
                cachedSvg: cachedSvg,
                cachedNaturalWidth: cachedNatW,
                cachedNaturalHeight: cachedNatH
            )
            coordinator.activeNavigation = webView.loadHTMLString(html, baseURL: nil)
        }

        // Defer cold JS Mermaid loads while flinging so rapid scrolling never stalls mid-gesture.
        if mode == .inlineReadablePan, cachedSvg == nil, let isScrollingActive, isScrollingActive() {
            coordinator.pendingLoadTask = Task { @MainActor [weak webView] in
                for _ in 0..<8 {
                    try? await Task.sleep(nanoseconds: 90_000_000)
                    guard !Task.isCancelled, webView != nil else { return }
                    if !isScrollingActive() { break }
                }
                guard !Task.isCancelled, webView != nil else { return }
                performLoad()
            }
            return
        }
        performLoad()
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
        fileprivate var expectedSignature: ContentSignature?
        fileprivate var activeNavigation: WKNavigation?
        fileprivate var hasCommittedActiveNavigation: Bool = false
        fileprivate var lastZoomCommandID: UUID?
        fileprivate var pendingLoadTask: Task<Void, Never>?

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
            // Drop stale messages arriving from a previously recycled diagram before the new load commits.
            guard hasCommittedActiveNavigation,
                  expectedSignature != nil,
                  lastLoadedSignature == expectedSignature else {
                return
            }

            switch type {
            case "ready":
                message.webView?.alpha = 1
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
                message.webView?.alpha = 1
                let msg = (dict["message"] as? String) ?? "Mermaid render failed"
                onError(msg)

            default:
                break
            }
        }

        func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
            if activeNavigation == nil || navigation === activeNavigation {
                hasCommittedActiveNavigation = true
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
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.antigravityOpenMermaidFullScreen) private var parentOpenMermaidFullScreen
    @Environment(\.antigravityIsScrollingActive) private var isScrollingActive
    @State private var diagramHeight: CGFloat
    @State private var heightSourceKey: String
    @State private var canScrollHorizontally = false
    @State private var atRightEdge = true
    @State private var renderedCacheKey: String?
    @State private var failedCacheKey: String?
    @State private var runtimeUserScript: WKUserScript?
    @State private var cachedDiagramState: CachedDiagramState?
    @State private var fullScreen: FullScreen?
    @State private var allowColdMountForKey: String?
    @Namespace private var mermaidZoomNamespace

    private static let mermaidZoomSourceID = "mermaid-diagram-card"

    private struct CachedDiagramState {
        let key: String
        let diagram: CachedMermaidDiagram
    }

    private enum FullScreen: String, Identifiable {
        case diagram
        case source

        var id: String { rawValue }
    }

    private static let edgeFade: CGFloat = 34

    init(source: String) {
        self.source = source
        let key = Self.heightCacheKey(source)
        self._heightSourceKey = State(initialValue: key)
        self._diagramHeight = State(
            initialValue: InlineEmbedHeightCache.height(for: key) ?? 220
        )
        self._runtimeUserScript = State(initialValue: MermaidRuntimeLoader.loadedUserScriptIfReady())
    }

    private static func heightCacheKey(_ source: String) -> String {
        "mermaid|\(source.count)|\(source.hashValue)"
    }

    private var isDarkMode: Bool {
        colorScheme == .dark
    }

    private var currentCacheKey: String {
        "\(source.count)|\(source.hashValue)|\(isDarkMode)"
    }

    private var shownHeight: CGFloat {
        let key = Self.heightCacheKey(source)
        let activeHeight: CGFloat
        if heightSourceKey == key {
            activeHeight = diagramHeight
        } else {
            activeHeight = InlineEmbedHeightCache.height(for: key) ?? 220
        }
        return min(384, max(148, activeHeight))
    }

    /// Wider than the reply, or drawn smaller than it is.
    private func isCut(_ diagram: CachedMermaidDiagram) -> Bool {
        diagram.canScrollX || diagram.naturalHeight + 24 > Double(diagram.containerHeight) + 1
    }

    private func openFullScreen(_ target: FullScreen) {
        if let parentOpenMermaidFullScreen {
            parentOpenMermaidFullScreen(
                MermaidFullScreenPresentation(
                    source: source,
                    showsSource: target == .source,
                    zoomSource: PocketIonZoomSource(id: Self.mermaidZoomSourceID, namespace: mermaidZoomNamespace)
                )
            )
        } else {
            fullScreen = target
        }
    }

    var body: some View {
        let cacheKey = currentCacheKey
        let stateCached = (cachedDiagramState?.key == cacheKey) ? cachedDiagramState?.diagram : nil
        let diagram = stateCached ?? RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode)
        let isWaitingForRender = (renderedCacheKey != cacheKey) && (diagram == nil)
        let didFailCurrent = (failedCacheKey == cacheKey)
        let cardBody = Group {
            if didFailCurrent {
                VStack(alignment: .leading, spacing: 0) {
                    MarkdownCodeBlockCardView(language: "mermaid", code: source)
                    MarkdownCaption(text: lang.t("This diagram couldn’t be drawn", "这张图表无法绘制"))
                }
            } else {
                let hasButton = diagram.map(isCut) ?? false
                canvas(diagram, cacheKey: cacheKey)
                    .frame(height: shownHeight)
                    .overlay(alignment: .trailing) {
                        if canScrollHorizontally && !atRightEdge && !isWaitingForRender {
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
                        if isWaitingForRender {
                            MarkdownLoadingSurface(name: PocketIonWords.diagram(lang), height: shownHeight)
                        }
                    }
                    // The button stands under the diagram, not on its words.
                    .padding(.bottom, hasButton ? MarkdownExpandCapsule.height(at: textSize) + PocketIonSpacing.s12 : 0)
                    .overlay(alignment: .bottomTrailing) {
                        if hasButton {
                            MarkdownExpandCapsule(
                                accessibilityLabel: lang.t("Expand the diagram", "展开图表"),
                                accessibilityIdentifier: "mermaid-expand-fullscreen-pill",
                                action: { openFullScreen(.diagram) }
                            )
                            .padding(PocketIonSpacing.s12)
                        }
                    }
                    .markdownSurface()
                    .contextMenu {
                        Button {
                            openFullScreen(.source)
                        } label: {
                            Label(lang.t("View source", "查看源码"), systemImage: "chevron.left.forwardslash.chevron.right")
                        }
                        Button {
                            MarkdownClipboardHelper.copyText(source)
                        } label: {
                            Label(lang.t("Copy source", "复制源码"), systemImage: "doc.on.doc")
                        }
                    }
            }
        }
        .task(id: cacheKey) {
            let hKey = Self.heightCacheKey(source)
            heightSourceKey = hKey
            if let existing = RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) {
                cachedDiagramState = CachedDiagramState(key: cacheKey, diagram: existing)
                diagramHeight = existing.containerHeight
                canScrollHorizontally = existing.canScrollX
                atRightEdge = !existing.canScrollX
                renderedCacheKey = cacheKey
                failedCacheKey = nil
                return
            }
            if cachedDiagramState?.key != cacheKey {
                cachedDiagramState = nil
            }
            diagramHeight = InlineEmbedHeightCache.height(for: hKey) ?? 220
            canScrollHorizontally = false
            atRightEdge = true
            if runtimeUserScript == nil {
                if let loaded = await MermaidRuntimeLoader.loadUserScript() {
                    runtimeUserScript = loaded
                } else {
                    failedCacheKey = cacheKey
                    renderedCacheKey = cacheKey
                    return
                }
            }
            // Never cold-spawn a brand-new WKWebView mid-fling; wait until scrolling settles.
            if !MermaidWKWebViewPool.shared.hasIdleRenderWebView,
               let isScrollingActive, isScrollingActive() {
                for _ in 0..<8 {
                    try? await Task.sleep(for: .milliseconds(90))
                    guard !Task.isCancelled else { return }
                    if !isScrollingActive() || MermaidWKWebViewPool.shared.hasIdleRenderWebView {
                        break
                    }
                }
            }
            guard !Task.isCancelled else { return }
            allowColdMountForKey = cacheKey
        }
        .onChange(of: diagramHeight) { _, newHeight in
            if heightSourceKey == Self.heightCacheKey(source) {
                InlineEmbedHeightCache.setHeight(newHeight, for: heightSourceKey)
            }
        }
        .pocketIonZoomTransitionSource(id: Self.mermaidZoomSourceID, in: mermaidZoomNamespace)
        if parentOpenMermaidFullScreen != nil {
            cardBody
        } else {
            cardBody
                .fullScreenCover(item: $fullScreen) { shown in
                    MermaidFullScreenModalView(
                        source: source,
                        metadata: MermaidDocumentBuilder.inspect(source),
                        cachedDiagram: RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) ?? stateCached,
                        runtimeUserScript: runtimeUserScript,
                        showsSource: shown == .source
                    )
                    .pocketIonZoomTransitionDestination(sourceID: Self.mermaidZoomSourceID, in: mermaidZoomNamespace)
                }
        }
    }

    @ViewBuilder
    private func canvas(_ diagram: CachedMermaidDiagram?, cacheKey: String) -> some View {
        let canMountCold = diagram != nil
            || allowColdMountForKey == cacheKey
            || MermaidWKWebViewPool.shared.hasIdleRenderWebView
            || (isScrollingActive?() != true)
        if canMountCold && (diagram != nil || runtimeUserScript != nil) {
            MermaidInteractiveWebView(
                source: source,
                isDarkMode: isDarkMode,
                mode: .inlineReadablePan,
                cachedDiagram: diagram,
                runtimeUserScript: runtimeUserScript,
                isScrollingActive: isScrollingActive,
                onReady: { rendered in
                    guard currentCacheKey == cacheKey else { return }
                    if !rendered.svg.isEmpty {
                        RenderedMermaidSVGCache.store(rendered, for: source, isDarkMode: isDarkMode)
                        cachedDiagramState = CachedDiagramState(key: cacheKey, diagram: rendered)
                    }
                    let hKey = Self.heightCacheKey(source)
                    heightSourceKey = hKey
                    if abs(diagramHeight - rendered.containerHeight) > 2 {
                        diagramHeight = rendered.containerHeight
                    }
                    InlineEmbedHeightCache.setHeight(rendered.containerHeight, for: hKey)
                    canScrollHorizontally = rendered.canScrollX
                    atRightEdge = !rendered.canScrollX
                    renderedCacheKey = cacheKey
                    failedCacheKey = nil
                },
                onScrollEdgeChange: { canScroll, rightEdge in
                    guard currentCacheKey == cacheKey else { return }
                    canScrollHorizontally = canScroll
                    atRightEdge = rightEdge
                },
                onRequestFullscreen: {
                    openFullScreen(.diagram)
                },
                onError: { _ in
                    guard currentCacheKey == cacheKey else { return }
                    failedCacheKey = cacheKey
                    renderedCacheKey = cacheKey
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

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.pocketIonToastStore) private var toastStore
    @State private var showCode: Bool
    @State private var didCopy: Bool = false
    @State private var currentZoom: Double = 1.0
    @State private var zoomCommand: MermaidZoomCommand? = nil
    @State private var activeCached: CachedMermaidDiagram?
    @State private var runtimeUserScript: WKUserScript?
    @State private var renderError: String? = nil
    @State private var isPreparingShare = false
    @State private var isOpen = true
    /// Its Retry shares from this page, so it goes with the page.
    @State private var failedShareToast: String?
    @State private var shared: SharedPicture?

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
        runtimeUserScript: WKUserScript? = nil,
        showsSource: Bool = false
    ) {
        self._showCode = State(initialValue: showsSource)
        self.source = source
        self.metadata = metadata
        self.cachedDiagram = cachedDiagram
        self._activeCached = State(initialValue: cachedDiagram)
        self._runtimeUserScript = State(
            initialValue: runtimeUserScript ?? MermaidRuntimeLoader.loadedUserScriptIfReady()
        )
    }

    private var isDarkMode: Bool { colorScheme == .dark }

    private var zoomPercentageText: String {
        "\(Int((currentZoom * 100).rounded()))%"
    }

    var body: some View {
        PocketIonFullScreenFrame(
            title: PocketIonWords.diagram(lang),
            subtitle: metadata.compactBadge(isChinese: lang == .zhHans),
            // One finger moves the diagram.
            swipeToClose: drawnDiagram == nil ? .everywhere : .bar,
            closeIdentifier: "mermaid-fullscreen-done",
            shareIdentifier: "mermaid-fullscreen-share",
            onShare: drawnDiagram.map { diagram in { share(diagram) } },
            extra: { buttons },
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
        .onDisappear {
            isOpen = false
            if let failedShareToast { toastStore?.dismissActionFeedback(id: failedShareToast) }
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
                sayThatShareFailed(of: diagram)
                return
            }
            shared = prepared
        }
    }

    private func sayThatShareFailed(of diagram: CachedMermaidDiagram) {
        guard isOpen else { return }
        let toast = ActionFeedback.failed(
            en: "Couldn’t share the diagram",
            zh: "无法分享这张图表",
            needs: .nothing,
            retryActionId: "retry_share_diagram"
        )
        failedShareToast = toast.id
        toastStore?.postActionFeedback(toast) { share(diagram) }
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
                diameter: PocketIonSpec.Button.bar,
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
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
                diameter: PocketIonSpec.Button.bar,
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                accessibilityLabel: lang.t("Copy source", "复制源码"),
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
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, TopBarPolicy.contentTop())
                .padding(.bottom, PocketIonSpacing.s24)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var canvas: some View {
        Group {
            if activeCached != nil || runtimeUserScript != nil {
                MermaidInteractiveWebView(
                    source: source,
                    isDarkMode: isDarkMode,
                    mode: .fullscreenInteractive,
                    cachedDiagram: activeCached,
                    runtimeUserScript: runtimeUserScript,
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
            } else {
                PocketIonRingSpinner(
                    size: PocketIonSpec.Ring.alone,
                    tint: AntigravityTheme.inkSecondary,
                    label: PocketIonWords.loading(lang.t("the diagram", "图表"), lang)
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // The one that is shown was drawn for the other appearance.
        .onChange(of: isDarkMode) { _, isDark in
            activeCached = RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDark)
        }
        .task(id: "\(source.hashValue)|\(isDarkMode)") {
            if activeCached == nil,
               let hit = RenderedMermaidSVGCache.entry(for: source, isDarkMode: isDarkMode) {
                activeCached = hit
                return
            }
            if activeCached == nil && runtimeUserScript == nil {
                runtimeUserScript = await MermaidRuntimeLoader.loadUserScript()
            }
        }
        .overlay { MermaidDotGridOverlay(isDarkMode: isDarkMode) }
        .ignoresSafeArea(edges: .bottom)
        .overlay(alignment: .bottom) { zoomPill }
    }

    /// `−`, the zoom (tap for 100%), `+`, Fit.
    private var zoomPill: some View {
        HStack(spacing: PocketIonSpacing.s2) {
            Button {
                zoomCommand = MermaidZoomCommand(.zoomOut)
            } label: {
                Image(systemName: "minus")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Zoom out", "缩小"))

            Button {
                zoomCommand = MermaidZoomCommand(.reset100)
            } label: {
                Text(zoomPercentageText)
                    .pocketIonFont(.monoRegular)
                    .fontWeight(.semibold)
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(minWidth: 52, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Reset zoom to 100%", "重置缩放到 100%"))

            Button {
                zoomCommand = MermaidZoomCommand(.zoomIn)
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Zoom in", "放大"))

            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(width: 1, height: 22)
                .padding(.horizontal, PocketIonSpacing.s4)

            Button {
                zoomCommand = MermaidZoomCommand(.fit)
            } label: {
                Text(lang.t("Fit", "适配"))
                    .pocketIonFont(.subheadSemibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s16)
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
