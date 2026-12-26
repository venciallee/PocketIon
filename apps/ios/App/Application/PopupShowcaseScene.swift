import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Alerts, banners, toasts, suggestions and full-screen views in the states that are hard to reach by hand, with made-up
/// data. `--ui-showcase popups --ui-popup banners` opens one of them.
struct PopupShowcaseScene: View {
    enum Popup: String, CaseIterable {
        case alert, banners
        case toastShort = "toast-short"
        case toastLong = "toast-long"
        case toastNotice = "toast-notice"
        case slash
        case slashEmpty = "slash-empty"
        case slashLoading = "slash-loading"
        case mention
        case mentionEmpty = "mention-empty"
        case mentionLoading = "mention-loading"
        case mentionOffline = "mention-offline"
        case table, picture, diagram
        case longText = "long-text"
        case commandOutput = "command-output"

        static func fromLaunch(_ arguments: [String] = ProcessInfo.processInfo.arguments) -> Popup {
            guard let flag = arguments.firstIndex(of: "--ui-popup"), flag + 1 < arguments.count else { return .banners }
            return Popup(rawValue: arguments[flag + 1]) ?? .banners
        }
    }

    let popup: Popup
    let store: AntigravitySessionStore

    @Environment(\.appLanguage) private var lang
    @State private var asksToDelete = true
    @State private var isFullScreenOpen = false
    @State private var showsVersions = false
    @State private var toastGround = PocketIonToastGround()

    init(popup: Popup = .fromLaunch(), store: AntigravitySessionStore) {
        self.popup = popup
        self.store = store
    }

    var body: some View {
        scene
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .environment(\.pocketIonToastStore, store)
    }

    @ViewBuilder
    private var scene: some View {
        switch popup {
        case .alert:
            AgentsHomeViewController(store: store)
                .pocketIonAlert(
                    AlertWords.deleteConversation(lang),
                    isPresented: $asksToDelete,
                    language: lang,
                    onConfirm: {}
                )
        case .banners:
            banners
        case .toastShort:
            toast(.confirmedPin(id: "showcase", isPinned: true))
        case .toastLong:
            toast(.failedUnread(
                isUnread: false,
                reasonEn: "the computer did not answer in time",
                reasonZh: "电脑没有及时响应，请检查它是否已经连接到网络"
            ))
        case .toastNotice:
            toast(.notice(
                id: "showcase",
                message: lang.t(
                    "This computer runs an older version, so the change was not saved there.",
                    "这台电脑的版本较旧，所以更改没有保存到电脑上，请先更新后再试一次。"
                )
            ))
        case .slash, .slashEmpty, .slashLoading:
            aboveComposer { slashList }
        case .mention, .mentionEmpty, .mentionLoading, .mentionOffline:
            aboveComposer { mentionList }
        case .table, .picture, .diagram, .longText, .commandOutput:
            // Opened the way the app does, so Close and the swipe have something to lead back to.
            Text(verbatim: "Closed")
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityIdentifier("showcase-popup-closed")
                .onAppear {
                    // Two seconds are too short for a picture or a test.
                    store.actionFeedbackAutoDismissEnabled = false
                    isFullScreenOpen = true
                }
                .fullScreenCover(isPresented: $isFullScreenOpen) { fullScreen }
        }
    }

    @ViewBuilder
    private var fullScreen: some View {
        switch popup {
        case .table:
            MarkdownTableFullScreenView(
                written: Self.table,
                shown: MarkdownTableShown(Self.table),
                title: lang.t("Response times", "响应时间")
            )
        case .picture:
            FullScreenImagePreviewSheet(items: Self.pictures, store: store)
        case .diagram:
            MermaidFullScreenModalView(
                source: Self.diagram,
                metadata: MermaidDocumentBuilder.inspect(Self.diagram),
                cachedDiagram: nil,
                showsSource: true
            )
        case .longText:
            LongTextViewerView(
                card: Self.longText,
                store: store,
                onClose: { isFullScreenOpen = false },
                onEdit: {}
            )
        default:
            CommandOutputFullScreenSheetView(
                commandLine: "swift test --package-path Packages/Sample --filter RateLimiterTests",
                output: (1...60).map { "Test case \($0) passed (0.0\($0 % 9 + 1) seconds)" }.joined(separator: "\n"),
                exitCode: 0,
                durationMs: 4_200,
                hostLabel: "MacBook Pro",
                isRunning: false,
                lang: lang,
                onDismiss: { isFullScreenOpen = false }
            )
        }
    }

    // MARK: Banners

    private var banners: some View {
        ScrollView {
            VStack(spacing: PocketIonSpacing.s12) {
                banner("Syncing the list of models…", "正在同步模型列表…", tone: .syncing)
                banner(
                    "MacBook Pro is offline", "MacBook Pro 离线", tone: .offline,
                    subtitle: lang.t("Its folders can’t be read right now.", "现在无法读取它的文件夹。"),
                    action: PocketIonWords.retry(lang)
                )
                banner("Showing the default list of models", "当前为默认模型列表", tone: .info, isClosable: true)
                banner(
                    "MacBook Pro runs an older version", "MacBook Pro 的版本较旧", tone: .warning,
                    subtitle: lang.t("Some actions may not work until it is updated.", "更新之前，部分操作可能无法使用。"),
                    action: lang.t("How to update", "查看升级步骤"),
                    isClosable: true
                )
                DesktopCompatBannerView(
                    assessment: Self.unknownVersion,
                    hostName: "MacBook Pro",
                    lang: lang,
                    onOpenGuide: { showsVersions = true },
                    onRetry: {},
                    onDismiss: {}
                )
                banner(
                    "Couldn’t save the automation, sign in again", "无法保存自动化，请重新登录", tone: .error,
                    action: lang.t("Sign In", "重新登录")
                )
            }
            .padding(PocketIonSpec.Distance.edge)
        }
        .overlay(alignment: .bottom) { PocketIonToastLayer(store: store) }
        .onAppear { store.actionFeedbackAutoDismissEnabled = false }
        .sheet(isPresented: $showsVersions) {
            DesktopCompatUpdateGuideSheet(
                assessment: Self.unknownVersion,
                hostName: "MacBook Pro",
                appVersion: "1.0",
                lang: lang,
                onRetryCheck: {},
                onCopied: { store.postActionFeedback(.copied()) }
            )
        }
    }

    private static let unknownVersion = DesktopVersionCompatibilityEvaluator.evaluate(
        serverVersion: nil,
        recentProtocolError: "HTTP 501 UNIMPLEMENTED"
    )

    private func banner(
        _ en: String,
        _ zh: String,
        tone: PocketIonBannerTone,
        subtitle: String? = nil,
        action: String? = nil,
        isClosable: Bool = false
    ) -> some View {
        PocketIonStatusBanner(
            title: lang.t(en, zh),
            tone: tone,
            subtitle: subtitle,
            language: lang,
            accessibilityIdentifier: "showcase-banner-\(tone)",
            actionTitle: action,
            onAction: action == nil ? nil : {},
            onDismiss: isClosable ? {} : nil
        )
    }

    // MARK: Toasts

    private func toast(_ feedback: ActionFeedback) -> some View {
        AgentsHomeViewController(store: store)
            .environment(toastGround)
            .overlay(alignment: .bottom) {
                PocketIonToast(feedback: feedback, language: lang, showsClose: false, onAction: {}, onDismiss: {})
                    .padding(.horizontal, PocketIonSpec.Distance.edge)
                    .padding(.bottom, PocketIonToastLayer.bottomPadding(above: toastGround.home))
            }
    }

    // MARK: Suggestions

    private func aboveComposer<List: View>(@ViewBuilder list: () -> List) -> some View {
        VStack(spacing: PocketIonSpec.Distance.inline) {
            Spacer(minLength: 0)
            list()
            RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
                .frame(height: 104)
        }
        .padding(PocketIonSpec.Distance.edge)
    }

    private var slashList: some View {
        SlashCommandAutocompletePopupView(
            commands: popup == .slash ? Array(SlashCommandItem.allCommands.prefix(9)) : [],
            query: popup == .slashEmpty ? "zzz" : "",
            language: lang,
            isLoading: popup == .slashLoading,
            onSelect: { _ in },
            onDismiss: {}
        )
    }

    private var mentionList: some View {
        MentionAutocompletePopupView(
            query: popup == .mentionEmpty ? "zzz" : "rate",
            candidates: popup == .mention || popup == .mentionOffline ? Self.candidates : [],
            isCloudSession: false,
            isSearchingHostFiles: popup == .mentionLoading,
            hostDisplayName: "MacBook Pro",
            hostSearchUnsupportedMessage: nil,
            hostSearchErrorMessage: popup == .mentionOffline ? "MacBook Pro is offline" : nil,
            language: lang,
            onSelectCandidate: { _ in },
            onRetryHostSearch: {},
            onDismiss: {}
        )
    }

    // MARK: Made-up data

    private static let diagram = "graph TD\n  A[Phone] --> B[Relay]\n  B --> C[Computer]"

    private static let candidates: [ContextCandidateItem] = [
        ContextCandidateItem(
            id: "file-1", category: .files, title: "RateLimiter.swift",
            subtitle: "Sources/Sample/Limits", chipLabel: "RateLimiter.swift"
        ),
        ContextCandidateItem(
            id: "file-2", category: .files, title: "RateLimiterTests.swift",
            subtitle: "Tests/SampleTests/Limits/WithAVeryLongFolderNameThatDoesNotFitOnOneLine",
            chipLabel: "RateLimiterTests.swift"
        ),
        ContextCandidateItem(
            id: "folder-1", category: .folder, title: "Limits",
            subtitle: "Sources/Sample/Limits", chipLabel: "Limits"
        ),
    ]

    private static let table: MarkdownTableData = {
        let rows = (1...30).map { row in
            ["Region \(row)", "\(row * 13) ms", "\(row * 21) ms", "\(row * 34) ms", "Within the limit"]
        }
        return MarkdownTableData(
            headers: ["Region", "p50", "p90", "p99", "Note"].map { [.text($0)] },
            alignments: [.leading, .trailing, .trailing, .trailing, .leading],
            rows: rows.map { $0.map { [.text($0)] } }
        )
    }()

    private static let longText: LongTextCard = {
        let paragraph = "The limiter counts requests in windows of one minute. When a window is full, the next request waits "
            + "until the window moves on, and the caller is told how long that takes."
        return LongTextCard(
            index: 0,
            text: (1...24).map { "\($0). \(paragraph)" }.joined(separator: "\n\n"),
            title: "How the rate limiter decides which request has to wait",
            size: LongTextSize(count: 840, unit: .words),
            layout: .prose
        )
    }()

    private static let pictures: [ImagePreviewItem] = [
        ("Dashboard after the change.png", UIColor.systemTeal),
        ("Dashboard before the change.png", UIColor.systemIndigo),
        ("Sketch.png", UIColor.systemOrange),
    ].enumerated().map { index, picture in
        let size = CGSize(width: 900, height: 600)
        let data = UIGraphicsImageRenderer(size: size).pngData { context in
            picture.1.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            UIColor.white.withAlphaComponent(0.7).setFill()
            for bar in 0..<6 {
                context.fill(CGRect(x: 90 + bar * 125, y: 480 - bar * 60, width: 80, height: 60 + bar * 60))
            }
        }
        return ImagePreviewItem(id: "showcase-\(index)", title: picture.0, mimeType: "image/png", binaryData: data)
    }
}
