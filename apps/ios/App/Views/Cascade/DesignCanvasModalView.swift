import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif
#if canImport(WebKit)
import WebKit
#endif

/// Full-screen native iOS 26 Liquid Glass Design Viewer Modal.
/// Top floating chrome: `[×]` dismiss left (`44×44pt`) + `[Comment | Share | ...]` pill right (`>=44pt`),
/// framing an embedded `WKWebView` wired to the shared KMP `DesignCanvasBridge` via `agyDesign`.
internal struct DesignCanvasModalView: View {
    @StateObject private var controller: DesignCanvasSessionController
    private let onCloseOverride: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.openURL) private var openURL

    @State private var activeSheet: ActiveSheet?
    @State private var commentText: String = ""
    @State private var selectedCommentBoardId: String?
    @State private var isExporting: Bool = false

    private enum ActiveSheet: Identifiable {
        case comment
        case exportPicker
        case shareFile(DesignCanvasPreparedShareFile)

        var id: String {
            switch self {
            case .comment: return "comment"
            case .exportPicker: return "exportPicker"
            case .shareFile(let file): return "share-\(file.id.uuidString)"
            }
        }
    }

    init(
        descriptor: DesignCanvasArtifactDescriptor,
        store: AntigravitySessionStore?,
        initialResolved: ResolvedEmbedResource? = nil,
        onClose: (() -> Void)? = nil
    ) {
        self._controller = StateObject(
            wrappedValue: DesignCanvasSessionController(
                descriptor: descriptor,
                store: store,
                initialResolved: initialResolved
            )
        )
        self.onCloseOverride = onClose
    }

    var body: some View {
        ZStack(alignment: .top) {
            AntigravityTheme.canvasObsidian
                .ignoresSafeArea()

            canvasStage

            floatingTopChrome
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s8)
        }
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        #endif
        .task {
            await controller.load(colorScheme: colorScheme)
        }
        .sheet(item: $activeSheet) { sheet in
            switch sheet {
            case .comment:
                commentComposerSheet
            case .exportPicker:
                exportFormatPickerSheet
            case .shareFile(let prepared):
                MarkdownShareSheet(items: [prepared.fileURL])
                    .ignoresSafeArea()
                    .onDisappear {
                        try? FileManager.default.removeItem(at: prepared.directoryURL)
                    }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("design-canvas-modal")
    }

    // MARK: - Top Floating Liquid Glass Chrome

    private var floatingTopChrome: some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                Button {
                    AntigravityHaptics.selection()
                    if let onCloseOverride {
                        onCloseOverride()
                    } else {
                        dismiss()
                    }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(width: 44, height: 44)
                        .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(PocketIonWords.close(lang))
                .accessibilityIdentifier("design-canvas-close")

                Spacer(minLength: PocketIonSpacing.s8)

                // Right floating Liquid Glass pill: [Comment | Share | ...]
                HStack(spacing: 0) {
                    Button {
                        AntigravityHaptics.selection()
                        if selectedCommentBoardId == nil {
                            selectedCommentBoardId = controller.boards.first?.id
                        }
                        activeSheet = .comment
                    } label: {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: "bubble.left")
                                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(width: 44, height: 44)
                                .contentShape(Rectangle())
                            if controller.pendingOpCount > 0 {
                                Circle()
                                    .fill(PocketIonAccentSlot.ionBlue.glyphColor)
                                    .frame(width: 7, height: 7)
                                    .offset(x: -9, y: 10)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Comment on design", "评论设计"))
                    .accessibilityIdentifier("design-canvas-comment")

                    Button {
                        AntigravityHaptics.selection()
                        activeSheet = .exportPicker
                    } label: {
                        Group {
                            if isExporting {
                                PocketIonRingSpinner(size: 15, tint: AntigravityTheme.inkReading, respectsShowDelay: false)
                            } else {
                                Image(systemName: "square.and.arrow.up")
                                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                        }
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .disabled(isExporting)
                    .accessibilityLabel(lang.t("Share design", "分享设计"))
                    .accessibilityIdentifier("design-canvas-share")

                    Menu {
                        Button {
                            controller.retryAfterFailure(colorScheme: colorScheme)
                        } label: {
                            Label(lang.t("Reload canvas", "重新加载画布"), systemImage: "arrow.clockwise")
                        }

                        if controller.pendingOpCount > 0 {
                            Button {
                                if controller.syncPendingOpsToChat() {
                                    if let onCloseOverride { onCloseOverride() } else { dismiss() }
                                }
                            } label: {
                                Label(
                                    lang.t("Send \(controller.pendingOpCount) edits to conversation", "将 \(controller.pendingOpCount) 项修改发送到对话"),
                                    systemImage: "arrow.up.message"
                                )
                            }
                        }

                        if let url = controller.externalBrowserURL {
                            Button {
                                openURL(url)
                            } label: {
                                Label(lang.t("Open in browser", "在浏览器中打开"), systemImage: "safari")
                            }
                        }

                        Button {
                            MarkdownClipboardHelper.copyText(
                                MarkdownLinkFormatting.cleanDisplayPath(controller.descriptor.entryPath)
                            )
                        } label: {
                            Label(lang.t("Copy path", "拷贝路径"), systemImage: "doc.on.doc")
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel(PocketIonWords.moreOptions(lang))
                    .accessibilityIdentifier("design-canvas-more")
                }
                .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
            }
        }
    }

    // MARK: - Embedded Canvas Stage & Failure Recovery

    @ViewBuilder
    private var canvasStage: some View {
        switch controller.loadState {
        case .failed(let reason):
            errorStateView(reason: reason)
        case .loading, .ready:
            ZStack {
                if let html = controller.canvasHTML {
                    #if canImport(WebKit) && canImport(UIKit)
                    DesignCanvasWebView(
                        html: html,
                        reloadGeneration: controller.reloadGeneration,
                        injectionScript: controller.bridgeInjectionScript,
                        cameraRestoreScript: controller.cameraRestoreJavaScript,
                        allowedRemoteURL: controller.externalBrowserURL,
                        onBridgeMessage: { rawJson in
                            await controller.handleBridgeMessage(rawJson)
                        },
                        onReady: {
                            controller.markWebViewReady()
                        },
                        onFailure: { message in
                            controller.markWebViewFailed(reason: message)
                        },
                        onOpenExternalURL: { url in
                            openURL(url)
                        }
                    )
                    .ignoresSafeArea()
                    #endif
                }

                if controller.loadState == .loading {
                    PocketIonRingSpinner(size: 22, tint: AntigravityTheme.inkSecondary)
                        .accessibilityLabel(lang.t("Design canvas", "设计画布"))
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(AntigravityTheme.canvasObsidian.opacity(0.86))
                }
            }
        }
    }

    private func errorStateView(reason: String) -> some View {
        VStack(spacing: PocketIonSpacing.s16) {
            PocketIonStateCard(
                systemImage: "exclamationmark.triangle.fill",
                slot: .coral,
                title: lang.t("Couldn't load", "无法加载"),
                message: reason.isEmpty
                    ? lang.t("The design canvas renderer stopped unexpectedly.", "设计画布渲染进程意外中断。")
                    : reason
            )

            HStack(spacing: PocketIonSpacing.s12) {
                PocketIonCapsuleButton(
                    PocketIonWords.retry(lang),
                    role: .prominent,
                    size: .regular
                ) {
                    AntigravityHaptics.selection()
                    controller.retryAfterFailure(colorScheme: colorScheme)
                }
                .accessibilityIdentifier("design-canvas-retry")

                if let url = controller.externalBrowserURL {
                    PocketIonCapsuleButton(
                        lang.t("Open in browser", "在浏览器中打开"),
                        role: .secondary,
                        size: .regular
                    ) {
                        openURL(url)
                    }
                    .accessibilityIdentifier("design-canvas-open-browser")
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - Comment & Export Sheets (Single `.sheet(item:)` Discipline)

    private var commentComposerSheet: some View {
        PocketIonModalSheet(
            .short,
            header: .title(lang.t("Design Comment", "设计评论"), wayOut: .cancel)
        ) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                if !controller.boards.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            ForEach(controller.boards) { board in
                                let selected = selectedCommentBoardId == board.id
                                Button {
                                    AntigravityHaptics.selection()
                                    selectedCommentBoardId = board.id
                                } label: {
                                    Text(verbatim: board.label)
                                        .pocketIonFont(.caption1, maxPointSize: 15)
                                        .fontWeight(selected ? .semibold : .regular)
                                        .foregroundStyle(selected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                                        .padding(.horizontal, PocketIonSpacing.s12)
                                        .frame(minHeight: 36)
                                        .background(
                                            selected ? PocketIonAccentSlot.ionBlue.glyphColor.opacity(0.22) : AntigravityTheme.surfaceWell,
                                            in: Capsule()
                                        )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }

                TextField(
                    lang.t("Describe a design tweak or feedback…", "描述想要调整的设计细节或反馈…"),
                    text: $commentText,
                    axis: .vertical
                )
                .lineLimit(3...6)
                .pocketIonFont(.subhead, maxPointSize: 17)
                .padding(PocketIonSpacing.s12)
                .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )

                PocketIonCapsuleButton(
                    lang.t("Send to conversation", "发送到对话"),
                    role: .prominent,
                    size: .regular
                ) {
                    let draft = commentText
                    let targetBoard = selectedCommentBoardId
                    commentText = ""
                    activeSheet = nil
                    Task {
                        await controller.submitReviewComment(draft, boardId: targetBoard)
                        if let onCloseOverride { onCloseOverride() } else { dismiss() }
                    }
                }
                .disabled(commentText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
    }

    private var exportFormatPickerSheet: some View {
        PocketIonModalSheet(
            .short,
            header: .title(lang.t("Export & Share", "导出与分享"), wayOut: .close)
        ) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                ForEach(DesignCanvasExportFormatChoice.allCases) { format in
                    Button {
                        AntigravityHaptics.selection()
                        activeSheet = nil
                        isExporting = true
                        Task {
                            let prepared = await controller.prepareShareExport(format: format)
                            isExporting = false
                            if let prepared {
                                activeSheet = .shareFile(prepared)
                            }
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.s12) {
                            Image(systemName: format.systemImage)
                                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                                .foregroundStyle(PocketIonAccentSlot.ionBlue.glyphColor)
                                .frame(width: 24)
                            Text(verbatim: format.displayTitle(language: lang))
                                .pocketIonFont(.calloutSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkReading)
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .frame(minHeight: 48)
                        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

#if canImport(WebKit) && canImport(UIKit)
/// Weak forwarding proxy so `WKUserContentController` never retains the `DesignCanvasWebView.Coordinator`.
@MainActor
private final class WeakDesignCanvasMessageHandler: NSObject, WKScriptMessageHandler {
    weak var target: (any WKScriptMessageHandler)?

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(userContentController, didReceive: message)
    }
}

/// Ephemeral `WKWebView` host for AGY Design's responsive `canvas.html` with `agyDesign` JS bridge
/// and explicit WebKit crash (`webViewWebContentProcessDidTerminate`) recovery.
internal struct DesignCanvasWebView: UIViewRepresentable {
    static let channelName = "agyDesign"

    let html: String
    let reloadGeneration: Int
    let injectionScript: String
    let cameraRestoreScript: String?
    let allowedRemoteURL: URL?
    let onBridgeMessage: @MainActor (String) async -> String
    let onReady: @MainActor () -> Void
    let onFailure: @MainActor (String) -> Void
    let onOpenExternalURL: @MainActor (URL) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(
            allowedRemoteURL: allowedRemoteURL,
            onBridgeMessage: onBridgeMessage,
            onReady: onReady,
            onFailure: onFailure,
            onOpenExternalURL: onOpenExternalURL
        )
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.allowsInlineMediaPlayback = true

        let proxy = WeakDesignCanvasMessageHandler()
        proxy.target = context.coordinator
        context.coordinator.messageProxy = proxy
        config.userContentController.add(proxy, name: Self.channelName)

        let bridgeScript = WKUserScript(
            source: injectionScript,
            injectionTime: .atDocumentStart,
            forMainFrameOnly: true
        )
        config.userContentController.addUserScript(bridgeScript)

        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = context.coordinator
        webView.uiDelegate = context.coordinator
        webView.isOpaque = true
        webView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.scrollView.bounces = false
        context.coordinator.webView = webView
        context.coordinator.cameraRestoreScript = cameraRestoreScript

        loadIfChanged(into: webView, coordinator: context.coordinator)
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        context.coordinator.allowedRemoteURL = allowedRemoteURL
        context.coordinator.cameraRestoreScript = cameraRestoreScript
        context.coordinator.onBridgeMessage = onBridgeMessage
        context.coordinator.onReady = onReady
        context.coordinator.onFailure = onFailure
        context.coordinator.onOpenExternalURL = onOpenExternalURL
        loadIfChanged(into: uiView, coordinator: context.coordinator)
    }

    static func dismantleUIView(_ uiView: WKWebView, coordinator: Coordinator) {
        coordinator.cancelPendingBridgeTasks()
        coordinator.messageProxy?.target = nil
        uiView.stopLoading()
        uiView.navigationDelegate = nil
        uiView.uiDelegate = nil
        uiView.configuration.userContentController.removeScriptMessageHandler(forName: Self.channelName)
    }

    private func loadIfChanged(into webView: WKWebView, coordinator: Coordinator) {
        let signature = "\(reloadGeneration)|\(html.utf8.count)|\(html.hashValue)"
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.lastLoadedSignature = signature
        webView.loadHTMLString(html, baseURL: URL(string: "https://antigravity.local/"))
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
        weak var webView: WKWebView?
        fileprivate var messageProxy: WeakDesignCanvasMessageHandler?
        var allowedRemoteURL: URL?
        var cameraRestoreScript: String?
        var lastLoadedSignature: String?
        var onBridgeMessage: @MainActor (String) async -> String
        var onReady: @MainActor () -> Void
        var onFailure: @MainActor (String) -> Void
        var onOpenExternalURL: @MainActor (URL) -> Void

        private var activeTasks: [UUID: Task<Void, Never>] = [:]

        init(
            allowedRemoteURL: URL?,
            onBridgeMessage: @escaping @MainActor (String) async -> String,
            onReady: @escaping @MainActor () -> Void,
            onFailure: @escaping @MainActor (String) -> Void,
            onOpenExternalURL: @escaping @MainActor (URL) -> Void
        ) {
            self.allowedRemoteURL = allowedRemoteURL
            self.onBridgeMessage = onBridgeMessage
            self.onReady = onReady
            self.onFailure = onFailure
            self.onOpenExternalURL = onOpenExternalURL
        }

        func cancelPendingBridgeTasks() {
            for task in activeTasks.values { task.cancel() }
            activeTasks.removeAll()
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == DesignCanvasWebView.channelName, message.frameInfo.isMainFrame else { return }

            let rawJson: String
            if let str = message.body as? String {
                rawJson = str
            } else if JSONSerialization.isValidJSONObject(message.body),
                      let data = try? JSONSerialization.data(withJSONObject: message.body),
                      let encoded = String(data: data, encoding: .utf8) {
                rawJson = encoded
            } else {
                return
            }

            let taskId = UUID()
            let task = Task { @MainActor [weak self] in
                defer { self?.activeTasks.removeValue(forKey: taskId) }
                guard let self, !Task.isCancelled else { return }
                let responseJson = await self.onBridgeMessage(rawJson)
                guard !Task.isCancelled, let webView = self.webView else { return }
                let js = DesignCanvasBridgeJavaScript.resolveInvocation(responseJson: responseJson)
                webView.evaluateJavaScript(js, completionHandler: nil)
            }
            activeTasks[taskId] = task
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            onReady()
            if let restore = cameraRestoreScript {
                webView.evaluateJavaScript(restore, completionHandler: nil)
            }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) {
            handleLoadFailure(error)
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: any Error) {
            handleLoadFailure(error)
        }

        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
            lastLoadedSignature = nil
            onFailure("WebKit renderer terminated unexpectedly.")
        }

        private func handleLoadFailure(_ error: any Error) {
            let nsError = error as NSError
            if nsError.domain == NSURLErrorDomain, nsError.code == NSURLErrorCancelled { return }
            if nsError.domain == "WebKitErrorDomain", nsError.code == 102 { return }
            lastLoadedSignature = nil
            onFailure(nsError.localizedDescription)
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            let isMainFrame = navigationAction.targetFrame?.isMainFrame ?? true
            let decision = CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: navigationAction.request.url,
                isMainFrame: isMainFrame,
                isUserLinkTap: navigationAction.navigationType == .linkActivated,
                allowedRemoteURL: allowedRemoteURL
            )
            switch decision {
            case .allowInWebView:
                return .allow
            case .openExternally:
                if let url = navigationAction.request.url {
                    onOpenExternalURL(url)
                }
                return .cancel
            case .block:
                return .cancel
            }
        }

        func webView(
            _ webView: WKWebView,
            createWebViewWith configuration: WKWebViewConfiguration,
            for navigationAction: WKNavigationAction,
            windowFeatures: WKWindowFeatures
        ) -> WKWebView? {
            if navigationAction.navigationType == .linkActivated,
               let url = navigationAction.request.url,
               CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                   url: url,
                   isMainFrame: true,
                   isUserLinkTap: true,
                   allowedRemoteURL: allowedRemoteURL
               ) == .openExternally {
                onOpenExternalURL(url)
            }
            return nil
        }
    }
}
#endif
