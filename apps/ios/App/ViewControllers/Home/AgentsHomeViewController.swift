import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

extension HostBusinessSyncState {
    func hostStatusSlot(cloud: Bool = false) -> PocketIonAccentSlot {
        switch self {
        case .unavailable: return .coral
        case .stale, .degraded: return .amber
        case .fresh, .syncing, .unknown: return cloud ? .ionBlue : .emerald
        }
    }

    var isSyncDelayed: Bool {
        self == .stale || self == .degraded
    }

    func hostStatusText(_ lang: AppLanguage) -> String {
        switch self {
        case .unavailable: return lang.t("Offline", "离线")
        case .stale, .degraded: return lang.t("Sync delayed", "同步延迟")
        case .syncing, .unknown: return lang.t("Syncing", "正在同步")
        case .fresh: return lang.t("Online", "在线")
        }
    }
}

@MainActor
extension AntigravitySessionStore {
    func selectedDeviceTitle(_ lang: AppLanguage) -> String {
        switch selectedHostScope {
        case .antigravityCloud: return lang.t("Cloud", "云端")
        case .localHost(let id, let fallback):
            return resolvedHostName(forInstanceUuid: id, fallback: fallback)
        case .allHosts:
            if isCloudOnlyConnected { return lang.t("Cloud Only", "仅云端") }
            if hasPairedBackend && pairedLocalHosts.count > 1 { return lang.t("All Hosts", "全部主机") }
            return activeHost.hostname.isEmpty ? lang.t("Desktop", "桌面设备") : activeHost.hostname
        }
    }

    var selectedDeviceStatusSlot: PocketIonAccentSlot {
        displaySyncState(for: selectedHostScope).hostStatusSlot(
            cloud: selectedHostScope == .antigravityCloud || (selectedHostScope == .allHosts && isCloudOnlyConnected)
        )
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
    public var onOpenNewProject: (() -> Void)?
    public var onOpenContextMenuPreview: (() -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenSettings: (() -> Void)?

    public typealias HostFilterTarget = AgentsHostFilterScope

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private let initialShowGlobalSearch: Bool
    @State private var homeListOrder: [String] = []
    @State private var listContentHeight: CGFloat = 0
    @State private var activeHomeSheet: HomeModalSheet?
    @State private var pendingOpenConversationId: String? = nil
    @State private var hasTriggeredInitialGlobalSearch: Bool = false
    /// Isolated per-keystroke Home draft & autocomplete state so typing/deleting in the composer
    /// never invalidates `AgentsHomeViewController.body`, the top bar, or the project selector bar.
    @State private var draftState: HomeDraftUIState
    @State private var isBatchApproving: Bool = false
    @State private var approvingCascadeIds: Set<String> = []
    @State private var failedApprovalReasonsByCascadeId: [String: String] = [:]
    @State private var batchApprovalTask: Task<Void, Never>? = nil

    private struct HomeCanvasLayoutKey: Equatable {
        let hasNeedsYou: Bool
        let hasUnread: Bool
        let hasRunning: Bool
    }

    private enum HomeModalSheet: String, Identifiable {
        case globalSearch
        case displayOptions
        case newProject
        case contextMenu
        case googleSignIn
        case pendingApprovals
        case unreadConversations
        case runningConversations
        case branchPicker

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
        onOpenNewProject: (() -> Void)? = nil,
        onOpenContextMenuPreview: (() -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil
    ) {
        self.store = store
        self.initialShowGlobalSearch = initialShowGlobalSearch
        self.onSelectTab = onSelectTab
        self.onOpenSidebar = onOpenSidebar
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenNewProject = onOpenNewProject
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
        self.onOpenConversation = onOpenConversation
        self.onOpenSettings = onOpenSettings
        self._draftState = State(initialValue: HomeDraftUIState(draftText: store.homeDraftText))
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

    private func approvalBadgeSymbol(for summary: CascadeSummary) -> String {
        if store.isWaitingConversationQuestionOnly(summary) {
            return "bubble.left.fill"
        }
        let hint = (
            (summary.pendingInteractionTitle ?? "") + " " + (store.waitingApprovalPreview(for: summary) ?? "")
        ).lowercased()
        if hint.contains("browser") || hint.contains("url") || hint.contains("http") || hint.contains("page") {
            return "globe"
        }
        if hint.contains("command") || hint.contains("run") || hint.contains("shell") || hint.contains("test") || hint.contains("git") {
            return "terminal.fill"
        }
        return "checkmark.shield.fill"
    }

    private var isCurrentHostOnline: Bool {
        if store.isVerificationMode || !store.hasPairedBackend {
            return true
        }
        switch selectedHost {
        case .antigravityCloud:
            if store.activeHost.channel == .cloudRelay {
                return store.isDeviceNetworkReachable && store.isCloudOnline && !store.isCloudReauthRequired
            }
            return store.isLiveBackendConnected && store.activeHost.isOnline
        case .localHost(let id, let name):
            return store.isLocalHostOnline(instanceId: id, hostname: name)
        case .allHosts:
            guard store.isDeviceNetworkReachable else { return false }
            return store.hasAnyOnlineLocalHost || store.isCloudOnlyConnected
        }
    }

    private func approvalActionPreviewText(for summary: CascadeSummary) -> String {
        guard let item = store.buildBatchApprovalItems(for: [summary]).first else {
            return lang.t("Review request", "查看请求")
        }
        if item.isQuestionOnly { return lang.t("Answer a question", "回答问题") }
        let action: String
        if item.isCommandPreview {
            action = lang.t("Run a command", "运行命令")
        } else if approvalBadgeSymbol(for: summary) == "globe" {
            action = lang.t("Open a page", "打开页面")
        } else {
            action = lang.t("Review request", "查看请求")
        }
        return item.riskLevel == .high ? action + lang.t(" · risky", " · 高风险") : action
    }

    private func approvalSubtitleText(for summary: CascadeSummary) -> String {
        if !store.isSummaryHostOnline(summary) {
            return lang.t("Host offline", "主机离线")
        }
        if store.approvalNeedsCheck(summary.cascadeId) {
            return lang.t("Approval unconfirmed", "审批结果待核对")
        }
        if let failureReason = failedApprovalReasonsByCascadeId[summary.cascadeId] {
            return lang.t("Failed · \(failureReason)", "失败 · \(failureReason)")
        }
        let isUnverified = store.approvalSyncCoordinator
            .activePendingApprovals(cascadeId: summary.cascadeId)
            .contains(where: \.isStaleUnverified)
        let action = approvalActionPreviewText(for: summary)
        if isUnverified {
            return lang.t("\(action) · Verifying status", "\(action) · 状态待确认")
        }
        let rel = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang)
        return rel.isEmpty ? action : "\(action) · \(rel)"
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

    private var selectableProjects: [ProjectWorkspace] {
        let scoped = store.projects.filter { proj in
            !proj.isNoProject && store.projectMatchesHostScope(proj)
        }
        if usesLiveStoreData {
            return scoped
        }
        if !scoped.isEmpty { return scoped }
        let fallbackFixtures = [
            ProjectWorkspace(
                id: "ledger-svc",
                name: "ledger-svc",
                pathDisplay: "~/code/ledger-svc",
                workspaceUri: "file:///Users/alex/code/ledger-svc",
                runtime: .macBookPro,
                hostName: "MacBook Pro",
                activeBranch: "main"
            ),
            ProjectWorkspace(
                id: "web-console",
                name: "acme/web-console",
                pathDisplay: "Cloud · acme/web-console",
                workspaceUri: "cloud://acme/web-console",
                runtime: .cloud,
                hostName: "Antigravity Cloud",
                activeBranch: "main"
            )
        ]
        let scopedFallback = fallbackFixtures.filter { store.projectMatchesHostScope($0) }
        return scopedFallback.isEmpty ? fallbackFixtures : scopedFallback
    }

    private var isExplicitNoProjectSelected: Bool {
        AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId)
    }

    private var resolvedSelectedProject: ProjectWorkspace? {
        if isExplicitNoProjectSelected {
            return nil
        }
        let currentId = store.selectedProjectId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !currentId.isEmpty {
            if let match = selectableProjects.first(where: { $0.id == currentId }) {
                return match
            }
            if let match = selectableProjects.first(where: { $0.name == currentId }) {
                return match
            }
        }
        if selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected) {
            return selectableProjects.first(where: { $0.runtime == .cloud })
        }
        return selectableProjects.first(where: { $0.runtime != .cloud }) ?? selectableProjects.first
    }

    private var isSelectedProjectCloud: Bool {
        if let project = resolvedSelectedProject {
            return project.runtime == .cloud
        }
        return selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected)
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
        let pendingApprovals = waitingApprovalConversations
        let unreadConversations = unreadHomeConversations
        let runningConversations = runningHomeConversations
        let activeHomeListCount =
            (pendingApprovals.isEmpty ? 0 : 1)
            + (unreadConversations.isEmpty ? 0 : 1)
            + (runningConversations.isEmpty ? 0 : 1)
        let hasActiveHomeCards = activeHomeListCount > 0
        let rowBudget = HomeSectionRowBudget.allocate(
            needsYouCount: pendingApprovals.count,
            unreadCount: unreadConversations.count,
            runningCount: runningConversations.count
        )
        let homeLayoutKey = HomeCanvasLayoutKey(
            hasNeedsYou: !pendingApprovals.isEmpty,
            hasUnread: !unreadConversations.isEmpty,
            hasRunning: !runningConversations.isEmpty
        )
        let homeSectionTransition: AnyTransition = reduceMotion
            ? .opacity
            : .opacity.combined(with: .scale(scale: 0.98, anchor: .top))

        VStack(spacing: 0) {
            topNavigationBar
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.top, PocketIonSpacing.s8)
                .padding(.bottom, PocketIonSpacing.s6)
                .antigravityTopChromeBackdrop(fadeHeight: 0)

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

                        if activeHomeListCount >= 2 {
                            compactHomeGreeting(
                                waitingCount: pendingApprovals.count,
                                unreadCount: unreadConversations.count,
                                runningCount: runningConversations.count
                            )
                            .padding(.top, PocketIonSpacing.s6)
                            .transition(.opacity)
                        } else {
                            VStack(spacing: 0) {
                                // Follow the scroll viewport without feeding keyboard motion back into Home state.
                                if !hasActiveHomeCards {
                                    Color.clear
                                        .containerRelativeFrame(.vertical) { height, _ in
                                            max(48, (height - 200) * 0.42)
                                        }
                                        .allowsHitTesting(false)
                                }
                                verticalBrandHero
                                    .padding(.top, hasActiveHomeCards ? PocketIonSpacing.s20 : 0)
                            }
                            .padding(.bottom, hasActiveHomeCards ? PocketIonSpacing.s8 : PocketIonSpacing.s24)
                            .transition(.opacity)
                        }

                        if !pendingApprovals.isEmpty {
                            homeNeedsYouSection(pendingApprovals, rowLimit: rowBudget.needsYouLimit)
                                .transition(homeSectionTransition)
                        }

                        if !unreadConversations.isEmpty {
                            homeUnreadSection(unreadConversations, rowLimit: rowBudget.unreadLimit)
                                .transition(homeSectionTransition)
                        }

                        if !runningConversations.isEmpty {
                            homeRunningSection(runningConversations, rowLimit: rowBudget.runningLimit)
                                .transition(homeSectionTransition)
                        }
                    }
                    .animation(
                        store.isVerificationMode ? nil : AntigravityMotion.expandHeight(reduceMotion: reduceMotion),
                        value: homeLayoutKey
                    )
                    .padding(.horizontal, PocketIonSpacing.s16)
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
                        onOpenNewProject: {
                            if let onOpenNewProject {
                                onOpenNewProject()
                            } else {
                                activeHomeSheet = .newProject
                            }
                        },
                        onOpenBranchPicker: {
                            dismissHomeKeyboard()
                            activeHomeSheet = .branchPicker
                        }
                    )
                    .padding(.horizontal, PocketIonSpacing.s2)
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
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.top, PocketIonSpacing.s2)
            .padding(.bottom, PocketIonSpacing.s8)
            .antigravityReadableContentWidth()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AntigravityTheme.canvasObsidian)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("agents-home-screen")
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
        .onChange(of: store.selectedHostScope) { _, _ in
            if activeHomeSheet == .pendingApprovals
                || activeHomeSheet == .unreadConversations
                || activeHomeSheet == .runningConversations {
                activeHomeSheet = nil
            }
            // Clear transient approval UI state from the previous host scope so Host A's rows/errors
            // never bleed into Host B.
            failedApprovalReasonsByCascadeId.removeAll()
            approvingCascadeIds.removeAll()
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
        .sheet(item: $activeHomeSheet, onDismiss: {
            if let cid = pendingOpenConversationId {
                pendingOpenConversationId = nil
                triggerOpenConversation(cid)
            }
        }) { modal in
            switch modal {
            case .globalSearch:
                GlobalConversationSearchSheet(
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
                .pocketIonModalSheetPresentation(preset: .largeOnly)

            case .displayOptions:
                DisplayOptionsSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeHomeSheet = nil }
                )
                .pocketIonModalSheetPresentation(preset: .custom([.fraction(0.72), .large]))

            case .newProject:
                CreateProjectSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeHomeSheet = nil }
                )
                .pocketIonModalSheetPresentation(preset: .largeOnly)

            case .contextMenu:
                ConversationContextPreviewMenu(store: store, onDismiss: { activeHomeSheet = nil })
                    .pocketIonModalSheetPresentation(preset: .mediumLarge)

            case .googleSignIn:
                let targetURL = store.lastScannedRelayURL.isEmpty
                    ? store.activeHost.endpointURL.absoluteString
                    : store.lastScannedRelayURL
                CloudRelaySignInSheet(
                    targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
                    clearExistingSession: store.shouldClearCookiesOnNextCloudReauth,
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
            batchApprovalTask?.cancel()
            batchApprovalTask = nil
            store.stopPeriodicRepoBranchRefresh()
        }
    }

    // MARK: - Top Bar (Board 018/019: Floating Liquid Glass 44×44 Sidebar + 40pt Host Pill + 44×44 Search)

    private var topNavigationBar: some View {
        ZStack(alignment: .leading) {
            AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s8) {
                    AntigravityGlassIconButton(
                        systemImage: "sidebar.left",
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: 18,
                        iconWeight: .medium,
                        iconTint: AntigravityTheme.inkReading,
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
                    .fixedSize()
                    .layoutPriority(1)

                    // Centered Host Switcher Capsule isolated in its own view so unrelated Home
                    // updates (summaries, draft edits, composer height) never rebuild or diff `UIMenu`.
                    HomeHostSwitcherMenuView(
                        store: store,
                        onOpenGoogleSignIn: {
                            activeHomeSheet = .googleSignIn
                        },
                        onOpenSettings: onOpenSettings
                    )

                    AntigravityGlassIconButton(
                        systemImage: "magnifyingglass",
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: 17,
                        iconWeight: .medium,
                        iconTint: AntigravityTheme.inkReading,
                        accessibilityLabel: lang.t("Search conversations", "搜索对话"),
                        accessibilityIdentifier: "btn-global-search"
                    ) {
                        activeHomeSheet = .globalSearch
                    }
                    .fixedSize()
                    .layoutPriority(1)
                }
            }

            // Keep the failed-send indicator outside `AntigravityGlassEffectGroup` so iOS 26
            // `GlassEffectContainer` does not composite the circular glass lens above the dot.
            if hasVisibleFailedSendInActiveScope {
                Color.clear
                    .frame(
                        width: PocketIonMetrics.GlassControl.iconButtonSize,
                        height: PocketIonMetrics.GlassControl.iconButtonSize
                    )
                    .overlay(alignment: .topTrailing) {
                        Circle()
                            .fill(PocketIonAccentSlot.coral.swatchColor)
                            .frame(width: 8, height: 8)
                            .padding(1.5)
                            .background(AntigravityTheme.canvasObsidian, in: Circle())
                            .padding(.top, 1)
                            .padding(.trailing, 1)
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(lang.t("Send failed", "发送失败"))
                            .accessibilityIdentifier("sidebar-trigger-failed-dot")
                    }
                    .allowsHitTesting(false)
            }
        }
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
                    PocketIonListRow(
                        leading: .statusDot(slot: .ionBlue, diameter: 8),
                        title: lang.t("Offline Demo · Sample data", "离线演示模式 · 本地示例数据"),
                        trailingValue: lang.t("Pair Host", "配对主机"),
                        showsChevron: true
                    )
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("home-demo-mode-banner")
        }

        if store.shouldShowHomeCloudReauthBanner {
            googleSessionExpiredBanner
        } else if usesLiveStoreData,
                  let syncErr = store.connectionErrorText,
                  syncErr.contains("Cloud state sync failed") {
            cloudSyncErrorBanner(syncErr)
        }
    }

    private var verticalBrandHero: some View {
        VStack(spacing: PocketIonSpacing.s14) {
            AntigravityBrandVectorBadge(size: 52, cornerRadius: 12)

            VStack(spacing: PocketIonSpacing.s6) {
                Text(homeGreetingEyebrow)
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroSubtitle)

                Text(lang.t("I’m PocketIon, your Personal Dev Agent.", "我是 PocketIon，你的个人助理。"))
                    .font(.system(size: 27, weight: .bold))
                    .tracking(-0.4)
                    .lineSpacing(3)
                    .multilineTextAlignment(.center)
                    .minimumScaleFactor(0.76)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroGreeting)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
        }
        .frame(maxWidth: .infinity)
    }

    private func compactHomeGreeting(waitingCount: Int, unreadCount: Int, runningCount: Int) -> some View {
        var parts: [String] = []
        if waitingCount > 0 {
            parts.append(
                waitingCount == 1
                    ? lang.t("1 needs you", "1 项待处理")
                    : lang.t("\(waitingCount) need you", "\(waitingCount) 项待处理")
            )
        }
        if unreadCount > 0 {
            parts.append(lang.t("\(unreadCount) unread", "\(unreadCount) 项未读"))
        }
        if runningCount > 0 {
            parts.append(lang.t("\(runningCount) running", "\(runningCount) 项运行中"))
        }
        return HStack(spacing: PocketIonSpacing.s12) {
            AntigravityBrandVectorBadge(size: 40, cornerRadius: 9)
            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(homeGreetingEyebrow)
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroSubtitle)
                Text(parts.joined(separator: " · "))
                    .font(.headline)
                    .minimumScaleFactor(0.8)
                    .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroGreeting)
            }
            .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func homeNeedsYouSection(_ summaries: [CascadeSummary], rowLimit: Int = 3) -> some View {
        let visibleItems = Array(summaries.prefix(rowLimit))
        let overflowItems = Array(summaries.dropFirst(visibleItems.count))
        let overflowCount = overflowItems.count
        let approvableCount = summaries.filter { !store.isWaitingConversationQuestionOnly($0) && !store.approvalNeedsCheck($0.cascadeId) }.count
        let showApproveAll = (approvableCount >= 1 && isCurrentHostOnline) || isBatchApproving
        let isAnimated = !store.isVerificationMode || store.isLiveBackendConnected


        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                Text(lang.t("Needs you", "待你处理"))
                .pocketIonFont(.eyebrow, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .accessibilityIdentifier("banner-needs-approval-count")

                Spacer(minLength: PocketIonSpacing.s8)

                if showApproveAll {
                    Button {
                        AntigravityHaptics.selection()
                        dismissHomeKeyboard()
                        triggerOneTapApproveAll(summaries)
                    } label: {
                        HStack(spacing: PocketIonSpacing.s6) {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                            Text(lang.t("Approve all", "全部批准"))
                                .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(height: 30)
                        .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: !isBatchApproving)
                        .opacity(isBatchApproving ? 0.42 : 1.0)
                    }
                    .disabled(isBatchApproving)
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.88))
                    .accessibilityIdentifier("btn-approve-all-home")
                }
            }
            .padding(.horizontal, PocketIonSpacing.s4)

            PocketIonGroupedCard {
                ForEach(Array(visibleItems.enumerated()), id: \.element.id) { index, summary in
                    homeNeedsYouRowContainer(
                        summary: summary,
                        isFirst: index == 0,
                        isAnimated: isAnimated
                    )
                    .transition(.opacity.combined(with: .scale(scale: 0.98, anchor: .top)))

                    if index < visibleItems.count - 1 || overflowCount > 0 {
                        PocketIonInsetDivider()
                    }
                }

                if overflowCount > 0 {
                    homeDisclosure(summaries, section: .waiting, visibleLimit: visibleItems.count)
                        .accessibilityIdentifier("btn-see-all-approvals")
                }
            }
            .clipped()
            .animation(
                (reduceMotion || store.isVerificationMode) ? nil : .easeInOut(duration: 0.25),
                value: visibleItems.map(\.cascadeId)
            )
        }
    }

    private func homeNeedsYouRowContainer(
        summary: CascadeSummary,
        isFirst: Bool,
        isAnimated: Bool
    ) -> some View {
        let cid = summary.cascadeId
        let isRowApproving = approvingCascadeIds.contains(cid)
        let failureReason = failedApprovalReasonsByCascadeId[cid]
        let isCoral = failureReason != nil
        let badgeSlot: PocketIonAccentSlot = isCoral ? .coral : .amber
        let subtitleColor: Color = {
            if !isCurrentHostOnline {
                return AntigravityTheme.inkMuted
            }
            return isCoral ? PocketIonAccentSlot.coral.textColor : PocketIonAccentSlot.amber.textColor
        }()

        return HStack(spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                triggerOpenConversation(cid)
            } label: {
                HStack(spacing: 0) {
                    AntigravityIconBadge(
                        systemName: approvalBadgeSymbol(for: summary),
                        slot: badgeSlot
                    )
                    .frame(
                        width: PocketIonSpacing.rowLeadSlotWidth,
                        height: PocketIonSpacing.rowLeadSlotHeight,
                        alignment: .center
                    )
                    .padding(.trailing, PocketIonSpacing.rowLeadToTextGap)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(store.displayTitle(for: summary))
                            .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        Text(approvalSubtitleText(for: summary))
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(subtitleColor)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
            .accessibilityIdentifier(isFirst ? "banner-needs-approval" : "home-needs-you-\(cid)")

            if isRowApproving {
                AntigravityRunningArcIndicatorView(
                    isAnimated: isAnimated,
                    size: 16
                )
                .padding(.leading, PocketIonSpacing.rowTextToTrailingGap)
                .accessibilityIdentifier("home-needs-you-spinner-\(cid)")
            } else if store.approvalNeedsCheck(cid) {
                Button(lang.t("Check status", "核对状态")) {
                    Task { await store.checkPendingApproval(cid) }
                }
                .accessibilityIdentifier("btn-check-approval-\(cid)")
            } else if failureReason != nil && isCurrentHostOnline {
                Button {
                    AntigravityHaptics.selection()
                    triggerRetrySingleApproval(summary)
                } label: {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Text(lang.t("Retry", "重试"))
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .frame(height: 30)
                    .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.86))
                .padding(.leading, PocketIonSpacing.s8)
                .accessibilityIdentifier("btn-retry-approval-\(cid)")
            } else {
                Image(systemName: "chevron.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .padding(.leading, PocketIonSpacing.rowTextToTrailingGap)
                    .accessibilityHidden(true)
            }
        }
        .padding(.leading, PocketIonSpacing.rowLeadingInset)
        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
        .padding(.vertical, PocketIonSpacing.s10)
        .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)
    }

    private func triggerOneTapApproveAll(_ summaries: [CascadeSummary]) {
        guard !isBatchApproving, isCurrentHostOnline else { return }
        let items = store.buildBatchApprovalItems(for: summaries).filter { !$0.isQuestionOnly && !store.approvalNeedsCheck($0.cascadeId) }
        let targets = items.map { $0.toTarget() }
        guard !targets.isEmpty else { return }

        isBatchApproving = true
        for target in targets {
            approvingCascadeIds.insert(target.cascadeId)
            failedApprovalReasonsByCascadeId.removeValue(forKey: target.cascadeId)
        }

        let isZh = (lang == .zhHans)
        batchApprovalTask?.cancel()
        batchApprovalTask = Task { @MainActor in
            var approvedCount = 0
            var failedCount = 0
            let _ = await store.resolveBatchApprovals(targets, maxConcurrency: 4) { cid, outcome in
                let applyUpdate = {
                    approvingCascadeIds.remove(cid)
                    switch outcome {
                    case .approved:
                        approvedCount += 1
                        failedApprovalReasonsByCascadeId.removeValue(forKey: cid)
                    case .failed(let rawReason):
                        failedCount += 1
                        failedApprovalReasonsByCascadeId[cid] = AntigravitySessionStore.conciseBatchApprovalFailureReason(
                            rawReason,
                            isChinese: isZh
                        )
                    case .changed:
                        failedCount += 1
                        failedApprovalReasonsByCascadeId[cid] = isZh ? "内容已变化" : "action changed"
                    case .checking, .skippedQuestion:
                        break
                    }
                }
                if reduceMotion {
                    applyUpdate()
                } else {
                    withAnimation(.easeInOut(duration: 0.25)) {
                        applyUpdate()
                    }
                }
            }
            guard !Task.isCancelled else { return }
            isBatchApproving = false
            approvingCascadeIds.subtract(targets.map(\.cascadeId))
            if failedCount > 0 {
                AntigravityHaptics.errorNotification()
            } else if approvedCount > 0 {
                AntigravityHaptics.successNotification()
            }
        }
    }

    private func triggerRetrySingleApproval(_ summary: CascadeSummary) {
        let cid = summary.cascadeId
        guard !approvingCascadeIds.contains(cid), isCurrentHostOnline else { return }
        let items = store.buildBatchApprovalItems(for: [summary]).filter { !$0.isQuestionOnly }
        guard let target = items.first?.toTarget() else { return }

        approvingCascadeIds.insert(cid)
        failedApprovalReasonsByCascadeId.removeValue(forKey: cid)
        let isZh = (lang == .zhHans)

        Task { @MainActor in
            let outcome = await store.resolveBatchApprovalItem(target)
            let applyUpdate = {
                approvingCascadeIds.remove(cid)
                switch outcome {
                case .approved:
                    failedApprovalReasonsByCascadeId.removeValue(forKey: cid)
                case .failed(let rawReason):
                    failedApprovalReasonsByCascadeId[cid] = AntigravitySessionStore.conciseBatchApprovalFailureReason(
                        rawReason,
                        isChinese: isZh
                    )
                case .changed:
                    failedApprovalReasonsByCascadeId[cid] = isZh ? "内容已变化" : "action changed"
                case .checking, .skippedQuestion:
                    break
                }
            }
            if reduceMotion {
                applyUpdate()
            } else {
                withAnimation(.easeInOut(duration: 0.25)) {
                    applyUpdate()
                }
            }
            switch outcome {
            case .approved:
                AntigravityHaptics.successNotification()
            case .failed, .changed:
                AntigravityHaptics.errorNotification()
            case .checking, .skippedQuestion:
                break
            }
        }
    }

    private func homeUnreadSection(_ summaries: [CascadeSummary], rowLimit: Int = 3) -> some View {
        let visibleUnread = Array(summaries.prefix(rowLimit))
        let overflowCount = summaries.count - visibleUnread.count

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                Text(lang.t("Unread · \(summaries.count)", "未读 · \(summaries.count)"))
                    .pocketIonFont(.eyebrow, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .accessibilityIdentifier("home-unread-count")

                Spacer(minLength: PocketIonSpacing.s8)

                Button {
                    AntigravityHaptics.selection()
                    dismissHomeKeyboard()
                    withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) {
                        store.markHomeUnreadAsReadWithUndo(summaries)
                    }
                } label: {
                    Text(lang.t("Mark all read", "全部标为已读"))
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(height: 30)
                        .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.88))
                .accessibilityIdentifier("btn-mark-all-read-home")
            }
            .padding(.horizontal, PocketIonSpacing.s4)

            PocketIonGroupedCard {
                ForEach(Array(visibleUnread.enumerated()), id: \.element.id) { index, summary in
                    homeUnreadRow(summary, inSheet: false)
                        .transition(.opacity.combined(with: .scale(scale: 0.98, anchor: .top)))
                    if index < visibleUnread.count - 1 || overflowCount > 0 {
                        PocketIonInsetDivider()
                    }
                }
                if overflowCount > 0 {
                    homeDisclosure(summaries, section: .unread, visibleLimit: visibleUnread.count)
                        .accessibilityIdentifier("home-unread-overflow")
                }
            }
            .clipped()
            .animation(
                reduceMotion ? nil : .easeInOut(duration: 0.25),
                value: visibleUnread.map(\.cascadeId)
            )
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
    }

    private func homeUnreadRow(_ summary: CascadeSummary, inSheet: Bool) -> some View {
        let isError = summary.status == .error
        let isCloud = store.isSummaryCloudRuntime(summary)
        let envLabel = isCloud
            ? lang.t("Cloud", "云端")
            : (summary.originHostName?.isEmpty == false ? summary.originHostName! : lang.t("Local", "本地"))
        let previewText: String = {
            if let preview = summary.lastMessagePreview?.trimmingCharacters(in: .whitespacesAndNewlines),
               !preview.isEmpty {
                return selectedHost == .allHosts ? "\(envLabel) · \(preview)" : preview
            }
            let fallback: String
            if isError {
                fallback = lang.t("Failed", "执行失败")
            } else {
                let rawSub = summary.statusSubtitle.trimmingCharacters(in: .whitespacesAndNewlines)
                fallback = rawSub.isEmpty ? lang.t("Completed", "已完成") : rawSub
            }
            return selectedHost == .allHosts ? "\(envLabel) · \(fallback)" : fallback
        }()
        let relTime = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang)

        return Button {
            AntigravityHaptics.selection()
            triggerOpenConversation(summary.cascadeId)
        } label: {
            PocketIonListRow(
                leading: .statusDot(slot: isError ? .coral : .emerald),
                title: store.displayTitle(for: summary),
                subtitle: previewText,
                subtitleColor: isError ? AntigravityTheme.statusError : AntigravityTheme.inkSecondary,
                trailingValue: relTime.isEmpty ? nil : relTime,
                showsChevron: true
            )
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
        .contextMenu {
            Button {
                AntigravityHaptics.selection()
                store.toggleUnreadCascade(summary.cascadeId)
            } label: {
                Label(lang.t("Mark as read", "标为已读"), systemImage: "envelope.open")
            }
            Button {
                AntigravityHaptics.selection()
                store.togglePinCascade(summary.cascadeId)
            } label: {
                Label(
                    summary.isPinned ? lang.t("Unpin", "取消置顶") : lang.t("Pin", "置顶"),
                    systemImage: summary.isPinned ? "pin.slash" : "pin"
                )
            }
        }
        .accessibilityIdentifier(inSheet ? "sheet-unread-\(summary.cascadeId)" : "home-unread-\(summary.cascadeId)")
    }

    private func homeRunningSection(_ summaries: [CascadeSummary], rowLimit: Int = 3) -> some View {
        let visibleRunning = Array(summaries.prefix(rowLimit))
        let overflowCount = summaries.count - visibleRunning.count
        let isAnimated = !store.isVerificationMode || store.isLiveBackendConnected

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(
                summaries.count >= 1
                    ? lang.t("Running · \(summaries.count)", "运行中 · \(summaries.count)")
                    : lang.t("Running", "运行中")
            )

            PocketIonGroupedCard {
                ForEach(Array(visibleRunning.enumerated()), id: \.element.id) { index, summary in
                    homeRunningRow(summary, isAnimated: isAnimated)
                        .transition(.opacity.combined(with: .scale(scale: 0.98, anchor: .top)))
                    if index < visibleRunning.count - 1 || overflowCount > 0 {
                        PocketIonInsetDivider()
                    }
                }
                if overflowCount > 0 {
                    homeDisclosure(summaries, section: .running, visibleLimit: visibleRunning.count)
                        .accessibilityIdentifier("home-running-overflow")
                }
            }
            .clipped()
            .animation(
                (reduceMotion || store.isVerificationMode) ? nil : .easeInOut(duration: 0.25),
                value: visibleRunning.map(\.cascadeId)
            )
        }
    }

    private func homeRunningRow(_ summary: CascadeSummary, isAnimated: Bool) -> some View {
        let isCloud = store.isSummaryCloudRuntime(summary)
        let envLabel = isCloud
            ? lang.t("Cloud", "云端")
            : (summary.originHostName?.isEmpty == false ? summary.originHostName! : lang.t("Local", "本地"))
        let subtitle: String = {
            if !store.isVerificationMode && store.isRunningConversationStale(summary) {
                let rel = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang)
                if rel.isEmpty {
                    return lang.t("Syncing latest status", "正在恢复同步")
                }
                return lang.t("Updated \(rel) · Syncing", "上次更新 \(rel) · 正在恢复同步")
            }
            if summary.isBackgroundWorking {
                let bgCount = summary.effectiveRunningBackgroundTaskCount
                let bgLabel = bgCount == 1
                    ? lang.t("1 task running", "1 个后台任务运行中")
                    : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
                return selectedHost == .allHosts ? "\(envLabel) · \(bgLabel)" : bgLabel
            }
            let focus = store.stepsByCascadeId[summary.cascadeId]?.reversed()
                .prefix(while: { $0.type != .userInput }).compactMap(\.focusUpdate).first
            let raw = (focus ?? summary.statusSubtitle).trimmingCharacters(in: .whitespacesAndNewlines)
            let action = raw.isEmpty || ["running", "运行中"].contains(raw.lowercased()) || raw.lowercased().hasPrefix("step ") || raw.lowercased().contains(" · step ")
                ? lang.t("Working…", "正在处理…") : raw
            return selectedHost == .allHosts ? "\(envLabel) · \(action)" : action
        }()

        let start: Date? = {
            guard !store.isRunningConversationStale(summary),
                  let turn = store.stepsByCascadeId[summary.cascadeId]?.last(where: { $0.type == .userInput }),
                  !turn.isOptimisticLocal, !turn.isQueuedInOutbox,
                  turn.createdAt.timeIntervalSince1970 > 1_000_000_000, turn.createdAt <= Date.now else { return nil }
            return turn.createdAt
        }()

        return Button {
            AntigravityHaptics.selection()
            triggerOpenConversation(summary.cascadeId)
        } label: {
            TimelineView(.periodic(from: .now, by: 60)) { context in
                let elapsed = start.map { date in
                    let minutes = Int(context.date.timeIntervalSince(date) / 60)
                    return minutes < 1 ? lang.t("<1m", "不到 1 分钟") : lang.t("\(minutes)m", "\(minutes) 分钟")
                }
                PocketIonListRow(
                    leading: .spinner(isAnimated: isAnimated),
                    title: store.displayTitle(for: summary),
                    subtitle: subtitle,
                    trailingValue: elapsed,
                    showsChevron: true
                )
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
        .accessibilityIdentifier("home-running-\(summary.cascadeId)")

    }

    private func homeDisclosure(_ summaries: [CascadeSummary], section: HomeListSection, visibleLimit: Int) -> some View {
        let count = max(0, summaries.count - visibleLimit)
        let leading: PocketIonRowLeading = switch section {
        case .waiting: .statusDot(slot: .amber)
        case .unread: .statusDot(slot: .emerald)
        case .running: .spinner(isAnimated: !store.isVerificationMode)
        }
        let title: String = switch section {
        case .waiting: lang.t("\(count) more waiting", "还有 \(count) 项待处理")
        case .unread: lang.t("\(count) more unread", "还有 \(count) 项未读")
        case .running: lang.t("\(count) more running", "还有 \(count) 项运行中")
        }
        let targetSheet: HomeModalSheet = switch section {
        case .waiting: .pendingApprovals
        case .unread: .unreadConversations
        case .running: .runningConversations
        }
        return Button {
            AntigravityHaptics.selection()
            dismissHomeKeyboard()
            listContentHeight = 0
            homeListOrder = summaries.map(\.cascadeId)
            activeHomeSheet = targetSheet
        } label: {
            PocketIonListRow(
                leading: leading,
                title: title,
                showsChevron: true,
                minHeight: 44
            )
        }
        .buttonStyle(.plain)
    }

    private func homeListSheet(section: HomeListSection) -> some View {
        let source: [CascadeSummary] = switch section {
        case .waiting: waitingApprovalConversations
        case .unread: unreadHomeConversations
        case .running: runningHomeConversations
        }
        let ranks = Dictionary(homeListOrder.enumerated().map { ($1, $0) }, uniquingKeysWith: min)
        let rows = source.sorted { (ranks[$0.cascadeId] ?? Int.max) < (ranks[$1.cascadeId] ?? Int.max) }
        let ids = rows.map(\.cascadeId)
        let title: String = switch section {
        case .waiting: lang.t("Needs you", "待你处理")
        case .unread: lang.t("Unread", "未读")
        case .running: lang.t("Running", "运行中")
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
        let canApprove = section == .waiting
            && isCurrentHostOnline
            && rows.filter { !store.isWaitingConversationQuestionOnly($0) && !store.approvalNeedsCheck($0.cascadeId) }.count >= 1
        let showsApproveAll = section == .waiting && (canApprove || isBatchApproving)
        let headerChromeHeight: CGFloat = 68
        let footerChromeHeight: CGFloat = showsApproveAll ? 68 : 0
        let estimatedContentHeight = listContentHeight > 0
            ? listContentHeight
            : CGFloat(max(rows.count, 1)) * 68 + 24
        let preferredSheetHeight = estimatedContentHeight + headerChromeHeight + footerChromeHeight

        return VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: "\(title) · \(rows.count)",
                closeAccessibilityLabel: lang.t("Close", "关闭"),
                closeAccessibilityIdentifier: closeId,
                horizontalPadding: PocketIonSpacing.s16,
                onClose: { activeHomeSheet = nil }
            )
            .padding(.top, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s10)

            ScrollView(.vertical, showsIndicators: true) {
                PocketIonSheetNestedCard {
                    LazyVStack(spacing: 0) {
                        ForEach(rows, id: \.cascadeId) { summary in
                            Group {
                                switch section {
                                case .waiting:
                                    homeNeedsYouRowContainer(summary: summary, isFirst: false, isAnimated: !store.isVerificationMode)
                                case .unread:
                                    homeUnreadRow(summary, inSheet: true)
                                case .running:
                                    homeRunningRow(summary, isAnimated: !store.isVerificationMode)
                                }
                            }
                            .transition(.opacity)
                            if summary.cascadeId != ids.last { PocketIonInsetDivider() }
                        }
                    }
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: ids)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s4)
                .padding(.bottom, showsApproveAll ? PocketIonSpacing.s12 : PocketIonSpacing.s20)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
                    if height > 0 && abs(height - listContentHeight) > 1 { listContentHeight = height }
                }
            }
            .antigravitySoftVerticalScrollEdges()

            if showsApproveAll {
                PocketIonCapsuleButton(
                    lang.t("Approve all", "全部批准"),
                    systemImage: "checkmark",
                    role: .prominent,
                    size: .regular,
                    isFullWidth: true,
                    isLoading: isBatchApproving,
                    accessibilityIdentifier: "btn-approve-all-sheet"
                ) {
                    triggerOneTapApproveAll(rows)
                }
                .disabled(isBatchApproving || !canApprove)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s8)
                .padding(.bottom, PocketIonSpacing.s16)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(sheetId)
        .onChange(of: ids, initial: true) { _, new in
            if new.isEmpty { activeHomeSheet = nil }
            else if new != homeListOrder { homeListOrder = new }
        }
        .pocketIonModalSheetPresentation(preset: .custom([.height(preferredSheetHeight), .large]))
    }

    // MARK: - Isolated Home Composer & Autocomplete Subviews (kept out of root `body`)

    private var googleSessionExpiredBanner: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.statusWaiting)
                Text(lang.t("Google sign-in session expired. Tap below to sign in again.", "Google 登录会话已过期，请点击下方重新登录。"))
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Button {
                activeHomeSheet = .googleSignIn
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "person.crop.circle.badge.checkmark")
                        .font(.system(size: 13.5, weight: .semibold))
                    Text(lang.t("Sign in with Google Again", "重新登录 Google"))
                        .font(.system(size: 13.5, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                .padding(.horizontal, 14)
                .frame(minHeight: 36)
                .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-home-google-reauth")
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.statusWaiting.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.32), lineWidth: 1)
        )
        .accessibilityIdentifier("home-google-auth-expired-banner")
    }

    private func cloudSyncErrorBanner(_ message: String) -> some View {
        HStack(spacing: 10) {
            Circle()
                .fill(AntigravityTheme.statusError)
                .frame(width: 7, height: 7)
            Text(
                lang.t(
                    message,
                    "Antigravity 云端状态同步重试 3 次后失败，请点击重试或下拉刷新。"
                )
            )
            .font(.system(size: 13, weight: .medium))
            .foregroundStyle(AntigravityTheme.textPrimary)
            .lineLimit(3)
            .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                store.connectionErrorText = nil
                Task {
                    _ = await store.refreshConversationsForHostScope(selectedHost, forceFullSync: true)
                }
            } label: {
                Text(lang.t("Retry", "重试"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 10)
                    .frame(minHeight: 32)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-home-cloud-sync-retry")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
        )
        .accessibilityIdentifier("home-cloud-sync-error-banner")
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

/// Isolated project + branch `Menu` bar above `ChatComposerView` so unrelated Home updates
/// (draft typing, approval banners, canvas height) never re-evaluate or diff `UIMenu`, and
/// selecting a project or branch never destroys the `Menu` anchor mid-collapse or rebuilds
/// the entire `AgentsHomeViewController` + `ChatComposerView` tree on the collapse frame.
private struct HomeComposerProjectSelectorBarView: View {
    @Bindable var store: AntigravitySessionStore
    var onOpenNewProject: () -> Void
    var onOpenBranchPicker: () -> Void

    @State private var deferredProjectSelectTask: Task<Void, Never>?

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

    private var selectedHostDisplayName: String {
        switch selectedHost {
        case .antigravityCloud:
            return "Antigravity Cloud"
        case .localHost(let id, let name):
            return store.resolvedHostName(forInstanceUuid: id, fallback: name)
        case .allHosts:
            if store.hasPairedBackend {
                if store.isCloudOnlyConnected {
                    return "Antigravity Cloud"
                }
                return store.pairedLocalHosts.count > 1 ? lang.t("All Hosts", "全部主机") : store.activeHost.hostname
            }
            return store.isVerificationMode ? store.activeHost.hostname : lang.t("Desktop", "桌面设备")
        }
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

    private var selectableProjects: [ProjectWorkspace] {
        let scoped = store.projects.filter { proj in
            !proj.isNoProject && store.projectMatchesHostScope(proj)
        }
        if usesLiveStoreData {
            return scoped
        }
        if !scoped.isEmpty { return scoped }
        let fallbackFixtures = [
            ProjectWorkspace(
                id: "ledger-svc",
                name: "ledger-svc",
                pathDisplay: "~/code/ledger-svc",
                workspaceUri: "file:///Users/alex/code/ledger-svc",
                runtime: .macBookPro,
                hostName: "MacBook Pro",
                activeBranch: "main"
            ),
            ProjectWorkspace(
                id: "web-console",
                name: "acme/web-console",
                pathDisplay: "Cloud · acme/web-console",
                workspaceUri: "cloud://acme/web-console",
                runtime: .cloud,
                hostName: "Antigravity Cloud",
                activeBranch: "main"
            )
        ]
        let scopedFallback = fallbackFixtures.filter { store.projectMatchesHostScope($0) }
        return scopedFallback.isEmpty ? fallbackFixtures : scopedFallback
    }

    private var isExplicitNoProjectSelected: Bool {
        AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId)
    }

    private var resolvedSelectedProject: ProjectWorkspace? {
        if isExplicitNoProjectSelected {
            return nil
        }
        let currentId = store.selectedProjectId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !currentId.isEmpty {
            if let match = selectableProjects.first(where: { $0.id == currentId }) {
                return match
            }
            if let match = selectableProjects.first(where: { $0.name == currentId }) {
                return match
            }
        }
        if selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected) {
            return selectableProjects.first(where: { $0.runtime == .cloud })
        }
        return selectableProjects.first(where: { $0.runtime != .cloud }) ?? selectableProjects.first
    }

    private var isShowingProjectLoadingPlaceholder: Bool {
        guard resolvedSelectedProject == nil, !isExplicitNoProjectSelected, usesLiveStoreData else {
            return false
        }
        if store.isSwitchingHost {
            return true
        }
        let isCloudScoped = (selectedHost == .antigravityCloud)
            || (selectedHost == .allHosts && store.isCloudOnlyConnected)
        if isCloudScoped && store.hasCompletedCloudSync {
            return false
        }
        return store.isRefreshingSelectedHost
    }

    private var resolvedSelectedProjectTitle: String {
        if isExplicitNoProjectSelected {
            return lang.t("No Project", "无项目")
        }
        if let project = resolvedSelectedProject {
            return project.name
        }
        if store.isVerificationMode {
            return "ledger-svc"
        }
        if usesLiveStoreData && isShowingProjectLoadingPlaceholder {
            return lang.t("Loading...", "加载中...")
        }
        return lang.t("No Project", "无项目")
    }

    private var isSelectedProjectCloud: Bool {
        if let project = resolvedSelectedProject {
            return project.runtime == .cloud
        }
        return selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected)
    }

    /// Defers live project selection past UIKit's `UIMenu` collapse morph so the anchor label does
    /// not resize/re-layout or run synchronous `UserDefaults` + JSON encoding mid-collapse.
    private func selectHomeProjectAfterMenuCollapse(_ projectSlug: String, workspaceUri: String) {
        deferredProjectSelectTask?.cancel()
        if store.isVerificationMode {
            store.selectHomeProject(projectSlug, workspaceUri: workspaceUri)
            return
        }
        deferredProjectSelectTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(140))
            guard !Task.isCancelled else { return }
            store.selectHomeProject(projectSlug, workspaceUri: workspaceUri)
        }
    }

    var body: some View {
        let projects = selectableProjects
        let selectedProject = resolvedSelectedProject
        let isCloud = isSelectedProjectCloud
        let isNoProjectActive = isExplicitNoProjectSelected
            || (selectedProject == nil && usesLiveStoreData && !isShowingProjectLoadingPlaceholder)

        HomeSelectorPillRowLayout(spacing: PocketIonSpacing.s8) {
            Menu {
                Button {
                    selectHomeProjectAfterMenuCollapse(
                        AntigravityCloudDetector.noProjectDisplayName,
                        workspaceUri: ""
                    )
                } label: {
                    if isNoProjectActive {
                        Label(lang.t("No Project", "无项目"), systemImage: "checkmark")
                    } else {
                        Label(lang.t("No Project", "无项目"), systemImage: "folder.badge.minus")
                    }
                }
                .accessibilityIdentifier("home-project-option-no-project")

                Divider()

                if projects.isEmpty && usesLiveStoreData {
                    Button {} label: {
                        Text(
                            (store.isSwitchingHost || store.isRefreshingSelectedHost)
                                ? lang.t("Syncing repositories...", "正在同步仓库...")
                                : lang.t("No repositories on \(selectedHostDisplayName)", "\(selectedHostDisplayName) 上暂无仓库")
                        )
                    }
                    .disabled(true)

                    Button {
                        Task {
                            _ = await store.refreshConversationsForHostScope(selectedHost, forceFullSync: true)
                        }
                    } label: {
                        Label(lang.t("Sync Repositories", "同步仓库"), systemImage: "arrow.clockwise")
                    }
                } else {
                    let localProjects = projects.filter { $0.runtime != .cloud }
                    let cloudProjects = projects.filter { $0.runtime == .cloud }
                    let duplicateLocalNames = DeviceGroupingHelper.duplicateLocalProjectNames(in: localProjects)
                    if !localProjects.isEmpty {
                        Section(lang.t("Local", "本地")) {
                            ForEach(localProjects) { proj in
                                let isDuplicate = duplicateLocalNames.contains(proj.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
                                let hostSuffix = isDuplicate ? DeviceGroupingHelper.cleanDeviceLabel(proj.hostName, fallback: "") : ""
                                let displayLabel = hostSuffix.isEmpty ? proj.name : "\(proj.name) · \(hostSuffix)"
                                Button {
                                    selectHomeProjectAfterMenuCollapse(proj.id, workspaceUri: proj.workspaceUri)
                                } label: {
                                    if proj.id == selectedProject?.id {
                                        Label(displayLabel, systemImage: "checkmark")
                                    } else {
                                        Label(displayLabel, systemImage: "folder")
                                    }
                                }
                            }
                        }
                    }
                    if !cloudProjects.isEmpty {
                        Section(lang.t("Cloud", "云端")) {
                            ForEach(cloudProjects) { proj in
                                Button {
                                    selectHomeProjectAfterMenuCollapse(proj.id, workspaceUri: proj.workspaceUri)
                                } label: {
                                    if proj.id == selectedProject?.id {
                                        Label(proj.name, systemImage: "checkmark")
                                    } else {
                                        Label(proj.name, systemImage: "cloud")
                                    }
                                }
                            }
                        }
                    }
                }
                Divider()
                Button {
                    onOpenNewProject()
                } label: {
                    Label(lang.t("New Project...", "新建项目..."), systemImage: "folder.badge.plus")
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(
                        systemName: selectedProject == nil
                            ? "folder.badge.minus"
                            : (isCloud ? "cloud.fill" : "folder")
                    )
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(
                        (selectedProject != nil && isCloud)
                            ? PocketIonAccentSlot.ionBlue.textColor
                            : AntigravityTheme.inkSecondary
                    )
                    .fixedSize()
                    Text(resolvedSelectedProjectTitle)
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize()
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(height: PocketIonMetrics.FilterPill.height)
                .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                .contentShape(Capsule())
            }
            .accessibilityValue(isCloud ? "cloud" : "local")
            .accessibilityIdentifier("home-project-selector")

            if let activeProject = selectedProject {
                let chipTitle = resolvedBranchChipTitle(for: activeProject)
                Button {
                    AntigravityHaptics.selection()
                    onOpenBranchPicker()
                } label: {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Image(systemName: "arrow.triangle.branch")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize()
                        Text(chipTitle)
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.tail)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize()
                    }
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .frame(height: PocketIonMetrics.FilterPill.height)
                    .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                    .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("home-branch-selector")
            }
        }
        .onDisappear {
            deferredProjectSelectTask?.cancel()
            deferredProjectSelectTask = nil
        }
    }
}

/// Lays out 1 or 2 horizontal selector capsules (workspace + branch) using
/// `BalancedPillWidthAllocation` so a long branch name never collapses the workspace pill.
private struct HomeSelectorPillRowLayout: Layout {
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

/// Isolated top Host Switcher `Menu` pill so unrelated `AgentsHomeViewController` updates
/// (conversation summaries, composer drafts, autocomplete geometry) never re-evaluate or diff
/// UIKit's `UIMenu` during Liquid Glass expand/collapse morph animations.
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

    private var isSelectedHostOnline: Bool { activeTargetSyncState != .unavailable }
    private var selectedHostDisplayName: String { store.selectedDeviceTitle(lang) }

    private var isConnectingToHost: Bool {
        if selectedHost == .antigravityCloud && store.activeHost.channel == .cloudRelay && store.isCloudOnline && !store.isCloudReauthRequired {
            return false
        }
        return !store.isVerificationMode
            && store.hasPairedBackend
            && store.isDeviceNetworkReachable
            && !store.isLiveBackendConnected
            && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting)
    }

    private var activeTargetSyncState: HostBusinessSyncState { store.displaySyncState(for: selectedHost) }

    private var hostSwitcherAccentSlot: PocketIonAccentSlot { store.selectedDeviceStatusSlot }

    private var hostSwitcherLabelText: String {
        if store.hasPairedBackend && !store.isDeviceNetworkReachable { return lang.t("No Network", "无网络") }
        let name = selectedHostDisplayName
        if isConnectingToHost || activeTargetSyncState == .fresh { return name }
        return "\(name) · \(activeTargetSyncState.hostStatusText(lang))"
    }

    private var hostSwitcherAccessibilityValue: String {
        if store.hasPairedBackend && !store.isDeviceNetworkReachable { return lang.t("No Network", "无网络") }
        if isConnectingToHost { return lang.t("Connecting", "连接中") }
        return activeTargetSyncState.hostStatusText(lang)
    }

    private var offlineMenuSummaryText: String? {
        guard !store.isVerificationMode, store.hasPairedBackend, !isSelectedHostOnline, !isConnectingToHost else {
            return nil
        }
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

    @ViewBuilder
    private func hostScopeMenuIcon(
        selectedSymbol: String,
        unselectedSymbol: String,
        isSelected: Bool
    ) -> some View {
        #if canImport(UIKit)
        if isSelected,
           let uiImage = DeviceStatusMenuIconRenderer.selectedSymbolImage(
               systemName: selectedSymbol,
               isDark: colorScheme == .dark,
               scale: displayScale
           ) {
            Image(uiImage: uiImage)
                .renderingMode(.original)
        } else {
            Image(systemName: isSelected ? selectedSymbol : unselectedSymbol)
        }
        #else
        Image(systemName: isSelected ? selectedSymbol : unselectedSymbol)
        #endif
    }

    @ViewBuilder
    private func deviceStatusMenuIcon(isOnline: Bool, isSelected: Bool, delayed: Bool = false) -> some View {
        #if canImport(UIKit)
        Image(
            uiImage: DeviceStatusMenuIconRenderer.image(
                isOnline: isOnline,
                isSelected: isSelected,
                delayed: delayed,
                isDark: colorScheme == .dark,
                scale: displayScale
            )
        )
        .renderingMode(.original)
        #else
        Image(systemName: isOnline ? "laptopcomputer" : "laptopcomputer.slash")
        #endif
    }

    /// Yields past UIKit's synchronous `UIMenu` tap callback without an artificial 140ms stall,
    /// delegating to a store-owned task so navigating away never drops the host switch.
    private func selectHostScopeAfterMenuCollapse(_ target: AgentsHostFilterScope) {
        guard store.selectedHostScope != target else { return }
        store.scheduleHostScopeSwitchFromMenu(target, entryPoint: .homeMenu)
    }

    var body: some View {
        Menu {
            if !store.hasPairedBackend {
                Section {
                    Button {
                        if let onOpenSettings {
                            onOpenSettings()
                        } else {
                            store.activeRoute = .pairingSettings
                        }
                    } label: {
                        Label(lang.t("Pair Mac / Cloud Host...", "配对 Mac / 云端主机..."), systemImage: "qrcode.viewfinder")
                    }
                }
            } else if !isSelectedHostOnline {
                Section {
                    if store.isCloudReauthRequired {
                        Button {
                            onOpenGoogleSignIn()
                        } label: {
                            Label(
                                lang.t("Sign in with Google", "重新登录 Google"),
                                systemImage: "person.crop.circle.badge.exclamationmark"
                            )
                        }
                    }
                    Button {
                        Task {
                            await store.reconnectNow(userInitiated: true)
                        }
                    } label: {
                        Label(
                            lang.t("Reconnect \(selectedHostDisplayName)", "重新连接 \(selectedHostDisplayName)"),
                            systemImage: "bolt.horizontal.circle"
                        )
                    }
                } header: {
                    if let offlineHint = offlineMenuSummaryText {
                        Text(offlineHint)
                    }
                }
            }

            Section {
                let isAllHostsSelected = isHostSelected(.allHosts)
                Button {
                    selectHostScopeAfterMenuCollapse(.allHosts)
                } label: {
                    Label {
                        Text(lang.t("All Hosts (Cloud & Local)", "全部主机（云端与本地）"))
                    } icon: {
                        hostScopeMenuIcon(
                            selectedSymbol: "square.stack.3d.up.fill",
                            unselectedSymbol: "square.stack.3d.up",
                            isSelected: isAllHostsSelected
                        )
                    }
                }
                .accessibilityAddTraits(isAllHostsSelected ? .isSelected : [])

                let isCloudSelected = isHostSelected(.antigravityCloud)
                Button {
                    selectHostScopeAfterMenuCollapse(.antigravityCloud)
                } label: {
                    Label {
                        Text(lang.t("Antigravity (Cloud)", "Antigravity（云端）"))
                    } icon: {
                        hostScopeMenuIcon(
                            selectedSymbol: "cloud.fill",
                            unselectedSymbol: "cloud",
                            isSelected: isCloudSelected
                        )
                    }
                }
                .accessibilityAddTraits(isCloudSelected ? .isSelected : [])

                if store.hasPairedBackend {
                    ForEach(pairedLocalHosts, id: \.instanceId) { host in
                        let target = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
                        let state = store.displaySyncState(for: target)
                        let online = state != .unavailable
                        let selected = isHostSelected(target)
                        let statusLabel = state.hostStatusText(lang)
                        let versionBadge = RemoteHostInstance.formatHostVersionBadge(host.version, language: lang)
                        let versionA11y = RemoteHostInstance.formatHostVersionAccessibilityLabel(host.version, language: lang)
                        let subtitleText = versionBadge.map { "\(statusLabel) · \($0)" } ?? statusLabel
                        Button {
                            selectHostScopeAfterMenuCollapse(target)
                        } label: {
                            Label {
                                Text(host.hostname)
                                Text(subtitleText)
                            } icon: {
                                deviceStatusMenuIcon(isOnline: online, isSelected: selected, delayed: state.isSyncDelayed)
                            }
                        }
                        .accessibilityLabel(
                            [host.hostname, statusLabel, versionA11y]
                                .compactMap { $0 }
                                .joined(separator: ", ")
                        )
                        .accessibilityAddTraits(selected ? .isSelected : [])
                    }
                } else {
                    let fallbackHostName = store.isVerificationMode
                        ? store.activeHost.hostname
                        : lang.t("Desktop", "桌面设备")
                    let fallbackTarget = AgentsHostFilterScope.localHost(id: store.activeHost.instanceId, name: fallbackHostName)
                    let selected = isHostSelected(fallbackTarget)
                    Button {
                        selectHostScopeAfterMenuCollapse(fallbackTarget)
                    } label: {
                        Label {
                            Text(fallbackHostName)
                        } icon: {
                            deviceStatusMenuIcon(isOnline: true, isSelected: selected)
                        }
                    }
                    .accessibilityLabel("\(fallbackHostName), \(lang.t("Online", "在线"))")
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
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
        .accessibilityLabel(hostSwitcherLabelText)
        .accessibilityIdentifier("host-switcher-pill")
        .accessibilityValue(hostSwitcherAccessibilityValue)
        .background(alignment: .center) {
            // Render the visual Liquid Glass capsule outside `Menu`'s `label:` so iOS 26+
            // keeps the pill compact around its text instead of stretching it across the
            // full center-slot anchor width.
            PocketIonGlassHostPillLabel(
                hostName: hostSwitcherLabelText,
                statusSlot: hostSwitcherAccentSlot,
                showsChevron: true,
                height: 40,
                isLoading: isConnectingToHost || store.isSwitchingHost || store.isVerifyingSelectedHost,
                isInteractive: false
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
                            .font(.system(size: 30, weight: .bold))
                            .foregroundStyle(AntigravityTheme.textPrimary.opacity(0.42))
                            .padding(.trailing, 4)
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
    @State private var isPullRefreshing: Bool = false
    @State private var renameTargetRow: DrawerConversationRow? = nil
    @State private var renameDraftTitle: String = ""
    @State private var deleteTargetRow: DrawerConversationRow? = nil
    // Copy feedback is routed to the app-level PocketIonToast host via store.postActionFeedback.
    @State private var stickyTracker = DrawerStickyTracker()
    @State private var preloadCoalescer = DrawerScrollPreloadCoalescer()
    @State private var sideEffectState = DrawerPanelSideEffectState()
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

    private struct DrawerConversationRow: Identifiable {
        let id: String
        let title: String
        let projectSlug: String
        let projectId: String?
        let projectDisplayName: String?
        let status: CortexStepStatus
        let isUnread: Bool
        let isPinned: Bool
        let isArchived: Bool
        let timestampLabel: String
        let isSelected: Bool
        var hasPendingInteraction: Bool = false
        var hasFailedSend: Bool = false
        var isRetryingSend: Bool = false
        var isBackgroundWorking: Bool = false
        var hasRunningSubagents: Bool = false
        var backgroundTaskCount: Int = 0

        var isActive: Bool {
            status == .inProgress
                || status == .pending
                || status == .waiting
                || isBackgroundWorking
                || hasRunningSubagents
        }

        var statusCategory: SidebarQuickStatusFilter? {
            SidebarTaskStatusHelper.classifyConversation(
                status: status,
                hasPendingInteraction: hasPendingInteraction,
                isUnread: isUnread,
                hasFailedSend: hasFailedSend,
                isRetryingSend: isRetryingSend,
                isBackgroundWorking: isBackgroundWorking,
                hasRunningSubagents: hasRunningSubagents
            )
        }

        var isRunningTask: Bool {
            statusCategory == .running
        }
    }

    private struct DrawerProjectGroup: Identifiable {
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
    }

    nonisolated private static func countStatuses(in rows: [DrawerConversationRow]) -> SidebarTaskStatusCounts {
        var failed = 0
        var running = 0
        var waiting = 0
        var unreadDone = 0
        for row in rows {
            switch row.statusCategory {
            case .failed: failed += 1
            case .running: running += 1
            case .waiting: waiting += 1
            case .unreadDone: unreadDone += 1
            case nil: break
            }
        }
        return SidebarTaskStatusCounts(
            runningCount: running,
            waitingCount: waiting,
            unreadDoneCount: unreadDone,
            failedCount: failed
        )
    }

    private struct DrawerSidebarSnapshot {
        let pinned: [DrawerConversationRow]
        let projects: [DrawerProjectGroup]
        let recents: [DrawerConversationRow]
        let flat: [DrawerConversationRow]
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
    }

    /// One row of the drawer's single flat `LazyVStack`. Nesting lazy stacks inside the outer one collapses
    /// SwiftUI lazy virtualization on iOS 18+ and blanks the viewport while scrolling long lists.
    private enum DrawerFlatEntry: Identifiable {
        case sectionSpacer(id: String, height: CGFloat)
        case pinnedHeader(isCollapsed: Bool, entryCount: Int, statusCounts: SidebarTaskStatusCounts)
        case pinnedConversation(DrawerConversationRow)
        case projectsSectionHeader(groupBy: DisplayGroupBy)
        case runtimeSectionHeader(
            sectionKey: String,
            title: String,
            isCloud: Bool,
            scope: AgentsHostFilterScope,
            accessibilityId: String,
            topPadding: CGFloat
        )
        case projectHeader(
            group: DrawerProjectGroup,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isLastInRuntimeSection: Bool
        )
        case projectConversation(
            row: DrawerConversationRow,
            projectId: String,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isLastInRuntimeSection: Bool
        )
        case flatConversation(DrawerConversationRow)
        case recentsHeader(groupId: String, displayName: String, count: Int, statusCounts: SidebarTaskStatusCounts, isCollapsed: Bool)
        case recentsConversation(DrawerConversationRow)

        var id: String {
            switch self {
            case .sectionSpacer(let id, _):
                return id
            case .pinnedHeader:
                return "section-pinned"
            case .pinnedConversation(let row):
                return "pinned-conv-\(row.id)"
            case .projectsSectionHeader:
                return "section-projects"
            case .runtimeSectionHeader(let sectionKey, _, _, _, _, _):
                return "runtime-header-\(sectionKey)"
            case .projectHeader(let group, _, let isPinnedGroup, _):
                return (isPinnedGroup ? "pinned-proj-header-" : "proj-header-") + group.id
            case .projectConversation(let row, let projectId, _, let isPinnedGroup, _):
                return (isPinnedGroup ? "pinned-proj-conv-" : "proj-conv-") + "\(projectId)-\(row.id)"
            case .flatConversation(let row):
                return "flat-conv-\(row.id)"
            case .recentsHeader:
                return "section-recents"
            case .recentsConversation(let row):
                return "recents-conv-\(row.id)"
            }
        }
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

        func appendProjectGroup(
            _ group: DrawerProjectGroup,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isLastProjectInRuntimeSection: Bool
        ) {
            let isCollapsed = searchQuery.isEmpty
                && store.isProjectCollapsed(group.id)
            let hasVisibleRows = !isCollapsed && !group.conversations.isEmpty
            let headerIndex = entries.count
            entries.append(
                .projectHeader(
                    group: group,
                    nestedUnderRuntime: nestedUnderRuntime,
                    isPinnedGroup: isPinnedGroup,
                    isLastInRuntimeSection: isLastProjectInRuntimeSection && !hasVisibleRows
                )
            )
            guard hasVisibleRows else { return }
            for (rowIndex, row) in group.conversations.enumerated() {
                entries.append(
                    .projectConversation(
                        row: row,
                        projectId: group.id,
                        nestedUnderRuntime: nestedUnderRuntime,
                        isPinnedGroup: isPinnedGroup,
                        isLastInRuntimeSection: isLastProjectInRuntimeSection && rowIndex == group.conversations.count - 1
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
                for row in pinnedRows {
                    entries.append(.pinnedConversation(row))
                }
                for group in pinnedProjectGroups {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: false,
                        isPinnedGroup: true,
                        isLastProjectInRuntimeSection: false
                    )
                }
            }
            // The gap before `Projects` belongs to `Pinned` so the next header pushes the sticky one out (Android parity).
            entries.append(.sectionSpacer(id: "spacer-before-projects", height: 18))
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
            entries.append(.sectionSpacer(id: "spacer-before-projects", height: 12))
        }

        let projectsHeaderIndex = entries.count
        entries.append(.projectsSectionHeader(groupBy: groupBy))

        // Project Groups & Conversations honoring DisplayOptions.groupBy:
        // - `.project` (default): flat project list with leading Local/Cloud icon, no Device section headers
        // - `.host`: grouped by concrete paired device (`MacBook Pro`, `Mac mini`, `Cloud`) with vertical guide line & nested indentation
        // - `.none`: flat sorted conversation list without project or device grouping
        switch groupBy {
        case .project:
            for group in unpinnedProjects {
                appendProjectGroup(
                    group,
                    nestedUnderRuntime: false,
                    isPinnedGroup: false,
                    isLastProjectInRuntimeSection: false
                )
            }
        case .host:
            let localGroups = unpinnedProjects.filter { !$0.isCloud }
            let cloudGroups = unpinnedProjects.filter { $0.isCloud }

            // Partition local projects into per-device sections preserving first-appearance order.
            // One Mac can list both instance-tagged projects and legacy untagged (host name only)
            // projects. Fold an untagged project into the tagged device with the same host name so
            // the drawer never shows that Mac twice (same rule as the store's single-host unification).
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

            let isSingleLocalDevice = deviceOrder.count <= 1
            for (sectionIndex, hostKey) in deviceOrder.enumerated() {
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
                let accessibilityId = isSingleLocalDevice
                    ? "sidebar-projects-section-local"
                    : "sidebar-projects-section-host-\(DeviceGroupingHelper.sanitizeTagSegment(hostKey))"
                entries.append(
                    .runtimeSectionHeader(
                        sectionKey: isSingleLocalDevice ? "local" : "host-\(DeviceGroupingHelper.sanitizeTagSegment(hostKey))",
                        title: title,
                        isCloud: false,
                        scope: hostScope,
                        accessibilityId: accessibilityId,
                        topPadding: sectionIndex == 0 ? 6 : 12
                    )
                )
                for (index, group) in groupsInDevice.enumerated() {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: true,
                        isPinnedGroup: false,
                        isLastProjectInRuntimeSection: index == groupsInDevice.count - 1
                    )
                }
            }

            if !cloudGroups.isEmpty {
                entries.append(
                    .runtimeSectionHeader(
                        sectionKey: "cloud",
                        title: DeviceGroupingHelper.deviceSectionTitle(isCloud: true, hostName: nil, language: lang),
                        isCloud: true,
                        scope: .antigravityCloud,
                        accessibilityId: "sidebar-projects-section-cloud",
                        topPadding: deviceOrder.isEmpty ? 6 : 12
                    )
                )
                for (index, group) in cloudGroups.enumerated() {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: true,
                        isPinnedGroup: false,
                        isLastProjectInRuntimeSection: index == cloudGroups.count - 1
                    )
                }
            }
        case .none:
            for row in flatRows {
                entries.append(.flatConversation(row))
            }
        }

        if hasRecentsSection {
            entries.append(.sectionSpacer(id: "spacer-before-recents", height: 20))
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
                for row in recentsRows {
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
                projects: projectRanges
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
        let currentLang = lang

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
                        timestampLabel: AppLocalizationFormatter.localizeRelativeTime("1h", language: currentLang),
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
                    timestampLabel: "",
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
                    timestampLabel: "",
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
                    timestampLabel: AppLocalizationFormatter.localizeRelativeTime("4h", language: currentLang),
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
                    timestampLabel: AppLocalizationFormatter.localizeRelativeTime("1d", language: currentLang),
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
                    timestampLabel: "",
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
                    timestampLabel: AppLocalizationFormatter.localizeRelativeTime("2d", language: currentLang),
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
                timestampLabel: AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: currentLang),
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

    private func copyTextWithToast(_ value: String, label: String) {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = trimmed
        #endif
        store.postActionFeedback(
            ActionFeedback(
                kind: .general,
                textEn: "Copied \(label)",
                textZh: "已复制\(label)",
                tone: .success
            )
        )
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
            // Drawer Top Bar (Board 020: 30×30 brand squircle + "PocketIon" + 40×40 circular glass Search)
            HStack(spacing: PocketIonSpacing.s10) {
                Button {
                    dismissDrawer()
                } label: {
                    HStack(spacing: PocketIonSpacing.s10) {
                        AntigravityBrandVectorBadge(size: 30, cornerRadius: 8)

                        Text("PocketIon")
                            .font(.system(size: 18, weight: .bold))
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

                PocketIonSheetNestedIconButton(
                    systemImage: "magnifyingglass",
                    diameter: 40,
                    iconSize: 16,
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
            .padding(.top, PocketIonSpacing.s8)
            .padding(.bottom, PocketIonSpacing.s4)

            if isSearchExpanded {
                HStack(spacing: PocketIonSpacing.s8) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: PocketIonMetrics.IconSize.inline + 1, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    TextField(lang.t("Search chats & projects", "搜索对话与项目"), text: $searchQuery)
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
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(height: 38)
                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s8)
            }

            let persistentEntry = (!pauseSnapshotUpdates && shouldDeferLiveSnapshot)
                ? Self.cachedPersistentSnapshot(for: store)
                : nil
            let sections: DrawerSidebarSnapshot = {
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

            // Fixed Primary Action & Navigation Section (Board 020: uniform 50pt rows, 34×28 tinted capsule badges).
            VStack(spacing: PocketIonSpacing.s2) {
                drawerPrimaryNavRow(
                    icon: "plus",
                    slot: .neutral,
                    title: lang.t("New conversation", "新建对话"),
                    isEmphasized: true,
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
                    icon: "clock.fill",
                    slot: .violet,
                    title: lang.t("Automations", "自动化"),
                    isEmphasized: false,
                    testId: "drawer-nav-automations",
                    trailing: {
                        DrawerNavCountBadgeView(store: store, kind: .automations)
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
                    icon: "puzzlepiece.extension.fill",
                    slot: .cyan,
                    title: lang.t("Plugins", "插件"),
                    isEmphasized: false,
                    testId: "drawer-nav-customizations",
                    trailing: {
                        DrawerNavCountBadgeView(store: store, kind: .plugins)
                    }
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
            .padding(.horizontal, PocketIonSpacing.s8)
            .padding(.top, PocketIonSpacing.s2)
            .padding(.bottom, PocketIonSpacing.s8)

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

            // Single flat LazyVStack (zero nested LazyVStacks) to avoid SwiftUI iOS 18+/26 lazy virtualization
            // collapse / blank-viewport bugs while scrolling long lists. Sticky headers track per-row frames.
            ScrollViewReader { scrollProxy in
                ScrollView(.vertical, showsIndicators: false) {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(flatLayout.entries) { entry in
                            drawerFlatEntryView(
                                entry,
                                scrollResetKey: drawerScrollResetKey
                            )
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

                    let trimmedDrawerSearchQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !hasAnyVisibleDrawerContent && !trimmedDrawerSearchQuery.isEmpty {
                        VStack(spacing: 10) {
                            Image(systemName: "magnifyingglass")
                                .font(.system(size: 22, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textMuted)
                            Text(
                                lang.t(
                                    "No results for \"\(trimmedDrawerSearchQuery)\"",
                                    "未找到与“\(trimmedDrawerSearchQuery)”匹配的内容"
                                )
                            )
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 16)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 36)
                        .accessibilityIdentifier("sidebar-empty-search-state")
                    } else if !hasAnyVisibleDrawerContent && trimmedDrawerSearchQuery.isEmpty && (isPullRefreshing || store.isDrawerSyncing) {
                        if !isPullRefreshing {
                            VStack(spacing: 10) {
                                ProgressView()
                                    .tint(AntigravityTheme.accentPeriwinkle)
                                Text(lang.t("Loading conversations...", "正在加载对话..."))
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 36)
                            .accessibilityElement(children: .combine)
                            .accessibilityIdentifier("sidebar-loading-state")
                        }
                    } else if !hasAnyVisibleDrawerContent && trimmedDrawerSearchQuery.isEmpty && (store.displayOptions.archivedOnly || store.displayOptions.filterScopeLabel != "All conversations") {
                        VStack(spacing: 10) {
                            Image(systemName: store.displayOptions.archivedOnly ? "archivebox" : "line.3.horizontal.decrease.circle")
                                .font(.system(size: 22, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textMuted)
                            Text(
                                store.displayOptions.archivedOnly
                                    ? lang.t("No archived conversations", "暂无已归档对话")
                                    : lang.t("No matching conversations", "暂无符合条件的对话")
                            )
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            Button {
                                store.updateDisplayOptions {
                                    $0.archivedOnly = false
                                    $0.filterScopeLabel = "All conversations"
                                }
                            } label: {
                                Text(lang.t("Show all conversations", "显示全部对话"))
                                    .font(.system(size: 13.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 7)
                                    .background(
                                        Capsule()
                                            .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                                    )
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-sidebar-clear-filter")
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 36)
                        .accessibilityIdentifier("sidebar-empty-filter-state")
                    }
                }
                .padding(.bottom, 16)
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
                    tier1Content: { section in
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
                                isSticky: true
                            )
                        case .recents:
                            drawerRecentsSectionHeader(
                                recentsGroupId: recentsGroupId,
                                recentsDisplayName: recentsDisplayName,
                                recentsCount: recentsRows.count,
                                recentsStatusCounts: recentsStatusCounts,
                                isRecentsCollapsed: isRecentsCollapsed,
                                isSticky: true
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
                                isSticky: true
                            )
                            .overlay(alignment: .leading) {
                                if isNested {
                                    Rectangle()
                                        .fill(AntigravityTheme.cardBorder)
                                        .frame(width: 1)
                                        .padding(.leading, 25.5)
                                        .allowsHitTesting(false)
                                }
                            }
                        }
                    }
                )
            }
            }

            // Bottom Pinned Settings Footer (Board 020: 50pt row, 34×28 Neutral gear badge + leaf-isolated active host status)
            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            Button {
                AntigravityHaptics.selection()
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

                    Text(lang.t("Settings", "设置"))
                        .pocketIonFont(.callout, maxPointSize: 19)
                        .fontWeight(.medium)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    Spacer(minLength: PocketIonSpacing.s8)

                    DrawerFooterHostStatusView(store: store)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .frame(maxWidth: .infinity, minHeight: 50)
                .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.82))
            .accessibilityIdentifier(PocketIonAccessibilityID.Home.drawerNavSettings)
        }
        .background(AntigravityTheme.surfaceSheet.ignoresSafeArea())
        .overlay(alignment: .trailing) {
            Rectangle()
                .fill(AntigravityTheme.cardBorder)
                .frame(width: trailingHairlineWidth)
                .ignoresSafeArea(edges: .vertical)
        }
        .ignoresSafeArea(.keyboard, edges: .bottom)

        .alert(
            lang.t("Rename Conversation", "重命名会话"),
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
            TextField(lang.t("Conversation name", "会话名称"), text: $renameDraftTitle)
            Button(lang.t("Cancel", "取消"), role: .cancel) {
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
        .alert(
            lang.t("Delete Conversation?", "删除此会话？"),
            isPresented: Binding(
                get: { deleteTargetRow != nil },
                set: { presented in
                    if !presented { deleteTargetRow = nil }
                }
            ),
            presenting: deleteTargetRow
        ) { target in
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                deleteTargetRow = nil
            }
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteCascade(target.id)
                deleteTargetRow = nil
            }
        } message: { target in
            Text(
                lang.t(
                    "\"\(target.title)\" will be permanently deleted.",
                    "“\(target.title)”将被永久删除，无法恢复。"
                )
            )
        }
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
                scheduleDrawerOpenSideEffects(includeOfflineRecovery: true)
            } else {
                sideEffectState.openSideEffectTask?.cancel()
                sideEffectState.openSideEffectTask = nil
                preloadCoalescer.reset()
                stickyTracker.reset()
            }
        }
        .onDisappear {
            sideEffectState.openSideEffectTask?.cancel()
            sideEffectState.openSideEffectTask = nil
            sideEffectState.copiedFeedbackTask?.cancel()
            sideEffectState.copiedFeedbackTask = nil
            sideEffectState.prewarmSnapshotTask?.cancel()
            sideEffectState.prewarmSnapshotTask = nil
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

    @ViewBuilder
    private func drawerCollapsedStatusSignals(
        counts: SidebarTaskStatusCounts,
        idPrefix: String,
        idSuffix: String = ""
    ) -> some View {
        if counts.hasAny {
            let suffix = idSuffix.isEmpty ? "" : "-\(idSuffix)"
            HStack(spacing: 8) {
                if counts.failedCount > 0 {
                    HStack(spacing: 3.5) {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 6, height: 6)
                        Text("\(counts.failedCount)")
                            .font(.system(size: 12, weight: .medium).monospacedDigit())
                            .foregroundStyle(AntigravityTheme.statusError)
                    }
                    .fixedSize()
                    .accessibilityElement(children: .combine)
                    .accessibilityLabel(
                        counts.failedCount == 1
                            ? lang.t("1 failed send", "1 条发送失败")
                            : lang.t("\(counts.failedCount) failed sends", "\(counts.failedCount) 条发送失败")
                    )
                    .accessibilityIdentifier("\(idPrefix)-failed\(suffix)")
                }
                if counts.waitingCount > 0 {
                    HStack(spacing: 3.5) {
                        Circle()
                            .fill(AntigravityTheme.statusWaiting)
                            .frame(width: 6, height: 6)
                        Text("\(counts.waitingCount)")
                            .font(.system(size: 12, weight: .medium).monospacedDigit())
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                    }
                    .fixedSize()
                    .accessibilityElement(children: .combine)
                    .accessibilityLabel(
                        counts.waitingCount == 1
                            ? lang.t("1 task needs confirmation", "1 个任务待确认")
                            : lang.t("\(counts.waitingCount) tasks need confirmation", "\(counts.waitingCount) 个任务待确认")
                    )
                    .accessibilityIdentifier("\(idPrefix)-waiting\(suffix)")
                }
                if counts.runningCount > 0 {
                    HStack(spacing: 3.5) {
                        Circle()
                            .fill(AntigravityTheme.statusRunning)
                            .frame(width: 6, height: 6)
                        Text("\(counts.runningCount)")
                            .font(.system(size: 12, weight: .medium).monospacedDigit())
                            .foregroundStyle(AntigravityTheme.statusRunning)
                    }
                    .fixedSize()
                    .accessibilityElement(children: .combine)
                    .accessibilityLabel(
                        counts.runningCount == 1
                            ? lang.t("1 running task", "1 个任务运行中")
                            : lang.t("\(counts.runningCount) running tasks", "\(counts.runningCount) 个任务运行中")
                    )
                    .accessibilityIdentifier("\(idPrefix)-running\(suffix)")
                }
                if counts.unreadDoneCount > 0 {
                    HStack(spacing: 3.5) {
                        Circle()
                            .fill(AntigravityTheme.statusDone)
                            .frame(width: 6, height: 6)
                        Text("\(counts.unreadDoneCount)")
                            .font(.system(size: 12, weight: .medium).monospacedDigit())
                            .foregroundStyle(AntigravityTheme.statusDone)
                    }
                    .fixedSize()
                    .accessibilityElement(children: .combine)
                    .accessibilityLabel(
                        counts.unreadDoneCount == 1
                            ? lang.t("1 newly completed task", "1 个新完成任务")
                            : lang.t("\(counts.unreadDoneCount) newly completed tasks", "\(counts.unreadDoneCount) 个新完成任务")
                    )
                    .accessibilityIdentifier("\(idPrefix)-done\(suffix)")
                }
            }
            .padding(.trailing, 2)
            .fixedSize()
        }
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
            AntigravityHaptics.selection()
            let collapsing = !isPinnedCollapsed
            store.togglePinnedSectionCollapsedPersisted()
            if collapsing && isSticky {
                onCollapseFromSticky?()
            }
        }
        return HStack(spacing: 2) {
            Button(action: toggleAction) {
                HStack(spacing: 6) {
                    Text(pinnedLabel)
                        .pocketIonFont(.eyebrow, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    if isPinnedCollapsed {
                        Text("\(pinnedEntryCount)")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                            .fixedSize()
                            .accessibilityIdentifier(isSticky ? "sticky-sidebar-pinned-collapsed-count" : "sidebar-pinned-collapsed-count")
                    }
                    Spacer(minLength: 6)
                    if isPinnedCollapsed {
                        drawerCollapsedStatusSignals(
                            counts: pinnedStatusCounts,
                            idPrefix: isSticky ? "sticky-sidebar-pinned-collapsed" : "sidebar-pinned-collapsed"
                        )
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 34, maxHeight: 34, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(isPinnedCollapsed ? lang.t("Collapsed", "已收起") : lang.t("Expanded", "已展开"))
            .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-pinned" : "sidebar-section-pinned")

            Button(action: toggleAction) {
                Image(systemName: "chevron.right")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
                    .rotationEffect(.degrees(isPinnedCollapsed ? 0 : 90))
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.16), value: isPinnedCollapsed)
                    .frame(width: 34, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPinnedCollapsed ? lang.t("Expand \(pinnedLabel)", "展开 \(pinnedLabel)") : lang.t("Collapse \(pinnedLabel)", "收起 \(pinnedLabel)"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-pinned" : "btn-toggle-pinned")
        }
        .frame(height: 34)
        .padding(.leading, 18)
        .padding(.trailing, 10)
        .padding(.top, 8)
        .padding(.bottom, 4)
    }

    private func drawerProjectsSectionHeader(
        groupBy: DisplayGroupBy,
        isSticky: Bool
    ) -> some View {
        HStack(spacing: 8) {
            Text(groupBy == .none ? lang.t("Conversations", "对话") : lang.t("Projects", "项目"))
                .pocketIonFont(.eyebrow, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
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
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 34, height: 34)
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
                Image(systemName: "folder.badge.plus")
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 34, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("New project", "新建项目"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-new-project" : "btn-new-project")
        }
        .padding(.leading, 18)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
    }

    private func drawerRecentsSectionHeader(
        recentsGroupId: String,
        recentsDisplayName: String,
        recentsCount: Int,
        recentsStatusCounts: SidebarTaskStatusCounts = .empty,
        isRecentsCollapsed: Bool,
        isSticky: Bool
    ) -> some View {
        let toggleAction: () -> Void = {
            store.toggleProjectCollapsedPersisted(recentsGroupId)
        }
        return HStack(spacing: 2) {
            Button(action: toggleAction) {
                HStack(spacing: 6) {
                    Text(recentsDisplayName)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    if isRecentsCollapsed {
                        Text("\(recentsCount)")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                            .fixedSize()
                            .accessibilityIdentifier(isSticky ? "sticky-project-collapsed-count-\(recentsGroupId)" : "project-collapsed-count-\(recentsGroupId)")
                    }
                    Spacer(minLength: 6)
                    if isRecentsCollapsed {
                        drawerCollapsedStatusSignals(
                            counts: recentsStatusCounts,
                            idPrefix: isSticky ? "sticky-project-collapsed" : "project-collapsed",
                            idSuffix: recentsGroupId
                        )
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 34, maxHeight: 34, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-recents" : "project-header-\(recentsGroupId)")
            .contentShape(
                .contextMenuPreview,
                RoundedRectangle(cornerRadius: 12, style: .continuous)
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
                    Label(lang.t("New Conversation", "新建对话"), systemImage: "plus.bubble")
                }
            } preview: {
                CompactContextPreviewCard(
                    title: recentsDisplayName,
                    subtitle: lang.t("\(recentsCount) conversations", "\(recentsCount) 个对话"),
                    systemImage: "clock.fill",
                    accentSlot: .neutral
                )
            }

            Button(action: toggleAction) {
                Image(systemName: "chevron.right")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
                    .rotationEffect(.degrees(isRecentsCollapsed ? 0 : 90))
                    .animation(reduceMotion ? nil : .easeOut(duration: 0.16), value: isRecentsCollapsed)
                    .frame(width: 32, height: 34)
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
                Image(systemName: "plus")
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 36, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-btn-add-conv-\(recentsGroupId)" : "btn-add-conv-\(recentsGroupId)")
        }
        .padding(.leading, 18)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
    }

    private func drawerRuntimeSectionHeader(
        title: String,
        isCloud: Bool,
        scope: AgentsHostFilterScope,
        accessibilityId: String,
        topPadding: CGFloat
    ) -> some View {
        let state = store.displaySyncState(for: scope)
        let iconTint = state.hostStatusSlot(cloud: isCloud).swatchColor
        let textTint = isCloud ? AntigravityTheme.accentPeriwinkle.opacity(0.92) : AntigravityTheme.textSecondary
        return HStack(spacing: 6) {
            Image(systemName: isCloud ? "cloud.fill" : "laptopcomputer")
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(iconTint)
                .frame(width: 16)
            Text(title)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(textTint)
                .lineLimit(1)
                .truncationMode(.tail)
            if state != .fresh {
                Text(state.hostStatusText(lang))
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(iconTint)
                    .fixedSize()
            }
            Spacer(minLength: 4)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(accessibilityId)
        .padding(.leading, 18)
        .padding(.trailing, 14)
        .padding(.top, topPadding)
        .padding(.bottom, 3)
    }

    @ViewBuilder
    private func drawerFlatEntryView(
        _ entry: DrawerFlatEntry,
        scrollResetKey: String
    ) -> some View {
        switch entry {
        case .sectionSpacer(let id, let height):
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

        case .pinnedHeader(let isCollapsed, let entryCount, let statusCounts):
            drawerPinnedSectionHeader(
                isPinnedCollapsed: isCollapsed,
                pinnedEntryCount: entryCount,
                pinnedStatusCounts: statusCounts,
                isSticky: false
            )
            .modifier(
                DrawerStickyHeaderBoundsModifier(
                    entryId: entry.id,
                    coordinateSpaceName: Self.drawerContentCoordinateSpace,
                    tracker: stickyTracker,
                    sectionKind: .pinned,
                    resetKey: scrollResetKey
                )
            )

        case .pinnedConversation(let row):
            drawerConversationItem(row, indentLevel: 0)
                .padding(.top, 2)
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }

        case .projectsSectionHeader(let groupBy):
            drawerProjectsSectionHeader(
                groupBy: groupBy,
                isSticky: false
            )
                .modifier(
                    DrawerStickyHeaderBoundsModifier(
                        entryId: entry.id,
                        coordinateSpaceName: Self.drawerContentCoordinateSpace,
                        tracker: stickyTracker,
                        sectionKind: .projects,
                        resetKey: scrollResetKey
                    )
                )

        case .runtimeSectionHeader(_, let title, let isCloud, let scope, let accessibilityId, let topPadding):
            drawerRuntimeSectionHeader(
                title: title,
                isCloud: isCloud,
                scope: scope,
                accessibilityId: accessibilityId,
                topPadding: topPadding
            )
                .padding(.top, 2)
                .modifier(
                    DrawerStickyHeaderBoundsModifier(
                        entryId: entry.id,
                        coordinateSpaceName: Self.drawerContentCoordinateSpace,
                        tracker: stickyTracker,
                        resetKey: scrollResetKey
                    )
                )

        case .projectHeader(let group, let nestedUnderRuntime, let isPinnedGroup, let isLastInRuntimeSection):
            drawerProjectGroupHeaderRow(
                group,
                nestedUnderRuntime: nestedUnderRuntime,
                isPinnedGroup: isPinnedGroup,
                isSticky: false
            )
            .padding(.top, 2)
            .overlay(alignment: .leading) {
                if nestedUnderRuntime {
                    drawerRuntimeGuideLine(isLastInRuntimeSection: isLastInRuntimeSection)
                }
            }
            .modifier(
                DrawerStickyHeaderBoundsModifier(
                    entryId: entry.id,
                    coordinateSpaceName: Self.drawerContentCoordinateSpace,
                    tracker: stickyTracker,
                    projectId: group.id,
                    resetKey: scrollResetKey
                )
            )

        case .projectConversation(let row, _, let nestedUnderRuntime, _, let isLastInRuntimeSection):
            drawerConversationItem(row, indentLevel: nestedUnderRuntime ? 2 : 1)
                .padding(.top, 2)
                .overlay(alignment: .leading) {
                    if nestedUnderRuntime {
                        drawerRuntimeGuideLine(isLastInRuntimeSection: isLastInRuntimeSection)
                    }
                }
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }

        case .flatConversation(let row):
            drawerConversationItem(row, indentLevel: 0)
                .padding(.top, 2)
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }

        case .recentsHeader(let groupId, let displayName, let count, let statusCounts, let isCollapsed):
            drawerRecentsSectionHeader(
                recentsGroupId: groupId,
                recentsDisplayName: displayName,
                recentsCount: count,
                recentsStatusCounts: statusCounts,
                isRecentsCollapsed: isCollapsed,
                isSticky: false
            )
            .modifier(
                DrawerStickyHeaderBoundsModifier(
                    entryId: entry.id,
                    coordinateSpaceName: Self.drawerContentCoordinateSpace,
                    tracker: stickyTracker,
                    sectionKind: .recents,
                    resetKey: scrollResetKey
                )
            )

        case .recentsConversation(let row):
            drawerConversationItem(row, indented: false)
                .padding(.top, 2)
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }
        }
    }

    /// Per-row segment of the `.host` grouping tree guide, so the flat list needs no runtime container view.
    private func drawerRuntimeGuideLine(isLastInRuntimeSection: Bool) -> some View {
        Rectangle()
            .fill(AntigravityTheme.cardBorder)
            .frame(width: 1)
            .padding(.leading, 25.5)
            .padding(.bottom, isLastInRuntimeSection ? 6 : 0)
            .allowsHitTesting(false)
    }

    private func drawerProjectGroupHeaderRow(
        _ group: DrawerProjectGroup,
        nestedUnderRuntime: Bool,
        isPinnedGroup: Bool,
        isSticky: Bool
    ) -> some View {
        let isCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(group.id)
        let isProjectPinned = isPinnedGroup || store.isProjectPinned(group.id)
        let leadingIconName: String = {
            if nestedUnderRuntime {
                return "folder"
            }
            return group.isCloud ? "cloud" : "folder"
        }()
        let leadingIconTint: Color = group.isCloud
            ? PocketIonAccentSlot.ionBlue.textColor
            : AntigravityTheme.inkSecondary
        let showSublineHost = !nestedUnderRuntime && !group.isCloud && group.showHostDisambiguation
        let cleanHostSubline = showSublineHost
            ? DeviceGroupingHelper.cleanDeviceLabel(group.hostName, fallback: "")
            : ""
        return HStack(spacing: 2) {
            Button {
                if !group.conversations.isEmpty {
                    store.toggleProjectCollapsedPersisted(group.id)
                } else if let onSelectProject {
                    onSelectProject(group.id)
                } else {
                    store.isSidebarPresented = false
                    store.selectProject(group.id)
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s10) {
                    Image(systemName: leadingIconName)
                        .font(.system(size: PocketIonMetrics.IconSize.row, weight: .regular))
                        .foregroundStyle(leadingIconTint)
                        .frame(width: 22)
                    VStack(alignment: .leading, spacing: 1) {
                        HStack(spacing: 6) {
                            Text(group.displayName)
                                .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                                .truncationMode(.tail)
                            if isPinnedGroup {
                                Image(systemName: "pin.fill")
                                    .font(.system(size: 10.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .accessibilityIdentifier(isSticky ? "sticky-project-pinned-badge-\(group.id)" : "project-pinned-badge-\(group.id)")
                            }
                            if isCollapsed && !group.conversations.isEmpty {
                                Text("\(group.conversations.count)")
                                    .pocketIonFont(.caption1, maxPointSize: 14)
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                                    .padding(.horizontal, PocketIonSpacing.s6)
                                    .padding(.vertical, PocketIonSpacing.s2)
                                    .background(
                                        Capsule()
                                            .fill(AntigravityTheme.surfaceWell)
                                    )
                                    .fixedSize()
                                    .accessibilityIdentifier(isSticky ? "sticky-project-collapsed-count-\(group.id)" : "project-collapsed-count-\(group.id)")
                            }
                        }
                        if !cleanHostSubline.isEmpty {
                            Text(cleanHostSubline)
                                .pocketIonFont(.caption2, maxPointSize: 14)
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .lineLimit(1)
                                .truncationMode(.tail)
                                .accessibilityIdentifier(isSticky ? "sticky-project-host-subline-\(group.id)" : "project-host-subline-\(group.id)")
                        }
                    }
                    Spacer(minLength: 6)
                    if isCollapsed && !group.conversations.isEmpty {
                        drawerCollapsedStatusSignals(
                            counts: group.statusCounts,
                            idPrefix: isSticky ? "sticky-project-collapsed" : "project-collapsed",
                            idSuffix: group.id
                        )
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 40, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(group.isCloud ? "cloud" : "local")
            .accessibilityIdentifier(isSticky ? "sticky-project-header-\(group.id)" : "project-header-\(group.id)")
            .contentShape(
                .contextMenuPreview,
                RoundedRectangle(cornerRadius: 12, style: .continuous)
            )
            .contextMenu {
                Button {
                    withAnimation(.snappy(duration: 0.2)) {
                        store.toggleProjectPinnedPersisted(group.id)
                    }
                } label: {
                    Label(
                        isProjectPinned ? lang.t("Unpin Project", "取消置顶项目") : lang.t("Pin Project", "置顶项目"),
                        systemImage: isProjectPinned ? "pin.slash" : "pin"
                    )
                }

                Button {
                    copyTextWithToast(group.displayName, label: lang.t("project name", "项目名称"))
                } label: {
                    Label(lang.t("Copy Project Name", "复制项目名称"), systemImage: "doc.on.doc")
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
                    Label(lang.t("New Conversation in Project", "在项目中新建会话"), systemImage: "plus.bubble")
                }

                Button {
                    if let onOpenProjectCustomizations {
                        onOpenProjectCustomizations(group.id)
                    } else {
                        store.isSidebarPresented = false
                        store.openProjectCustomizations(projectId: group.id)
                    }
                } label: {
                    Label(lang.t("Project Rules & Skills", "项目规则与技能"), systemImage: "doc.text")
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

            if !group.conversations.isEmpty {
                Button {
                    store.toggleProjectCollapsedPersisted(group.id)
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .rotationEffect(.degrees(isCollapsed ? 0 : 90))
                        .animation(reduceMotion ? nil : .easeOut(duration: 0.16), value: isCollapsed)
                        .frame(width: 32, height: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isCollapsed ? lang.t("Expand \(group.displayName)", "展开 \(group.displayName)") : lang.t("Collapse \(group.displayName)", "收起 \(group.displayName)"))
                .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-project-\(group.id)" : "btn-toggle-project-\(group.id)")
            }

            Button {
                if let onOpenConversation {
                    onOpenConversation("new-\(group.id)")
                } else {
                    store.isSidebarPresented = false
                    _ = store.createConversationInProject(group.id)
                }
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 36, height: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-btn-add-conv-\(group.id)" : "btn-add-conv-\(group.id)")
        }
        .padding(.leading, nestedUnderRuntime ? 36 : 18)
        .padding(.trailing, 10)
        .padding(.vertical, 2)
    }

    private func drawerPrimaryNavRow<Trailing: View>(
        icon: String,
        slot: PocketIonAccentSlot,
        title: String,
        isEmphasized: Bool,
        testId: String,
        @ViewBuilder trailing: () -> Trailing,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(systemName: icon, slot: slot)

                Text(title)
                    .pocketIonFont(isEmphasized ? .calloutSemibold : .callout, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                Spacer(minLength: PocketIonSpacing.s8)

                trailing()
            }
            .padding(.horizontal, PocketIonSpacing.s10)
            .frame(maxWidth: .infinity, minHeight: 50)
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.80))
        .accessibilityIdentifier(testId)
    }

    private func drawerConversationItem(_ row: DrawerConversationRow, indented: Bool) -> some View {
        drawerConversationItem(row, indentLevel: indented ? 1 : 0)
    }

    private func drawerConversationPreviewCard(for row: DrawerConversationRow) -> some View {
        let summary = store.summaries.first(where: { $0.cascadeId == row.id })
        let dotColor: Color? = {
            if row.hasPendingInteraction || row.status == .waiting || row.status == .blocked {
                return PocketIonAccentSlot.amber.swatchColor
            }
            if row.status == .inProgress || row.status == .pending || row.isBackgroundWorking || row.hasRunningSubagents {
                return PocketIonAccentSlot.ionBlue.swatchColor
            }
            if row.hasFailedSend || row.status == .error {
                return PocketIonAccentSlot.coral.swatchColor
            }
            return row.isUnread ? PocketIonAccentSlot.emerald.swatchColor : nil
        }()
        var metaParts: [String] = []
        if let projectName = row.projectDisplayName, !projectName.isEmpty {
            metaParts.append(projectName)
        }
        if row.hasPendingInteraction || row.status == .waiting || row.status == .blocked {
            metaParts.append(lang.t("Needs you", "待你处理"))
        } else if row.isBackgroundWorking {
            let bgCount = max(row.backgroundTaskCount, 1)
            metaParts.append(
                bgCount == 1
                    ? lang.t("1 task running", "1 个后台任务运行中")
                    : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
            )
        } else if row.status == .inProgress || row.status == .pending || row.hasRunningSubagents {
            metaParts.append(lang.t("Running", "运行中"))
        } else if let model = summary?.modelLabel, !model.isEmpty {
            metaParts.append(model)
        }
        if !row.timestampLabel.isEmpty {
            metaParts.append(row.timestampLabel)
        }
        let excerpt: String? = {
            if let preview = summary?.lastMessagePreview?.trimmingCharacters(in: .whitespacesAndNewlines), !preview.isEmpty {
                return preview
            }
            if let pending = summary?.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines), !pending.isEmpty {
                return pending
            }
            let subtitle = summary?.statusSubtitle.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return subtitle.isEmpty ? nil : subtitle
        }()
        return ConversationContextPreviewCardView(
            title: row.title,
            metadataLine: metaParts.joined(separator: " · "),
            excerpt: excerpt,
            statusDotColor: dotColor
        )
        .frame(width: 312)
    }

    private func drawerConversationItem(_ row: DrawerConversationRow, indentLevel: Int) -> some View {
        let outerLeading: CGFloat = indentLevel >= 2 ? 28 : PocketIonSpacing.s10
        let innerLeading: CGFloat = {
            switch indentLevel {
            case 2...: return 24
            case 1: return 36
            default: return PocketIonSpacing.s14
            }
        }()
        return Button {
            AntigravityHaptics.selection()
            if let onOpenConversation {
                onOpenConversation(row.id)
            } else {
                store.isSidebarPresented = false
                store.selectCascade(row.id)
            }
        } label: {
            HStack(spacing: PocketIonSpacing.s10) {
                Text(row.title)
                    .pocketIonFont((row.isSelected || row.isUnread) ? .subheadSemibold : .subhead, maxPointSize: 18)
                    .foregroundStyle((row.isSelected || row.isUnread) ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel)
                    .lineLimit(1)
                    .truncationMode(.tail)

                Spacer(minLength: PocketIonSpacing.s6)

                trailingIndicator(for: row)
            }
            .padding(.leading, innerLeading)
            .padding(.trailing, PocketIonSpacing.s14)
            .frame(maxWidth: .infinity, minHeight: 44)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(row.isSelected ? AntigravityTheme.surfaceBubble : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.leading, outerLeading)
        .padding(.trailing, PocketIonSpacing.s10)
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
        .accessibilityIdentifier("drawer-conv-\(row.id)")
    }

    @ViewBuilder
    private func trailingIndicator(for row: DrawerConversationRow) -> some View {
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
            .accessibilityLabel(lang.t("Send failed", "发送失败"))
            .accessibilityIdentifier("drawer-failed-dot-\(row.id)")
        } else if row.isRetryingSend {
            AntigravityRunningArcIndicatorView(
                isAnimated: isVisible && (!store.isVerificationMode || store.isLiveBackendConnected),
                size: 14,
                tint: PocketIonAccentSlot.amber.swatchColor
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Retrying send", "正在重试发送"))
            .accessibilityIdentifier("drawer-retrying-\(row.id)")
        } else if row.hasPendingInteraction || row.status == .waiting || row.status == .blocked {
            Circle()
                .fill(PocketIonAccentSlot.amber.swatchColor)
                .frame(width: 8, height: 8)
        } else if row.isBackgroundWorking {
            let bgCount = max(row.backgroundTaskCount, 1)
            Image(systemName: "terminal")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    bgCount == 1
                        ? lang.t("1 task running", "1 个后台任务运行中")
                        : lang.t("\(bgCount) tasks running", "\(bgCount) 个后台任务运行中")
                )
                .accessibilityIdentifier("loading-background-task-\(row.id)")
        } else if row.status == .inProgress || row.status == .pending || row.hasRunningSubagents {
            AntigravityRunningArcIndicatorView(
                isAnimated: isVisible && (!store.isVerificationMode || store.isLiveBackendConnected),
                size: 14
            )
            // The arc is drawn without an accessibility element of its own, so the identifier was
            // dropped and VoiceOver never said the row is running. Make it one labeled element,
            // like the failed and retrying indicators above.
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Running", "运行中"))
            .accessibilityIdentifier("loading-four-dots-\(row.id)")
        } else if row.isUnread {
            Circle()
                .fill(PocketIonAccentSlot.emerald.swatchColor)
                .frame(width: 8, height: 8)
        } else if !row.timestampLabel.isEmpty {
            Text(row.timestampLabel)
                .pocketIonFont(.caption1, maxPointSize: 15)
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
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

/// Leaf badge isolating `store.automations` and `store.customizations.plugins` counts from
/// `AgentsSidebarDrawerPanelView.body` so background catalog refreshes never rebuild the drawer list.
private struct DrawerNavCountBadgeView: View {
    enum Kind {
        case automations
        case plugins
    }

    @Bindable var store: AntigravitySessionStore
    let kind: Kind

    private var count: Int {
        switch kind {
        case .automations:
            return store.automations.count
        case .plugins:
            return store.customizations.plugins.filter(\.isInstalled).count
        }
    }

    var body: some View {
        if count > 0 {
            Text("\(count)")
                .pocketIonFont(.footnote, maxPointSize: 16)
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkMuted)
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
        HStack(spacing: PocketIonSpacing.s6) {
            PocketIonStatusDot(slot: statusSlot, diameter: 7)
            Text(hostDisplayName)
                .pocketIonFont(.caption1, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue(store.displaySyncState(for: store.selectedHostScope).hostStatusText(lang))
        .accessibilityIdentifier("drawer-footer-host-status")
    }
}

// MARK: - Global Conversation Search Sheet (Board 021)

private struct GlobalConversationSearchSheet: View {
    @Bindable var store: AntigravitySessionStore
    var onSelectConversation: (String) -> Void
    var onSelectProject: (String) -> Void
    var onDismiss: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var query: String = ""
    @State private var debouncedMatches: [CascadeSummary] = []
    @State private var debouncedProjectMatches: [ProjectWorkspace] = []
    @State private var resolvedProjectNamesById: [String: String] = [:]
    @State private var hasComputedInitialMatches: Bool = false
    @State private var searchTask: Task<Void, Never>? = nil
    @State private var preloadCoalescer = DrawerScrollPreloadCoalescer()

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var trimmedQuery: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func baseSearchPool() -> (
        summaries: [CascadeSummary],
        titlesById: [String: String],
        projectNamesById: [String: String],
        projects: [ProjectWorkspace]
    ) {
        let isLive = !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
        let projects = store.projects.filter { proj in
            !proj.isNoProject && (!isLive || store.projectMatchesHostScope(proj))
        }
        var seenIds = Set<String>()
        var pool: [CascadeSummary] = []
        pool.reserveCapacity(store.summaries.count)
        var titles: [String: String] = [:]
        titles.reserveCapacity(store.summaries.count)
        var projectNames: [String: String] = [:]
        projectNames.reserveCapacity(store.summaries.count)
        for s in store.summaries {
            guard !s.isArchived,
                  !store.isUnsentLocalNewConversation(s.cascadeId),
                  (!isLive || store.summaryMatchesHostScope(s)),
                  seenIds.insert(s.id).inserted else {
                continue
            }
            pool.append(s)
            titles[s.cascadeId] = store.displayTitle(for: s)
            if let resolved = ConversationSearchMatcher.resolveProjectDisplayName(for: s, projects: projects) {
                projectNames[s.cascadeId] = resolved
            }
        }
        return (pool, titles, projectNames, projects)
    }

    private nonisolated static func filterAndRankGlobalSearch(
        pool: [CascadeSummary],
        titlesById: [String: String],
        projectNamesById: [String: String],
        projects: [ProjectWorkspace],
        query: String
    ) -> (chats: [CascadeSummary], projects: [ProjectWorkspace]) {
        let tokens = ConversationSearchMatcher.tokenize(query)
        guard !tokens.isEmpty else {
            return (Array(pool.prefix(12)), [])
        }
        let normalizedQuery = tokens.joined(separator: " ")
        let chatMatches = pool.compactMap { s -> (summary: CascadeSummary, score: Int)? in
            let title = titlesById[s.cascadeId] ?? s.title
            guard let score = ConversationSearchMatcher.scoreConversationTokens(
                title: title,
                projectDisplayName: projectNamesById[s.cascadeId],
                normalizedQuery: normalizedQuery,
                tokens: tokens
            ) else {
                return nil
            }
            return (s, score)
        }
        .sorted { lhs, rhs in
            if lhs.score != rhs.score { return lhs.score > rhs.score }
            if lhs.summary.updatedAt != rhs.summary.updatedAt {
                return lhs.summary.updatedAt > rhs.summary.updatedAt
            }
            return lhs.summary.cascadeId < rhs.summary.cascadeId
        }
        .map(\.summary)

        let projectMatches = projects.compactMap { proj -> (project: ProjectWorkspace, score: Int)? in
            guard let score = ConversationSearchMatcher.scoreProjectTokens(
                name: proj.name,
                normalizedQuery: normalizedQuery,
                tokens: tokens
            ) else {
                return nil
            }
            return (proj, score)
        }
        .sorted { lhs, rhs in
            if lhs.score != rhs.score { return lhs.score > rhs.score }
            let cmp = lhs.project.name.localizedCaseInsensitiveCompare(rhs.project.name)
            return cmp == .orderedSame ? (lhs.project.id < rhs.project.id) : (cmp == .orderedAscending)
        }
        .map(\.project)

        return (chatMatches, projectMatches)
    }

    private func scheduleOffMainSearch(immediate: Bool) {
        searchTask?.cancel()
        let currentQuery = trimmedQuery
        let (pool, titlesById, projectNamesById, projects) = baseSearchPool()
        resolvedProjectNamesById = projectNamesById
        if currentQuery.isEmpty {
            debouncedMatches = Array(pool.prefix(12))
            debouncedProjectMatches = []
            hasComputedInitialMatches = true
            return
        }
        if immediate || store.isVerificationMode {
            let result = Self.filterAndRankGlobalSearch(
                pool: pool,
                titlesById: titlesById,
                projectNamesById: projectNamesById,
                projects: projects,
                query: currentQuery
            )
            debouncedMatches = result.chats
            debouncedProjectMatches = result.projects
            hasComputedInitialMatches = true
            return
        }
        searchTask = Task {
            try? await Task.sleep(for: .milliseconds(120))
            guard !Task.isCancelled else { return }
            let result = await Task.detached(priority: .userInitiated) {
                Self.filterAndRankGlobalSearch(
                    pool: pool,
                    titlesById: titlesById,
                    projectNamesById: projectNamesById,
                    projects: projects,
                    query: currentQuery
                )
            }.value
            guard !Task.isCancelled else { return }
            await MainActor.run {
                debouncedMatches = result.chats
                debouncedProjectMatches = result.projects
                hasComputedInitialMatches = true
            }
        }
    }

    var body: some View {
        let results = hasComputedInitialMatches ? debouncedMatches : Array(baseSearchPool().summaries.prefix(12))
        let projectResults = trimmedQuery.isEmpty ? [] : debouncedProjectMatches

        VStack(spacing: 0) {
            AntigravityLiquidGlassSearchField(
                text: $query,
                placeholder: lang.t("Search chats & projects", "搜索对话与项目"),
                inputAccessibilityIdentifier: "global-search-input",
                clearAccessibilityLabel: lang.t("Clear search", "清除搜索内容"),
                dismissAccessibilityLabel: lang.t("Close search", "关闭搜索"),
                dismissAccessibilityIdentifier: "btn-close-global-search",
                onDismiss: onDismiss
            )
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s12)
            .onAppear {
                scheduleOffMainSearch(immediate: true)
            }
            .onChange(of: query) { _, _ in
                scheduleOffMainSearch(immediate: false)
            }
            .onChange(of: store.summaries.count) { _, _ in
                scheduleOffMainSearch(immediate: trimmedQuery.isEmpty)
            }
            .onDisappear {
                searchTask?.cancel()
                searchTask = nil
            }

            if results.isEmpty && projectResults.isEmpty {
                VStack(spacing: PocketIonSpacing.s10) {
                    Spacer(minLength: PocketIonSpacing.s28)
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    Text(
                        trimmedQuery.isEmpty
                            ? lang.t("No recent chats", "暂无最近对话")
                            : lang.t("No results for \"\(trimmedQuery)\"", "未找到与“\(trimmedQuery)”匹配的内容")
                    )
                    .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    Spacer()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.horizontal, PocketIonSpacing.s28)
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                        if !projectResults.isEmpty {
                            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                PocketIonSectionEyebrow(lang.t("Projects", "项目"))

                                PocketIonSheetNestedCard {
                                    LazyVStack(spacing: 0) {
                                        ForEach(Array(projectResults.enumerated()), id: \.element.id) { index, proj in
                                            Button {
                                                AntigravityHaptics.selection()
                                                onSelectProject(proj.id)
                                            } label: {
                                                PocketIonListRow(
                                                    leading: .badge(
                                                        systemName: proj.runtime == .cloud ? "cloud.fill" : "folder.fill",
                                                        slot: .neutral
                                                    ),
                                                    title: proj.name,
                                                    subtitle: proj.pathDisplay,
                                                    showsChevron: true
                                                )
                                            }
                                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
                                            .accessibilityIdentifier("search-project-\(proj.id)")

                                            if index < projectResults.count - 1 {
                                                PocketIonInsetDivider()
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if !results.isEmpty {
                            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                PocketIonSectionEyebrow(
                                    trimmedQuery.isEmpty
                                        ? lang.t("Recent", "最近")
                                        : lang.t("Chats (\(results.count))", "对话（\(results.count)）")
                                )

                                PocketIonSheetNestedCard {
                                    LazyVStack(spacing: 0) {
                                        ForEach(Array(results.enumerated()), id: \.element.id) { index, summary in
                                            searchResultRow(summary, showsDivider: index < results.count - 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s4)
                    .padding(.bottom, PocketIonSpacing.s28)
                }
                .antigravitySoftVerticalScrollEdges()
                .onScrollPhaseChange { _, newPhase in
                    preloadCoalescer.setScrolling(newPhase != .idle) { ids in
                        for id in ids {
                            store.requestPreloadForVisibleConversation(id)
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("global-search-sheet")
    }

    private func searchResultRow(_ summary: CascadeSummary, showsDivider: Bool) -> some View {
        let displayProject = resolvedProjectNamesById[summary.cascadeId]
            ?? AntigravityCloudDetector.displayProjectLabel(
                summary.projectSlug,
                fallback: lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
            )
        let subtitle = summary.statusSubtitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? displayProject
            : "\(displayProject) · \(summary.statusSubtitle)"

        return VStack(spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                onSelectConversation(summary.cascadeId)
            } label: {
                HStack(spacing: PocketIonSpacing.s12) {
                    searchStatusIndicator(for: summary)
                        .frame(width: 18, height: 18, alignment: .center)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(store.displayTitle(for: summary))
                            .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        Text(subtitle)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Text(AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang))
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .monospacedDigit()
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s10)
                .frame(minHeight: 62)
                .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
            .onAppear {
                preloadCoalescer.handleVisible(id: summary.cascadeId) { id in
                    store.requestPreloadForVisibleConversation(id)
                }
            }

            if showsDivider {
                PocketIonInsetDivider(leadingInset: 46)
            }
        }
    }

    @ViewBuilder
    private func searchStatusIndicator(for summary: CascadeSummary) -> some View {
        if store.hasFailedSend(for: summary.cascadeId) {
            ZStack {
                Circle()
                    .fill(PocketIonAccentSlot.coral.swatchColor.opacity(0.22))
                    .frame(width: 16, height: 16)
                Circle()
                    .fill(PocketIonAccentSlot.coral.swatchColor)
                    .frame(width: 8, height: 8)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Send failed", "发送失败"))
            .accessibilityIdentifier("search-failed-dot-\(summary.cascadeId)")
        } else if store.isRetryingSend(for: summary.cascadeId) {
            AntigravityRunningArcIndicatorView(
                isAnimated: !store.isVerificationMode || store.isLiveBackendConnected,
                size: 15,
                tint: PocketIonAccentSlot.amber.swatchColor
            )
        } else if summary.status == .waiting || summary.status == .blocked {
            Circle()
                .fill(PocketIonAccentSlot.amber.swatchColor)
                .frame(width: 9, height: 9)
        } else if summary.isBackgroundWorking {
            Image(systemName: "terminal")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        } else if summary.status == .inProgress || summary.status == .pending || summary.hasRunningSubagents {
            AntigravityRunningArcIndicatorView(
                isAnimated: !store.isVerificationMode || store.isLiveBackendConnected,
                size: 15
            )
        } else if summary.isUnread {
            Circle()
                .fill(PocketIonAccentSlot.emerald.swatchColor)
                .frame(width: 9, height: 9)
        } else {
            Image(systemName: summary.isCloud ? "cloud" : "bubble.left")
                .font(.system(size: 17, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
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
    var draftText: String
    var isMentionPopupDismissed: Bool = false
    var isSlashPopupForced: Bool = false
    var isAutocompletePopupVisible: Bool = false
    var canvasHeight: CGFloat = 480
    @ObservationIgnored var latestCanvasHeight: CGFloat = 480
    @ObservationIgnored var topSlashCommand: SlashCommandItem? = nil
    @ObservationIgnored var topMentionCandidate: ContextCandidateItem? = nil
    @ObservationIgnored var selectHighlightedAutocomplete: (() -> Bool)? = nil

    init(draftText: String) {
        self.draftText = draftText
    }
}

private struct HomeAutocompleteOverlay: View {
    @Bindable var store: AntigravitySessionStore
    let draftState: HomeDraftUIState
    let isSelectedProjectCloud: Bool
    let mentionWorkspaceUri: String
    let instanceUuidOverride: String?
    let hostDisplayName: String?
    let language: AppLanguage
    let onDismissKeyboard: () -> Void

    private var activeHomeSlashCommands: [SlashCommandItem] {
        guard !store.isSlashPopupDismissedManually else { return [] }
        if draftState.isSlashPopupForced {
            return store.filteredSlashCommands(
                for: "/",
                isRemoteOverride: isSelectedProjectCloud,
                isNewConversation: true
            )
        }
        return store.filteredSlashCommands(
            for: draftState.draftText,
            isRemoteOverride: isSelectedProjectCloud,
            isNewConversation: true
        )
    }

    private func activeHomeMentionContext(slashMatchesEmpty: Bool) -> MentionMatchContext? {
        guard !draftState.isMentionPopupDismissed, slashMatchesEmpty else { return nil }
        return MentionAutocompleteEngine.activeMentionContext(in: draftState.draftText)
    }

    private func handleHomeSlashSelection(_ cmd: SlashCommandItem) {
        if draftState.isSlashPopupForced {
            draftState.isSlashPopupForced = false
        }
        if !cmd.insertsDraftOnSelection {
            draftState.draftText = ""
            if !store.homeDraftText.isEmpty {
                store.homeDraftText = ""
            }
            onDismissKeyboard()
            _ = store.executeImmediateSlashClientAction(cmd)
            return
        }
        let updated = SlashCommandItem.applySelection(cmd, toDraft: draftState.draftText)
        draftState.draftText = updated
        if store.homeDraftText != updated {
            store.homeDraftText = updated
        }
    }

    private func handleHomeMentionSelection(_ candidate: ContextCandidateItem) {
        let chip = MentionAutocompleteEngine.toAttachmentChip(
            candidate: candidate,
            workspaceUri: mentionWorkspaceUri
        )
        if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
            store.composerAttachments.append(chip)
        }
        let updated = MentionAutocompleteEngine.applySelection(toDraft: draftState.draftText)
        draftState.draftText = updated
        if store.homeDraftText != updated {
            store.homeDraftText = updated
        }
    }

    var body: some View {
        let slashMatches = activeHomeSlashCommands
        let mentionContext = activeHomeMentionContext(slashMatchesEmpty: slashMatches.isEmpty)
        let isPopupVisible = !slashMatches.isEmpty || mentionContext != nil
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
                        if !slashMatches.isEmpty {
                            store.isSlashPopupDismissedManually = true
                            draftState.isSlashPopupForced = false
                        } else {
                            draftState.isMentionPopupDismissed = true
                        }
                    }
                    .accessibilityHidden(true)
            }

            if !slashMatches.isEmpty {
                let hasActiveSlashQuery = !draftState.isSlashPopupForced
                    && !(SlashCommandItem.activeSlashContext(in: draftState.draftText)?.query.isEmpty ?? true)
                let showSlashRetry = !isSelectedProjectCloud && store.canRetrySlashCommandsDiscovery
                let wsUrisForRetry = mentionWorkspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [mentionWorkspaceUri]
                SlashCommandAutocompletePopupView(
                    commands: slashMatches,
                    language: language,
                    maxHeight: popupMaxHeight,
                    hasActiveQuery: hasActiveSlashQuery,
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
                .padding(.horizontal, PocketIonSpacing.s12)
                // Keep the popup 6pt off the dock's 2pt top edge (8pt visual gap, avoiding ScrollView safe-area bleed).
                .padding(.bottom, PocketIonSpacing.s6)
                .transition(.move(edge: .bottom).combined(with: .opacity))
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
                            let base = MentionAutocompleteEngine.applySelection(toDraft: draftState.draftText)
                            let updated = MentionAutocompleteEngine.appendMentionTrigger(toDraft: base, token: "@drive:")
                            draftState.draftText = updated
                            if store.homeDraftText != updated {
                                store.homeDraftText = updated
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
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.bottom, PocketIonSpacing.s6)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        // Only animate popup show/hide; animating per filtered match ID forces frame-by-frame
        // Liquid Glass material re-resolution on every keystroke.
        .animation(.easeOut(duration: 0.16), value: isPopupVisible)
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
            of: "\(!slashMatches.isEmpty)|\(store.isLiveBackendConnected)|\(mentionWorkspaceUri)|\(instanceUuidOverride ?? "")",
            initial: true
        ) { _, _ in
            let slashVisible = !slashMatches.isEmpty
            let wsUris = mentionWorkspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [mentionWorkspaceUri]
            let hostOverride = instanceUuidOverride
            guard slashVisible,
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

private struct HomeComposerDockSection: View {
    @Bindable var store: AntigravitySessionStore
    @Bindable var draftState: HomeDraftUIState
    let isSelectedProjectCloud: Bool
    let resolvedProjectSlug: String
    let language: AppLanguage

    @State private var draftSyncTask: Task<Void, Never>? = nil

    var body: some View {
        ChatComposerView(
            store: store,
            placeholderOverride: language.t("Ask anything…", "输入任何问题…"),
            isHomeComposer: true,
            isRemoteSessionOverride: isSelectedProjectCloud,
            externalDraftText: $draftState.draftText,
            presentsInlineSlashPopup: false,
            presentsInlineMentionPopup: false,
            onRequestOpenMentions: { token in
                draftState.isSlashPopupForced = false
                let updated = MentionAutocompleteEngine.appendMentionTrigger(toDraft: draftState.draftText, token: token)
                draftState.draftText = updated
                if store.homeDraftText != updated {
                    store.homeDraftText = updated
                }
                draftState.isMentionPopupDismissed = false
            },
            onRequestOpenActions: {
                draftState.isMentionPopupDismissed = true
                if store.isSlashPopupDismissedManually {
                    store.isSlashPopupDismissedManually = false
                }
                if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: draftState.draftText) {
                    draftState.draftText = prepared
                    if store.homeDraftText != prepared {
                        store.homeDraftText = prepared
                    }
                    draftState.isSlashPopupForced = false
                } else {
                    draftState.isSlashPopupForced = true
                }
                if !isSelectedProjectCloud,
                   !store.isVerificationMode,
                   store.hasPairedBackend || store.isLiveBackendConnected {
                    let wsUri = store.selectedWorkspaceUri
                    let wsUris = wsUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [wsUri]
                    let hostOverride: String? = {
                        if case .localHost(let id, _) = store.selectedHostScope {
                            return id
                        }
                        return store.activeHost.instanceId.isEmpty ? nil : store.activeHost.instanceId
                    }()
                    if store.needsSlashCommandsRefresh(workspaceUris: wsUris, instanceUuidOverride: hostOverride) {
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
            },
            onSubmitDraft: { promptText in
                draftSyncTask?.cancel()
                draftSyncTask = nil
                draftState.draftText = ""
                if !store.homeDraftText.isEmpty {
                    store.homeDraftText = ""
                }
                let attachments = store.composerAttachments
                let workflowPrefix = store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let trimmedPrompt = promptText.trimmingCharacters(in: .whitespacesAndNewlines)
                let combinedPrompt: String = {
                    if workflowPrefix.isEmpty { return trimmedPrompt }
                    if trimmedPrompt.isEmpty { return workflowPrefix }
                    if trimmedPrompt.lowercased().hasPrefix(workflowPrefix.lowercased()) { return trimmedPrompt }
                    return "\(workflowPrefix) \(trimmedPrompt)"
                }()
                store.composerWorkflowCommand = nil
                let cleanTitle = String(combinedPrompt.prefix(48))
                let fallbackTitle = attachments.first?.label ?? language.t("New Conversation", "新建对话")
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
                    initialAttachments: attachments,
                    isCloudOverride: isSelectedProjectCloud,
                    selectedBranchName: resolvedBranchNameForSend,
                    createNewWorktree: branchSelection?.createNewWorktree ?? false
                )
            },
            onSelectHighlightedAutocomplete: {
                draftState.selectHighlightedAutocomplete?() ?? false
            }
        )
        .onAppear {
            if draftState.draftText != store.homeDraftText {
                draftState.draftText = store.homeDraftText
            }
        }
        .onChange(of: draftState.draftText) { _, newValue in
            // Debounce per-keystroke writes to global `@Observable store.homeDraftText` (180ms)
            // so rapid typing never wakes global store observers (e.g. sidebar drawer) on every character.
            draftSyncTask?.cancel()
            draftSyncTask = nil
            if newValue.isEmpty || store.isVerificationMode {
                if store.homeDraftText != newValue {
                    store.homeDraftText = newValue
                }
            } else {
                let pendingText = newValue
                draftSyncTask = Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(180))
                    guard !Task.isCancelled else { return }
                    draftSyncTask = nil
                    if store.homeDraftText != pendingText {
                        store.homeDraftText = pendingText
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
        .onChange(of: store.homeDraftText) { _, newValue in
            if draftSyncTask == nil && draftState.draftText != newValue {
                draftState.draftText = newValue
            }
        }
        .onDisappear {
            draftSyncTask?.cancel()
            draftSyncTask = nil
            if store.homeDraftText != draftState.draftText {
                store.homeDraftText = draftState.draftText
            }
            store.flushPendingComposerDraftPersistence()
        }
    }
}
