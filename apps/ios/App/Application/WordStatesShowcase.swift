import SwiftUI
import AntigravityData

/// `--ui-showcase word-states --word-state <scene>`: pages in the states that name a computer or say what went wrong.
/// `--word-computer <name>` changes the computer's name; an empty one is a computer whose name isn't known.
struct WordStatesShowcase: View {
    private let scene: WordStateScene
    private let computer: String
    @State private var store: AntigravitySessionStore

    init(arguments: [String] = ProcessInfo.processInfo.arguments) {
        let scene = Self.value(after: "--word-state", in: arguments).flatMap(WordStateScene.init(rawValue:)) ?? .pluginsOffline
        let computer = Self.value(after: "--word-computer", in: arguments) ?? "Studio Mac"
        self.scene = scene
        self.computer = computer == "none" ? "" : computer
        _store = State(initialValue: .makeWordStatesStore(
            scene,
            computer: computer == "none" ? "" : computer,
            language: DebugSceneFactory.launchLanguageOverride(arguments: arguments)
        ))
    }

    private static func value(after name: String, in arguments: [String]) -> String? {
        guard let index = arguments.firstIndex(of: name), arguments.indices.contains(index + 1) else { return nil }
        return arguments[index + 1]
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        page
            .environment(\.appLanguage, lang)
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    @ViewBuilder
    private var page: some View {
        switch scene {
        case .pluginsOffline, .pluginsNotPaired, .pluginsCloud, .pluginsSignIn, .pluginsNoInternet, .pluginsFailed,
             .pluginsUnsupported, .pluginsEmpty, .pluginsWaiting:
            CustomizationsSettingsView(store: store, scope: .global)
        case .pluginsSearch:
            CustomizationsSettingsView(store: store, scope: .global, initialSearchQuery: "payments")
        case .automationsNotPaired, .automationsWaiting, .automationsOffline, .automationsFailed:
            AutomationsViewController(store: store)
        case .automationRun:
            AutomationDetailView(store: store, automationId: store.automations.first?.id)
        case .changesOld:
            oldChanges
        case .changesNone:
            noChanges
        case .planEmpty, .planWithoutText:
            ImplementationPlanReviewViewController(store: store)
        case .artifactUnknown, .artifactNotebook:
            RichArtifactViewerSheet(store: store, artifactPath: WordStateScene.artifactPath)
        case .pictureFailed:
            FullScreenImagePreviewSheet(
                items: [ImagePreviewItem(id: "picture", title: "chart.png", hostResourceURI: "file:///Users/dev/chart.png")],
                store: store
            )
        case .versions:
            versions
        case .versionGuide:
            versionGuide
        case .permissionsComputer:
            PermissionsSheetView(store: store, isRemoteOverride: false, isGlobalSettings: true)
        case .permissionsConversation:
            PermissionsSheetView(store: store, isRemoteOverride: false, conversationCascadeId: store.activeCascadeId)
        case .permissionsCloud:
            PermissionsSheetView(store: store, isRemoteOverride: true, isGlobalSettings: true)
        case .automationCard:
            automationCard
        case .sideQuestion:
            SideQuestionSheetView(store: store)
        case .projectOffline, .projectComputer:
            CreateProjectSheetView(store: store)
        case .approvals:
            approvals
        case .chatNotLoaded:
            CascadeChatViewController(store: store)
        case .pairingFailed, .pairingWithoutSignIn:
            AntigravityWelcomeView(store: store)
        }
    }

    private var approvals: some View {
        ScrollView {
            VStack(spacing: PocketIonSpacing.s12) {
                ForEach(WordStateScene.approvalSteps, id: \.stepIndex) { step in
                    if let requested = step.requestedInteraction {
                        StepInlineApprovalCardView(store: store, step: step, requested: requested, presentationStyle: .inlineCard)
                    }
                }
            }
            .padding(PocketIonSpacing.s12)
        }
    }

    // MARK: - Changes

    private let failures = [
        DiffLoadFailure(kind: .auth, detail: ""),
        DiffLoadFailure(kind: .auth, detail: "", listFailure: SheetListFailure(kind: .signIn, isHostRefusal: false)),
        DiffLoadFailure(kind: .unsupported, detail: ""),
        DiffLoadFailure(kind: .other, detail: "")
    ]

    private var oldChanges: some View {
        ScrollView {
            VStack(spacing: PocketIonSpacing.s12) {
                DiffSyncStrip(computer: computer, lang: lang)
                ForEach(Array(failures.enumerated()), id: \.offset) { _, failure in
                    DiffRefreshFailedBanner(failure: failure, store: store, computer: computer, lang: lang, onRetry: {})
                }
                DiffLoadingCard(lang: lang)
                DiffLinesLoadingRows(isLoading: true, computer: computer, lang: lang, isShowing: .constant(true), onRetry: {})
            }
            .padding(PocketIonSpacing.s12)
        }
    }

    private var noChanges: some View {
        ScrollView {
            VStack(spacing: PocketIonSpacing.s8) {
                ForEach(Array(failures.enumerated()), id: \.offset) { _, failure in
                    DiffLoadFailureView(
                        store: store,
                        failure: DiffLoadFailure(
                            kind: failure.kind,
                            detail: failure.kind == .auth ? "" : PocketIonComputerWords.didntAnswer(computer, lang),
                            listFailure: failure.listFailure
                        ),
                        computer: computer,
                        lang: lang,
                        onRetry: {}
                    )
                }
                PocketIonStateCard.noChangedFiles(lang)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
        }
    }

    // MARK: - Automations

    @ViewBuilder
    private var automationCard: some View {
        if let item = store.automations.first {
            ScrollView {
                InChatAutomationCardView(item: item, store: store, lang: lang)
                    .padding(PocketIonSpacing.s12)
            }
            .pageNow()
        }
    }

    // MARK: - Versions

    private var assessments: [DesktopCompatibilityAssessment] {
        let actions: [DesktopCompatibilityAction] = [
            .recommendDesktopUpgrade(serverVersion: "2.36.0", missingCapabilities: []),
            .recommendDesktopUpgrade(serverVersion: nil, missingCapabilities: [.gitVcs, .workspaceFileSearch]),
            .requireDesktopUpgrade(serverVersion: "2.31.0", minRequiredVersion: "2.34.0"),
            .recommendMobileUpgrade(serverVersion: "2.50.0", latestAppVersion: "0.2.0", triggerError: "unknown field in response"),
            .verifyBothSides(serverVersion: nil, errorSummary: PocketIonComputerWords.didntAnswer(computer, lang))
        ]
        return actions.map { action in
            var protocolError: String?
            if case let .recommendMobileUpgrade(_, _, error) = action { protocolError = error }
            return DesktopCompatibilityAssessment(
                action: action,
                serverVersion: "2.36.0",
                range: .current,
                dismissKey: nil,
                activeProtocolError: protocolError
            )
        }
    }

    private var versions: some View {
        ScrollView {
            VStack(spacing: PocketIonSpacing.s12) {
                ForEach(Array(assessments.enumerated()), id: \.offset) { _, assessment in
                    DesktopCompatBannerView(
                        assessment: assessment,
                        hostName: computer,
                        lang: lang,
                        onOpenGuide: {},
                        onRetry: {},
                        onDismiss: {}
                    )
                }
            }
            .padding(PocketIonSpacing.s12)
        }
    }

    private var versionGuide: some View {
        ScrollView {
            ForEach([1, 3], id: \.self) { index in
                DesktopCompatUpdateGuideSheet(
                    assessment: assessments[index],
                    hostName: computer,
                    appVersion: "0.0.1",
                    lang: lang,
                    onRetryCheck: {},
                    onCopied: {}
                )
            }
        }
    }
}
