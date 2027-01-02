import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

@MainActor
extension AntigravitySessionStore {
    func selectedDeviceTitle(_ lang: AppLanguage) -> String {
        switch selectedHostScope {
        case .antigravityCloud: return PocketIonWords.cloud(lang)
        case .localHost(let id, let fallback):
            return resolvedHostName(forInstanceUuid: id, fallback: fallback)
        case .allHosts:
            if showsCloudOnly { return PocketIonWords.cloud(lang) }
            if showsAllComputers { return PocketIonWords.allComputers(lang) }
            return PocketIonComputerWords.label(activeHost.hostname, lang)
        }
    }

    /// The capsule says All computers. With one paired computer the scope is `.allHosts` too, and the capsule says its name.
    var showsAllComputers: Bool {
        selectedHostScope == .allHosts && !showsCloudOnly && hasPairedBackend && pairedLocalHosts.count > 1
    }

    /// The one computer a sentence like "… is offline" is about, also while all computers are shown.
    var selectedComputerName: String {
        switch selectedHostScope {
        case .antigravityCloud: return PocketIonWords.cloud(.english)
        case .localHost(let id, let fallback): return resolvedHostName(forInstanceUuid: id, fallback: fallback)
        case .allHosts: return activeHost.hostname
        }
    }

    /// Why there is no connection. The note itself is English, is compared by the app, and carries codes.
    func connectionErrorReason(_ lang: AppLanguage) -> String {
        hasPairedBackend
            ? PocketIonConnectionErrorWords.reason(
                connectionErrorText,
                isDeviceNetworkReachable: isDeviceNetworkReachable,
                requiresCloudSignIn: isCloudReauthRequired,
                lang
            )
            : PocketIonConnectionErrorWords.pairing(
                connectionErrorText,
                computer: activeHost.hostname,
                isDeviceNetworkReachable: isDeviceNetworkReachable,
                lang
            )
    }

    var isSelectedDeviceCloud: Bool {
        selectedHostScope == .antigravityCloud || (selectedHostScope == .allHosts && showsCloudOnly)
    }

    var selectedDeviceStatusSlot: PocketIonAccentSlot {
        shownHostStatus(for: selectedHostScope).hostStatusSlot()
    }
}

/// State `UE01_AGENTS_HOME`: Minimalist New Conversation Home (`docs/ue/ios/Main.png`).
/// - Top bar: Left sidebar trigger (`btn-sidebar`), centered Host Switcher capsule (`host-switcher-pill`),
///   right Global Search trigger (`btn-global-search`).
/// - Center: Dynamic hero greeting (`Welcome back, <name>.`, or nameless fallback) + subtle subtitle (`Your personal dev agent`).
/// - Bottom: Compact amber `Needs approval` banner (when an agent awaits approval) + docked outer
///   project/branch selector wrapping `ChatComposerView`.
public struct AgentsHomeViewController: View {
    @Bindable public var store: AntigravitySessionStore

    public var onSelectTab: ((ShellTab) -> Void)?
    public var onOpenSidebar: (() -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenContextMenuPreview: (() -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenSettings: (() -> Void)?

    public typealias HostFilterTarget = AgentsHostFilterScope

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(LaunchMotion.self) private var launch: LaunchMotion?
    @Environment(PocketIonToastGround.self) private var toastGround: PocketIonToastGround?
    private let initialShowGlobalSearch: Bool
    @State private var homeListOrder: [String] = []
    @State private var activeHomeSheet: HomeModalSheet?
    @State private var conversationDialog: HomeConversationDialog?
    @State private var pendingOpenConversationId: String? = nil
    @State private var pendingOpenGoogleSignIn: Bool = false
    @State private var hasTriggeredInitialGlobalSearch: Bool = false
    @GestureState private var isWaitingCardPressed: Bool = false
    /// Isolated per-keystroke Home draft & autocomplete state so typing/deleting in the composer
    /// never invalidates `AgentsHomeViewController.body`, the top bar, or the project selector bar.
    @State private var draftState: HomeDraftUIState
    /// What the lists show while `Approve all` or `Mark all read` is at work.
    @State private var presentation = HomeListPresentation()

    /// The three lists for one pass of `body`. The store's lists (`live…`) give the numbers; the rows on
    /// screen can stay a moment longer, until they leave together after `Approve all` or `Mark all read`.
    private struct HomeListsSnapshot {
        let waiting: [CascadeSummary]
        let liveWaiting: [CascadeSummary]
        let unread: [CascadeSummary]
        let liveUnread: [CascadeSummary]
        let isUnreadRead: Bool
        let running: [CascadeSummary]
        let liveRunning: [CascadeSummary]
        let budget: HomeSectionRowBudget
        let count: Int
        let layoutKey: HomeListsLayoutKey
    }

    /// Everything that changes the height of the lists. Only a change here folds or opens them.
    private struct HomeListsLayoutKey: Equatable {
        let waiting: [String]
        let unread: [String]
        let running: [String]
        let hasMoreWaiting: Bool
        let hasMoreUnread: Bool
        let hasMoreRunning: Bool
    }

    private enum HomeModalSheet: String, Identifiable {
        case globalSearch
        case displayOptions
        case contextMenu
        case googleSignIn
        case pendingApprovals
        case unreadConversations
        case runningConversations
        case branchPicker
        case projectPicker

        var id: String { rawValue }
    }

    private enum HomeListSection {
        case waiting
        case unread
        case running
    }

    public init(
        store: AntigravitySessionStore,
        initialShowGlobalSearch: Bool = false,
        onSelectTab: ((ShellTab) -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenContextMenuPreview: (() -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil
    ) {
        self.store = store
        self.initialShowGlobalSearch = initialShowGlobalSearch
        self.onSelectTab = onSelectTab
        self.onOpenSidebar = onOpenSidebar
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
        self.onOpenConversation = onOpenConversation
        self.onOpenSettings = onOpenSettings
        self._draftState = State(initialValue: HomeDraftUIState(draft: store.homeDraft))
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var selectedHost: AgentsHostFilterScope {
        store.selectedHostScope
    }

    private var usesLiveStoreData: Bool {
        !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
    }

    private var isHomePullToRefreshEnabled: Bool {
        usesLiveStoreData && store.hasPairedBackend
    }

    private var waitingApprovalConversations: [CascadeSummary] {
        store.waitingApprovalSummaries(for: selectedHost, applyHostScope: usesLiveStoreData)
    }

    private var unreadHomeConversations: [CascadeSummary] {
        store.unreadHomeSummaries(for: selectedHost, applyHostScope: usesLiveStoreData)
    }

    private var runningHomeConversations: [CascadeSummary] {
        store.runningHomeSummaries(for: selectedHost, applyHostScope: usesLiveStoreData)
    }

    private var homeGreetingEyebrow: String {
        if let name = store.homeGreetingDisplayName, !name.isEmpty {
            return lang.t("Welcome back, \(name)", "欢迎回来，\(name)")
        }
        return lang.t("Welcome back", "欢迎回来")
    }

    /// What a waiting conversation asks for. Its mark and its words both come from here.
    private enum HomeAsk {
        case question
        case command
        case page
        case other

        var symbolName: String {
            switch self {
            case .question: "bubble.left.fill"
            case .command: "terminal.fill"
            case .page: "globe"
            case .other: "checkmark.shield.fill"
            }
        }

        func words(_ lang: AppLanguage) -> String {
            switch self {
            case .question: lang.t("Answer a question", "回答问题")
            case .command: lang.t("Run a command", "运行命令")
            case .page: lang.t("Open a page", "打开页面")
            case .other: lang.t("Review request", "查看请求")
            }
        }
    }

    private func ask(of item: BatchApprovalItem?) -> HomeAsk {
        guard let item else { return .other }
        if item.isQuestionOnly { return .question }
        if item.isCommandPreview { return .command }
        return item.opensPage ? .page : .other
    }

    private func approvalActionPreviewText(for summary: CascadeSummary, item: BatchApprovalItem?) -> String {
        let action = ask(of: item).words(lang)
        return item?.isQuestionOnly == false && item?.riskLevel == .high ? action + lang.t(" · risky", " · 高风险") : action
    }

    private func approvalSubtitle(
        for summary: CascadeSummary,
        item: BatchApprovalItem?,
        failureReason: String?
    ) -> (subtitle: TimedText, spoken: String?) {
        let place = homeRowPlace(for: summary)
        if let connectionLost = store.connectionLostText(for: summary, lang) {
            if store.approvalNeedsCheck(summary.cascadeId) {
                return (TimedText([connectionLost], nil, lang), nil)
            }
            let detail = approvalActionPreviewText(for: summary, item: item)
            if let place {
                let prefix = HomeListActionLabel.whatOffline(place, language: lang)
                let spoken = lang.t("\(prefix), \(detail)", "\(prefix)，\(detail)")
                return (TimedText([prefix, detail], nil, lang), spoken)
            }
            return (TimedText([detail], summary.updatedAt, lang), nil)
        }
        if store.approvalNeedsCheck(summary.cascadeId) {
            let progress = store.approvalCheckProgress(summary.cascadeId)
            return (TimedText([progress.text(lang, computer: store.computerName(of: summary, lang))], nil, lang), nil)
        }
        if let failureReason {
            return (TimedText([[PocketIonConversationState.failed.word(lang), failureReason]
                .compactMap { $0?.isEmpty == false ? $0 : nil }
                .joined(separator: " · ")], nil, lang), nil)
        }
        let isUnverified = store.approvalSyncCoordinator
            .activePendingApprovals(cascadeId: summary.cascadeId)
            .contains(where: \.isStaleUnverified)
        let action = approvalActionPreviewText(for: summary, item: item)
        if isUnverified {
            return (TimedText([lang.t("\(action) · Verifying status", "\(action) · 正在核对状态")], nil, lang), nil)
        }
        if let place {
            return (TimedText([action, place], nil, lang), nil)
        }
        return (TimedText([action], summary.updatedAt, lang), nil)
    }

    /// Mark, words and tone of a waiting row.
    private func approvalPicture(for summary: CascadeSummary, failureReason: String? = nil) -> HomeApprovalPicture {
        let item = store.buildBatchApprovalItems(for: [summary]).first
        let line = approvalSubtitle(for: summary, item: item, failureReason: failureReason)
        return HomeApprovalPicture(
            summary: summary,
            symbolName: ask(of: item).symbolName,
            subtitle: line.subtitle,
            spokenSubtitle: line.spoken,
            isRisky: item?.riskLevel == .high
                && item?.isQuestionOnly == false
                && !store.approvalNeedsCheck(summary.cascadeId)
        )
    }

    /// True only when at least one failed-send conversation is actually visible in the drawer
    /// under the active host scope and archive filter, preventing phantom/orphan red dots.
    private var hasVisibleFailedSendInActiveScope: Bool {
        guard !store.lastFailedSendByCascadeId.isEmpty else { return false }
        let archivedOnly = store.displayOptions.archivedOnly
        return store.summaries.contains { summary in
            guard store.lastFailedSendByCascadeId[summary.cascadeId] != nil else { return false }
            guard !store.isUnsentLocalNewConversation(summary.cascadeId) else { return false }
            guard archivedOnly ? summary.isArchived : !summary.isArchived else { return false }
            return !usesLiveStoreData || store.summaryMatchesHostScope(summary)
        }
    }

    private var projectChoice: HomeProjectChoice {
        HomeProjectChoice(store: store)
    }

    private var selectableProjects: [ProjectWorkspace] {
        projectChoice.projects
    }

    private var isExplicitNoProjectSelected: Bool {
        projectChoice.isNoProjectPicked
    }

    private var resolvedSelectedProject: ProjectWorkspace? {
        projectChoice.selected
    }

    private var isSelectedProjectCloud: Bool {
        projectChoice.isCloud
    }

    private func syncSelectedProjectWithLiveStore() {
        if usesLiveStoreData {
            store.reconcileSelectedProjectForCurrentHostScope()
            return
        }
        if AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId) {
            let normalized = AntigravityCloudDetector.noProjectDisplayName
            if store.selectedProjectId != normalized {
                store.selectedProjectId = normalized
            }
            if !store.selectedWorkspaceUri.isEmpty {
                store.selectedWorkspaceUri = ""
            }
            return
        }
        if let resolved = resolvedSelectedProject {
            if store.selectedProjectId.isEmpty {
                store.selectedProjectId = resolved.id
            }
            if store.selectedWorkspaceUri != resolved.workspaceUri {
                store.selectedWorkspaceUri = resolved.workspaceUri
            }
        }
    }

    private func dismissHomeKeyboard() {
        #if canImport(UIKit)
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        #endif
    }

    private func syncHomePeriodicBranchRefresh() {
        guard !store.isVerificationMode,
              let project = resolvedSelectedProject,
              project.runtime != .cloud,
              !project.isNoProject,
              !project.workspaceUri.isEmpty,
              !AntigravityCloudDetector.isCloudWorkspaceURI(project.workspaceUri) else {
            store.stopPeriodicRepoBranchRefresh()
            return
        }
        let targetUuid: String? = {
            if let origin = project.originInstanceUuid, !origin.isEmpty {
                return origin
            }
            if case let .localHost(id, _) = selectedHost, !id.isEmpty, id != "unpaired", id != "auto" {
                return id
            }
            return nil
        }()
        store.startPeriodicRepoBranchRefresh(
            repoUri: project.workspaceUri,
            instanceUuidOverride: targetUuid,
            interval: RepoBranchesSnapshot.defaultPeriodicRefreshInterval,
            immediateIfStale: true
        )
    }

    public var body: some View {
        let selectedProject = resolvedSelectedProject
        let isCloud = selectedProject.map { $0.runtime == .cloud }
            ?? (selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected))
        let mentionWorkspaceUri: String = {
            if isExplicitNoProjectSelected { return "" }
            if let ws = selectedProject?.workspaceUri, !ws.isEmpty { return ws }
            return store.selectedWorkspaceUri
        }()
        let resolvedProjectSlug: String = {
            if isExplicitNoProjectSelected {
                return AntigravityCloudDetector.noProjectDisplayName
            }
            return selectedProject?.id
                ?? (store.isVerificationMode ? "ledger-svc" : AntigravityCloudDetector.noProjectDisplayName)
        }()
        let isAutocompleteOpen = draftState.isAutocompletePopupVisible
        let lists = homeListsSnapshot

        VStack(spacing: 0) {
            // Main Home Canvas: Hero + Active `Needs you` & `Running` solid grouped cards (Boards 018, 019, 026).
            // Avoid wrapping the docked composer in a `GeometryReader` + fixed-frame `ZStack`
            // so SwiftUI's native keyboard safe-area avoidance keeps the composer above the keyboard.
            ZStack {
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture {
                        dismissHomeKeyboard()
                    }
                    .accessibilityHidden(true)

                ScrollView(.vertical, showsIndicators: false) {
                    VStack(spacing: PocketIonSpacing.s16) {
                        homeStatusBanners

                        homeGreetingAndLists(lists)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, TopBarPolicy.contentTop())
                    .padding(.bottom, PocketIonSpacing.s16)
                    .antigravityReadableContentWidth()
                    .antigravityPullToRefreshStyle(isEnabled: isHomePullToRefreshEnabled)
                }
                .scrollBounceBehavior(isHomePullToRefreshEnabled ? .always : .basedOnSize, axes: .vertical)
                .antigravityRefreshable(isEnabled: isHomePullToRefreshEnabled) {
                    await store.refreshFromHomePull()
                }
                .antigravitySoftVerticalScrollEdges()
                .antigravityDismissKeyboardOnTap(isEnabled: !isAutocompleteOpen)
                .overlay(alignment: .bottom) {
                    LinearGradient(
                        stops: [
                            .init(color: AntigravityTheme.canvasObsidian.opacity(0.0), location: 0.0),
                            .init(color: AntigravityTheme.canvasObsidian.opacity(0.62), location: 0.55),
                            .init(color: AntigravityTheme.canvasObsidian, location: 1.0)
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                    .frame(height: PocketIonSpacing.s12)
                    .allowsHitTesting(false)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity)
            .clipped()
            .coordinateSpace(.named(LaunchSpace.viewport))
            .onGeometryChange(for: CGFloat.self) { proxy in
                proxy.size.height
            } action: { newHeight in
                guard newHeight > 1 else { return }
                draftState.latestCanvasHeight = newHeight
                if draftState.isAutocompletePopupVisible,
                   abs(draftState.canvasHeight - newHeight) > 1 {
                    draftState.canvasHeight = newHeight
                }
            }
            .overlay(alignment: .bottom) {
                let mentionInstanceUuidOverride: String? = {
                    if let origin = selectedProject?.originInstanceUuid, !origin.isEmpty {
                        return origin
                    }
                    if case let .localHost(id, _) = selectedHost, !id.isEmpty {
                        return id
                    }
                    return nil
                }()
                let mentionHostDisplayName: String? = {
                    if let hostName = selectedProject?.hostName, !hostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        return hostName
                    }
                    if case let .localHost(_, name) = selectedHost, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        return name
                    }
                    return store.activeHost.hostname
                }()
                HomeAutocompleteOverlay(
                    store: store,
                    draftState: draftState,
                    isSelectedProjectCloud: isCloud,
                    mentionWorkspaceUri: mentionWorkspaceUri,
                    instanceUuidOverride: mentionInstanceUuidOverride,
                    hostDisplayName: mentionHostDisplayName,
                    language: lang,
                    onDismissKeyboard: dismissHomeKeyboard
                )
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                if !isAutocompleteOpen {
                    HomeComposerProjectSelectorBarView(
                        store: store,
                        onOpenProjectPicker: {
                            dismissHomeKeyboard()
                            activeHomeSheet = .projectPicker
                        },
                        onOpenBranchPicker: {
                            dismissHomeKeyboard()
                            activeHomeSheet = .branchPicker
                        }
                    )
                    .padding(.top, PocketIonSpacing.s8)
                }

                HomeComposerDockSection(
                    store: store,
                    draftState: draftState,
                    isSelectedProjectCloud: isCloud,
                    resolvedProjectSlug: resolvedProjectSlug,
                    language: lang
                )
            }
            .padding(.horizontal, HomeListMetrics.edge)
            .padding(.top, PocketIonSpacing.s2)
            .padding(.bottom, PocketIonSpacing.s8)
            .antigravityReadableContentWidth()
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                guard let toastGround, abs(toastGround.home - newHeight) > 1 else { return }
                toastGround.home = newHeight
            }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            homeBar
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Also behind the keyboard: its top corners are round and show what is under them.
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("agents-home-screen")
        .pageNow()
        .onAppear {
            syncSelectedProjectWithLiveStore()
            syncHomePeriodicBranchRefresh()
            if initialShowGlobalSearch && !hasTriggeredInitialGlobalSearch {
                hasTriggeredInitialGlobalSearch = true
                DispatchQueue.main.async {
                    activeHomeSheet = .globalSearch
                }
            }
        }
        .task { await presentation.becomeSettled(after: launch) }
        .onChange(of: lists.liveUnread.isEmpty) { _, isEmpty in
            // Undo, or a new reply while the dots go out.
            if !isEmpty { presentation.endReadEarly() }
        }
        .onChange(of: store.selectedHostScope) { _, _ in
            if activeHomeSheet == .pendingApprovals
                || activeHomeSheet == .unreadConversations
                || activeHomeSheet == .runningConversations {
                activeHomeSheet = nil
            }
            // Clear transient approval UI state from the previous host scope so Host A's rows/errors
            // never bleed into Host B.
            presentation.hostChanged()
            // Live `store.selectHostScope(_:)` already reconciles the selected project synchronously;
            // avoid running a duplicate `UserDefaults` decode & project scan on the same frame.
            if !usesLiveStoreData {
                syncSelectedProjectWithLiveStore()
            }
            syncHomePeriodicBranchRefresh()
        }
        .onChange(of: store.activeHost.instanceId) { _, _ in
            if !usesLiveStoreData {
                syncSelectedProjectWithLiveStore()
            }
            syncHomePeriodicBranchRefresh()
        }
        .onChange(of: store.projects.map { "\($0.id):\($0.runtime.rawValue):\($0.originInstanceUuid ?? ""):\($0.hostName)" }) { _, _ in
            syncSelectedProjectWithLiveStore()
            syncHomePeriodicBranchRefresh()
        }
        .onChange(of: store.selectedProjectId) { _, newProjectId in
            if AntigravityCloudDetector.isExplicitNoProjectSelection(newProjectId) {
                if !store.selectedWorkspaceUri.isEmpty {
                    store.selectedWorkspaceUri = ""
                }
            } else if let matched = selectableProjects.first(where: { $0.id == newProjectId }) {
                if store.selectedWorkspaceUri != matched.workspaceUri {
                    store.selectedWorkspaceUri = matched.workspaceUri
                }
            } else if newProjectId.isEmpty {
                syncSelectedProjectWithLiveStore()
            }
            syncHomePeriodicBranchRefresh()
        }
        .modifier(HomeConversationDialogs(store: store, dialog: $conversationDialog, isFront: activeHomeSheet == nil))
        .sheet(item: $activeHomeSheet, onDismiss: {
            if let cid = pendingOpenConversationId {
                pendingOpenConversationId = nil
                triggerOpenConversation(cid)
            } else if pendingOpenGoogleSignIn {
                pendingOpenGoogleSignIn = false
                activeHomeSheet = .googleSignIn
            }
        }) { modal in
            switch modal {
            case .globalSearch:
                GlobalSearchSheet(
                    store: store,
                    onSelectConversation: { cid in
                        pendingOpenConversationId = cid
                        activeHomeSheet = nil
                    },
                    onSelectProject: { slug in
                        activeHomeSheet = nil
                        store.selectProject(slug)
                    },
                    onDismiss: {
                        activeHomeSheet = nil
                    }
                )

            case .displayOptions:
                DisplayOptionsSheetView(store: store, onDismiss: { activeHomeSheet = nil })

            case .projectPicker:
                HomeProjectPickerSheet(store: store, onDismiss: { activeHomeSheet = nil })

            case .contextMenu:
                ConversationContextPreviewMenu(store: store, onDismiss: { activeHomeSheet = nil })

            case .googleSignIn:
                let targetURL = store.lastScannedRelayURL.isEmpty
                    ? store.activeHost.endpointURL.absoluteString
                    : store.lastScannedRelayURL
                CloudRelaySignInSheet(
                    targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
                    clearExistingSession: store.shouldClearCookiesOnNextCloudReauth,
                    hostDisplayName: store.signInComputerName(relayURL: targetURL),
                    onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                        let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                            scannedInput: targetURL,
                            webViewFinalURL: finalURL
                        )
                        store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                        activeHomeSheet = nil
                        Task {
                            _ = await store.connectCloudRelay(
                                relayURLString: effectiveURL,
                                sessionCookie: cookieHeader,
                                authUser: detectedAuthUser,
                                relayApiKey: detectedRelayApiKey,
                                ignoreCachedRelayApiKey: (detectedRelayApiKey?.isEmpty == false)
                            )
                        }
                    },
                    onDismiss: {
                        activeHomeSheet = nil
                    }
                )

            case .pendingApprovals:
                homeListSheet(section: .waiting)
            case .unreadConversations:
                homeListSheet(section: .unread)
            case .runningConversations:
                homeListSheet(section: .running)

            case .branchPicker:
                if let activeProject = resolvedSelectedProject {
                    let currentSelection = store.homeBranchSelectionByProjectId[activeProject.id]
                    let initialBranch = currentSelection?.branchName
                        ?? store.cachedRepoBranches(
                            forRepoUri: activeProject.workspaceUri,
                            instanceUuid: activeProject.originInstanceUuid
                        )?.currentBranchName
                        ?? activeProject.defaultBranchName
                    HomeBranchPickerSheet(
                        store: store,
                        project: activeProject,
                        initialSelectedBranch: initialBranch,
                        initialCreateNewWorktree: currentSelection?.createNewWorktree ?? false,
                        onSelect: { chosenBranch, createWorktree in
                            store.setHomeBranchSelection(
                                projectId: activeProject.id,
                                branchName: chosenBranch,
                                createNewWorktree: createWorktree
                            )
                            activeHomeSheet = nil
                        },
                        onDismiss: {
                            activeHomeSheet = nil
                        }
                    )
                } else {
                    Color.clear
                        .onAppear { activeHomeSheet = nil }
                }
            }
        }
        .onDisappear {
            presentation.viewDisappeared()
            store.stopPeriodicRepoBranchRefresh()
        }
    }

    // MARK: - Page Bar (Board 018/019: sidebar, the computer's capsule, search)

    private var homeBar: some View {
        PocketIonPageBar(
            titleStaysInBar: true,
            keepsButtonsBesideSystemBar: true,
            backdropFadeHeight: 0
        ) {
            // A view of its own, so unrelated Home updates (summaries, draft edits, composer height)
            // never rebuild or diff `UIMenu`.
            HomeHostSwitcherMenuView(
                store: store,
                onOpenGoogleSignIn: {
                    activeHomeSheet = .googleSignIn
                },
                onOpenSettings: onOpenSettings
            )
        } leading: {
            AntigravityGlassIconButton(
                systemImage: "sidebar.left",
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                accessibilityLabel: lang.t("Open sidebar", "打开侧边栏"),
                accessibilityIdentifier: PocketIonAccessibilityID.Home.sidebarButton
            ) {
                if let onOpenSidebar {
                    onOpenSidebar()
                } else {
                    withAnimation(AntigravityMotion.drawerOpen()) {
                        store.isSidebarPresented = true
                    }
                }
            }
        } trailing: {
            AntigravityGlassIconButton(
                systemImage: "magnifyingglass",
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                accessibilityLabel: PocketIonWords.searchConversations(lang),
                accessibilityIdentifier: "btn-global-search"
            ) {
                activeHomeSheet = .globalSearch
            }
        }
        // Over the finished bar: inside its glass group iOS 26 draws the button's glass above the dot.
        .overlay(alignment: .topLeading) {
            if hasVisibleFailedSendInActiveScope {
                failedSendDot
            }
        }
    }

    /// At the top right corner of the sidebar button.
    private var failedSendDot: some View {
        Color.clear
            .frame(width: PocketIonSpec.Button.bar, height: PocketIonSpec.Button.bar)
            .overlay(alignment: .topTrailing) {
                Circle()
                    .fill(PocketIonAccentSlot.coral.swatchColor)
                    .frame(width: 8, height: 8)
                    .padding(PocketIonSpacing.s2)
                    .background(AntigravityTheme.canvasObsidian, in: Circle())
                    .padding(.top, 1)
                    .padding(.trailing, 1)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(PocketIonWords.couldntSend(lang))
                    .accessibilityIdentifier("sidebar-trigger-failed-dot")
            }
            .padding(.leading, PocketIonSpec.Distance.edge)
            .padding(.top, (PocketIonSpec.Bar.height - PocketIonSpec.Button.bar) / 2)
            .allowsHitTesting(false)
    }

    // MARK: - Home Hero & Active Status Cards (Boards 018, 019, 026)

    @ViewBuilder
    private var homeStatusBanners: some View {
        if store.isInteractiveDemoMode {
            Button {
                Task {
                    await store.exitInteractiveDemoMode()
                }
            } label: {
                PocketIonGroupedCard {
                    HomeListRow(
                        title: lang.t("Offline demo · Sample data", "离线演示 · 示例数据"),
                        note: PocketIonWords.pairComputer(lang),
                        minHeight: HomeListMetrics.moreRowHeight
                    ) {
                        HomeDotMark(color: PocketIonAccentSlot.ionBlue.swatchColor)
                    }
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("home-demo-mode-banner")
        }

        if store.shouldShowHomeCloudReauthBanner {
            googleSessionExpiredBanner
        }
    }

    private var homeListsSnapshot: HomeListsSnapshot {
        let liveWaiting = waitingApprovalConversations
        let liveUnread = unreadHomeConversations
        let liveRunning = runningHomeConversations
        let isUnreadRead = liveUnread.isEmpty && !presentation.heldUnread.isEmpty
        let waitingOfflineIds = Set(
            liveWaiting.compactMap { store.connectionLostText(for: $0, lang) != nil ? $0.cascadeId : nil }
        )
        let waiting = presentation.displayedWaiting(liveWaiting, offlineIds: waitingOfflineIds)
        let unread = isUnreadRead ? presentation.heldUnread : liveUnread
        let running = presentation.displayedRunning(liveRunning)
        let budget = HomeSectionRowBudget.allocate(
            needsYouCount: waiting.count,
            unreadCount: unread.count,
            runningCount: running.count
        )
        return HomeListsSnapshot(
            waiting: waiting,
            liveWaiting: liveWaiting,
            unread: unread,
            liveUnread: liveUnread,
            isUnreadRead: isUnreadRead,
            running: running,
            liveRunning: liveRunning,
            budget: budget,
            count: (waiting.isEmpty ? 0 : 1) + (unread.isEmpty ? 0 : 1) + (running.isEmpty ? 0 : 1),
            layoutKey: HomeListsLayoutKey(
                waiting: waiting.prefix(budget.needsYouLimit).map(\.cascadeId),
                unread: unread.prefix(budget.unreadLimit).map(\.cascadeId),
                running: running.prefix(budget.runningLimit).map(\.cascadeId),
                hasMoreWaiting: waiting.count > budget.needsYouLimit,
                hasMoreUnread: unread.count > budget.unreadLimit,
                hasMoreRunning: running.count > budget.runningLimit
            )
        )
    }

    /// The greeting over the lists: small with two or more of them, large with one or none.
    private func homeGreetingAndLists(_ lists: HomeListsSnapshot) -> some View {
        let isMotionOn = !store.isVerificationMode && presentation.isSettled
        let isEmpty = lists.count == 0
        let moveAnimation: Animation? = isMotionOn && !reduceMotion
            ? .spring(
                response: PocketIonSpec.Motion.Spring.greetingResponse,
                dampingFraction: PocketIonSpec.Motion.Spring.greetingDamping
            )
            : nil

        return VStack(spacing: 0) {
            // Follow the scroll viewport without feeding keyboard motion back into Home state.
            if isEmpty {
                Color.clear
                    .containerRelativeFrame(.vertical) { height, _ in
                        max(48, (height - 200) * 0.42) - HomeGreetingGeometry.largeTop - TopBarPolicy.contentTop()
                    }
                    .allowsHitTesting(false)
            }

            HomeGreetingStack(
                isCompact: lists.count >= 2,
                isMotionOn: isMotionOn,
                delay: presentation.isLeaving ? HomeListMotion.leaveDuration : 0,
                hello: homeGreetingEyebrow,
                title: lang.t("I’m PocketIon, your Personal Dev Agent.", "我是 PocketIon，你的个人助理。")
            ) {
                homeLists(lists, isMotionOn: isMotionOn)
            }
        }
        .padding(.bottom, isEmpty ? PocketIonSpacing.s24 : 0)
        .animation(moveAnimation, value: isEmpty)
    }

    private func homeLists(_ lists: HomeListsSnapshot, isMotionOn: Bool) -> some View {
        let foldAnimation: Animation? = isMotionOn && !reduceMotion
            ? HomeListMotion.fold(afterLeave: presentation.isLeaving)
            : nil
        let transition = homeListTransition

        return VStack(alignment: .leading, spacing: HomeListMetrics.blockGap) {
            if !lists.waiting.isEmpty {
                homeNeedsYouSection(lists.waiting, live: lists.liveWaiting, rowLimit: lists.budget.needsYouLimit)
                    .transition(transition)
            }
            if !lists.unread.isEmpty {
                homeUnreadSection(
                    lists.unread,
                    liveCount: lists.liveUnread.count,
                    isRead: lists.isUnreadRead,
                    rowLimit: lists.budget.unreadLimit,
                    rowsAbove: min(lists.waiting.count, lists.budget.needsYouLimit)
                )
                .transition(transition)
            }
            if !lists.running.isEmpty {
                homeRunningSection(lists.running, live: lists.liveRunning, rowLimit: lists.budget.runningLimit)
                    .transition(transition)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(foldAnimation, value: lists.layoutKey)
    }

    private var homeListTransition: AnyTransition {
        HomeListMotion.transition(
            reduceMotion: reduceMotion,
            isStill: store.isVerificationMode,
            isSettled: presentation.isSettled
        )
    }

    private var isHomeRingAnimated: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    private var homeRowDivider: some View {
        PocketIonInsetDivider(leadingInset: HomeListMetrics.textLeading)
    }

    /// Per-item split of Needs you rows into Now (reachable approvable), Later (offline approvable),
    /// and Other (questions or `approvalNeedsCheck`), plus button state and prioritized offline reason.
    private struct WaitingApprovalBreakdown {
        let now: [CascadeSummary]
        let later: [CascadeSummary]
        let other: [CascadeSummary]
        let offlineIds: Set<String>
        let button: HomeApproveButtonState
        let offlineReason: HomeApproveOfflineReason?
        let hasAnyReachable: Bool
    }

    private func isSignInNeeded(for summary: CascadeSummary) -> Bool {
        if store.isCloudReauthRequired
            && (store.isSummaryCloudRuntime(summary) || store.activeHost.channel == .cloudRelay) {
            return true
        }
        if let hostId = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
           !hostId.isEmpty {
            return store.hostSyncHealthTracker.snapshot(hostId: hostId).authInvalidated
        }
        return false
    }

    private func waitingApprovalBreakdown(in summaries: [CascadeSummary]) -> WaitingApprovalBreakdown {
        var now: [CascadeSummary] = []
        var later: [CascadeSummary] = []
        var other: [CascadeSummary] = []
        var offlineIds = Set<String>()

        for summary in summaries {
            let isOffline = store.connectionLostText(for: summary, lang) != nil
            if isOffline { offlineIds.insert(summary.cascadeId) }
            if store.isWaitingConversationQuestionOnly(summary) || store.approvalNeedsCheck(summary.cascadeId) {
                other.append(summary)
            } else if isOffline {
                later.append(summary)
            } else {
                now.append(summary)
            }
        }

        let button = HomeListActionLabel.approveButton(
            now: now.count,
            later: later.count,
            other: other.count,
            language: lang
        )

        let offlineReason: HomeApproveOfflineReason?
        if later.isEmpty {
            offlineReason = nil
        } else {
            let needsSignIn = later.contains { isSignInNeeded(for: $0) }
            var seenHostKeys = Set<String>()
            var offlineComputerNames: [String?] = []
            for summary in later {
                let key: String
                let name: String?
                if store.isSummaryCloudRuntime(summary) {
                    key = "cloud"
                    name = PocketIonWords.cloud(lang)
                } else {
                    let trimmedId = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let resolved = store.computerName(of: summary, lang)
                    key = trimmedId.isEmpty ? "name:\(resolved.lowercased())" : "id:\(trimmedId)"
                    name = resolved
                }
                if seenHostKeys.insert(key).inserted {
                    offlineComputerNames.append(name)
                }
            }
            offlineReason = HomeListActionLabel.offlineReason(
                isNetworkReachable: store.isDeviceNetworkReachable,
                needsSignIn: needsSignIn,
                offlineComputerNames: offlineComputerNames
            )
        }

        let hasAnyReachable = summaries.contains { !offlineIds.contains($0.cascadeId) }
        return WaitingApprovalBreakdown(
            now: now,
            later: later,
            other: other,
            offlineIds: offlineIds,
            button: button,
            offlineReason: offlineReason,
            hasAnyReachable: hasAnyReachable
        )
    }

    /// The solid or off button of Needs you, on Home and at full width in its sheet.
    @ViewBuilder
    private func homeApproveButton(
        live: [CascadeSummary],
        breakdown: WaitingApprovalBreakdown,
        isWide: Bool,
        inSheet: Bool
    ) -> some View {
        if breakdown.button.isVisible || presentation.isBatchOnScreen {
            let isOff = breakdown.button.isOff && !presentation.isBatchOnScreen
            let idleLabel = breakdown.button.label ?? PocketIonWords.approveAll(lang)
            let offReasonShort = isOff ? breakdown.offlineReason?.shortText(lang) : nil
            HomeApproveButton(
                progress: presentation.progress,
                isBatchOnScreen: presentation.isBatchOnScreen,
                idleLabel: idleLabel,
                isEnabled: !presentation.isBatchInFlight,
                isOff: isOff,
                offReason: offReasonShort,
                isWide: isWide,
                language: lang,
                accessibilityIdentifier: isWide ? "btn-approve-all-sheet" : "btn-approve-all-home"
            ) {
                dismissHomeKeyboard()
                if isOff, let reason = breakdown.offlineReason {
                    triggerOffApproveTap(reason: reason, inSheet: inSheet)
                } else {
                    triggerOneTapApproveAll(live)
                }
            }
            .onChange(of: breakdown.button.isOff) { _, nowOff in
                if !nowOff { presentation.offApproveThrottle.reset() }
            }
        }
    }

    /// `summaries`: the rows on screen. `live`: the store's list, for the numbers and the button.
    private func homeNeedsYouSection(
        _ summaries: [CascadeSummary],
        live: [CascadeSummary],
        rowLimit: Int
    ) -> some View {
        let breakdown = waitingApprovalBreakdown(in: live)
        let visibleItems = Array(summaries.prefix(rowLimit))
        let overflowRows = Array(summaries.dropFirst(visibleItems.count))
        let overflowCount = overflowRows.count
        let overflowOfflineCount = overflowRows.filter { store.connectionLostText(for: $0, lang) != nil }.count
        let title = PocketIonWords.needsYou(lang)
        let countColor = breakdown.hasAnyReachable ? PocketIonAccentSlot.amber.textColor : AntigravityTheme.inkMuted

        return VStack(alignment: .leading, spacing: HomeListMetrics.blockGap) {
            HomeListHead(
                title: title,
                count: live.count,
                countColor: countColor,
                accessibilityLabel: lang.t("\(title), \(live.count)", "\(title)，\(live.count)"),
                accessibilityIdentifier: "banner-needs-approval-count"
            ) {
                homeApproveButton(live: live, breakdown: breakdown, isWide: false, inSheet: false)
            }

            PocketIonGroupedCard {
                ForEach(Array(visibleItems.enumerated()), id: \.element.id) { index, summary in
                    homeNeedsYouRow(
                        summary,
                        isFirst: index == 0,
                        isAnimated: isHomeRingAnimated,
                        launchOrder: index + 1
                    )
                        .transition(homeListTransition)
                    if index < visibleItems.count - 1 || overflowCount > 0 {
                        homeRowDivider.transition(homeListTransition)
                    }
                }

                if overflowCount > 0 {
                    homeDisclosure(
                        count: overflowCount,
                        section: .waiting,
                        order: summaries,
                        hiddenApprovals: presentation.approvals.isEmpty
                            ? []
                            : overflowRows.compactMap { presentation.approvals[$0.cascadeId] },
                        offlineCount: overflowOfflineCount
                    )
                    .transition(homeListTransition)
                    .accessibilityIdentifier("btn-see-all-approvals")
                }
            }
            .clipped()
            .simultaneousGesture(
                DragGesture(minimumDistance: 0)
                    .updating($isWaitingCardPressed) { _, state, _ in
                        state = true
                    }
            )
            .onChange(of: isWaitingCardPressed) { _, pressed in
                if pressed {
                    presentation.beginWaitingTouchHold(order: summaries.map(\.cascadeId))
                } else {
                    presentation.endWaitingTouchHold()
                }
            }
        }
    }

    /// `launchOrder`: the row's place among the marks an ion of the launch lands on. Nil in a sheet.
    private func homeNeedsYouRow(
        _ summary: CascadeSummary,
        isFirst: Bool,
        isAnimated: Bool,
        launchOrder: Int? = nil
    ) -> some View {
        let cid = summary.cascadeId
        let approval = presentation.approvals[cid]
        let isConnectionLost = store.connectionLostText(for: summary, lang) != nil
        let isTryingHost = store.displaySyncState(for: summary) == .reconnecting
            || store.shownHostStatus(for: selectedHost).state == .trying
        let failureReason = approval == nil && !isConnectionLost ? presentation.failureReasons[cid] : nil
        // While an ask is on its way its row keeps the words it had at the tap.
        let picture = approval?.picture ?? approvalPicture(for: summary, failureReason: failureReason)
        let tone: PocketIonAccentSlot = failureReason != nil || picture.isRisky ? .coral : .amber
        let isMutedLater = isConnectionLost && approval == nil && !isTryingHost
        let trailing: HomeNeedsYouRow.Trailing = {
            // A host that is gone cannot be asked. It is checked by itself once it is back.
            if approval != nil || isConnectionLost { return .chevron }
            if store.approvalNeedsCheck(cid) {
                return store.approvalCheckProgress(cid).isChecking ? .checking : .checkStatus
            }
            return failureReason != nil ? .retry : .chevron
        }()

        return HomeNeedsYouRow(
            title: store.displayTitle(for: summary),
            subtitle: picture.subtitle,
            spokenSubtitle: picture.spokenSubtitle,
            symbolName: picture.symbolName,
            color: isMutedLater ? AntigravityTheme.inkMuted : tone.textColor,
            subtitleColor: isMutedLater ? AntigravityTheme.inkMuted : tone.textColor,
            approval: approval,
            trailing: trailing,
            isAnimated: isAnimated,
            language: lang,
            cascadeId: cid,
            openIdentifier: isFirst ? "banner-needs-approval" : "home-needs-you-\(cid)",
            launchOrder: launchOrder,
            onOpen: { triggerOpenConversation(cid) },
            onCheck: { Task { await store.requestApprovalCheck(cid) } },
            onRetry: { triggerRetrySingleApproval(summary) }
        )
        .modifier(
            HomeConversationRowMenu(
                store: store,
                summary: summary,
                placeLabel: homePlaceLabel(for: summary),
                dialog: $conversationDialog
            )
        )
    }

    /// The computer a conversation runs on, or the cloud.
    private func homePlaceLabel(for summary: CascadeSummary) -> String {
        if store.isSummaryCloudRuntime(summary) { return PocketIonWords.cloud(lang) }
        return PocketIonComputerWords.label(summary.originHostName, lang)
    }

    /// The same for a row's second line. Nil where the capsule says it already.
    private func homeRowPlace(for summary: CascadeSummary) -> String? {
        let isElsewhere = selectedHost == .allHosts && !store.isSelectedDeviceCloud && store.isSummaryCloudRuntime(summary)
        return store.showsAllComputers || isElsewhere ? homePlaceLabel(for: summary) : nil
    }

    private func announceForVoiceOver(_ message: String) {
        #if canImport(UIKit)
        guard UIAccessibility.isVoiceOverRunning else { return }
        UIAccessibility.post(notification: .announcement, argument: message)
        #endif
    }

    /// Off button tap: explains why via a throttled 6 s toast (not in sheet), always announces on
    /// VoiceOver double tap, and silently re-probes the computer without ever auto-approving.
    private func triggerOffApproveTap(reason: HomeApproveOfflineReason, inSheet: Bool) {
        let spokenSentence = reason.toastText(lang)
        if !inSheet {
            let nowSeconds = ProcessInfo.processInfo.systemUptime
            if presentation.offApproveThrottle.shouldShowToast(reason: reason, nowSeconds: nowSeconds) {
                let action: ActionFeedbackAction? = reason.needsSignIn
                    ? ActionFeedbackAction(
                        id: "approve_offline_sign_in",
                        labelEn: PocketIonWords.signInToGoogle(.english),
                        labelZh: PocketIonWords.signInToGoogle(.zhHans)
                    )
                    : nil
                let feedback = ActionFeedback(
                    kind: .notice,
                    textEn: reason.toastText(.english),
                    textZh: reason.toastText(.zhHans),
                    action: action,
                    tone: .neutral,
                    autoDismissMilliseconds: ActionFeedback.autoDismissNoticeMilliseconds,
                    needs: .nothing
                )
                let onAction: (@MainActor () -> Void)? = reason.needsSignIn
                    ? { @MainActor in activeHomeSheet = .googleSignIn }
                    : nil
                store.postActionFeedback(feedback, onAction: onAction)
            } else {
                // Visual toast is throttled for 30 s, but VoiceOver double tap says the sentence every time.
                announceForVoiceOver(spokenSentence)
            }
        } else {
            // In the sheet the reason stands over the button (no toast); VoiceOver still reads on tap.
            announceForVoiceOver(spokenSentence)
        }

        if !store.isVerificationMode,
           store.hasPairedBackend,
           store.isDeviceNetworkReachable,
           !reason.needsSignIn {
            Task { @MainActor in
                await store.reconnectNow(userInitiated: false)
            }
        }
    }

    private func triggerOneTapApproveAll(_ summaries: [CascadeSummary]) {
        guard !presentation.isBatchInFlight, !presentation.isBatchOnScreen else { return }
        let offlineIds = Set(summaries.compactMap { store.connectionLostText(for: $0, lang) != nil ? $0.cascadeId : nil })
        let nowSummaries = summaries.filter {
            !offlineIds.contains($0.cascadeId)
                && !store.isWaitingConversationQuestionOnly($0)
                && !store.approvalNeedsCheck($0.cascadeId)
        }
        let items = store.buildBatchApprovalItems(for: nowSummaries)
            .filter { !$0.isQuestionOnly && !store.approvalNeedsCheck($0.cascadeId) }
        let targets = items.map { $0.toTarget() }
        guard !targets.isEmpty else { return }

        let targetIds = Set(targets.map(\.cascadeId))
        let batch = presentation.beginBatch(
            nowSummaries.filter { targetIds.contains($0.cascadeId) }.map { approvalPicture(for: $0) },
            total: targets.count,
            order: presentation.displayedWaiting(summaries, offlineIds: offlineIds).map(\.cascadeId)
        )
        let start = ContinuousClock.now
        presentation.runBatch(batch: batch) {
            var approvedCount = 0
            var reachableFailedCount = 0
            _ = await store.resolveBatchApprovals(targets, maxConcurrency: 4) { cid, outcome in
                let isDroppedHost = store.summaries.first { $0.cascadeId == cid }
                    .map { store.connectionLostText(for: $0, lang) != nil } ?? false
                switch outcome {
                case .approved:
                    approvedCount += 1
                case .failed, .changed:
                    if !isDroppedHost { reachableFailedCount += 1 }
                case .checking, .skippedQuestion:
                    break
                }
                settleApproval(cid, outcome: outcome, batch: batch, countsInBatch: true)
            }
            guard !Task.isCancelled, presentation.endRequests(batch: batch, allApproved: approvedCount == targets.count) else {
                return
            }
            if reachableFailedCount == 0 ? approvedCount > 0 : true {
                AntigravityHaptics.ended(worked: reachableFailedCount == 0, since: start)
            }
            let remainingCount = waitingApprovalConversations.count
            if approvedCount > 0, remainingCount > 0 {
                announceForVoiceOver(
                    HomeListActionLabel.batchPartialAnnouncement(
                        approved: approvedCount,
                        remaining: remainingCount,
                        language: lang
                    )
                )
            }
            await presentation.leave(batch: batch, isButtonBatch: true)
        }
    }

    private func triggerRetrySingleApproval(_ summary: CascadeSummary) {
        let cid = summary.cascadeId
        guard presentation.approvals[cid] == nil,
              store.connectionLostText(for: summary, lang) == nil else { return }
        let items = store.buildBatchApprovalItems(for: [summary]).filter { !$0.isQuestionOnly }
        guard let target = items.first?.toTarget() else { return }

        let live = waitingApprovalConversations
        let offlineIds = Set(live.compactMap { store.connectionLostText(for: $0, lang) != nil ? $0.cascadeId : nil })
        let batch = presentation.beginRetry(
            approvalPicture(for: summary),
            order: presentation.displayedWaiting(live, offlineIds: offlineIds).map(\.cascadeId)
        )
        let start = ContinuousClock.now
        Task { @MainActor in
            let outcome = await store.resolveBatchApprovalItem(target)
            guard presentation.isCurrentBatch(batch) else { return }
            settleApproval(cid, outcome: outcome, batch: batch, countsInBatch: false)
            switch outcome {
            case .approved:
                AntigravityHaptics.ended(worked: true, since: start)
                await presentation.leave(batch: batch, isButtonBatch: false)
            // The first time was felt with the others.
            case .failed, .changed, .checking, .skippedQuestion:
                break
            }
        }
    }

    /// One answer: the row's mark becomes a check, or the row is itself again, with Retry when it failed
    /// on a reachable computer (a computer that dropped mid-batch stays grey Later without Retry).
    private func settleApproval(
        _ cid: String,
        outcome: BatchApprovalItemOutcome,
        batch: Int,
        countsInBatch: Bool
    ) {
        let summary = store.summaries.first { $0.cascadeId == cid }
        let isDroppedHost = summary.map { store.connectionLostText(for: $0, lang) != nil } ?? false
        let failure: String?
        let isOpen: Bool
        switch outcome {
        case .approved:
            failure = nil
            isOpen = false
        case .failed(let rawReason):
            failure = isDroppedHost ? nil : AntigravitySessionStore.conciseBatchApprovalFailureReason(
                rawReason,
                computer: summary.map { store.computerName(of: $0, lang) },
                lang,
                isCloudRelay: store.isOverRelay
            )
            isOpen = true
        case .changed:
            failure = isDroppedHost ? nil : lang.t("The request has changed", "请求已变化")
            isOpen = true
        case .checking, .skippedQuestion:
            failure = nil
            isOpen = true
        }
        // The mark of an approved row moves by itself; the other rows change their right side.
        withAnimation(isOpen && !reduceMotion ? .easeInOut(duration: 0.25) : nil) {
            presentation.settle(cid, batch: batch, failure: failure, isOpen: isOpen, countsInBatch: countsInBatch)
        }
    }

    /// `isRead`: Mark all read was tapped. The rows stay while their dots go out from the top.
    private func homeUnreadSection(
        _ summaries: [CascadeSummary],
        liveCount: Int,
        isRead: Bool,
        rowLimit: Int,
        rowsAbove: Int
    ) -> some View {
        let visibleUnread = Array(summaries.prefix(rowLimit))
        let overflowCount = summaries.count - visibleUnread.count
        let title = PocketIonConversationState.unread.voice(lang) ?? ""

        return VStack(alignment: .leading, spacing: HomeListMetrics.blockGap) {
            HomeListHead(
                title: title,
                count: liveCount,
                countColor: PocketIonAccentSlot.emerald.textColor,
                accessibilityLabel: lang.t("\(title), \(liveCount)", "\(title)，\(liveCount)"),
                accessibilityIdentifier: "home-unread-count"
            ) {
                HomeMarkReadButton(
                    isRead: isRead,
                    language: lang,
                    accessibilityIdentifier: "btn-mark-all-read-home"
                ) {
                    dismissHomeKeyboard()
                    presentation.beginRead(
                        summaries,
                        marks: visibleUnread.count + (overflowCount > 0 ? 1 : 0),
                        reduceMotion: reduceMotion
                    )
                    store.markHomeUnreadAsReadWithUndo(summaries)
                }
            }

            PocketIonGroupedCard {
                ForEach(Array(visibleUnread.enumerated()), id: \.element.id) { index, summary in
                    homeUnreadRow(
                        summary,
                        inSheet: false,
                        isRead: isRead,
                        index: index,
                        launchOrder: rowsAbove + index + 1
                    )
                        .transition(homeListTransition)
                    if index < visibleUnread.count - 1 || overflowCount > 0 {
                        homeRowDivider.transition(homeListTransition)
                    }
                }
                if overflowCount > 0 {
                    homeDisclosure(
                        count: overflowCount,
                        section: .unread,
                        order: summaries,
                        isRead: isRead,
                        index: visibleUnread.count
                    )
                    .transition(homeListTransition)
                    .accessibilityIdentifier("home-unread-overflow")
                }
            }
            .clipped()
        }
        .task(id: visibleUnread.map(\.cascadeId)) {
            let visibleIds = visibleUnread.map(\.cascadeId)
            guard !store.isVerificationMode,
                  !visibleIds.isEmpty,
                  store.hasPairedBackend || store.isLiveBackendConnected else {
                return
            }
            try? await Task.sleep(nanoseconds: 150_000_000)
            guard !Task.isCancelled else { return }
            store.requestPreloadForVisibleConversations(visibleIds)
        }
    }

    private func homeUnreadRow(
        _ summary: CascadeSummary,
        inSheet: Bool,
        isRead: Bool = false,
        index: Int = 0,
        launchOrder: Int? = nil
    ) -> some View {
        let isError = summary.status == .error
        let dotColor = (isError ? PocketIonAccentSlot.coral : .emerald).swatchColor
        return Button {
            triggerOpenConversation(summary.cascadeId)
        } label: {
            HomeListRow(
                title: store.displayTitle(for: summary),
                subtitle: TimedText([HomeRowLine.unread(summary, place: homeRowPlace(for: summary), lang)], nil, lang),
                subtitleColor: isError ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkSecondary,
                time: RowTime(id: summary.cascadeId, at: summary.updatedAt, language: lang, leading: PocketIonSpacing.s12)
            ) {
                HomeDotMark(color: dotColor, isOut: isRead, index: index)
                    .launchMark(color: dotColor, order: launchOrder, kind: .dot)
            }
        }
        .buttonStyle(.pocketIonRow)
        .modifier(HomeConversationRowMenu(store: store, summary: summary, placeLabel: homePlaceLabel(for: summary), dialog: $conversationDialog))
        .accessibilityIdentifier(inSheet ? "sheet-unread-\(summary.cascadeId)" : "home-unread-\(summary.cascadeId)")
    }

    private func homeRunningSection(
        _ summaries: [CascadeSummary],
        live: [CascadeSummary],
        rowLimit: Int
    ) -> some View {
        let visibleRunning = Array(summaries.prefix(rowLimit))
        let title = PocketIonConversationState.running.voice(lang) ?? ""

        return VStack(alignment: .leading, spacing: HomeListMetrics.blockGap) {
            HomeListHead(
                title: title,
                count: live.count,
                countColor: AntigravityTheme.inkMuted,
                accessibilityLabel: lang.t("\(title), \(live.count)", "\(title)，\(live.count)"),
                accessibilityIdentifier: "home-running-count"
            ) {
                EmptyView()
            }

            PocketIonGroupedCard {
                ForEach(Array(visibleRunning.enumerated()), id: \.element.id) { index, summary in
                    homeRunningRow(summary, isAnimated: isHomeRingAnimated)
                        .transition(homeListTransition)
                    if index < visibleRunning.count - 1 || summaries.count > visibleRunning.count {
                        homeRowDivider.transition(homeListTransition)
                    }
                }
                if summaries.count > visibleRunning.count {
                    homeDisclosure(
                        // Counts up while asks go through, before their rows are here.
                        count: live.count - visibleRunning.count,
                        section: .running,
                        order: live,
                        showsRunningRing: summaries.dropFirst(rowLimit).contains {
                            store.homeRunningRowState(for: $0).showsRing
                        }
                    )
                    .transition(homeListTransition)
                    .accessibilityIdentifier("home-running-overflow")
                }
            }
            .clipped()
        }
    }

    private func homeRunningRow(_ summary: CascadeSummary, isAnimated: Bool) -> some View {
        let rowState = store.homeRunningRowState(for: summary)
        let work: String = {
            if summary.isBackgroundWorking {
                let bgCount = summary.effectiveRunningBackgroundTaskCount
                let bgLabel = bgCount == 1
                    ? lang.t("1 task running", "1 个后台任务运行中")
                    : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
                return bgLabel
            }
            let focus = store.stepsByCascadeId[summary.cascadeId]?.reversed()
                .prefix(while: { $0.type != .userInput }).compactMap(\.focusUpdate).first
            return CascadeSummary.work(in: focus ?? summary.statusSubtitle, lang)
        }()
        let place = homeRowPlace(for: summary)

        let subtitle = TimedText(summary.updatedAt, lang) { ago in
            rowState.subtitle(relativeTime: ago ?? "", language: lang) ?? HomeRowLine.running(work, place: place)
        }

        let start = rowState.showsElapsedTime ? store.turnStartedAt(forCascadeId: summary.cascadeId) : nil

        return Button {
            triggerOpenConversation(summary.cascadeId)
        } label: {
            HomeListRow(
                title: store.displayTitle(for: summary),
                subtitle: subtitle,
                time: RowTime(id: summary.cascadeId, runningSince: start, language: lang, leading: PocketIonSpacing.s12)
            ) {
                HomeRunningMark(
                    showsRing: rowState.showsRing,
                    isAnimated: isAnimated
                )
            }
        }
        .buttonStyle(.pocketIonRow)
        .modifier(HomeConversationRowMenu(store: store, summary: summary, placeLabel: homePlaceLabel(for: summary), dialog: $conversationDialog))
        .accessibilityIdentifier("home-running-\(summary.cascadeId)")
    }

    /// `N more …`: opens the whole list. Its mark goes with the asks or dots behind it.
    private func homeDisclosure(
        count: Int,
        section: HomeListSection,
        order: [CascadeSummary],
        hiddenApprovals: [HomeApprovalRow] = [],
        offlineCount: Int = 0,
        showsRunningRing: Bool = true,
        isRead: Bool = false,
        index: Int = 0
    ) -> some View {
        let waitingOverflow = section == .waiting
            ? HomeListActionLabel.waitingOverflow(total: count, offline: offlineCount, language: lang)
            : nil
        let title: String = switch section {
        case .waiting: waitingOverflow?.primary ?? PocketIonWords.moreWaiting(count, lang)
        case .unread: lang.t("\(count) more unread", "还有 \(count) 项未读")
        case .running: lang.t("\(count) more running", "还有 \(count) 项运行中")
        }
        let targetSheet: HomeModalSheet = switch section {
        case .waiting: .pendingApprovals
        case .unread: .unreadConversations
        case .running: .runningConversations
        }
        return Button {
            dismissHomeKeyboard()
            homeListOrder = order.map(\.cascadeId)
            activeHomeSheet = targetSheet
        } label: {
            HomeListRow(
                title: title,
                titleSuffix: waitingOverflow?.offlineSuffix,
                minHeight: HomeListMetrics.moreRowHeight,
                isChevronVisible: hiddenApprovals.isEmpty
            ) {
                switch section {
                case .waiting:
                    HomeHiddenApprovalsMark(
                        approvals: hiddenApprovals,
                        isAnimated: isHomeRingAnimated,
                        dotColor: waitingOverflow?.isAllOffline == true
                            ? AntigravityTheme.inkMuted
                            : PocketIonAccentSlot.amber.swatchColor
                    )
                case .unread:
                    HomeDotMark(color: PocketIonAccentSlot.emerald.swatchColor, isOut: isRead, index: index)
                case .running:
                    HomeRunningMark(
                        showsRing: showsRunningRing,
                        isAnimated: isHomeRingAnimated,
                        size: PocketIonSpec.Ring.inline,
                        tint: AntigravityTheme.inkSecondary
                    )
                }
            }
        }
        .buttonStyle(.plain)
        .allowsHitTesting(!isRead)
    }

    @ViewBuilder
    private func homeWaitingSheetPinned(
        live: [CascadeSummary],
        breakdown: WaitingApprovalBreakdown
    ) -> some View {
        VStack(spacing: PocketIonSpacing.s8) {
            if !presentation.isBatchOnScreen,
               let reason = breakdown.offlineReason,
               !breakdown.later.isEmpty {
                let note = reason.sheetNote(
                    laterCount: breakdown.later.count,
                    hasNow: !breakdown.now.isEmpty,
                    lang
                )
                if reason.needsSignIn {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Text(note)
                            .pocketIonFont(.footnote, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .multilineTextAlignment(.center)
                        Button {
                            pendingOpenGoogleSignIn = true
                            activeHomeSheet = nil
                        } label: {
                            Text(PocketIonWords.signInToGoogle(lang))
                                .pocketIonFont(.footnoteSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityIdentifier("btn-waiting-sheet-sign-in")
                    }
                    .accessibilityIdentifier("waiting-sheet-offline-reason")
                } else {
                    Text(note)
                        .pocketIonFont(.footnote, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("waiting-sheet-offline-reason")
                }
            }
            homeApproveButton(live: live, breakdown: breakdown, isWide: true, inSheet: true)
        }
    }

    private func homeListSheet(section: HomeListSection) -> some View {
        let live: [CascadeSummary] = switch section {
        case .waiting: waitingApprovalConversations
        case .unread: unreadHomeConversations
        case .running: runningHomeConversations
        }
        let breakdown = section == .waiting ? waitingApprovalBreakdown(in: live) : nil
        // The same rows as on Home: asks that go through stay until they leave together.
        let source = section == .waiting
            ? presentation.displayedWaiting(live, offlineIds: breakdown?.offlineIds ?? [])
            : live
        let ranks = Dictionary(homeListOrder.enumerated().map { ($1, $0) }, uniquingKeysWith: min)
        let rows = source.sorted { (ranks[$0.cascadeId] ?? Int.max) < (ranks[$1.cascadeId] ?? Int.max) }
        let ids = rows.map(\.cascadeId)
        let title: String = switch section {
        case .waiting: PocketIonWords.needsYou(lang)
        case .unread: PocketIonConversationState.unread.voice(lang) ?? ""
        case .running: PocketIonConversationState.running.voice(lang) ?? ""
        }
        let closeId: String = switch section {
        case .waiting: "btn-close-approvals-sheet"
        case .unread: "btn-close-unread-sheet"
        case .running: "btn-close-running-sheet"
        }
        let sheetId: String = switch section {
        case .waiting: "home-pending-approvals-sheet"
        case .unread: "home-unread-sheet"
        case .running: "home-running-sheet"
        }

        let header = PocketIonSheetHeader.title("\(title) · \(live.count)")
        let identifiers = PocketIonSheetIdentifiers(close: closeId)
        let close = { activeHomeSheet = nil }

        return Group {
            if section == .waiting, let breakdown {
                PocketIonModalSheet(
                    .list,
                    header: header,
                    identifiers: identifiers,
                    onClose: close,
                    showsPinned: breakdown.button.isVisible || presentation.isBatchOnScreen
                ) {
                    homeListRows(rows, section: section)
                } pinned: {
                    homeWaitingSheetPinned(live: live, breakdown: breakdown)
                }
            } else {
                PocketIonModalSheet(.list, header: header, identifiers: identifiers, onClose: close) {
                    homeListRows(rows, section: section)
                }
            }
        }
        .accessibilityIdentifier(sheetId)
        .modifier(HomeConversationDialogs(store: store, dialog: $conversationDialog))
        .onChange(of: ids, initial: true) { _, new in
            if new.isEmpty { activeHomeSheet = nil }
            else if new != homeListOrder { homeListOrder = new }
        }
        .pageNow()
    }

    private func homeListRows(_ rows: [CascadeSummary], section: HomeListSection) -> some View {
        let ids = rows.map(\.cascadeId)
        return PocketIonSheetSection {
            ForEach(rows, id: \.cascadeId) { summary in
                Group {
                    switch section {
                    case .waiting:
                        homeNeedsYouRow(summary, isFirst: false, isAnimated: !store.isVerificationMode)
                    case .unread:
                        homeUnreadRow(summary, inSheet: true)
                    case .running:
                        homeRunningRow(summary, isAnimated: !store.isVerificationMode)
                    }
                }
                .transition(homeListTransition)
                if summary.cascadeId != ids.last {
                    homeRowDivider.transition(homeListTransition)
                }
            }
        }
        .animation(
            reduceMotion || store.isVerificationMode
                ? nil
                : HomeListMotion.fold(afterLeave: presentation.isLeaving),
            value: ids
        )
    }

    // MARK: - Isolated Home Composer & Autocomplete Subviews (kept out of root `body`)

    private var googleSessionExpiredBanner: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.statusWaiting)
                Text(lang.t("Google sign-in expired", "Google 登录已过期"))
                    .pocketIonFont(.footnoteSemibold)
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            PocketIonCapsuleButton(
                PocketIonWords.signInToGoogle(lang),
                systemImage: "person.crop.circle.badge.checkmark",
                size: .compact,
                accessibilityIdentifier: "btn-home-google-reauth"
            ) {
                activeHomeSheet = .googleSignIn
            }
        }
        .padding(PocketIonSpacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.statusWaiting.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.32), lineWidth: 1)
        )
        .accessibilityIdentifier("home-google-auth-expired-banner")
    }

    private func triggerOpenConversation(_ id: String) {
        if activeHomeSheet == .pendingApprovals
            || activeHomeSheet == .unreadConversations
            || activeHomeSheet == .runningConversations {
            pendingOpenConversationId = id
            activeHomeSheet = nil
            return
        }
        if let onOpenConversation {
            onOpenConversation(id)
        } else {
            store.selectCascade(id)
        }
    }
}

/// Isolated project + branch bar above `ChatComposerView`, so that picking one of them doesn't rebuild the whole
/// `AgentsHomeViewController` + `ChatComposerView` tree.
private struct HomeComposerProjectSelectorBarView: View {
    @Bindable var store: AntigravitySessionStore
    var onOpenProjectPicker: () -> Void
    var onOpenBranchPicker: () -> Void

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private func resolvedBranchChipTitle(for project: ProjectWorkspace) -> String {
        let isCloud = project.runtime == .cloud || AntigravityCloudDetector.isCloudWorkspaceURI(project.workspaceUri)
        if let selection = store.homeBranchSelectionByProjectId[project.id] {
            let trimmedBranch = selection.branchName.trimmingCharacters(in: .whitespacesAndNewlines)
            let base = trimmedBranch.isEmpty ? project.defaultBranchName : trimmedBranch
            if !isCloud && selection.createNewWorktree {
                return "\(base) · \(lang.t("new worktree", "新建 Worktree"))"
            }
            return base
        }
        if !isCloud,
           let cached = store.cachedRepoBranches(forRepoUri: project.workspaceUri, instanceUuid: project.originInstanceUuid),
           let liveCurrent = cached.currentBranchName,
           !liveCurrent.isEmpty {
            return liveCurrent
        }
        return project.defaultBranchName
    }

    /// nil: still on its way.
    private func projectTitle(_ choice: HomeProjectChoice) -> String? {
        if let project = choice.selected { return project.name }
        if choice.isNoProjectPicked { return PocketIonWords.noProject(lang) }
        if store.isVerificationMode { return "ledger-svc" }
        return choice.isStillLoading ? nil : PocketIonWords.noProject(lang)
    }

    var body: some View {
        let choice = HomeProjectChoice(store: store)
        let selectedProject = choice.selected
        let isCloud = choice.isCloud

        HomeSelectorPillRowLayout(spacing: PocketIonSpacing.s8) {
            Button {
                onOpenProjectPicker()
            } label: {
                ComposerTargetPill(title: projectTitle(choice), loadingWhat: lang.t("project", "项目")) {
                    ComposerProjectMark(hasProject: selectedProject != nil, isCloud: isCloud)
                }
            }
            .buttonStyle(.plain)
            .accessibilityValue(isCloud ? "cloud" : "local")
            .accessibilityIdentifier("home-project-selector")

            if let activeProject = selectedProject {
                let chipTitle = resolvedBranchChipTitle(for: activeProject)
                Button {
                    onOpenBranchPicker()
                } label: {
                    ComposerTargetPill(title: chipTitle) {
                        PocketIonGlyphView(.branch, side: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("home-branch-selector")
            }
        }
        .composerTargetRow()
    }
}

/// Lays out 1 or 2 horizontal selector capsules (workspace + branch) using
/// `BalancedPillWidthAllocation` so a long branch name never collapses the workspace pill.
struct HomeSelectorPillRowLayout: Layout {
    var spacing: CGFloat = PocketIonSpacing.s8

    func sizeThatFits(
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) -> CGSize {
        guard !subviews.isEmpty else { return .zero }

        let availableWidth = proposal.width
        if subviews.count == 1 {
            let fitted = subviews[0].sizeThatFits(
                ProposedViewSize(width: availableWidth, height: proposal.height)
            )
            return CGSize(
                width: (availableWidth?.isFinite == true ? availableWidth : nil) ?? fitted.width,
                height: fitted.height
            )
        }

        let ideal0 = subviews[0].sizeThatFits(.unspecified)
        let ideal1 = subviews[1].sizeThatFits(.unspecified)

        if let availableWidth, availableWidth.isFinite {
            let alloc = BalancedPillWidthAllocation.allocate(
                availableWidth: Double(availableWidth),
                spacing: Double(spacing),
                primaryIdeal: Double(ideal0.width),
                secondaryIdeal: Double(ideal1.width)
            )
            let size0 = subviews[0].sizeThatFits(
                ProposedViewSize(width: CGFloat(alloc.primary), height: proposal.height)
            )
            let size1 = subviews[1].sizeThatFits(
                ProposedViewSize(width: CGFloat(alloc.secondary), height: proposal.height)
            )
            return CGSize(
                width: availableWidth,
                height: max(size0.height, size1.height)
            )
        }

        return CGSize(
            width: ideal0.width + spacing + ideal1.width,
            height: max(ideal0.height, ideal1.height)
        )
    }

    func placeSubviews(
        in bounds: CGRect,
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) {
        guard !subviews.isEmpty else { return }

        if subviews.count == 1 {
            let fitted = subviews[0].sizeThatFits(
                ProposedViewSize(width: bounds.width, height: bounds.height)
            )
            subviews[0].place(
                at: CGPoint(x: bounds.minX, y: bounds.midY),
                anchor: .leading,
                proposal: ProposedViewSize(width: min(fitted.width, bounds.width), height: bounds.height)
            )
            return
        }

        let ideal0 = subviews[0].sizeThatFits(.unspecified)
        let ideal1 = subviews[1].sizeThatFits(.unspecified)
        let alloc = BalancedPillWidthAllocation.allocate(
            availableWidth: Double(bounds.width),
            spacing: Double(spacing),
            primaryIdeal: Double(ideal0.width),
            secondaryIdeal: Double(ideal1.width)
        )
        let size0 = subviews[0].sizeThatFits(
            ProposedViewSize(width: CGFloat(alloc.primary), height: bounds.height)
        )
        let placedWidth0 = min(size0.width, CGFloat(alloc.primary))
        let remainingForSecond = max(0, bounds.width - spacing - placedWidth0)
        let targetWidth1 = min(ideal1.width, remainingForSecond)
        let size1 = subviews[1].sizeThatFits(
            ProposedViewSize(width: targetWidth1, height: bounds.height)
        )
        let placedWidth1 = min(size1.width, remainingForSecond)

        subviews[0].place(
            at: CGPoint(x: bounds.minX, y: bounds.midY),
            anchor: .leading,
            proposal: ProposedViewSize(width: placedWidth0, height: bounds.height)
        )
        subviews[1].place(
            at: CGPoint(x: bounds.minX + placedWidth0 + spacing, y: bounds.midY),
            anchor: .leading,
            proposal: ProposedViewSize(width: placedWidth1, height: bounds.height)
        )
    }
}

/// Top Host Switcher `Menu` pill. Home updates still re-evaluate this view (its closures are new each
/// time); `HomeHostMenuContent` is what keeps them out of the open menu.
private struct HomeHostSwitcherMenuView: View {
    @Bindable var store: AntigravitySessionStore
    var onOpenGoogleSignIn: () -> Void
    var onOpenSettings: (() -> Void)?

    @Environment(\.displayScale) private var displayScale
    @Environment(\.colorScheme) private var colorScheme

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var selectedHost: AgentsHostFilterScope {
        store.selectedHostScope
    }

    private var pairedLocalHosts: [RemoteHostInstance] {
        store.pairedLocalHosts
    }

    private var selectedHostDisplayName: String { store.selectedDeviceTitle(lang) }

    private var shownStatus: HostStatusShown { store.shownHostStatus(for: selectedHost) }

    private var offlineMenuSummaryText: String {
        let isZh = (lang == .zhHans)
        let reason = ConnectionPowerPolicy.formatConciseOfflineReason(
            isDeviceNetworkReachable: store.isDeviceNetworkReachable,
            requiresCloudSignIn: store.isCloudReauthRequired,
            errorText: store.connectionErrorText,
            isChinese: isZh
        )
        if !store.isDeviceNetworkReachable || store.isCloudReauthRequired {
            return reason
        }
        let remainingSec: Int? = {
            if let nextAt = store.nextReconnectAt {
                return max(0, Int(ceil(nextAt.timeIntervalSinceNow)))
            }
            if case .offlineBackoff(_, let nextRetrySeconds) = store.connectionLifecyclePhase {
                return max(0, Int(ceil(nextRetrySeconds)))
            }
            return nil
        }()
        if let remainingSec {
            let retryLabel = ConnectionPowerPolicy.formatRetryCountdownLabel(
                remainingSeconds: remainingSec,
                isChinese: isZh
            )
            return "\(reason) · \(retryLabel)"
        }
        return reason
    }

    private func isHostSelected(_ target: AgentsHostFilterScope) -> Bool {
        switch (selectedHost, target) {
        case (.allHosts, .allHosts), (.antigravityCloud, .antigravityCloud):
            return true
        case (.localHost(let lhsId, let lhsName), .localHost(let rhsId, let rhsName)):
            if !lhsId.isEmpty && !rhsId.isEmpty {
                return lhsId == rhsId
            }
            return lhsName == rhsName
        default:
            return false
        }
    }

    /// Yields past UIKit's synchronous `UIMenu` tap callback without an artificial 140ms stall,
    /// delegating to a store-owned task so navigating away never drops the host switch.
    private func selectHostScopeAfterMenuCollapse(_ target: AgentsHostFilterScope) {
        guard store.selectedHostScope != target else { return }
        AntigravityHaptics.changed()
        store.scheduleHostScopeSwitchFromMenu(target, entryPoint: .homeMenu)
    }

    private var menuSnapshot: HomeHostMenuSnapshot {
        HomeHostMenuSnapshot(
            isPaired: store.hasPairedBackend,
            offline: shownStatus.state != .offline ? nil : .init(
                hint: offlineMenuSummaryText,
                hostName: store.selectedComputerName,
                needsGoogleSignIn: store.isCloudReauthRequired
            ),
            isAllHostsSelected: isHostSelected(.allHosts),
            isCloudSelected: isHostSelected(.antigravityCloud),
            hosts: store.hasPairedBackend ? pairedLocalHosts.map { menuHost($0) } : [unpairedMenuHost],
            language: lang,
            isDark: colorScheme == .dark,
            displayScale: displayScale
        )
    }

    private func menuHost(_ host: RemoteHostInstance) -> HomeHostMenuSnapshot.Host {
        let target = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
        let shown = store.shownHostStatus(for: target)
        let statusLabel = shown.hostStatusText(lang)
        return .init(
            id: host.instanceId,
            target: target,
            title: host.hostname,
            subtitle: statusLabel,
            accessibilityLabel: "\(host.hostname), \(statusLabel)",
            isOnline: shown.state != .offline,
            isSyncDelayed: shown.state == .delayed,
            isSelected: isHostSelected(target)
        )
    }

    private var unpairedMenuHost: HomeHostMenuSnapshot.Host {
        let name = store.isVerificationMode ? store.activeHost.hostname : PocketIonWords.thisComputer(lang)
        let target = AgentsHostFilterScope.localHost(id: store.activeHost.instanceId, name: name)
        return .init(
            id: store.activeHost.instanceId,
            target: target,
            title: name,
            subtitle: nil,
            accessibilityLabel: "\(name), \(PocketIonWords.online(lang))",
            isOnline: true,
            isSyncDelayed: false,
            isSelected: isHostSelected(target)
        )
    }

    var body: some View {
        Menu {
            HomeHostMenuContent(
                snapshot: menuSnapshot,
                onSelect: selectHostScopeAfterMenuCollapse,
                onPair: {
                    if let onOpenSettings {
                        onOpenSettings()
                    } else {
                        store.activeRoute = .pairingSettings
                    }
                },
                onGoogleSignIn: onOpenGoogleSignIn,
                onReconnect: {
                    Task {
                        await store.reconnectNow(userInitiated: true)
                    }
                }
            )
            .equatable()
        } label: {
            // Keep the `Menu` anchor's horizontal origin and width fixed to the top bar's
            // center slot so live pill text changes ("All Hosts" ↔ "All Hosts · Syncing/Offline")
            // never shift `anchor.frame.origin.x` and drag UIKit's open `UIMenu` left/right.
            Color.clear
                .frame(minWidth: 0, maxWidth: .infinity)
                .frame(height: PocketIonMetrics.minTouchTargetPt)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(selectedHostDisplayName)
        .accessibilityIdentifier("host-switcher-pill")
        .accessibilityValue(shownStatus.selectedHostStatusText(lang))
        .background(alignment: .center) {
            // Render the visual Liquid Glass capsule outside `Menu`'s `label:` so iOS 26+
            // keeps the pill compact around its text instead of stretching it across the
            // full center-slot anchor width.
            PocketIonGlassHostPillLabel(
                name: selectedHostDisplayName,
                shown: shownStatus,
                isInteractive: false,
                lang: lang
            )
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
        .task(id: "\(colorScheme == .dark)-\(Int((displayScale * 10).rounded()))") {
            #if canImport(UIKit)
            let isDark = (colorScheme == .dark)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: true, isSelected: false, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: true, isSelected: true, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: false, isSelected: false, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: false, isSelected: true, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.selectedSymbolImage(systemName: "square.stack.3d.up.fill", isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.selectedSymbolImage(systemName: "cloud.fill", isDark: isDark, scale: displayScale)
            #endif
        }
    }
}

// MARK: - State `UE01B_SIDEBAR_DRAWER`: Left Slide-Over Sidebar Drawer (`docs/ue/ios/ios-drawer.png`)

public struct AgentsSidebarDrawerView: View {
    @Bindable public var store: AntigravitySessionStore
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.antigravityDesignProfile) private var designProfile
    public var showWelcomeBackdrop: Bool
    public var presentationProgress: CGFloat
    public var onClose: (() -> Void)?
    public var onNewConversation: (() -> Void)?
    public var onOpenAutomations: (() -> Void)?
    public var onOpenCustomizations: (() -> Void)?
    public var onOpenSettings: (() -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenNewProject: (() -> Void)?
    public var onSelectProject: ((String) -> Void)?
    public var onOpenProjectCustomizations: ((String) -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenContextMenuPreview: ((String) -> Void)?

    public init(
        store: AntigravitySessionStore,
        showWelcomeBackdrop: Bool = false,
        presentationProgress: CGFloat = 1.0,
        onClose: (() -> Void)? = nil,
        onNewConversation: (() -> Void)? = nil,
        onOpenAutomations: (() -> Void)? = nil,
        onOpenCustomizations: (() -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenNewProject: (() -> Void)? = nil,
        onSelectProject: ((String) -> Void)? = nil,
        onOpenProjectCustomizations: ((String) -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenContextMenuPreview: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.showWelcomeBackdrop = showWelcomeBackdrop
        self.presentationProgress = presentationProgress
        self.onClose = onClose
        self.onNewConversation = onNewConversation
        self.onOpenAutomations = onOpenAutomations
        self.onOpenCustomizations = onOpenCustomizations
        self.onOpenSettings = onOpenSettings
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenNewProject = onOpenNewProject
        self.onSelectProject = onSelectProject
        self.onOpenProjectCustomizations = onOpenProjectCustomizations
        self.onOpenConversation = onOpenConversation
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
    }

    public var body: some View {
        let clampedProgress = min(max(presentationProgress, 0.0), 1.0)

        GeometryReader { geo in
            let drawerWidth = min(PocketIonSpacing.drawerWidthPt, geo.size.width * 0.83)
            let hiddenOffsetX: CGFloat = (layoutDirection == .rightToLeft ? drawerWidth : -drawerWidth) * (1.0 - clampedProgress)

            ZStack(alignment: .leading) {
                // Dimmed scrim & subtle right-edge peek of Home (`ios-drawer.png`)
                ZStack(alignment: .trailing) {
                    Color.black.opacity(
                        showWelcomeBackdrop
                            ? (colorScheme == .dark ? 0.94 : designProfile.drawerScrimOpacity(for: colorScheme))
                            : designProfile.drawerScrimOpacity(for: colorScheme)
                    )
                        .ignoresSafeArea()
                    if showWelcomeBackdrop {
                        Text("Wel")
                            .pocketIonFont(.title1)
                            .foregroundStyle(AntigravityTheme.textPrimary.opacity(0.42))
                            .padding(.trailing, PocketIonSpacing.s4)
                            .offset(y: -48)
                    }
                }
                .opacity(clampedProgress)
                .contentShape(Rectangle())
                .allowsHitTesting(clampedProgress > 0.01)
                .onTapGesture {
                    dismissDrawer()
                }
                .accessibilityIdentifier(clampedProgress <= 0.01 ? "" : "sidebar-drawer-scrim")
                .accessibilityHidden(clampedProgress <= 0.01)

                // Left Sidebar Drawer Panel — full-height edge-to-edge straight edge (iOS HIG)
                AgentsSidebarDrawerPanelView(
                    store: store,
                    isVisible: clampedProgress > 0.05,
                    onClose: onClose,
                    onNewConversation: onNewConversation,
                    onOpenAutomations: onOpenAutomations,
                    onOpenCustomizations: onOpenCustomizations,
                    onOpenSettings: onOpenSettings,
                    onOpenDisplayOptions: onOpenDisplayOptions,
                    onOpenNewProject: onOpenNewProject,
                    onSelectProject: onSelectProject,
                    onOpenProjectCustomizations: onOpenProjectCustomizations,
                    onOpenConversation: onOpenConversation,
                    onOpenContextMenuPreview: onOpenContextMenuPreview
                )
                .frame(width: drawerWidth)
                .frame(maxHeight: .infinity)
                .background {
                    let shadowOpacity = designProfile.drawerShadowOpacity(for: colorScheme)
                    let isRTL = (layoutDirection == .rightToLeft)
                    Rectangle()
                        .fill(AntigravityTheme.surfaceSheet)
                        .ignoresSafeArea(edges: [.vertical, .leading])
                        .overlay(alignment: .trailing) {
                            LinearGradient(
                                colors: [
                                    Color.black.opacity(shadowOpacity),
                                    Color.black.opacity(shadowOpacity * 0.35),
                                    Color.clear
                                ],
                                startPoint: isRTL ? .trailing : .leading,
                                endPoint: isRTL ? .leading : .trailing
                            )
                            .frame(width: 24)
                            .offset(x: isRTL ? -24 : 24)
                            .ignoresSafeArea(edges: .vertical)
                        }
                        .opacity(clampedProgress)
                        .allowsHitTesting(false)
                }
                .offset(x: hiddenOffsetX)
                .allowsHitTesting(clampedProgress > 0.01)
                .accessibilityElement(children: clampedProgress <= 0.01 ? .ignore : .contain)
                .accessibilityIdentifier(clampedProgress <= 0.01 ? "" : "sidebar-drawer-panel")
                .accessibilityHidden(clampedProgress <= 0.01)
            }
        }
        .ignoresSafeArea(.keyboard, edges: .bottom)
    }

    private func dismissDrawer() {
        if let onClose {
            onClose()
        } else {
            withAnimation(AntigravityMotion.drawerClose()) {
                store.isSidebarPresented = false
            }
        }
    }
}

/// Isolated left sidebar panel content without `presentationProgress` dependencies so GPU slide-in,
/// slide-out, and 1:1 interactive swipe transforms never trigger list body re-evaluations.
public struct AgentsSidebarDrawerPanelView: View {
    @Bindable public var store: AntigravitySessionStore
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    public var isVisible: Bool
    public var onClose: (() -> Void)?
    public var onNewConversation: (() -> Void)?
    public var onOpenAutomations: (() -> Void)?
    public var onOpenCustomizations: (() -> Void)?
    public var onOpenSettings: (() -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenNewProject: (() -> Void)?
    public var onSelectProject: ((String) -> Void)?
    public var onOpenProjectCustomizations: ((String) -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenContextMenuPreview: ((String) -> Void)?

    @State private var isSearchExpanded: Bool = false
    @State private var searchQuery: String = ""
    @State private var areDrawerBarsShowing: Bool = false
    @State private var isPullRefreshing: Bool = false
    /// All pinned conversations instead of the first five. Not stored: closed again with the section and the sidebar.
    @State private var isPinnedOpen: Bool = false
    /// While a long project opens or closes the list has only its first rows.
    @State private var partOfProject: DrawerProjectPart?
    @State private var notLiveIds: Set<String> = []
    @State private var renameTargetRow: DrawerConversationRow? = nil
    @State private var renameDraftTitle: String = ""
    @State private var deleteTargetRow: DrawerConversationRow? = nil
    // Copy feedback is routed to the app-level PocketIonToast host via store.postActionFeedback.
    @State private var stickyTracker = DrawerStickyTracker()
    @State private var preloadCoalescer = DrawerScrollPreloadCoalescer()
    @State private var sideEffectState = DrawerPanelSideEffectState()
    @State private var pageNow = PageNow()
    @State private var cachedLiveSnapshot: DrawerSidebarSnapshot? = nil
    @State private var cachedLiveSnapshotKey: Int? = nil

    private struct PersistentSnapshotCacheEntry {
        weak var store: AntigravitySessionStore?
        var snapshotKey: Int
        var snapshot: DrawerSidebarSnapshot
    }

    @MainActor
    private static var persistentSnapshotCacheByStoreId: [ObjectIdentifier: PersistentSnapshotCacheEntry] = [:]

    @MainActor
    private static func cachedPersistentSnapshot(for store: AntigravitySessionStore) -> (key: Int, snapshot: DrawerSidebarSnapshot)? {
        let storeId = ObjectIdentifier(store)
        guard let entry = persistentSnapshotCacheByStoreId[storeId], entry.store === store else {
            return nil
        }
        return (entry.snapshotKey, entry.snapshot)
    }

    @MainActor
    private static func storePersistentSnapshot(
        _ snapshot: DrawerSidebarSnapshot,
        key: Int,
        for store: AntigravitySessionStore
    ) {
        let storeId = ObjectIdentifier(store)
        persistentSnapshotCacheByStoreId = persistentSnapshotCacheByStoreId.filter { _, entry in
            entry.store != nil
        }
        persistentSnapshotCacheByStoreId[storeId] = PersistentSnapshotCacheEntry(
            store: store,
            snapshotKey: key,
            snapshot: snapshot
        )
    }

    private static let drawerContentCoordinateSpace = "drawer-scroll-content"

    public init(
        store: AntigravitySessionStore,
        isVisible: Bool = true,
        onClose: (() -> Void)? = nil,
        onNewConversation: (() -> Void)? = nil,
        onOpenAutomations: (() -> Void)? = nil,
        onOpenCustomizations: (() -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenNewProject: (() -> Void)? = nil,
        onSelectProject: ((String) -> Void)? = nil,
        onOpenProjectCustomizations: ((String) -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenContextMenuPreview: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.isVisible = isVisible
        self.onClose = onClose
        self.onNewConversation = onNewConversation
        self.onOpenAutomations = onOpenAutomations
        self.onOpenCustomizations = onOpenCustomizations
        self.onOpenSettings = onOpenSettings
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenNewProject = onOpenNewProject
        self.onSelectProject = onSelectProject
        self.onOpenProjectCustomizations = onOpenProjectCustomizations
        self.onOpenConversation = onOpenConversation
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var usesLiveData: Bool {
        !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
    }

    fileprivate struct DrawerConversationRow: Identifiable, Equatable {
        let id: String
        let title: String
        let projectSlug: String
        let projectId: String?
        let projectDisplayName: String?
        let status: CortexStepStatus
        let isUnread: Bool
        let isPinned: Bool
        let isArchived: Bool
        let updatedAt: Date?
        let isSelected: Bool
        var hasPendingInteraction: Bool = false
        var hasFailedSend: Bool = false
        var isRetryingSend: Bool = false
        var isBackgroundWorking: Bool = false
        var hasRunningSubagents: Bool = false
        var backgroundTaskCount: Int = 0
        /// It ran or needed you when its computer was lost.
        var isNotLive: Bool = false

        var isActive: Bool {
            status == .inProgress
                || status == .pending
                || status == .waiting
                || isBackgroundWorking
                || hasRunningSubagents
        }

        var statusCategory: SidebarQuickStatusFilter? {
            SidebarTaskStatusHelper.classifyConversation(
                // The store takes the status back when the computer goes away.
                status: isNotLive ? .inProgress : status,
                hasPendingInteraction: hasPendingInteraction,
                isUnread: isUnread,
                hasFailedSend: hasFailedSend,
                isRetryingSend: isRetryingSend,
                isBackgroundWorking: isBackgroundWorking,
                hasRunningSubagents: hasRunningSubagents,
                isConnected: !isNotLive
            )
        }

        var isRunningTask: Bool {
            statusCategory == .running
        }

        /// Without a mark it says when it was last heard of.
        var showsTime: Bool {
            statusCategory == nil && !isRetryingSend
        }
    }

    fileprivate struct DrawerProjectGroup: Identifiable, Equatable {
        let id: String
        let displayName: String
        let isCloud: Bool
        let hostName: String
        let originInstanceUuid: String?
        let showHostDisambiguation: Bool
        let conversations: [DrawerConversationRow]
        let statusCounts: SidebarTaskStatusCounts

        var runningCount: Int { statusCounts.runningCount }

        init(
            id: String,
            displayName: String,
            isCloud: Bool,
            hostName: String = "Desktop",
            originInstanceUuid: String? = nil,
            showHostDisambiguation: Bool = false,
            conversations: [DrawerConversationRow]
        ) {
            self.id = id
            self.displayName = displayName
            self.isCloud = isCloud
            self.hostName = hostName
            self.originInstanceUuid = originInstanceUuid
            self.showHostDisambiguation = showHostDisambiguation
            self.conversations = conversations
            self.statusCounts = AgentsSidebarDrawerPanelView.countStatuses(in: conversations)
        }

        func with(conversations: [DrawerConversationRow]) -> DrawerProjectGroup {
            DrawerProjectGroup(
                id: id,
                displayName: displayName,
                isCloud: isCloud,
                hostName: hostName,
                originInstanceUuid: originInstanceUuid,
                showHostDisambiguation: showHostDisambiguation,
                conversations: conversations
            )
        }
    }

    nonisolated private static func countStatuses(in rows: [DrawerConversationRow]) -> SidebarTaskStatusCounts {
        SidebarTaskStatusHelper.counts(of: rows.lazy.map(\.statusCategory))
    }

    private struct DrawerSidebarSnapshot {
        let pinned: [DrawerConversationRow]
        let projects: [DrawerProjectGroup]
        let recents: [DrawerConversationRow]
        let flat: [DrawerConversationRow]

        /// Applied when it is drawn: a list that was made before the computer was lost can still be on the screen.
        func withoutMarks(for notLiveIds: Set<String>) -> DrawerSidebarSnapshot {
            guard !notLiveIds.isEmpty else { return self }
            func marked(_ rows: [DrawerConversationRow]) -> [DrawerConversationRow] {
                rows.map { row in
                    guard notLiveIds.contains(row.id) else { return row }
                    var lost = row
                    lost.isNotLive = true
                    return lost
                }
            }
            return DrawerSidebarSnapshot(
                pinned: marked(pinned),
                projects: projects.map { $0.with(conversations: marked($0.conversations)) },
                recents: marked(recents),
                flat: marked(flat)
            )
        }
    }

    /// Non-observed reference container for drawer panel background tasks and snapshot bookkeeping
    /// so cancelling/replacing tasks never triggers redundant SwiftUI transactions.
    @MainActor
    private final class DrawerPanelSideEffectState {
        var openSideEffectTask: Task<Void, Never>?
        var copiedFeedbackTask: Task<Void, Never>?
        var prewarmSnapshotTask: Task<Void, Never>?
        var lastComputedSnapshotKey: Int?
        var lastStructuralScopeKey: Int?
        var lastRenderedSnapshot: DrawerSidebarSnapshot?
        /// The headers that stand above the grey bars.
        var entriesWithoutRows: [DrawerFlatEntry] = []
        #if canImport(UIKit)
        weak var listController: DrawerListCollectionViewController?
        #endif
    }

    /// One row of the drawer's flat `UICollectionView` (or `LazyVStack` on non-UIKit platforms).
    fileprivate enum DrawerFlatEntry: Identifiable, Equatable {
        case sectionSpacer(id: String, height: CGFloat)
        case pinnedHeader(isCollapsed: Bool, entryCount: Int, statusCounts: SidebarTaskStatusCounts)
        case pinnedConversation(DrawerConversationRow)
        case pinnedMore(hiddenCount: Int, statusCounts: SidebarTaskStatusCounts)
        case projectsSectionHeader(groupBy: DisplayGroupBy)
        case runtimeSectionHeader(
            sectionKey: String,
            collapseId: String,
            title: String,
            isCloud: Bool,
            scope: AgentsHostFilterScope,
            accessibilityId: String,
            projectCount: Int,
            statusCounts: SidebarTaskStatusCounts,
            isCollapsed: Bool,
            hostStatus: HostStatusShown
        )
        case projectHeader(
            group: DrawerProjectGroup,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isCollapsed: Bool,
            isProjectPinned: Bool
        )
        case projectConversation(
            row: DrawerConversationRow,
            projectId: String,
            isPinnedGroup: Bool
        )
        case flatConversation(DrawerConversationRow)
        case recentsHeader(groupId: String, displayName: String, count: Int, statusCounts: SidebarTaskStatusCounts, isCollapsed: Bool)
        case recentsConversation(DrawerConversationRow)
        case emptyOrLoadingState(
            hasAnyVisibleContent: Bool,
            canWait: Bool,
            searchQuery: String,
            archivedOnly: Bool,
            filterScopeLabel: String,
            isPullRefreshing: Bool
        )

        enum CellReuseKind: Hashable {
            case spacer
            case sectionHeader
            case runtimeHeader
            case projectHeader
            case conversation
            case pinnedMore
            case emptyState
        }

        var reuseKind: CellReuseKind {
            switch self {
            case .sectionSpacer:
                return .spacer
            case .pinnedHeader, .projectsSectionHeader, .recentsHeader:
                return .sectionHeader
            case .runtimeSectionHeader:
                return .runtimeHeader
            case .projectHeader:
                return .projectHeader
            case .pinnedConversation, .projectConversation, .flatConversation, .recentsConversation:
                return .conversation
            case .pinnedMore:
                return .pinnedMore
            case .emptyOrLoadingState:
                return .emptyState
            }
        }

        var conversationId: String? {
            switch self {
            case .pinnedConversation(let row),
                 .projectConversation(let row, _, _),
                 .flatConversation(let row),
                 .recentsConversation(let row):
                return row.id
            default:
                return nil
            }
        }

        var stickySectionKind: DrawerStickySectionKind? {
            switch self {
            case .pinnedHeader: return .pinned
            case .projectsSectionHeader: return .projects
            case .recentsHeader: return .recents
            default: return nil
            }
        }

        var stickyProjectId: String? {
            if case .projectHeader(let group, _, _, _, _) = self {
                return group.id
            }
            return nil
        }

        var id: String {
            switch self {
            case .sectionSpacer(let id, _):
                return id
            case .pinnedHeader:
                return "section-pinned"
            case .pinnedConversation(let row):
                return "pinned-conv-\(row.id)"
            case .pinnedMore:
                return "pinned-more"
            case .projectsSectionHeader:
                return "section-projects"
            case .runtimeSectionHeader(let sectionKey, _, _, _, _, _, _, _, _, _):
                return "runtime-header-\(sectionKey)"
            case .projectHeader(let group, _, let isPinnedGroup, _, _):
                return (isPinnedGroup ? "pinned-proj-header-" : "proj-header-") + group.id
            case .projectConversation(let row, let projectId, let isPinnedGroup):
                return (isPinnedGroup ? "pinned-proj-conv-" : "proj-conv-") + "\(projectId)-\(row.id)"
            case .flatConversation(let row):
                return "flat-conv-\(row.id)"
            case .recentsHeader:
                return "section-recents"
            case .recentsConversation(let row):
                return "recents-conv-\(row.id)"
            case .emptyOrLoadingState:
                return "__drawer_empty_state__"
            }
        }
    }

    private struct DrawerProjectPart: Equatable {
        let projectId: String
        let rows: Int
    }

    private struct DrawerFlatLayout {
        let entries: [DrawerFlatEntry]
        let stickyIndexMap: DrawerStickyIndexMap
    }

    /// Builds the flat row list and its sticky section/project index ranges in one pass so row indices and
    /// sticky bounds can never drift apart (parity with Android `drawerListEntries` + `DrawerStickyIndexMap`).
    private func buildDrawerFlatLayout(
        pinnedRows: [DrawerConversationRow],
        flatRows: [DrawerConversationRow],
        recentsRows: [DrawerConversationRow],
        groupBy: DisplayGroupBy,
        pinnedProjectGroups: [DrawerProjectGroup],
        unpinnedProjects: [DrawerProjectGroup],
        isPinnedCollapsed: Bool,
        isRecentsCollapsed: Bool,
        hasRecentsSection: Bool,
        recentsGroupId: String,
        recentsDisplayName: String
    ) -> DrawerFlatLayout {
        var entries: [DrawerFlatEntry] = []
        var sectionRanges: [DrawerStickySectionRange] = []
        var projectRanges: [DrawerStickyProjectRange] = []
        var computerRanges: [DrawerStickyComputerRange] = []

        func appendProjectGroup(
            _ group: DrawerProjectGroup,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool
        ) {
            let isCollapsed = searchQuery.isEmpty
                && store.isProjectCollapsed(group.id)
            let isProjectPinned = isPinnedGroup || store.isProjectPinned(group.id)
            let hasVisibleRows = !isCollapsed && !group.conversations.isEmpty
            let headerIndex = entries.count
            entries.append(
                .projectHeader(
                    group: group,
                    nestedUnderRuntime: nestedUnderRuntime,
                    isPinnedGroup: isPinnedGroup,
                    isCollapsed: isCollapsed,
                    isProjectPinned: isProjectPinned
                )
            )
            guard hasVisibleRows else { return }
            for row in rowsInList(group.conversations, of: group.id) {
                entries.append(
                    .projectConversation(
                        row: row,
                        projectId: group.id,
                        isPinnedGroup: isPinnedGroup
                    )
                )
            }
            projectRanges.append(
                DrawerStickyProjectRange(
                    projectId: group.id,
                    section: isPinnedGroup ? .pinned : .projects,
                    headerIndex: headerIndex,
                    endIndexInclusive: entries.count - 1
                )
            )
        }

        let hasPinnedSection = !pinnedRows.isEmpty || !pinnedProjectGroups.isEmpty
        if hasPinnedSection {
            let pinnedHeaderIndex = entries.count
            let pinnedStatusCounts = pinnedProjectGroups.reduce(Self.countStatuses(in: pinnedRows)) { $0 + $1.statusCounts }
            entries.append(
                .pinnedHeader(
                    isCollapsed: isPinnedCollapsed,
                    entryCount: pinnedRows.count + pinnedProjectGroups.count,
                    statusCounts: pinnedStatusCounts
                )
            )
            if !isPinnedCollapsed {
                let hiddenCount = SidebarPinnedRows.hiddenCount(
                    total: pinnedRows.count,
                    isOpen: isPinnedOpen || !searchQuery.isEmpty
                )
                for row in pinnedRows.dropLast(hiddenCount) {
                    entries.append(.pinnedConversation(row))
                }
                if hiddenCount > 0 {
                    entries.append(
                        .pinnedMore(
                            hiddenCount: hiddenCount,
                            statusCounts: Self.countStatuses(in: Array(pinnedRows.suffix(hiddenCount)))
                        )
                    )
                }
                for group in pinnedProjectGroups {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: false,
                        isPinnedGroup: true
                    )
                }
            }
            // The gap before `Projects` belongs to `Pinned` so the next header pushes the sticky one out (Android parity).
            entries.append(.sectionSpacer(id: "spacer-before-projects", height: PocketIonSpec.Distance.section))
            if !isPinnedCollapsed {
                sectionRanges.append(
                    DrawerStickySectionRange(
                        kind: .pinned,
                        headerIndex: pinnedHeaderIndex,
                        endIndexInclusive: entries.count - 1
                    )
                )
            }
        } else {
            entries.append(.sectionSpacer(id: "spacer-before-projects", height: PocketIonSpacing.s8))
        }

        let projectsHeaderIndex = entries.count
        entries.append(.projectsSectionHeader(groupBy: groupBy))

        // Project Groups & Conversations honoring DisplayOptions.groupBy:
        // - `.project` (default): flat project list with folder icon (and inline line cloud for Cloud projects)
        // - `.host`: two-column collapsible computer rows in computer-list order, then Cloud
        // - `.none`: flat sorted conversation list without project or device grouping
        switch groupBy {
        case .project:
            for group in unpinnedProjects {
                appendProjectGroup(
                    group,
                    nestedUnderRuntime: false,
                    isPinnedGroup: false
                )
            }
        case .host:
            let localGroups = unpinnedProjects.filter { !$0.isCloud }
            let cloudGroups = unpinnedProjects.filter { $0.isCloud }

            // Fold untagged local projects into the tagged device with the same host name.
            var instanceKeyByHostName: [String: String] = [:]
            for group in localGroups {
                let instanceKey = DeviceGroupingHelper.localHostKey(
                    originInstanceUuid: group.originInstanceUuid,
                    hostName: nil
                )
                guard instanceKey != "local" else { continue }
                let name = store.resolvedHostName(
                    forInstanceUuid: group.originInstanceUuid,
                    fallback: group.hostName
                )
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .lowercased()
                if !name.isEmpty, instanceKeyByHostName[name] == nil {
                    instanceKeyByHostName[name] = instanceKey
                }
            }
            var deviceOrder: [String] = []
            var deviceBuckets: [String: [DrawerProjectGroup]] = [:]
            for group in localGroups {
                var key = DeviceGroupingHelper.localHostKey(
                    originInstanceUuid: group.originInstanceUuid,
                    hostName: group.hostName
                )
                let isUntagged = DeviceGroupingHelper.localHostKey(
                    originInstanceUuid: group.originInstanceUuid,
                    hostName: nil
                ) == "local"
                if isUntagged,
                   let folded = instanceKeyByHostName[
                       group.hostName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                   ] {
                    key = folded
                }
                if deviceBuckets[key] == nil {
                    deviceOrder.append(key)
                }
                deviceBuckets[key, default: []].append(group)
            }

            // Computers first, in the order of the computer list, then Cloud.
            let hostOrderById: [String: Int] = Dictionary(
                store.pairedLocalHosts.enumerated().map { idx, host in
                    (DeviceGroupingHelper.localHostKey(originInstanceUuid: host.instanceId, hostName: host.hostname), idx)
                },
                uniquingKeysWith: { first, _ in first }
            )
            let hostOrderByName: [String: Int] = Dictionary(
                store.pairedLocalHosts.enumerated().map { idx, host in
                    (host.hostname.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(), idx)
                },
                uniquingKeysWith: { first, _ in first }
            )
            let hostOrderByDeviceKey: [String: Int] = Dictionary(
                uniqueKeysWithValues: deviceOrder.compactMap { key -> (String, Int)? in
                    if let direct = hostOrderById[key] { return (key, direct) }
                    if let rep = deviceBuckets[key]?.first {
                        let name = store.resolvedHostName(
                            forInstanceUuid: rep.originInstanceUuid,
                            fallback: rep.hostName
                        ).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                        if let idx = hostOrderByName[name] { return (key, idx) }
                    }
                    return nil
                }
            )
            let orderedDeviceKeys = deviceOrder.enumerated().sorted { lhs, rhs in
                let lOrder = hostOrderByDeviceKey[lhs.element]
                let rOrder = hostOrderByDeviceKey[rhs.element]
                if lOrder != rOrder {
                    switch (lOrder, rOrder) {
                    case let (l?, r?): return l < r
                    case (_?, nil): return true
                    case (nil, _?): return false
                    case (nil, nil): break
                    }
                }
                return lhs.offset < rhs.offset
            }.map(\.element)

            struct ComputerSectionSpec {
                let sectionKey: String
                let collapseId: String
                let title: String
                let isCloud: Bool
                let scope: AgentsHostFilterScope
                let accessibilityId: String
                let groups: [DrawerProjectGroup]
            }

            var computerSections: [ComputerSectionSpec] = []
            let isSingleLocalDevice = orderedDeviceKeys.count <= 1
            for hostKey in orderedDeviceKeys {
                guard let groupsInDevice = deviceBuckets[hostKey], !groupsInDevice.isEmpty else { continue }
                let representative = groupsInDevice[0]
                let resolvedHostName = store.resolvedHostName(
                    forInstanceUuid: representative.originInstanceUuid,
                    fallback: representative.hostName
                )
                let title = DeviceGroupingHelper.deviceSectionTitle(
                    isCloud: false,
                    hostName: resolvedHostName,
                    language: lang
                )
                let hostScope = AgentsHostFilterScope.localHost(id: representative.originInstanceUuid ?? "", name: resolvedHostName)
                let sanitized = DeviceGroupingHelper.sanitizeTagSegment(hostKey)
                let sectionKey = isSingleLocalDevice ? "local" : "host-\(sanitized)"
                let accessibilityId = isSingleLocalDevice
                    ? "sidebar-projects-section-local"
                    : "sidebar-projects-section-host-\(sanitized)"
                computerSections.append(
                    ComputerSectionSpec(
                        sectionKey: sectionKey,
                        collapseId: DeviceGroupingHelper.computerCollapseId(isCloud: false, hostKey: hostKey),
                        title: title,
                        isCloud: false,
                        scope: hostScope,
                        accessibilityId: accessibilityId,
                        groups: groupsInDevice
                    )
                )
            }
            if !cloudGroups.isEmpty {
                computerSections.append(
                    ComputerSectionSpec(
                        sectionKey: "cloud",
                        collapseId: DeviceGroupingHelper.computerCollapseId(isCloud: true, hostKey: "cloud"),
                        title: DeviceGroupingHelper.deviceSectionTitle(isCloud: true, hostName: nil, language: lang),
                        isCloud: true,
                        scope: .antigravityCloud,
                        accessibilityId: "sidebar-projects-section-cloud",
                        groups: cloudGroups
                    )
                )
            }

            for (sectionIdx, section) in computerSections.enumerated() {
                let isCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(section.collapseId)
                let computerStatusCounts = section.groups.reduce(SidebarTaskStatusCounts.empty) { $0 + $1.statusCounts }
                let computerHeaderIndex = entries.count
                entries.append(
                    .runtimeSectionHeader(
                        sectionKey: section.sectionKey,
                        collapseId: section.collapseId,
                        title: section.title,
                        isCloud: section.isCloud,
                        scope: section.scope,
                        accessibilityId: section.accessibilityId,
                        projectCount: section.groups.count,
                        statusCounts: computerStatusCounts,
                        isCollapsed: isCollapsed,
                        hostStatus: store.shownHostStatus(for: section.scope)
                    )
                )
                if !isCollapsed {
                    for group in section.groups {
                        appendProjectGroup(
                            group,
                            nestedUnderRuntime: true,
                            isPinnedGroup: false
                        )
                    }
                    computerRanges.append(
                        DrawerStickyComputerRange(
                            computerId: section.collapseId,
                            title: section.title,
                            headerIndex: computerHeaderIndex,
                            endIndexInclusive: entries.count - 1
                        )
                    )
                    // An open computer has 12 under it; a folded one nothing.
                    if sectionIdx < computerSections.count - 1 {
                        entries.append(.sectionSpacer(id: "spacer-after-computer-\(section.sectionKey)", height: PocketIonSpacing.s12))
                    }
                }
            }
        case .none:
            for row in flatRows {
                entries.append(.flatConversation(row))
            }
        }

        if hasRecentsSection {
            entries.append(.sectionSpacer(id: "spacer-before-recents", height: PocketIonSpec.Distance.section))
        }
        sectionRanges.append(
            DrawerStickySectionRange(
                kind: .projects,
                headerIndex: projectsHeaderIndex,
                endIndexInclusive: entries.count - 1
            )
        )

        // Unified `Recents` Section for standalone / unassigned / `outside-of-project` conversations
        if hasRecentsSection {
            let recentsHeaderIndex = entries.count
            let recentsStatusCounts = Self.countStatuses(in: recentsRows)
            entries.append(
                .recentsHeader(
                    groupId: recentsGroupId,
                    displayName: recentsDisplayName,
                    count: recentsRows.count,
                    statusCounts: recentsStatusCounts,
                    isCollapsed: isRecentsCollapsed
                )
            )
            if !isRecentsCollapsed {
                for row in rowsInList(recentsRows, of: recentsGroupId) {
                    entries.append(.recentsConversation(row))
                }
                sectionRanges.append(
                    DrawerStickySectionRange(
                        kind: .recents,
                        headerIndex: recentsHeaderIndex,
                        endIndexInclusive: entries.count - 1
                    )
                )
            }
        }

        return DrawerFlatLayout(
            entries: entries,
            stickyIndexMap: DrawerStickyIndexMap(
                entryIds: entries.map(\.id),
                sections: sectionRanges,
                projects: projectRanges,
                computers: computerRanges
            )
        )
    }

    private func computeSidebarSnapshot() -> DrawerSidebarSnapshot {
        let searchTokens = ConversationSearchMatcher.tokenize(searchQuery)
        let normalizedQuery = searchTokens.joined(separator: " ")
        let hasQuery = !searchTokens.isEmpty
        func searchScore(_ row: DrawerConversationRow) -> Int? {
            guard hasQuery else { return ConversationSearchMatcher.scoreEmptyQuery }
            return ConversationSearchMatcher.scoreConversationTokens(
                title: row.title,
                projectDisplayName: row.projectDisplayName,
                normalizedQuery: normalizedQuery,
                tokens: searchTokens
            )
        }
        func filterAndRankRows(_ rows: [DrawerConversationRow]) -> [DrawerConversationRow] {
            guard hasQuery else { return rows }
            return rows.enumerated()
                .compactMap { index, row -> (row: DrawerConversationRow, score: Int, index: Int)? in
                    guard let score = searchScore(row) else { return nil }
                    return (row, score, index)
                }
                .sorted { lhs, rhs in
                    if lhs.score != rhs.score { return lhs.score > rhs.score }
                    return lhs.index < rhs.index
                }
                .map(\.row)
        }

        let displayOptions = store.displayOptions
        let groupBy = displayOptions.groupBy
        let archivedOnly = displayOptions.archivedOnly

        if !usesLiveData {
            let pinnedRows: [DrawerConversationRow] = archivedOnly
                ? []
                : filterAndRankRows([
                    DrawerConversationRow(
                        id: "cas-release-checklist",
                        title: "Release checklist v2.3",
                        projectSlug: "web-console",
                        projectId: "web-console",
                        projectDisplayName: "acme/web-console",
                        status: .done,
                        isUnread: false,
                        isPinned: true,
                        isArchived: false,
                        updatedAt: AntigravitySessionStore.madeUpNow.addingTimeInterval(-3_600),
                        isSelected: false
                    )
                ])

            let ledgerRows: [DrawerConversationRow] = filterAndRankRows([
                DrawerConversationRow(
                    id: "cas-rate-limiter",
                    title: "Add rate limiter to /transfers",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .waiting,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    updatedAt: nil,
                    isSelected: true
                ),
                DrawerConversationRow(
                    id: "cas-flaky-settlement",
                    title: "Fix flaky TestSettlementBatch",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .done,
                    isUnread: true,
                    isPinned: false,
                    isArchived: false,
                    updatedAt: nil,
                    isSelected: false
                ),
                DrawerConversationRow(
                    id: "cas-upgrade-go",
                    title: "Upgrade to Go 1.25",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .done,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    updatedAt: AntigravitySessionStore.madeUpNow.addingTimeInterval(-14_400),
                    isSelected: false
                ),
                DrawerConversationRow(
                    id: "cas-idempotency-keys",
                    title: "Idempotency keys for payouts",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .done,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    updatedAt: AntigravitySessionStore.madeUpNow.addingTimeInterval(-86_400),
                    isSelected: false
                )
            ])

            let webRows: [DrawerConversationRow] = filterAndRankRows([
                DrawerConversationRow(
                    id: "cas-dark-mode-settings",
                    title: "Dark mode for settings page",
                    projectSlug: "web-console",
                    projectId: "web-console",
                    projectDisplayName: "acme/web-console",
                    status: .inProgress,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    updatedAt: nil,
                    isSelected: false
                ),
                DrawerConversationRow(
                    id: "cas-audit-bundle-size",
                    title: "Audit bundle size",
                    projectSlug: "web-console",
                    projectId: "web-console",
                    projectDisplayName: "acme/web-console",
                    status: .done,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    updatedAt: AntigravitySessionStore.madeUpNow.addingTimeInterval(-172_800),
                    isSelected: false
                )
            ])

            var fixtureGroups = [
                DrawerProjectGroup(id: "ledger-svc", displayName: "ledger-svc", isCloud: false, conversations: ledgerRows),
                DrawerProjectGroup(id: "web-console", displayName: "acme/web-console", isCloud: true, conversations: webRows)
            ].filter { group in
                !group.conversations.isEmpty
                    || !hasQuery
                    || ConversationSearchMatcher.scoreProjectTokens(
                        name: group.displayName,
                        normalizedQuery: normalizedQuery,
                        tokens: searchTokens
                    ) != nil
            }
            if displayOptions.sortProjectsOrder == "Alphabetical" {
                fixtureGroups.sort {
                    let cmp = $0.displayName.localizedCaseInsensitiveCompare($1.displayName)
                    return cmp == .orderedSame ? ($0.id < $1.id) : (cmp == .orderedAscending)
                }
            }
            return DrawerSidebarSnapshot(
                pinned: pinnedRows,
                projects: fixtureGroups,
                recents: [],
                flat: ledgerRows + webRows
            )
        }

        // Pre-index scoped named projects once in O(P) so per-summary resolution is O(1)
        // while keeping identically named projects on different local computers strictly isolated.
        let scopedNamedProjects = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
        var idProjectIndex: [String: Int] = [:]
        var hostScopedNameProjectIndex: [String: Int] = [:]
        var bareNameProjectIndex: [String: Int] = [:]
        idProjectIndex.reserveCapacity(scopedNamedProjects.count)
        hostScopedNameProjectIndex.reserveCapacity(scopedNamedProjects.count)
        bareNameProjectIndex.reserveCapacity(scopedNamedProjects.count)
        var cloudIdProjectIndex: [String: Int] = [:]
        var localIdProjectIndex: [String: Int] = [:]
        var hostScopedLocalIdProjectIndex: [String: Int] = [:]
        for (idx, proj) in scopedNamedProjects.enumerated() {
            let r = (proj.runtime == .cloud)
            let idKey = "\(r)|\(proj.id)"
            if idProjectIndex[idKey] == nil { idProjectIndex[idKey] = idx }
            let lowerName = proj.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let bareNameKey = "\(r)|\(lowerName)"
            if bareNameProjectIndex[bareNameKey] == nil { bareNameProjectIndex[bareNameKey] = idx }
            if !r {
                let hostKey = DeviceGroupingHelper.localHostKey(
                    originInstanceUuid: proj.originInstanceUuid,
                    hostName: proj.hostName
                )
                let scopedNameKey = "\(hostKey)|\(lowerName)"
                if hostScopedNameProjectIndex[scopedNameKey] == nil { hostScopedNameProjectIndex[scopedNameKey] = idx }
                if let lid = proj.localProjectId, !lid.isEmpty {
                    let scopedLocalKey = "\(hostKey)|\(lid)"
                    if hostScopedLocalIdProjectIndex[scopedLocalKey] == nil { hostScopedLocalIdProjectIndex[scopedLocalKey] = idx }
                }
            }
            if let cid = proj.cloudProjectId, !cid.isEmpty {
                let cKey = "\(r)|\(cid)"
                if cloudIdProjectIndex[cKey] == nil { cloudIdProjectIndex[cKey] = idx }
            }
            if cloudIdProjectIndex[idKey] == nil { cloudIdProjectIndex[idKey] = idx }
            if let lid = proj.localProjectId, !lid.isEmpty {
                let lKey = "\(r)|\(lid)"
                if localIdProjectIndex[lKey] == nil { localIdProjectIndex[lKey] = idx }
            }
            if localIdProjectIndex[idKey] == nil { localIdProjectIndex[idKey] = idx }
        }

        let activeCascadeId = store.activeCascadeId
        let isCascadeChatRoute: Bool = {
            if case .cascadeChat = store.activeRoute { return true }
            return false
        }()

        func resolvedNamedProjectIndex(for summary: CascadeSummary, isCloud: Bool) -> Int? {
            if let exactIdx = idProjectIndex["\(isCloud)|\(summary.projectSlug)"] {
                return exactIdx
            }
            let lowerSlug = summary.projectSlug.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let summaryHostKey: String? = {
                guard !isCloud else { return nil }
                let hasUuid = !(summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let hasHost = !(summary.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                guard hasUuid || hasHost else { return nil }
                return DeviceGroupingHelper.localHostKey(
                    originInstanceUuid: summary.originInstanceUuid,
                    hostName: summary.originHostName
                )
            }()
            if let summaryHostKey {
                if let idx = hostScopedNameProjectIndex["\(summaryHostKey)|\(lowerSlug)"] {
                    return idx
                }
                if let lid = summary.localProjectId, !lid.isEmpty,
                   let idx = hostScopedLocalIdProjectIndex["\(summaryHostKey)|\(lid)"] {
                    return idx
                }
            }
            var bestIdx: Int? = nil
            if let candidateIdx = bareNameProjectIndex["\(isCloud)|\(lowerSlug)"] {
                let proj = scopedNamedProjects[candidateIdx]
                let projHasUuid = !(proj.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let summaryHasUuid = !(summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                if isCloud || !projHasUuid || !summaryHasUuid || proj.originInstanceUuid == summary.originInstanceUuid {
                    bestIdx = candidateIdx
                }
            }
            if let cid = summary.cloudProjectId, !cid.isEmpty,
               let idx = cloudIdProjectIndex["\(isCloud)|\(cid)"] {
                if bestIdx == nil || idx < bestIdx! { bestIdx = idx }
            }
            if let lid = summary.localProjectId, !lid.isEmpty,
               let idx = localIdProjectIndex["\(isCloud)|\(lid)"] {
                let proj = scopedNamedProjects[idx]
                let projHasUuid = !(proj.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let summaryHasUuid = !(summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                if (isCloud || !projHasUuid || !summaryHasUuid || proj.originInstanceUuid == summary.originInstanceUuid)
                    && (bestIdx == nil || idx < bestIdx!) {
                    bestIdx = idx
                }
            }
            return bestIdx
        }

        func resolvedNamedProject(for summary: CascadeSummary, isCloud: Bool) -> ProjectWorkspace? {
            resolvedNamedProjectIndex(for: summary, isCloud: isCloud).map { scopedNamedProjects[$0] }
        }

        func makeRowModel(from summary: CascadeSummary, isCloud: Bool) -> DrawerConversationRow {
            let matchedProject = resolvedNamedProject(for: summary, isCloud: isCloud)
            let fallbackName = AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug)
                ? nil
                : AntigravityCloudDetector.stripProjectScopePrefix(summary.projectSlug)
            return DrawerConversationRow(
                id: summary.cascadeId,
                title: store.displayTitle(for: summary),
                projectSlug: summary.projectSlug,
                projectId: matchedProject?.id,
                projectDisplayName: matchedProject?.name ?? fallbackName,
                status: summary.status,
                isUnread: summary.isUnread,
                isPinned: summary.isPinned,
                isArchived: summary.isArchived,
                updatedAt: summary.updatedAt,
                isSelected: isCascadeChatRoute && summary.cascadeId == activeCascadeId,
                hasPendingInteraction: !(summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                hasFailedSend: store.hasFailedSend(for: summary.cascadeId),
                isRetryingSend: store.isRetryingSend(for: summary.cascadeId),
                isBackgroundWorking: summary.isBackgroundWorking,
                hasRunningSubagents: summary.hasRunningSubagents,
                backgroundTaskCount: summary.effectiveRunningBackgroundTaskCount
            )
        }

        // Single pass over `store.summaries` to collect pinned rows and main-list candidates.
        // Hoist host-scope state and pre-index project cloud runtime lookup once in O(P)
        // to avoid per-summary `pairedLocalHosts` allocations and O(P) project scans.
        let activeOnly = (displayOptions.filterScopeLabel == "Active only")
        let activeScope = store.selectedHostScope
        let localHostCount: Int = {
            if case .localHost = activeScope {
                return store.pairedLocalHosts.count
            }
            return 0
        }()
        let activeHostId = store.activeHost.instanceId
        let activeHostName = store.activeHost.hostname
        let cloudIndex = store.makeSummaryCloudLookupIndex()

        func matchesActiveHostScope(_ s: CascadeSummary) -> Bool {
            switch activeScope {
            case .allHosts:
                return true
            case .antigravityCloud:
                return s.isCloud
            case .localHost(let id, let name):
                guard !s.isCloud else { return false }
                if localHostCount <= 1 {
                    if let originId = s.originInstanceUuid, !originId.isEmpty {
                        return originId == id || originId == activeHostId || s.originHostName == name
                    }
                    return true
                }
                if let originId = s.originInstanceUuid, !originId.isEmpty {
                    if originId == id { return true }
                    if let originHost = s.originHostName, !originHost.isEmpty, originHost == name {
                        return true
                    }
                    return false
                }
                if let originHost = s.originHostName, !originHost.isEmpty {
                    return originHost == name
                }
                return activeHostId == id || activeHostName == name
            }
        }

        var pinnedScored: [(row: DrawerConversationRow, score: Int, index: Int)] = []
        var mainSummaries: [(summary: CascadeSummary, isCloud: Bool)] = []
        mainSummaries.reserveCapacity(store.summaries.count)

        for summary in store.summaries {
            guard !store.isUnsentLocalNewConversation(summary.cascadeId) else { continue }
            guard matchesActiveHostScope(summary) else { continue }

            let summaryIsCloud = cloudIndex.isSummaryCloudRuntime(summary)
            if !archivedOnly && summary.isPinned && !summary.isArchived {
                let row = makeRowModel(from: summary, isCloud: summaryIsCloud)
                if let score = searchScore(row) {
                    pinnedScored.append((row, score, pinnedScored.count))
                }
                continue
            }
            if archivedOnly {
                guard summary.isArchived else { continue }
            } else {
                guard !summary.isArchived && !summary.isPinned else { continue }
            }
            if activeOnly {
                guard summary.isEffectivelyRunning
                    || summary.status == .waiting
                    || summary.status == .blocked
                    || store.hasFailedSend(for: summary.cascadeId)
                    || store.isRetryingSend(for: summary.cascadeId) else { continue }
            }
            mainSummaries.append((summary, summaryIsCloud))
        }
        let pinnedRows: [DrawerConversationRow] = hasQuery
            ? pinnedScored.sorted { lhs, rhs in
                if lhs.score != rhs.score { return lhs.score > rhs.score }
                return lhs.index < rhs.index
            }.map(\.row)
            : pinnedScored.map(\.row)

        mainSummaries.sort { lhs, rhs in
            switch displayOptions.sortBy {
            case .title:
                let cmp = store.displayTitle(for: lhs.summary).localizedCaseInsensitiveCompare(store.displayTitle(for: rhs.summary))
                if cmp != .orderedSame {
                    return displayOptions.newestFirst ? (cmp == .orderedAscending) : (cmp == .orderedDescending)
                }
                return lhs.summary.cascadeId < rhs.summary.cascadeId
            case .lastUpdated, .dateCreated:
                if lhs.summary.updatedAt != rhs.summary.updatedAt {
                    return displayOptions.newestFirst
                        ? (lhs.summary.updatedAt > rhs.summary.updatedAt)
                        : (lhs.summary.updatedAt < rhs.summary.updatedAt)
                }
                return lhs.summary.cascadeId < rhs.summary.cascadeId
            }
        }

        if groupBy == .none {
            var seenFlatIds: Set<String> = []
            seenFlatIds.reserveCapacity(mainSummaries.count)
            var flatScored: [(row: DrawerConversationRow, score: Int, index: Int)] = []
            flatScored.reserveCapacity(mainSummaries.count)
            for item in mainSummaries {
                guard seenFlatIds.insert(item.summary.cascadeId).inserted else { continue }
                let row = makeRowModel(from: item.summary, isCloud: item.isCloud)
                if let score = searchScore(row) {
                    flatScored.append((row, score, flatScored.count))
                }
            }
            let flatRows = hasQuery
                ? flatScored.sorted { lhs, rhs in
                    if lhs.score != rhs.score { return lhs.score > rhs.score }
                    return lhs.index < rhs.index
                }.map(\.row)
                : flatScored.map(\.row)
            return DrawerSidebarSnapshot(
                pinned: pinnedRows,
                projects: [],
                recents: [],
                flat: flatRows
            )
        }

        // Single O(S) bucketing pass into named project groups + unified `Recents`.
        var projectBuckets: [[(row: DrawerConversationRow, score: Int, index: Int)]] = Array(repeating: [], count: scopedNamedProjects.count)
        var recentsScored: [(row: DrawerConversationRow, score: Int, index: Int)] = []
        var seenMainIds: Set<String> = []
        seenMainIds.reserveCapacity(mainSummaries.count)

        for item in mainSummaries {
            guard seenMainIds.insert(item.summary.cascadeId).inserted else { continue }
            let bucketIdx = resolvedNamedProjectIndex(for: item.summary, isCloud: item.isCloud)
            let row = makeRowModel(from: item.summary, isCloud: item.isCloud)
            guard let score = searchScore(row) else { continue }
            if let bucketIdx {
                projectBuckets[bucketIdx].append((row, score, projectBuckets[bucketIdx].count))
            } else {
                recentsScored.append((row, score, recentsScored.count))
            }
        }

        let recentsRows: [DrawerConversationRow] = hasQuery
            ? recentsScored.sorted { lhs, rhs in
                if lhs.score != rhs.score { return lhs.score > rhs.score }
                return lhs.index < rhs.index
            }.map(\.row)
            : recentsScored.map(\.row)

        let duplicateLocalProjectNames = DeviceGroupingHelper.duplicateLocalProjectNames(in: scopedNamedProjects)
        var groups: [DrawerProjectGroup] = []
        groups.reserveCapacity(scopedNamedProjects.count)
        for (idx, proj) in scopedNamedProjects.enumerated() {
            let bucket = projectBuckets[idx]
            let rows: [DrawerConversationRow] = hasQuery
                ? bucket.sorted { lhs, rhs in
                    if lhs.score != rhs.score { return lhs.score > rhs.score }
                    return lhs.index < rhs.index
                }.map(\.row)
                : bucket.map(\.row)
            let projectNameMatches = hasQuery && ConversationSearchMatcher.scoreProjectTokens(
                name: proj.name,
                normalizedQuery: normalizedQuery,
                tokens: searchTokens
            ) != nil
            if !rows.isEmpty || !hasQuery || projectNameMatches {
                let isCloudProj = (proj.runtime == .cloud)
                let normalizedName = proj.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                let showDisambiguation = !isCloudProj && duplicateLocalProjectNames.contains(normalizedName)
                groups.append(
                    DrawerProjectGroup(
                        id: proj.id,
                        displayName: proj.name,
                        isCloud: isCloudProj,
                        hostName: store.resolvedHostName(
                            forInstanceUuid: proj.originInstanceUuid,
                            fallback: proj.hostName
                        ),
                        originInstanceUuid: proj.originInstanceUuid,
                        showHostDisambiguation: showDisambiguation,
                        conversations: rows
                    )
                )
            }
        }
        // Only suppress empty duplicate project rows within the SAME runtime and SAME local host,
        // so identically named projects opened across two different computers both remain visible.
        let populatedProjectKeys = Set(
            groups
                .filter { !$0.conversations.isEmpty }
                .map {
                    DeviceGroupingHelper.emptyProjectDedupKey(
                        isCloud: $0.isCloud,
                        originInstanceUuid: $0.originInstanceUuid,
                        hostName: $0.hostName,
                        displayName: $0.displayName
                    )
                }
        )
        groups.removeAll {
            $0.conversations.isEmpty && populatedProjectKeys.contains(
                DeviceGroupingHelper.emptyProjectDedupKey(
                    isCloud: $0.isCloud,
                    originInstanceUuid: $0.originInstanceUuid,
                    hostName: $0.hostName,
                    displayName: $0.displayName
                )
            )
        }
        if displayOptions.sortProjectsOrder == "Alphabetical" {
            groups.sort {
                let cmp = $0.displayName.localizedCaseInsensitiveCompare($1.displayName)
                return cmp == .orderedSame ? ($0.id < $1.id) : (cmp == .orderedAscending)
            }
        }

        return DrawerSidebarSnapshot(
            pinned: pinnedRows,
            projects: groups,
            recents: recentsRows,
            flat: []
        )
    }

    private var recentsTargetProjectId: String {
        if store.selectedHostScope == .antigravityCloud {
            return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
        }
        return AntigravityCloudDetector.noProjectDisplayName
    }

    private func copyProjectName(_ value: String) {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = trimmed
        #endif
        store.postActionFeedback(.copied(what: "Project name", "项目名称"))
    }

    private func computeStructuralScopeKey() -> Int {
        var hasher = Hasher()
        hasher.combine(store.selectedHostScope)
        hasher.combine(store.displayOptions.groupBy)
        hasher.combine(store.displayOptions.sortBy)
        hasher.combine(store.displayOptions.newestFirst)
        hasher.combine(store.displayOptions.archivedOnly)
        hasher.combine(store.displayOptions.filterScopeLabel)
        hasher.combine(store.displayOptions.sortProjectsOrder)
        hasher.combine(store.activeCascadeId)
        hasher.combine(store.activeRoute)
        hasher.combine(searchQuery)
        hasher.combine(lang)
        return hasher.finalize()
    }

    private func computeLiveSnapshotTaskKey(structuralScopeKey: Int) -> Int {
        var hasher = Hasher()
        hasher.combine(structuralScopeKey)
        hasher.combine(store.sidebarSnapshotRevision)
        hasher.combine(store.summaries.count)
        hasher.combine(store.projects.count)
        hasher.combine(store.lastFailedSendByCascadeId.count)
        hasher.combine(store.retryingOutboxByCascadeId.count)
        return hasher.finalize()
    }

    public var body: some View {
        let trailingHairlineWidth = 1.0 / max(displayScale, 1.0)
        // While the keep-alive drawer is hidden offscreen, pause live snapshot observation so
        // background sync ticks never recompute drawer list sections until the drawer becomes visible.
        let pauseSnapshotUpdates = !isVisible && usesLiveData && !store.isVerificationMode
        let shouldDeferLiveSnapshot = !pauseSnapshotUpdates && usesLiveData && !store.isVerificationMode && store.summaries.count > 40
        let structuralScopeKey: Int = (!pauseSnapshotUpdates && usesLiveData && !store.isVerificationMode)
            ? computeStructuralScopeKey()
            : 0
        let liveSnapshotTaskKey: Int = (!pauseSnapshotUpdates && usesLiveData && !store.isVerificationMode)
            ? computeLiveSnapshotTaskKey(structuralScopeKey: structuralScopeKey)
            : 0

        VStack(alignment: .leading, spacing: 0) {
            // Head (UE v2-ios-drawer): 30 brand mark on the edge at 16, "PocketIon", 44 round Search ending at 304.
            HStack(spacing: PocketIonSpacing.s8) {
                Button {
                    dismissDrawer()
                } label: {
                    HStack(spacing: PocketIonSpacing.s8) {
                        // ui-standard-allow: ios-radius sidebar brand icon tile squircle (30pt)
                        AntigravityBrandVectorBadge(size: PocketIonSpec.Tile.sidebar, cornerRadius: 8)

                        Text("PocketIon")
                            .pocketIonFont(.headline)
                            .fontWeight(.bold)
                            .tracking(-0.2)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                    }
                    .frame(minHeight: PocketIonMetrics.minTouchTargetPt, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Close sidebar", "关闭侧边栏"))
                .accessibilityIdentifier("btn-close-sidebar")

                Spacer()

                AntigravityGlassIconButton(
                    systemImage: "magnifyingglass",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: 14,
                    iconWeight: .medium,
                    iconTint: AntigravityTheme.inkReading,
                    accessibilityLabel: lang.t("Search sidebar", "搜索侧边栏"),
                    accessibilityIdentifier: "btn-drawer-search"
                ) {
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        isSearchExpanded.toggle()
                        if !isSearchExpanded { searchQuery = "" }
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s6)

            if isSearchExpanded {
                HStack(spacing: PocketIonSpacing.s8) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    let placeholder = PocketIonWords.searchEverything(lang)
                    TextField(
                        placeholder,
                        text: $searchQuery,
                        prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
                    )
                        .pocketIonFont(.subhead, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .tint(AntigravityTheme.inkReading)
                        .accessibilityIdentifier("drawer-search-input")
                    if !searchQuery.isEmpty {
                        Button {
                            searchQuery = ""
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .frame(height: 38)
                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s8)
            }

            let persistentEntry = (!pauseSnapshotUpdates && shouldDeferLiveSnapshot)
                ? Self.cachedPersistentSnapshot(for: store)
                : nil
            let snapshot: DrawerSidebarSnapshot = {
                if pauseSnapshotUpdates {
                    return cachedLiveSnapshot
                        ?? sideEffectState.lastRenderedSnapshot
                        ?? Self.cachedPersistentSnapshot(for: store)?.snapshot
                        ?? DrawerSidebarSnapshot(pinned: [], projects: [], recents: [], flat: [])
                }
                if !shouldDeferLiveSnapshot {
                    let computed = computeSidebarSnapshot()
                    sideEffectState.lastRenderedSnapshot = computed
                    if usesLiveData && !store.isVerificationMode && searchQuery.isEmpty {
                        Self.storePersistentSnapshot(computed, key: liveSnapshotTaskKey, for: store)
                    }
                    return computed
                }
                if let cached = cachedLiveSnapshot, cachedLiveSnapshotKey == liveSnapshotTaskKey {
                    sideEffectState.lastRenderedSnapshot = cached
                    return cached
                }
                if let persistentEntry, persistentEntry.key == liveSnapshotTaskKey {
                    sideEffectState.lastRenderedSnapshot = persistentEntry.snapshot
                    return persistentEntry.snapshot
                }
                if let fallback = cachedLiveSnapshot ?? sideEffectState.lastRenderedSnapshot ?? persistentEntry?.snapshot {
                    return fallback
                }
                let initial = computeSidebarSnapshot()
                sideEffectState.lastRenderedSnapshot = initial
                if searchQuery.isEmpty {
                    Self.storePersistentSnapshot(initial, key: liveSnapshotTaskKey, for: store)
                }
                return initial
            }()
            let sections = snapshot.withoutMarks(for: notLiveIds)
            let pinnedRows = sections.pinned
            let groupBy = store.displayOptions.groupBy
            let pinnedProjectGroups = (store.displayOptions.archivedOnly || groupBy == .none)
                ? []
                : sections.projects.filter { store.isProjectPinned($0.id) }
            let unpinnedProjects = (store.displayOptions.archivedOnly || groupBy == .none)
                ? sections.projects
                : sections.projects.filter { !store.isProjectPinned($0.id) }
            let flatRows = sections.flat
            let recentsRows = sections.recents
            let hasPinnedSection = !pinnedRows.isEmpty || !pinnedProjectGroups.isEmpty
            let isPinnedCollapsed = searchQuery.isEmpty && store.isPinnedSectionCollapsed
            let pinnedEntryCount = pinnedRows.count + pinnedProjectGroups.count
            let pinnedStatusCounts = pinnedProjectGroups.reduce(Self.countStatuses(in: pinnedRows)) { $0 + $1.statusCounts }
            let recentsGroupId = AntigravityCloudDetector.noProjectDisplayName
            let recentsDisplayName = lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
            let isRecentsCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(recentsGroupId)
            let hasRecentsSection = groupBy != .none && !recentsRows.isEmpty
            let recentsStatusCounts = Self.countStatuses(in: recentsRows)

            let validStickySections: Set<DrawerStickySectionKind> = {
                var result: Set<DrawerStickySectionKind> = [.projects]
                if hasPinnedSection && !isPinnedCollapsed { result.insert(.pinned) }
                if hasRecentsSection && !isRecentsCollapsed { result.insert(.recents) }
                return result
            }()
            let projectsById: [String: DrawerProjectGroup] = Dictionary(
                uniqueKeysWithValues: (pinnedProjectGroups + unpinnedProjects).map { ($0.id, $0) }
            )
            let eligibleStickyProjectIds: Set<String> = Set(
                (pinnedProjectGroups + unpinnedProjects)
                    .filter { group in
                        let collapsed = searchQuery.isEmpty && store.isProjectCollapsed(group.id)
                        return !collapsed && !group.conversations.isEmpty
                    }
                    .map(\.id)
            )
            let flatLayout = buildDrawerFlatLayout(
                pinnedRows: pinnedRows,
                flatRows: flatRows,
                recentsRows: recentsRows,
                groupBy: groupBy,
                pinnedProjectGroups: pinnedProjectGroups,
                unpinnedProjects: unpinnedProjects,
                isPinnedCollapsed: isPinnedCollapsed,
                isRecentsCollapsed: isRecentsCollapsed,
                hasRecentsSection: hasRecentsSection,
                recentsGroupId: recentsGroupId,
                recentsDisplayName: recentsDisplayName
            )

            // Fixed navigation: 52 high rows, badges on the 16 edge, names on the 62 line, counts ending at 304.
            VStack(spacing: 0) {
                drawerPrimaryNavRow(
                    badge: AntigravityIconBadge(systemName: "plus", slot: .neutral),
                    title: PocketIonWords.newConversation(lang),
                    testId: "btn-new-conversation",
                    trailing: { EmptyView() }
                ) {
                    if let onNewConversation {
                        onNewConversation()
                    } else {
                        store.discardPendingDraftConversation()
                        store.discardUnsentEmptyLocalDrafts()
                        store.isSidebarPresented = false
                        store.selectedTab = .agents
                        store.activeRoute = .tabRoot
                    }
                }

                drawerPrimaryNavRow(
                    badge: AntigravityIconBadge(systemName: "clock.fill", slot: .violet),
                    title: lang.t("Automations", "自动化"),
                    testId: "drawer-nav-automations",
                    trailing: {
                        DrawerAutomationCountView(store: store)
                    }
                ) {
                    if let onOpenAutomations {
                        onOpenAutomations()
                    } else {
                        store.discardPendingDraftConversation()
                        store.discardUnsentEmptyLocalDrafts()
                        store.isSidebarPresented = false
                        store.selectedTab = .automations
                        store.activeRoute = .tabRoot
                    }
                }

                drawerPrimaryNavRow(
                    badge: AntigravityIconBadge(glyph: .puzzle, slot: .cyan),
                    title: lang.t("Plugins", "插件"),
                    testId: "drawer-nav-customizations",
                    trailing: { EmptyView() }
                ) {
                    if let onOpenCustomizations {
                        onOpenCustomizations()
                    } else {
                        store.discardPendingDraftConversation()
                        store.discardUnsentEmptyLocalDrafts()
                        store.isSidebarPresented = false
                        store.openGlobalCustomizations()
                    }
                }
            }
            .padding(.bottom, PocketIonSpacing.s6)

            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)
                .padding(.horizontal, PocketIonSpacing.s16)

            // Reset scroll offset and sticky header state whenever filter/scope/grouping
            // changes so shrinking the list (e.g., enabling Archived Only while scrolled down)
            // never leaves the LazyVStack viewport stranded on a blank offset.
            let drawerScrollResetKey = DrawerStickyHeaderResolver.scrollResetKey(
                archivedOnly: store.displayOptions.archivedOnly,
                filterScopeLabel: store.displayOptions.filterScopeLabel,
                groupByRawValue: store.displayOptions.groupBy.rawValue,
                hostScopeId: store.selectedHostScope.id,
                searchQuery: searchQuery
            )
            let hasAnyVisibleDrawerContent = !pinnedRows.isEmpty
                || !pinnedProjectGroups.isEmpty
                || (groupBy == .none
                    ? !flatRows.isEmpty
                    : (!unpinnedProjects.isEmpty || !recentsRows.isEmpty))

            // Rows that come while the grey bars have to stay wait with them.
            let shownEntries: [DrawerFlatEntry] = {
                guard hasAnyVisibleDrawerContent else {
                    sideEffectState.entriesWithoutRows = flatLayout.entries
                    return flatLayout.entries
                }
                return areDrawerBarsShowing ? sideEffectState.entriesWithoutRows : flatLayout.entries
            }()

            let trimmedDrawerSearchQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
            #if canImport(UIKit)
            let collectionEntries: [DrawerFlatEntry] = {
                guard !hasAnyVisibleDrawerContent || areDrawerBarsShowing else {
                    return shownEntries
                }
                return shownEntries + [
                    .emptyOrLoadingState(
                        hasAnyVisibleContent: hasAnyVisibleDrawerContent,
                        canWait: !hasAnyVisibleDrawerContent
                            && trimmedDrawerSearchQuery.isEmpty
                            && !isPullRefreshing,
                        searchQuery: trimmedDrawerSearchQuery,
                        archivedOnly: store.displayOptions.archivedOnly,
                        filterScopeLabel: store.displayOptions.filterScopeLabel,
                        isPullRefreshing: isPullRefreshing
                    )
                ]
            }()
            DrawerListCollectionView(
                entries: collectionEntries,
                stickyIndexMap: flatLayout.stickyIndexMap,
                scrollResetKey: drawerScrollResetKey,
                isPullToRefreshEnabled: usesLiveData && store.hasPairedBackend,
                isVisible: isVisible,
                isVerificationMode: store.isVerificationMode,
                isLiveBackendConnected: store.isLiveBackendConnected,
                reduceMotion: reduceMotion,
                lang: lang,
                colorScheme: colorScheme,
                dynamicTypeSize: dynamicTypeSize,
                pageNow: pageNow,
                minuteTick: pageNow.now,
                stickyTracker: stickyTracker,
                onAttachController: { controller in
                    sideEffectState.listController = controller
                },
                onPullToRefresh: {
                    guard usesLiveData, store.hasPairedBackend else { return }
                    isPullRefreshing = true
                    defer { isPullRefreshing = false }
                    await store.refreshFromDrawerPull()
                },
                onScrollingChanged: { scrolling in
                    store.isUiBusyForPreload = scrolling
                    preloadCoalescer.setScrolling(scrolling) { ids in
                        store.requestPreloadForVisibleConversations(ids)
                    }
                },
                onConversationVisible: { conversationId in
                    preloadCoalescer.handleVisible(id: conversationId) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                },
                onSelectConversation: { conversationId in
                    if let onOpenConversation {
                        onOpenConversation(conversationId)
                    } else {
                        store.isSidebarPresented = false
                        store.selectCascade(conversationId)
                    }
                },
                onContextMenuConfiguration: { entry in
                    makeDrawerContextMenuConfiguration(for: entry)
                },
                otherCellContent: { entry in
                    drawerFlatEntryView(
                        entry,
                        scrollResetKey: drawerScrollResetKey,
                        useUIKitContextMenu: true
                    )
                    .environment(\.appLanguage, lang)
                    .environment(\.dynamicTypeSize, dynamicTypeSize)
                    .dynamicTypeSize(...DynamicTypeSize.accessibility2)
                    .environment(pageNow)
                }
            )
            .onChange(of: liveSnapshotTaskKey, initial: true) { _, _ in
                guard isVisible, usesLiveData, !store.isVerificationMode, !shouldDeferLiveSnapshot else { return }
                store.recordDrawerSnapshot(pinned: sections.pinned.count, projects: sections.projects.count,
                                           recent: sections.recents.count, flat: sections.flat.count)
            }
            .overlay(alignment: .top) {
                DrawerStickyOverlayView(
                    tracker: stickyTracker,
                    validSections: validStickySections,
                    eligibleProjectIds: eligibleStickyProjectIds,
                    hairlineHeight: trailingHairlineWidth,
                    tier1Content: { section, activeComputerTitle in
                        switch section {
                        case .pinned:
                            drawerPinnedSectionHeader(
                                isPinnedCollapsed: isPinnedCollapsed,
                                pinnedEntryCount: pinnedEntryCount,
                                pinnedStatusCounts: pinnedStatusCounts,
                                isSticky: true,
                                onCollapseFromSticky: {
                                    sideEffectState.listController?.scrollToItem(id: "section-pinned", animated: false)
                                }
                            )
                        case .projects:
                            drawerProjectsSectionHeader(
                                groupBy: groupBy,
                                titleOverride: activeComputerTitle,
                                isSticky: true
                            )
                        case .recents:
                            drawerRecentsSectionHeader(
                                recentsGroupId: recentsGroupId,
                                recentsDisplayName: recentsDisplayName,
                                recentsCount: recentsRows.count,
                                recentsStatusCounts: recentsStatusCounts,
                                isRecentsCollapsed: isRecentsCollapsed,
                                isSticky: true,
                                attachSwiftUIContextMenu: true
                            )
                        }
                    },
                    tier2Content: { projectId, section in
                        if let group = projectsById[projectId] {
                            let isPinnedGroup = (section == .pinned)
                            let isNested = !isPinnedGroup && groupBy == .host
                            drawerProjectGroupHeaderRow(
                                group,
                                nestedUnderRuntime: isNested,
                                isPinnedGroup: isPinnedGroup,
                                isSticky: true,
                                attachSwiftUIContextMenu: true
                            )
                        }
                    }
                )
            }
            // The list fades out above the footer instead of being cut by its line.
            .overlay(alignment: .bottom) {
                LinearGradient(
                    colors: [AntigravityTheme.surfaceSheet.opacity(0), AntigravityTheme.surfaceSheet],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: PocketIonSpec.Sheet.pinnedFade)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            }
            #else
            // Single flat LazyVStack fallback on non-UIKit platforms.
            ScrollViewReader { scrollProxy in
                ScrollView(.vertical, showsIndicators: false) {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(shownEntries) { entry in
                            drawerFlatEntryView(
                                entry,
                                scrollResetKey: drawerScrollResetKey,
                                useUIKitContextMenu: false
                            )
                            .transition(disclosureTransition)
                        }

                    // Zero-height bottom sentinel anchoring the trailing edge of the final section/project
                    // so conversation rows never require `.onGeometryChange` modifiers.
                    Color.clear
                        .frame(height: 0)
                        .modifier(
                            DrawerStickyHeaderBoundsModifier(
                                entryId: DrawerStickyIndexMap.listEndSentinelId,
                                coordinateSpaceName: Self.drawerContentCoordinateSpace,
                                tracker: stickyTracker,
                                resetKey: drawerScrollResetKey
                            )
                        )

                    if !hasAnyVisibleDrawerContent || areDrawerBarsShowing {
                        DrawerWithoutRowsView(
                            store: store,
                            canWait: !hasAnyVisibleDrawerContent
                                && trimmedDrawerSearchQuery.isEmpty
                                && !isPullRefreshing,
                            isShowing: $areDrawerBarsShowing
                        ) {
                            if !hasAnyVisibleDrawerContent {
                                drawerStateCard(searchedFor: trimmedDrawerSearchQuery)
                            }
                        }
                    }
                }
                .padding(.bottom, PocketIonSpacing.s16)
                .coordinateSpace(name: Self.drawerContentCoordinateSpace)
                .antigravityPullToRefreshStyle(isEnabled: usesLiveData && store.hasPairedBackend)
            }
            .onChange(of: liveSnapshotTaskKey, initial: true) { _, _ in
                guard isVisible, usesLiveData, !store.isVerificationMode, !shouldDeferLiveSnapshot else { return }
                store.recordDrawerSnapshot(pinned: sections.pinned.count, projects: sections.projects.count,
                                           recent: sections.recents.count, flat: sections.flat.count)
            }
            .antigravityRefreshable(isEnabled: usesLiveData && store.hasPairedBackend) {
                guard usesLiveData, store.hasPairedBackend else { return }
                isPullRefreshing = true
                defer { isPullRefreshing = false }
                await store.refreshFromDrawerPull()
            }
            .onScrollGeometryChange(for: Double.self) { geometry in
                Double(geometry.contentOffset.y + geometry.contentInsets.top)
            } action: { _, offsetY in
                stickyTracker.updateScrollOffset(offsetY)
            }
            .onScrollPhaseChange { _, newPhase in
                preloadCoalescer.setScrolling(newPhase != .idle) { ids in
                    store.requestPreloadForVisibleConversations(ids)
                }
            }
            .id(drawerScrollResetKey)
            .onChange(of: drawerScrollResetKey, initial: true) { _, newKey in
                stickyTracker.syncResetKey(newKey)
            }
            .onChange(of: flatLayout.stickyIndexMap, initial: true) { _, indexMap in
                stickyTracker.updateIndexMap(indexMap)
            }
            .overlay(alignment: .top) {
                DrawerStickyOverlayView(
                    tracker: stickyTracker,
                    validSections: validStickySections,
                    eligibleProjectIds: eligibleStickyProjectIds,
                    hairlineHeight: trailingHairlineWidth,
                    tier1Content: { section, activeComputerTitle in
                        switch section {
                        case .pinned:
                            drawerPinnedSectionHeader(
                                isPinnedCollapsed: isPinnedCollapsed,
                                pinnedEntryCount: pinnedEntryCount,
                                pinnedStatusCounts: pinnedStatusCounts,
                                isSticky: true,
                                onCollapseFromSticky: {
                                    scrollProxy.scrollTo("section-pinned", anchor: .top)
                                }
                            )
                        case .projects:
                            drawerProjectsSectionHeader(
                                groupBy: groupBy,
                                titleOverride: activeComputerTitle,
                                isSticky: true
                            )
                        case .recents:
                            drawerRecentsSectionHeader(
                                recentsGroupId: recentsGroupId,
                                recentsDisplayName: recentsDisplayName,
                                recentsCount: recentsRows.count,
                                recentsStatusCounts: recentsStatusCounts,
                                isRecentsCollapsed: isRecentsCollapsed,
                                isSticky: true,
                                attachSwiftUIContextMenu: true
                            )
                        }
                    },
                    tier2Content: { projectId, section in
                        if let group = projectsById[projectId] {
                            let isPinnedGroup = (section == .pinned)
                            let isNested = !isPinnedGroup && groupBy == .host
                            drawerProjectGroupHeaderRow(
                                group,
                                nestedUnderRuntime: isNested,
                                isPinnedGroup: isPinnedGroup,
                                isSticky: true,
                                attachSwiftUIContextMenu: true
                            )
                        }
                    }
                )
            }
            // The list fades out above the footer instead of being cut by its line.
            .overlay(alignment: .bottom) {
                LinearGradient(
                    colors: [AntigravityTheme.surfaceSheet.opacity(0), AntigravityTheme.surfaceSheet],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: PocketIonSpec.Sheet.pinnedFade)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            }
            }
            #endif

            // Pinned footer: gear on the 16 edge, "Settings" on the 62 line, the computer ending at 304.
            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)
                .padding(.bottom, PocketIonSpacing.s8)

            Button {
                if let onOpenSettings {
                    onOpenSettings()
                } else {
                    store.discardPendingDraftConversation()
                    store.discardUnsentEmptyLocalDrafts()
                    store.isSidebarPresented = false
                    store.activeRoute = .pairingSettings
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s12) {
                    AntigravityIconBadge(systemName: "gearshape.fill", slot: .neutral)

                    let title = Text(lang.t("Settings", "设置"))
                        .pocketIonFont(.calloutSemibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    if isLargeText {
                        // Next to a large word there is no room for the computer's name.
                        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                            title
                            DrawerFooterHostStatusView(store: store)
                        }
                        Spacer(minLength: 0)
                    } else {
                        // The computer's name gets shorter first.
                        title.layoutPriority(1)
                        Spacer(minLength: PocketIonSpacing.s8)
                        DrawerFooterHostStatusView(store: store)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s6)
                .frame(maxWidth: .infinity, minHeight: PocketIonSpacing.streamCardMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.pocketIonRow)
            .accessibilityIdentifier(PocketIonAccessibilityID.Home.drawerNavSettings)
        }
        // 200 %, as on every page (`STANDARD.md`, Large text).
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .background(AntigravityTheme.surfaceSheet.ignoresSafeArea())
        .overlay(alignment: .trailing) {
            Rectangle()
                .fill(AntigravityTheme.cardBorder)
                .frame(width: trailingHairlineWidth)
                .ignoresSafeArea(edges: .vertical)
        }
        .ignoresSafeArea(.keyboard, edges: .bottom)

        .alert(
            PocketIonWords.renameConversation(lang),
            isPresented: Binding(
                get: { renameTargetRow != nil },
                set: { presented in
                    if !presented {
                        renameTargetRow = nil
                        renameDraftTitle = ""
                    }
                }
            )
        ) {
            TextField(PocketIonWords.conversationName(lang), text: $renameDraftTitle)
            Button(PocketIonWords.cancel(lang), role: .cancel) {
                renameTargetRow = nil
                renameDraftTitle = ""
            }
            Button(lang.t("Save", "保存")) {
                if let target = renameTargetRow {
                    let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty {
                        store.renameCascade(target.id, newTitle: trimmed)
                    }
                }
                renameTargetRow = nil
                renameDraftTitle = ""
            }
            .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .pocketIonAlert(
            $deleteTargetRow,
            language: lang,
            words: { _ in .deleteConversation(lang) },
            onConfirm: { store.deleteCascade($0.id) }
        )
        // The drawer stays in memory while it is closed.
        .pageNow(pageNow, isShown: isVisible)
        .onAppear {
            if isVisible {
                scheduleDrawerOpenSideEffects(includeOfflineRecovery: store.isSidebarPresented)
            } else if usesLiveData && !store.isVerificationMode && cachedLiveSnapshot == nil {
                // Idle keep-alive prewarm: populate the initial snapshot once offscreen so the
                // very first drawer open renders rows immediately without firing network refreshes.
                sideEffectState.prewarmSnapshotTask?.cancel()
                sideEffectState.prewarmSnapshotTask = Task { @MainActor in
                    await Task.yield()
                    guard !Task.isCancelled, cachedLiveSnapshot == nil else { return }
                    let scopeKey = computeStructuralScopeKey()
                    let taskKey = computeLiveSnapshotTaskKey(structuralScopeKey: scopeKey)
                    let snapshot = computeSidebarSnapshot()
                    sideEffectState.lastRenderedSnapshot = snapshot
                    sideEffectState.lastComputedSnapshotKey = taskKey
                    sideEffectState.lastStructuralScopeKey = scopeKey
                    cachedLiveSnapshot = snapshot
                    cachedLiveSnapshotKey = taskKey
                    if searchQuery.isEmpty {
                        Self.storePersistentSnapshot(snapshot, key: taskKey, for: store)
                    }
                }
            }
        }
        .onChange(of: isVisible) { _, visible in
            if visible {
                sideEffectState.prewarmSnapshotTask?.cancel()
                sideEffectState.prewarmSnapshotTask = nil
                // The observer is gone while the sidebar is closed: a computer lost meanwhile counts from the first frame on.
                if usesLiveData { notLiveIds = store.notLiveConversationIds }
                scheduleDrawerOpenSideEffects(includeOfflineRecovery: true)
            } else {
                partOfProject = nil
                sideEffectState.openSideEffectTask?.cancel()
                sideEffectState.openSideEffectTask = nil
                store.isUiBusyForPreload = false
                preloadCoalescer.reset()
                stickyTracker.reset()
                isPinnedOpen = false
            }
        }
        .background {
            if isVisible && usesLiveData {
                SidebarNotLiveObserver(store: store, ids: $notLiveIds)
            }
        }
        .onDisappear {
            sideEffectState.openSideEffectTask?.cancel()
            sideEffectState.openSideEffectTask = nil
            sideEffectState.copiedFeedbackTask?.cancel()
            sideEffectState.copiedFeedbackTask = nil
            sideEffectState.prewarmSnapshotTask?.cancel()
            sideEffectState.prewarmSnapshotTask = nil
            store.isUiBusyForPreload = false
            preloadCoalescer.reset()
        }
        .onChange(of: searchQuery) { _, _ in
            stickyTracker.reset()
        }
        .task(id: liveSnapshotTaskKey) { @MainActor in
            guard shouldDeferLiveSnapshot, liveSnapshotTaskKey != 0 else { return }
            defer {
                if !Task.isCancelled, let snapshot = sideEffectState.lastRenderedSnapshot {
                    store.recordDrawerSnapshot(pinned: snapshot.pinned.count, projects: snapshot.projects.count,
                                               recent: snapshot.recents.count, flat: snapshot.flat.count)
                }
            }
            if let cached = cachedLiveSnapshot, cachedLiveSnapshotKey == liveSnapshotTaskKey {
                sideEffectState.lastRenderedSnapshot = cached
                sideEffectState.lastComputedSnapshotKey = liveSnapshotTaskKey
                sideEffectState.lastStructuralScopeKey = structuralScopeKey
                return
            }
            if let persistent = Self.cachedPersistentSnapshot(for: store), persistent.key == liveSnapshotTaskKey {
                sideEffectState.lastRenderedSnapshot = persistent.snapshot
                sideEffectState.lastComputedSnapshotKey = liveSnapshotTaskKey
                sideEffectState.lastStructuralScopeKey = structuralScopeKey
                cachedLiveSnapshot = persistent.snapshot
                cachedLiveSnapshotKey = liveSnapshotTaskKey
                return
            }
            guard sideEffectState.lastComputedSnapshotKey != liveSnapshotTaskKey else { return }
            let hasWarmSnapshot = (cachedLiveSnapshot != nil || sideEffectState.lastRenderedSnapshot != nil)
            if !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                try? await Task.sleep(for: .milliseconds(100))
                guard !Task.isCancelled else { return }
            } else if hasWarmSnapshot && sideEffectState.lastStructuralScopeKey == structuralScopeKey {
                // Coalesce rapid background `sidebarSnapshotRevision` bursts (summary stream / preload
                // hydration) and avoid running `computeSidebarSnapshot()` mid-open-spring.
                try? await Task.sleep(for: .milliseconds(360))
                guard !Task.isCancelled else { return }
            } else if hasWarmSnapshot {
                // Yield past the triggering Frame 0 transaction commit so `.task(id:)` never runs
                // synchronously inside the swipe/open `onChange` dispatch.
                await Task.yield()
                guard !Task.isCancelled else { return }
            }
            let updated = computeSidebarSnapshot()
            sideEffectState.lastRenderedSnapshot = updated
            sideEffectState.lastComputedSnapshotKey = liveSnapshotTaskKey
            sideEffectState.lastStructuralScopeKey = structuralScopeKey
            cachedLiveSnapshot = updated
            cachedLiveSnapshotKey = liveSnapshotTaskKey
            if searchQuery.isEmpty {
                Self.storePersistentSnapshot(updated, key: liveSnapshotTaskKey, for: store)
            }
        }
    }

    /// Opening and closing in the list. Under Reduce Motion nothing moves, the rows only fade.
    private func disclose(opens: Bool, _ change: () -> Void) {
        if reduceMotion {
            change()
        } else {
            withAnimation(AntigravityMotion.inPlace(opens: opens), change)
        }
    }

    private func discloseProject(_ id: String, rows: Int, opens: Bool, isSticky: Bool) {
        let toggle = { store.toggleProjectCollapsedPersisted(id) }
        switch reduceMotion ? .all : DisclosurePlan.of(rows: rows, headerSticks: isSticky) {
        case .all:
            partOfProject = nil
            disclose(opens: opens, toggle)
        case .atOnce:
            withoutMotion {
                partOfProject = nil
                toggle()
            }
        case .first(let count):
            let part = DrawerProjectPart(projectId: id, rows: count)
            withoutMotion { partOfProject = part }
            // One update later, so that the rows that are far away are gone before the others move.
            Task {
                withAnimation(AntigravityMotion.inPlace(opens: opens), toggle) {
                    guard partOfProject == part else { return }
                    withoutMotion { partOfProject = nil }
                }
            }
        }
    }

    private func withoutMotion(_ change: () -> Void) {
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction, change)
    }

    private func rowsInList(_ rows: [DrawerConversationRow], of projectId: String) -> [DrawerConversationRow] {
        guard let partOfProject, partOfProject.projectId == projectId else { return rows }
        return Array(rows.prefix(partOfProject.rows))
    }

    private var disclosureTransition: AnyTransition {
        reduceMotion ? .opacity.animation(.easeInOut(duration: PocketIonSpec.Motion.Base.fade)) : .opacity
    }

    private func drawerPinnedSectionHeader(
        isPinnedCollapsed: Bool,
        pinnedEntryCount: Int,
        pinnedStatusCounts: SidebarTaskStatusCounts = .empty,
        isSticky: Bool,
        onCollapseFromSticky: (() -> Void)? = nil
    ) -> some View {
        let pinnedLabel = lang.t("Pinned", "已置顶")
        let toggleAction: () -> Void = {
            let collapsing = !isPinnedCollapsed
            disclose(opens: !collapsing) {
                if collapsing { isPinnedOpen = false }
                store.togglePinnedSectionCollapsedPersisted()
                if collapsing && isSticky {
                    onCollapseFromSticky?()
                }
            }
        }
        return HStack(spacing: PocketIonSpacing.s2) {
            Button(action: toggleAction) {
                SidebarTitleLine(
                    isLargeText: isLargeText,
                    signals: isPinnedCollapsed && pinnedStatusCounts.hasAny
                        ? SidebarSignalsView(
                            counts: pinnedStatusCounts,
                            language: lang,
                            idPrefix: isSticky ? "sticky-sidebar-pinned-collapsed" : "sidebar-pinned-collapsed"
                        )
                        : nil
                ) {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(pinnedLabel)
                            .pocketIonFont(.eyebrow)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                        Text("· \(pinnedEntryCount)")
                            .pocketIonFont(.eyebrow)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize()
                            .accessibilityLabel("\(pinnedEntryCount)")
                            .accessibilityIdentifier(isSticky ? "sticky-sidebar-pinned-collapsed-count" : "sidebar-pinned-collapsed-count")
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 36, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(isPinnedCollapsed ? lang.t("Collapsed", "已收起") : lang.t("Expanded", "已展开"))
            .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-pinned" : "sidebar-section-pinned")

            Button(action: toggleAction) {
                SidebarDisclosureChevron(isCollapsed: isPinnedCollapsed)
                    .frame(width: 34, height: 36, alignment: .trailing)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPinnedCollapsed ? lang.t("Expand \(pinnedLabel)", "展开 \(pinnedLabel)") : lang.t("Collapse \(pinnedLabel)", "收起 \(pinnedLabel)"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-pinned" : "btn-toggle-pinned")
        }
        .frame(minHeight: 36)
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, PocketIonSpacing.s8)
    }

    private func drawerProjectsSectionHeader(
        groupBy: DisplayGroupBy,
        titleOverride: String? = nil,
        isSticky: Bool
    ) -> some View {
        let resolvedTitle: String = {
            if let override = titleOverride?.trimmingCharacters(in: .whitespacesAndNewlines), !override.isEmpty {
                return override
            }
            return groupBy == .none ? lang.t("Conversations", "对话") : lang.t("Projects", "项目")
        }()
        return HStack(spacing: 0) {
            Text(resolvedTitle)
                .pocketIonFont(.eyebrow)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
                .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-projects" : "sidebar-section-projects")

            Spacer()

            Button {
                if let onOpenDisplayOptions {
                    onOpenDisplayOptions()
                } else {
                    store.presentedSheet = .displayOptions
                }
            } label: {
                Image(systemName: "line.3.horizontal.decrease")
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 38, height: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Display options", "显示选项"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-display-options" : "btn-display-options")

            Button {
                if let onOpenNewProject {
                    onOpenNewProject()
                } else {
                    store.presentedSheet = .createProject
                }
            } label: {
                PocketIonGlyphView(.folderPlus, side: 19)
                    .padding(.trailing, -2)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 36, height: 36, alignment: .trailing)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(PocketIonWords.newProject(lang))
            .accessibilityIdentifier(isSticky ? "sticky-btn-new-project" : "btn-new-project")
        }
        .frame(minHeight: 36)
        .padding(.horizontal, PocketIonSpacing.s16)
    }

    private func drawerRecentsSectionHeader(
        recentsGroupId: String,
        recentsDisplayName: String,
        recentsCount: Int,
        recentsStatusCounts: SidebarTaskStatusCounts = .empty,
        isRecentsCollapsed: Bool,
        isSticky: Bool,
        attachSwiftUIContextMenu: Bool = true
    ) -> some View {
        let toggleAction: () -> Void = {
            discloseProject(recentsGroupId, rows: recentsCount, opens: isRecentsCollapsed, isSticky: isSticky)
        }
        let headerButton = Button(action: toggleAction) {
            SidebarTitleLine(
                isLargeText: isLargeText,
                signals: isRecentsCollapsed && recentsStatusCounts.hasAny
                    ? SidebarSignalsView(
                        counts: recentsStatusCounts,
                        language: lang,
                        idPrefix: isSticky ? "sticky-project-collapsed" : "project-collapsed",
                        idSuffix: recentsGroupId
                    )
                    : nil
            ) {
                HStack(spacing: PocketIonSpacing.s4) {
                    Text(recentsDisplayName)
                        .pocketIonFont(.eyebrow)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    if isRecentsCollapsed {
                        Text("· \(recentsCount)")
                            .pocketIonFont(.eyebrow)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize()
                            .accessibilityLabel("\(recentsCount)")
                            .accessibilityIdentifier(isSticky ? "sticky-project-collapsed-count-\(recentsGroupId)" : "project-collapsed-count-\(recentsGroupId)")
                    }
                }
            }
            .frame(maxWidth: .infinity, minHeight: 36, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-recents" : "project-header-\(recentsGroupId)")

        return HStack(spacing: 0) {
            if attachSwiftUIContextMenu {
                headerButton
                    .contentShape(
                        .contextMenuPreview,
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    )
                    .contextMenu {
                        Button {
                            if let onOpenConversation {
                                onOpenConversation("new-\(recentsTargetProjectId)")
                            } else {
                                store.isSidebarPresented = false
                                _ = store.createConversationInProject(recentsTargetProjectId)
                            }
                        } label: {
                            Label(PocketIonWords.newConversation(lang), systemImage: "plus.bubble")
                        }
                    } preview: {
                        CompactContextPreviewCard(
                            title: recentsDisplayName,
                            subtitle: lang.t("\(recentsCount) conversations", "\(recentsCount) 个对话"),
                            systemImage: "clock.fill",
                            accentSlot: .neutral
                        )
                    }
            } else {
                headerButton
            }

            Button(action: toggleAction) {
                SidebarDisclosureChevron(isCollapsed: isRecentsCollapsed)
                    .frame(width: 32, height: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isRecentsCollapsed ? lang.t("Expand \(recentsDisplayName)", "展开 \(recentsDisplayName)") : lang.t("Collapse \(recentsDisplayName)", "收起 \(recentsDisplayName)"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-project-\(recentsGroupId)" : "btn-toggle-project-\(recentsGroupId)")

            Button {
                if let onOpenConversation {
                    onOpenConversation("new-\(recentsTargetProjectId)")
                } else {
                    store.isSidebarPresented = false
                    _ = store.createConversationInProject(recentsTargetProjectId)
                }
            } label: {
                SidebarAddGlyph()
                    .frame(width: 36, height: 36, alignment: .trailing)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-btn-add-conv-\(recentsGroupId)" : "btn-add-conv-\(recentsGroupId)")
        }
        .padding(.horizontal, PocketIonSpacing.s16)
    }

    private func drawerRuntimeSectionHeader(
        sectionKey: String,
        collapseId: String,
        title: String,
        isCloud: Bool,
        scope: AgentsHostFilterScope,
        accessibilityId: String,
        projectCount: Int,
        statusCounts: SidebarTaskStatusCounts,
        isCollapsed: Bool,
        hostStatus: HostStatusShown
    ) -> some View {
        let statusWord = hostStatus.hostStatusWord(lang)
        let isOnline = statusWord == nil && hostStatus.state != .trying
        let isTrying = hostStatus.state == .trying
        let statusSlot = hostStatus.hostStatusSlot()
        let nameColor = isOnline ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary
        let voice = DeviceGroupingHelper.computerRowVoice(
            title: title,
            projectCount: projectCount,
            isCollapsed: isCollapsed,
            statusCounts: statusCounts,
            hostStatusWord: statusWord,
            language: lang
        )

        @ViewBuilder
        var statusAndSignals: some View {
            HStack(spacing: PocketIonSpec.Distance.inline) {
                if isCollapsed && statusCounts.hasAny {
                    SidebarSignalsView(
                        counts: statusCounts,
                        language: lang,
                        idPrefix: "sidebar-computer-collapsed",
                        idSuffix: sectionKey
                    )
                }
                if !isOnline, let statusWord {
                    HStack(spacing: PocketIonSpacing.s6) {
                        if isTrying {
                            PocketIonRingSpinner(isAnimated: !store.isVerificationMode, size: PocketIonSpec.Ring.inline)
                        } else {
                            Circle()
                                .fill(statusSlot.swatchColor)
                                .frame(width: PocketIonSpec.Row.dot, height: PocketIonSpec.Row.dot)
                        }
                        Text(statusWord)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(isTrying ? AntigravityTheme.inkSecondary : statusSlot.textColor)
                            .lineLimit(1)
                            .fixedSize()
                    }
                }
            }
        }

        return Button {
            disclose(opens: isCollapsed) {
                store.toggleProjectCollapsedPersisted(collapseId)
            }
        } label: {
            HStack(spacing: PocketIonSpec.Distance.iconGap) {
                Group {
                    if isCloud {
                        AntigravityIconBadge(systemName: "cloud.fill", slot: .neutral)
                    } else {
                        AntigravityIconBadge(glyph: .laptop, slot: .neutral)
                    }
                }
                .opacity(isOnline ? 1 : 0.6)

                VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(title)
                            .pocketIonFont(.calloutSemibold)
                            .foregroundStyle(nameColor)
                            .lineLimit(nameLineLimit)
                            .multilineTextAlignment(.leading)
                            .truncationMode(.tail)
                        if isCollapsed {
                            Text("· \(projectCount)")
                                .pocketIonFont(.callout)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .fixedSize()
                                .accessibilityIdentifier("computer-collapsed-count-\(sectionKey)")
                        }
                        if !isLargeText {
                            Spacer(minLength: PocketIonSpec.Distance.inline)
                            statusAndSignals
                        }
                    }
                    if isLargeText && ((isCollapsed && statusCounts.hasAny) || (!isOnline && statusWord != nil)) {
                        statusAndSignals
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                SidebarDisclosureChevron(isCollapsed: isCollapsed)
                    .frame(width: 24, height: 36, alignment: .trailing)
            }
            .padding(.horizontal, PocketIonSpec.Distance.edge)
            .padding(.vertical, isLargeText ? PocketIonSpacing.s6 : 0)
            .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Row.one, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(voice)
        .accessibilityValue(isCollapsed ? lang.t("Collapsed", "已收起") : lang.t("Expanded", "已展开"))
        .accessibilityIdentifier(accessibilityId)
    }

    @ViewBuilder
    private func drawerStateCard(searchedFor query: String) -> some View {
        let isArchive = store.displayOptions.archivedOnly
        Group {
            if !query.isEmpty {
                PocketIonStateCard(
                    systemImage: "magnifyingglass",
                    title: PocketIonWords.noMatches(query, lang),
                    message: PocketIonWords.searchLooksAt(lang),
                    actionTitle: PocketIonWords.clearSearch(lang),
                    actionIdentifier: "btn-clear-search"
                ) {
                    searchQuery = ""
                }
                .accessibilityIdentifier("sidebar-empty-search-state")
            } else if !isPullRefreshing, isArchive || store.displayOptions.filterScopeLabel != "All conversations" {
                PocketIonStateCard(
                    systemImage: isArchive ? "archivebox" : "line.3.horizontal.decrease",
                    title: isArchive
                        ? PocketIonWords.noArchived(lang)
                        : PocketIonWords.noMatching(lang),
                    actionTitle: lang.t("Show all conversations", "显示全部对话"),
                    actionIdentifier: "btn-sidebar-clear-filter"
                ) {
                    store.updateDisplayOptions {
                        $0.archivedOnly = false
                        $0.filterScopeLabel = "All conversations"
                    }
                }
                .accessibilityIdentifier("sidebar-empty-filter-state")
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s8)
    }

    @ViewBuilder
    private func drawerFlatEntryView(
        _ entry: DrawerFlatEntry,
        scrollResetKey: String,
        useUIKitContextMenu: Bool
    ) -> some View {
        switch entry {
        case .sectionSpacer(let id, let height):
            if useUIKitContextMenu {
                Color.clear
                    .frame(height: height)
            } else {
                Color.clear
                    .frame(height: height)
                    .modifier(
                        DrawerStickyHeaderBoundsModifier(
                            entryId: id,
                            coordinateSpaceName: Self.drawerContentCoordinateSpace,
                            tracker: stickyTracker,
                            resetKey: scrollResetKey
                        )
                    )
            }

        case .pinnedHeader(let isCollapsed, let entryCount, let statusCounts):
            let header = drawerPinnedSectionHeader(
                isPinnedCollapsed: isCollapsed,
                pinnedEntryCount: entryCount,
                pinnedStatusCounts: statusCounts,
                isSticky: false
            )
            if useUIKitContextMenu {
                header
            } else {
                header
                    .modifier(
                        DrawerStickyHeaderBoundsModifier(
                            entryId: entry.id,
                            coordinateSpaceName: Self.drawerContentCoordinateSpace,
                            tracker: stickyTracker,
                            sectionKind: .pinned,
                            resetKey: scrollResetKey
                        )
                    )
            }

        case .pinnedConversation(let row):
            if useUIKitContextMenu {
                drawerConversationItem(row, nameStart: PocketIonSpec.NameStart.section, attachSwiftUIContextMenu: false)
            } else {
                drawerConversationItem(row, nameStart: PocketIonSpec.NameStart.section, attachSwiftUIContextMenu: true)
                    .onAppear {
                        preloadCoalescer.handleVisible(id: row.id) { id in
                            store.requestPreloadForVisibleConversation(id)
                        }
                    }
            }

        case .pinnedMore(let hiddenCount, let statusCounts):
            SidebarPinnedMoreRow(hiddenCount: hiddenCount, counts: statusCounts, language: lang) {
                disclose(opens: true) { isPinnedOpen = true }
            }

        case .projectsSectionHeader(let groupBy):
            let header = drawerProjectsSectionHeader(
                groupBy: groupBy,
                isSticky: false
            )
            if useUIKitContextMenu {
                header
            } else {
                header
                    .modifier(
                        DrawerStickyHeaderBoundsModifier(
                            entryId: entry.id,
                            coordinateSpaceName: Self.drawerContentCoordinateSpace,
                            tracker: stickyTracker,
                            sectionKind: .projects,
                            resetKey: scrollResetKey
                        )
                    )
            }

        case .runtimeSectionHeader(
            let sectionKey,
            let collapseId,
            let title,
            let isCloud,
            let scope,
            let accessibilityId,
            let projectCount,
            let statusCounts,
            let isCollapsed,
            let hostStatus
        ):
            let header = drawerRuntimeSectionHeader(
                sectionKey: sectionKey,
                collapseId: collapseId,
                title: title,
                isCloud: isCloud,
                scope: scope,
                accessibilityId: accessibilityId,
                projectCount: projectCount,
                statusCounts: statusCounts,
                isCollapsed: isCollapsed,
                hostStatus: hostStatus
            )
            if useUIKitContextMenu {
                header
            } else {
                header
                    .modifier(
                        DrawerStickyHeaderBoundsModifier(
                            entryId: entry.id,
                            coordinateSpaceName: Self.drawerContentCoordinateSpace,
                            tracker: stickyTracker,
                            resetKey: scrollResetKey
                        )
                    )
            }

        case .projectHeader(let group, let nestedUnderRuntime, let isPinnedGroup, _, _):
            let header = drawerProjectGroupHeaderRow(
                group,
                nestedUnderRuntime: nestedUnderRuntime,
                isPinnedGroup: isPinnedGroup,
                isSticky: false,
                attachSwiftUIContextMenu: !useUIKitContextMenu
            )
            if useUIKitContextMenu {
                header
            } else {
                header
                    .modifier(
                        DrawerStickyHeaderBoundsModifier(
                            entryId: entry.id,
                            coordinateSpaceName: Self.drawerContentCoordinateSpace,
                            tracker: stickyTracker,
                            projectId: group.id,
                            resetKey: scrollResetKey
                        )
                    )
            }

        case .projectConversation(let row, _, _):
            let item = drawerConversationItem(
                row,
                nameStart: PocketIonSpec.NameStart.project,
                attachSwiftUIContextMenu: !useUIKitContextMenu
            )
            if useUIKitContextMenu {
                item
            } else {
                item
                    .onAppear {
                        preloadCoalescer.handleVisible(id: row.id) { id in
                            store.requestPreloadForVisibleConversation(id)
                        }
                    }
            }

        case .flatConversation(let row):
            if useUIKitContextMenu {
                drawerConversationItem(row, nameStart: PocketIonSpec.NameStart.section, attachSwiftUIContextMenu: false)
            } else {
                drawerConversationItem(row, nameStart: PocketIonSpec.NameStart.section, attachSwiftUIContextMenu: true)
                    .onAppear {
                        preloadCoalescer.handleVisible(id: row.id) { id in
                            store.requestPreloadForVisibleConversation(id)
                        }
                    }
            }

        case .recentsHeader(let groupId, let displayName, let count, let statusCounts, let isCollapsed):
            let header = drawerRecentsSectionHeader(
                recentsGroupId: groupId,
                recentsDisplayName: displayName,
                recentsCount: count,
                recentsStatusCounts: statusCounts,
                isRecentsCollapsed: isCollapsed,
                isSticky: false,
                attachSwiftUIContextMenu: !useUIKitContextMenu
            )
            if useUIKitContextMenu {
                header
            } else {
                header
                    .modifier(
                        DrawerStickyHeaderBoundsModifier(
                            entryId: entry.id,
                            coordinateSpaceName: Self.drawerContentCoordinateSpace,
                            tracker: stickyTracker,
                            sectionKind: .recents,
                            resetKey: scrollResetKey
                        )
                    )
            }

        case .recentsConversation(let row):
            if useUIKitContextMenu {
                drawerConversationItem(row, nameStart: PocketIonSpec.NameStart.section, attachSwiftUIContextMenu: false)
            } else {
                drawerConversationItem(row, nameStart: PocketIonSpec.NameStart.section, attachSwiftUIContextMenu: true)
                    .onAppear {
                        preloadCoalescer.handleVisible(id: row.id) { id in
                            store.requestPreloadForVisibleConversation(id)
                        }
                    }
            }

        case .emptyOrLoadingState(let hasAnyVisibleContent, let canWait, let searchQuery, _, _, _):
            DrawerWithoutRowsView(
                store: store,
                canWait: canWait,
                isShowing: $areDrawerBarsShowing
            ) {
                if !hasAnyVisibleContent {
                    drawerStateCard(searchedFor: searchQuery)
                }
            }
        }
    }

    private func foldedProjectCount(_ group: DrawerProjectGroup, isSticky: Bool) -> some View {
        let count = group.conversations.count
        // On a line of its own it needs no dot before it.
        return Text(isLargeText ? "\(count)" : "· \(count)")
            .pocketIonFont(.callout)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize()
            .accessibilityLabel("\(count)")
            .accessibilityIdentifier(isSticky ? "sticky-project-collapsed-count-\(group.id)" : "project-collapsed-count-\(group.id)")
    }

    private func foldedProjectSignals(_ group: DrawerProjectGroup, isSticky: Bool) -> some View {
        SidebarSignalsView(
            counts: group.statusCounts,
            language: lang,
            idPrefix: isSticky ? "sticky-project-collapsed" : "project-collapsed",
            idSuffix: group.id
        )
    }

    private func drawerProjectGroupHeaderRow(
        _ group: DrawerProjectGroup,
        nestedUnderRuntime: Bool,
        isPinnedGroup: Bool,
        isSticky: Bool,
        attachSwiftUIContextMenu: Bool = true
    ) -> some View {
        let isCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(group.id)
        let isFolded = isCollapsed && !group.conversations.isEmpty
        let showsConversations = !isCollapsed && !group.conversations.isEmpty
        let isProjectPinned = isPinnedGroup || store.isProjectPinned(group.id)
        let showInlineCloud = !nestedUnderRuntime && group.isCloud
        let showSublineHost = !nestedUnderRuntime && !group.isCloud && group.showHostDisambiguation
        let cleanHostSubline = showSublineHost
            ? DeviceGroupingHelper.cleanDeviceLabel(group.hostName, fallback: "")
            : ""
        let projectVoice = DeviceGroupingHelper.projectRowVoice(
            title: group.displayName,
            conversationCount: group.conversations.count,
            isCollapsed: isFolded,
            statusCounts: group.statusCounts,
            isCloudInline: showInlineCloud,
            language: lang
        )
        let projectStateValue: String = group.conversations.isEmpty
            ? ""
            : (isCollapsed ? lang.t("Collapsed", "已收起") : lang.t("Expanded", "已展开"))
        let headerButton = Button {
            if !group.conversations.isEmpty {
                discloseProject(group.id, rows: group.conversations.count, opens: isCollapsed, isSticky: isSticky)
            } else if let onSelectProject {
                onSelectProject(group.id)
            } else {
                store.isSidebarPresented = false
                store.selectProject(group.id)
            }
        } label: {
            HStack(spacing: PocketIonSpec.Distance.iconGap) {
                ZStack {
                    PocketIonGlyphView(.folder, side: 20)
                        .opacity(showsConversations ? 0 : 1)
                    PocketIonGlyphView(.folderOpen, side: 20)
                        .opacity(showsConversations ? 1 : 0)
                }
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: PocketIonMetrics.IconBadge.width)
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.15), value: showsConversations)

                HStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 1) {
                        HStack(spacing: PocketIonSpacing.s4) {
                            HStack(spacing: PocketIonSpacing.s6) {
                                Text(group.displayName)
                                    .pocketIonFont(.calloutSemibold)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(nameLineLimit)
                                    .multilineTextAlignment(.leading)
                                    .truncationMode(.tail)
                                if showInlineCloud {
                                    Image(systemName: "cloud")
                                        .font(.system(size: 15, weight: .regular))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .accessibilityHidden(true)
                                        .accessibilityIdentifier(isSticky ? "sticky-project-cloud-mark-\(group.id)" : "project-cloud-mark-\(group.id)")
                                }
                            }
                            if isFolded && !isLargeText {
                                foldedProjectCount(group, isSticky: isSticky)
                            }
                        }
                        if !cleanHostSubline.isEmpty {
                            Text(cleanHostSubline)
                                .pocketIonFont(.caption2)
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .lineLimit(1)
                                .truncationMode(.tail)
                                .accessibilityIdentifier(isSticky ? "sticky-project-host-subline-\(group.id)" : "project-host-subline-\(group.id)")
                        }
                        // Next to a large name there is no room for them.
                        if isFolded && isLargeText {
                            HStack(spacing: 0) {
                                foldedProjectCount(group, isSticky: isSticky)
                                Spacer(minLength: PocketIonSpacing.s6)
                                foldedProjectSignals(group, isSticky: isSticky)
                            }
                        }
                    }
                    if !isLargeText {
                        Spacer(minLength: PocketIonSpec.Distance.inline)
                        if isFolded { foldedProjectSignals(group, isSticky: isSticky) }
                    }
                }
            }
            .padding(.vertical, isLargeText ? PocketIonSpacing.s6 : 0)
            .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Row.conversation, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(projectVoice)
        .accessibilityValue(projectStateValue)
        .accessibilityIdentifier(isSticky ? "sticky-project-header-\(group.id)" : "project-header-\(group.id)")

        return HStack(spacing: 0) {
            if attachSwiftUIContextMenu {
                headerButton
                    .contentShape(
                        .contextMenuPreview,
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    )
                    .contextMenu {
                        Button {
                            withAnimation(.snappy(duration: 0.2)) {
                                store.toggleProjectPinnedPersisted(group.id)
                            }
                        } label: {
                            Label(
                                isProjectPinned ? lang.t("Unpin project", "取消置顶项目") : lang.t("Pin project", "置顶项目"),
                                systemImage: isProjectPinned ? "pin.slash" : "pin"
                            )
                        }

                        Button {
                            copyProjectName(group.displayName)
                        } label: {
                            Label(lang.t("Copy project name", "复制项目名称"), systemImage: "doc.on.doc")
                        }

                        Divider()

                        Button {
                            if let onOpenConversation {
                                onOpenConversation("new-\(group.id)")
                            } else {
                                store.isSidebarPresented = false
                                _ = store.createConversationInProject(group.id)
                            }
                        } label: {
                            Label(lang.t("New conversation in project", "在项目中新建对话"), systemImage: "plus.bubble")
                        }

                        Button {
                            if let onOpenProjectCustomizations {
                                onOpenProjectCustomizations(group.id)
                            } else {
                                store.isSidebarPresented = false
                                store.openProjectCustomizations(projectId: group.id)
                            }
                        } label: {
                            Label(lang.t("Project rules & skills", "项目规则与技能"), systemImage: "doc.text")
                        }

                        if !group.isCloud {
                            Button {
                                store.revealProjectInFinder(group.id)
                            } label: {
                                Label(lang.t("Reveal in Finder on Mac", "在 Mac 访达中显示"), systemImage: "laptopcomputer")
                            }
                        }
                    } preview: {
                        CompactContextPreviewCard(
                            title: group.displayName,
                            subtitle: cleanHostSubline.isEmpty
                                ? lang.t("\(group.conversations.count) conversations", "\(group.conversations.count) 个对话")
                                : cleanHostSubline,
                            systemImage: group.isCloud ? "cloud.fill" : "folder.fill",
                            accentSlot: group.isCloud ? .ionBlue : .amber
                        )
                    }
            } else {
                headerButton
            }

            Button {
                if let onOpenConversation {
                    onOpenConversation("new-\(group.id)")
                } else {
                    store.isSidebarPresented = false
                    _ = store.createConversationInProject(group.id)
                }
            } label: {
                SidebarAddGlyph()
                    .frame(width: 36, height: 44, alignment: .trailing)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-btn-add-conv-\(group.id)" : "btn-add-conv-\(group.id)")
        }
        // Two columns everywhere: icon centered round 33, name starts at `PocketIonSpec.NameStart.project` (62).
        .padding(.horizontal, PocketIonSpec.Distance.edge)
    }

    private func drawerPrimaryNavRow<Trailing: View>(
        badge: AntigravityIconBadge<AnyView>,
        title: String,
        testId: String,
        @ViewBuilder trailing: () -> Trailing,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                badge

                Text(title)
                    .pocketIonFont(.calloutSemibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(nameLineLimit)
                    .multilineTextAlignment(.leading)

                Spacer(minLength: PocketIonSpacing.s8)

                trailing()
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s6)
            .frame(maxWidth: .infinity, minHeight: PocketIonSpacing.streamCardMinHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier(testId)
    }

    private func drawerConversationPreviewCard(for row: DrawerConversationRow) -> some View {
        let summary = store.summaries.first(where: { $0.cascadeId == row.id })
        let marker: ConversationContextPreviewCardView.Marker? = {
            if row.isNotLive { return row.hasFailedSend ? .dot(.coral) : nil }
            if row.hasPendingInteraction || row.status == .waiting || row.status == .blocked {
                return .dot(.amber)
            }
            if row.status == .inProgress || row.status == .pending || row.isBackgroundWorking || row.hasRunningSubagents {
                return .running(isAnimated: !store.isVerificationMode)
            }
            if row.hasFailedSend || row.status == .error {
                return .dot(.coral)
            }
            return row.isUnread ? .dot(.emerald) : nil
        }()
        var metaParts: [String] = []
        if let projectName = row.projectDisplayName, !projectName.isEmpty {
            metaParts.append(projectName)
        }
        if row.isNotLive {
            metaParts.append(contentsOf: [PocketIonConversationState.notConnected.word(lang)].compactMap { $0 })
        } else if row.hasPendingInteraction || row.status == .waiting || row.status == .blocked {
            metaParts.append(PocketIonConversationState.needsYou.word(lang) ?? "")
        } else if row.isBackgroundWorking {
            let bgCount = max(row.backgroundTaskCount, 1)
            metaParts.append(
                bgCount == 1
                    ? lang.t("1 task running", "1 个后台任务运行中")
                    : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
            )
        } else if row.status == .inProgress || row.status == .pending || row.hasRunningSubagents {
            metaParts.append(PocketIonConversationState.running.voice(lang) ?? "")
        } else if let model = summary?.modelLabel, !model.isEmpty {
            metaParts.append(model)
        }
        let excerpt: String? = {
            guard let summary else { return nil }
            return ConversationContextPreviewCardView.excerpt(for: summary, lang)
        }()
        return ConversationContextPreviewCardView(
            title: row.title,
            metadataLine: TimedText(metaParts, row.updatedAt, lang),
            excerpt: excerpt,
            marker: marker
        )
        .frame(width: 312)
    }

    /// The name starts where its section title or its project starts. What is on the right ends 16 from the edge.

    private func drawerConversationRowContent(
        _ row: DrawerConversationRow,
        nameStart: CGFloat
    ) -> some View {
        Button {
            if let onOpenConversation {
                onOpenConversation(row.id)
            } else {
                store.isSidebarPresented = false
                store.selectCascade(row.id)
            }
        } label: {
            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                    Text(row.title)
                        .pocketIonFont((row.isSelected || row.isUnread) ? .calloutSemibold : .callout)
                        .foregroundStyle((row.isSelected || row.isUnread) ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel)
                        .lineLimit(nameLineLimit)
                        .multilineTextAlignment(.leading)
                        .truncationMode(.tail)
                    // Next to a large name there is no room for it.
                    if isLargeText && row.showsTime { timeText(row) }
                }

                Spacer(minLength: PocketIonSpec.Distance.inline)

                if !row.showsTime {
                    mark(for: row)
                } else if !isLargeText {
                    timeText(row)
                }
            }
            .padding(.leading, nameStart - PocketIonSpacing.s8)
            .padding(.trailing, PocketIonSpacing.s8)
            .padding(.vertical, PocketIonSpacing.s6)
            .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Row.conversation)
            .background(
                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    .fill(row.isSelected ? AntigravityTheme.surfaceBubble : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.horizontal, PocketIonSpacing.s8)
        .accessibilityIdentifier("drawer-conv-\(row.id)")
    }

    @ViewBuilder
    private func drawerConversationItem(
        _ row: DrawerConversationRow,
        nameStart: CGFloat,
        attachSwiftUIContextMenu: Bool = true
    ) -> some View {
        let baseRow = drawerConversationRowContent(row, nameStart: nameStart)

        if attachSwiftUIContextMenu {
            baseRow
                .contextMenu {
                    let menuGroups = ConversationMenuModel.build(
                        surface: .list,
                        conversation: ConversationMenuConversationState(
                            cascadeId: row.id,
                            isRunning: row.isActive,
                            isPinned: row.isPinned,
                            isUnread: row.isUnread,
                            isArchived: row.isArchived
                        ),
                        host: store.activeHost
                    )
                    ConversationMenuView(
                        groups: menuGroups,
                        isChinese: lang == .zhHans,
                        onStop: {
                            AntigravityHaptics.sent()
                            store.stopCascadeStreaming(row.id)
                        },
                        onPinToggle: {
                            store.togglePinCascade(row.id)
                        },
                        onUnreadToggle: {
                            store.toggleUnreadCascade(row.id)
                        },
                        onRename: {
                            renameDraftTitle = row.title
                            renameTargetRow = row
                        },
                        onCopyID: {
                            #if canImport(UIKit)
                            UIPasteboard.general.string = row.id
                            #endif
                            store.notifyConversationIdCopied(row.id)
                        },
                        onArchiveToggle: {
                            store.setCascadeArchived(row.id, isArchived: !row.isArchived)
                        },
                        onDelete: {
                            deleteTargetRow = row
                        }
                    )
                } preview: {
                    drawerConversationPreviewCard(for: row)
                }
        } else {
            baseRow
        }
    }

    #if canImport(UIKit)
    /// Lazily constructs UIKit `UIContextMenuConfiguration` only when the user actually long-presses
    /// a drawer row, eliminating per-row SwiftUI `.contextMenu` / `UIContextMenuInteraction` churn
    /// and preview-card evaluation during 120Hz scrolling.
    private func makeDrawerContextMenuConfiguration(for entry: DrawerFlatEntry) -> UIContextMenuConfiguration? {
        switch entry {
        case .pinnedConversation(let row),
             .projectConversation(let row, _, _),
             .flatConversation(let row),
             .recentsConversation(let row):
            return UIContextMenuConfiguration(
                identifier: entry.id as NSString,
                previewProvider: { [self] in
                    let preview = drawerConversationPreviewCard(for: row)
                        .environment(\.appLanguage, lang)
                        .environment(\.colorScheme, colorScheme)
                        .environment(pageNow)
                    return Self.makeSizedPreviewController(rootView: preview, width: 312)
                },
                actionProvider: { [self] _ in
                    let groups = ConversationMenuModel.build(
                        surface: .list,
                        conversation: ConversationMenuConversationState(
                            cascadeId: row.id,
                            isRunning: row.isActive,
                            isPinned: row.isPinned,
                            isUnread: row.isUnread,
                            isArchived: row.isArchived
                        ),
                        host: store.activeHost
                    )
                    return Self.buildConversationUIMenu(
                        groups: groups,
                        isChinese: lang == .zhHans,
                        onStop: {
                            AntigravityHaptics.sent()
                            store.stopCascadeStreaming(row.id)
                        },
                        onPinToggle: {
                            store.togglePinCascade(row.id)
                        },
                        onUnreadToggle: {
                            store.toggleUnreadCascade(row.id)
                        },
                        onRename: {
                            renameDraftTitle = row.title
                            renameTargetRow = row
                        },
                        onCopyID: {
                            UIPasteboard.general.string = row.id
                            store.notifyConversationIdCopied(row.id)
                        },
                        onArchiveToggle: {
                            store.setCascadeArchived(row.id, isArchived: !row.isArchived)
                        },
                        onDelete: {
                            deleteTargetRow = row
                        }
                    )
                }
            )

        case .projectHeader(let group, let nestedUnderRuntime, let isPinnedGroup, _, _):
            let isProjectPinned = isPinnedGroup || store.isProjectPinned(group.id)
            let showSublineHost = !nestedUnderRuntime && !group.isCloud && group.showHostDisambiguation
            let cleanHostSubline = showSublineHost
                ? DeviceGroupingHelper.cleanDeviceLabel(group.hostName, fallback: "")
                : ""
            return UIContextMenuConfiguration(
                identifier: entry.id as NSString,
                previewProvider: { [self] in
                    let preview = CompactContextPreviewCard(
                        title: group.displayName,
                        subtitle: cleanHostSubline.isEmpty
                            ? lang.t("\(group.conversations.count) conversations", "\(group.conversations.count) 个对话")
                            : cleanHostSubline,
                        systemImage: group.isCloud ? "cloud.fill" : "folder.fill",
                        accentSlot: group.isCloud ? .ionBlue : .amber
                    )
                    .environment(\.appLanguage, lang)
                    .environment(\.colorScheme, colorScheme)
                    return Self.makeSizedPreviewController(rootView: preview, width: 280)
                },
                actionProvider: { [self] _ in
                    let pinAction = UIAction(
                        title: isProjectPinned ? lang.t("Unpin project", "取消置顶项目") : lang.t("Pin project", "置顶项目"),
                        image: UIImage(systemName: isProjectPinned ? "pin.slash" : "pin")
                    ) { _ in
                        withAnimation(.snappy(duration: 0.2)) {
                            store.toggleProjectPinnedPersisted(group.id)
                        }
                    }
                    let copyAction = UIAction(
                        title: lang.t("Copy project name", "复制项目名称"),
                        image: UIImage(systemName: "doc.on.doc")
                    ) { _ in
                        copyProjectName(group.displayName)
                    }
                    let primaryGroup = UIMenu(options: .displayInline, children: [pinAction, copyAction])

                    var secondaryActions: [UIMenuElement] = [
                        UIAction(
                            title: lang.t("New conversation in project", "在项目中新建对话"),
                            image: UIImage(systemName: "plus.bubble")
                        ) { _ in
                            if let onOpenConversation {
                                onOpenConversation("new-\(group.id)")
                            } else {
                                store.isSidebarPresented = false
                                _ = store.createConversationInProject(group.id)
                            }
                        },
                        UIAction(
                            title: lang.t("Project rules & skills", "项目规则与技能"),
                            image: UIImage(systemName: "doc.text")
                        ) { _ in
                            if let onOpenProjectCustomizations {
                                onOpenProjectCustomizations(group.id)
                            } else {
                                store.isSidebarPresented = false
                                store.openProjectCustomizations(projectId: group.id)
                            }
                        },
                    ]
                    if !group.isCloud {
                        secondaryActions.append(
                            UIAction(
                                title: lang.t("Reveal in Finder on Mac", "在 Mac 访达中显示"),
                                image: UIImage(systemName: "laptopcomputer")
                            ) { _ in
                                store.revealProjectInFinder(group.id)
                            }
                        )
                    }
                    let secondaryGroup = UIMenu(options: .displayInline, children: secondaryActions)
                    return UIMenu(children: [primaryGroup, secondaryGroup])
                }
            )

        case .recentsHeader(_, let displayName, let count, _, _):
            return UIContextMenuConfiguration(
                identifier: entry.id as NSString,
                previewProvider: { [self] in
                    let preview = CompactContextPreviewCard(
                        title: displayName,
                        subtitle: lang.t("\(count) conversations", "\(count) 个对话"),
                        systemImage: "clock.fill",
                        accentSlot: .neutral
                    )
                    .environment(\.appLanguage, lang)
                    .environment(\.colorScheme, colorScheme)
                    return Self.makeSizedPreviewController(rootView: preview, width: 280)
                },
                actionProvider: { [self] _ in
                    let action = UIAction(
                        title: PocketIonWords.newConversation(lang),
                        image: UIImage(systemName: "plus.bubble")
                    ) { _ in
                        if let onOpenConversation {
                            onOpenConversation("new-\(recentsTargetProjectId)")
                        } else {
                            store.isSidebarPresented = false
                            _ = store.createConversationInProject(recentsTargetProjectId)
                        }
                    }
                    return UIMenu(children: [action])
                }
            )

        default:
            return nil
        }
    }

    private static func makeSizedPreviewController<Content: View>(
        rootView: Content,
        width: CGFloat
    ) -> UIViewController {
        let hosting = UIHostingController(rootView: rootView)
        hosting.view.backgroundColor = .clear
        let fitting = hosting.sizeThatFits(
            in: CGSize(width: width, height: UIView.layoutFittingExpandedSize.height)
        )
        hosting.preferredContentSize = CGSize(
            width: max(width, ceil(fitting.width)),
            height: max(60, ceil(fitting.height))
        )
        return hosting
    }

    private static func buildConversationUIMenu(
        groups: [ConversationMenuGroup],
        isChinese: Bool,
        onStop: @escaping @MainActor () -> Void,
        onPinToggle: @escaping @MainActor () -> Void,
        onUnreadToggle: @escaping @MainActor () -> Void,
        onRename: @escaping @MainActor () -> Void,
        onCopyID: @escaping @MainActor () -> Void,
        onArchiveToggle: @escaping @MainActor () -> Void,
        onDelete: @escaping @MainActor () -> Void
    ) -> UIMenu {
        let menuGroups: [UIMenuElement] = groups.compactMap { group in
            let actions: [UIMenuElement] = group.items.compactMap { item in
                let attributes: UIMenuElement.Attributes = item.isDestructive ? [.destructive] : []
                let title = item.localizedLabel(isChinese: isChinese)
                let image = UIImage(systemName: item.iconKey.sfSymbolName)
                switch item.id {
                case .stop:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onStop() }
                case .pinToggle:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onPinToggle() }
                case .unreadToggle:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onUnreadToggle() }
                case .rename:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onRename() }
                case .copyID:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onCopyID() }
                case .archiveToggle:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onArchiveToggle() }
                case .delete:
                    return UIAction(title: title, image: image, attributes: attributes) { _ in onDelete() }
                case .overview, .syncToNotebookLM, .fork, .backgroundTasks:
                    return nil
                }
            }
            guard !actions.isEmpty else { return nil }
            return UIMenu(options: .displayInline, children: actions)
        }
        return UIMenu(children: menuGroups)
    }
    #endif

    private var isLargeText: Bool { dynamicTypeSize.isAccessibilitySize }

    /// A name gets a second line from the accessibility text sizes on.
    private var nameLineLimit: Int { isLargeText ? 2 : 1 }

    private func stateDot(_ state: PocketIonConversationState, _ slot: PocketIonAccentSlot) -> some View {
        PocketIonStatusDot(slot: slot)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(state.voice(lang) ?? "")
    }

    /// In the order of `SidebarTaskStatusHelper.classifyConversation`; a row without a mark shows its time.
    @ViewBuilder
    private func mark(for row: DrawerConversationRow) -> some View {
        if row.hasFailedSend {
            ZStack {
                Circle()
                    .fill(PocketIonAccentSlot.coral.swatchColor.opacity(0.22))
                    .frame(width: 18, height: 18)
                Circle()
                    .fill(PocketIonAccentSlot.coral.swatchColor)
                    .frame(width: 8, height: 8)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(PocketIonWords.couldntSend(lang))
            .accessibilityIdentifier("drawer-failed-dot-\(row.id)")
        } else if row.isRetryingSend {
            PocketIonRingSpinner(
                isAnimated: isVisible && (!store.isVerificationMode || store.isLiveBackendConnected),
                size: PocketIonSpec.Ring.inline,
                tint: PocketIonAccentSlot.amber.swatchColor,
                label: PocketIonWords.sendingAgain(lang)
            )
            .accessibilityIdentifier("drawer-retrying-\(row.id)")
        } else if row.statusCategory == .waiting {
            stateDot(.needsYou, .amber)
        } else if row.isBackgroundWorking {
            let bgCount = max(row.backgroundTaskCount, 1)
            Image(systemName: "terminal")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    bgCount == 1
                        ? lang.t("1 task running", "1 个后台任务运行中")
                        : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
                )
                .accessibilityIdentifier("loading-background-task-\(row.id)")
        } else if row.statusCategory == .running {
            PocketIonRingSpinner(
                isAnimated: isVisible && (!store.isVerificationMode || store.isLiveBackendConnected),
                size: PocketIonSpec.Ring.inline,
                label: PocketIonConversationState.running.voice(lang) ?? ""
            )
            .accessibilityIdentifier("loading-four-dots-\(row.id)")
        } else if row.statusCategory == .failed {
            stateDot(.failed, .coral)
        } else if row.statusCategory == .unreadDone {
            stateDot(.unread, .emerald)
        }
    }

    private func timeText(_ row: DrawerConversationRow) -> some View {
        // Of a lost computer's conversation only this is known: when it was last heard of.
        let state: PocketIonConversationState = row.isNotLive ? .notConnected : .read
        // Large text has a line of its own for it, so it needs no limit.
        return RowTime(id: row.id, at: row.updatedAt, language: lang, state: state.voice(lang), maxPointSize: nil)
    }

    /// Coalesces and defers drawer-open preloads & stale network refreshes past the slide-in spring
    /// so interactive swipe frames never compete with `scheduleConversationPreload()` or redundant
    /// full-list refreshes when the summary push stream is already healthy.
    private func scheduleDrawerOpenSideEffects(includeOfflineRecovery: Bool) {
        sideEffectState.openSideEffectTask?.cancel()
        if store.isVerificationMode {
            store.scheduleConversationPreload()
            if includeOfflineRecovery {
                store.triggerPassiveOfflineRecoveryIfNeeded()
            }
            sideEffectState.openSideEffectTask = Task { @MainActor in
                await store.refreshAvailableRelayHostsIfStale(minIntervalSeconds: 5.0, verifyEndToEnd: false)
                guard !Task.isCancelled else { return }
                _ = await store.refreshConversationsForDrawerIfNeeded(minIntervalSeconds: 8.0)
            }
            return
        }
        preloadCoalescer.setPresentationSettling(true) { _ in }
        sideEffectState.openSideEffectTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled, store.isSidebarPresented else { return }
            var flushedVisibleIds = false
            preloadCoalescer.setPresentationSettling(false) { ids in
                if !ids.isEmpty {
                    flushedVisibleIds = true
                    store.requestPreloadForVisibleConversations(ids)
                }
            }
            if !flushedVisibleIds {
                store.scheduleConversationPreload()
            }
            if includeOfflineRecovery && (!store.isLiveBackendConnected || !store.activeHost.isOnline) {
                store.triggerPassiveOfflineRecoveryIfNeeded()
            }
            let hostProbeMinInterval: TimeInterval = (store.isLiveBackendConnected && store.activeHost.isOnline) ? 20.0 : 5.0
            await store.refreshAvailableRelayHostsIfStale(minIntervalSeconds: hostProbeMinInterval, verifyEndToEnd: false)
            guard !Task.isCancelled, store.isSidebarPresented else { return }
            let drawerRefreshMinInterval: TimeInterval = store.isSummaryStreamHealthy ? 45.0 : 12.0
            _ = await store.refreshConversationsForDrawerIfNeeded(minIntervalSeconds: drawerRefreshMinInterval)
        }
    }

    private func dismissDrawer() {
        if let onClose {
            onClose()
        } else {
            withAnimation(AntigravityMotion.drawerClose()) {
                store.isSidebarPresented = false
            }
        }
    }
}

#if canImport(UIKit)
extension AgentsSidebarDrawerPanelView {
    /// Maps SwiftUI `DynamicTypeSize` (clamped at `.accessibility2` to match `.dynamicTypeSize(...DynamicTypeSize.accessibility2)`)
    /// to its exact `UIContentSizeCategory` counterpart so pure UIKit drawer cells scale identically to SwiftUI.
    private static func cappedUIContentSizeCategory(for size: DynamicTypeSize) -> UIContentSizeCategory {
        switch size {
        case .xSmall: return .extraSmall
        case .small: return .small
        case .medium: return .medium
        case .large: return .large
        case .xLarge: return .extraLarge
        case .xxLarge: return .extraExtraLarge
        case .xxxLarge: return .extraExtraExtraLarge
        case .accessibility1: return .accessibilityMedium
        case .accessibility2, .accessibility3, .accessibility4, .accessibility5:
            return .accessibilityLarge
        @unknown default:
            return .large
        }
    }

    /// Pure UIKit spacer cell so section gaps incur zero `UIHostingConfiguration` overhead.
    @MainActor
    fileprivate final class DrawerSpacerCollectionCell: UICollectionViewCell {
        private var heightConstraint: NSLayoutConstraint!

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            contentView.backgroundColor = .clear
            isUserInteractionEnabled = false
            heightConstraint = contentView.heightAnchor.constraint(equalToConstant: 0)
            heightConstraint.priority = .defaultHigh
            heightConstraint.isActive = true
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        func configure(height: CGFloat) {
            if abs(heightConstraint.constant - height) > 0.25 {
                heightConstraint.constant = height
                invalidateIntrinsicContentSize()
            }
        }
    }

    /// Pre-resolved fonts and dynamic colors for `DrawerConversationCollectionCell` so scrolling
    /// never invokes `UIFontMetrics.scaledValue(for:compatibleWith:)` on every cell reuse.
    fileprivate struct DrawerConversationCellStyle {
        let regularTitleFont: UIFont
        let semiboldTitleFont: UIFont
        let timeFont: UIFont
        let isLargeText: Bool

        static let inkReading = UIColor(AntigravityTheme.inkReading)
        static let inkLabel = UIColor(AntigravityTheme.inkLabel)
        static let inkSecondary = UIColor(AntigravityTheme.inkSecondary)
        static let surfaceBubble = UIColor(AntigravityTheme.surfaceBubble)
        static let brandRingStroke = UIColor(AntigravityTheme.brandRingStroke)
        static let brandRingTrack = UIColor(AntigravityTheme.brandRingTrack)
        static let amberSwatch = UIColor(PocketIonAccentSlot.amber.swatchColor)
        static let coralSwatch = UIColor(PocketIonAccentSlot.coral.swatchColor)
        static let emeraldSwatch = UIColor(PocketIonAccentSlot.emerald.swatchColor)

        static func make(for dynamicTypeSize: DynamicTypeSize) -> DrawerConversationCellStyle {
            let cappedCategory = AgentsSidebarDrawerPanelView.cappedUIContentSizeCategory(for: dynamicTypeSize)
            let cappedTraits = UITraitCollection(preferredContentSizeCategory: cappedCategory)
            return DrawerConversationCellStyle(
                regularTitleFont: PocketIonTypography.Style.callout.uiFont(compatibleWith: cappedTraits),
                semiboldTitleFont: PocketIonTypography.Style.calloutSemibold.uiFont(compatibleWith: cappedTraits),
                timeFont: PocketIonTypography.Style.footnote.uiFont(
                    compatibleWith: cappedTraits,
                    monospacedDigits: true
                ),
                isLargeText: dynamicTypeSize.isAccessibilitySize
            )
        }
    }

    /// Pure UIKit `UICollectionViewCell` for drawer conversation rows (85%+ of drawer items).
    /// Eliminates per-reuse `UIHostingConfiguration` SwiftUI graph diffing while matching
    /// `drawerConversationRowContent` 1:1 across tokens, Dynamic Type, Dark/Light mode,
    /// runtime guide lines, live `PageNow` timestamps, status indicators, and VoiceOver.
    /// Stores zero closures or store references to prevent retain cycles.
    @MainActor
    fileprivate final class DrawerConversationCollectionCell: UICollectionViewCell {
        private static let coralHaloColor = UIColor { traits in
            UIColor(PocketIonAccentSlot.coral.swatchColor)
                .resolvedColor(with: traits)
                .withAlphaComponent(0.22)
        }
        private static let amberTrackColor = UIColor { traits in
            UIColor(PocketIonAccentSlot.amber.swatchColor)
                .resolvedColor(with: traits)
                .withAlphaComponent(0.16)
        }
        private static let failedHaloDiameter: CGFloat = 18
        private static let failedCoreDiameter: CGFloat = 8
        private static let stillArcFraction: CGFloat = 0.28

        private let pillView = UIView()
        private let rowStack = UIStackView()
        private let textStack = UIStackView()
        private let titleLabel = UILabel()
        private let largeTimeLabel = UILabel()

        private let trailingContainer = UIView()
        private let trailingTimeLabel = UILabel()
        private let statusDotView = UIView()
        private let failedHaloView = UIView()
        private let failedCoreView = UIView()
        private let terminalIconView = UIImageView()
        private let ringSpinnerView = CoreAnimationRotatingArcView.RotatingArcLayerView()

        private var contentLeadingConstraint: NSLayoutConstraint!
        private var currentRow: DrawerConversationRow?
        private var currentLanguage: AppLanguage = .english
        private var currentIsLargeText: Bool = false

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            contentView.backgroundColor = .clear

            pillView.translatesAutoresizingMaskIntoConstraints = false
            pillView.layer.cornerRadius = PocketIonRadii.codeBlock
            pillView.layer.cornerCurve = .continuous
            pillView.clipsToBounds = true
            contentView.addSubview(pillView)

            rowStack.translatesAutoresizingMaskIntoConstraints = false
            rowStack.axis = .horizontal
            rowStack.alignment = .center
            rowStack.distribution = .fill
            rowStack.spacing = PocketIonSpec.Distance.inline
            pillView.addSubview(rowStack)

            textStack.axis = .vertical
            textStack.alignment = .leading
            textStack.distribution = .fill
            textStack.spacing = PocketIonSpec.Distance.lines
            textStack.setContentHuggingPriority(.defaultLow, for: .horizontal)
            textStack.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)

            titleLabel.numberOfLines = 1
            titleLabel.lineBreakMode = .byTruncatingTail
            titleLabel.setContentHuggingPriority(.defaultLow, for: .horizontal)
            titleLabel.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)

            largeTimeLabel.numberOfLines = 1
            largeTimeLabel.lineBreakMode = .byClipping
            largeTimeLabel.isHidden = true

            textStack.addArrangedSubview(titleLabel)
            textStack.addArrangedSubview(largeTimeLabel)
            rowStack.addArrangedSubview(textStack)

            trailingContainer.translatesAutoresizingMaskIntoConstraints = false
            trailingContainer.setContentHuggingPriority(.required, for: .horizontal)
            trailingContainer.setContentCompressionResistancePriority(.required, for: .horizontal)
            rowStack.addArrangedSubview(trailingContainer)

            trailingTimeLabel.translatesAutoresizingMaskIntoConstraints = false
            trailingTimeLabel.numberOfLines = 1
            trailingTimeLabel.lineBreakMode = .byClipping
            trailingTimeLabel.textColor = UIColor(AntigravityTheme.inkSecondary)
            trailingTimeLabel.setContentHuggingPriority(.required, for: .horizontal)
            trailingTimeLabel.setContentCompressionResistancePriority(.required, for: .horizontal)
            trailingContainer.addSubview(trailingTimeLabel)

            let dotDiameter = PocketIonMetrics.GlassControl.statusDotDiameter
            statusDotView.translatesAutoresizingMaskIntoConstraints = false
            statusDotView.layer.cornerRadius = dotDiameter * 0.5
            statusDotView.isHidden = true
            trailingContainer.addSubview(statusDotView)

            failedHaloView.translatesAutoresizingMaskIntoConstraints = false
            failedHaloView.backgroundColor = Self.coralHaloColor
            failedHaloView.layer.cornerRadius = Self.failedHaloDiameter * 0.5
            failedHaloView.isHidden = true
            failedCoreView.translatesAutoresizingMaskIntoConstraints = false
            failedCoreView.backgroundColor = UIColor(PocketIonAccentSlot.coral.swatchColor)
            failedCoreView.layer.cornerRadius = Self.failedCoreDiameter * 0.5
            failedHaloView.addSubview(failedCoreView)
            trailingContainer.addSubview(failedHaloView)

            terminalIconView.translatesAutoresizingMaskIntoConstraints = false
            let terminalConfig = UIImage.SymbolConfiguration(
                pointSize: PocketIonMetrics.IconSize.badge,
                weight: .medium
            )
            terminalIconView.image = UIImage(systemName: "terminal", withConfiguration: terminalConfig)
            terminalIconView.tintColor = UIColor(AntigravityTheme.inkSecondary)
            terminalIconView.contentMode = .scaleAspectFit
            terminalIconView.isHidden = true
            trailingContainer.addSubview(terminalIconView)

            ringSpinnerView.translatesAutoresizingMaskIntoConstraints = false
            ringSpinnerView.isHidden = true
            trailingContainer.addSubview(ringSpinnerView)

            let minHeightConstraint = pillView.heightAnchor.constraint(
                greaterThanOrEqualToConstant: PocketIonSpec.Row.conversation
            )
            minHeightConstraint.priority = .init(999)

            contentLeadingConstraint = rowStack.leadingAnchor.constraint(
                equalTo: pillView.leadingAnchor,
                constant: PocketIonSpec.NameStart.section - PocketIonSpacing.s8
            )

            let ringSize = PocketIonSpec.Ring.inline
            NSLayoutConstraint.activate([
                pillView.topAnchor.constraint(equalTo: contentView.topAnchor),
                pillView.bottomAnchor.constraint(equalTo: contentView.bottomAnchor),
                pillView.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: PocketIonSpacing.s8),
                pillView.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -PocketIonSpacing.s8),
                minHeightConstraint,

                contentLeadingConstraint,
                rowStack.trailingAnchor.constraint(equalTo: pillView.trailingAnchor, constant: -PocketIonSpacing.s8),
                rowStack.topAnchor.constraint(equalTo: pillView.topAnchor, constant: PocketIonSpacing.s6),
                rowStack.bottomAnchor.constraint(equalTo: pillView.bottomAnchor, constant: -PocketIonSpacing.s6),

                trailingTimeLabel.leadingAnchor.constraint(greaterThanOrEqualTo: trailingContainer.leadingAnchor),
                trailingTimeLabel.trailingAnchor.constraint(equalTo: trailingContainer.trailingAnchor),
                trailingTimeLabel.topAnchor.constraint(greaterThanOrEqualTo: trailingContainer.topAnchor),
                trailingTimeLabel.bottomAnchor.constraint(lessThanOrEqualTo: trailingContainer.bottomAnchor),
                trailingTimeLabel.centerYAnchor.constraint(equalTo: trailingContainer.centerYAnchor),

                statusDotView.widthAnchor.constraint(equalToConstant: dotDiameter),
                statusDotView.heightAnchor.constraint(equalToConstant: dotDiameter),
                statusDotView.leadingAnchor.constraint(greaterThanOrEqualTo: trailingContainer.leadingAnchor),
                statusDotView.trailingAnchor.constraint(equalTo: trailingContainer.trailingAnchor),
                statusDotView.centerYAnchor.constraint(equalTo: trailingContainer.centerYAnchor),

                failedHaloView.widthAnchor.constraint(equalToConstant: Self.failedHaloDiameter),
                failedHaloView.heightAnchor.constraint(equalToConstant: Self.failedHaloDiameter),
                failedHaloView.leadingAnchor.constraint(greaterThanOrEqualTo: trailingContainer.leadingAnchor),
                failedHaloView.trailingAnchor.constraint(equalTo: trailingContainer.trailingAnchor),
                failedHaloView.centerYAnchor.constraint(equalTo: trailingContainer.centerYAnchor),
                failedCoreView.widthAnchor.constraint(equalToConstant: Self.failedCoreDiameter),
                failedCoreView.heightAnchor.constraint(equalToConstant: Self.failedCoreDiameter),
                failedCoreView.centerXAnchor.constraint(equalTo: failedHaloView.centerXAnchor),
                failedCoreView.centerYAnchor.constraint(equalTo: failedHaloView.centerYAnchor),

                terminalIconView.leadingAnchor.constraint(greaterThanOrEqualTo: trailingContainer.leadingAnchor),
                terminalIconView.trailingAnchor.constraint(equalTo: trailingContainer.trailingAnchor),
                terminalIconView.centerYAnchor.constraint(equalTo: trailingContainer.centerYAnchor),

                ringSpinnerView.widthAnchor.constraint(equalToConstant: ringSize),
                ringSpinnerView.heightAnchor.constraint(equalToConstant: ringSize),
                ringSpinnerView.leadingAnchor.constraint(greaterThanOrEqualTo: trailingContainer.leadingAnchor),
                ringSpinnerView.trailingAnchor.constraint(equalTo: trailingContainer.trailingAnchor),
                ringSpinnerView.centerYAnchor.constraint(equalTo: trailingContainer.centerYAnchor),
            ])

            isAccessibilityElement = true
            accessibilityTraits = .button
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        override var isHighlighted: Bool {
            didSet {
                pillView.alpha = isHighlighted ? 0.72 : 1.0
            }
        }

        override func prepareForReuse() {
            super.prepareForReuse()
            ringSpinnerView.stopAnimations()
            ringSpinnerView.isHidden = true
            statusDotView.isHidden = true
            failedHaloView.isHidden = true
            terminalIconView.isHidden = true
            trailingTimeLabel.isHidden = true
            largeTimeLabel.isHidden = true
            pillView.alpha = 1.0
            currentRow = nil
        }

        func configure(
            row: DrawerConversationRow,
            nameStart: CGFloat,
            lang: AppLanguage,
            style: DrawerConversationCellStyle,
            reduceMotion: Bool,
            isSpinnerAnimated: Bool,
            pageNow: PageNow?
        ) {
            currentRow = row
            currentLanguage = lang
            let isLargeText = style.isLargeText
            currentIsLargeText = isLargeText

            let isEmphasized = row.isSelected || row.isUnread
            titleLabel.text = row.title
            titleLabel.font = isEmphasized ? style.semiboldTitleFont : style.regularTitleFont
            titleLabel.textColor = isEmphasized ? DrawerConversationCellStyle.inkReading : DrawerConversationCellStyle.inkLabel
            titleLabel.numberOfLines = isLargeText ? 2 : 1

            trailingTimeLabel.font = style.timeFont
            largeTimeLabel.font = style.timeFont
            largeTimeLabel.textColor = DrawerConversationCellStyle.inkSecondary

            pillView.backgroundColor = row.isSelected ? DrawerConversationCellStyle.surfaceBubble : .clear

            let targetLeading = nameStart - PocketIonSpacing.s8
            if abs(contentLeadingConstraint.constant - targetLeading) > 0.25 {
                contentLeadingConstraint.constant = targetLeading
            }

            // Hide all trailing indicators before enabling the single active branch.
            statusDotView.isHidden = true
            failedHaloView.isHidden = true
            terminalIconView.isHidden = true
            ringSpinnerView.isHidden = true
            trailingTimeLabel.isHidden = true
            largeTimeLabel.isHidden = true

            var voiceDetail: String?
            if !row.showsTime {
                trailingContainer.isHidden = false
                if row.hasFailedSend {
                    failedHaloView.isHidden = false
                    failedHaloView.accessibilityIdentifier = "drawer-failed-dot-\(row.id)"
                    voiceDetail = PocketIonWords.couldntSend(lang)
                } else if row.isRetryingSend {
                    configureRing(
                        tint: DrawerConversationCellStyle.amberSwatch,
                        track: Self.amberTrackColor,
                        isAnimated: isSpinnerAnimated,
                        reduceMotion: reduceMotion
                    )
                    ringSpinnerView.accessibilityIdentifier = "drawer-retrying-\(row.id)"
                    voiceDetail = PocketIonWords.sendingAgain(lang)
                } else if row.statusCategory == .waiting {
                    statusDotView.backgroundColor = DrawerConversationCellStyle.amberSwatch
                    statusDotView.isHidden = false
                    voiceDetail = PocketIonConversationState.needsYou.voice(lang)
                } else if row.isBackgroundWorking {
                    let bgCount = max(row.backgroundTaskCount, 1)
                    terminalIconView.isHidden = false
                    terminalIconView.accessibilityIdentifier = "loading-background-task-\(row.id)"
                    voiceDetail = bgCount == 1
                        ? lang.t("1 task running", "1 个后台任务运行中")
                        : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
                } else if row.statusCategory == .running {
                    configureRing(
                        tint: DrawerConversationCellStyle.brandRingStroke,
                        track: DrawerConversationCellStyle.brandRingTrack,
                        isAnimated: isSpinnerAnimated,
                        reduceMotion: reduceMotion
                    )
                    ringSpinnerView.accessibilityIdentifier = "loading-four-dots-\(row.id)"
                    voiceDetail = PocketIonConversationState.running.voice(lang)
                } else if row.statusCategory == .failed {
                    statusDotView.backgroundColor = DrawerConversationCellStyle.coralSwatch
                    statusDotView.isHidden = false
                    voiceDetail = PocketIonConversationState.failed.voice(lang)
                } else if row.statusCategory == .unreadDone {
                    statusDotView.backgroundColor = DrawerConversationCellStyle.emeraldSwatch
                    statusDotView.isHidden = false
                    voiceDetail = PocketIonConversationState.unread.voice(lang)
                } else {
                    trailingContainer.isHidden = true
                }
            } else {
                ringSpinnerView.stopAnimations()
                voiceDetail = applyTimeText(row: row, lang: lang, isLargeText: isLargeText, pageNow: pageNow)
            }

            accessibilityIdentifier = "drawer-conv-\(row.id)"
            accessibilityLabel = [row.title, voiceDetail].compactMap { $0 }.joined(separator: lang.t(", ", "，"))
        }

        /// Lightweight in-place update invoked once per minute when `PageNow` ticks, avoiding full list diffs.
        func refreshTimestamp(pageNow: PageNow) {
            guard let row = currentRow, row.showsTime else { return }
            let voiceDetail = applyTimeText(
                row: row,
                lang: currentLanguage,
                isLargeText: currentIsLargeText,
                pageNow: pageNow
            )
            accessibilityLabel = [row.title, voiceDetail].compactMap { $0 }.joined(
                separator: currentLanguage.t(", ", "，")
            )
        }

        private func applyTimeText(
            row: DrawerConversationRow,
            lang: AppLanguage,
            isLargeText: Bool,
            pageNow: PageNow?
        ) -> String? {
            let text = pageNow?.ago(row.updatedAt, .row, lang)
            let state: PocketIonConversationState = row.isNotLive ? .notConnected : .read
            let voiceAgo = pageNow?.ago(row.updatedAt, .voice, lang) ?? text
            let voiceParts = [state.voice(lang), voiceAgo].compactMap { $0 }
            let voiceCombined = voiceParts.isEmpty ? nil : voiceParts.joined(separator: lang.t(", ", "，"))

            if isLargeText {
                trailingContainer.isHidden = true
                largeTimeLabel.text = text
                largeTimeLabel.isHidden = (text == nil)
                largeTimeLabel.accessibilityIdentifier = "row-time-\(row.id)"
            } else {
                largeTimeLabel.isHidden = true
                trailingTimeLabel.text = text
                trailingTimeLabel.isHidden = (text == nil)
                trailingTimeLabel.accessibilityIdentifier = "row-time-\(row.id)"
                trailingContainer.isHidden = (text == nil)
            }
            return voiceCombined
        }

        private func configureRing(
            tint: UIColor,
            track: UIColor,
            isAnimated: Bool,
            reduceMotion: Bool
        ) {
            let ringSize = PocketIonSpec.Ring.inline
            let strokeWidth = PocketIonRingSpinner.lineWidth(size: ringSize)
            ringSpinnerView.configure(
                size: ringSize,
                trackColor: track,
                trackWidth: strokeWidth,
                arcColor: tint,
                arcWidth: strokeWidth,
                arcFraction: (!isAnimated || reduceMotion)
                    ? Self.stillArcFraction
                    : CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
                startAngleDegrees: isAnimated ? -90.0 : -85.0,
                duration: PocketIonSpec.Motion.Ring.turn,
                variableSweep: isAnimated && !reduceMotion,
                isAnimated: isAnimated
            )
            ringSpinnerView.isHidden = false
        }
    }

    /// UIKit `UICollectionView` backing the sidebar drawer list so scrolling reuses pure UIKit
    /// `DrawerConversationCollectionCell`s (zero SwiftUI diffing) and typed header cells with zero
    /// `.onGeometryChange` / `.contextMenu` churn, matching Android's `LazyColumn` drawer fluidity.
    @MainActor
    fileprivate final class DrawerListCollectionViewController: UIViewController, UICollectionViewDelegate {
        private struct EnvSignature: Equatable {
            let lang: AppLanguage
            let colorScheme: ColorScheme
            let dynamicTypeSize: DynamicTypeSize
            let reduceMotion: Bool
            let isVisible: Bool
            let isVerificationMode: Bool
            let isLiveBackendConnected: Bool
        }

        private var collectionView: UICollectionView!
        private var dataSource: UICollectionViewDiffableDataSource<Int, String>!
        private var refreshControlInstance: AntigravityRefreshControl?
        private var isPullToRefreshEnabled: Bool = false
        private var isPerformingRefresh: Bool = false

        private var entriesById: [String: DrawerFlatEntry] = [:]
        private var reuseKindById: [String: DrawerFlatEntry.CellReuseKind] = [:]
        private var currentIds: [String] = []
        private var stickyIndexMap: DrawerStickyIndexMap = .empty
        private var lastResetKey: String = ""
        private var lastEnvSignature: EnvSignature?
        private var lastMinuteTick: Date?
        private var isUserScrolling: Bool = false
        private var sectionHeaderHeights: [DrawerStickySectionKind: Double] = [:]
        private var projectHeaderHeights: [String: Double] = [:]
        private var stickySectionKindByIndex: [Int: DrawerStickySectionKind] = [:]
        private var stickyProjectIdByIndex: [Int: String] = [:]
        private var lastStickyTopEdge: Double = -.greatestFiniteMagnitude

        private var currentLang: AppLanguage = .english
        private var currentDynamicTypeSize: DynamicTypeSize = .large
        private var currentConversationCellStyle: DrawerConversationCellStyle = .make(for: .large)
        private var currentReduceMotion: Bool = false
        private var currentIsSpinnerAnimated: Bool = true

        weak var stickyTracker: DrawerStickyTracker?
        weak var pageNow: PageNow?
        var onPullToRefresh: (@MainActor () async -> Void)?
        var onScrollingChanged: (@MainActor (Bool) -> Void)?
        var onConversationVisible: (@MainActor (String) -> Void)?
        var onSelectConversation: (@MainActor (String) -> Void)?
        var onContextMenuConfiguration: (@MainActor (DrawerFlatEntry) -> UIContextMenuConfiguration?)?
        var configureOtherCell: (@MainActor (UICollectionViewCell, DrawerFlatEntry) -> Void)?

        override func viewDidLoad() {
            super.viewDidLoad()
            view.backgroundColor = .clear

            let itemSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(PocketIonSpec.Row.conversation)
            )
            let item = NSCollectionLayoutItem(layoutSize: itemSize)
            let group = NSCollectionLayoutGroup.vertical(layoutSize: itemSize, subitems: [item])
            let section = NSCollectionLayoutSection(group: group)
            section.interGroupSpacing = 0
            section.contentInsets = NSDirectionalEdgeInsets(
                top: 0,
                leading: 0,
                bottom: PocketIonSpacing.s16,
                trailing: 0
            )
            let layout = UICollectionViewCompositionalLayout(section: section)

            collectionView = UICollectionView(frame: view.bounds, collectionViewLayout: layout)
            collectionView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            collectionView.backgroundColor = .clear
            collectionView.showsVerticalScrollIndicator = false
            collectionView.alwaysBounceVertical = true
            collectionView.allowsSelection = true
            collectionView.delaysContentTouches = false
            collectionView.contentInsetAdjustmentBehavior = .never
            collectionView.selfSizingInvalidation = .enabledIncludingConstraints
            collectionView.delegate = self
            view.addSubview(collectionView)

            func makeOtherRegistration() -> UICollectionView.CellRegistration<UICollectionViewCell, String> {
                UICollectionView.CellRegistration<UICollectionViewCell, String> { [weak self] cell, _, itemId in
                    guard let self, let entry = self.entriesById[itemId], let configure = self.configureOtherCell else {
                        cell.contentConfiguration = nil
                        return
                    }
                    configure(cell, entry)
                }
            }

            let spacerReg = UICollectionView.CellRegistration<DrawerSpacerCollectionCell, String> { [weak self] cell, _, itemId in
                guard let self, case .sectionSpacer(_, let height) = self.entriesById[itemId] else {
                    cell.configure(height: 0)
                    return
                }
                cell.configure(height: height)
            }
            let sectionHeaderReg = makeOtherRegistration()
            let runtimeHeaderReg = makeOtherRegistration()
            let projectHeaderReg = makeOtherRegistration()
            let conversationReg = UICollectionView.CellRegistration<DrawerConversationCollectionCell, String> { [weak self] cell, _, itemId in
                guard let self, let entry = self.entriesById[itemId] else { return }
                let row: DrawerConversationRow
                let nameStart: CGFloat
                switch entry {
                case .projectConversation(let r, _, _):
                    row = r
                    nameStart = PocketIonSpec.NameStart.project
                case .pinnedConversation(let r), .flatConversation(let r), .recentsConversation(let r):
                    row = r
                    nameStart = PocketIonSpec.NameStart.section
                default:
                    return
                }
                cell.configure(
                    row: row,
                    nameStart: nameStart,
                    lang: self.currentLang,
                    style: self.currentConversationCellStyle,
                    reduceMotion: self.currentReduceMotion,
                    isSpinnerAnimated: self.currentIsSpinnerAnimated,
                    pageNow: self.pageNow
                )
            }
            let pinnedMoreReg = makeOtherRegistration()
            let emptyStateReg = makeOtherRegistration()

            dataSource = UICollectionViewDiffableDataSource<Int, String>(collectionView: collectionView) { [weak self] collectionView, indexPath, itemId in
                let kind = self?.reuseKindById[itemId] ?? .conversation
                switch kind {
                case .spacer:
                    return collectionView.dequeueConfiguredReusableCell(using: spacerReg, for: indexPath, item: itemId)
                case .sectionHeader:
                    return collectionView.dequeueConfiguredReusableCell(using: sectionHeaderReg, for: indexPath, item: itemId)
                case .runtimeHeader:
                    return collectionView.dequeueConfiguredReusableCell(using: runtimeHeaderReg, for: indexPath, item: itemId)
                case .projectHeader:
                    return collectionView.dequeueConfiguredReusableCell(using: projectHeaderReg, for: indexPath, item: itemId)
                case .conversation:
                    return collectionView.dequeueConfiguredReusableCell(using: conversationReg, for: indexPath, item: itemId)
                case .pinnedMore:
                    return collectionView.dequeueConfiguredReusableCell(using: pinnedMoreReg, for: indexPath, item: itemId)
                case .emptyState:
                    return collectionView.dequeueConfiguredReusableCell(using: emptyStateReg, for: indexPath, item: itemId)
                }
            }
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            resolveStickyHeaders(force: true)
        }

        func scrollToItem(id: String, animated: Bool) {
            guard let collectionView,
                  let indexPath = dataSource?.indexPath(for: id) else { return }
            collectionView.scrollToItem(at: indexPath, at: .top, animated: animated)
            if !animated {
                collectionView.layoutIfNeeded()
                resolveStickyHeaders(force: true)
            }
        }

        func update(
            entries: [DrawerFlatEntry],
            stickyIndexMap: DrawerStickyIndexMap,
            scrollResetKey: String,
            isPullToRefreshEnabled: Bool,
            isVisible: Bool,
            isVerificationMode: Bool,
            isLiveBackendConnected: Bool,
            reduceMotion: Bool,
            lang: AppLanguage,
            colorScheme: ColorScheme,
            dynamicTypeSize: DynamicTypeSize,
            minuteTick: Date
        ) {
            loadViewIfNeeded()
            syncRefreshControl(isEnabled: isPullToRefreshEnabled, language: lang)

            currentLang = lang
            if currentDynamicTypeSize != dynamicTypeSize {
                currentDynamicTypeSize = dynamicTypeSize
                currentConversationCellStyle = .make(for: dynamicTypeSize)
            }
            currentReduceMotion = reduceMotion
            currentIsSpinnerAnimated = isVisible && (!isVerificationMode || isLiveBackendConnected)

            let envSignature = EnvSignature(
                lang: lang,
                colorScheme: colorScheme,
                dynamicTypeSize: dynamicTypeSize,
                reduceMotion: reduceMotion,
                isVisible: isVisible,
                isVerificationMode: isVerificationMode,
                isLiveBackendConnected: isLiveBackendConnected
            )
            let didResetKey = !lastResetKey.isEmpty && lastResetKey != scrollResetKey
            let didDynamicTypeChange = lastEnvSignature?.dynamicTypeSize != dynamicTypeSize
            let envChanged = lastEnvSignature != nil && lastEnvSignature != envSignature
            let minuteChanged = lastMinuteTick != nil && lastMinuteTick != minuteTick
            lastResetKey = scrollResetKey
            lastEnvSignature = envSignature
            lastMinuteTick = minuteTick

            if didResetKey || didDynamicTypeChange {
                sectionHeaderHeights.removeAll(keepingCapacity: true)
                projectHeaderHeights.removeAll(keepingCapacity: true)
            }

            let stickyMapChanged = self.stickyIndexMap != stickyIndexMap
            self.stickyIndexMap = stickyIndexMap
            if stickyMapChanged {
                var sectionByIndex: [Int: DrawerStickySectionKind] = Dictionary(minimumCapacity: stickyIndexMap.sections.count)
                for range in stickyIndexMap.sections {
                    sectionByIndex[range.headerIndex] = range.kind
                }
                var projectByIndex: [Int: String] = Dictionary(minimumCapacity: stickyIndexMap.projects.count)
                for range in stickyIndexMap.projects {
                    projectByIndex[range.headerIndex] = range.projectId
                }
                stickySectionKindByIndex = sectionByIndex
                stickyProjectIdByIndex = projectByIndex
            }

            var newIds: [String] = []
            newIds.reserveCapacity(entries.count)
            var newEntriesById: [String: DrawerFlatEntry] = Dictionary(minimumCapacity: entries.count)
            var newReuseKindById: [String: DrawerFlatEntry.CellReuseKind] = Dictionary(minimumCapacity: entries.count)
            for entry in entries {
                if newEntriesById[entry.id] != nil { continue }
                newIds.append(entry.id)
                newEntriesById[entry.id] = entry
                newReuseKindById[entry.id] = entry.reuseKind
            }

            let previousIds = self.currentIds
            let previousEntriesById = self.entriesById
            let previousReuseKindById = self.reuseKindById

            let changePlan = CollectionSnapshotChangePlan.plan(
                newIds: newIds,
                previousReuseKindById: previousReuseKindById,
                newReuseKindById: newReuseKindById
            ) { id in
                guard let oldEntry = previousEntriesById[id],
                      let newEntry = newEntriesById[id] else {
                    return false
                }
                return envChanged || oldEntry != newEntry
            }

            self.entriesById = newEntriesById
            self.reuseKindById = newReuseKindById
            self.currentIds = newIds

            if !didResetKey && newIds == previousIds && changePlan.isEmpty {
                if minuteChanged {
                    refreshVisibleConversationTimestamps()
                }
                if stickyMapChanged {
                    resolveStickyHeaders(force: true)
                }
                return
            }

            var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
            snapshot.appendSections([0])
            snapshot.appendItems(newIds, toSection: 0)

            if didResetKey || previousIds.isEmpty {
                UIView.performWithoutAnimation {
                    dataSource.applySnapshotUsingReloadData(snapshot)
                    if didResetKey {
                        collectionView.setContentOffset(
                            CGPoint(x: 0, y: -collectionView.adjustedContentInset.top),
                            animated: false
                        )
                    }
                    collectionView.layoutIfNeeded()
                }
                if didResetKey {
                    stickyTracker?.reset()
                }
                resolveStickyHeaders(force: true)
                return
            }

            if !changePlan.reloadIds.isEmpty {
                snapshot.reloadItems(changePlan.reloadIds)
            }
            if !changePlan.reconfigureIds.isEmpty {
                snapshot.reconfigureItems(changePlan.reconfigureIds)
            }

            let shouldAnimateDiff = newIds != previousIds
                && !reduceMotion
                && !isVerificationMode
                && !isUserScrolling
                && isVisible
            if shouldAnimateDiff {
                dataSource.apply(snapshot, animatingDifferences: true) { [weak self] in
                    self?.resolveStickyHeaders(force: true)
                }
            } else {
                UIView.performWithoutAnimation {
                    dataSource.apply(snapshot, animatingDifferences: false)
                    collectionView.layoutIfNeeded()
                }
                resolveStickyHeaders(force: true)
            }
            if minuteChanged {
                refreshVisibleConversationTimestamps()
            }
        }

        private func refreshVisibleConversationTimestamps() {
            guard let collectionView, let pageNow else { return }
            for cell in collectionView.visibleCells {
                if let convCell = cell as? DrawerConversationCollectionCell {
                    convCell.refreshTimestamp(pageNow: pageNow)
                }
            }
        }

        private func syncRefreshControl(isEnabled: Bool, language: AppLanguage) {
            guard let collectionView else { return }
            self.isPullToRefreshEnabled = isEnabled
            if isEnabled {
                if refreshControlInstance == nil {
                    let rc = AntigravityRefreshControl()
                    rc.addTarget(self, action: #selector(handlePullToRefresh), for: .valueChanged)
                    refreshControlInstance = rc
                }
                refreshControlInstance?.language = language
                refreshControlInstance?.isOrbSuppressed = false
                if collectionView.refreshControl !== refreshControlInstance {
                    collectionView.refreshControl = refreshControlInstance
                }
            } else if let rc = refreshControlInstance {
                if rc.isRefreshing { rc.endRefreshing() }
                if collectionView.refreshControl === rc {
                    collectionView.refreshControl = nil
                }
            }
        }

        @objc private func handlePullToRefresh() {
            guard isPullToRefreshEnabled, !isPerformingRefresh, let action = onPullToRefresh else {
                refreshControlInstance?.endRefreshing()
                return
            }
            isPerformingRefresh = true
            Task { @MainActor [weak self] in
                defer {
                    self?.isPerformingRefresh = false
                    self?.refreshControlInstance?.endRefreshing()
                }
                await action()
            }
        }

        private func resolveStickyHeaders(force: Bool = false) {
            guard let collectionView, let stickyTracker else { return }
            let topEdge = Double(collectionView.contentOffset.y + collectionView.adjustedContentInset.top)
            if !force && abs(topEdge - lastStickyTopEdge) < 1.0 {
                return
            }
            lastStickyTopEdge = topEdge
            guard topEdge > 0.5, !stickyIndexMap.sections.isEmpty else {
                stickyTracker.applyResolvedSnapshot(.none)
                return
            }

            let visibleCells = collectionView.visibleCells
            guard !visibleCells.isEmpty else {
                stickyTracker.applyResolvedSnapshot(.none)
                return
            }

            let maxStickyIndex = stickyIndexMap.entryIds.count
            var framesByIndex: [Int: DrawerStickyBounds] = Dictionary(minimumCapacity: visibleCells.count)
            for cell in visibleCells {
                guard let indexPath = collectionView.indexPath(for: cell),
                      indexPath.section == 0,
                      indexPath.item < maxStickyIndex else { continue }
                let frame = cell.frame
                let minY = Double(frame.minY) - topEdge
                let maxY = Double(frame.maxY) - topEdge
                framesByIndex[indexPath.item] = DrawerStickyBounds(minY: minY, maxY: maxY)
                let height = max(0, maxY - minY)
                if height > 0 {
                    if let kind = stickySectionKindByIndex[indexPath.item] {
                        sectionHeaderHeights[kind] = height
                    }
                    if let projectId = stickyProjectIdByIndex[indexPath.item] {
                        projectHeaderHeights[projectId] = height
                    }
                }
            }

            // Seed default heights only for headers not yet measured visually, avoiding per-frame solver queries.
            for range in stickyIndexMap.sections where sectionHeaderHeights[range.kind] == nil {
                if let attrs = collectionView.layoutAttributesForItem(at: IndexPath(item: range.headerIndex, section: 0)),
                   attrs.frame.height > 0 {
                    sectionHeaderHeights[range.kind] = Double(attrs.frame.height)
                }
            }
            for range in stickyIndexMap.projects where projectHeaderHeights[range.projectId] == nil {
                if let attrs = collectionView.layoutAttributesForItem(at: IndexPath(item: range.headerIndex, section: 0)),
                   attrs.frame.height > 0 {
                    projectHeaderHeights[range.projectId] = Double(attrs.frame.height)
                }
            }

            let resolved = DrawerStickyHeaderResolver.resolveFlatList(
                indexMap: stickyIndexMap,
                framesByIndex: framesByIndex,
                sectionHeaderHeights: sectionHeaderHeights,
                projectHeaderHeights: projectHeaderHeights
            )
            stickyTracker.applyResolvedSnapshot(resolved)
        }

        // MARK: - UICollectionViewDelegate & UIScrollViewDelegate

        func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
            if !isUserScrolling {
                isUserScrolling = true
                onScrollingChanged?(true)
            }
        }

        func scrollViewDidScroll(_ scrollView: UIScrollView) {
            resolveStickyHeaders()
        }

        func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
            if !decelerate && isUserScrolling {
                isUserScrolling = false
                onScrollingChanged?(false)
            }
        }

        func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
            if isUserScrolling {
                isUserScrolling = false
                onScrollingChanged?(false)
            }
        }

        func collectionView(
            _ collectionView: UICollectionView,
            shouldHighlightItemAt indexPath: IndexPath
        ) -> Bool {
            guard let itemId = dataSource?.itemIdentifier(for: indexPath) else { return false }
            return reuseKindById[itemId] == .conversation
        }

        func collectionView(
            _ collectionView: UICollectionView,
            shouldSelectItemAt indexPath: IndexPath
        ) -> Bool {
            guard let itemId = dataSource?.itemIdentifier(for: indexPath) else { return false }
            return reuseKindById[itemId] == .conversation
        }

        func collectionView(
            _ collectionView: UICollectionView,
            didSelectItemAt indexPath: IndexPath
        ) {
            collectionView.deselectItem(at: indexPath, animated: false)
            guard let itemId = dataSource?.itemIdentifier(for: indexPath),
                  let conversationId = entriesById[itemId]?.conversationId else { return }
            onSelectConversation?(conversationId)
        }

        func collectionView(
            _ collectionView: UICollectionView,
            willDisplay cell: UICollectionViewCell,
            forItemAt indexPath: IndexPath
        ) {
            guard let itemId = dataSource?.itemIdentifier(for: indexPath),
                  let conversationId = entriesById[itemId]?.conversationId else { return }
            onConversationVisible?(conversationId)
        }

        func collectionView(
            _ collectionView: UICollectionView,
            contextMenuConfigurationForItemsAt indexPaths: [IndexPath],
            point: CGPoint
        ) -> UIContextMenuConfiguration? {
            guard let indexPath = indexPaths.first,
                  let itemId = dataSource?.itemIdentifier(for: indexPath),
                  let entry = entriesById[itemId] else {
                return nil
            }
            return onContextMenuConfiguration?(entry)
        }
    }

    private struct DrawerListCollectionView<OtherCellContent: View>: UIViewControllerRepresentable {
        let entries: [DrawerFlatEntry]
        let stickyIndexMap: DrawerStickyIndexMap
        let scrollResetKey: String
        let isPullToRefreshEnabled: Bool
        let isVisible: Bool
        let isVerificationMode: Bool
        let isLiveBackendConnected: Bool
        let reduceMotion: Bool
        let lang: AppLanguage
        let colorScheme: ColorScheme
        let dynamicTypeSize: DynamicTypeSize
        let pageNow: PageNow
        let minuteTick: Date
        let stickyTracker: DrawerStickyTracker
        let onAttachController: @MainActor (DrawerListCollectionViewController?) -> Void
        let onPullToRefresh: @MainActor () async -> Void
        let onScrollingChanged: @MainActor (Bool) -> Void
        let onConversationVisible: @MainActor (String) -> Void
        let onSelectConversation: @MainActor (String) -> Void
        let onContextMenuConfiguration: @MainActor (DrawerFlatEntry) -> UIContextMenuConfiguration?
        @ViewBuilder let otherCellContent: @MainActor (DrawerFlatEntry) -> OtherCellContent

        private func makeOtherCellConfigurator() -> @MainActor (UICollectionViewCell, DrawerFlatEntry) -> Void {
            let builder = otherCellContent
            return { cell, entry in
                if cell.backgroundConfiguration == nil {
                    cell.backgroundConfiguration = UIBackgroundConfiguration.clear()
                }
                cell.contentConfiguration = UIHostingConfiguration {
                    builder(entry)
                }
                .margins(.all, 0)
                .background(Color.clear)
            }
        }

        func makeUIViewController(context: Context) -> DrawerListCollectionViewController {
            let controller = DrawerListCollectionViewController()
            controller.stickyTracker = stickyTracker
            controller.pageNow = pageNow
            controller.onPullToRefresh = onPullToRefresh
            controller.onScrollingChanged = onScrollingChanged
            controller.onConversationVisible = onConversationVisible
            controller.onSelectConversation = onSelectConversation
            controller.onContextMenuConfiguration = onContextMenuConfiguration
            controller.configureOtherCell = makeOtherCellConfigurator()
            onAttachController(controller)
            return controller
        }

        func updateUIViewController(_ uiViewController: DrawerListCollectionViewController, context: Context) {
            uiViewController.stickyTracker = stickyTracker
            uiViewController.pageNow = pageNow
            uiViewController.onPullToRefresh = onPullToRefresh
            uiViewController.onScrollingChanged = onScrollingChanged
            uiViewController.onConversationVisible = onConversationVisible
            uiViewController.onSelectConversation = onSelectConversation
            uiViewController.onContextMenuConfiguration = onContextMenuConfiguration
            uiViewController.configureOtherCell = makeOtherCellConfigurator()
            onAttachController(uiViewController)
            uiViewController.update(
                entries: entries,
                stickyIndexMap: stickyIndexMap,
                scrollResetKey: scrollResetKey,
                isPullToRefreshEnabled: isPullToRefreshEnabled,
                isVisible: isVisible,
                isVerificationMode: isVerificationMode,
                isLiveBackendConnected: isLiveBackendConnected,
                reduceMotion: reduceMotion,
                lang: lang,
                colorScheme: colorScheme,
                dynamicTypeSize: dynamicTypeSize,
                minuteTick: minuteTick
            )
        }

        static func dismantleUIViewController(_ uiViewController: DrawerListCollectionViewController, coordinator: ()) {
            uiViewController.stickyTracker = nil
            uiViewController.pageNow = nil
            uiViewController.onPullToRefresh = nil
            uiViewController.onScrollingChanged = nil
            uiViewController.onConversationVisible = nil
            uiViewController.onSelectConversation = nil
            uiViewController.onContextMenuConfiguration = nil
            uiViewController.configureOtherCell = nil
        }
    }
}
#endif

/// The sidebar without a row: grey bars while a sync may still bring some, else why there are none.
/// It reads `isDrawerSyncing` itself, so that a sync that starts or ends draws only this again and not the sidebar.
private struct DrawerWithoutRowsView<StateCard: View>: View {
    @Environment(\.appLanguage) private var lang

    let store: AntigravitySessionStore
    let canWait: Bool
    @Binding var isShowing: Bool
    @ViewBuilder let stateCard: () -> StateCard

    var body: some View {
        PocketIonLoadingContent(
            isLoading: canWait && store.isDrawerSyncing,
            wayOut: (PocketIonWords.retry(lang), { Task { await store.refreshFromDrawerPull() } }),
            isShowing: $isShowing
        ) {
            PocketIonSkeletonListCard(
                label: lang.t("conversations", "对话"),
                lines: 1,
                hasLead: false,
                isInBox: false,
                minHeight: PocketIonSpec.Row.conversation,
                identifier: "sidebar-loading-state"
            )
            // The sidebar has one limit for all its text.
            .environment(\.pocketIonLargestText, .infinity)
        } content: {
            stateCard()
        }
    }
}

/// Leaf badge isolating the `store.automations` count from `AgentsSidebarDrawerPanelView.body` so background
/// refreshes never rebuild the drawer list.
private struct DrawerAutomationCountView: View {
    @Bindable var store: AntigravitySessionStore

    private var count: Int { store.automations.count }

    var body: some View {
        if count > 0 {
            Text("\(count)")
                .pocketIonFont(.footnote)
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize()
        }
    }
}

/// Leaf status view isolating host connectivity state from `AgentsSidebarDrawerPanelView.body`
/// so connection heartbeats never re-evaluate the sidebar `LazyVStack` (Board 020).
private struct DrawerFooterHostStatusView: View {
    @Bindable var store: AntigravitySessionStore

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var hostDisplayName: String { store.selectedDeviceTitle(lang) }

    private var statusSlot: PocketIonAccentSlot { store.selectedDeviceStatusSlot }

    var body: some View {
        PocketIonHostLabel(hostDisplayName, slot: statusSlot, maxPointSize: nil)
        .accessibilityElement(children: .combine)
        .accessibilityValue(store.shownHostStatus(for: store.selectedHostScope).selectedHostStatusText(lang))
        .accessibilityIdentifier("drawer-footer-host-status")
    }
}

#if canImport(UIKit)
@MainActor
internal enum DeviceStatusMenuIconRenderer {
    private static var cache: [String: UIImage] = [:]

    /// Renders a `24×20pt` always-original `UIImage` combining `laptopcomputer` (neutral hollow when unselected,
    /// `accentPeriwinkle` solid-filled silhouette when selected) with a top-right online (solid emerald dot) or offline
    /// (hollow coral ring) status indicator so iOS `UIMenu` preserves status color and brand selection accent
    /// without reserving a leading checkmark gutter.
    static func image(isOnline: Bool, isSelected: Bool = false, delayed: Bool = false, isDark: Bool = true, scale: CGFloat) -> UIImage {
        let clampedScale = max(scale, 2.0)
        let cacheKey = "\(isOnline ? (delayed ? "delayed" : "online") : "offline")-\(isSelected ? "selected" : "unselected")-\(isDark ? "dark" : "light")-\(Int((clampedScale * 10).rounded()))"
        if let cached = cache[cacheKey] {
            return cached
        }

        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let canvasSize = CGSize(width: 24, height: 20)
        let format = UIGraphicsImageRendererFormat()
        format.scale = clampedScale
        format.opaque = false

        let baseColor = isSelected
            ? AntigravityTheme.accentPeriwinkleUIColor
            : AntigravityTheme.inkReadingUIColor
        let glyphAlpha: CGFloat = isOnline
            ? (isSelected ? 1.0 : 0.94)
            : (isSelected ? 0.82 : 0.48)
        let glyphColor = baseColor
            .resolvedColor(with: traits)
            .withAlphaComponent(glyphAlpha)

        let renderer = UIGraphicsImageRenderer(size: canvasSize, format: format)
        let rendered = renderer.image { ctx in
            let cg = ctx.cgContext
            let symbolConfig = UIImage.SymbolConfiguration(pointSize: 15, weight: .regular)
            if let baseSymbol = UIImage(systemName: "laptopcomputer", withConfiguration: symbolConfig) {
                let symbolSize = baseSymbol.size
                let drawRect = CGRect(
                    x: max(0, (21.5 - symbolSize.width) * 0.5),
                    y: max(0, (canvasSize.height - symbolSize.height) * 0.5 + 1.0),
                    width: symbolSize.width,
                    height: symbolSize.height
                )
                if isSelected,
                   let filledImage = filledSilhouetteImage(
                       baseSymbol: baseSymbol,
                       drawRect: drawRect,
                       canvasSize: canvasSize,
                       tintColor: glyphColor,
                       scale: clampedScale
                   ) {
                    filledImage.draw(in: CGRect(origin: .zero, size: canvasSize))
                } else {
                    baseSymbol
                        .withTintColor(glyphColor, renderingMode: .alwaysOriginal)
                        .draw(in: drawRect)
                }
            }

            let dotCenter = CGPoint(x: 19.5, y: 4.8)
            let cutoutRadius: CGFloat = 4.3
            let cutoutRect = CGRect(
                x: dotCenter.x - cutoutRadius,
                y: dotCenter.y - cutoutRadius,
                width: cutoutRadius * 2,
                height: cutoutRadius * 2
            )
            cg.saveGState()
            cg.setBlendMode(.clear)
            cg.fillEllipse(in: cutoutRect)
            cg.restoreGState()

            if isOnline {
                let dotRadius: CGFloat = 3.0
                let dotRect = CGRect(
                    x: dotCenter.x - dotRadius,
                    y: dotCenter.y - dotRadius,
                    width: dotRadius * 2,
                    height: dotRadius * 2
                )
                UIColor(delayed ? AntigravityTheme.statusWaiting : AntigravityTheme.statusDone).resolvedColor(with: traits).setFill()
                cg.fillEllipse(in: dotRect)
            } else {
                let lineWidth: CGFloat = 1.5
                let ringRadius: CGFloat = 3.0 - lineWidth * 0.5
                let ringRect = CGRect(
                    x: dotCenter.x - ringRadius,
                    y: dotCenter.y - ringRadius,
                    width: ringRadius * 2,
                    height: ringRadius * 2
                )
                UIColor(AntigravityTheme.statusError).resolvedColor(with: traits).setStroke()
                cg.setLineWidth(lineWidth)
                cg.strokeEllipse(in: ringRect)
            }
        }.withRenderingMode(.alwaysOriginal)

        cache[cacheKey] = rendered
        return rendered
    }

    /// Renders a `24×20pt` always-original `UIImage` for selected host-scope SF Symbols
    /// (`square.stack.3d.up.fill`, `cloud.fill`) tinted with `accentPeriwinkle` so iOS `UIMenu`
    /// preserves the brand selection accent instead of re-tinting template symbols monochrome.
    static func selectedSymbolImage(systemName: String, isDark: Bool = true, scale: CGFloat) -> UIImage? {
        let clampedScale = max(scale, 2.0)
        let cacheKey = "symbol-\(systemName)-\(isDark ? "dark" : "light")-\(Int((clampedScale * 10).rounded()))"
        if let cached = cache[cacheKey] {
            return cached
        }

        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let symbolConfig = UIImage.SymbolConfiguration(pointSize: 16, weight: .regular)
        guard let baseSymbol = UIImage(systemName: systemName, withConfiguration: symbolConfig) else {
            return nil
        }

        let canvasSize = CGSize(width: 24, height: 20)
        let format = UIGraphicsImageRendererFormat()
        format.scale = clampedScale
        format.opaque = false

        let tintColor = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
        let symbolSize = baseSymbol.size
        let fitScale = min(
            1.0,
            canvasSize.width / max(symbolSize.width, 1),
            canvasSize.height / max(symbolSize.height, 1)
        )
        let drawWidth = symbolSize.width * fitScale
        let drawHeight = symbolSize.height * fitScale
        let drawRect = CGRect(
            x: (canvasSize.width - drawWidth) * 0.5,
            y: (canvasSize.height - drawHeight) * 0.5,
            width: drawWidth,
            height: drawHeight
        )

        let rendered = UIGraphicsImageRenderer(size: canvasSize, format: format).image { _ in
            baseSymbol
                .withTintColor(tintColor, renderingMode: .alwaysOriginal)
                .draw(in: drawRect)
        }.withRenderingMode(.alwaysOriginal)

        cache[cacheKey] = rendered
        return rendered
    }

    /// Fills the enclosed screen interior of the `laptopcomputer` SF Symbol along each horizontal scanline
    /// while preserving its exact outer anti-aliased silhouette, producing a native-looking solid variant.
    private static func filledSilhouetteImage(
        baseSymbol: UIImage,
        drawRect: CGRect,
        canvasSize: CGSize,
        tintColor: UIColor,
        scale: CGFloat
    ) -> UIImage? {
        let maskFormat = UIGraphicsImageRendererFormat()
        maskFormat.scale = scale
        maskFormat.opaque = false
        let maskImage = UIGraphicsImageRenderer(size: canvasSize, format: maskFormat).image { _ in
            baseSymbol
                .withTintColor(.white, renderingMode: .alwaysOriginal)
                .draw(in: drawRect)
        }
        guard let cgMask = maskImage.cgImage else { return nil }

        let width = cgMask.width
        let height = cgMask.height
        guard width > 0, height > 0 else { return nil }

        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let bitmapInfo = CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.premultipliedLast.rawValue

        var red: CGFloat = 0
        var green: CGFloat = 0
        var blue: CGFloat = 0
        var alpha: CGFloat = 1
        guard tintColor.getRed(&red, green: &green, blue: &blue, alpha: &alpha) else {
            return nil
        }

        let filledCG: CGImage? = pixels.withUnsafeMutableBytes { rawBuffer in
            guard let baseAddress = rawBuffer.baseAddress,
                  let bitmapContext = CGContext(
                      data: baseAddress,
                      width: width,
                      height: height,
                      bitsPerComponent: 8,
                      bytesPerRow: width * 4,
                      space: colorSpace,
                      bitmapInfo: bitmapInfo
                  ) else {
                return nil
            }
            bitmapContext.draw(cgMask, in: CGRect(x: 0, y: 0, width: width, height: height))

            let bytes = rawBuffer
            for y in 0..<height {
                let rowOffset = y * width
                var firstX = -1
                var lastX = -1
                for x in 0..<width {
                    if bytes[(rowOffset + x) * 4 + 3] >= 128 {
                        if firstX == -1 { firstX = x }
                        lastX = x
                    }
                }
                if firstX >= 0 && lastX > firstX {
                    for x in firstX...lastX {
                        bytes[(rowOffset + x) * 4 + 3] = 255
                    }
                }
                for x in 0..<width {
                    let idx = (rowOffset + x) * 4
                    let maskAlpha = CGFloat(bytes[idx + 3]) / 255.0
                    if maskAlpha > 0 {
                        let outAlpha = maskAlpha * alpha
                        bytes[idx + 0] = UInt8(min(255, max(0, (red * outAlpha * 255.0).rounded())))
                        bytes[idx + 1] = UInt8(min(255, max(0, (green * outAlpha * 255.0).rounded())))
                        bytes[idx + 2] = UInt8(min(255, max(0, (blue * outAlpha * 255.0).rounded())))
                        bytes[idx + 3] = UInt8(min(255, max(0, (outAlpha * 255.0).rounded())))
                    } else {
                        bytes[idx + 0] = 0
                        bytes[idx + 1] = 0
                        bytes[idx + 2] = 0
                        bytes[idx + 3] = 0
                    }
                }
            }
            return bitmapContext.makeImage()
        }

        guard let filledCG else { return nil }
        return UIImage(cgImage: filledCG, scale: scale, orientation: .up)
    }
}
#endif

// MARK: - Isolated Home Draft State & Autocomplete Overlay

@MainActor
@Observable
private final class HomeDraftUIState {
    var draft: ComposerDraft
    var cursorOffset: Int
    var hasTouched: Bool = false
    var isMentionPopupDismissed: Bool = false
    var isSlashPopupForced: Bool = false
    var isAutocompletePopupVisible: Bool = false
    var canvasHeight: CGFloat = 480
    @ObservationIgnored var latestCanvasHeight: CGFloat = 480
    @ObservationIgnored var topSlashCommand: SlashCommandItem? = nil
    @ObservationIgnored var topMentionCandidate: ContextCandidateItem? = nil
    @ObservationIgnored var selectHighlightedAutocomplete: (() -> Bool)? = nil
    @ObservationIgnored var draftSyncTask: Task<Void, Never>? = nil

    init(draft: ComposerDraft) {
        self.draft = draft
        self.cursorOffset = (draft.toAttachmentSnapshot().text as NSString).length
    }

    func setDraft(_ next: ComposerDraft, cursor: Int? = nil) {
        self.draft = next
        self.cursorOffset = cursor ?? (next.toAttachmentSnapshot().text as NSString).length
    }
}

private struct HomeAutocompleteOverlay: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable var store: AntigravitySessionStore
    let draftState: HomeDraftUIState
    let isSelectedProjectCloud: Bool
    let mentionWorkspaceUri: String
    let instanceUuidOverride: String?
    let hostDisplayName: String?
    let language: AppLanguage
    let onDismissKeyboard: () -> Void

    private var activeTrigger: ActiveComposerTrigger? {
        draftState.draft.activeTrigger(atAttachmentCursor: draftState.cursorOffset)
    }

    private func activeHomeSlashCommands(trigger: ActiveComposerTrigger?) -> [SlashCommandItem] {
        guard !store.isSlashPopupDismissedManually else { return [] }
        if draftState.isSlashPopupForced {
            let prefix = draftState.draft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
            return store.filteredSlashCommands(
                for: prefix.isEmpty ? "/" : "\(prefix) /",
                isRemoteOverride: isSelectedProjectCloud,
                isNewConversation: true
            )
        }
        guard case .slash(_, _, let endExclusive) = trigger else { return [] }
        let filterDraft = draftState.draft.copyText(forAttachmentRange: 0, endExclusive: endExclusive)
        return store.filteredSlashCommands(
            for: filterDraft,
            isRemoteOverride: isSelectedProjectCloud,
            isNewConversation: true
        )
    }

    /// The letters after the `/`. The list stays as long as a command is being typed, also when nothing matches.
    private func typedSlashQuery(trigger: ActiveComposerTrigger?) -> String? {
        guard !store.isSlashPopupDismissedManually else { return nil }
        if draftState.isSlashPopupForced { return "" }
        if case .slash(let query, _, _) = trigger { return query }
        return nil
    }

    private func activeHomeMentionContext(
        trigger: ActiveComposerTrigger?,
        isSlashPopupVisible: Bool
    ) -> MentionMatchContext? {
        guard !draftState.isMentionPopupDismissed, !isSlashPopupVisible else { return nil }
        if case .mention(let query, _, _) = trigger {
            return MentionMatchContext(query: query, tokenStartIndex: query.startIndex)
        }
        return nil
    }

    private func handleHomeSlashSelection(_ cmd: SlashCommandItem) {
        if draftState.isSlashPopupForced {
            draftState.isSlashPopupForced = false
        }
        if !cmd.insertsDraftOnSelection {
            draftState.setDraft(.empty, cursor: 0)
            if !store.homeDraft.isEmpty {
                store.homeDraft = .empty
            }
            onDismissKeyboard()
            _ = store.executeImmediateSlashClientAction(cmd)
            return
        }
        let ref = ComposerNameRef.fromSlashCommand(cmd)
        if case .slash(_, let start, let endExclusive) = activeTrigger {
            let res = draftState.draft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive)
            draftState.setDraft(res.draft, cursor: res.cursor)
            if store.homeDraft != res.draft { store.homeDraft = res.draft }
        } else {
            let res = draftState.draft.insertingFromSheet(ref, atAttachmentCursor: draftState.cursorOffset, wasTouched: draftState.hasTouched)
            draftState.setDraft(res.draft, cursor: res.cursor)
            if store.homeDraft != res.draft { store.homeDraft = res.draft }
        }
    }

    private func handleHomeMentionSelection(_ candidate: ContextCandidateItem) {
        let ref = ComposerNameRef.fromMentionCandidate(candidate, workspaceUri: mentionWorkspaceUri)
        if case .mention(_, let start, let endExclusive) = activeTrigger {
            let res = draftState.draft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive)
            draftState.setDraft(res.draft, cursor: res.cursor)
            if store.homeDraft != res.draft { store.homeDraft = res.draft }
        } else {
            let res = draftState.draft.insertingFromSheet(ref, atAttachmentCursor: draftState.cursorOffset, wasTouched: draftState.hasTouched)
            draftState.setDraft(res.draft, cursor: res.cursor)
            if store.homeDraft != res.draft { store.homeDraft = res.draft }
        }
    }

    var body: some View {
        let trigger = activeTrigger
        let resolvedSlashQuery = typedSlashQuery(trigger: trigger)
        let isSlashPopupVisible = resolvedSlashQuery != nil
        let slashMatches = isSlashPopupVisible ? activeHomeSlashCommands(trigger: trigger) : []
        let mentionContext = activeHomeMentionContext(trigger: trigger, isSlashPopupVisible: isSlashPopupVisible)
        let isPopupVisible = isSlashPopupVisible || mentionContext != nil
        // Anchor 8pt above the composer (6pt popup bottom + 2pt dock top) and grow upward to 8pt under the top bar.
        let effectiveCanvasHeight = isPopupVisible
            ? (draftState.isAutocompletePopupVisible ? draftState.canvasHeight : draftState.latestCanvasHeight)
            : 0
        let popupMaxHeight: CGFloat = isPopupVisible ? max(120, effectiveCanvasHeight - 10) : 0

        ZStack(alignment: .bottom) {
            if isPopupVisible {
                Color.clear
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        if isSlashPopupVisible {
                            store.isSlashPopupDismissedManually = true
                            draftState.isSlashPopupForced = false
                        } else {
                            draftState.isMentionPopupDismissed = true
                        }
                    }
                    .accessibilityHidden(true)
            }

            if isSlashPopupVisible {
                let showSlashRetry = !isSelectedProjectCloud && store.canRetrySlashCommandsDiscovery
                let wsUrisForRetry = mentionWorkspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [mentionWorkspaceUri]
                SlashCommandAutocompletePopupView(
                    commands: slashMatches,
                    query: resolvedSlashQuery ?? "",
                    language: language,
                    maxHeight: popupMaxHeight,
                    isLoading: !isSelectedProjectCloud && store.isRefreshingSlashCommands,
                    onRetry: showSlashRetry ? {
                        Task { @MainActor in
                            await store.refreshSlashCommands(
                                workspaceUris: wsUrisForRetry,
                                cascadeId: nil,
                                instanceUuidOverride: instanceUuidOverride,
                                force: true,
                                userInitiated: true
                            )
                        }
                    } : nil,
                    onSelect: { cmd in
                        handleHomeSlashSelection(cmd)
                    },
                    onTopCommandChanged: { top in
                        draftState.topSlashCommand = top
                        draftState.selectHighlightedAutocomplete = top.map { cmd in
                            {
                                handleHomeSlashSelection(cmd)
                                return true
                            }
                        }
                    },
                    onDismiss: {
                        store.isSlashPopupDismissedManually = true
                        draftState.isSlashPopupForced = false
                    }
                )
                .padding(.horizontal, HomeListMetrics.edge)
                // Keep the popup 6pt off the dock's 2pt top edge (8pt visual gap, avoiding ScrollView safe-area bleed).
                .padding(.bottom, PocketIonSpacing.s6)
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion))
            } else if let mentionContext {
                ComposerMentionAutocompleteHostView(
                    store: store,
                    mentionContext: mentionContext,
                    isCloudSession: isSelectedProjectCloud,
                    workspaceUri: mentionWorkspaceUri,
                    instanceUuidOverride: instanceUuidOverride,
                    activeCascadeIdOverride: "",
                    hostDisplayNameOverride: hostDisplayName,
                    language: language,
                    maxHeight: popupMaxHeight,
                    onSelectCandidate: { candidate in
                        handleHomeMentionSelection(candidate)
                    },
                    onSelectGoogleDrive: {
                        if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                            if case .mention(_, let start, let endExclusive) = activeTrigger {
                                let snap = draftState.draft.toAttachmentSnapshot()
                                let ns = snap.text as NSString
                                let prefix = ComposerDraft.fromAttachmentSnapshot(
                                    text: ns.substring(to: start),
                                    namesByOffset: snap.namesByOffset.filter { $0.key < start }
                                )
                                let suffix = ComposerDraft.fromAttachmentSnapshot(
                                    text: ns.substring(from: endExclusive),
                                    namesByOffset: Dictionary(uniqueKeysWithValues: snap.namesByOffset.compactMap { k, v in
                                        k >= endExclusive ? (k - endExclusive, v) : nil
                                    })
                                )
                                let next = ComposerDraft(parts: prefix.parts + [.text("@drive:")] + suffix.parts)
                                draftState.setDraft(next, cursor: start + 7)
                                if store.homeDraft != next { store.homeDraft = next }
                            } else {
                                let res = draftState.draft.insertingText("@drive:", atAttachmentCursor: draftState.cursorOffset)
                                draftState.setDraft(res.draft, cursor: res.cursor)
                                if store.homeDraft != res.draft { store.homeDraft = res.draft }
                            }
                            draftState.isMentionPopupDismissed = false
                        } else {
                            draftState.isMentionPopupDismissed = true
                            onDismissKeyboard()
                            store.openGlobalCustomizations()
                        }
                    },
                    onTopCandidateChanged: { top in
                        draftState.topMentionCandidate = top
                        draftState.selectHighlightedAutocomplete = top.map { candidate in
                            {
                                handleHomeMentionSelection(candidate)
                                return true
                            }
                        }
                    },
                    onDismiss: {
                        draftState.isMentionPopupDismissed = true
                    }
                )
                .padding(.horizontal, HomeListMetrics.edge)
                .padding(.bottom, PocketIonSpacing.s6)
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion))
            }
        }
        // Only animate popup show/hide; animating per filtered match ID forces frame-by-frame
        // Liquid Glass material re-resolution on every keystroke.
        .animation(PocketIonRise.animation, value: isPopupVisible)
        .onChange(of: isPopupVisible, initial: true) { _, visible in
            if visible, abs(draftState.canvasHeight - draftState.latestCanvasHeight) > 1 {
                draftState.canvasHeight = draftState.latestCanvasHeight
            }
            if draftState.isAutocompletePopupVisible != visible {
                draftState.isAutocompletePopupVisible = visible
            }
            if !visible {
                draftState.topSlashCommand = nil
                draftState.topMentionCandidate = nil
                draftState.selectHighlightedAutocomplete = nil
            }
        }
        .onChange(
            of: "\(isSlashPopupVisible)|\(store.isLiveBackendConnected)|\(mentionWorkspaceUri)|\(instanceUuidOverride ?? "")",
            initial: true
        ) { _, _ in
            let wsUris = mentionWorkspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [mentionWorkspaceUri]
            let hostOverride = instanceUuidOverride
            guard isSlashPopupVisible,
                  !isSelectedProjectCloud,
                  !store.isVerificationMode,
                  store.hasPairedBackend || store.isLiveBackendConnected,
                  store.needsSlashCommandsRefresh(workspaceUris: wsUris, instanceUuidOverride: hostOverride) else {
                return
            }
            Task { @MainActor in
                await store.refreshSlashCommands(
                    workspaceUris: wsUris,
                    cascadeId: nil,
                    instanceUuidOverride: hostOverride,
                    force: false,
                    userInitiated: true
                )
            }
        }
    }
}

private struct HomeDraftSyncObserver: View {
    let store: AntigravitySessionStore
    let draftState: HomeDraftUIState

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onAppear {
                if draftState.draft != store.homeDraft {
                    draftState.setDraft(store.homeDraft)
                }
            }
            .onChange(of: draftState.draft) { _, newValue in
                // Debounce per-keystroke writes to global `@Observable store.homeDraft` (180ms)
                // so rapid typing never wakes global store observers (e.g. sidebar drawer) on every character.
                draftState.draftSyncTask?.cancel()
                draftState.draftSyncTask = nil
                if newValue.isEmpty || store.isVerificationMode {
                    if store.homeDraft != newValue {
                        store.homeDraft = newValue
                    }
                } else {
                    let pendingDraft = newValue
                    draftState.draftSyncTask = Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(180))
                        guard !Task.isCancelled else { return }
                        draftState.draftSyncTask = nil
                        if store.homeDraft != pendingDraft {
                            store.homeDraft = pendingDraft
                        }
                    }
                }
                if store.isSlashPopupDismissedManually {
                    store.isSlashPopupDismissedManually = false
                }
                if draftState.isMentionPopupDismissed {
                    draftState.isMentionPopupDismissed = false
                }
                if draftState.isSlashPopupForced {
                    draftState.isSlashPopupForced = false
                }
            }
            .onChange(of: store.homeDraft) { _, newValue in
                // The store can be a step ahead of `newValue`: the last character, deleted right after the delayed write
                // above, would come back.
                guard newValue == store.homeDraft else { return }
                if draftState.draftSyncTask == nil && draftState.draft != newValue {
                    draftState.setDraft(newValue)
                }
            }
            .onDisappear {
                draftState.draftSyncTask?.cancel()
                draftState.draftSyncTask = nil
                if store.homeDraft != draftState.draft {
                    store.homeDraft = draftState.draft
                }
                store.flushPendingComposerDraftPersistence()
            }
    }
}

private struct HomeComposerDockSection: View {
    @Bindable var store: AntigravitySessionStore
    @Bindable var draftState: HomeDraftUIState
    let isSelectedProjectCloud: Bool
    let resolvedProjectSlug: String
    let language: AppLanguage

    var body: some View {
        ChatComposerView(
            store: store,
            placeholderOverride: language.t("Ask anything, @ files, / actions", "输入任何问题，@ 引用文件，/ 快捷操作"),
            isHomeComposer: true,
            isRemoteSessionOverride: isSelectedProjectCloud,
            externalDraft: $draftState.draft,
            externalCursorOffset: $draftState.cursorOffset,
            externalHasTouched: $draftState.hasTouched,
            presentsInlineSlashPopup: false,
            presentsInlineMentionPopup: false,
            onRequestOpenMentions: { token in
                draftState.isSlashPopupForced = false
                let snap = draftState.draft.toAttachmentSnapshot()
                let ns = snap.text as NSString
                let safeCursor = max(0, min(draftState.cursorOffset, ns.length))
                let needsSpace: Bool = {
                    guard safeCursor > 0 else { return false }
                    let prev = ns.character(at: safeCursor - 1)
                    if prev == ComposerDraft.attachmentUTF16 { return true }
                    if let scalar = UnicodeScalar(prev) { return !CharacterSet.whitespacesAndNewlines.contains(scalar) }
                    return false
                }()
                let res = draftState.draft.insertingText((needsSpace ? " " : "") + token, atAttachmentCursor: safeCursor)
                draftState.setDraft(res.draft, cursor: res.cursor)
                if store.homeDraft != res.draft { store.homeDraft = res.draft }
                draftState.isMentionPopupDismissed = false
            },
            onSubmitDraft: { submittedDraft in
                draftState.draftSyncTask?.cancel()
                draftState.draftSyncTask = nil
                draftState.setDraft(.empty, cursor: 0)
                draftState.hasTouched = false
                if !store.homeDraft.isEmpty {
                    store.homeDraft = .empty
                }
                let attachments = store.composerAttachments
                let combinedPrompt = submittedDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
                let cleanTitle = String(combinedPrompt.prefix(48))
                let fallbackTitle = attachments.first?.label ?? PocketIonWords.newConversation(language)
                let branchSelection = store.homeBranchSelectionByProjectId[resolvedProjectSlug]
                let resolvedBranchNameForSend: String? = {
                    if let explicit = branchSelection?.branchName.trimmingCharacters(in: .whitespacesAndNewlines),
                       !explicit.isEmpty,
                       explicit != ProjectWorkspace.newWorktreeOptionKey {
                        return explicit
                    }
                    guard !isSelectedProjectCloud,
                          let proj = store.projects.first(where: { $0.id == resolvedProjectSlug }),
                          !proj.isNoProject,
                          !proj.workspaceUri.isEmpty else {
                        return nil
                    }
                    return store.cachedRepoBranches(
                        forRepoUri: proj.workspaceUri,
                        instanceUuid: proj.originInstanceUuid
                    )?.currentBranchName?.trimmingCharacters(in: .whitespacesAndNewlines)
                }()
                _ = store.createConversationInProject(
                    resolvedProjectSlug,
                    title: cleanTitle.isEmpty ? fallbackTitle : cleanTitle,
                    initialPrompt: combinedPrompt,
                    initialDraft: submittedDraft,
                    initialAttachments: attachments,
                    isCloudOverride: isSelectedProjectCloud,
                    selectedBranchName: resolvedBranchNameForSend,
                    createNewWorktree: branchSelection?.createNewWorktree ?? false
                )
            },
            onSelectHighlightedAutocomplete: {
                draftState.selectHighlightedAutocomplete?() ?? false
            },
            onDismissExternalAutocomplete: {
                if draftState.isAutocompletePopupVisible {
                    store.isSlashPopupDismissedManually = true
                    draftState.isSlashPopupForced = false
                    draftState.isMentionPopupDismissed = true
                    return true
                }
                return false
            }
        )
        .background {
            HomeDraftSyncObserver(store: store, draftState: draftState)
        }
    }
}
