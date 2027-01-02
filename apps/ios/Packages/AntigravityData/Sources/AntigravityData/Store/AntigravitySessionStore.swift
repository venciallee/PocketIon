import Foundation
import Observation

/// Lightweight, secret-redacted diagnostic event recorded during connection lifecycle transitions.
public struct ConnectionDiagnosticEvent: Sendable, Equatable, Identifiable {
    public let id: String
    public let timestamp: Date
    public let code: String
    public let detail: String

    public init(id: String = UUID().uuidString, timestamp: Date = Date(), code: String, detail: String) {
        self.id = id
        self.timestamp = timestamp
        self.code = code
        self.detail = detail
    }
}

/// Active navigation destination in `AntigravityShellController` across all 19 UE screens.
public enum AntigravityNavigationRoute: Sendable, Equatable, Hashable {
    case tabRoot
    case cascadeChat(String)
    case automationDetail(String)
    case rulesAndSkills
    case planReview
    case turnDiffReview
    case pairingSettings

    /// Whether this screen opens on top of a conversation and leaves it open underneath, so that
    /// closing it returns to the same conversation at the same place.
    public var coversOpenChat: Bool {
        switch self {
        case .planReview, .turnDiffReview, .pairingSettings, .rulesAndSkills: true
        case .tabRoot, .cascadeChat, .automationDetail: false
        }
    }

    // Compatibility aliases
    public static var workspaceHome: AntigravityNavigationRoute { .tabRoot }
    public static var chatAndComposer: AntigravityNavigationRoute { .cascadeChat("cas-rate-limiter") }
    public static var artifactInspector: AntigravityNavigationRoute { .planReview }
    public static var turnDiffInspector: AntigravityNavigationRoute { .turnDiffReview }
    public static var pairingQR: AntigravityNavigationRoute { .pairingSettings }
}

/// Modal sheet presentation state in `AntigravityShellController`.
public enum AntigravityModalSheet: Identifiable, Sendable, Equatable {
    case displayOptions
    case contextMenuPreview(cascadeId: String)
    case createProject
    case automationEdit(automationId: String)
    case permissionsPreset
    case addContext
    case slashMenu
    case modelAndMode
    case permissionGate(stepIndex: Int)
    case askQuestion(stepIndex: Int)
    case modelConfigPicker
    case fileMentionPicker
    case newCascadeSheet
    case conversationOverview
    case sideQuestion
    case swarmBoard(stepIndex: Int)
    case activityCenter(initialTab: ConversationActivityTab?, initialTaskId: String?)
    case richArtifactViewer(artifactPath: String)
    case fileDiffPreview(filePath: String, stepIndex: Int?)
    /// `sentence`: what the step says of itself, "Ran the load test".
    case commandOutput(
        sentence: String,
        commandLine: String,
        output: String,
        exitCode: Int?,
        durationMs: Int?,
        hostLabel: String?,
        isRunning: Bool
    )
    case customizationsSettings
    case feedbackIssue(initialTitle: String?)
    case syncToNotebookLM(preselectedArtifactPath: String?, openSavedNoteDirectly: Bool)

    public var id: String {
        switch self {
        case .displayOptions: return "display-options"
        case .contextMenuPreview(let cid): return "context-menu-\(cid)"
        case .createProject: return "create-project"
        case .automationEdit(let aid): return "automation-edit-\(aid)"
        case .permissionsPreset: return "permissions-preset"
        case .addContext: return "add-context"
        case .slashMenu: return "slash-menu"
        case .modelAndMode: return "model-and-mode"
        case .permissionGate(let idx): return "permission-\(idx)"
        case .askQuestion(let idx): return "question-\(idx)"
        case .modelConfigPicker: return "model-picker"
        case .fileMentionPicker: return "file-picker"
        case .newCascadeSheet: return "new-cascade"
        case .conversationOverview: return "conversation-overview"
        case .sideQuestion: return "side-question"
        case .swarmBoard(let idx): return "swarm-board-\(idx)"
        case .activityCenter(let tab, let taskId):
            return "activity-center-\(tab?.rawValue ?? "auto")-\(taskId ?? "list")"
        case .richArtifactViewer(let path): return "rich-artifact-\(path)"
        case .fileDiffPreview(let path, let stepIndex): return "file-diff-\(path)-\(stepIndex ?? -1)"
        case .commandOutput(_, let commandLine, _, let exitCode, _, _, _):
            return "command-output-\(commandLine.hashValue)-\(exitCode ?? -1)"
        case .customizationsSettings: return "customizations-settings"
        case .feedbackIssue(let initialTitle): return "feedback-issue-\(initialTitle ?? "")"
        case .syncToNotebookLM(let artifactPath, let openDirectly):
            return "sync-notebooklm-\(artifactPath ?? "all")-\(openDirectly)"
        }
    }
}

/// Central `@Observable` state coordinator for `PocketAntigravity` (v2.1 UE Aligned).
/// Drives all 19 UE screens: Agents Home (`UE01`), Sidebar Drawer (`UE01B`), Display Options (`UE02`),
/// Long-Press & Pin (`UE03`), Create New Project (`UE05`), Automations (`UE06`),
/// Automation Detail (`UE06B`), Automation Edit (`UE06C`), Chat & Composer (`UE07`), Permissions Preset (`UE07B`),
/// Add Context (`UE08`), Slash Menu (`UE08B`), Model & Effort (`UE09`), Structured Multi-Step Question (`UE10`),
/// Implementation Plan Review (`UE11`), Turn Diff Line Review (`UE12`), Live Activity (`UE13`),
/// Rules & Skills (`UE14`), and Settings (`UE15`).
@MainActor
@Observable
public final class AntigravitySessionStore {

    // MARK: - Top-Level Navigation & Sheet State
    public var selectedTab: PrimaryTab = .agents
    public var activeRoute: AntigravityNavigationRoute = .tabRoot {
        didSet {
            guard activeRoute != oldValue else { return }
            handleForegroundRouteChange(from: oldValue, to: activeRoute)
        }
    }
    public var presentedSheet: AntigravityModalSheet? = nil {
        didSet {
            if presentedSheet != nil {
                pendingRouteAfterSheetDismiss = nil
            }
        }
    }
    @ObservationIgnored public private(set) var pendingRouteAfterSheetDismiss: AntigravityNavigationRoute? = nil
    public var isSidebarPresented: Bool = false
    public var isGlobalSearchPresented: Bool = false

    public var currentRoute: AntigravityNavigationRoute {
        get { activeRoute }
        set {
            if newValue == .chatAndComposer {
                activeRoute = .cascadeChat(activeCascadeId)
            } else {
                activeRoute = newValue
            }
        }
    }

    /// Dismisses any currently presented modal sheet and defers navigation until `.sheet(item:onDismiss:)`
    /// completes so UIKit never collides a modal dismiss transition with a `NavigationStack` push.
    /// Navigates immediately when no sheet is presented via `presentedSheet`.
    public func dismissSheetAndNavigate(to route: AntigravityNavigationRoute) {
        let resolvedRoute: AntigravityNavigationRoute = (route == .chatAndComposer)
            ? .cascadeChat(activeCascadeId)
            : route
        if presentedSheet != nil {
            pendingRouteAfterSheetDismiss = resolvedRoute
            presentedSheet = nil
        } else {
            pendingRouteAfterSheetDismiss = nil
            activeRoute = resolvedRoute
        }
    }

    /// Commits any route queued by `dismissSheetAndNavigate(to:)` once `.sheet(item:onDismiss:)` finishes.
    public func commitPendingRouteAfterSheetDismiss() {
        guard let nextRoute = pendingRouteAfterSheetDismiss else { return }
        pendingRouteAfterSheetDismiss = nil
        activeRoute = nextRoute
    }

    // MARK: - Agents Home, Display Options & Search State (`UE01`, `UE01B`, `UE02`, `UE03`)
    public var quickFilter: AgentsQuickFilter = .all
    public var displayOptions: AgentDisplayOptions = AgentDisplayOptions()
    public var isSortPopoverPresented: Bool = false
    public var searchQuery: String = ""
    public var selectedFilterCategory: SessionFilterCategory = .all
    public var selectedWorktreeFilter: String? = nil
    @ObservationIgnored private var _isRefreshingSummaries: Bool = false
    public var isRefreshingSummaries: Bool {
        get {
            access(keyPath: \.isRefreshingSummaries)
            return _isRefreshingSummaries
        }
        set {
            guard _isRefreshingSummaries != newValue else { return }
            withMutation(keyPath: \.isRefreshingSummaries) {
                _isRefreshingSummaries = newValue
            }
        }
    }
    public var hydratingCascadeIds: Set<String> = []
    public var settledEmptyTitleCascadeIds: Set<String> = []
    public var contextMenuTargetCascadeId: String = "cas-flaky-settlement"
    public var swipePreviewCascadeId: String = "cas-upgrade-go"

    // MARK: - Hosts, Projects & Create Project State (`UE01`, `UE05`)
    @ObservationIgnored private var _hosts: [RemoteHostInstance]
    public var hosts: [RemoteHostInstance] {
        get {
            access(keyPath: \.hosts)
            return _hosts
        }
        set {
            let semanticChanged = Self.hostsHaveSemanticDifference(_hosts, newValue)
            if semanticChanged {
                withMutation(keyPath: \.hosts) {
                    _hosts = newValue
                }
            } else {
                _hosts = newValue
            }
        }
    }

    @ObservationIgnored private var _activeHost: RemoteHostInstance
    public var activeHost: RemoteHostInstance {
        get {
            access(keyPath: \.activeHost)
            return _activeHost
        }
        set {
            let semanticChanged = Self.hostHasSemanticDifference(_activeHost, newValue)
            if semanticChanged {
                withMutation(keyPath: \.activeHost) {
                    _activeHost = newValue
                }
            } else {
                _activeHost = newValue
            }
        }
    }

    internal static func hostHasSemanticDifference(_ lhs: RemoteHostInstance, _ rhs: RemoteHostInstance) -> Bool {
        lhs.instanceId != rhs.instanceId
            || lhs.hostname != rhs.hostname
            || lhs.version != rhs.version
            || lhs.channel != rhs.channel
            || lhs.endpointURL != rhs.endpointURL
            || lhs.isOnline != rhs.isOnline
            || lhs.certificateFingerprintSHA256 != rhs.certificateFingerprintSHA256
    }

    internal static func hostsHaveSemanticDifference(_ lhs: [RemoteHostInstance], _ rhs: [RemoteHostInstance]) -> Bool {
        guard lhs.count == rhs.count else { return true }
        for (a, b) in zip(lhs, rhs) where hostHasSemanticDifference(a, b) {
            return true
        }
        return false
    }

    internal static func relayInstancesHaveSemanticDifference(_ lhs: [RelayInstanceInfo], _ rhs: [RelayInstanceInfo]) -> Bool {
        guard lhs.count == rhs.count else { return true }
        var sameOrder = true
        for (a, b) in zip(lhs, rhs) {
            if a.uuid != b.uuid {
                sameOrder = false
                break
            }
            if a.name != b.name
                || a.version != b.version
                || a.supportsChunking != b.supportsChunking
                || a.status != b.status {
                return true
            }
        }
        if sameOrder { return false }
        var rhsByUuid: [String: RelayInstanceInfo] = Dictionary(minimumCapacity: rhs.count)
        for item in rhs {
            rhsByUuid[item.uuid] = item
        }
        guard rhsByUuid.count == lhs.count else { return true }
        for a in lhs {
            guard let b = rhsByUuid[a.uuid] else { return true }
            if a.name != b.name
                || a.version != b.version
                || a.supportsChunking != b.supportsChunking
                || a.status != b.status {
                return true
            }
        }
        return false
    }
    /// Monotonic revision bumped whenever `projects` or `summaries` mutates so sidebar snapshot
    /// caches stay O(1) to validate and never go stale on in-place pin/title/status changes.
    public private(set) var sidebarSnapshotRevision: UInt64 = 0

    public var projects: [ProjectWorkspace] {
        didSet {
            sidebarSnapshotRevision &+= 1
        }
    }
    public var selectedProjectId: String = ""
    public var newProjectDraft: NewProjectDraft = NewProjectDraft()
    internal var verificationCreatedDirectories: Set<String> = []
    public var availableGitHubRepos: [GitHubRepoItem] = GitHubRepoItem.sampleCatalog
    public var workspaces: [WorkspaceInfo]
    public var selectedWorkspaceUri: String

    // MARK: - On-Demand Single-Repo Branch Cache & Periodic Refresh
    public var repoBranchesByKey: [String: RepoBranchesSnapshot] = [:]
    public var loadingRepoBranchKeys: Set<String> = []
    public var refreshingRepoBranchKeys: Set<String> = []
    /// Why the last load of a repository's branches brought nothing. Stays until the next load has ended.
    public var repoBranchFailureByKey: [String: SheetListFailure] = [:]
    public var homeBranchSelectionByProjectId: [String: HomeBranchSelection] = [:]
    @ObservationIgnored internal var pendingWorktreeBaseBranchByCascadeId: [String: String] = [:]
    @ObservationIgnored internal var inFlightRepoBranchTasks: [String: Task<RepoBranchesSnapshot?, Never>] = [:]
    @ObservationIgnored internal var repoBranchPeriodicRefreshTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var activePeriodicBranchRepoKey: String? = nil
    @ObservationIgnored internal var activePeriodicBranchInterval: TimeInterval = 0

    // MARK: - Conversations, Automations & Context State (`UE01`, `UE06`, `UE06B`, `UE06C`, `UE08`)
    public internal(set) var cachedActiveSummary: CascadeSummary? = nil
    /// Non-observing snapshot of `activeSummary?.workspaceUri` so inline embed cards inside chat
    /// cells can format workspace-relative paths without subscribing every cell to store mutations.
    @ObservationIgnored public internal(set) var nonTrackingActiveWorkspaceURI: String? = nil
    @ObservationIgnored private var lastWatchWaitingApprovalSignature: [String]? = nil
    private static func watchWaitingApprovalSignature(for list: [CascadeSummary]) -> [String] {
        list.compactMap { s -> String? in
            guard s.status == .waiting || s.status == .blocked else { return nil }
            let waitIdx = s.pendingWaitingSteps.last?.stepIndex ?? s.currentStepIndex
            return "\(s.cascadeId)|\(s.status.rawValue)|\(waitIdx)|\(s.pendingInteractionTitle ?? "")"
        }
    }

    public var summaries: [CascadeSummary] {
        didSet {
            sidebarSnapshotRevision &+= 1
            refreshCachedActiveSummary()
            recordKnownCloudIds(from: summaries)
            syncSubagentWaitingStepsFromSummaries(summaries)
            reconcileStreamingIdleHysteresis()
            if let onWatchCompanionStateDidChange {
                let oldWaiting = lastWatchWaitingApprovalSignature ?? Self.watchWaitingApprovalSignature(for: oldValue)
                let newWaiting = Self.watchWaitingApprovalSignature(for: summaries)
                lastWatchWaitingApprovalSignature = newWaiting
                onWatchCompanionStateDidChange(oldWaiting != newWaiting)
            } else {
                lastWatchWaitingApprovalSignature = nil
            }
        }
    }
    public var automations: [AutomationItem]
    public var selectedAutomationId: String = "auto-nightly-audit" {
        didSet { selectedAutomationOrigin = nil }
    }
    /// The computer of that automation, when whoever opened it said so.
    internal var selectedAutomationOrigin: String?
    public var automationPromptDraft: String = ""
    public var isLoadingAutomations: Bool = false
    @ObservationIgnored internal var activeAutomationsLoadCount: Int = 0
    public var isMutatingAutomation: Bool = false
    public var automationsErrorText: String? = nil {
        didSet {
            if automationsErrorText == nil { automationsErrorAutomationId = nil }
        }
    }
    /// The automation `automationsErrorText` is about, if it is about one.
    public internal(set) var automationsErrorAutomationId: String? = nil
    /// Hosts whose automations could not be read last time; their last known automations stay listed.
    public internal(set) var unavailableAutomationHosts: [UnavailableAutomationHost] = []
    public internal(set) var isUnavailableAutomationsNoticeDismissed = false
    /// Stays set after the user dismisses the message, because the list is still not up to date.
    public internal(set) var didLastAutomationsReadFail = false {
        didSet { if !didLastAutomationsReadFail { automationsLoadFailure = nil } }
    }
    /// Why that read failed. Unlike `isAutomationsAuthExpired` it outlives a new connection, which says nothing about
    /// this list.
    public internal(set) var automationsLoadFailure: SheetListFailure?
    /// Changes with the set of hosts to read, so that an answer about the previous set is dropped.
    @ObservationIgnored internal var automationsReadGeneration = 0
    /// Hosts that failed to answer, as opposed to `offlineAutomationHostNames`.
    public var unavailableAutomationHostNames: [String] {
        unavailableAutomationHosts.filter { !$0.isOffline && !$0.needsSignIn }.map(\.name)
    }
    /// Hosts whose automations are missing until the user signs in again.
    public var signInRequiredAutomationHostNames: [String] {
        unavailableAutomationHosts.filter(\.needsSignIn).map(\.name)
    }
    public var offlineAutomationHostNames: [String] {
        unavailableAutomationHosts.filter(\.isOffline).map(\.name)
    }
    /// True when every host answered, so an empty list really means that there are no automations.
    public var hasCompleteAutomationList: Bool {
        hasLoadedAutomations && !didLastAutomationsReadFail && unavailableAutomationHosts.isEmpty
    }
    /// False until the list has been read once, so an empty list is not mistaken for "no automations".
    public var hasLoadedAutomations: Bool { lastAutomationsSyncAt != nil }
    public var isAutomationsAuthExpired: Bool = false
    /// What the computer refused right after it created an automation, until that is settled or dismissed.
    public internal(set) var automationSetupIssue: AutomationSetupIssue?
    public var cloudTriggerAuthState: CloudTriggerAuthState = CloudTriggerAuthState()
    public var isAuthorizingCloudTriggers: Bool = false
    public var isAwaitingCloudTriggerOAuthReturn: Bool = false
    public var pendingCloudTriggerOAuthOptionId: String? = nil
    public var isRenewingTriggerCredentials: Bool = false
    /// What didn't work while an account was connected or credentials were refreshed.
    public var cloudTriggerAuthNotice: String? = nil
    /// Stopping halfway is no error.
    public var cloudTriggerAuthNoticeIsError: Bool = false
    @ObservationIgnored internal var cloudTriggerOAuthPollTask: Task<Void, Never>? = nil
    public var contextCandidates: [ContextCandidateItem]
    public var contextSearchQuery: String = ""
    public var selectedContextCategoryFilter: ContextCategory? = nil
    /// Feature-flag override enabling optional side-question entry in slash command popup (false by default in live mode).
    public var includeSideQuestionInSlashMenu: Bool = false
    /// Optional test hook overriding a single batch approval attempt (the silent transport retry wrapper still applies).
    @ObservationIgnored public var batchApprovalItemHandlerForTesting: (@MainActor (BatchApprovalTarget) async -> BatchApprovalItemOutcome)? = nil

    // MARK: - Active Trajectory & Message List State (`UE07`)
    public var activeCascadeId: String {
        didSet {
            refreshCachedActiveSummary()
            if oldValue != activeCascadeId {
                clearStreamingIdleGrace()
                reconcileStreamingIdleHysteresis()
                refreshChatActivityButton()
                if !isVerificationMode,
                   !AntigravityCloudDetector.matchesCascadeIdentifier(oldValue, activeCascadeId),
                   (!oldValue.isEmpty || (!artifactsOwnerCascadeId.isEmpty && !AntigravityCloudDetector.matchesCascadeIdentifier(artifactsOwnerCascadeId, activeCascadeId))) {
                    resetConversationReviewAndOverviewState()
                }
            }
            guard !isApplyingPersistedDraftMutation else { return }
            let oldKey = Self.canonicalDraftCascadeKey(oldValue)
            let newKey = Self.canonicalDraftCascadeKey(activeCascadeId)
            guard oldKey != newKey else { return }
            if !oldValue.isEmpty {
                recordChatOpenStage("leave", for: oldValue)
                cancelSpeculativeHistoryPrefetch(cascadeId: oldValue, reason: "conversation-switch")
                localExpandDelayTaskByCascadeId.removeValue(forKey: oldValue)?.cancel()
                historyPagingEngine.resetConversationState(scope: currentPagingScopeKey(for: oldValue))
                setHistoryPaginationTopState(.idle, for: oldValue)
            }
            if !activeCascadeId.isEmpty {
                recordChatOpenStage("select", for: activeCascadeId)
            }
            if editingQueuedMessageId != nil {
                editingQueuedMessageId = nil
                hasDeferredQueueFlushWhileEditing = false
                preEditQueuedComposerDraft = nil
                preEditQueuedComposerAttachments = nil
            }
            flushPendingComposerDraftPersistence()
            guard pendingDraftConversation == nil else { return }
            withSuppressedDraftPersistence {
                composerDraft = savedDraftObject(forCascadeId: activeCascadeId)
            }
        }
    }
    static func sameStepArrayBuffer(_ lhs: [CascadeStep]?, _ rhs: [CascadeStep]?) -> Bool {
        switch (lhs, rhs) {
        case (nil, nil): return true
        case (nil, _), (_, nil): return false
        case (let a?, let b?):
            guard a.count == b.count else { return false }
            if a.isEmpty { return true }
            return a.withUnsafeBufferPointer { ab in
                b.withUnsafeBufferPointer { bb in
                    ab.baseAddress == bb.baseAddress
                }
            }
        }
    }

    /// Copy-on-Write mirror of `stepsByCascadeId` that does not participate in `@Observable`
    /// tracking. Allows historical rendered cells to inspect earlier steps without subscribing
    /// to every future streaming chunk mutation.
    @ObservationIgnored internal var untrackedStepsByCascadeId: [String: [CascadeStep]] = [:]
    /// Set around `stepsByCascadeId[cid] = ...` when a live stream delta only grew the trailing
    /// `plannerResponse` text (same step count, same status, no tool/approval/swarm changes).
    @ObservationIgnored private var isTrailingReplyTextOnlyStepUpdate: Bool = false

    public func untrackedStepsSnapshot(for cascadeId: String) -> [CascadeStep] {
        let cid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        return untrackedStepsByCascadeId[cid] ?? []
    }

    public var stepsByCascadeId: [String: [CascadeStep]] = [:] {
        didSet {
            untrackedStepsByCascadeId = stepsByCascadeId
            // Invalidate O(1) streaming digest cache on every mutation (including precomputed step applies).
            stepsStreamingDigestCacheByCascadeId.removeAll(keepingCapacity: true)
            if lastObservedRawStreamingCascadeId == activeCascadeId || streamingIdleGraceCascadeId != nil {
                reconcileStreamingIdleHysteresis()
            }
            if !isTrailingReplyTextOnlyStepUpdate {
                noteReplacedRequest(before: oldValue[activeCascadeId], after: stepsByCascadeId[activeCascadeId])
                let before = oldValue[activeCascadeId] ?? []
                if let after = stepsByCascadeId[activeCascadeId], !Self.sameStepArrayBuffer(before, after) {
                    feelNewRequest(before: before, after: after, isFirstRead: before.isEmpty)
                }
                if !Self.sameStepArrayBuffer(oldValue[activeCascadeId], stepsByCascadeId[activeCascadeId]) {
                    refreshChatActivityButton()
                }
            }
            guard !isApplyingPrecomputedSteps else { return }
            // O(1) Copy-on-Write buffer-identity diff across stored conversations:
            // detects ANY mid-array mutation regardless of list size (39/40/41, 63/64/65, 218, 1000+)
            // without running O(N) main-thread deep equality comparisons on every frame.
            var mutatedIds: [String] = []
            for (cid, newSteps) in stepsByCascadeId {
                if !Self.sameStepArrayBuffer(oldValue[cid], newSteps) {
                    mutatedIds.append(cid)
                }
            }
            for cid in oldValue.keys where stepsByCascadeId[cid] == nil {
                mutatedIds.append(cid)
            }
            guard !mutatedIds.isEmpty else { return }
            for cid in mutatedIds {
                let nextRev = (stepContentRevisionByCascadeId[cid] ?? 0) &+ 1
                stepContentRevisionByCascadeId[cid] = nextRev
                let identityKey = currentProjectionIdentityKey(for: cid)
                let newSteps = stepsByCascadeId[cid]
                if let newSteps, !newSteps.isEmpty {
                    let cachedIdentityMatches = (lastProjectionIdentityByCascadeId[cid] == identityKey)
                    if !isVerificationMode && newSteps.count > 40 {
                        // Preserve last valid projection for same identity/version family while
                        // off-main projection computes the updated snapshot (zero empty flash).
                        let hasReusableProjection = cachedIdentityMatches && displayItemsCacheByCascadeId[cid] != nil
                        if !cachedIdentityMatches {
                            displayItemsCacheByCascadeId.removeValue(forKey: cid)
                        }
                        scheduleOffMainChatProjection(
                            cascadeId: cid,
                            steps: newSteps,
                            includeEmbedHarvest: false,
                            applyStepsToStore: false,
                            expectedContentRevision: nextRev,
                            expectedIdentityKey: identityKey
                        )
                        // When a valid cached projection is already mounted, wait for the off-main
                        // projection to finish and bump `displayItemsRevisionByCascadeId` once instead
                        // of triggering a redundant synchronous SwiftUI body pass before projection lands.
                        if hasReusableProjection {
                            continue
                        }
                    } else {
                        cancelChatProjection(of: cid)
                        displayItemsCacheByCascadeId.removeValue(forKey: cid)
                        lastProjectionIdentityByCascadeId[cid] = identityKey
                    }
                } else {
                    cancelChatProjection(of: cid)
                    displayItemsCacheByCascadeId.removeValue(forKey: cid)
                    foldedTimelineByCascadeId.removeValue(forKey: cid)
                    lastProjectionIdentityByCascadeId.removeValue(forKey: cid)
                }
                displayItemsRevisionByCascadeId[cid] = (displayItemsRevisionByCascadeId[cid] ?? 0) &+ 1
            }
            if let onWatchCompanionStateDidChange {
                let hasWaitingTransition = mutatedIds.contains { cid in
                    let oldWaiting = (oldValue[cid] ?? []).filter(\.isWaitingForUser).map(\.stepIndex)
                    let newWaiting = (stepsByCascadeId[cid] ?? []).filter(\.isWaitingForUser).map(\.stepIndex)
                    return oldWaiting != newWaiting
                }
                onWatchCompanionStateDidChange(hasWaitingTransition)
            }
        }
    }
    /// Monotonic revision per cascade bumped whenever precomputed `displayItems` are updated.
    public internal(set) var displayItemsRevisionByCascadeId: [String: UInt64] = [:]
    public var pendingSubagentWaitingStepsByCascadeId: [String: [CascadeStep]] = [:] {
        didSet {
            noteReplacedRequest(
                before: oldValue[activeCascadeId],
                after: pendingSubagentWaitingStepsByCascadeId[activeCascadeId]
            )
            if let after = pendingSubagentWaitingStepsByCascadeId[activeCascadeId] {
                feelNewRequest(before: oldValue[activeCascadeId] ?? [], after: after)
            }
        }
    }
    @ObservationIgnored internal var watchFilesReadByCascadeId: [String: WatchFilesRead] = [:]
    /// Approval interaction keys currently submitting (`"\(cascadeId)|\(step.waitingInteractionKey)"`).
    internal var pendingApprovalChecks: [String: PendingApprovalCheck] = [:]
    @ObservationIgnored internal var checkingApprovalIDs = Set<UUID>()
    /// The latest automatic round of checks per pending approval. An older round stops at its next step.
    @ObservationIgnored internal var approvalCheckRounds: [UUID: UUID] = [:]
    internal var approvalCheckProgressByCascadeId: [String: ApprovalCheckProgress] = [:]
    @ObservationIgnored internal var acknowledgedApprovalsByCascadeId: [String: [AcknowledgedApprovalHold]] = [:]
    @ObservationIgnored internal var acknowledgedApprovalHoldSeconds: TimeInterval = 8.0
    @ObservationIgnored internal var acknowledgedApprovalClock: () -> Date = Date.init
    /// The answer that is on its way, per interaction key. Its button shows the work, the others are off.
    public var submittingApprovals: [String: InteractionDecision] = [:]
    /// Most recent approval submission error per interaction key (`"\(cascadeId)|\(step.waitingInteractionKey)"`),
    /// rendered inline beneath the approval card title so users can retry even after leaving and re-entering the chat.
    public var approvalFailureByKey: [String: String] = [:]
    public var expandedThinkingStepIds: Set<String> = []
    public var expandedEvidenceGroupIds: Set<String> = []
    public var collapsedLiveEvidenceGroupIds: Set<String> = []
    public var additionalEvidenceStepsByGroup: [String: Int] = [:]
    public var expandedTerminalStepIds: Set<String> = []
    public var collapsedFailedTerminalStepIds: Set<String> = []
    /// Monotonic counter bumped whenever any timeline expand/collapse or step feedback state mutates,
    /// guaranteeing O(1) collision-free invalidation of `ChatTimelineCollectionView`'s render fingerprint.
    public internal(set) var timelineInteractionRevision: UInt64 = 0
    /// Non-observing auto-scroll pin flag: `ChatTimelineViewController` maintains scroll pinning
    /// internally and `ChatScrollOverlayState` drives the floating scroll-to-bottom button so
    /// dragging away from the bottom never invalidates `CascadeChatViewController.body`.
    @ObservationIgnored public var isAutoScrollPinnedToBottom: Bool = true
    public var userScrollToBottomNonce: Int = 0
    public var unreadStreamingStepCount: Int = 0

    // MARK: - Composer, Model & Permission State (`UE07`, `UE08`, `UE09`)
    public static let defaultAutomationGuidedPrompt = "Guide me through creating an automated task"
    public var pendingDraftConversation: PendingDraftConversation? = nil
    public var homeDraft: ComposerDraft = .empty {
        didSet {
            guard !isApplyingPersistedDraftMutation else { return }
            persistHomeDraftIfNeeded(homeDraft)
        }
    }
    public var composerDraft: ComposerDraft = .empty {
        didSet {
            guard !isApplyingPersistedDraftMutation else { return }
            persistActiveConversationDraftIfNeeded(composerDraft)
        }
    }
    public var homeDraftText: String {
        get { homeDraft.plainText }
        set {
            guard newValue != homeDraft.plainText else { return }
            homeDraft = ComposerDraft.plain(newValue)
        }
    }
    public var composerDraftText: String {
        get { composerDraft.plainText }
        set {
            guard newValue != composerDraft.plainText else { return }
            composerDraft = ComposerDraft.plain(newValue)
        }
    }
    @ObservationIgnored public internal(set) var draftObjectsByCascadeId: [String: ComposerDraft] = [:]
    public var draftsByCascadeId: [String: String] {
        draftObjectsByCascadeId.mapValues(\.plainText)
    }
    @ObservationIgnored internal var draftCascadeOrder: [String] = []
    @ObservationIgnored internal var isApplyingPersistedDraftMutation: Bool = false
    @ObservationIgnored internal var lastPersistedHomeDraft: ComposerDraft? = nil
    @ObservationIgnored internal var composerDraftPersistDebounceTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var hasPendingComposerDraftPersist: Bool = false
    @ObservationIgnored private let composerDraftsPrefWriter = LatestWinsAsyncWriter<ComposerDraftPrefWrite>(
        label: "com.pocketion.composer-drafts.prefs",
        qos: .utility
    ) { write, _ in
        AntigravitySessionStore.writeComposerDraftsToPreferences(write.payload, key: write.key, preferencesStore: write.preferencesStore)
    }
    @ObservationIgnored private let pendingMarkReadsPrefWriter = LatestWinsAsyncWriter<PendingMarkReadPrefWrite>(
        label: "com.pocketion.pending-mark-reads.prefs",
        qos: .utility
    ) { write, _ in
        AntigravitySessionStore.writePendingMarkReadsToPreferences(write.records, key: write.key, preferencesStore: write.preferencesStore)
    }
    @ObservationIgnored private let confirmedReadGuardsPrefWriter = LatestWinsAsyncWriter<ConfirmedReadGuardPrefWrite>(
        label: "com.pocketion.confirmed-read-guards.prefs",
        qos: .utility
    ) { write, _ in
        AntigravitySessionStore.writeConfirmedReadGuardsToPreferences(write.guards, key: write.key, preferencesStore: write.preferencesStore)
    }
    public var composerAttachments: [ComposerAttachmentChip] = []
    /// `knownCommands`, with what it was made of.
    @ObservationIgnored internal var knownCommandsMade: (skills: [SkillSummary], live: [SlashCommandItem]?, names: KnownCommands)?
    public var stepFeedbackByStepId: [String: MessageFeedbackKind] = [:]
    public var isForkingConversation: Bool = false
    public var forkProgressTarget: ForkConversationTarget? = nil
    public var forkWarningBannerText: String? = nil

    public func dismissForkWarning() {
        forkWarningBannerText = nil
    }

    public func feedbackKind(for step: CascadeStep) -> MessageFeedbackKind? {
        stepFeedbackByStepId[step.id]
    }

    public func canForkStep(
        _ step: CascadeStep,
        isCloudConversation: Bool,
        isStepActivelyStreaming: Bool = false
    ) -> Bool {
        guard !isVerificationMode else { return false }
        guard !activeHostCapabilities.isMethodKnownUnsupported("ForkConversation") else { return false }
        return ForkConversationResult.canForkAssistantStep(
            step,
            isCloudConversation: isCloudConversation,
            isStepActivelyStreaming: isStepActivelyStreaming
        )
    }
    public var selectedModelConfig: CascadeModelConfig
    public var conversationModelConfigs: [String: CascadeModelConfig] = [:]
    public var availableModels: [CascadeModelConfig]
    public var availableAgents: [String]
    public var isRefreshingModels: Bool = false
    public var hasLiveModelCatalog: Bool = false
    public var hasFreshModelCatalogForSession: Bool = false
    public var modelCatalogScopeKey: String? = nil
    public var lastModelCatalogSyncedAt: Date? = nil
    /// Why the last refresh of the models brought nothing. Stays until the next one has ended; the models stay too.
    public var modelCatalogFailure: SheetListFailure? = nil
    public var accountPlanDisplayName: String? = nil
    public var isStarterOrFreeTier: Bool = false
    public var upgradeSubscriptionUri: String? = nil
    public var localPermissionPreset: AgentPermissionPreset = .requestReview
    public var remotePermissionPreset: AgentPermissionPreset = .turbo
    public var draftLocalPermissionOverride: AgentPermissionPreset? = nil
    public var draftRemotePermissionOverride: AgentPermissionPreset? = nil
    public var isSyncingPermissions: Bool = false
    public var isUpdatingLocalPermission: Bool = false
    public var isUpdatingRemotePermission: Bool = false
    public var localPermissionSyncedFromHost: Bool = false
    public var remotePermissionSyncedFromHost: Bool = false
    public var syncedPermissionHostName: String? = nil
    public var permissionSyncError: String? = nil
    @ObservationIgnored internal var permissionWriteEpoch: UInt64 = 0
    @ObservationIgnored internal var inFlightPermissionWrites: Int = 0
    public var isSlashPopupDismissedManually: Bool = false

    internal static let localPermissionDefaultsKey = "antigravity.ios.permissionPreset.local"
    internal static let remotePermissionDefaultsKey = "antigravity.ios.permissionPreset.remote"
    public static let appearanceModeDefaultsKey = "antigravity.ios.appearanceMode"
    public static let appLanguageDefaultsKey = "antigravity.ios.appLanguage"
    internal static let composerDraftsDefaultsKey = "antigravity.ios.composerDrafts.v1"
    internal static let maxPersistedDraftConversations = 50
    internal static let maxPersistedDraftLength = 16_000
    internal var hasModifiedAppearanceModeInSession: Bool = false
    internal var hasModifiedLanguageInSession: Bool = false
    internal var hasModifiedDisplayOptionsInSession: Bool = false
    @ObservationIgnored internal var appearancePreferencesSaveTask: Task<Void, Never>? = nil

    internal func recordKnownCloudIds(from items: [CascadeSummary]) {
        var missing: [String] = []
        for s in items where s.isCloud && !s.cascadeId.isEmpty {
            if !_knownCloudCascadeIds.contains(s.cascadeId) {
                missing.append(s.cascadeId)
            }
            let bare = AntigravityCloudDetector.bareCascadeIdentifier(s.cascadeId)
            if bare != s.cascadeId && !_knownCloudCascadeIds.contains(bare) {
                missing.append(bare)
            }
        }
        guard !missing.isEmpty else { return }
        withMutation(keyPath: \.knownCloudCascadeIds) {
            for id in missing {
                _knownCloudCascadeIds.insert(id)
            }
        }
        if let client = rpcClient {
            let discoveredCloudIds = items.filter { $0.isCloud && !$0.cascadeId.isEmpty }.map(\.cascadeId)
            if !discoveredCloudIds.isEmpty {
                Task {
                    for id in discoveredCloudIds {
                        await client.recordQualifiedCloudConversationId(id, fromDirectCloud: false)
                    }
                }
            }
        }
    }

    /// Pre-indexed O(1) lookup table for batch `isSummaryCloudRuntime` checks inside
    /// sidebar snapshot builds and conversation preload scheduling.
    public struct SummaryCloudLookupIndex: Sendable {
        private let knownCloudIds: Set<String>
        private let cloudIdIsCloud: [String: Bool]
        private let workspaceUriLowerIsCloud: [String: Bool]
        /// Maps project id/name to `true`/`false` ONLY when unique (matches `slugMatches.count == 1`).
        private let uniqueSlugIsCloud: [String: Bool?]

        public init(projects: [ProjectWorkspace], knownCloudIds: Set<String>) {
            self.knownCloudIds = knownCloudIds
            var cloudIds: [String: Bool] = [:]
            var uriMap: [String: Bool] = [:]
            var slugCount: [String: Int] = [:]
            var slugFirstIsCloud: [String: Bool] = [:]
            cloudIds.reserveCapacity(projects.count * 2)
            uriMap.reserveCapacity(projects.count)
            slugCount.reserveCapacity(projects.count * 2)

            for proj in projects {
                let isCloud = (proj.runtime == .cloud)
                if let cpid = proj.cloudProjectId, !cpid.isEmpty, cloudIds[cpid] == nil {
                    cloudIds[cpid] = isCloud
                }
                if !proj.id.isEmpty, cloudIds[proj.id] == nil {
                    cloudIds[proj.id] = isCloud
                }
                if !proj.workspaceUri.isEmpty {
                    let key = proj.workspaceUri.lowercased()
                    if uriMap[key] == nil {
                        uriMap[key] = isCloud
                    }
                }
                if !proj.id.isEmpty {
                    slugCount[proj.id, default: 0] += 1
                    if slugFirstIsCloud[proj.id] == nil { slugFirstIsCloud[proj.id] = isCloud }
                }
                if !proj.name.isEmpty && proj.name != proj.id {
                    slugCount[proj.name, default: 0] += 1
                    if slugFirstIsCloud[proj.name] == nil { slugFirstIsCloud[proj.name] = isCloud }
                }
            }
            var uniqueSlugs: [String: Bool?] = [:]
            uniqueSlugs.reserveCapacity(slugCount.count)
            for (slug, count) in slugCount {
                uniqueSlugs[slug] = (count == 1) ? slugFirstIsCloud[slug] : nil
            }
            self.cloudIdIsCloud = cloudIds
            self.workspaceUriLowerIsCloud = uriMap
            self.uniqueSlugIsCloud = uniqueSlugs
        }

        public func isSummaryCloudRuntime(_ summary: CascadeSummary) -> Bool {
            if summary.isCloud {
                return true
            }
            if AntigravityCloudDetector.isCloudWorkspaceURI(summary.workspaceUri, cascadeId: summary.cascadeId) {
                return true
            }
            if summary.workspaceUri.hasPrefix("file://")
                && !AntigravityCloudDetector.isPlaygroundScratchURI(summary.workspaceUri) {
                return false
            }
            if knownCloudIds.contains(summary.cascadeId) {
                return true
            }
            let bareId = AntigravityCloudDetector.bareCascadeIdentifier(summary.cascadeId)
            if bareId != summary.cascadeId && knownCloudIds.contains(bareId) {
                return true
            }
            if let cpid = summary.cloudProjectId, !cpid.isEmpty,
               let matched = cloudIdIsCloud[cpid] {
                return matched
            }
            if !summary.workspaceUri.isEmpty,
               let matched = workspaceUriLowerIsCloud[summary.workspaceUri.lowercased()] {
                return matched
            }
            if !summary.projectSlug.isEmpty,
               let maybeCloud = uniqueSlugIsCloud[summary.projectSlug],
               let isCloud = maybeCloud {
                return isCloud
            }
            return false
        }
    }

    /// Builds a reusable O(1) lookup index for batch `isSummaryCloudRuntime` resolution.
    public func makeSummaryCloudLookupIndex() -> SummaryCloudLookupIndex {
        SummaryCloudLookupIndex(projects: projects, knownCloudIds: knownCloudCascadeIds)
    }

    /// Determines accurately whether a conversation summary targets Antigravity Cloud vs a paired local Mac/PC,
    /// without letting a same-name Cloud project or stale Home selection hijack a local workspace.
    public func isSummaryCloudRuntime(_ summary: CascadeSummary) -> Bool {
        if summary.isCloud {
            return true
        }
        if AntigravityCloudDetector.isCloudWorkspaceURI(summary.workspaceUri, cascadeId: summary.cascadeId) {
            return true
        }
        if summary.workspaceUri.hasPrefix("file://")
            && !AntigravityCloudDetector.isPlaygroundScratchURI(summary.workspaceUri) {
            return false
        }
        if knownCloudCascadeIds.contains(summary.cascadeId) {
            return true
        }
        let bareId = AntigravityCloudDetector.bareCascadeIdentifier(summary.cascadeId)
        if bareId != summary.cascadeId && knownCloudCascadeIds.contains(bareId) {
            return true
        }
        if let cpid = summary.cloudProjectId, !cpid.isEmpty,
           let matchedCloud = projects.first(where: { $0.cloudProjectId == cpid || $0.id == cpid }) {
            return matchedCloud.runtime == .cloud
        }
        if !summary.workspaceUri.isEmpty,
           let matchedUri = projects.first(where: {
               $0.workspaceUri.caseInsensitiveCompare(summary.workspaceUri) == .orderedSame
           }) {
            return matchedUri.runtime == .cloud
        }
        if !summary.projectSlug.isEmpty {
            var matchedRuntime: Bool? = nil
            var matchCount = 0
            for proj in projects where proj.id == summary.projectSlug || proj.name == summary.projectSlug {
                matchCount += 1
                if matchCount > 1 { return false }
                matchedRuntime = (proj.runtime == .cloud)
            }
            if matchCount == 1, let matchedRuntime {
                return matchedRuntime
            }
            return false
        }
        return false
    }

    /// Resolves Cloud vs Local runtime for `cascadeId` even when `summary` has not arrived yet or was evicted.
    public func resolveEffectiveCloudRuntime(for cascadeId: String, summary: CascadeSummary? = nil) -> Bool {
        let effectiveSummary = summary ?? summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        if let effectiveSummary {
            return isSummaryCloudRuntime(effectiveSummary)
        }
        let bareId = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
        if knownCloudCascadeIds.contains(cascadeId) || knownCloudCascadeIds.contains(bareId) {
            return true
        }
        if AntigravityCloudDetector.isCloudWorkspaceURI(selectedWorkspaceUri, cascadeId: cascadeId) {
            return true
        }
        // A conversation that has no summary yet (just started from Home, before the server id's
        // summary arrives) runs in the workspace it was started in. When that workspace is a known
        // local project, the session is local even if `selectedProjectId` has not been reconciled yet
        // and `selectedProject` falls back to a Cloud project (seen in Batch E2E after a Cloud chat:
        // a local `sample_app_ai` chat rendered with the Cloud header and lost local @ file search).
        let selectedUri = selectedWorkspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        if selectedUri.hasPrefix("file://"),
           !AntigravityCloudDetector.isPlaygroundScratchURI(selectedUri),
           let uriProject = projects.first(where: { $0.workspaceUri == selectedUri && !$0.isNoProject }),
           uriProject.runtime != .cloud {
            return false
        }
        return isHomeSelectedProjectCloud
    }

    /// `true` when the currently selected Home project / host scope targets Antigravity Cloud.
    public var isHomeSelectedProjectCloud: Bool {
        if let proj = selectedProject, !proj.isNoProject {
            return proj.runtime == .cloud
        }
        if selectedHostScope == .antigravityCloud {
            return true
        }
        if case .localHost = selectedHostScope {
            return false
        }
        return selectedWorkspaceUri.hasPrefix("cloud://")
    }

    /// `true` when the active conversation or selected project targets Antigravity Cloud / Remote Agents.
    public var isActiveSessionCloud: Bool {
        if let draft = pendingDraftConversation, activeCascadeId.isEmpty {
            return draft.isCloud
        }
        return resolveEffectiveCloudRuntime(for: activeCascadeId, summary: activeSummary)
    }

    /// Returns the concrete permission preset for the specified runtime (`Auto` is supported on local projects).
    public func permissionPreset(isRemote: Bool) -> AgentPermissionPreset {
        (isRemote ? remotePermissionPreset : localPermissionPreset).resolvedForRuntime(isRemote: isRemote)
    }

    /// Active permission preset for the current session runtime (`Remote Permissions` vs local `Permissions`).
    public var activePermissionPreset: AgentPermissionPreset {
        get { permissionPreset(isRemote: isActiveSessionCloud) }
        set { setActivePermissionPreset(newValue) }
    }

    public func setActivePermissionPreset(_ preset: AgentPermissionPreset, isRemoteOverride: Bool? = nil) {
        permissionWriteEpoch &+= 1
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let resolved = preset.resolvedForRuntime(isRemote: isRemote)
        if !activeCascadeId.isEmpty && isRemote == isActiveSessionCloud {
            conversationPermissionPresets.removeValue(forKey: activeCascadeId)
        }
        if isRemote {
            remotePermissionPreset = resolved
            draftRemotePermissionOverride = nil
            if !isVerificationMode {
                preferencesStore.set(resolved.rawValue, forKey: Self.remotePermissionDefaultsKey)
            }
        } else {
            localPermissionPreset = resolved
            draftLocalPermissionOverride = nil
            appearancePreferences.globalPermissionPreset = resolved
            appearancePreferences.terminalSandboxEnabled = resolved.usesTerminalSandbox
            if !isVerificationMode {
                preferencesStore.set(resolved.rawValue, forKey: Self.localPermissionDefaultsKey)
                saveAppearancePreferences()
            }
        }
    }

    // MARK: - Structured Multi-Step Question State (`UE10`)
    public var questionSteps: [StructuredQuestionStepItem]
    public var activeQuestionStepIndex: Int = 1
    public var questionFreeformReplyDraft: String = ""

    // MARK: - Implementation Plan Review State (`UE11`)
    public var safeAutoAcceptEnabled: Bool
    public var activeTurnGrants: Set<String> = ["ReadOnlyWorkspace", "verification/*"]
    public var activeArtifacts: [ArtifactSnapshot]
    public var selectedArtifactPath: String = "/brain/implementation_plan.md"
    @ObservationIgnored public var resolvedEmbedCache: [String: ResolvedEmbedResource] = [:]
    public var planChanges: [PlanProposedFileChange]
    public var planComments: [PlanInlineComment]

    // MARK: - Multi-Turn Line-Level Diff Review State (`UE12`)
    public var activeTurnDiffs: [FilePatchDiff]
    public var isLoadingTurnDiffs: Bool = false
    /// Why the last live turn-diff load failed (cleared on the next attempt); `activeTurnDiffs` may still hold a fallback.
    public var turnDiffLoadFailure: DiffLoadFailure? = nil
    /// Why the last load of the artifacts failed. Stays until the next one has ended, so that a sheet can say so
    /// while it tries again; `activeArtifacts` keeps what was there.
    public var artifactsLoadFailure: SheetListFailure? = nil
    /// The computer has answered with the artifacts of this conversation, so that none of them means none.
    public internal(set) var hasReadArtifacts: Bool = false
    /// Whose artifacts and changed files are currently held in `activeArtifacts` / `activeTurnDiffs`.
    @ObservationIgnored internal var artifactsOwnerCascadeId: String = ""
    @ObservationIgnored internal var lastLiveTurnDiffFetchedCascadeId: String = ""
    @ObservationIgnored internal var lastLiveTurnDiffFetchedAt: TimeInterval = 0
    @ObservationIgnored internal var cachedSynthesizedDiffsKey: (cascadeId: String, stepCount: Int, mergeRev: Int64) = ("", -1, -1)
    @ObservationIgnored internal var cachedSynthesizedDiffs: [FilePatchDiff] = []
    public var pendingSelectedDiffFilePath: String? = nil
    public var selectedDiffTurn: Int = 3
    public var selectedDiffFileIndex: Int = 0
    public var selectedDiffLineNumber: Int? = 29
    public var activeLineCommentDraft: String
    public var diffComments: [DiffLineComment] = []
    public var lastDispatchedInteraction: CascadeUserInteractionPayload? = nil

    // MARK: - Per-Turn Changed Files Card & Scoped Turn Review State (isolated from `activeTurnDiffs`)
    public var turnChangesSummaries: [TurnChangesKey: TurnChangesEntry] = [:]
    public var scopedTurnDiffs: [TurnChangesKey: ScopedTurnDiffState] = [:]
    public var expandedTurnChangesKeys: Set<TurnChangesKey> = []
    public var turnChangesOfflineNoticeByKey: [TurnChangesKey: String] = [:]
    public var activeTurnDiffReviewScope: TurnDiffReviewScope? = nil
    /// Scoped `cascadeId|normalizedPath` keys currently submitting `Proceed` (prevents double taps).
    public var proceedingPlanKeys: Set<String> = []
    /// Scoped `cascadeId|normalizedPath` keys already proceeded in this session.
    public var proceededPlanKeys: Set<String> = []
    @ObservationIgnored internal var inFlightTurnChangesKeys: Set<TurnChangesKey> = []
    @ObservationIgnored internal var turnChangesFetchQueue: [(key: TurnChangesKey, cascadeId: String, stepIndex: Int, instanceUuid: String?, isCloud: Bool)] = []
    @ObservationIgnored internal var turnChangesQueueTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var turnChangesSummaryOrder: [TurnChangesKey] = []
    @ObservationIgnored internal var scopedTurnDiffOrder: [TurnChangesKey] = []
    @ObservationIgnored internal var cachedTurnAnchorsKey: (cascadeId: String, stepCount: Int, lastStepIndex: Int, isRunning: Bool) = ("", -1, -1, false)
    @ObservationIgnored internal var cachedTurnAnchorsByStepId: [String: TurnChangesAnchor] = [:]

    // MARK: - Antigravity 2.0 (v2.33) State: Quota, Permissions, Overview, /btw, Voice, Git VCS, Customizations & Appearance
    public var usageQuota: ModelUsageQuota = ModelUsageQuota(
        geminiWeeklyRemaining: 0.86,
        geminiFiveHourRemaining: 0.94,
        partnerWeeklyRemaining: 0.72,
        partnerFiveHourRemaining: 0.81,
        aiCreditOveragesEnabled: false,
        planDisplayName: "Google AI Ultra",
        geminiWeeklyResetLabel: "6d 16h",
        geminiFiveHourResetLabel: "2h 4m",
        partnerWeeklyResetLabel: "6d 21h",
        partnerFiveHourResetLabel: "2h 47m"
    )
    public var conversationPermissionPresets: [String: AgentPermissionPreset] = [:]
    public var permissionRules: [PermissionRuleEntry] = [
        PermissionRuleEntry(list: .allow, action: .readFile, target: "workspace/**"),
        PermissionRuleEntry(list: .ask, action: .command, target: "git push*"),
        PermissionRuleEntry(list: .deny, action: .readFile, target: "~/.ssh/**")
    ]
    public var conversationOverview: ConversationOverviewSnapshot = ConversationOverviewSnapshot() {
        didSet { refreshChatActivityButton() }
    }
    public var liveSwarmBoardByCascadeId: [String: SwarmBoardPayload] = [:] {
        didSet { refreshChatActivityButton() }
    }
    /// What `chatActivityButton` was last built from (`AntigravitySessionStore+ChatActivity.swift`).
    internal var shownChatActivity: ShownChatActivity?
    @ObservationIgnored internal var chatActivityTask: Task<Void, Never>?
    @ObservationIgnored internal var isChatActivityOutdated = false
    public var isRefreshingSwarmBoard: Bool = false
    /// Of the open conversation. It stays until the next answer.
    public var swarmBoardFailure: SheetListFailure?
    public var resolvedPullRequestsByKey: [String: GitHubPullRequestInfo] = [:]
    internal var externallyOpenedPullRequestKeys: Set<String> = []
    public var latestAppUpdateResult: AppUpdateCheckResult? = nil
    public var isCheckingAppUpdate: Bool = false
    public var sideQuestionThread: SideQuestionThread = SideQuestionThread()
    public var queuedMessages: [QueuedMessageItem] = [] {
        didSet {
            if oldValue != queuedMessages {
                onWatchCompanionStateDidChange?(false)
            }
        }
    }
    /// ID of the queued follow-up currently being edited in place inside the composer.
    /// While non-nil, automatic queue draining (`flushNextQueuedMessageIfIdle`) is paused so
    /// the queue waits until the user saves (`✓`) or cancels (`✕`).
    public var editingQueuedMessageId: String? = nil
    /// Default grace window before an ephemeral `"Unsent · Re-edit"` tombstone auto-dismisses.
    public static let defaultUnsentQueuedTombstoneAutoDismissInterval: TimeInterval = 5.0
    /// Ephemeral `"Unsent · Re-edit"` tombstones left in place when a queued follow-up is unsent.
    /// Auto-dismissed after `unsentQueuedTombstoneAutoDismissInterval` (5s) or earlier when the
    /// active turn finishes, is stopped, or queued messages are flushed.
    public var unsentQueuedMessages: [UnsentQueuedMessageTombstone] = []
    @ObservationIgnored internal var unsentQueuedTombstoneAutoDismissInterval: TimeInterval = AntigravitySessionStore.defaultUnsentQueuedTombstoneAutoDismissInterval
    @ObservationIgnored internal var unsentQueuedTombstoneDismissTasks: [String: Task<Void, Never>] = [:]
    internal var nextQueuedMessageSlotOrder: Int = 0
    internal var hasDeferredQueueFlushWhileEditing: Bool = false
    internal var preEditQueuedComposerDraft: ComposerDraft? = nil
    internal var preEditQueuedComposerAttachments: [ComposerAttachmentChip]? = nil
    internal struct PendingDeletedQueuedEntry: Equatable, Sendable {
        var localId: String
        var serverMessageId: String?
        var clientMessageId: String?
        var normalizedText: String
        var attachmentCount: Int
        var createdAt: Date
        var seenOnServer: Bool
        var deleteInFlightServerIds: Set<String>
        var allowTextFallback: Bool
    }

    @ObservationIgnored internal var serverPendingSteersByCascadeId: [String: [PendingAgentMessage]] = [:]
    @ObservationIgnored internal var inFlightServerQueueIds: Set<String> = []
    @ObservationIgnored internal var inFlightServerQueueTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var pendingDeletedQueuedByCascadeId: [String: [PendingDeletedQueuedEntry]] = [:]
    @ObservationIgnored internal var orphanQueueReapTasksByCascadeId: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var pendingDeletedQueuedTtlSeconds: TimeInterval = 90.0
    @ObservationIgnored internal var heldForEditServerQueueIdsByCascadeId: [String: Set<String>] = [:]
    @ObservationIgnored internal var queueServerMutationTaskByCascadeId: [String: Task<Void, Never>] = [:]
    public var customizations: CustomizationsCatalog = CustomizationsCatalog.empty
    public var customizationsLoadPhase: CustomizationsLoadPhase = .idle
    @ObservationIgnored internal var startedPluginsPageReads = 0
    @ObservationIgnored internal var runningPluginsPageReads = 0
    public var customizationsErrorMessage: String? = nil
    /// Why the last read of the plugins failed, until one succeeds.
    public internal(set) var customizationsFailure: SheetListFailure?
    public var customizationsHostName: String? = nil
    public var customizationsScopeKey: String? = nil
    public var customizationsPresentationScope: CustomizationsPresentationScope = .global
    public var isRefreshingCustomizations: Bool = false
    /// True once `customizations` has been hydrated from a real host fetch
    /// (prevents offline ESDD fixture skills from polluting live hosts' `/` slash menu).
    public var hasLiveCustomizationsCatalog: Bool = false
    /// Live Desktop slash commands fetched from upstream `GetSlashCommands`, `GetAllSkills`,
    /// `GetAllWorkflows`, and `ListMcpPrompts` (`nil` until hydrated or when offline / Cloud).
    public var liveSlashCommands: [SlashCommandItem]? = nil
    public var isRefreshingSlashCommands: Bool = false
    internal var lastSlashCommandsFetchDate: Date? = nil
    internal var lastSlashCommandsScopeKey: String? = nil
    internal var lastSlashCommandsIncomplete: Bool = false
    internal var lastSlashCommandsFailedDate: Date? = nil
    internal var lastSlashCommandsFailedScopeKey: String? = nil
    public var appearancePreferences: AppAppearancePreferences = AppAppearancePreferences()
    public var diffCompareMode: DiffCompareMode = .turn
    public var gitCommitDraft: GitCommitDraft = GitCommitDraft()
    public var lastCommitResult: GitCommitResult? = nil
    public var imageRegionComments: [ImageRegionComment] = []
    public var isScheduledFilterActive: Bool = false
    public var remoteSearchResults: [CascadeSummary] = []
    public var isSearchingAllConversations: Bool = false
    public var manuallyCancelledCascadeIds: Set<String> = []
    @ObservationIgnored internal var lastMessageAtManualStop: [String: Int] = [:]
    internal var swarmWorkerRoutes: [String: CascadeSummary] = [:]
    public var locallyCreatedEmptyCascadeIds: Set<String> = []
    public var lastNotificationEvent: (id: String, title: String, body: String, cascadeId: String)? = nil
    /// Direct callback fired synchronously on `MainActor` for every eligible status-transition
    /// notification (works both in foreground and during iOS background grace-window polling
    /// without dropping sibling transitions in the same batch).
    public var onLocalNotificationEvent: (@MainActor (LocalNotificationEvent) -> Void)? = nil
    /// Direct callback fired synchronously on `MainActor` when the user dispatches a message or
    /// starts an agent task, allowing `NotificationCoordinator` to request notification permission
    /// contextually instead of interrupting cold launch.
    public var onUserTaskDispatched: (@MainActor () -> Void)? = nil

    /// Says on `MainActor` what has happened, once for each act, so that the app can play it.
    @ObservationIgnored public var onFeel: (@MainActor (PocketIonFeel) -> Void)? = nil
    /// Failed messages and requests that were noticed already, played or not.
    @ObservationIgnored internal var feltFailedMessages: Set<String> = []
    @ObservationIgnored internal var feltRequests: Set<String> = []
    /// Conversations that are known to ask although their steps don't show it yet. Seeing that request is no news.
    @ObservationIgnored internal var conversationsKnownToAsk: Set<String> = []
    @ObservationIgnored internal let createdAt = Date()

    /// Optional hook fired whenever Watch-relevant state (`summaries` or `stepsByCascadeId`) changes.
    /// `immediate == true` signals a waiting-approval transition or resolution that should bypass coalescing.
    @ObservationIgnored public var onWatchCompanionStateDidChange: (@MainActor (_ immediate: Bool) -> Void)? = nil
    /// Optional provider supplying Apple Watch bridge and Watch-side performance/battery telemetry lines
    /// for `connectionDiagnosticsReport()`.
    @ObservationIgnored public var watchDiagnosticsLinesProvider: (@MainActor () -> [String])? = nil

    /// Tracks per-background-suspension-cycle transport pool resets so the first Watch/notification wakeup
    /// gets fresh sockets while consecutive polls within the same cycle reuse warm HTTP/2 connections.
    @ObservationIgnored internal var backgroundSuspensionCycleId: UInt64 = 0
    @ObservationIgnored internal var lastResetBackgroundSuspensionCycleId: UInt64 = 0
    @ObservationIgnored internal var lastBackgroundActionPoolResetAt: Date? = nil

    internal func notifyUserTaskDispatched() {
        guard !isVerificationMode, !isInteractiveDemoMode else { return }
        guard hasPairedBackend || isLiveBackendConnected else { return }
        onUserTaskDispatched?()
    }

    public func checkForAppUpdate(
        currentVersion: String,
        channel: AppDistributionChannel = PocketIonAppMetadata.detectDistributionChannel(),
        iosAppStoreId: String = PocketIonAppMetadata.configuredAppStoreId(),
        forceRefresh: Bool = false
    ) async -> AppUpdateCheckResult {
        if isVerificationMode {
            let normalized = SemanticVersionComparator.normalize(currentVersion)
            let version = normalized.isEmpty ? currentVersion : normalized
            let result = AppUpdateCheckResult(
                status: .upToDate,
                currentVersion: version,
                latestVersion: version,
                releasePageURL: PocketIonAppMetadata.githubReleasesURLString,
                sourceLabel: "GitHub Releases"
            )
            if latestAppUpdateResult != result {
                latestAppUpdateResult = result
            }
            return result
        }

        if isCheckingAppUpdate && !forceRefresh, let existing = latestAppUpdateResult {
            return existing
        }

        isCheckingAppUpdate = true
        defer { isCheckingAppUpdate = false }

        let resolved: AppUpdateCheckResult
        if let engine = kmpEngine,
           let kmpResult = await engine.checkForAppUpdate(
               currentVersion: currentVersion,
               channel: channel,
               iosAppStoreId: iosAppStoreId,
               forceRefresh: forceRefresh
           ) {
            resolved = kmpResult
        } else {
            resolved = await AppReleaseUpdateResolver.shared.checkForUpdate(
                currentVersion: currentVersion,
                channel: channel,
                iosAppStoreId: iosAppStoreId
            )
        }

        if resolved.status != .failed || latestAppUpdateResult == nil {
            if latestAppUpdateResult != resolved {
                latestAppUpdateResult = resolved
            }
        }
        return resolved
    }
    /// Tracks whether the iOS app scene is currently active in the foreground so alerts for the
    /// open chat are suppressed only while actively viewed on screen.
    public var isAppInForeground: Bool = true
    internal var lastNotifiedAlertSignatureByCascadeId: [String: String] = [:]

    // MARK: - Live Backend Connectivity & Auth State
    public var isVerificationMode: Bool = false
    public var isInteractiveDemoMode: Bool = false
    public var isInitialSessionCheckComplete: Bool = false
    /// What the phone has stored is on Home, or there is nothing stored. The launch picture waits for it, never for the
    /// network. It doesn't go back to false.
    public var isLaunchDataReady: Bool = false
    public var hasPairedBackend: Bool = false
    @ObservationIgnored private var _isLiveBackendConnected: Bool = false
    public var isLiveBackendConnected: Bool {
        get {
            access(keyPath: \.isLiveBackendConnected)
            return _isLiveBackendConnected
        }
        set {
            guard _isLiveBackendConnected != newValue else { return }
            withMutation(keyPath: \.isLiveBackendConnected) {
                _isLiveBackendConnected = newValue
            }
        }
    }
    /// Whether Antigravity Cloud (`aicode.clients6.google.com` Direct OnePlatform) is reachable,
    /// decoupled from local Mac Cloud Relay instance reachability (`isLiveBackendConnected`).
    @ObservationIgnored private var _isCloudOnline: Bool = false
    public var isCloudOnline: Bool {
        get {
            access(keyPath: \.isCloudOnline)
            return _isCloudOnline
        }
        set {
            guard _isCloudOnline != newValue else { return }
            withMutation(keyPath: \.isCloudOnline) {
                _isCloudOnline = newValue
            }
        }
    }
    @ObservationIgnored private var _isConnectingToBackend: Bool = false
    public var isConnectingToBackend: Bool {
        get {
            access(keyPath: \.isConnectingToBackend)
            return _isConnectingToBackend
        }
        set {
            guard _isConnectingToBackend != newValue else { return }
            withMutation(keyPath: \.isConnectingToBackend) {
                _isConnectingToBackend = newValue
            }
        }
    }
    @ObservationIgnored private var _connectionStatusText: String = "Not Connected"
    public var connectionStatusText: String {
        get {
            access(keyPath: \.connectionStatusText)
            return _connectionStatusText
        }
        set {
            guard _connectionStatusText != newValue else { return }
            withMutation(keyPath: \.connectionStatusText) {
                _connectionStatusText = newValue
            }
        }
    }
    public var connectionErrorText: String? = nil
    public var lastPingLatencyMs: Int? = nil
    @ObservationIgnored private var _availableRelayInstances: [RelayInstanceInfo] = []
    public var availableRelayInstances: [RelayInstanceInfo] {
        get {
            access(keyPath: \.availableRelayInstances)
            return _availableRelayInstances
        }
        set {
            let semanticChanged = Self.relayInstancesHaveSemanticDifference(_availableRelayInstances, newValue)
            if semanticChanged {
                withMutation(keyPath: \.availableRelayInstances) {
                    _availableRelayInstances = newValue
                }
            } else {
                _availableRelayInstances = newValue
            }
        }
    }
    @ObservationIgnored private var _isRefreshingRelayHosts: Bool = false
    public var isRefreshingRelayHosts: Bool {
        get {
            access(keyPath: \.isRefreshingRelayHosts)
            return _isRefreshingRelayHosts
        }
        set {
            guard _isRefreshingRelayHosts != newValue else { return }
            withMutation(keyPath: \.isRefreshingRelayHosts) {
                _isRefreshingRelayHosts = newValue
            }
        }
    }
    /// Relay computers removed on this device, with the removal time. See `withoutRemovedHosts(_:)`.
    @ObservationIgnored internal var removedRelayHosts: [String: Date] = [:]
    @ObservationIgnored private var _deletingHostIds: Set<String> = []
    public var deletingHostIds: Set<String> {
        get {
            access(keyPath: \.deletingHostIds)
            return _deletingHostIds
        }
        set {
            guard _deletingHostIds != newValue else { return }
            withMutation(keyPath: \.deletingHostIds) {
                _deletingHostIds = newValue
            }
        }
    }
    public var activeAuthUser: String = "0"
    public var userDisplayName: String? = nil
    public var lastScannedRelayURL: String = ""
    /// Where a relay attempt goes, until the relay has answered. So long `activeHost` can be the computer of an attempt
    /// before. `nil` for a direct connection. Only for the name that is shown (`connectingComputerName`).
    public internal(set) var unansweredRelayLink: String?

    /// Whether at least one paired local Desktop host is currently online.
    public var hasAnyOnlineLocalHost: Bool {
        guard hasPairedBackend, isDeviceNetworkReachable else { return false }
        if activeHost.channel == .cloudRelay {
            guard !isCloudReauthRequired else { return false }
            return availableRelayInstances.contains(where: \.status.isReachable)
                || (isLiveBackendConnected && activeHost.isOnline)
        }
        return isLiveBackendConnected && activeHost.isOnline
    }

    /// Whether Antigravity Cloud is online via Direct OnePlatform while all local Desktop hosts are offline.
    public var isCloudOnlyConnected: Bool {
        hasPairedBackend
            && isDeviceNetworkReachable
            && activeHost.channel == .cloudRelay
            && isCloudOnline
            && !isCloudReauthRequired
            && !hasAnyOnlineLocalHost
    }

    /// True once at least one Cloud sync pass has completed in this session (so switching to Cloud
    /// with zero named Cloud projects shows `"No Project"` cleanly instead of flashing `"Loading..."`).
    public var hasCompletedCloudSync: Bool {
        lastCloudActiveSyncAt > .distantPast || (isCloudOnline && lastFullSyncAt > .distantPast)
    }

    /// Resolved greeting display name: uses the deterministic `"Alex"` fixture ONLY in offline
    /// ESDD verification mode; live mode uses the real user's name from `GetUserStatus` (or `nil`
    /// for a clean nameless greeting).
    public var homeGreetingDisplayName: String? {
        if isVerificationMode && !hasPairedBackend && !isLiveBackendConnected {
            return UserGreetingFormatter.formatGreetingName(userDisplayName) ?? "Alex"
        }
        return UserGreetingFormatter.formatGreetingName(userDisplayName)
    }

    public var homeHeroGreetingText: String {
        UserGreetingFormatter.homeHeroGreeting(
            displayName: homeGreetingDisplayName,
            language: appearancePreferences.language
        )
    }

    public var homeHeroSubtitleText: String {
        UserGreetingFormatter.homeHeroSubtitle(
            language: appearancePreferences.language
        )
    }

    public var homeAddContextBackdropGreetingText: String {
        UserGreetingFormatter.addContextBackdropGreeting(
            displayName: homeGreetingDisplayName,
            language: appearancePreferences.language
        )
    }

    public var homeCompactBackdropGreetingText: String {
        UserGreetingFormatter.compactBackdropGreeting(
            displayName: homeGreetingDisplayName,
            language: appearancePreferences.language
        )
    }
    public typealias FailedSendSnapshot = PersistedFailedSendRecord

    public static let defaultOutboxBackoffDelaysSeconds: [TimeInterval] = [2.0, 5.0, 12.0, 25.0]
    public static let maxOutboxAutoRetries: Int = 4
    /// How long a queued message may wait for a connection before the user has to confirm sending it.
    public nonisolated static let staleOutboxTTLSeconds: TimeInterval = 600.0

    @ObservationIgnored private var _isLoadingSteps: Bool = false
    public var isLoadingSteps: Bool {
        get {
            access(keyPath: \.isLoadingSteps)
            return _isLoadingSteps
        }
        set {
            guard _isLoadingSteps != newValue else { return }
            withMutation(keyPath: \.isLoadingSteps) {
                _isLoadingSteps = newValue
            }
        }
    }
    /// Semantic alias mirrored 1:1 with KMP `CascadeChatState.isLoadingInitialChat`.
    /// Strictly isolated from `isSyncingLatestSteps` and `historyPaginationTopStateByCascadeId`.
    public var isLoadingInitialChat: Bool {
        isLoadingSteps
    }
    @ObservationIgnored private var _isSyncingLatestSteps: Bool = false
    public var isSyncingLatestSteps: Bool {
        get {
            access(keyPath: \.isSyncingLatestSteps)
            return _isSyncingLatestSteps
        }
        set {
            guard _isSyncingLatestSteps != newValue else { return }
            withMutation(keyPath: \.isSyncingLatestSteps) {
                _isSyncingLatestSteps = newValue
            }
        }
    }
    /// Unified per-cascade history pagination top-slot state mirrored 1:1 with KMP
    /// `CascadeChatState.historyPaginationTopStateByCascadeId`.
    /// Strictly independent of `isLoadingInitialChat` (`isLoadingSteps`) and `isSyncingLatestSteps`.
    @ObservationIgnored private var _historyPaginationTopStateByCascadeId: [String: HistoryPaginationTopState] = [:]
    public var historyPaginationTopStateByCascadeId: [String: HistoryPaginationTopState] {
        get {
            access(keyPath: \.historyPaginationTopStateByCascadeId)
            return _historyPaginationTopStateByCascadeId
        }
        set {
            guard _historyPaginationTopStateByCascadeId != newValue else { return }
            withMutation(keyPath: \.historyPaginationTopStateByCascadeId) {
                _historyPaginationTopStateByCascadeId = newValue
            }
        }
    }
    public var activeHistoryPaginationTopState: HistoryPaginationTopState {
        historyPaginationTopState(for: activeCascadeId)
    }
    public func historyPaginationTopState(for cascadeId: String) -> HistoryPaginationTopState {
        guard !cascadeId.isEmpty else { return .idle }
        return historyPaginationTopStateByCascadeId[cascadeId] ?? .idle
    }
    public func setHistoryPaginationTopState(_ state: HistoryPaginationTopState, for cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let previous = _historyPaginationTopStateByCascadeId[cascadeId] ?? .idle
        guard previous != state else { return }
        let visualChanged = previous.phase != state.phase
            || previous.errorMessage != state.errorMessage
            || previous.wasPromotedFromSilentPrefetch != state.wasPromotedFromSilentPrefetch
        if visualChanged {
            withMutation(keyPath: \.historyPaginationTopStateByCascadeId) {
                if state == .idle {
                    _historyPaginationTopStateByCascadeId.removeValue(forKey: cascadeId)
                } else {
                    _historyPaginationTopStateByCascadeId[cascadeId] = state
                }
            }
        } else {
            // Internal bookkeeping (`isAtTopBoundary`, `isLocalExpandPending`,
            // `localExpandStartedAtMonotonicMs`, silent prefetch range) changed without altering
            // any visible top-slot UI — update backing storage directly to avoid triggering a full
            // `CascadeChatViewController.body` flush mid-scroll.
            if state == .idle {
                _historyPaginationTopStateByCascadeId.removeValue(forKey: cascadeId)
            } else {
                _historyPaginationTopStateByCascadeId[cascadeId] = state
            }
        }
    }
    /// Cascade identifier currently running an active (non-sleeping) foreground step sync.
    public var inFlightStepSyncCascadeId: String? = nil
    /// Cascade identifier currently loading an earlier server history page (`loadFullHistoryForCascade`).
    public var loadingEarlierHistoryCascadeId: String? = nil
    /// Tracks the last failed earlier-history page request per cascade so auto-preload pauses until retry.
    public var earlierHistoryLoadFailureByCascadeId: [String: EarlierHistoryLoadFailure] = [:]
    /// Unified read-request deduplication & interval-subtraction coordinator for earlier history paging.
    @ObservationIgnored public let historyReadCoordinator = ReadRequestCoordinator()
    /// Deterministic monotonic-clock paging & prefetch policy engine mirrored from KMP.
    @ObservationIgnored public let historyPagingEngine = ChatHistoryScrollPagingEngine()
    /// Range cache holding speculatively prefetched remote history steps before they are revealed into `stepsByCascadeId`.
    @ObservationIgnored public var prefetchedHistoryStepsByCascadeId: [String: [Int: CascadeStep]] = [:]
    /// Per-cascade monotonic data version bumped on rollback/revert/invalidation to reject stale remote responses.
    @ObservationIgnored internal var historyDataVersionByCascadeId: [String: Int64] = [:]
    /// Dedicated task handle for explicit earlier-history loads (decoupled from tail live `stepPollingTask`).
    @ObservationIgnored public var earlierHistoryPageTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var earlierHistoryExplicitTaskToken: UInt64 = 0
    /// Bounded auto-backfill task chasing past a process-only initial tail until a readable message lands.
    @ObservationIgnored internal var processOnlyInitialBackfillTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var processOnlyInitialBackfillAttemptedKeys: Set<String> = []
    @ObservationIgnored internal var processOnlyInitialBackfillRestartedKeys: Set<String> = []
    /// Dedicated task handle for speculative earlier-history prefetches (`POST_ENTRY_IDLE` / `SCROLL_PROGRESS`).
    @ObservationIgnored public var speculativeHistoryPrefetchTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var speculativeHistoryPrefetchCascadeId: String? = nil
    @ObservationIgnored internal var speculativeHistoryPrefetchTaskToken: UInt64 = 0
    /// Mutable handle for an in-flight silent prefetch so arriving at the top promotes it to reveal-on-arrival
    /// without launching a duplicate RPC.
    internal final class InFlightHistoryPrefetchBox: @unchecked Sendable {
        let token: UInt64
        let cascadeId: String
        let requestedInterval: StepInterval
        var promotedToReveal: Bool = false

        init(token: UInt64, cascadeId: String, requestedInterval: StepInterval) {
            self.token = token
            self.cascadeId = cascadeId
            self.requestedInterval = requestedInterval
        }
    }
    @ObservationIgnored internal var activeSpeculativeHistoryPrefetchBox: InFlightHistoryPrefetchBox? = nil
    /// Per-cascade 150ms delayed-loading timer tasks for local history expansion.
    @ObservationIgnored internal var localExpandDelayTaskByCascadeId: [String: Task<Void, Never>] = [:]
    /// Optional testing hook to simulate circuit-breaker open state.
    @ObservationIgnored public var isHistoryCircuitBreakerOpenForTesting: Bool? = nil
    /// Foreground lifecycle state used by the unified paging policy.
    @ObservationIgnored public var isAppInForegroundForPaging: Bool = true
    public var stepLoadErrorText: String? = nil {
        didSet { if stepLoadFailure != nil { stepLoadFailure = nil } }
    }
    /// Why the messages of the open conversation could not be read. Set after `stepLoadErrorText` and gone with it;
    /// nil when that text is about something else, a failed send for example.
    public internal(set) var stepLoadFailure: SheetListFailure? = nil
    public internal(set) var stepReadTimeoutSince: Date?
    public internal(set) var stepReadTimeoutCascadeId: String?
    public var lastFailedSendByCascadeId: [String: FailedSendSnapshot] = [:] {
        didSet { feelFailedMessages(before: oldValue) }
    }
    public var retryingOutboxByCascadeId: [String: KmpOutboxRetryInfo] = [:]
    public var activeFailedSend: FailedSendSnapshot? {
        lastFailedSendByCascadeId[activeCascadeId]
    }
    public var activeRetryingOutbox: KmpOutboxRetryInfo? {
        retryingOutboxByCascadeId[activeCascadeId]
    }
    public func hasFailedSend(for cascadeId: String) -> Bool {
        lastFailedSendByCascadeId[cascadeId] != nil
    }
    public func isRetryingSend(for cascadeId: String) -> Bool {
        retryingOutboxByCascadeId[cascadeId] != nil
    }
    public var cloudAgentWarmingUp: Bool = false
    @ObservationIgnored private var _connectionLifecyclePhase: ConnectionLifecyclePhase = .disconnected
    public var connectionLifecyclePhase: ConnectionLifecyclePhase {
        get {
            access(keyPath: \.connectionLifecyclePhase)
            return _connectionLifecyclePhase
        }
        set {
            guard _connectionLifecyclePhase != newValue else { return }
            withMutation(keyPath: \.connectionLifecyclePhase) {
                _connectionLifecyclePhase = newValue
            }
        }
    }
    public var isDeviceNetworkReachable: Bool = true
    public var isNetworkingSuspended: Bool = false
    public var recentConnectionDiagnostics: [ConnectionDiagnosticEvent] = []
    internal var isSwiftSummaryStreamInShortPollingFallback: Bool = false
    @ObservationIgnored internal var consecutiveSwiftSummaryStreamErrors: Int = 0
    @ObservationIgnored internal var nextSwiftSummaryStreamRetryAt: Date = .distantPast
    @ObservationIgnored internal var pendingBackgroundSuspensionTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var backgroundGraceGeneration: Int = 0
    @ObservationIgnored public let launchResumeTimeline: LaunchResumeTimeline = LaunchResumeTimeline()
    internal var shortBackgroundGraceSeconds: TimeInterval = ConnectionPowerPolicy.shortBackgroundGraceSeconds
    internal var softOfflineConfirmDelaySeconds: TimeInterval = ConnectionPowerPolicy.softOfflineRecheckDelaySeconds
    internal var automationRunNowPollDelaysSeconds: [TimeInterval] = [0.35, 0.65, 1.2, 2.0, 4.0, 8.0]
    internal var networkHandoffSettleSeconds: TimeInterval = ConnectionPowerPolicy.networkHandoffSettleSeconds
    @ObservationIgnored internal var lastSettledNetworkFingerprint: String? = nil
    @ObservationIgnored internal var lastPassiveOfflineRecoveryAttemptAt: Date = .distantPast
    /// Cascade IDs whose fetched/preloaded steps confirmed an unresolved `.waiting`/`.blocked` step
    /// at the tail of the latest turn, protecting their `.waiting` badge from being clobbered by a
    /// stale remote `CASCADE_RUN_STATUS_IDLE` or `RUNNING` summary.
    @ObservationIgnored internal var stepConfirmedWaitingCascadeIds: Set<String> = []
    /// Per-host transport vs. business-sync health tracker (pure Swift mirror of KMP `HostSyncHealthTracker`).
    @ObservationIgnored public let hostSyncHealthTracker = HostSyncHealthTracker()
    /// Unified approval discovery, anti-overwrite, lifecycle, and bounded catch-up coordinator.
    @ObservationIgnored public let approvalSyncCoordinator = ApprovalSyncCoordinator()
    @ObservationIgnored internal var boundedApprovalCatchUpTask: Task<Void, Never>? = nil
    /// Monotonic revision bumped whenever `hostSyncHealthTracker` or `approvalSyncCoordinator` mutates
    /// so leaf Home status pills can re-render without broad store invalidations.
    public var syncHealthRevision: Int = 0
    internal var kmpDisplayStatusByHost: [String: HostBusinessSyncState] = [:]
    @ObservationIgnored internal var hostStatusPresenter = HostStatusPresenter()
    @ObservationIgnored internal var isFollowingHostStatus = false

    /// `true` when the summary push stream degraded after repeated weak-network failures and
    /// unary HTTP short-polling fallback is actively keeping conversations synchronized.
    public var isUsingShortPollingFallback: Bool {
        if let kmpEngine {
            return kmpEngine.isUsingShortPollingFallback
        }
        return isSwiftSummaryStreamInShortPollingFallback
    }
    public var reconnectAttemptCount: Int = 0
    public var nextReconnectAt: Date? = nil
    public var pendingOutboxCount: Int = 0
    public var selectedHostScope: AgentsHostFilterScope = .allHosts {
        didSet {
            if !Self.isSameComputer(oldValue, selectedHostScope) { automationSetupIssue = nil }
            guard oldValue != selectedHostScope, hasPairedBackend, !isVerificationMode else { return }
            kmpEngine?.syncSelectedHostScope(selectedHostScope)
        }
    }
    public var selectionGeneration: Int64 = 0
    public var isSwitchingHost: Bool = false
    public var isVerifyingSelectedHost: Bool = false
    public var verifyingTargetHostId: String? = nil
    public var isHydratingSelectedHostMetadata: Bool = false
    public var targetVerificationState: HostTargetVerificationState? = nil
    public var refreshingHostScopeKeys: Set<String> = []
    @ObservationIgnored public let deviceSwitchTelemetry = DeviceSwitchTelemetryRecorder()
    public var hostCapabilitiesByKey: [String: HostCapabilityProfile] = [:]
    public var compatibilityNoticeText: String? = nil {
        didSet {
            if let text = compatibilityNoticeText,
               !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                compatibilityNoticeRevision &+= 1
            } else if oldValue != nil {
                dismissActionFeedback(id: noticeFeedbackId(compatibilityNoticeRevision))
            }
        }
    }
    internal private(set) var compatibilityNoticeRevision: UInt64 = 0
    public var lastRecordedErrorCode: String? = nil
    public var lastRecordedErrorTimestamp: Date? = nil
    public var isCloudReauthRequired: Bool = false
    /// The computer on the local network that answered with 401 or 403. It says so until it lets this iPhone in, or until
    /// it isn't there at all.
    public internal(set) var signInRefusedHostId: String?
    public var isPresentingCloudReauthSheet: Bool = false
    public var shouldClearCookiesOnNextCloudReauth: Bool = false
    public private(set) var interactiveCloudSignInSheetCount: Int = 0

    /// Process-wide counter for any interactive `CloudRelaySignInSheet` currently visible (whether
    /// hosted by `AntigravityShellController` or a local view sheet on Home/Settings/Welcome/Automations).
    public private(set) static var globalInteractiveCloudSignInSheetCount: Int = 0

    public var isAnyCloudSignInSheetPresented: Bool {
        isPresentingCloudReauthSheet
            || interactiveCloudSignInSheetCount > 0
            || Self.globalInteractiveCloudSignInSheetCount > 0
    }

    public func beginInteractiveCloudSignInPresentation() {
        interactiveCloudSignInSheetCount += 1
    }

    public func endInteractiveCloudSignInPresentation() {
        interactiveCloudSignInSheetCount = max(0, interactiveCloudSignInSheetCount - 1)
    }

    public static func beginGlobalInteractiveCloudSignInPresentation() {
        globalInteractiveCloudSignInSheetCount += 1
    }

    public static func endGlobalInteractiveCloudSignInPresentation() {
        globalInteractiveCloudSignInSheetCount = max(0, globalInteractiveCloudSignInSheetCount - 1)
    }

    /// Whether the Home screen should display the amber Google Sign-In expired banner.
    /// Hidden while a connection handshake or host switch is actively in progress so returning from
    /// `CloudRelaySignInSheet` (or restoring a session) never flashes a stale expired prompt under a spinner.
    public var shouldShowHomeCloudReauthBanner: Bool {
        let usesLiveData = !isVerificationMode || hasPairedBackend || isLiveBackendConnected
        guard usesLiveData,
              activeHost.channel == .cloudRelay,
              !isConnectingToBackend,
              !isSwitchingHost,
              connectionLifecyclePhase != .connecting else {
            return false
        }
        return isCloudReauthRequired
            || connectionStatusText.contains("Expired")
            || (connectionErrorText?.lowercased().contains("unauthorized") ?? false)
            || (connectionErrorText?.lowercased().contains("sign-in required") ?? false)
    }

    /// Runtime-discovered compatibility profile for the currently active host.
    public var activeHostCapabilities: HostCapabilityProfile {
        let candidateKeys: [String] = {
            var keys: [String] = []
            if !activeHost.instanceId.isEmpty {
                keys.append(activeHost.instanceId)
            }
            if activeHost.channel == .directHost, let host = activeHost.endpointURL.host {
                if let port = activeHost.endpointURL.port {
                    keys.append("direct:\(host):\(port)")
                }
                keys.append("direct:\(host)")
            }
            return keys
        }()
        for key in candidateKeys {
            if let profile = hostCapabilitiesByKey[key] {
                return profile
            }
        }
        return HostCapabilityProfile(
            hostKey: candidateKeys.first ?? "default",
            reportedVersion: activeHost.version
        )
    }

    /// Per-version dismissed compatibility banner keys (reset automatically when PC or app version changes).
    public var dismissedCompatibilityKeys: Set<String> = []
    /// Most recent protocol/send failure message (cleared on successful send/refresh) used for non-blocking version diagnosis.
    public var lastProtocolCompatibilityError: String? = nil

    /// Bidirectional Desktop <-> Mobile version compatibility assessment for the active host.
    /// Strictly non-blocking: never locks out chat or approvals by version number alone.
    public var desktopVersionCompatibility: DesktopCompatibilityAssessment {
        // Without a paired computer there is nothing to prompt about, as with one that is offline.
        let hasHost = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let isReachable = activeHost.isOnline || isLiveBackendConnected
        return DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion: activeHost.version,
            isHostOffline: !hasHost || !isReachable,
            capabilityProfile: activeHostCapabilities,
            recentProtocolError: lastProtocolCompatibilityError,
            hasAppUpdateAvailable: latestAppUpdateResult?.isUpdateAvailable == true,
            latestAppVersion: latestAppUpdateResult?.latestVersion,
            range: .current
        )
    }

    public var shouldPresentCompatibilityBanner: Bool {
        DesktopVersionCompatibilityEvaluator.shouldPresent(
            desktopVersionCompatibility,
            dismissedKeys: dismissedCompatibilityKeys
        )
    }

    public func dismissCurrentCompatibilityBanner() {
        if let key = desktopVersionCompatibility.dismissKey {
            dismissedCompatibilityKeys.insert(key)
        }
        lastProtocolCompatibilityError = nil
    }

    public func recordProtocolCompatibilityError(_ message: String?) {
        let trimmed = message?.trimmingCharacters(in: .whitespacesAndNewlines)
        lastProtocolCompatibilityError = (trimmed?.isEmpty == false) ? trimmed : nil
    }

    /// Returns `false` once runtime discovery has confirmed the active live Desktop host does not support `capability`.
    /// Always returns `true` during offline / ESDD verification mode or before negative proof is observed.
    public func isCapabilitySupportedOnActiveHost(_ capability: HostCapability) -> Bool {
        guard !isVerificationMode, (hasPairedBackend || isLiveBackendConnected) else {
            return true
        }
        return activeHostCapabilities.supportState(for: capability) != .unsupported
    }

    public func presentCompatibilityNotice(_ message: String) {
        let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        compatibilityNoticeText = trimmed
        guard !isVerificationMode else { return }
        postActionFeedback(.notice(id: noticeFeedbackId(compatibilityNoticeRevision), message: trimmed))
    }

    public func dismissCompatibilityNotice() {
        compatibilityNoticeText = nil
    }

    public func refreshHostCapabilitiesFromClient() async {
        var mergedSnapshot: [String: HostCapabilityProfile] = [:]
        if let client = rpcClient {
            let swiftSnapshot = await client.allCapabilityProfiles()
            for (key, profile) in swiftSnapshot {
                mergedSnapshot[key] = profile
            }
            var activeProfile = await client.capabilityProfile()
            if activeProfile.reportedVersion == nil,
               let knownVer = HostCapabilityProfile.normalizedVersionString(activeHost.version) {
                activeProfile.reportedVersion = knownVer
            }
            mergedSnapshot[activeProfile.hostKey] = activeProfile
            if !activeHost.instanceId.isEmpty {
                mergedSnapshot[activeHost.instanceId] = activeProfile
            }
        }
        if let engine = kmpEngine {
            let kmpSnapshot = await engine.allCapabilityProfiles()
            for (key, kmpProfile) in kmpSnapshot {
                if var existing = mergedSnapshot[key] {
                    existing.merge(from: kmpProfile)
                    mergedSnapshot[key] = existing
                } else {
                    mergedSnapshot[key] = kmpProfile
                }
            }
        }
        guard !mergedSnapshot.isEmpty else { return }
        for (key, profile) in mergedSnapshot {
            hostCapabilitiesByKey[key] = profile
        }
        let resolvedActive = mergedSnapshot[activeHost.instanceId]
            ?? mergedSnapshot.values.first(where: { $0.reportedVersion != nil })
        if let version = resolvedActive?.reportedVersion, !version.isEmpty, activeHost.version != version {
            activeHost.version = version
            if let idx = hosts.firstIndex(where: { $0.instanceId == activeHost.instanceId }) {
                hosts[idx].version = version
            }
        }
    }

    /// True when operating against a real paired live host (always `false` in `--ui-verify` ESDD mode).
    public var isLiveBackendActive: Bool {
        !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
    }

    /// What a failed write tells about the computer: what it can't do, and whether it is there at all.
    internal func noteFailedWrite(_ error: Error) async {
        await refreshHostCapabilitiesFromClient()
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            markLocalHostOffline(
                instanceUuid: activeHost.instanceId,
                hostname: activeHost.hostname,
                error: error
            )
        }
    }

    /// Why a call failed, for the screen: that the computer needs a newer Antigravity, or what went wrong.
    /// `computer` is the name of the one that was asked, `nil` when that isn't certain, and `instanceUuid` its id when it
    /// may be another one than the connected computer. Kotlin twin: `failureSentence`.
    public func failureSentence(
        _ error: Error,
        capability: HostCapability,
        computer: String? = nil,
        instanceUuid: String? = nil
    ) -> String {
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            return unsupportedSentence(for: capability, computer: computer, instanceUuid: instanceUuid)
        }
        return PocketIonComputerFailureWords.sentence(
            error,
            computer: computer,
            language: appearancePreferences.language,
            isCloudRelay: activeHost.channel == .cloudRelay
        )
    }

    /// The same when it is known that the computer needs a newer Antigravity.
    public func unsupportedSentence(for capability: HostCapability, computer: String?, instanceUuid: String?) -> String {
        capabilities(ofComputer: computer, instanceUuid: instanceUuid)
            .userFacingUnsupportedMessage(for: capability, language: appearancePreferences.language, computer: computer)
    }

    /// Only the profile of the computer that was asked can say which version it has. Of another one it would be wrong.
    private func capabilities(ofComputer computer: String?, instanceUuid: String?) -> HostCapabilityProfile {
        let id = instanceUuid ?? ""
        let isOther = id.isEmpty
            ? computer != nil && PocketIonComputerWords.name(computer) != PocketIonComputerWords.name(activeHost.hostname)
            : id != activeHost.instanceId
        guard isOther else { return activeHostCapabilities }
        return hostCapabilitiesByKey[id] ?? HostCapabilityProfile(
            hostKey: id,
            reportedVersion: hosts.first { $0.instanceId == id }?.version
        )
    }

    /// A toast that says what couldn't be done and why, about the connected computer.
    internal func handleLiveCapabilityWriteError(
        _ error: Error,
        capability: HostCapability,
        what: (en: String, zh: String),
        retry: (@MainActor () -> Void)? = nil
    ) async {
        await handleLiveCapabilityWriteError(
            error,
            capability: capability,
            what: what,
            computer: activeHost.hostname,
            retry: retry
        )
    }

    /// A toast that says what couldn't be done and why. A computer that is too old gets a notice: trying again won't help.
    /// - Parameters:
    ///   - what: the words after "Couldn’t" and "无法".
    ///   - computer: the one that was asked, `nil` when that isn't certain.
    ///   - retry: does the same again. `nil` only where what failed is on the screen with its own button.
    internal func handleLiveCapabilityWriteError(
        _ error: Error,
        capability: HostCapability,
        what: (en: String, zh: String),
        computer: String?,
        retry: (@MainActor () -> Void)? = nil
    ) async {
        await noteFailedWrite(error)
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            let language = appearancePreferences.language
            presentCompatibilityNotice(PocketIonComputerFailureWords.couldnt(
                language.t(what.en, what.zh),
                error,
                why: unsupportedSentence(for: capability, computer: computer, instanceUuid: nil),
                language: language
            ))
            return
        }
        guard !isVerificationMode else { return }
        let reason = resolveActionFailureReason(error, namesTheAnswer: true, computer: computer)
        postActionFeedback(
            .failed(
                en: PocketIonComputerFailureWords.couldnt(what.en, error, why: reason.en, language: .english),
                zh: PocketIonComputerFailureWords.couldnt(what.zh, error, why: reason.zh, language: .zhHans),
                needs: .computer,
                retryActionId: retry == nil ? nil : "retry_write"
            ),
            onAction: retry
        )
    }

    /// The same as a notice, for a sentence that is already known.
    internal func handleLiveCapabilityWriteError(_ error: Error, notice: String) async {
        await noteFailedWrite(error)
        presentCompatibilityNotice(notice)
    }

    /// Standardized live-backend write transaction template eliminating ad-hoc `try?` fake successes.
    /// - Executes `optimistic()` immediately on `@MainActor`.
    /// - In offline/ESDD verification mode (`!isLiveBackendActive`), returns `offlineResult()` without network I/O.
    /// - Against a live host, dispatches `remote(client)`; on error, runs `rollback()` and says what failed
    ///   (`handleLiveCapabilityWriteError`). `computer` is the one that is asked, `nil` when that isn't certain.
    @discardableResult
    public func performLiveCapabilityWrite<ResultValue: Sendable>(
        capability: HostCapability,
        what: (en: String, zh: String),
        computer: String? = nil,
        optimistic: () -> Void = {},
        offlineResult: () -> ResultValue? = { nil },
        remote: @escaping @Sendable (AntigravityRPCClient) async throws -> ResultValue,
        onSuccess: (ResultValue) -> Void = { _ in },
        rollback: () -> Void = {}
    ) async -> ResultValue? {
        optimistic()
        guard isLiveBackendActive, let client = rpcClient else {
            let value = offlineResult()
            if let value { onSuccess(value) }
            return value
        }
        do {
            let value = try await remote(client)
            await refreshHostCapabilitiesFromClient()
            onSuccess(value)
            return value
        } catch {
            rollback()
            await handleLiveCapabilityWriteError(
                error,
                capability: capability,
                what: what,
                computer: computer
            )
            return nil
        }
    }

    // MARK: - Dependencies
    internal static let selectedHostScopeDefaultsKey = "antigravity.ios.selectedHostScope.v1"
    internal static let selectedProjectByScopeDefaultsKey = "antigravity.ios.selectedProjectByScope.v1"
    internal static let pairedHostLaunchHintDefaultsKey = "antigravity.ios.pairedHostLaunchHint.v1"
    internal static let userDisplayNameDefaultsKey = "antigravity.userDisplayName.v1"
    internal struct PendingPinOverride: Sendable {
        let isPinned: Bool
        let expiresAt: Date
    }

    internal struct PendingArchiveOverride: Sendable {
        let isArchived: Bool
        let expiresAt: Date
    }

    internal struct PendingUnreadOverride: Sendable {
        let isUnread: Bool
        let expiresAt: Date
        let baselineUpdatedAt: Date
        let baselineStepCount: Int
    }

    internal let projectionStore: LocalProjectionStore
    internal let secretStore: any SecretStore
    /// Where the share sheet leaves pictures, files and text for the app.
    @ObservationIgnored internal var shareBridge: SharedAppGroupBridge = .shared
    /// Shared files that could not be added, until the new-conversation page has taken it to show it.
    /// Not a toast: on a cold start that would be over before the page is on screen.
    public var sharedFilesFailure: ActionFeedback? = nil
    internal let networkMonitor: any NetworkReachabilityMonitoring
    internal let powerStateProvider: any PowerStateProviding
    internal let preferencesStore: any KeyValuePreferencesStore
    public var kmpEngine: (any AntigravityKmpEnginePort)? {
        didSet {
            kmpEngine?.setAutoPinOnMessage(displayOptions.autoPinOnMessage)
        }
    }
    public var isUsingKmpEngine: Bool { kmpEngine != nil }
    @ObservationIgnored public var liveCookieReader: (@Sendable (String) async -> String?)? = nil
    @ObservationIgnored public var liveCookieSetter: (@Sendable (String, [String]) async -> Void)? = nil
    @ObservationIgnored public var liveCookieSeeder: (@Sendable (String, String) async -> Void)? = nil
    @ObservationIgnored public var liveCookieCleaner: (@Sendable () async -> Void)? = nil
    @ObservationIgnored public var liveSessionRenewer: (@Sendable (String, String) async -> CloudRelaySilentRenewalOutcome?)? = nil
    public var currentActionFeedback: ActionFeedback? = nil
    @ObservationIgnored internal var actionFeedbackActionHandler: (@MainActor () -> Void)? = nil
    @ObservationIgnored internal var actionFeedbackDismissTask: Task<Void, Never>? = nil
    /// Results that wait until the ring was there long enough to be seen, by the id of their toast.
    @ObservationIgnored internal var waitingToasts: [String: (tone: ActionFeedbackTone, task: Task<Void, Never>)] = [:]
    @ObservationIgnored internal var actionFeedbackRingShownAt: TimeInterval? = nil
    /// What the toast feels like, until it was played.
    @ObservationIgnored internal var unfeltToast: PocketIonFeel? = nil
    /// The act that failed last was felt. What its Retry brings isn't.
    @ObservationIgnored internal var isLastFailureFelt = false
    /// Whether a sheet covers a toast that comes now. The app sets it.
    @ObservationIgnored public var isToastCovered: (@MainActor () -> Bool)? = nil
    @ObservationIgnored internal var waitClock: WaitClock = .system
    @ObservationIgnored internal var pendingActionFeedbackTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var actionFeedbackPendingDelayNanoseconds: UInt64 = ActionFeedback.pendingSpinnerDelayMilliseconds * 1_000_000
    @ObservationIgnored public var actionFeedbackAutoDismissEnabled: Bool = true
    /// Observed, because the toast shows its Close button with it.
    public internal(set) var isScreenReaderOn: Bool = false
    /// Observed, because a toast that waits for a sheet to close isn't drawn.
    public internal(set) var isActionFeedbackHeld: Bool = false
    @ObservationIgnored internal var lastProactiveCloudRenewalCheckAt: Date = .distantPast
    internal var pendingPinOverrideByCascadeId: [String: PendingPinOverride] = [:]
    internal var pendingArchiveOverrideByCascadeId: [String: PendingArchiveOverride] = [:]
    internal var pendingUnreadOverrideByCascadeId: [String: PendingUnreadOverride] = [:]
    internal var pendingMarkReadByCascadeId: [String: PendingMarkReadRecord] = [:]
    internal var confirmedReadGuardByCascadeId: [String: ConfirmedReadGuard] = [:]
    @ObservationIgnored public var onMarkReadNotificationClear: (@MainActor (String) -> Void)? = nil
    @ObservationIgnored internal var unreadBatchWriteGeneration: Int = 0
    internal var kmpSummaryStreamTask: Task<Void, Never>? = nil
    internal var kmpWorkspaceStreamTask: Task<Void, Never>? = nil
    internal var kmpLiveChatStreamTask: Task<Void, Never>? = nil
    internal var kmpConnectionStateTask: Task<Void, Never>? = nil
    internal var kmpChatDeliveryStateTask: Task<Void, Never>? = nil
    internal var kmpTrackedFailedSendCascadeIds: Set<String> = []
    internal var kmpPendingOutboxCount: Int = 0
    internal var liveStepPersistDebounceTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var liveStepPersistInFlightTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var liveStepPersistGenerationByCascadeId: [String: UInt64] = [:]
    @ObservationIgnored internal var lastStepsPersistedAtByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var lastPersistedStepCountByCascadeId: [String: Int] = [:]
    internal var rpcClient: AntigravityRPCClient?
    internal var isOptimisticInitialPairing: Bool = false
    internal var localSummaryStreamTasks: [String: Task<Void, Never>] = [:]
    internal var cloudSummaryStreamTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var hasReceivedLocalStreamEvent: Bool = false
    @ObservationIgnored internal var activeStreamSilenceWatchdogSeconds: TimeInterval = ConnectionPowerPolicy.streamActiveSilenceWatchdogSeconds
    @ObservationIgnored internal var idleStreamSilenceProbeSeconds: TimeInterval = ConnectionPowerPolicy.streamIdleSilenceProbeSeconds
    @ObservationIgnored internal var streamFirstFrameTimeoutSeconds: TimeInterval = ConnectionPowerPolicy.streamFirstFrameTimeoutSeconds
    @ObservationIgnored internal var summaryStreamSilenceRecycleCount: Int = 0
    @ObservationIgnored internal var summaryStreamFirstFrameTimeoutCount: Int = 0
    @ObservationIgnored internal var summaryStreamFastRecoveryCount: Int = 0
    @ObservationIgnored internal var needsActiveChatCatchUpOnNextStreamFrame: Bool = false
    @ObservationIgnored internal var lastStreamReconnectCatchUpAt: Date = .distantPast
    @ObservationIgnored internal var streamReconnectCatchUpCount: Int = 0
    internal var hasReceivedCloudStreamEvent: Bool = false
    internal var summaryPollingTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var summaryPollingToken: UInt64 = 0
    @ObservationIgnored internal var isInsideSummaryPollingTick: Bool = false
    @ObservationIgnored internal var isSleepingInOnlineHeartbeat: Bool = false
    internal var stepPollingTask: Task<Void, Never>? = nil {
        didSet {
            if stepPollingTask == nil, inFlightStepSyncCascadeId != nil {
                inFlightStepSyncCascadeId = nil
            }
        }
    }
    @ObservationIgnored internal var conversationPreloadTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var conversationPreloadQueue: [String] = []
    @ObservationIgnored internal var deferredPreloadScheduleTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var deferredPreloadPriorityCascadeIds: [String] = []
    @ObservationIgnored internal var preloadAttemptedAtByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var completedPreloadedVersionByCascadeId: [String: String] = [:]
    @ObservationIgnored internal var runningPreloadLastFetchedAtByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var unreadablePreloadCascadeIds: Set<String> = []
    @ObservationIgnored public let adaptiveNetworkTracker = AdaptiveNetworkQualityTracker()
    @ObservationIgnored internal var deferredKmpSummaryUpdatesById: [String: CascadeSummary] = [:]
    @ObservationIgnored internal var deferredKmpSummaryGeneration: UInt64 = 0
    @ObservationIgnored internal var deferredKmpLiveChatUpdates: [(generation: UInt64, update: KmpLiveChatUpdate)] = []
    @ObservationIgnored internal var deferredKmpSummaryFlushTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var coveredStepIntervalsCacheByCascadeId: [String: CoveredStepIntervalsCacheEntry] = [:]
    @ObservationIgnored internal var scrollSummaryCooldownUntil: Date = .distantPast
    @ObservationIgnored internal var deferredSummarySettleDelayNs: UInt64 = 650_000_000
    internal var shouldDeferKmpSummaryMergeForScroll: Bool {
        !isVerificationMode && (isUiBusyForPreload || Date() < scrollSummaryCooldownUntil)
    }
    @ObservationIgnored public var isUiBusyForPreload: Bool = false {
        didSet {
            if isUiBusyForPreload {
                conversationPreloadTask?.cancel()
                conversationPreloadTask = nil
                deferredKmpSummaryFlushTask?.cancel()
                deferredKmpSummaryFlushTask = nil
                scrollSummaryCooldownUntil = .distantPast
            } else if oldValue {
                if deferredSummarySettleDelayNs > 0 {
                    scrollSummaryCooldownUntil = Date().addingTimeInterval(Double(deferredSummarySettleDelayNs) / 1_000_000_000.0)
                } else {
                    scrollSummaryCooldownUntil = .distantPast
                }
                scheduleDeferredKmpSummaryFlushIfNeeded()
            }
        }
    }
    @ObservationIgnored public var isMemoryUnderPressure: Bool = false
    @ObservationIgnored internal var thermalThrottledOverrideForTesting: Bool? = nil
    @ObservationIgnored internal var coldStartSettlingUntil: Date = .distantPast
    @ObservationIgnored internal var preloadPersistDebounceTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var pendingPersistHostKeys: Set<String> = []
    @ObservationIgnored internal var hostSwitchTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var pendingTargetRecheckTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var networkPathReconnectTask: Task<Void, Never>? = nil
    /// Only for what is drawn: the network is back and the app tries again by itself. The raw state says nothing of it.
    internal var isRetryingAfterLostNetwork = false
    @ObservationIgnored internal var deferredMenuHostSwitchTask: Task<Void, Never>? = nil
    @ObservationIgnored public internal(set) var hostSwitchGeneration: UInt64 = 0
    @ObservationIgnored internal var refreshJournal = DrawerRefreshJournal.shared
    @ObservationIgnored internal var hostRefreshStartedByKey: [String: TimeInterval] = [:]
    @ObservationIgnored internal var inFlightHostRefreshTasks: [String: Task<Bool, Never>] = [:]
    /// Scopes whose last refresh got an answer from the cloud only, although a computer is online.
    @ObservationIgnored internal var scopesWithSilentComputers: Set<String> = []
    /// The search for an offline computer that a pull has started.
    @ObservationIgnored internal var pulledReconnect: Task<Void, Never>?
    @ObservationIgnored internal var automationsAfterReconnect: Task<Void, Never>?
    /// Conversations that were pulled while their computer was offline, until it has been looked for.
    @ObservationIgnored internal var conversationsWaitingForComputer: Set<String> = []
    @ObservationIgnored internal var inFlightHostRefreshForceFullByKey: [String: Bool] = [:]
    @ObservationIgnored internal var inFlightHostRefreshTokenByKey: [String: UInt64] = [:]
    @ObservationIgnored internal var nextHostRefreshToken: UInt64 = 0
    @ObservationIgnored internal var activeSummaryStreamTargetKey: String? = nil
    @ObservationIgnored internal var credentialPersistGeneration: UInt64 = 0
    @ObservationIgnored internal var credentialPersistTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var summaryRevisionByHostKey: [String: Int64] = [:]
    @ObservationIgnored internal var confirmedSyncedAtByHostKey: [String: Date] = [:]
    @ObservationIgnored internal var cachedSlashCommandsByHostId: [String: [SlashCommandItem]] = [:]
    /// Host + workspace whose `/` list the user opened last; background refreshes of other scopes never replace it.
    @ObservationIgnored internal var slashMenuScopeKey: String? = nil
    @ObservationIgnored internal var slashRefreshFlights: [SlashRefreshFlight] = []
    /// Scopes whose full `/` catalog was loaded since sign-in.
    @ObservationIgnored internal var activeRefreshCount: Int = 0
    @ObservationIgnored internal var locallyViewedAtByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var lastSyncedViewedMarkerByCascadeId: [String: (updatedAt: Date, stepCount: Int)] = [:]
    @ObservationIgnored internal var openedWhileRunningCascadeIds: Set<String> = []
    internal var optimisticActiveUntilByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var recentlyCreatedCascadeExpiryById: [String: Date] = [:]
    @ObservationIgnored private var _knownCloudCascadeIds: Set<String> = []
    internal var knownCloudCascadeIds: Set<String> {
        get {
            access(keyPath: \.knownCloudCascadeIds)
            return _knownCloudCascadeIds
        }
        set {
            guard _knownCloudCascadeIds != newValue else { return }
            withMutation(keyPath: \.knownCloudCascadeIds) {
                _knownCloudCascadeIds = newValue
            }
        }
    }
    @ObservationIgnored internal var selectedProjectIsFallback: Bool = false
    @ObservationIgnored internal var migratedCascadeIdByDraftId: [String: String] = [:]
    @ObservationIgnored internal var migratedSourceCascadeIdByNewId: [String: String] = [:]

    /// Returns the previous local/evicted cascade ID when `cascadeId` was migrated in place
    /// (for example `cas-*` optimistic draft -> server UUID), or `nil` otherwise.
    public func migratedSourceCascadeId(for cascadeId: String) -> String? {
        guard !cascadeId.isEmpty else { return nil }
        return migratedSourceCascadeIdByNewId[cascadeId]
    }

    /// Returns `true` when `previousId` was migrated in place to `currentId` for the same chat.
    public func isInPlaceCascadeMigration(from previousId: String, to currentId: String) -> Bool {
        guard !previousId.isEmpty, !currentId.isEmpty, previousId != currentId else { return false }
        if migratedSourceCascadeIdByNewId[currentId] == previousId
            || migratedCascadeIdByDraftId[previousId] == currentId {
            return true
        }
        return sendChainAliasByCascadeId[previousId] != nil
            && resolveSendChainKey(for: previousId) == resolveSendChainKey(for: currentId)
    }

    /// Returns `true` when an existing local summary should be preserved across summary refreshes
    /// or initial handshakes even if the server's `GetAllCascadeTrajectories` index has not caught up yet
    /// (e.g. optimistic `cas-*` drafts, freshly materialized Cloud UUIDs, active viewed chats, or failed sends).
    internal func shouldPreserveLocalSummaryDuringRefresh(_ summary: CascadeSummary, now: Date = Date()) -> Bool {
        let cid = summary.cascadeId
        guard !cid.isEmpty, !Self.esddFixtureCascadeIds.contains(cid) else { return false }
        if cid.hasPrefix("cas-") { return true }
        if let expiry = recentlyCreatedCascadeExpiryById[cid], expiry > now { return true }
        if let optimisticUntil = optimisticActiveUntilByCascadeId[cid], optimisticUntil > now { return true }
        if lastFailedSendByCascadeId[cid] != nil { return true }
        if retryingOutboxByCascadeId[cid] != nil { return true }
        if !activeCascadeId.isEmpty,
           AntigravityCloudDetector.matchesCascadeIdentifier(cid, activeCascadeId),
           case .cascadeChat(let routeCid) = activeRoute,
           AntigravityCloudDetector.matchesCascadeIdentifier(routeCid, activeCascadeId) {
            return true
        }
        return false
    }
    internal var consecutiveSyncFailures: Int = 0
    internal var consecutiveSyncFailuresByHostId: [String: Int] = [:]
    internal var scheduledTargetRecheckCount: Int = 0

    internal func syncFailureCount(for hostId: String) -> Int {
        consecutiveSyncFailuresByHostId[hostId] ?? 0
    }

    internal func incrementSyncFailureCount(for hostId: String) -> Int {
        let next = (consecutiveSyncFailuresByHostId[hostId] ?? 0) + 1
        consecutiveSyncFailuresByHostId[hostId] = next
        if hostId == activeHost.instanceId {
            consecutiveSyncFailures = next
        }
        return next
    }

    internal func resetSyncFailureCount(for hostId: String) {
        consecutiveSyncFailuresByHostId[hostId] = 0
        if hostId == activeHost.instanceId {
            consecutiveSyncFailures = 0
        }
    }

    internal func cancelPendingTargetRecheck() {
        pendingTargetRecheckTask?.cancel()
        pendingTargetRecheckTask = nil
    }

    /// Single-owner, coalesced, generation-scoped target verification recheck (P0-B).
    /// Concurrent empty-sync / transient errors share at most ONE pending recheck task;
    /// cancels cleanly on background suspend, host switch, reconnect, or logout; NEVER triggers
    /// recursive workspace syncs.
    internal func scheduleBoundedTargetRecheck(
        delaySeconds: TimeInterval = 1.0,
        generation: UInt64,
        reason: String
    ) {
        guard !isNetworkingSuspended, isDeviceNetworkReachable, hostSwitchGeneration == generation else { return }
        if pendingTargetRecheckTask != nil {
            return
        }
        scheduledTargetRecheckCount += 1
        recordConnectionDiagnostic(code: "target-recheck-scheduled", detail: reason)
        pendingTargetRecheckTask = Task { [weak self] in
            defer {
                if let self {
                    self.pendingTargetRecheckTask = nil
                }
            }
            if delaySeconds > 0 {
                do {
                    try await Task.sleep(nanoseconds: UInt64(delaySeconds * 1_000_000_000))
                } catch {
                    return
                }
            }
            guard let self,
                  !Task.isCancelled,
                  self.hostSwitchGeneration == generation,
                  !self.isNetworkingSuspended,
                  self.isDeviceNetworkReachable else {
                return
            }
            await self.performLightweightHeartbeatTick(
                allowFullReconciliation: false,
                intent: .targetVerifyOnly
            )
        }
    }
    /// Monotonic online-confirmation watermark per host UUID/name used to reject stale
    /// `sync-local-host-offline` / `scoped-sync-local-host-offline` transitions from older
    /// slow RPCs after a newer probe already confirmed the host online.
    internal var lastConfirmedOnlineAtByHostId: [String: Date] = [:]

    internal func recordConfirmedHostOnline(_ hostId: String?, at date: Date = Date()) {
        guard let trimmed = hostId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return
        }
        if let existing = lastConfirmedOnlineAtByHostId[trimmed], existing >= date {
            return
        }
        lastConfirmedOnlineAtByHostId[trimmed] = date
    }

    internal func shouldRejectStaleOfflineTransition(
        hostId: String?,
        hostname: String? = nil,
        operationStartedAt: Date?,
        isAuthError: Bool = false
    ) -> Bool {
        guard !isAuthError, let startedAt = operationStartedAt else { return false }
        if let id = hostId?.trimmingCharacters(in: .whitespacesAndNewlines), !id.isEmpty,
           let confirmedAt = lastConfirmedOnlineAtByHostId[id],
           confirmedAt > startedAt {
            return true
        }
        if let name = hostname?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty,
           let confirmedAt = lastConfirmedOnlineAtByHostId[name],
           confirmedAt > startedAt {
            return true
        }
        return false
    }
    internal var backgroundPollCounter: Int = 0
    internal var lastAutomationsSyncAt: Date? = nil
    /// For each computer the replies that were looked at, and when it was asked (`AntigravitySessionStore+NamedAutomations.swift`).
    @ObservationIgnored internal var lookedAtForAutomations: [String: Set<String>] = [:]
    @ObservationIgnored internal var namedAutomationsReadAt: [String: Date] = [:]
    internal var namedAutomationLosses = 0
    internal var syncedConfigCascadeIds: Set<String> = []
    internal var stepSyncGeneration: UInt64 = 0
    @ObservationIgnored internal let projectionEngine = SessionProjectionEngine()
    internal struct StepsStreamingDigest {
        let isEmpty: Bool
        let hasQueuedOutbox: Bool
        let terminalTurnStatus: CortexStepStatus?
        let hasActiveTrailing: Bool
        let activeTrailingCreatedAt: Date?
        let endsOnCompletedMidTurnEvidenceStep: Bool

        static func compute(from steps: [CascadeStep]) -> StepsStreamingDigest {
            guard !steps.isEmpty else {
                return StepsStreamingDigest(
                    isEmpty: true,
                    hasQueuedOutbox: false,
                    terminalTurnStatus: nil,
                    hasActiveTrailing: false,
                    activeTrailingCreatedAt: nil,
                    endsOnCompletedMidTurnEvidenceStep: false
                )
            }
            let hasQueuedOutbox: Bool = steps.withUnsafeBufferPointer { buf in
                var i = buf.count - 1
                while i >= 0 {
                    if buf[i].isQueuedInOutbox { return true }
                    i -= 1
                }
                return false
            }
            let terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(in: steps)
            let activeTrailing = CascadeStep.activeTrailingStep(in: steps)
            let endsOnMidTurnEvidence = terminalTurnStatus == nil
                && CascadeStep.endsOnCompletedMidTurnEvidenceStep(in: steps)
            return StepsStreamingDigest(
                isEmpty: false,
                hasQueuedOutbox: hasQueuedOutbox,
                terminalTurnStatus: terminalTurnStatus,
                hasActiveTrailing: activeTrailing != nil,
                activeTrailingCreatedAt: activeTrailing?.createdAt,
                endsOnCompletedMidTurnEvidenceStep: endsOnMidTurnEvidence
            )
        }
    }

    internal var streamingIdleGraceCascadeId: String? = nil
    internal var streamingIdleGraceDeadline: Date? = nil
    @ObservationIgnored internal var lastObservedRawStreamingCascadeId: String? = nil
    @ObservationIgnored internal var streamingIdleGraceTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var streamingIdleGraceDurationSeconds: TimeInterval = 1.8
    @ObservationIgnored internal var streamingHysteresisNowProvider: () -> Date = { Date() }
    @ObservationIgnored internal var enableStreamingHysteresisInVerificationMode: Bool = false

    @ObservationIgnored internal var displayItemsCacheByCascadeId: [String: [CascadeDisplayItem]] = [:]
    /// Folded timelines (`timelineDisplayItems`), each with the `turnFoldTracker.generation` it was folded at. Dropped
    /// together with the conversation's steps.
    @ObservationIgnored internal var foldedTimelineByCascadeId: [String: (timeline: FoldedTimeline, generation: UInt64)] = [:]
    /// Which turns of the one open conversation stay unfolded. Starts over whenever a conversation is opened.
    @ObservationIgnored internal var turnFoldTracker = TurnFoldTracker()
    @ObservationIgnored internal var lastProjectionIdentityByCascadeId: [String: String] = [:]
    @ObservationIgnored public internal(set) var stepContentRevisionByCascadeId: [String: UInt64] = [:]
    @ObservationIgnored internal var stepsStreamingDigestCacheByCascadeId: [String: StepsStreamingDigest] = [:]
    /// Grows with every projection that starts, and when the running one lost its conversation.
    @ObservationIgnored internal var projectionEpochByCascadeId: [String: UInt64] = [:]
    /// The one projection that runs per conversation (`AntigravitySessionStore+ChatProjection.swift`).
    @ObservationIgnored internal var activeDisplayProjectionTasks: [String: Task<Void, Never>] = [:]
    /// The newest request made while another projection runs. It starts when that one is done.
    @ObservationIgnored internal var waitingProjectionByCascadeId: [String: ChatProjectionRequest] = [:]
    /// Content revision the last finished projection was made from, shown or not.
    @ObservationIgnored internal var projectedContentRevisionByCascadeId: [String: UInt64] = [:]
    /// Content revision of the items that are on screen: older ones never replace them.
    @ObservationIgnored internal var shownContentRevisionByCascadeId: [String: UInt64] = [:]
    @ObservationIgnored internal var isApplyingPrecomputedSteps: Bool = false
    @ObservationIgnored internal var detailRepairTasksByCascadeId: [String: Task<Void, Never>] = [:]
    @ObservationIgnored public internal(set) var repairingStepDetailCascadeIds: Set<String> = []
    @ObservationIgnored public internal(set) var historyConsistencyCheckpoints: [HistoryConsistencyCheckpoint] = []
    @ObservationIgnored internal var lastWriteSemanticsByCascadeId: [String: String] = [:]
    @ObservationIgnored internal var lastReadSourceByCascadeId: [String: ChatStepReadSource] = [:]
    @ObservationIgnored internal var lastRepairReasonByCascadeId: [String: StepDetailRepairReason] = [:]
    @ObservationIgnored internal var verifiedTailDedupKeysByCascadeId: [String: Set<String>] = [:]
    @ObservationIgnored internal var inFlightTailReadMetaByCascadeId: [String: StepReadRequestMeta] = [:]
    @ObservationIgnored public var onMergeInvariantViolationForTesting: (@MainActor (String, String) -> Void)? = nil
    @ObservationIgnored public var projectionDelayHookForTesting: (@Sendable (String) async -> Void)? = nil
    @ObservationIgnored public var chatOpenVisibilityTracker = ChatOpenVisibilityTracker()

    /// Stable identity key scoping last-valid display projection reuse (same account/host/cascade/historyGeneration).
    internal func currentProjectionIdentityKey(for cascadeId: String) -> String {
        let scope = currentPagingScopeKey(for: cascadeId)
        return "\(scope.accountKey)|\(scope.hostId)|\(scope.cascadeId)|\(scope.dataVersion)"
    }

    public func recordChatOpenStage(_ stage: String, for cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        chatOpenVisibilityTracker.recordStage(cascadeId: cascadeId, stage: stage)
        kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: stage)
    }

    public func evaluateTimelineCompleteness(for cascadeId: String) -> CascadeTimelineCompleteness {
        let steps = confirmedServerSteps(for: cascadeId)
        let visibleSteps = stepsByCascadeId[cascadeId] ?? steps
        let cachedDisplay = displayItemsCacheByCascadeId[cascadeId]
        let nonAdjacent = prefetchedHistoryStepsByCascadeId[cascadeId]?.values.map { $0 } ?? []
        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let isSettled = !hasActiveStepSync(for: cascadeId) && !isLoadingSteps && !isSyncingLatestSteps
        return CascadeTimelineCompleteness.evaluate(
            steps: visibleSteps,
            displayItems: cachedDisplay,
            nonAdjacentRangeCacheSteps: nonAdjacent,
            knownTotalStepCount: summary?.stepCount ?? 0,
            isRemoteSyncSettled: isSettled,
            pendingOptimisticStepIndices: unconfirmedOptimisticStepIndices(for: cascadeId),
            subagentWaitingSteps: pendingSubagentWaitingSteps(for: cascadeId)
        )
    }

    public func consistencyDiagnosticSummary(for cascadeId: String) -> ChatConsistencyDiagnosticSummary {
        let completeness = evaluateTimelineCompleteness(for: cascadeId)
        let histGen = historyDataVersionByCascadeId[cascadeId] ?? 0
        let rev = stepContentRevisionByCascadeId[cascadeId] ?? 0
        return ChatConsistencyDiagnosticSummary(
            conversationTag: StepHistoryMergePolicy.anonymizeConversationTag(cascadeId),
            contentRevision: rev,
            historyGeneration: histGen,
            coveredIntervals: StepHistoryMergePolicy.formatIntervals(completeness.coveredIntervals),
            missingGaps: StepHistoryMergePolicy.formatIntervals(completeness.missingGaps),
            lastConfirmedStepIndex: completeness.lastConfirmedStepIndex,
            latestReadableBodyStepIndex: completeness.latestReadableBodyStepIndex,
            isProcessOnly: completeness.isProcessOnly,
            lastWriteSemantics: lastWriteSemanticsByCascadeId[cascadeId],
            lastReadSource: lastReadSourceByCascadeId[cascadeId]?.rawValue,
            lastRepairReason: lastRepairReasonByCascadeId[cascadeId]?.rawValue,
            isLoadingEarlierHistory: loadingEarlierHistoryCascadeId == cascadeId,
            isSyncingLatestSteps: isSyncingLatestSteps && activeCascadeId == cascadeId,
            hasPendingFailedSend: lastFailedSendByCascadeId[cascadeId] != nil,
            hasPendingApproval: completeness.hasPendingInteraction
        )
    }

    internal func recordConsistencyCheckpoint(
        cascadeId: String,
        layer: HistoryConsistencyCheckpoint.Layer,
        writeSemantics: String,
        readSource: ChatStepReadSource?,
        coveredIntervals: [CascadeStep.StepInterval],
        missingGaps: [CascadeStep.StepInterval],
        reason: String
    ) {
        let checkpoint = HistoryConsistencyCheckpoint(
            timestampMs: OperationDeadlineBudget.defaultMonotonicClockMs(),
            conversationTag: StepHistoryMergePolicy.anonymizeConversationTag(cascadeId),
            layer: layer,
            writeSemantics: writeSemantics,
            readSource: readSource?.rawValue ?? "UNSPECIFIED",
            contentRevision: stepContentRevisionByCascadeId[cascadeId] ?? 0,
            historyGeneration: historyDataVersionByCascadeId[cascadeId] ?? 0,
            coveredIntervals: StepHistoryMergePolicy.formatIntervals(coveredIntervals),
            missingGaps: StepHistoryMergePolicy.formatIntervals(missingGaps),
            reason: reason
        )
        historyConsistencyCheckpoints.append(checkpoint)
        if historyConsistencyCheckpoints.count > 64 {
            historyConsistencyCheckpoints.removeFirst(historyConsistencyCheckpoints.count - 64)
        }
    }

    /// Evaluates ordered 5-step P0-4 body completeness recovery for `cascadeId`.
    /// Never loops network requests on legitimate process-only, approval, streaming, failed, or empty chats.
    public func evaluateOrderedBodyRecovery(
        for cascadeId: String,
        hasReadableBodyInViewport: Bool,
        hasValidSameIdentityCacheWithBody: Bool = false
    ) -> ChatBodyRecoveryAction {
        let confirmed = confirmedServerSteps(for: cascadeId)
        let currentItems = displayItemsCacheByCascadeId[cascadeId]
            ?? CascadeDisplayItem.buildDisplayItems(from: CascadeStep.canonicalizeSteps(stepsByCascadeId[cascadeId] ?? []))
        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let completeness = evaluateTimelineCompleteness(for: cascadeId)
        let isStreaming = CascadeStep.hasActiveTrailingStep(in: stepsByCascadeId[cascadeId] ?? [])
            || summary?.status == .inProgress
            || summary?.status == .pending
        let dedupKeys = verifiedTailDedupKeysByCascadeId[cascadeId] ?? []
        let action = ChatBodyRecoveryPlanner.evaluate(
            cascadeId: cascadeId,
            confirmedSteps: confirmed,
            displayItems: currentItems,
            hasReadableBodyInViewport: hasReadableBodyInViewport,
            hasValidSameIdentityCacheWithBody: hasValidSameIdentityCacheWithBody,
            summaryStatus: summary?.status,
            knownTotalStepCount: summary?.stepCount ?? 0,
            contentRevision: stepContentRevisionByCascadeId[cascadeId] ?? 0,
            verifiedTailDedupKeys: dedupKeys,
            isActivelyStreaming: isStreaming,
            hasPendingInteraction: completeness.hasPendingInteraction,
            hasFailedSend: lastFailedSendByCascadeId[cascadeId] != nil,
            isRemoteSyncSettled: completeness.isRemoteCaughtUp
        )
        if case .boundedTailVerification(_, _, let dedupKey) = action {
            verifiedTailDedupKeysByCascadeId[cascadeId, default: []].insert(dedupKey)
        }
        return action
    }

    /// Single authoritative step-commit entry point enforcing `StepWriteSemantics`, commit-time latest
    /// confirmed merge, monotonic content revision, range-cache gap preservation, and invariant guarding.
    @discardableResult
    public func commitStepsWithSemantics(
        cascadeId: String,
        incoming: [CascadeStep],
        semantics: StepWriteSemantics,
        readSource: ChatStepReadSource? = nil,
        expectedHistoryGeneration: Int64? = nil,
        persistToDisk: Bool = true
    ) -> StepSliceMergeResult {
        guard !cascadeId.isEmpty else {
            return StepSliceMergeResult(steps: [], writeSemanticsName: semantics.wireName)
        }
        let currentGen = historyDataVersionByCascadeId[cascadeId] ?? 0
        if let expectedHistoryGeneration, expectedHistoryGeneration != currentGen {
            let existing = confirmedServerSteps(for: cascadeId)
            let rangeCache = prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
            let intervals = CascadeStep.coveredStepIntervals(in: existing + Array(rangeCache.values))
            let gaps = StepHistoryMergePolicy.computeMissingGaps(coveredIntervals: intervals)
            recordConsistencyCheckpoint(
                cascadeId: cascadeId,
                layer: .swiftCommit,
                writeSemantics: semantics.wireName,
                readSource: readSource,
                coveredIntervals: intervals,
                missingGaps: gaps,
                reason: "stale_history_generation_rejected"
            )
            return StepSliceMergeResult(
                steps: existing,
                nonAdjacentCachedPages: rangeCache,
                coveredIntervals: intervals,
                missingGaps: gaps,
                writeSemanticsName: semantics.wireName,
                didRejectLossyCommit: true,
                rejectionReason: "stale_history_generation_rejected"
            )
        }

        if case .rollback(_, let newGen) = semantics, newGen > currentGen {
            historyDataVersionByCascadeId[cascadeId] = newGen
        }

        let latestConfirmed = confirmedServerSteps(for: cascadeId)
        let latestVisible = stepsByCascadeId[cascadeId] ?? []
        let latestRangeCache = prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
        var capturedViolation: String? = nil
        let result = StepHistoryMergePolicy.merge(
            existing: latestConfirmed,
            existingRangeCache: latestRangeCache,
            incoming: incoming,
            semantics: semantics,
            onInvariantViolation: { reason in
                capturedViolation = reason
            }
        )

        if result.didRejectLossyCommit {
            let reason = result.rejectionReason ?? capturedViolation ?? "lossy_commit_rejected"
            if let hook = onMergeInvariantViolationForTesting {
                hook(cascadeId, reason)
            }
            recordConsistencyCheckpoint(
                cascadeId: cascadeId,
                layer: .swiftCommit,
                writeSemantics: semantics.wireName,
                readSource: readSource,
                coveredIntervals: result.coveredIntervals,
                missingGaps: result.missingGaps,
                reason: reason
            )
            return result
        }

        confirmedServerStepsByCascadeId[cascadeId] = result.steps
        if result.nonAdjacentCachedPages.isEmpty {
            prefetchedHistoryStepsByCascadeId.removeValue(forKey: cascadeId)
        } else {
            prefetchedHistoryStepsByCascadeId[cascadeId] = result.nonAdjacentCachedPages
        }

        let effectiveVisible: [CascadeStep]
        switch semantics {
        case .earlierPage, .detailRepair:
            // Earlier paging and detail repair never confirm a pending send. A failed message may turn up here, though,
            // when the phone had skipped the steps around it.
            if let failed = lastFailedSendByCascadeId[cascadeId],
               isFailedMessageOnHost(failed, in: cascadeId, steps: result.steps + result.nonAdjacentCachedPages.values) {
                clearResolvedFailedSend(for: cascadeId)
            }
            effectiveVisible = reattachUnconfirmedLocalTailSteps(
                cascadeId: cascadeId,
                confirmedSteps: result.steps,
                previousVisibleSteps: latestVisible
            )
        case .rollback:
            effectiveVisible = result.steps
            displayItemsCacheByCascadeId.removeValue(forKey: cascadeId)
            lastProjectionIdentityByCascadeId.removeValue(forKey: cascadeId)
            verifiedTailDedupKeysByCascadeId.removeValue(forKey: cascadeId)
        case .tailRefresh, .liveDelta, .authoritativeSnapshot:
            let hadPending = hasPendingOptimisticUserTurn(for: cascadeId)
            let withSteers = Self.mergeIncomingStepsPreservingCachedPrefix(
                existing: latestConfirmed,
                incoming: result.steps,
                preserveUnmatchedRecentSteers: !hadPending,
                isSnapshotComplete: false,
                steerSourceSteps: latestVisible
            )
            let (settledSteps, isSettled) = mergeSettlingFailedSend(in: cascadeId) {
                mergeRemoteStepsPreservingOptimisticTurn(cascadeId: cascadeId, remoteSteps: withSteers)
            }
            effectiveVisible = settledSteps
            if isSettled {
                clearResolvedFailedSend(for: cascadeId)
            }
        }

        lastWriteSemanticsByCascadeId[cascadeId] = semantics.wireName
        if let readSource {
            lastReadSourceByCascadeId[cascadeId] = readSource
        }

        if effectiveVisible != latestVisible {
            stepsByCascadeId[cascadeId] = effectiveVisible
        } else if !result.changedIndices.isEmpty || result.nonAdjacentCachedPages != latestRangeCache {
            stepContentRevisionByCascadeId[cascadeId] = (stepContentRevisionByCascadeId[cascadeId] ?? 0) &+ 1
        }

        let commitRev = stepContentRevisionByCascadeId[cascadeId] ?? 0
        recordConsistencyCheckpoint(
            cascadeId: cascadeId,
            layer: .swiftCommit,
            writeSemantics: semantics.wireName,
            readSource: readSource,
            coveredIntervals: result.coveredIntervals,
            missingGaps: result.missingGaps,
            reason: "committed_rev:\(commitRev)"
        )

        if persistToDisk && !effectiveVisible.isEmpty {
            let allowShrink: Bool
            if case .rollback = semantics {
                allowShrink = true
            } else if case .authoritativeSnapshot = semantics {
                allowShrink = true
            } else {
                allowShrink = false
            }
            markStepsPersistedToDisk(effectiveVisible, for: cascadeId)
            enqueueSerializedStepsPersist(
                effectiveVisible,
                for: cascadeId,
                contentRevision: commitRev,
                allowAuthoritativeShrink: allowShrink
            )
        }
        return result
    }

    /// Re-attaches any local unconfirmed optimistic user turns or outbox-queued steps onto
    /// `confirmedSteps` WITHOUT ever marking them confirmed or clearing failed-send / outbox state.
    internal func reattachUnconfirmedLocalTailSteps(
        cascadeId: String,
        confirmedSteps: [CascadeStep],
        previousVisibleSteps: [CascadeStep]
    ) -> [CascadeStep] {
        let mediaPreserved = StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous: previousVisibleSteps,
            incoming: confirmedSteps
        )
        let pending = pendingOptimisticTurnsByCascadeId[cascadeId] ?? []
        let queuedOutboxSteps = previousVisibleSteps.filter { $0.isQueuedInOutbox }
        guard !pending.isEmpty || !queuedOutboxSteps.isEmpty else {
            return mediaPreserved
        }
        var merged = mediaPreserved
        var nextIdx = (merged.map(\.stepIndex).max() ?? -1) + 1
        var seenLocalIds = Set<String>()
        for turn in pending {
            var copy = turn.step
            copy.cascadeId = cascadeId
            copy.stepIndex = nextIdx
            seenLocalIds.insert(copy.id)
            merged.append(copy)
            nextIdx += 1
        }
        for queued in queuedOutboxSteps where !seenLocalIds.contains(queued.id) {
            // Avoid duplicating a queued step already covered by `pendingOptimisticTurnsByCascadeId`.
            let normQueued = Self.normalizeOptimisticPrompt(queued.userInput)
            let alreadyPending = pending.contains { $0.normalizedPrompt == normQueued && $0.step.isQueuedInOutbox }
            guard !alreadyPending else { continue }
            var copy = queued
            copy.stepIndex = nextIdx
            merged.append(copy)
            nextIdx += 1
        }
        return merged
    }

    @ObservationIgnored internal var activeStepSyncCascadeId: String? = nil
    @ObservationIgnored internal var activeStepSyncPollsUntilIdle: Bool = false
    @ObservationIgnored internal var activeForegroundStepSyncCount: Int = 0
    @ObservationIgnored internal var isSleepingBetweenStepPolls: Bool = false
    @ObservationIgnored internal var pendingStreamResyncCascadeId: String? = nil
    @ObservationIgnored internal var pendingPrioritizedRefreshCascadeId: String? = nil
    @ObservationIgnored internal var foregroundResumeTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var foregroundResumeStrength: Int = 0
    @ObservationIgnored internal var isResettingTransportForForegroundResume: Bool = false
    @ObservationIgnored internal var pendingStepSyncAfterForegroundResetCascadeId: String? = nil
    /// True while a foreground networking resume (`resumeNetworkingFromForeground`) is in flight.
    public var isResumingForegroundNetworking: Bool {
        foregroundResumeTask != nil
    }
    @MainActor
    internal final class InFlightPreloadMeta {
        let hostId: String
        let hostSwitchGeneration: UInt64
        let knownStepCount: Int
        let startedAtMonotonicMs: Int64
        var isTakenOver: Bool = false

        init(hostId: String, hostSwitchGeneration: UInt64, knownStepCount: Int, startedAtMonotonicMs: Int64) {
            self.hostId = hostId
            self.hostSwitchGeneration = hostSwitchGeneration
            self.knownStepCount = knownStepCount
            self.startedAtMonotonicMs = startedAtMonotonicMs
        }
    }

    @ObservationIgnored internal var inFlightPreloadTasksByCascadeId: [String: Task<[CascadeStep], Never>] = [:]
    @ObservationIgnored internal var inFlightPreloadMetaByCascadeId: [String: InFlightPreloadMeta] = [:]
    /// Monotonic selection counter bumped on every `selectCascade` so UI resets first-visible/readable markers even when re-selecting the same chat.
    public var chatSelectionGeneration: UInt64 = 0
    /// Active conversations whose uncached first-open exceeded the lightweight ~2s UX hint threshold.
    public var firstOpenSlowHintCascadeIds: Set<String> = []
    /// Maximum time (ms) a foreground chat open waits for a compatible in-flight preload before detaching and taking over.
    @ObservationIgnored public var preloadTakeoverWaitCapMs: Int64 = 400
    @ObservationIgnored public var firstOpenBudgetTotalMsOverrideForTesting: Int64? = nil
    @ObservationIgnored public var firstOpenUxHintAfterMsOverrideForTesting: Int64? = nil
    @ObservationIgnored public var lastFirstOpenDeadlineTelemetry: OperationDeadlineTelemetrySnapshot? = nil

    public func isFirstOpenSlowHintVisible(for cascadeId: String) -> Bool {
        firstOpenSlowHintCascadeIds.contains(cascadeId)
    }
    internal typealias PendingOptimisticUserTurn = PendingMessageRecord

    @ObservationIgnored internal var syncedStepsMarkerByCascadeId: [String: (stepCount: Int, updatedAt: Date)] = [:]
    @ObservationIgnored internal var stepCacheValidatedAtByCascadeId: [String: Date] = [:]
    /// Watermark updated on cold-start disk cache hydration and foreground resume so even unvisited
    /// disk-cached conversations cannot bypass SWR revalidation via 0-RTT.
    @ObservationIgnored internal var cacheRevalidationWatermarkAt: Date? = nil
    /// Minimum accepted KMP connectGeneration after a live handshake completes, preventing stale
    /// buffered pre-handshake AsyncStream snapshots from flipping a newly-online host offline.
    @ObservationIgnored internal var minAcceptedKmpConnectGeneration: Int64 = 0
    internal var stepCacheSoftTtlSeconds: TimeInterval = 120.0
    @ObservationIgnored internal var pendingOptimisticTurnsByCascadeId: [String: [PendingOptimisticUserTurn]] = [:]
    @ObservationIgnored internal var confirmedServerStepsByCascadeId: [String: [CascadeStep]] = [:]
    @ObservationIgnored internal var unreadRequests: [UnreadRequest] = []
    @ObservationIgnored internal var confirmedMessageMappingsByCascadeId: [String: [String: ConfirmedMessageMapping]] = [:]
    @ObservationIgnored internal var inFlightClientMessageIds: Set<String> = []
    /// Conversations whose failed message is being looked up on the host.
    @ObservationIgnored internal var deliveryChecksInProgress: Set<String> = []
    @ObservationIgnored internal var lastAutoDeliveryCheckByKey: [String: (at: Date, extent: Int, coveredCount: Int)] = [:]
    @ObservationIgnored internal var nextSendSequence: Int64 = 0
    @ObservationIgnored internal var stepMergeRevisionByCascadeId: [String: Int64] = [:]
    @ObservationIgnored internal var messageDeliveryDiagnostics: MessageDeliveryDiagnostics = .shared
    internal struct InFlightSendEntry {
        let token: UUID
        let task: Task<Void, Never>
        let initialCascadeId: String
        let clientMessageId: String
        let message: String
        let attachments: [ComposerAttachmentChip]
        let draftParts: [ComposerDraftPart]
    }

    @ObservationIgnored internal var inFlightSwiftOutboxIds: Set<UUID> = []
    @ObservationIgnored internal var inFlightSendTailByChainKey: [String: (token: UUID, task: Task<Void, Never>)] = [:]
    @ObservationIgnored internal var inFlightSendEntriesByChainKey: [String: [InFlightSendEntry]] = [:]
    @ObservationIgnored internal var userStoppedSendTokens: Set<UUID> = []
    @ObservationIgnored internal var sendChainAliasByCascadeId: [String: String] = [:]
    @ObservationIgnored internal var inFlightSendCountByChainKey: [String: Int] = [:]
    /// Observed set of cascade IDs (including draft->server aliases) with an active in-flight send RPC,
    /// enabling SwiftUI chat views to reactively transition `Sending…` -> `Working…` / Antigravity status.
    public private(set) var inFlightSendCascadeIds: Set<String> = []

    internal func syncObservedInFlightSendCascadeIds() {
        var next = Set<String>()
        for (key, count) in inFlightSendCountByChainKey where count > 0 && !key.isEmpty {
            next.insert(key)
        }
        if !next.isEmpty {
            for alias in sendChainAliasByCascadeId.keys where !alias.isEmpty {
                let resolved = resolveSendChainKey(for: alias)
                if (inFlightSendCountByChainKey[resolved] ?? 0) > 0 {
                    next.insert(alias)
                }
            }
        }
        if inFlightSendCascadeIds != next {
            inFlightSendCascadeIds = next
        }
    }

    internal func resolveSendChainKey(for cascadeId: String) -> String {
        guard !cascadeId.isEmpty else { return "" }
        var current = cascadeId
        var hops = 0
        while hops < 8, let next = sendChainAliasByCascadeId[current], next != current {
            current = next
            hops += 1
        }
        return current
    }

    internal func aliasSendChain(from oldId: String, to newId: String) {
        guard !oldId.isEmpty, !newId.isEmpty, oldId != newId else { return }
        let canonical = resolveSendChainKey(for: oldId)
        guard newId != canonical else { return }
        if sendChainAliasByCascadeId.count >= 256 {
            if let evictKey = sendChainAliasByCascadeId.keys.first(where: { key in
                key != newId && inFlightSendTailByChainKey[sendChainAliasByCascadeId[key] ?? ""] == nil
            }) {
                sendChainAliasByCascadeId.removeValue(forKey: evictKey)
            }
        }
        sendChainAliasByCascadeId[newId] = canonical
        syncObservedInFlightSendCascadeIds()
    }

    internal func hasInFlightSend(for cascadeId: String) -> Bool {
        guard !cascadeId.isEmpty else { return false }
        let key = resolveSendChainKey(for: cascadeId)
        return (inFlightSendCountByChainKey[key] ?? 0) > 0
    }

    /// Immediately cancels all in-flight sends for `cascadeId`'s send chain, clears
    /// `inFlightSendCascadeIds` synchronously so `"Sending…"` disappears with 0ms lag, removes
    /// unconfirmed optimistic local steps, and restores the first stopped message into an empty composer.
    @discardableResult
    internal func cancelInFlightSends(for cascadeId: String) -> Bool {
        guard !cascadeId.isEmpty else { return false }
        let resolvedTarget = resolveSendChainKey(for: cascadeId)
        let candidateKeys = Set(inFlightSendEntriesByChainKey.keys)
            .union(inFlightSendCountByChainKey.keys)
            .union(inFlightSendTailByChainKey.keys)
        let matchingKeys = candidateKeys.filter { key in
            if key == resolvedTarget || key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId) {
                return true
            }
            return sendChainAliasByCascadeId.contains { alias, mapped in
                resolveSendChainKey(for: mapped) == key
                    && (alias == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(alias, cascadeId))
            }
        }
        guard !matchingKeys.isEmpty else { return false }

        var cancelledEntries: [InFlightSendEntry] = []
        var cancelledTailTasks: [Task<Void, Never>] = []
        var hadAnyCount = false
        for key in matchingKeys {
            if (inFlightSendCountByChainKey.removeValue(forKey: key) ?? 0) > 0 {
                hadAnyCount = true
            }
            if let tail = inFlightSendTailByChainKey.removeValue(forKey: key) {
                hadAnyCount = true
                cancelledTailTasks.append(tail.task)
            }
            if let entries = inFlightSendEntriesByChainKey.removeValue(forKey: key) {
                cancelledEntries.append(contentsOf: entries)
            }
        }
        syncObservedInFlightSendCascadeIds()
        guard hadAnyCount || !cancelledEntries.isEmpty else { return false }

        var affectedCascadeIds = Set([cascadeId])
        var unconfirmedClientIds = Set<String>()
        var firstRestorable: InFlightSendEntry? = nil
        for entry in cancelledEntries {
            userStoppedSendTokens.insert(entry.token)
            inFlightClientMessageIds.remove(entry.clientMessageId)
            if !entry.initialCascadeId.isEmpty {
                affectedCascadeIds.insert(entry.initialCascadeId)
            }
            let confirmed = affectedCascadeIds.contains { cid in
                isClientMessageConfirmed(entry.clientMessageId, for: cid)
            }
            if !confirmed {
                unconfirmedClientIds.insert(entry.clientMessageId)
                if firstRestorable == nil {
                    firstRestorable = entry
                }
            }
            entry.task.cancel()
        }
        for task in cancelledTailTasks {
            task.cancel()
        }

        if !unconfirmedClientIds.isEmpty {
            for cid in affectedCascadeIds {
                if var pending = pendingOptimisticTurnsByCascadeId[cid] {
                    let before = pending.count
                    pending.removeAll { unconfirmedClientIds.contains($0.clientMessageId) }
                    if pending.count != before {
                        if pending.isEmpty {
                            pendingOptimisticTurnsByCascadeId.removeValue(forKey: cid)
                        } else {
                            pendingOptimisticTurnsByCascadeId[cid] = pending
                        }
                    }
                }
                if var steps = stepsByCascadeId[cid] {
                    let before = steps.count
                    steps.removeAll { step in
                        step.isOptimisticLocal
                            && step.clientMessageId.map { unconfirmedClientIds.contains($0) } == true
                    }
                    if steps.count != before {
                        stepsByCascadeId[cid] = steps
                        displayItemsCacheByCascadeId.removeValue(forKey: cid)
                        stepsStreamingDigestCacheByCascadeId.removeValue(forKey: cid)
                    }
                }
            }
        }

        if let stopped = firstRestorable {
            putBackStoppedSendInComposer(
                message: stopped.message,
                attachments: stopped.attachments,
                draftParts: stopped.draftParts,
                for: cascadeId
            )
        }
        return true
    }

    internal func matchesSendChain(
        _ candidateCascadeId: String,
        initialCascadeId: String,
        targetCascadeId: String,
        chainKey: String
    ) -> Bool {
        guard !candidateCascadeId.isEmpty else { return false }
        if candidateCascadeId == targetCascadeId || candidateCascadeId == initialCascadeId {
            return true
        }
        if !chainKey.isEmpty && resolveSendChainKey(for: candidateCascadeId) == chainKey {
            return true
        }
        return false
    }
    @ObservationIgnored internal var kmpDeltaOffsetIgnoredHosts: Set<String> = []
    internal var lastNetworkStatus: NetworkReachabilityStatus? = nil
    internal var isNetworkExpensiveOrConstrained: Bool = false
    internal var isNetworkExpensive: Bool = false
    internal var isNetworkConstrained: Bool = false

    public var isThermalThrottled: Bool {
        if let override = thermalThrottledOverrideForTesting { return override }
        let state = ProcessInfo.processInfo.thermalState
        return state == .serious || state == .critical
    }

    public func markColdStartSettling(durationSeconds: TimeInterval = 2.5) {
        coldStartSettlingUntil = Date().addingTimeInterval(max(0, durationSeconds))
    }

    public func currentNetworkBudget(targetId: String? = nil, now: TimeInterval? = nil) -> NetworkQualityBudget {
        let expensive = isNetworkExpensive || (isNetworkExpensiveOrConstrained && !isNetworkConstrained)
        let cleanExplicitTarget = targetId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanExplicitTarget?.isEmpty == false) ? cleanExplicitTarget : activeLocalOriginInstanceUuid
        let isCloudRelay = activeHost.channel == .cloudRelay
        if let resolvedTarget, !resolvedTarget.isEmpty {
            return adaptiveNetworkTracker.classifyForTarget(
                targetId: resolvedTarget,
                isReachable: isDeviceNetworkReachable && !isNetworkingSuspended,
                isExpensiveOrCellular: expensive,
                isConstrainedLowData: isNetworkConstrained,
                now: now,
                isCloudRelay: isCloudRelay
            )
        }
        return adaptiveNetworkTracker.classify(
            isReachable: isDeviceNetworkReachable && !isNetworkingSuspended,
            isExpensiveOrCellular: expensive,
            isConstrainedLowData: isNetworkConstrained,
            now: now,
            isCloudRelay: isCloudRelay
        )
    }

    public func recommendedInitialWindowSize(targetId: String? = nil, cascadeId: String? = nil) -> Int {
        let budget = currentNetworkBudget(targetId: targetId)
        return adaptiveNetworkTracker.effectiveStepWindow(
            requestedSteps: budget.initialWindowSteps,
            budget: budget,
            isPreload: false,
            cascadeId: cascadeId
        )
    }

    public func recommendedHistoryPageSize(targetId: String? = nil, cascadeId: String? = nil) -> Int {
        let budget = currentNetworkBudget(targetId: targetId)
        return adaptiveNetworkTracker.effectiveStepWindow(
            requestedSteps: budget.historyPageSteps,
            budget: budget,
            isPreload: false,
            cascadeId: cascadeId
        )
    }

    @ObservationIgnored internal var activeInteractiveRequestCount: Int = 0
    @ObservationIgnored internal var recoveryPreloadQuietUntil: Date = .distantPast

    /// Signals a P0 interactive user request (send, approval, stop) so speculative preloads
    /// immediately yield bandwidth and CPU until the interactive action settles.
    public func beginInteractivePriorityRequest() {
        activeInteractiveRequestCount += 1
        conversationPreloadTask?.cancel()
        conversationPreloadTask = nil
        cancelSpeculativeHistoryPrefetch(cascadeId: nil, reason: "p0-interactive-request")
    }

    public func endInteractivePriorityRequest() {
        activeInteractiveRequestCount = max(0, activeInteractiveRequestCount - 1)
    }

    /// Defers speculative background preload with randomized jitter after a network or long-background recovery.
    public func markRecoveryPreloadQuietWindow(minSeconds: TimeInterval = 2.0, maxSeconds: TimeInterval = 4.5) {
        let jitter = TimeInterval.random(in: minSeconds...max(minSeconds, maxSeconds))
        let target = Date().addingTimeInterval(jitter)
        if target > recoveryPreloadQuietUntil {
            recoveryPreloadQuietUntil = target
        }
    }

    public func isDeviceResourceIdleForPreload(now: Date = Date()) -> Bool {
        if isLowPowerModeEnabled { return false }
        if isThermalThrottled { return false }
        if isMemoryUnderPressure { return false }
        if isUiBusyForPreload { return false }
        if !activeCascadeId.isEmpty && !isAutoScrollPinnedToBottom { return false }
        if loadingEarlierHistoryCascadeId != nil { return false }
        if earlierHistoryPageTask != nil || speculativeHistoryPrefetchTask != nil { return false }
        if activeInteractiveRequestCount > 0 { return false }
        if activeForegroundStepSyncCount > 0 { return false }
        if now < coldStartSettlingUntil { return false }
        if now < recoveryPreloadQuietUntil { return false }
        if isNetworkingSuspended || !isDeviceNetworkReachable { return false }
        return currentNetworkBudget(now: now.timeIntervalSince1970).allowBackgroundPreload
    }
    @ObservationIgnored internal var lastBackendActivityAt: Date = .distantPast
    internal var lastRelayTopologyProbeAt: Date = .distantPast
    internal var lastFullSyncAt: Date = .distantPast
    internal var lastCloudActiveSyncAt: Date = .distantPast
    internal var lastBackgroundedAt: Date? = nil
    internal var briefBackgroundResumeWindowSeconds: TimeInterval = 25.0
    internal var briefResumeSkipFullSyncSeconds: TimeInterval = 30.0
    internal var hasIncompleteSummarySync: Bool = false
    internal var lastStreamReopenAttemptAt: Date = .distantPast
    internal var isReplayingOutbox: Bool = false
    @ObservationIgnored internal var activeOutboxReplayTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var queuedOutboxReplayFlags: (promote: Bool, increment: Bool)? = nil
    @ObservationIgnored internal var queuedOutboxReplayTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var outboxAutoReplayTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var outboxAutoReplaySleep: Task<Void, Never>? = nil
    @ObservationIgnored internal var outboxAutoReplayRequests: UInt64 = 0
    @ObservationIgnored internal var outboxBackoffDelaysSecondsForTesting: [TimeInterval]? = nil
    internal var lowPowerModeOverrideForTesting: Bool? = nil
    internal var hostRefreshExecutorOverrideForTesting: ((AgentsHostFilterScope) async throws -> ScopedWorkspaceSyncResult)? = nil

    internal var summaryStreamGeneration: UInt64 = 0

    internal func allocateSendSequence() -> Int64 {
        nextSendSequence &+= 1
        return nextSendSequence
    }

    internal func activeMessageHostScope(for cascadeId: String) -> String {
        if let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        }) {
            if summary.isCloud { return "cloud" }
            if let uuid = summary.originInstanceUuid, !uuid.isEmpty { return uuid }
        }
        return activeHost.instanceId
    }

    internal func isClientMessageConfirmed(_ clientMessageId: String?, for cascadeId: String) -> Bool {
        guard let cid = clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines), !cid.isEmpty else {
            return false
        }
        if confirmedMessageMappingsByCascadeId[cascadeId]?[cid] != nil {
            return true
        }
        return confirmedServerSteps(for: cascadeId).contains { $0.clientMessageId == cid }
    }

    internal func hasPendingOptimisticUserTurn(for cascadeId: String) -> Bool {
        !(pendingOptimisticTurnsByCascadeId[cascadeId]?.isEmpty ?? true)
    }

    /// Returns only server-confirmed steps for `cascadeId`, strictly excluding locally synthesized
    /// unconfirmed optimistic `USER_INPUT` turns (`isOptimisticLocal`) and outbox-queued placeholders
    /// so streaming, incremental delta catch-up, and pagination bounds never get poisoned.
    internal func confirmedServerSteps(for cascadeId: String) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return [] }
        if let confirmed = confirmedServerStepsByCascadeId[cascadeId] {
            return MessageEchoReconciler.extractConfirmedServerSteps(confirmed)
        }
        let current = stepsByCascadeId[cascadeId] ?? []
        guard !current.isEmpty else { return [] }
        let serverOnly = MessageEchoReconciler.extractConfirmedServerSteps(current)
        let pending = pendingOptimisticTurnsByCascadeId[cascadeId] ?? []
        guard !pending.isEmpty else {
            return serverOnly
        }
        let pendingClientIds = Set(pending.map(\.clientMessageId))
        let pendingStepIndices = Set(pending.map { $0.step.stepIndex })
        return serverOnly.filter { step in
            if let cid = step.clientMessageId, pendingClientIds.contains(cid) {
                return false
            }
            if step.type == .userInput && pendingStepIndices.contains(step.stepIndex) && step.isOptimisticLocal {
                return false
            }
            return true
        }
    }

    nonisolated internal static func mergeConfirmedServerPrefix(
        existingConfirmed: [CascadeStep],
        incoming: [CascadeStep],
        source: StepMergeSource = .tailPage,
        totalLengthHint: Int? = nil,
        isSnapshotComplete: Bool = true,
        writeSemantics: StepWriteSemantics? = nil
    ) -> [CascadeStep] {
        guard !incoming.isEmpty else { return existingConfirmed }
        if let writeSemantics {
            return StepHistoryMergePolicy.merge(
                existing: existingConfirmed,
                incoming: incoming,
                semantics: writeSemantics
            ).steps
        }
        let resolvedSemantics: StepWriteSemantics
        if source == .historyPage {
            let minIdx = incoming.map(\.stepIndex).min() ?? 0
            let maxIdx = incoming.map(\.stepIndex).max() ?? minIdx
            resolvedSemantics = .earlierPage(
                approvedRange: StepInterval(startInclusive: minIdx, endExclusive: maxIdx + 1)
            )
        } else {
            resolvedSemantics = .tailRefresh(
                totalLengthHint: totalLengthHint,
                isSnapshotComplete: isSnapshotComplete,
                allowDisjointFreshTailAdoption: true
            )
        }
        return StepHistoryMergePolicy.merge(
            existing: existingConfirmed,
            incoming: incoming,
            semantics: resolvedSemantics
        ).steps
    }

    internal func hasConfirmedMatchingUserInput(
        cascadeId: String,
        baselineMaxStepIndex: Int,
        normalizedPrompt: String,
        clientMessageId: String? = nil
    ) -> Bool {
        if isClientMessageConfirmed(clientMessageId, for: cascadeId) {
            return true
        }
        let confirmed = confirmedServerSteps(for: cascadeId)
        if let cmid = clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines), !cmid.isEmpty,
           confirmed.contains(where: { $0.clientMessageId == cmid }) {
            return true
        }
        return confirmed.contains { step in
            step.stepIndex > baselineMaxStepIndex
                && step.type == .userInput
                && Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: normalizedPrompt)
        }
    }

    nonisolated internal static func normalizeOptimisticPrompt(_ text: String?) -> String {
        MessageEchoReconciler.normalizePrompt(text)
    }

    nonisolated internal static func optimisticPromptMatchesRemote(_ remoteInput: String?, normalizedOptimistic: String) -> Bool {
        MessageEchoReconciler.promptCompatible(normalizedOptimistic: normalizedOptimistic, remoteInput: remoteInput)
    }

    /// Returns the step indices of unconfirmed local optimistic user turns currently present in
    /// `stepsByCascadeId[cascadeId]` so they never supersede an active server `WAITING` approval gate.
    public func unconfirmedOptimisticStepIndices(for cascadeId: String) -> Set<Int> {
        let cid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        guard !cid.isEmpty else { return [] }
        var indices = Set<Int>()
        for step in stepsByCascadeId[cid] ?? [] where step.isOptimisticLocal || step.isQueuedInOutbox {
            indices.insert(step.stepIndex)
        }
        if let pending = pendingOptimisticTurnsByCascadeId[cid] {
            for turn in pending {
                indices.insert(turn.step.stepIndex)
            }
        }
        return indices
    }

    /// Returns `true` when `step` is an optimistic locally appended user message that has not yet
    /// been confirmed on the server (so its local `stepIndex` may exceed the server trajectory length).
    public func isPendingOptimisticStep(_ step: CascadeStep) -> Bool {
        guard step.type == .userInput else { return false }
        if step.isOptimisticLocal { return true }
        let cid = step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId
        guard !cid.isEmpty,
              let pending = pendingOptimisticTurnsByCascadeId[cid],
              !pending.isEmpty else {
            return false
        }
        if let cmid = step.clientMessageId, !cmid.isEmpty {
            return pending.contains { $0.clientMessageId == cmid }
        }
        return pending.contains { $0.step.stepIndex == step.stepIndex }
    }

    /// Returns `true` when a user step is eligible for Revert.
    /// Blocks unconfirmed optimistic turns so tapping Undo immediately after sending never hits
    /// `GetRevertPreview` / `RevertToCascadeStep` with an out-of-bounds local `stepIndex`.
    public func isStepRevertible(
        _ step: CascadeStep,
        isCloudConversation: Bool
    ) -> Bool {
        guard RevertPreviewResult.canRevertUserStep(step, isCloudConversation: isCloudConversation) else {
            return false
        }
        return !isPendingOptimisticStep(step)
    }

    /// Mirrors KMP `CascadeChatDomainStore.hasActiveOrPendingSteps`: only a trailing active step counts
    /// as running, so a stale mid-history `IN_PROGRESS` step never extends the Steer keep window.
    nonisolated internal static func hasActiveOrPendingSteps(_ steps: [CascadeStep]) -> Bool {
        CascadeStep.hasActiveTrailingStep(in: steps)
            || steps.contains {
                $0.status == .waiting
                    || $0.status == .blocked
                    || $0.isQueuedInOutbox
            }
    }

    /// Reconciles server-confirmed steps with pending local optimistic turns via the unified
    /// `MessageEchoReconciler` so confirmed messages replace pending turns atomically in place
    /// with a stable `displayId` and zero duplicate tail appends.
    internal func mergeRemoteStepsPreservingOptimisticTurn(
        cascadeId: String,
        remoteSteps: [CascadeStep],
        source: StepMergeSource = .streamDelta,
        totalLengthHint: Int? = nil,
        isSnapshotComplete: Bool = true
    ) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return remoteSteps }
        let pendingBeforeList = pendingOptimisticTurnsByCascadeId[cascadeId] ?? []
        let serverPendingSteers = serverPendingSteersByCascadeId[cascadeId] ?? []
        if remoteSteps.isEmpty && pendingBeforeList.isEmpty && serverPendingSteers.isEmpty {
            return remoteSteps
        }
        let revBefore = stepMergeRevisionByCascadeId[cascadeId] ?? 0
        let confirmedBeforeCount = confirmedServerSteps(for: cascadeId).count
        let cleanRemote = MessageEchoReconciler.extractConfirmedServerSteps(remoteSteps)
        let mediaPreservedRemoteSteps = StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous: stepsByCascadeId[cascadeId] ?? [],
            incoming: cleanRemote
        )
        let mappings = confirmedMessageMappingsByCascadeId[cascadeId] ?? [:]
        let result = MessageEchoReconciler.reconcile(
            cascadeId: cascadeId,
            confirmedServerSteps: mediaPreservedRemoteSteps,
            pendingMessages: pendingBeforeList,
            confirmedMappings: mappings,
            source: source,
            hostId: activeMessageHostScope(for: cascadeId),
            hasFailedSend: lastFailedSendByCascadeId[cascadeId] != nil,
            diagnostics: messageDeliveryDiagnostics
        )
        confirmedServerStepsByCascadeId[cascadeId] = result.confirmedServerSteps
        if result.remainingPending.isEmpty {
            pendingOptimisticTurnsByCascadeId.removeValue(forKey: cascadeId)
        } else {
            pendingOptimisticTurnsByCascadeId[cascadeId] = result.remainingPending
        }
        if result.confirmedMappings.isEmpty {
            confirmedMessageMappingsByCascadeId.removeValue(forKey: cascadeId)
        } else {
            confirmedMessageMappingsByCascadeId[cascadeId] = result.confirmedMappings
        }
        let revAfter = revBefore &+ 1
        stepMergeRevisionByCascadeId[cascadeId] = revAfter
        messageDeliveryDiagnostics.recordMerge(
            cascadeId: cascadeId,
            source: source.rawValue,
            revisionBefore: revBefore,
            revisionAfter: revAfter,
            confirmedBefore: confirmedBeforeCount,
            confirmedAfter: result.confirmedServerSteps.count,
            pendingBefore: pendingBeforeList.count,
            pendingAfter: result.remainingPending.count,
            tailPreserved: result.tailPreserved,
            staleRejected: false,
            duplicateCandidates: result.duplicateCandidateCount
        )
        return appendUnmatchedServerPendingSteers(
            cascadeId: cascadeId,
            presentationSteps: result.presentationSteps,
            serverPendingSteers: serverPendingSteers
        )
    }

    private func appendUnmatchedServerPendingSteers(
        cascadeId: String,
        presentationSteps: [CascadeStep],
        serverPendingSteers: [PendingAgentMessage]
    ) -> [CascadeStep] {
        guard !serverPendingSteers.isEmpty else { return presentationSteps }
        var existingClientIds: Set<String> = []
        var existingServerMsgIds: Set<String> = []
        let latestConfirmedUserCreatedAt = presentationSteps
            .last(where: { $0.type == .userInput && !$0.isOptimisticLocal })?.createdAt
        var optimisticSteerTexts: [String] = []
        for step in presentationSteps {
            if let cid = step.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines), !cid.isEmpty {
                existingClientIds.insert(cid)
            }
            if let sid = step.serverMessageId?.trimmingCharacters(in: .whitespacesAndNewlines), !sid.isEmpty {
                existingServerMsgIds.insert(sid)
            }
            if step.type == .userInput, step.isOptimisticLocal, step.deliveryStrategy.isSteer,
               let text = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty {
                optimisticSteerTexts.append(text)
            }
        }
        var toAppend: [CascadeStep] = []
        var nextIndex = (presentationSteps.map(\.stepIndex).max() ?? -1) + 1
        for pending in serverPendingSteers {
            let cleanSrvId = pending.id.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanCliId = pending.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !cleanSrvId.isEmpty && existingServerMsgIds.contains(cleanSrvId) { continue }
            if !cleanCliId.isEmpty && existingClientIds.contains(cleanCliId) { continue }
            let normText = pending.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if pending.createdAt.timeIntervalSince1970 > 0,
               let latestConfirmedUserCreatedAt,
               latestConfirmedUserCreatedAt >= pending.createdAt,
               presentationSteps.contains(where: { s in
                   s.type == .userInput
                       && !s.isOptimisticLocal
                       && s.createdAt >= pending.createdAt
                       && s.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) == normText
               }) {
                continue
            }
            if let optIdx = optimisticSteerTexts.firstIndex(of: normText) {
                optimisticSteerTexts.remove(at: optIdx)
                continue
            }
            let resolvedKey = !cleanSrvId.isEmpty ? cleanSrvId : (!cleanCliId.isEmpty ? cleanCliId : "\(nextIndex)")
            if var base = pending.step {
                base.cascadeId = cascadeId
                base.stepIndex = nextIndex
                base.type = .userInput
                base.status = .done
                base.deliveryStrategy = .nextInvocation
                base.serverMessageId = cleanSrvId.isEmpty ? base.serverMessageId : cleanSrvId
                base.clientMessageId = cleanCliId.isEmpty ? base.clientMessageId : cleanCliId
                base.localDisplayId = "srv-pending-\(resolvedKey)"
                base.isOptimisticLocal = true
                toAppend.append(base)
            } else {
                let synthetic = CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: nextIndex,
                    type: .userInput,
                    status: .done,
                    createdAt: pending.createdAt.timeIntervalSince1970 > 0 ? pending.createdAt : Date(),
                    userInput: pending.text,
                    attachedMentions: pending.attachments.map(\.label),
                    deliveryStrategy: .nextInvocation,
                    clientMessageId: cleanCliId.isEmpty ? nil : cleanCliId,
                    serverMessageId: cleanSrvId.isEmpty ? nil : cleanSrvId,
                    localDisplayId: "srv-pending-\(resolvedKey)",
                    isOptimisticLocal: true
                )
                toAppend.append(synthetic)
            }
            nextIndex += 1
        }
        return toAppend.isEmpty ? presentationSteps : (presentationSteps + toAppend)
    }

    public var isSummaryStreamHealthy: Bool {
        if let engine = kmpEngine {
            return kmpSummaryStreamTask != nil && engine.isSummaryStreamHealthy
        }
        if activeHost.channel == .cloudRelay {
            return (!localSummaryStreamTasks.isEmpty && hasReceivedLocalStreamEvent)
                || (cloudSummaryStreamTask != nil && hasReceivedCloudStreamEvent)
        }
        return !localSummaryStreamTasks.isEmpty && hasReceivedLocalStreamEvent
    }

    internal func cancelAllSummaryStreams(includeLiveChat: Bool = true) {
        summaryStreamGeneration &+= 1
        activeSummaryStreamTargetKey = nil
        kmpSummaryStreamTask?.cancel()
        kmpSummaryStreamTask = nil
        kmpWorkspaceStreamTask?.cancel()
        kmpWorkspaceStreamTask = nil
        deferredKmpSummaryFlushTask?.cancel()
        deferredKmpSummaryFlushTask = nil
        deferredKmpSummaryUpdatesById.removeAll()
        kmpEngine?.stopSummaryStream()
        if includeLiveChat {
            kmpLiveChatStreamTask?.cancel()
            kmpLiveChatStreamTask = nil
            deferredKmpLiveChatUpdates.removeAll()
            kmpEngine?.stopLiveChatStream()
        }
        flushPendingStepsPersistence()
        for task in localSummaryStreamTasks.values {
            task.cancel()
        }
        localSummaryStreamTasks.removeAll()
        cloudSummaryStreamTask?.cancel()
        cloudSummaryStreamTask = nil
        hasReceivedLocalStreamEvent = false
        hasReceivedCloudStreamEvent = false
    }

    public func stopLiveChatStream() {
        flushPendingStepsPersistence(for: activeCascadeId)
        flushPendingComposerDraftPersistence()
        kmpEngine?.stopLiveChatStream()
    }

    internal func startKmpConnectionStateSubscriptionIfNeeded() {
        startKmpChatDeliveryStateSubscriptionIfNeeded()
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpConnectionStateTask != nil { return }
        let stream = engine.connectionStateUpdatesStream()
        kmpConnectionStateTask = Task { [weak self] in
            defer {
                if let self {
                    self.kmpConnectionStateTask = nil
                }
            }
            for await snapshot in stream {
                guard let self, !Task.isCancelled, !self.isNetworkingSuspended else { break }
                self.applyKmpConnectionStateSnapshot(snapshot)
            }
        }
    }

    internal func startKmpChatDeliveryStateSubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpChatDeliveryStateTask != nil { return }
        let stream = engine.chatDeliveryStateUpdatesStream()
        kmpChatDeliveryStateTask = Task { [weak self] in
            defer {
                if let self {
                    self.kmpChatDeliveryStateTask = nil
                }
            }
            for await snapshot in stream {
                guard let self, !Task.isCancelled else { break }
                self.applyKmpChatDeliveryState(snapshot)
            }
        }
    }

    internal func applyKmpChatDeliveryState(_ snapshot: KmpChatDeliveryStateSnapshot) {
        guard !isVerificationMode else { return }

        // 1. Apply any optimistic cas-* -> real server UUID migrations performed by background KMP replay
        for (oldId, newId) in snapshot.migratedCascadeIds where !oldId.isEmpty && !newId.isEmpty && oldId != newId {
            let hasOldLocally = activeCascadeId == oldId
                || summaries.contains(where: { $0.cascadeId == oldId })
                || stepsByCascadeId[oldId] != nil
                || lastFailedSendByCascadeId[oldId] != nil
                || retryingOutboxByCascadeId[oldId] != nil
            if hasOldLocally {
                migrateCascadeSession(from: oldId, to: newId)
            }
        }

        let previousRetryingCids = Set(retryingOutboxByCascadeId.keys)
        if kmpPendingOutboxCount != snapshot.pendingOutboxCount {
            kmpPendingOutboxCount = snapshot.pendingOutboxCount
        }
        if retryingOutboxByCascadeId != snapshot.retryingByCascadeId {
            retryingOutboxByCascadeId = snapshot.retryingByCascadeId
        }
        let nextPendingCount = max(snapshot.pendingOutboxCount, retryingOutboxByCascadeId.count)
        if pendingOutboxCount != nextPendingCount {
            pendingOutboxCount = nextPendingCount
        }

        // 2. Sync permanent failed-send records from KMP (including after 4x backoff exhaustion)
        let incomingFailedIds = Set(snapshot.failedSendsByCascadeId.keys)
        let storeRef = projectionStore
        for staleCid in kmpTrackedFailedSendCascadeIds where !incomingFailedIds.contains(staleCid) {
            if let removed = lastFailedSendByCascadeId.removeValue(forKey: staleCid) {
                let stepsBefore = stepsByCascadeId[staleCid]
                removeFailedBubble(for: staleCid, removed)
                let stepsAfter = stepsByCascadeId[staleCid]
                if stepsBefore != stepsAfter, let updated = stepsAfter {
                    Task { await storeRef.saveProjectedSteps(updated, for: staleCid) }
                }
                if activeCascadeId == staleCid {
                    stepLoadErrorText = nil
                }
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == staleCid }),
                   summaries[sumIdx].status == .error,
                   summaries[sumIdx].statusSubtitle == Self.failedSendSubtitle(for: removed.errorMessage) {
                    summaries[sumIdx].status = .done
                    summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                        status: .unspecified,
                        stepCount: summaries[sumIdx].stepCount,
                        isUnread: summaries[sumIdx].isUnread
                    )
                    scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
                }
                Task { await storeRef.removeFailedSend(cascadeId: staleCid) }
            }
        }
        kmpTrackedFailedSendCascadeIds = incomingFailedIds

        let now = Date()
        for (cid, failed) in snapshot.failedSendsByCascadeId {
            // The host may have accepted the message although its answer was lost (e.g. a 504 timeout).
            let confirmed = allKnownConfirmedSteps(for: cid)
            if isFailedMessageOnHost(failed, in: cid, steps: confirmed) {
                clearResolvedFailedSend(for: cid)
                continue
            }
            let isNewlyFailed = lastFailedSendByCascadeId[cid] != failed
            lastFailedSendByCascadeId[cid] = failed
            var preservedStep: CascadeStep
            if var steps = stepsByCascadeId[cid] {
                var didChange = false
                let failedBubble = OutboxQueuePolicy.bubbleIndex(
                    in: steps,
                    clientMessageId: failed.clientMessageId,
                    stepIndex: failed.stepIndex,
                    message: failed.message
                )
                if let failedBubble {
                    if steps[failedBubble].isQueuedInOutbox {
                        steps[failedBubble].isQueuedInOutbox = false
                        didChange = true
                    }
                    preservedStep = steps[failedBubble]
                } else {
                    let synthesized = Self.failedMessageBubble(
                        for: failed,
                        in: cid,
                        stepIndex: max(failed.stepIndex, (steps.map(\.stepIndex).max() ?? -1) + 1)
                    )
                    steps.append(synthesized)
                    preservedStep = synthesized
                    didChange = true
                }
                if didChange {
                    stepsByCascadeId[cid] = steps
                    let snapshotSteps = steps
                    Task { await storeRef.saveProjectedSteps(snapshotSteps, for: cid) }
                }
            } else {
                let synthesized = Self.failedMessageBubble(for: failed, in: cid, stepIndex: failed.stepIndex)
                preservedStep = synthesized
                stepsByCascadeId[cid] = [synthesized]
                Task { await storeRef.saveProjectedSteps([synthesized], for: cid) }
            }
            // Keep the failed bubble protected across server refreshes until genuinely confirmed or dismissed.
            let failedClientId: String = {
                if let explicit = failed.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !explicit.isEmpty {
                    return explicit
                }
                return "kmp-fail-\(cid)-\(preservedStep.stepIndex)"
            }()
            // While a retry is under way, the shared store may still report the failure from before.
            if !inFlightClientMessageIds.contains(failedClientId) {
                markUndelivered(clientMessageId: failedClientId, in: cid, as: failed.deliveryState)
            }
            if !isClientMessageConfirmed(failedClientId, for: cid),
               !(pendingOptimisticTurnsByCascadeId[cid]?.contains(where: {
                   $0.clientMessageId == failedClientId || $0.step.stepIndex == preservedStep.stepIndex
               }) ?? false) {
                var protectedStep = preservedStep
                protectedStep.clientMessageId = failedClientId
                protectedStep.localDisplayId = protectedStep.localDisplayId ?? failedClientId
                protectedStep.isOptimisticLocal = true
                let failedBaseline = failed.baselineMaxStepIndex ?? max(-1, failed.stepIndex - 1)
                let preExisting = Set(confirmed.filter { $0.type == .userInput && $0.stepIndex <= failedBaseline }.map(\.stepIndex))
                let identity = MessageIdentity(
                    clientMessageId: failedClientId,
                    hostId: activeMessageHostScope(for: cid),
                    cascadeId: cid,
                    createdAtMs: Int64(failed.failedAt.timeIntervalSince1970 * 1000.0),
                    sendSequence: allocateSendSequence(),
                    localDisplayId: protectedStep.localDisplayId
                )
                let failedPastedTexts = failed.attachments.compactMap(\.decodedPromptTextItem)
                let failedAssembled = LongText.assemblePrompt(typedText: failed.message, pastedTexts: failedPastedTexts)
                let failedFullPrompt = failedAssembled.hasPastedTexts ? failedAssembled.fullPromptText : failed.message
                pendingOptimisticTurnsByCascadeId[cid, default: []].append(
                    PendingMessageRecord(
                        identity: identity,
                        baselineMaxStepIndex: failedBaseline,
                        preExistingUserStepIndices: preExisting,
                        normalizedPrompt: Self.normalizeOptimisticPrompt(failedFullPrompt),
                        attachmentSignature: AttachmentMatchSignature.fromStep(protectedStep),
                        isBrandNewSession: Self.isOptimisticLocalDraftId(cid) || failedBaseline < 0,
                        deliveryState: failed.deliveryState,
                        step: protectedStep,
                        expiresAt: now.addingTimeInterval(60),
                        baselineMinLoadedStepIndex: confirmed.map(\.stepIndex).min(),
                        baselineFromConfirmedSteps: !confirmed.isEmpty
                    )
                )
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                let subtitle = Self.failedSendSubtitle(for: failed.errorMessage)
                if summaries[sumIdx].status != .error || summaries[sumIdx].statusSubtitle != subtitle {
                    summaries[sumIdx].status = .error
                    summaries[sumIdx].statusSubtitle = subtitle
                    summaries[sumIdx].updatedAt = max(summaries[sumIdx].updatedAt, failed.failedAt)
                    scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
                }
            }
            if isNewlyFailed && activeCascadeId == cid {
                stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
            }
        }

        // 3. Detect cascades whose background KMP outbox retry succeeded (left retrying without failing)
        let currentRetryingCids = Set(snapshot.retryingByCascadeId.keys)
        for resolvedOldCid in previousRetryingCids where !currentRetryingCids.contains(resolvedOldCid) {
            let effectiveCid = snapshot.migratedCascadeIds[resolvedOldCid] ?? resolvedOldCid
            guard !incomingFailedIds.contains(effectiveCid) && !incomingFailedIds.contains(resolvedOldCid) else {
                continue
            }
            if var steps = stepsByCascadeId[effectiveCid], steps.contains(where: \.isQueuedInOutbox) {
                for idx in steps.indices where steps[idx].isQueuedInOutbox {
                    steps[idx].isQueuedInOutbox = false
                }
                stepsByCascadeId[effectiveCid] = steps
                let saved = steps
                Task { await storeRef.saveProjectedSteps(saved, for: effectiveCid) }
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == effectiveCid }),
               summaries[sumIdx].status == .pending || summaries[sumIdx].status == .error {
                summaries[sumIdx].status = .inProgress
                summaries[sumIdx].statusSubtitle = "Running"
            }
            if activeCascadeId == effectiveCid && !effectiveCid.hasPrefix("cas-") && !effectiveCid.hasPrefix("cascade-new-") {
                syncedStepsMarkerByCascadeId.removeValue(forKey: effectiveCid)
                optimisticActiveUntilByCascadeId[effectiveCid] = Date().addingTimeInterval(60)
                syncStepsForCascade(effectiveCid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
            }
        }
    }

    internal func applyKmpConnectionStateSnapshot(_ snapshot: KmpConnectionStateSnapshot) {
        guard !isVerificationMode,
              !isNetworkingSuspended else {
            return
        }
        if snapshot.connectGeneration > 0 && snapshot.connectGeneration < minAcceptedKmpConnectGeneration {
            return
        }
        if snapshot.connectGeneration > 0,
           snapshot.connectGeneration == minAcceptedKmpConnectGeneration,
           snapshot.isConnecting,
           !isConnectingToBackend,
           isLiveBackendConnected,
           activeHost.isOnline {
            return
        }
        applyKmpDisplayStatus(snapshot.statusByHost)
        // Progressive handshake feedback: even while `isConnectingToBackend` is still true (waiting
        // on initial workspace/summary sync), immediately apply the real resolved hostname & relay
        // roster as soon as KMP's `ListInstances` completes (~1 RTT) so the top pill never sits on
        // a placeholder label longer than necessary.
        if isConnectingToBackend {
            let isRelaySnapshot = snapshot.isCloudRelay || activeHost.channel == .cloudRelay
            let isRelayResolvedSyncing = snapshot.isConnecting && (snapshot.statusText?.hasPrefix("Syncing") == true)
            let didVerifyRelayAuth = isRelaySnapshot
                && (isRelayResolvedSyncing
                    || (!snapshot.requiresCloudSignIn
                        && (!snapshot.availableRelayInstances.isEmpty
                            || snapshot.isCloudOnline
                            || snapshot.isConnected)))
            if didVerifyRelayAuth {
                isCloudReauthRequired = false
                isAutomationsAuthExpired = false
                isPresentingCloudReauthSheet = false
                shouldClearCookiesOnNextCloudReauth = false
                connectionErrorText = nil
                if !snapshot.availableRelayInstances.isEmpty {
                    availableRelayInstances = withoutRemovedHosts(snapshot.availableRelayInstances)
                }
            }
            if isRelaySnapshot,
               let resolvedName = snapshot.activeHostName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !resolvedName.isEmpty,
               resolvedName != "Antigravity Desktop",
               !RemoteHostInstance.isRawUuidPlaceholder(resolvedName) {
                var updated = activeHost
                if let resolvedId = snapshot.activeHostInstanceId?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !resolvedId.isEmpty,
                   resolvedId != "unpaired" {
                    updated.instanceId = resolvedId
                }
                updated.hostname = resolvedName
                activeHost = updated
                if isRelayResolvedSyncing { unansweredRelayLink = nil }
                if let idx = hosts.firstIndex(where: { $0.instanceId == updated.instanceId || RemoteHostInstance.isRawUuidPlaceholder($0.hostname) || $0.hostname == "Antigravity Desktop" }) {
                    hosts[idx] = updated
                }
                if !snapshot.availableRelayInstances.isEmpty {
                    availableRelayInstances = withoutRemovedHosts(snapshot.availableRelayInstances)
                }
                connectionStatusText = "Syncing · \(resolvedName)..."
            }
            return
        }
        guard snapshot.hasPairedBackend || snapshot.isConnected || snapshot.isCloudOnline || !snapshot.availableRelayInstances.isEmpty else {
            return
        }

        let wasOffline = !isLiveBackendConnected || !activeHost.isOnline
        let wasActiveChatHostOnline = isSummaryHostOnline(activeSummary)

        if (snapshot.isCloudRelay || activeHost.channel == .cloudRelay) && !snapshot.availableRelayInstances.isEmpty {
            let confirmedNow = Date()
            for inst in snapshot.availableRelayInstances where inst.status.isReachable {
                recordConfirmedHostOnline(inst.uuid, at: confirmedNow)
                recordConfirmedHostOnline(inst.name, at: confirmedNow)
            }
            if snapshot.isConnected {
                recordConfirmedHostOnline(snapshot.activeHostInstanceId ?? activeHost.instanceId, at: confirmedNow)
            }
            lastRelayTopologyProbeAt = confirmedNow
            let preferredActive: RelayInstanceInfo? = {
                guard let activeId = snapshot.activeHostInstanceId, !activeId.isEmpty else { return nil }
                guard let candidate = snapshot.availableRelayInstances.first(where: { $0.uuid == activeId }) else {
                    return nil
                }
                let isRotatedSameMachine = activeId != activeHost.instanceId
                    && candidate.status.isReachable
                    && candidate.matchesRotatedFamily(as: activeHost.hostname)
                let allowPromotion = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
                    || activeId == activeHost.instanceId
                    || isRotatedSameMachine
                guard allowPromotion else { return nil }
                return candidate
            }()
            if Self.relayInstancesHaveSemanticDifference(snapshot.availableRelayInstances, availableRelayInstances)
                || (preferredActive != nil && preferredActive?.uuid != activeHost.instanceId) {
                syncRelayInstancesToHosts(
                    snapshot.availableRelayInstances,
                    latencyMs: snapshot.lastPingLatencyMs,
                    preferredActiveInstance: preferredActive,
                    persistKeychainIfChanged: false
                )
            }
        }

        if let kmpLatency = snapshot.lastPingLatencyMs, kmpLatency > 0, lastPingLatencyMs != kmpLatency {
            lastPingLatencyMs = kmpLatency
        }

        let isRelaySnapshot = snapshot.isCloudRelay || activeHost.channel == .cloudRelay
        if isRelaySnapshot && snapshot.requiresCloudSignIn {
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
            isCloudOnline = false
            isLiveBackendConnected = false
            var offlineHost = activeHost
            offlineHost.isOnline = false
            activeHost = offlineHost
            for idx in hosts.indices where hosts[idx].channel == .cloudRelay {
                hosts[idx].isOnline = false
            }
            if !availableRelayInstances.isEmpty {
                availableRelayInstances = availableRelayInstances.map { $0.withStatus(.disconnected) }
            }
            connectionStatusText = snapshot.statusText ?? "Google Sign-In Expired"
            if let err = snapshot.errorText, !err.isEmpty {
                connectionErrorText = err
            }
            return
        }

        if isRelaySnapshot && !snapshot.requiresCloudSignIn && (snapshot.isConnected || snapshot.isCloudOnline) {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            shouldClearCookiesOnNextCloudReauth = false
        }

        let nextCloudOnline: Bool = isRelaySnapshot
            ? (snapshot.isCloudOnline && !isCloudReauthRequired)
            : (snapshot.isConnected && snapshot.activeHostIsOnline)
        isCloudOnline = nextCloudOnline
        let isActiveChatHostOnlineNow = isSummaryHostOnline(activeSummary)
        if snapshot.isConnected && snapshot.activeHostIsOnline {
            let isRotatedSameMachine: Bool = {
                guard snapshot.isCloudRelay,
                      let activeId = snapshot.activeHostInstanceId, !activeId.isEmpty,
                      activeId != activeHost.instanceId,
                      let candidate = snapshot.availableRelayInstances.first(where: { $0.uuid == activeId && $0.status.isReachable }) else {
                    return false
                }
                return candidate.matchesRotatedFamily(as: activeHost.hostname)
            }()
            let activeMatchesOrAllowed = !snapshot.isCloudRelay
                || snapshot.activeHostInstanceId == nil
                || snapshot.activeHostInstanceId == activeHost.instanceId
                || isRotatedSameMachine
                || selectedHostScope == .allHosts
                || selectedHostScope == .antigravityCloud
            if activeMatchesOrAllowed && wasOffline {
                markBackendReconnected(forceReconnectedActions: true)
            } else if activeMatchesOrAllowed && activeHost.channel == .cloudRelay {
                // Heal stale `.disconnected` entry when KMP confirms `activeHost` is online so the
                // host picker never shows a red dot + "Desktop tunnel offline" alongside OnlineIdle.
                let targetUuid = snapshot.activeHostInstanceId ?? activeHost.instanceId
                if !targetUuid.isEmpty && availableRelayInstances.contains(where: { $0.uuid == targetUuid && !$0.status.isReachable }) {
                    availableRelayInstances = availableRelayInstances.map { inst in
                        inst.uuid == targetUuid ? inst.withStatus(.connected) : inst
                    }
                }
                if let idx = hosts.firstIndex(where: { $0.instanceId == targetUuid && !$0.isOnline }) {
                    hosts[idx].isOnline = true
                }
            }
            if !wasActiveChatHostOnline && isSummaryHostOnline(activeSummary) {
                if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                    if lastFailedSendByCascadeId[cid] == nil {
                        stepLoadErrorText = nil
                    }
                    syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
                }
                flushNextQueuedMessageIfIdle()
            }
        } else if (!snapshot.isConnected || !snapshot.activeHostIsOnline)
            && !snapshot.isConnecting
            && snapshot.hasPairedBackend {
            let isLocalHostScope: Bool = {
                if case .localHost = selectedHostScope { return true }
                return false
            }()
            let snapshotMatchesActiveHost = !snapshot.isCloudRelay
                || snapshot.activeHostInstanceId == activeHost.instanceId
            let hasAuthoritativeAllOffline = !snapshot.availableRelayInstances.isEmpty
                && !snapshot.availableRelayInstances.contains(where: \.status.isReachable)
            let shouldMarkLocalOffline = (snapshotMatchesActiveHost || hasAuthoritativeAllOffline)
                && (!wasOffline || isLiveBackendConnected || activeHost.isOnline || !connectionLifecyclePhase.isOfflineBackoff)
            if shouldMarkLocalOffline {
                isLiveBackendConnected = false
                var offlineHost = activeHost
                offlineHost.isOnline = false
                activeHost = offlineHost
                if let idx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId }) {
                    hosts[idx] = offlineHost
                }
                if nextCloudOnline && !isLocalHostScope {
                    connectionStatusText = "Cloud Online · Local hosts offline"
                    connectionErrorText = nil
                } else {
                    connectionStatusText = "Offline · \(offlineHost.hostname)"
                }
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: reconnectAttemptCount,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
                ensureOfflineRecoveryLoopRunning()
            } else if nextCloudOnline && !isLocalHostScope && !hasAnyOnlineLocalHost {
                connectionStatusText = "Cloud Online · Local hosts offline"
                connectionErrorText = nil
                ensureOfflineRecoveryLoopRunning()
            } else {
                ensureOfflineRecoveryLoopRunning()
            }
            if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                    if lastFailedSendByCascadeId[cid] == nil {
                        stepLoadErrorText = nil
                    }
                    syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
                }
                flushNextQueuedMessageIfIdle()
            }
        } else if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                if lastFailedSendByCascadeId[cid] == nil {
                    stepLoadErrorText = nil
                }
                syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
            }
            flushNextQueuedMessageIfIdle()
        }
    }

    internal func startKmpLiveChatSubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpLiveChatStreamTask != nil { return }
        deferredKmpLiveChatUpdates.removeAll()
        let generation = summaryStreamGeneration
        let stream = engine.liveChatUpdatesStream()
        kmpLiveChatStreamTask = Task { [weak self] in
            defer {
                if let self, self.summaryStreamGeneration == generation {
                    self.kmpLiveChatStreamTask = nil
                }
            }
            for await update in stream {
                guard let self, !Task.isCancelled, self.summaryStreamGeneration == generation else { break }
                if self.shouldDeferKmpSummaryMergeForScroll {
                    self.enqueueDeferredKmpLiveChatUpdate(update, generation: generation)
                    if !self.isUiBusyForPreload {
                        self.scheduleDeferredKmpSummaryFlushIfNeeded()
                    }
                    continue
                }
                if !self.deferredKmpLiveChatUpdates.isEmpty {
                    self.flushDeferredKmpLiveChatUpdatesSynchronously(expectedGeneration: generation)
                }
                self.applyKmpLiveChatUpdate(update)
            }
        }
    }

    internal func enqueueDeferredKmpLiveChatUpdate(_ update: KmpLiveChatUpdate, generation: UInt64) {
        if update.isSnapshotComplete {
            deferredKmpLiveChatUpdates.removeAll { $0.update.cascadeId == update.cascadeId }
        } else if deferredKmpLiveChatUpdates.count >= 24 {
            // Merge older incremental frames for the same cascade by stepIndex to stay bounded.
            var mergedByIndex: [Int: CascadeStep] = [:]
            var latestTotalLength: Int? = nil
            var latestRunStatus: String? = nil
            var latestWaitingSteps: [CascadeStep] = []
            var hadWaitingUpdate = false
            var latestPendingAgentMessages: [PendingAgentMessage] = []
            var hadPendingAgentMessagesUpdate = false
            var retainedOthers: [(generation: UInt64, update: KmpLiveChatUpdate)] = []
            for entry in deferredKmpLiveChatUpdates {
                if entry.update.cascadeId == update.cascadeId && entry.generation == generation {
                    for s in entry.update.steps { mergedByIndex[s.stepIndex] = s }
                    if let len = entry.update.totalLength { latestTotalLength = len }
                    if let status = entry.update.runStatus { latestRunStatus = status }
                    if entry.update.hasWaitingStepsUpdate {
                        hadWaitingUpdate = true
                        latestWaitingSteps = entry.update.pendingWaitingSteps
                    }
                    if entry.update.hasPendingAgentMessagesUpdate {
                        hadPendingAgentMessagesUpdate = true
                        latestPendingAgentMessages = entry.update.pendingAgentMessages
                    }
                } else {
                    retainedOthers.append(entry)
                }
            }
            for s in update.steps { mergedByIndex[s.stepIndex] = s }
            let mergedUpdate = KmpLiveChatUpdate(
                cascadeId: update.cascadeId,
                steps: mergedByIndex.values.sorted { $0.stepIndex < $1.stepIndex },
                totalLength: update.totalLength ?? latestTotalLength,
                runStatus: update.runStatus ?? latestRunStatus,
                isSnapshotComplete: false,
                pendingWaitingSteps: update.hasWaitingStepsUpdate ? update.pendingWaitingSteps : latestWaitingSteps,
                hasWaitingStepsUpdate: update.hasWaitingStepsUpdate || hadWaitingUpdate,
                pendingAgentMessages: update.hasPendingAgentMessagesUpdate ? update.pendingAgentMessages : latestPendingAgentMessages,
                hasPendingAgentMessagesUpdate: update.hasPendingAgentMessagesUpdate || hadPendingAgentMessagesUpdate
            )
            deferredKmpLiveChatUpdates = retainedOthers
            deferredKmpLiveChatUpdates.append((generation: generation, update: mergedUpdate))
            return
        }
        deferredKmpLiveChatUpdates.append((generation: generation, update: update))
    }

    internal func flushDeferredKmpLiveChatUpdatesSynchronously(expectedGeneration: UInt64) {
        guard !deferredKmpLiveChatUpdates.isEmpty else { return }
        let queued = deferredKmpLiveChatUpdates
        deferredKmpLiveChatUpdates.removeAll()
        for entry in queued where entry.generation == expectedGeneration {
            applyKmpLiveChatUpdate(entry.update)
        }
    }

    /// True when the message itself is among the steps of the host. Later steps alone prove nothing about it.
    internal static func isFailedSendResolvedByServerSteps(
        failed: FailedSendSnapshot,
        confirmedServerSteps: [CascadeStep]
    ) -> Bool {
        guard !confirmedServerSteps.isEmpty else { return false }
        let pastedTexts = failed.attachments.compactMap(\.decodedPromptTextItem)
        let assembled = LongText.assemblePrompt(typedText: failed.message, pastedTexts: pastedTexts)
        let fullPrompt = assembled.hasPastedTexts ? assembled.fullPromptText : failed.message
        let normalizedFailed = normalizeOptimisticPrompt(fullPrompt)
        let minMatchIndex = failed.earliestStepIndex
        let hasValidOriginProof = minMatchIndex > 0
            || failed.baselineMaxStepIndex != nil
            || confirmedServerSteps.contains { $0.type != .userInput }
        guard hasValidOriginProof else { return false }
        if !normalizedFailed.isEmpty {
            return confirmedServerSteps.contains { step in
                step.type == .userInput
                    && step.stepIndex >= minMatchIndex
                    && optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: normalizedFailed)
            }
        }
        if !failed.attachments.isEmpty {
            return confirmedServerSteps.contains { step in
                step.type == .userInput
                    && step.stepIndex >= minMatchIndex
                    && !step.attachedMedia.isEmpty
            }
        }
        return false
    }

    internal func prunePendingOptimisticTurn(forCascadeId cid: String, matching failed: FailedSendSnapshot) {
        let normalizedFailed = Self.normalizeOptimisticPrompt(failed.message)
        let failedClientId = failed.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines)
        guard var list = pendingOptimisticTurnsByCascadeId[cid], !list.isEmpty else { return }
        // Another message may have the same text, or the same position, so these only decide when there is no ID.
        let failedTurn: Int? = if let failedClientId, !failedClientId.isEmpty {
            list.lastIndex { $0.clientMessageId == failedClientId }
        } else {
            list.lastIndex { $0.step.stepIndex == failed.stepIndex }
                ?? list.lastIndex { !normalizedFailed.isEmpty && $0.normalizedPrompt == normalizedFailed }
        }
        if let failedTurn { list.remove(at: failedTurn) }
        if list.isEmpty {
            pendingOptimisticTurnsByCascadeId.removeValue(forKey: cid)
        } else {
            pendingOptimisticTurnsByCascadeId[cid] = list
        }
    }

    /// Forgets the failure of one message after it was sent. The failure of another message stays.
    internal func clearFailedSend(for cid: String, clientMessageId: String) {
        guard lastFailedSendByCascadeId[cid]?.clientMessageId == clientMessageId else { return }
        lastFailedSendByCascadeId.removeValue(forKey: cid)
    }

    /// There is room for one failed message per conversation, so a second one stays in the queue. The failure
    /// counts as new, which keeps the queue waiting until the user has dealt with the first one.
    internal func keepBehindOtherFailure(_ entry: OutboxEntry, in cid: String) async -> Bool {
        guard let other = lastFailedSendByCascadeId[cid], !OutboxQueuePolicy.isSameMessage(entry, as: other) else {
            return false
        }
        let renewed = FailedSendSnapshot(
            cascadeId: other.cascadeId,
            stepIndex: other.stepIndex,
            message: other.message,
            attachments: other.attachments,
            deliveryStrategy: other.deliveryStrategy,
            errorMessage: other.errorMessage,
            attemptCount: other.attemptCount,
            failedAt: max(Date(), entry.createdAt),
            clientMessageId: other.clientMessageId,
            deliveryStateCode: other.deliveryStateCode,
            baselineMaxStepIndex: other.baselineMaxStepIndex,
            draftParts: other.draftParts
        )
        lastFailedSendByCascadeId[cid] = renewed
        retryingOutboxByCascadeId.removeValue(forKey: cid)
        if activeCascadeId == cid {
            stepLoadErrorText = Self.formatSendBannerMessage(entry.lastErrorMessage ?? "Message dispatch failed")
        }
        await projectionStore.saveFailedSend(renewed)
        await projectionStore.updateOutboxEntry(entry)
        pendingOutboxCount = max(await projectionStore.loadPendingOutbox().count, kmpPendingOutboxCount)
        return true
    }

    /// Atomically clears a resolved/obsolete failed-send record from in-memory state,
    /// Swift disk persistence (`LocalProjectionStore`), and KMP `CascadeChatDomainStore`
    /// so it can never resurrect as a zombie red dot on subsequent stream ticks or cold restarts.
    internal func clearResolvedFailedSend(for cid: String, notifyKmp: Bool = true) {
        guard !cid.isEmpty else { return }
        let removed = lastFailedSendByCascadeId.removeValue(forKey: cid)
        kmpTrackedFailedSendCascadeIds.remove(cid)
        if let removed {
            prunePendingOptimisticTurn(forCascadeId: cid, matching: removed)
        }
        if activeCascadeId == cid {
            stepLoadErrorText = nil
        }
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }),
           summaries[sumIdx].status == .error,
           summaries[sumIdx].statusSubtitle == Self.failedSendSubtitle(for: removed?.errorMessage) {
            summaries[sumIdx].status = .done
            summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: .unspecified,
                stepCount: summaries[sumIdx].stepCount,
                isUnread: summaries[sumIdx].isUnread
            )
            scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
        }
        let storeRef = projectionStore
        let engineRef = notifyKmp ? kmpEngine : nil
        Task { [weak self] in
            if self?.lastFailedSendByCascadeId[cid] == nil {
                await storeRef.removeFailedSend(cascadeId: cid)
                _ = await engineRef?.dismissFailedSend(cascadeId: cid)
                // Messages that waited behind the failed one may go now.
                self?.schedulePendingOutboxAutoReplay()
            }
        }
    }

    @ObservationIgnored internal var lastRunningFrame: (cid: String, generation: UInt64, extent: Int, at: Date)?

    internal func hasFreshRunningTail(_ cid: String, summary: CascadeSummary, now: Date = Date()) -> Bool {
        guard let frame = lastRunningFrame, frame.cid == cid, frame.generation == hostSwitchGeneration,
              summary.status == .inProgress, summary.stepCount > 0, summary.stepCount == frame.extent,
              (0..<8).contains(now.timeIntervalSince(frame.at)) else { return false }
        return CascadeStep.coveredStepExtent(in: confirmedServerSteps(for: cid)) == frame.extent
    }

    internal func applyKmpLiveChatUpdate(_ update: KmpLiveChatUpdate) {
        let rawCid = update.cascadeId
        guard !rawCid.isEmpty else { return }
        let cid: String = {
            if !activeCascadeId.isEmpty && AntigravityCloudDetector.matchesCascadeIdentifier(rawCid, activeCascadeId) {
                return activeCascadeId
            }
            if let matched = summaries.first(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, rawCid) }) {
                return matched.cascadeId
            }
            return rawCid
        }()
        self.lastBackendActivityAt = Date()

        let hadPendingOptimistic = hasPendingOptimisticUserTurn(for: cid)
        if update.hasPendingAgentMessagesUpdate {
            let visiblePending = reconcilePendingAgentMessages(for: cid, serverMessages: update.pendingAgentMessages)
            let serverSteers = visiblePending.filter(\.isSteerNextInvocation)
            if serverSteers.isEmpty {
                serverPendingSteersByCascadeId.removeValue(forKey: cid)
            } else {
                serverPendingSteersByCascadeId[cid] = serverSteers
            }
        }
        let incomingSteps = update.steps
        let rawServerOnlyIncoming = MessageEchoReconciler.extractConfirmedServerSteps(incomingSteps)
        if rawServerOnlyIncoming.isEmpty && update.hasPendingAgentMessagesUpdate {
            let baseConfirmed = confirmedServerSteps(for: cid)
            let reprojected = mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: cid,
                remoteSteps: baseConfirmed,
                source: .streamDelta,
                totalLengthHint: update.totalLength,
                isSnapshotComplete: update.isSnapshotComplete
            )
            if (stepsByCascadeId[cid] ?? []) != reprojected {
                stepsByCascadeId[cid] = reprojected
            }
        }
        if !rawServerOnlyIncoming.isEmpty {
            self.locallyCreatedEmptyCascadeIds.remove(cid)
            let existing = self.stepsByCascadeId[cid] ?? []
            let confirmedBase = self.confirmedServerSteps(for: cid)
            let rangeCacheBase = self.prefetchedHistoryStepsByCascadeId[cid] ?? [:]
            let serverOnlyIncoming = self.holdAcknowledgedApprovals(cascadeId: cid, steps: rawServerOnlyIncoming)
            let mergeOutcome = StepHistoryMergePolicy.merge(
                existing: confirmedBase,
                existingRangeCache: rangeCacheBase,
                incoming: serverOnlyIncoming,
                semantics: .liveDelta(
                    totalLengthHint: update.totalLength,
                    isSnapshotComplete: update.isSnapshotComplete
                )
            )
            let confirmedMerged = mergeOutcome.steps
            if cid == activeCascadeId, !serverOnlyIncoming.isEmpty {
                let extent = CascadeStep.coveredStepExtent(in: confirmedMerged)
                if extent >= (update.totalLength ?? 0), CascadeStep.coveredStepExtent(in: serverOnlyIncoming) == extent {
                    lastRunningFrame = (cid, hostSwitchGeneration, extent, Date())
                }
            }
            self.confirmedServerStepsByCascadeId[cid] = confirmedMerged
            if mergeOutcome.nonAdjacentCachedPages.isEmpty {
                self.prefetchedHistoryStepsByCascadeId.removeValue(forKey: cid)
            } else {
                self.prefetchedHistoryStepsByCascadeId[cid] = mergeOutcome.nonAdjacentCachedPages
            }
            self.lastWriteSemanticsByCascadeId[cid] = StepWriteSemantics.liveDelta().wireName
            self.lastReadSourceByCascadeId[cid] = .liveStreamDelta
            let (mergedSteps, isFailedSendSettled) = mergeSettlingFailedSend(in: cid) {
                mergeRemoteStepsPreservingOptimisticTurn(
                    cascadeId: cid,
                    remoteSteps: confirmedMerged,
                    source: update.isSnapshotComplete ? .fullSnapshot : .streamDelta,
                    totalLengthHint: update.totalLength,
                    isSnapshotComplete: update.isSnapshotComplete
                )
            }

            let normalizedMergedSteps = CascadeStep.keepingKnownTimes(of: existing, in: mergedSteps)

            let isTrailingReplyTextOnly: Bool = {
                guard mergeOutcome.changedIndices.count == 1,
                      !hadPendingOptimistic,
                      !isFailedSendSettled,
                      !hasPendingOptimisticUserTurn(for: cid),
                      existing.count == normalizedMergedSteps.count,
                      existing.count == confirmedMerged.count,
                      existing.count == confirmedBase.count,
                      let oldLast = existing.last,
                      let newLast = normalizedMergedSteps.last,
                      let onlyChangedIdx = mergeOutcome.changedIndices.first,
                      oldLast.stepIndex == onlyChangedIdx,
                      newLast.stepIndex == onlyChangedIdx,
                      newLast.type == .plannerResponse || newLast.type == .notifyUser,
                      newLast.onlyAddsText(to: oldLast) else {
                    return false
                }
                return true
            }()

            let stepsDidChange = isTrailingReplyTextOnly
                ? (existing.last != normalizedMergedSteps.last)
                : (existing != normalizedMergedSteps)

            if stepsDidChange {
                if isTrailingReplyTextOnly {
                    isTrailingReplyTextOnlyStepUpdate = true
                    self.stepsByCascadeId[cid] = normalizedMergedSteps
                    isTrailingReplyTextOnlyStepUpdate = false
                } else {
                    self.stepsByCascadeId[cid] = normalizedMergedSteps
                    self.harvestEmbedResources(from: normalizedMergedSteps)
                }
                let rawRunUpper = update.runStatus?.uppercased() ?? ""
                let runStatusIndicatesActive = rawRunUpper.contains("RUNNING")
                    || rawRunUpper.contains("IN_PROGRESS")
                    || rawRunUpper.contains("PENDING")
                let tailHasInProgress = normalizedMergedSteps.last.map {
                    $0.status == .inProgress || ($0.status == .pending && !$0.isQueuedInOutbox)
                } ?? false
                let isActivelyStreamingFrame = runStatusIndicatesActive || tailHasInProgress
                scheduleDebouncedStepsPersist(
                    normalizedMergedSteps,
                    for: cid,
                    immediate: update.isSnapshotComplete
                        && !isActivelyStreamingFrame
                        && !isAwaitingUserTurn(for: cid)
                )
            }
            if !self.syncedConfigCascadeIds.contains(cid),
               let latestCfgStep = normalizedMergedSteps.last(where: {
                   $0.type == .userInput && ($0.recordedExecutionMode != nil || $0.recordedModelId != nil)
               }) {
                self.syncedConfigCascadeIds.insert(cid)
                if self.activeCascadeId == cid {
                    self.applyRecordedConversationConfig(from: latestCfgStep)
                }
            }
            if isFailedSendSettled {
                self.clearResolvedFailedSend(for: cid)
            }
            let remoteAdvanced = isFailedSendSettled
                || normalizedMergedSteps.count > existing.count
                || (hadPendingOptimistic && !hasPendingOptimisticUserTurn(for: cid))
            if self.activeCascadeId == cid {
                let hasReadable = normalizedMergedSteps.contains(where: \.hasReadableConversationText)
                if hasReadable {
                    self.firstOpenSlowHintCascadeIds.remove(cid)
                }
                let hasRenderable = normalizedMergedSteps.contains(where: \.hasRenderableChatContent)
                let isSparseUserOnlyTail = (normalizedMergedSteps.first?.stepIndex ?? 0) > 0
                    && normalizedMergedSteps.allSatisfy { $0.type == .userInput }
                let hasActiveOptimisticSend = (self.optimisticActiveUntilByCascadeId[cid].map { $0 > Date() } ?? false)
                    || self.hasPendingOptimisticUserTurn(for: cid)
                    || self.hasInFlightSend(for: cid)
                let isIncompletePartialSlice = !update.isSnapshotComplete
                    && (!hasReadable
                        && !hasRenderable
                        || isSparseUserOnlyTail
                        || (CascadeStep.hasUnansweredLatestUserTurn(in: normalizedMergedSteps) && !hasActiveOptimisticSend))
                if !isIncompletePartialSlice {
                    if self.isLoadingSteps {
                        self.isLoadingSteps = false
                    }
                    if self.isSyncingLatestSteps {
                        self.isSyncingLatestSteps = false
                    }
                }
                // P0-3: Decouple Running live-stream handoff from waiting on non-critical wire repair.
                let summaryNow = self.summaries.first(where: {
                    $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
                })
                let isRunningSummaryNow = summaryNow?.status == .inProgress
                    || summaryNow?.status == .pending
                    || summaryNow?.status == .waiting
                    || summaryNow?.status == .blocked
                let rawRunUpper = update.runStatus?.uppercased() ?? ""
                let isRunningFrame = rawRunUpper.contains("RUNNING")
                    || rawRunUpper.contains("IN_PROGRESS")
                    || rawRunUpper.contains("PENDING")
                    || rawRunUpper.contains("WAITING")
                if !update.isSnapshotComplete,
                   (isRunningSummaryNow || isRunningFrame),
                   self.activeStepSyncPollsUntilIdle,
                   let engine = self.kmpEngine,
                   engine.supportsNativeLiveChatStream {
                    let isCloudNow = self.resolveEffectiveCloudRuntime(for: cid, summary: summaryNow)
                    engine.startLiveChatStream(
                        cascadeId: cid,
                        isCloud: isCloudNow,
                        instanceUuidOverride: summaryNow?.originInstanceUuid
                    )
                }
                self.stepReadTimeoutSince = nil
                let preserveApprovalFailureBanner = !remoteAdvanced
                    && (self.stepLoadErrorText?.hasPrefix("Approval failed:") == true)
                    && normalizedMergedSteps.contains(where: \.isWaitingForUser)
                if self.lastFailedSendByCascadeId[cid] == nil && !preserveApprovalFailureBanner {
                    self.stepLoadErrorText = nil
                }
            }
        }

        let currentSteps = self.stepsByCascadeId[cid] ?? incomingSteps
        let ignoredOptimistic = self.unconfirmedOptimisticStepIndices(for: cid)
        var prunedStaleExtraWaitings = false
        if update.hasWaitingStepsUpdate {
            let filtered = update.pendingWaitingSteps.filter { ws in
                ws.isWaitingForUser
                    && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                        ws,
                        in: currentSteps,
                        ignoringStepIndices: ignoredOptimistic
                    )
            }
            if filtered.isEmpty {
                prunedStaleExtraWaitings = self.pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: cid) != nil
            } else {
                self.pendingSubagentWaitingStepsByCascadeId[cid] = filtered
            }
        } else if let existingExtra = self.pendingSubagentWaitingStepsByCascadeId[cid], !existingExtra.isEmpty {
            let pruned = existingExtra.filter { ws in
                ws.isWaitingForUser
                    && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                        ws,
                        in: currentSteps,
                        ignoringStepIndices: ignoredOptimistic
                    )
            }
            if pruned != existingExtra {
                prunedStaleExtraWaitings = true
                if pruned.isEmpty {
                    self.pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: cid)
                } else {
                    self.pendingSubagentWaitingStepsByCascadeId[cid] = pruned
                }
            }
        }

        let activeExtraWaitings = (self.pendingSubagentWaitingStepsByCascadeId[cid] ?? []).filter { ws in
            ws.isWaitingForUser
                && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                    ws,
                    in: currentSteps,
                    ignoringStepIndices: ignoredOptimistic
                )
        }
        let turnTail: ArraySlice<CascadeStep> = {
            if let lastUserIdx = currentSteps.lastIndex(where: { $0.type == .userInput }) {
                return currentSteps[(lastUserIdx + 1)...]
            }
            return currentSteps[...]
        }()
        if CascadeStep.hasTerminalTurnOutcome(in: currentSteps)
            || turnTail.contains(where: { $0.status == .waiting || $0.status == .blocked })
            || !activeExtraWaitings.isEmpty {
            self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
        }
        let parsedRunStatus: CortexStepStatus? = {
            guard let raw = update.runStatus?.uppercased(), !raw.isEmpty else { return nil }
            if raw.contains("WAITING") || raw.contains("BLOCKED") { return .waiting }
            if raw.contains("RUNNING") || raw.contains("IN_PROGRESS") || raw.contains("PENDING") { return .inProgress }
            if raw.contains("ERROR") || raw.contains("FAIL") { return .error }
            if raw.contains("CANCEL") { return .cancelled }
            if raw.contains("IDLE") || raw.contains("DONE") || raw.contains("COMPLETED") { return .done }
            return nil
        }()

        if let sumIdx = self.summaries.firstIndex(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        }) {
            let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cid].map { $0 > Date() } ?? false)
            var summaryDidMutate = false
            let nextStepCount = max(
                self.summaries[sumIdx].stepCount,
                max(update.totalLength ?? 0, CascadeStep.coveredStepExtent(in: currentSteps))
            )
            if nextStepCount != self.summaries[sumIdx].stepCount {
                self.summaries[sumIdx].stepCount = nextStepCount
                self.summaries[sumIdx].currentStepIndex = max(1, nextStepCount)
                self.summaries[sumIdx].totalSteps = max(self.summaries[sumIdx].totalSteps, nextStepCount)
                summaryDidMutate = true
            }
            if self.summaries[sumIdx].needsTitleHydration,
               let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: currentSteps) {
                self.summaries[sumIdx].title = derivedTitle
                self.summaries[sumIdx].hasResolvedTitle = true
                self.hydratingCascadeIds.remove(cid)
                self.settledEmptyTitleCascadeIds.remove(cid)
                summaryDidMutate = true
            }

            let existingStatus = self.summaries[sumIdx].status
            let effectiveCurrentStatus: CortexStepStatus =
                (existingStatus == .cancelled && (parsedRunStatus == .done || parsedRunStatus == .unspecified))
                ? .cancelled
                : (parsedRunStatus ?? existingStatus)
            let reconciled = Self.reconcileSummaryStreamingStatus(
                currentStatus: effectiveCurrentStatus,
                remoteSteps: currentSteps,
                withinOptimisticSendWindow: withinOptimistic,
                explicitServerRunStatus: parsedRunStatus,
                ignoringOptimisticStepIndices: self.unconfirmedOptimisticStepIndices(for: cid)
            )
            let effectiveNextStatus: CortexStepStatus = {
                if !activeExtraWaitings.isEmpty,
                   reconciled.status != .error,
                   reconciled.status != .cancelled,
                   reconciled.status != .blocked {
                    return .waiting
                }
                return reconciled.status
            }()
            if self.summaries[sumIdx].status != effectiveNextStatus {
                self.summaries[sumIdx].status = effectiveNextStatus
                summaryDidMutate = true
            }
            let activeMainWaitings: [CascadeStep] = (reconciled.status == .error || reconciled.status == .cancelled)
                ? []
                : CascadeStep.activeMainWaitingSteps(in: currentSteps, ignoringStepIndices: ignoredOptimistic)
            var mergedWaitingOrder: [String] = []
            var mergedWaitingByKey: [String: CascadeStep] = [:]
            for ws in activeMainWaitings + activeExtraWaitings where ws.isWaitingForUser {
                let key = ws.waitingInteractionKey
                if mergedWaitingByKey[key] == nil {
                    mergedWaitingOrder.append(key)
                }
                mergedWaitingByKey[key] = ws
            }
            let combinedActiveWaitings = mergedWaitingOrder.compactMap { mergedWaitingByKey[$0] }
            if !combinedActiveWaitings.isEmpty {
                let preview = combinedActiveWaitings.last.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) }
                if let preview, self.summaries[sumIdx].pendingInteractionTitle != preview {
                    self.summaries[sumIdx].pendingInteractionTitle = preview
                    summaryDidMutate = true
                }
                if self.summaries[sumIdx].pendingWaitingSteps != combinedActiveWaitings {
                    self.summaries[sumIdx].pendingWaitingSteps = combinedActiveWaitings
                    self.summaries[sumIdx].blockedSubagentCount = combinedActiveWaitings.filter(\.isSubagentWaitingStep).count
                    summaryDidMutate = true
                }
            } else if !self.summaries[sumIdx].pendingWaitingSteps.isEmpty {
                let retainedSummaryWaitings: [CascadeStep] = (update.hasWaitingStepsUpdate || prunedStaleExtraWaitings)
                    ? []
                    : self.summaries[sumIdx].pendingWaitingSteps.filter { ws in
                        ws.isWaitingForUser
                            && !CascadeStep.isResolvedOrSupersededMainWaitingStep(
                                ws,
                                in: currentSteps,
                                ignoringStepIndices: ignoredOptimistic
                            )
                    }
                if retainedSummaryWaitings != self.summaries[sumIdx].pendingWaitingSteps {
                    self.summaries[sumIdx].pendingWaitingSteps = retainedSummaryWaitings
                    self.summaries[sumIdx].blockedSubagentCount = retainedSummaryWaitings.filter(\.isSubagentWaitingStep).count
                    if retainedSummaryWaitings.isEmpty && self.summaries[sumIdx].status != .waiting && self.summaries[sumIdx].status != .blocked {
                        self.summaries[sumIdx].pendingInteractionTitle = nil
                    }
                    summaryDidMutate = true
                }
            }
            if !reconciled.stillActive {
                self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
            }
            let nextSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: self.summaries[sumIdx].status,
                stepCount: self.summaries[sumIdx].stepCount,
                isUnread: self.summaries[sumIdx].isUnread
            )
            if self.summaries[sumIdx].statusSubtitle != nextSubtitle {
                self.summaries[sumIdx].statusSubtitle = nextSubtitle
                summaryDidMutate = true
            }
            if update.isSnapshotComplete && !isAwaitingUserTurn(for: cid) {
                self.syncedStepsMarkerByCascadeId[cid] = (
                    stepCount: self.summaries[sumIdx].stepCount,
                    updatedAt: self.summaries[sumIdx].updatedAt
                )
                self.stepCacheValidatedAtByCascadeId[cid] = Date()
                if !reconciled.stillActive && cid == self.activeCascadeId {
                    self.recordChatOpenStage("remoteConfirmedCaughtUp", for: cid)
                }
            }
            let belongsToActiveHost = !self.summaries[sumIdx].isCloud && (
                self.summaries[sumIdx].originInstanceUuid == nil
                    || self.summaries[sumIdx].originInstanceUuid?.isEmpty == true
                    || self.summaries[sumIdx].originInstanceUuid == self.activeHost.instanceId
            )
            if belongsToActiveHost {
                self.connectionLifecyclePhase = reconciled.stillActive ? .onlineStreaming : .onlineIdle
            }
            if summaryDidMutate {
                self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
            }
            if !reconciled.stillActive && cid == self.activeCascadeId {
                self.flushNextQueuedMessageIfIdle()
            }
        } else if !currentSteps.isEmpty || parsedRunStatus != nil {
            let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cid].map { $0 > Date() } ?? false)
            let reconciled = Self.reconcileSummaryStreamingStatus(
                currentStatus: parsedRunStatus ?? .done,
                remoteSteps: currentSteps,
                withinOptimisticSendWindow: withinOptimistic,
                explicitServerRunStatus: parsedRunStatus,
                ignoringOptimisticStepIndices: self.unconfirmedOptimisticStepIndices(for: cid)
            )
            let synthCloud = self.resolveEffectiveCloudRuntime(for: cid)
            let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: currentSteps)
            let stepCount = max(update.totalLength ?? 0, CascadeStep.coveredStepExtent(in: currentSteps))
            let fallbackProj = self.selectedProject
            let synthBranch: String = {
                if let fallbackProj {
                    if fallbackProj.isNoProject { return "" }
                    if let selected = self.homeBranchSelectionByProjectId[fallbackProj.id]?.branchName.trimmingCharacters(in: .whitespacesAndNewlines),
                       !selected.isEmpty,
                       selected != ProjectWorkspace.newWorktreeOptionKey {
                        return selected
                    }
                    if fallbackProj.runtime != .cloud,
                       let live = self.cachedRepoBranches(forRepoUri: fallbackProj.workspaceUri, instanceUuid: fallbackProj.originInstanceUuid)?.currentBranchName?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !live.isEmpty {
                        return live
                    }
                    return fallbackProj.activeBranch.trimmingCharacters(in: .whitespacesAndNewlines)
                }
                return ""
            }()
            let synth = CascadeSummary(
                cascadeId: cid,
                title: derivedTitle ?? CascadeSummaryTitleResolver.placeholderTitle,
                projectSlug: fallbackProj?.id ?? AntigravityCloudDetector.noProjectDisplayName,
                workspaceUri: fallbackProj?.workspaceUri ?? self.selectedWorkspaceUri,
                branchName: synthBranch,
                status: reconciled.status,
                stepCount: stepCount,
                currentStepIndex: max(1, stepCount),
                totalSteps: max(1, stepCount),
                updatedAt: currentSteps.last(where: { $0.createdAt.timeIntervalSince1970 > 1.0 })?.createdAt ?? Date(timeIntervalSince1970: 0),
                statusSubtitle: AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: reconciled.status,
                    stepCount: stepCount,
                    isUnread: false
                ),
                isCloud: synthCloud,
                cloudProjectId: synthCloud ? fallbackProj?.cloudProjectId : nil,
                originInstanceUuid: synthCloud ? nil : self.activeHost.instanceId,
                originHostName: synthCloud ? "Antigravity" : self.activeHost.hostname,
                hasResolvedTitle: derivedTitle != nil
            )
            self.summaries.insert(synth, at: 0)
            self.scheduleDebouncedHostProjectionPersist(for: synth)
        }
        if let oldestNow = currentSteps.first?.stepIndex {
            self.clearStaleEarlierHistoryFailureIfAdvanced(
                for: cid,
                currentOldestStepIndex: oldestNow
            )
        }
        if cid == self.activeCascadeId,
           StepWindowMetrics.needsProcessOnlyInitialBackfill(currentSteps) {
            self.scheduleInitialWindowBackfillIfNeeded(
                cascadeId: cid,
                loadedSteps: currentSteps,
                summary: self.routingSummary(for: cid)
            )
        }
    }

    internal func markStepsPersistedToDisk(_ steps: [CascadeStep], for cascadeId: String, at date: Date = Date()) {
        guard !cascadeId.isEmpty else { return }
        lastStepsPersistedAtByCascadeId[cascadeId] = date
        lastPersistedStepCountByCascadeId[cascadeId] = steps.count
    }

    internal func flushPendingStepsPersistence(for cascadeId: String? = nil) {
        if cascadeId == nil {
            flushPendingComposerDraftPersistence()
        }
        guard !isVerificationMode else { return }
        var targets = Set<String>()
        if let cascadeId, !cascadeId.isEmpty {
            if let pendingTask = liveStepPersistDebounceTasks.removeValue(forKey: cascadeId) {
                pendingTask.cancel()
                targets.insert(cascadeId)
            } else if let steps = stepsByCascadeId[cascadeId], !steps.isEmpty,
                      !cascadeId.hasPrefix("cas-") || Self.esddFixtureCascadeIds.contains(cascadeId) {
                let lastCount = lastPersistedStepCountByCascadeId[cascadeId]
                if lastCount == nil || lastCount != steps.count {
                    targets.insert(cascadeId)
                }
            }
        } else {
            for (cid, task) in liveStepPersistDebounceTasks {
                task.cancel()
                targets.insert(cid)
            }
            liveStepPersistDebounceTasks.removeAll()
            if !activeCascadeId.isEmpty,
               !activeCascadeId.hasPrefix("cas-") || Self.esddFixtureCascadeIds.contains(activeCascadeId),
               let active = stepsByCascadeId[activeCascadeId], !active.isEmpty {
                targets.insert(activeCascadeId)
            }
        }
        guard !targets.isEmpty else { return }
        let now = Date()
        for cid in targets {
            guard let steps = stepsByCascadeId[cid], !steps.isEmpty else { continue }
            markStepsPersistedToDisk(steps, for: cid, at: now)
            enqueueSerializedStepsPersist(steps, for: cid)
        }
    }

    /// Serializes live step disk writes per `cascadeId` with a monotonic generation + content revision
    /// counter so a slower `.utility` frame or older history page can never overtake and overwrite
    /// a newer snapshot in `LocalProjectionStore`.
    internal func enqueueSerializedStepsPersist(
        _ steps: [CascadeStep],
        for cascadeId: String,
        contentRevision: UInt64? = nil,
        allowAuthoritativeShrink: Bool = false
    ) {
        guard !cascadeId.isEmpty, !steps.isEmpty else { return }
        let generation = (liveStepPersistGenerationByCascadeId[cascadeId] ?? 0) &+ 1
        liveStepPersistGenerationByCascadeId[cascadeId] = generation
        let resolvedRevision = contentRevision ?? (stepContentRevisionByCascadeId[cascadeId] ?? generation)
        let previousTask = liveStepPersistInFlightTasks[cascadeId]
        previousTask?.cancel()
        let storeRef = projectionStore
        let writeSemantics = lastWriteSemanticsByCascadeId[cascadeId] ?? "PERSIST"
        let readSource = lastReadSourceByCascadeId[cascadeId]
        let task = Task.detached(priority: .utility) { [weak self] in
            await previousTask?.value
            guard !Task.isCancelled else { return }
            let isLatest = await MainActor.run { [weak self] in
                self?.liveStepPersistGenerationByCascadeId[cascadeId] == generation
            }
            guard isLatest, !Task.isCancelled else { return }
            let canonical = CascadeStep.canonicalizeSteps(steps)
            guard (canonical.first?.stepIndex ?? 0) == 0 || CascadeStep.isHydratedTailSlice(in: canonical) else { return }
            await storeRef.saveProjectedSteps(
                canonical,
                for: cascadeId,
                contentRevision: resolvedRevision,
                allowAuthoritativeShrink: allowAuthoritativeShrink
            )
            await MainActor.run { [weak self] in
                guard let self else { return }
                self.recordConsistencyCheckpoint(
                    cascadeId: cascadeId,
                    layer: .persistenceRev,
                    writeSemantics: writeSemantics,
                    readSource: readSource,
                    coveredIntervals: CascadeStep.coveredStepIntervals(in: canonical),
                    missingGaps: [],
                    reason: "persisted_rev:\(resolvedRevision)"
                )
                guard self.liveStepPersistGenerationByCascadeId[cascadeId] == generation else { return }
                self.liveStepPersistInFlightTasks.removeValue(forKey: cascadeId)
            }
        }
        liveStepPersistInFlightTasks[cascadeId] = task
    }

    internal func waitForPendingStepsPersistenceForTesting(for cascadeId: String? = nil) async {
        if let cascadeId {
            while let task = liveStepPersistInFlightTasks[cascadeId] {
                await task.value
            }
            return
        }
        while !liveStepPersistInFlightTasks.isEmpty {
            let tasks = Array(liveStepPersistInFlightTasks.values)
            for task in tasks {
                await task.value
            }
        }
    }

    private func scheduleDebouncedStepsPersist(_ steps: [CascadeStep], for cascadeId: String, immediate: Bool) {
        guard !isVerificationMode, !steps.isEmpty else { return }
        // Persist full 0..N histories AND healthy server-hydrated tail slices (`isHydratedTailSlice`)
        // so long tail-opened conversations paint instantly on cold launch; reject incomplete optimistic-only stubs.
        guard (steps.first?.stepIndex ?? 0) == 0 || CascadeStep.isHydratedTailSlice(in: steps) else { return }
        liveStepPersistDebounceTasks[cascadeId]?.cancel()
        let now = Date()
        let prevCount = lastPersistedStepCountByCascadeId[cascadeId]
        let prevTime = lastStepsPersistedAtByCascadeId[cascadeId]
        // Persist immediately on completion, first write for this conversation, step-count increase,
        // or periodic 2s checkpoint so continuous streaming frames never starve disk persistence.
        let shouldFlushNow = immediate
            || prevCount == nil
            || prevCount != steps.count
            || (prevTime.map { now.timeIntervalSince($0) >= 2.0 } ?? true)
        if shouldFlushNow {
            markStepsPersistedToDisk(steps, for: cascadeId, at: now)
            liveStepPersistDebounceTasks.removeValue(forKey: cascadeId)
            enqueueSerializedStepsPersist(steps, for: cascadeId)
            return
        }
        liveStepPersistDebounceTasks[cascadeId] = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run { [weak self] in
                guard let self, !Task.isCancelled else { return }
                self.markStepsPersistedToDisk(steps, for: cascadeId)
                _ = self.liveStepPersistDebounceTasks.removeValue(forKey: cascadeId)
                self.enqueueSerializedStepsPersist(steps, for: cascadeId)
            }
        }
    }

    internal func scheduleDeferredKmpSummaryFlushIfNeeded() {
        guard !isUiBusyForPreload,
              (!deferredKmpSummaryUpdatesById.isEmpty || !deferredKmpLiveChatUpdates.isEmpty) else { return }
        let generation = summaryStreamGeneration
        if !deferredKmpSummaryUpdatesById.isEmpty && deferredKmpSummaryGeneration != generation {
            deferredKmpSummaryUpdatesById.removeAll()
        }
        deferredKmpLiveChatUpdates.removeAll { $0.generation != generation }
        guard !deferredKmpSummaryUpdatesById.isEmpty || !deferredKmpLiveChatUpdates.isEmpty else { return }
        guard deferredKmpSummaryFlushTask == nil else { return }
        let remainingDelayNs: UInt64 = {
            let remainingSec = scrollSummaryCooldownUntil.timeIntervalSinceNow
            if remainingSec > 0.005 {
                return UInt64(remainingSec * 1_000_000_000.0)
            }
            return 0
        }()
        deferredKmpSummaryFlushTask = Task { @MainActor [weak self] in
            if remainingDelayNs > 0 {
                try? await Task.sleep(nanoseconds: remainingDelayNs)
            }
            guard let self else { return }
            self.deferredKmpSummaryFlushTask = nil
            guard !Task.isCancelled, !self.isUiBusyForPreload, self.summaryStreamGeneration == generation else {
                return
            }
            self.scrollSummaryCooldownUntil = .distantPast
            if !self.deferredKmpLiveChatUpdates.isEmpty {
                self.flushDeferredKmpLiveChatUpdatesSynchronously(expectedGeneration: generation)
            }
            if !self.deferredKmpSummaryUpdatesById.isEmpty && self.deferredKmpSummaryGeneration == generation {
                let pendingBatch = Array(self.deferredKmpSummaryUpdatesById.values)
                self.deferredKmpSummaryUpdatesById.removeAll()
                await self.applyKmpSummaryUpdatesBatch(pendingBatch, generation: generation)
            }
        }
    }

    internal func startKmpSummarySubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        startKmpConnectionStateSubscriptionIfNeeded()
        startKmpLiveChatSubscriptionIfNeeded()
        kmpSummaryStreamTask?.cancel()
        kmpWorkspaceStreamTask?.cancel()
        deferredKmpSummaryFlushTask?.cancel()
        deferredKmpSummaryFlushTask = nil
        deferredKmpSummaryUpdatesById.removeAll()
        scrollSummaryCooldownUntil = .distantPast
        let generation = summaryStreamGeneration
        let workspaceStream = engine.workspaceUpdatesStream()
        kmpWorkspaceStreamTask = Task { [weak self] in
            for await updatedWorkspaces in workspaceStream {
                guard let self, !Task.isCancelled, self.summaryStreamGeneration == generation else { break }
                guard !updatedWorkspaces.isEmpty else { continue }
                self.applyKmpWorkspaceUpdates(updatedWorkspaces, generation: generation)
            }
        }
        let stream = engine.summaryUpdatesStream()
        kmpSummaryStreamTask = Task { [weak self] in
            for await updatedSummaries in stream {
                guard let self, !Task.isCancelled, self.summaryStreamGeneration == generation else { break }
                guard !updatedSummaries.isEmpty else { continue }
                self.hasReceivedLocalStreamEvent = true
                self.lastBackendActivityAt = Date()
                // Defer 400+-item `@MainActor` summary merges while the user is actively
                // scrolling or within the post-scroll settle cooldown; the latest coalesced
                // batch flushes once scrolling genuinely settles.
                if self.shouldDeferKmpSummaryMergeForScroll {
                    if self.deferredKmpSummaryGeneration != generation {
                        self.deferredKmpSummaryUpdatesById.removeAll()
                        self.deferredKmpSummaryGeneration = generation
                    }
                    for summary in updatedSummaries {
                        self.deferredKmpSummaryUpdatesById[summary.cascadeId] = summary
                    }
                    if !self.isUiBusyForPreload {
                        self.scheduleDeferredKmpSummaryFlushIfNeeded()
                    }
                    continue
                }
                let batchToApply: [CascadeSummary]
                if !self.deferredKmpSummaryUpdatesById.isEmpty && self.deferredKmpSummaryGeneration == generation {
                    var combined = self.deferredKmpSummaryUpdatesById
                    self.deferredKmpSummaryUpdatesById.removeAll()
                    for summary in updatedSummaries {
                        combined[summary.cascadeId] = summary
                    }
                    batchToApply = Array(combined.values)
                } else {
                    self.deferredKmpSummaryUpdatesById.removeAll()
                    batchToApply = updatedSummaries
                }
                await self.applyKmpSummaryUpdatesBatch(batchToApply, generation: generation)
            }
        }
    }

    internal func applyKmpSummaryUpdatesBatch(
        _ updatedSummaries: [CascadeSummary],
        generation: UInt64
    ) async {
        guard !Task.isCancelled, self.summaryStreamGeneration == generation, !updatedSummaries.isEmpty else { return }
        self.hasReceivedLocalStreamEvent = true
        let now = Date()
        self.lastBackendActivityAt = now
        var byId = Dictionary(
                    self.summaries.map { ($0.cascadeId, $0) },
                    uniquingKeysWith: { lhs, rhs in rhs.updatedAt >= lhs.updatedAt ? rhs : lhs }
                )
                var bareIdToKey: [String: String] = Dictionary(minimumCapacity: byId.count)
                for key in byId.keys {
                    let bare = AntigravityCloudDetector.bareCascadeIdentifier(key)
                    if !bare.isEmpty, bareIdToKey[bare] == nil {
                        bareIdToKey[bare] = key
                    }
                }
                let hadPriorSummaries = !byId.isEmpty
                var pendingNotificationTransitions: [(previous: CascadeSummary?, updated: CascadeSummary)] = []
                var newlyUnreadCascadeIds: [String] = []
                var foregroundViewedToSync: [CascadeSummary] = []
                var shouldSyncActiveChat = false

                for incoming in updatedSummaries {
                    let cid = incoming.cascadeId
                    let bareCid = AntigravityCloudDetector.bareCascadeIdentifier(cid)
                    let matchedKey: String? = byId[cid] != nil
                        ? cid
                        : (bareCid.isEmpty ? nil : bareIdToKey[bareCid])
                    if let matchedKey, let existing = byId[matchedKey] {
                        let preferredCid = AntigravityCloudDetector.preferCanonicalCascadeId(
                            existingId: matchedKey,
                            incomingId: cid
                        )
                        if matchedKey != preferredCid {
                            byId.removeValue(forKey: matchedKey)
                            if !bareCid.isEmpty {
                                bareIdToKey[bareCid] = preferredCid
                            }
                        }
                        let rawIncomingStatus = incoming.status
                        var merged = incoming
                        merged.cascadeId = preferredCid
                        merged.keepTime(of: existing)
                        if existing.hasResolvedTitle && !merged.hasResolvedTitle {
                            merged.title = existing.title
                            merged.hasResolvedTitle = true
                        } else if merged.hasResolvedTitle {
                            self.hydratingCascadeIds.remove(preferredCid)
                            self.settledEmptyTitleCascadeIds.remove(preferredCid)
                        }
                        if existing.isCloud && !merged.isCloud {
                            merged.isCloud = true
                            merged.originHostName = "Antigravity"
                        }
                        merged.isPinned = self.resolveMergedPinState(
                            cascadeId: preferredCid,
                            existingPinned: existing.isPinned,
                            incoming: incoming,
                            now: now
                        )
                        merged.isArchived = self.resolveMergedArchiveState(
                            cascadeId: preferredCid,
                            existingArchived: existing.isArchived,
                            incoming: incoming,
                            now: now
                        )
                        merged.permissionPreset = self.resolveMergedPermissionPreset(
                            existingPreset: existing.permissionPreset,
                            incoming: incoming
                        )
                        merged.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || incoming.hasAuthoritativeAnnotations
                        merged.stepCount = max(existing.stepCount, incoming.stepCount)
                        merged.currentStepIndex = max(1, merged.stepCount)
                        merged.totalSteps = max(1, merged.stepCount)
                        merged.cloudProjectId = incoming.cloudProjectId ?? existing.cloudProjectId
                        merged.localProjectId = merged.isCloud ? nil : (incoming.localProjectId ?? existing.localProjectId)
                        if merged.branchName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                           !existing.branchName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                           !AntigravityCloudDetector.isNoProjectSlug(merged.projectSlug) {
                            merged.branchName = existing.branchName
                        }
                        self.preserveStableLocalProjectIfUnindexed(merged: &merged, existing: existing)

                        // Prevent a different peer window's stale IDLE snapshot from clobbering an active run at equal/lower stepCount,
                        // and prevent a partial summary delta that omits `status` from clobbering an active status into `.unspecified`.
                        let incomingOriginTrimmed = incoming.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
                        let existingOriginTrimmed = existing.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
                        let normalizedIncomingOrigin = (incomingOriginTrimmed?.isEmpty == false) ? incomingOriginTrimmed : nil
                        let normalizedExistingOrigin = (existingOriginTrimmed?.isEmpty == false) ? existingOriginTrimmed : nil
                        let sameOrigin = (normalizedIncomingOrigin == nil)
                            || (normalizedExistingOrigin == nil)
                            || (normalizedIncomingOrigin == normalizedExistingOrigin)
                        let existingIsActive = existing.status == .inProgress
                            || existing.status == .pending
                            || existing.status == .waiting
                            || existing.status == .blocked
                            || existing.isEffectivelyRunning
                        let isStalePeerIdle = !sameOrigin
                            && incoming.stepCount <= existing.stepCount
                            && existingIsActive
                            && !incoming.isEffectivelyRunning
                            && (merged.status == .unspecified || merged.status == .done)
                        let isOmittedStatusDelta = !incoming.hasExplicitStatus && existing.status != .unspecified
                        if isStalePeerIdle {
                            merged.status = existing.status
                            merged.originInstanceUuid = existing.originInstanceUuid
                            merged.originHostName = existing.originHostName
                        } else if isOmittedStatusDelta {
                            merged.status = existing.status
                        }
                        merged.hasExplicitStatus = existing.hasExplicitStatus || incoming.hasExplicitStatus

                        let stepCountAdvanced = merged.stepCount > existing.stepCount
                        let timestampAdvanced = incoming.isLater(than: existing)
                        self.applyApprovalPreservingSummaryMerge(
                            existing: existing,
                            merged: &merged,
                            incoming: incoming,
                            stepCountAdvanced: stepCountAdvanced,
                            timestampAdvanced: timestampAdvanced,
                            fromAuthoritativeKmp: true
                        )
                        self.applyActivityStatePreservingMerge(
                            existing: existing,
                            merged: &merged,
                            incoming: incoming,
                            preserveStalePeerIdle: isStalePeerIdle
                        )

                        if let optimisticExpiry = self.optimisticActiveUntilByCascadeId[preferredCid]
                            ?? self.optimisticActiveUntilByCascadeId[matchedKey],
                           optimisticExpiry > now,
                           merged.status != .waiting && merged.status != .blocked && merged.status != .error && merged.status != .cancelled {
                            merged.status = .inProgress
                        }

                        let activeGuard = self.resolveActiveConfirmedReadGuard(
                            cascadeId: preferredCid,
                            incoming: incoming,
                            now: now
                        )
                        let rawLatestViewed: Date? = incoming.hasAuthoritativeAnnotations
                            ? incoming.lastUserViewTime
                            : [existing.lastUserViewTime, incoming.lastUserViewTime].compactMap { $0 }.max()
                        let latestViewed: Date? = activeGuard.map { guardRec in
                            max(rawLatestViewed ?? .distantPast, guardRec.confirmedViewedAt)
                        } ?? rawLatestViewed
                        merged.lastUserViewTime = latestViewed

                        let isActivelyRunningOrWaiting = merged.status == .inProgress
                            || merged.status == .pending
                            || merged.status == .waiting
                            || merged.status == .blocked
                        let wasActivelyRunningOrWaiting = existing.status == .inProgress
                            || existing.status == .pending
                            || existing.status == .waiting
                            || existing.status == .blocked
                        let isTerminalFailureStatus = !isOmittedStatusDelta && (rawIncomingStatus == .error || rawIncomingStatus == .cancelled)
                        let rawLeftActiveRun = !isStalePeerIdle
                            && !isOmittedStatusDelta
                            && wasActivelyRunningOrWaiting
                            && rawIncomingStatus != .inProgress
                            && rawIncomingStatus != .pending
                        let meaningfulStatusChanged = (merged.status != existing.status
                            && (isActivelyRunningOrWaiting || wasActivelyRunningOrWaiting || isTerminalFailureStatus))
                            || isTerminalFailureStatus
                            || rawLeftActiveRun
                        let hasNewActivity = stepCountAdvanced || timestampAdvanced
                        let settledFromRunning = existing.isEffectivelyRunning
                            && !merged.isEffectivelyRunning
                            && merged.status != .cancelled
                        let isViewingThisChat = self.activeCascadeId == preferredCid
                            || AntigravityCloudDetector.matchesCascadeIdentifier(preferredCid, self.activeCascadeId)
                        let isForegroundViewingThisChat = isViewingThisChat
                            && self.activeRoute == .cascadeChat(self.activeCascadeId)

                        if isForegroundViewingThisChat && !merged.isEffectivelyRunning && merged.status != .waiting && merged.status != .blocked {
                            merged.isUnread = false
                            if hasNewActivity || incoming.isUnread || existing.isEffectivelyRunning || self.isServerViewBehind(incoming) {
                                let viewedStamp = max(now, merged.updatedAt)
                                self.locallyViewedAtByCascadeId[preferredCid] = viewedStamp
                                foregroundViewedToSync.append(merged)
                            }
                        } else if merged.isArchived {
                            merged.isUnread = false
                        } else if merged.isEffectivelyRunning {
                            merged.isUnread = false
                        } else if merged.status == .waiting || merged.status == .blocked {
                            merged.isUnread = true
                        } else if incoming.hasAuthoritativeAnnotations {
                            if incoming.isUnread {
                                merged.isUnread = true
                                self.locallyViewedAtByCascadeId.removeValue(forKey: preferredCid)
                                self.locallyViewedAtByCascadeId.removeValue(forKey: matchedKey)
                            } else if hasNewActivity || settledFromRunning {
                                let nextUnread = self.resolveUnreadForNewSummaryActivity(
                                    existing: existing,
                                    merged: merged,
                                    incoming: incoming,
                                    stepCountAdvanced: stepCountAdvanced
                                )
                                merged.isUnread = nextUnread
                                if nextUnread {
                                    self.locallyViewedAtByCascadeId.removeValue(forKey: preferredCid)
                                    self.locallyViewedAtByCascadeId.removeValue(forKey: matchedKey)
                                }
                            } else {
                                merged.isUnread = false
                            }
                        } else if hasNewActivity || settledFromRunning {
                            let nextUnread = self.resolveUnreadForNewSummaryActivity(
                                existing: existing,
                                merged: merged,
                                incoming: incoming,
                                stepCountAdvanced: stepCountAdvanced
                            )
                            merged.isUnread = nextUnread
                            if nextUnread {
                                self.locallyViewedAtByCascadeId.removeValue(forKey: preferredCid)
                                self.locallyViewedAtByCascadeId.removeValue(forKey: matchedKey)
                            }
                        } else if let localViewed = self.locallyViewedAtByCascadeId[preferredCid] ?? self.locallyViewedAtByCascadeId[matchedKey], merged.updatedAt <= localViewed {
                            merged.isUnread = false
                        } else if let latestViewed, merged.hasKnownTime, merged.updatedAt <= latestViewed {
                            merged.isUnread = false
                        } else {
                            merged.isUnread = incoming.isUnread
                        }

                        if !incoming.hasAuthoritativeAnnotations,
                           let localViewed = self.locallyViewedAtByCascadeId[preferredCid] ?? self.locallyViewedAtByCascadeId[matchedKey],
                           merged.updatedAt <= localViewed {
                            merged.isUnread = false
                        }
                        merged.isUnread = self.resolveMergedUnreadState(
                            cascadeId: preferredCid,
                            fallbackUnread: merged.isUnread,
                            incoming: incoming,
                            now: now,
                            activeGuard: activeGuard
                        )
                        merged.isMarkedAsUnread = !merged.isUnread
                            ? false
                            : (incoming.hasAuthoritativeAnnotations ? incoming.isMarkedAsUnread : (existing.isMarkedAsUnread || incoming.isMarkedAsUnread))

                        merged = self.approvalSyncCoordinator.projectSummaryWithTrackedApprovals(
                            merged,
                            hostId: merged.originInstanceUuid ?? (merged.isCloud ? "cloud" : self.activeHost.instanceId)
                        )
                        if merged.status == .waiting || merged.status == .blocked {
                            merged.pendingInteractionTitle = merged.pendingInteractionTitle
                                ?? incoming.pendingInteractionTitle
                                ?? existing.pendingInteractionTitle
                        } else {
                            merged.pendingInteractionTitle = nil
                        }
                        merged.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                            status: merged.status,
                            stepCount: merged.stepCount,
                            isUnread: merged.isUnread,
                            isBackgroundWorking: merged.isBackgroundWorking,
                            backgroundTaskCount: merged.backgroundTaskCount,
                            hasRunningSubagents: merged.hasRunningSubagents
                        )
                        byId[preferredCid] = merged
                        if existing.status != merged.status {
                            pendingNotificationTransitions.append((previous: existing, updated: merged))
                        }

                        let existingLoadedSteps = self.stepsByCascadeId[preferredCid] ?? self.stepsByCascadeId[matchedKey] ?? []
                        let existingLoadedExtent = CascadeStep.coveredStepExtent(in: existingLoadedSteps)
                        let hasUnfetchedSteps = merged.stepCount > existingLoadedExtent
                        let isShowingFailedEmptyLoad = existingLoadedSteps.isEmpty
                            && self.stepLoadErrorText != nil
                            && self.lastFailedSendByCascadeId[preferredCid] == nil
                        let isEffectivelyActiveOrWaiting = isActivelyRunningOrWaiting || merged.isEffectivelyRunning
                        let needsTimestampRead = timestampAdvanced && isActivelyRunningOrWaiting
                            && !self.hasFreshRunningTail(preferredCid, summary: merged)
                        let activeChatSummaryProgressed = stepCountAdvanced || meaningfulStatusChanged || needsTimestampRead
                        if isViewingThisChat && (isShowingFailedEmptyLoad ? activeChatSummaryProgressed : (hasUnfetchedSteps || meaningfulStatusChanged || needsTimestampRead)) {
                            shouldSyncActiveChat = true
                        } else if !isViewingThisChat && !merged.isCloud && ((isActivelyRunningOrWaiting && (stepCountAdvanced || hasUnfetchedSteps)) || (isEffectivelyActiveOrWaiting && stepCountAdvanced)) {
                            self.scheduleBoundedRunningApprovalCatchUp(
                                reason: .runningStepDelta,
                                targetHostId: merged.originInstanceUuid
                            )
                        } else if !merged.isArchived
                            && (!isViewingThisChat || self.activeRoute != .cascadeChat(self.activeCascadeId))
                            && merged.isUnread
                            && (!existing.isUnread || hasNewActivity)
                            && (existingLoadedSteps.isEmpty || hasUnfetchedSteps || !existing.isUnread) {
                            newlyUnreadCascadeIds.append(preferredCid)
                        }
                    } else {
                        var fresh = incoming
                        let freshGuard = self.resolveActiveConfirmedReadGuard(
                            cascadeId: cid,
                            incoming: incoming,
                            now: now
                        )
                        if let freshGuard {
                            fresh.lastUserViewTime = max(fresh.lastUserViewTime ?? .distantPast, freshGuard.confirmedViewedAt)
                        }
                        let isFreshForegroundViewing = (self.activeCascadeId == cid
                            || AntigravityCloudDetector.matchesCascadeIdentifier(cid, self.activeCascadeId))
                            && self.activeRoute == .cascadeChat(self.activeCascadeId)
                        if isFreshForegroundViewing && !fresh.isEffectivelyRunning && fresh.status != .waiting && fresh.status != .blocked {
                            fresh.isUnread = false
                            if incoming.isUnread || self.isServerViewBehind(incoming) {
                                foregroundViewedToSync.append(fresh)
                            }
                        } else {
                            if !fresh.hasAuthoritativeAnnotations,
                               let localViewed = self.locallyViewedAtByCascadeId[cid],
                               fresh.updatedAt <= localViewed {
                                fresh.isUnread = false
                            } else if fresh.hasAuthoritativeAnnotations && fresh.isUnread {
                                self.locallyViewedAtByCascadeId.removeValue(forKey: cid)
                            }
                            fresh.isUnread = self.resolveMergedUnreadState(
                                cascadeId: cid,
                                fallbackUnread: fresh.isUnread,
                                incoming: incoming,
                                now: now,
                                activeGuard: freshGuard
                            )
                        }
                        if !fresh.isUnread {
                            fresh.isMarkedAsUnread = false
                        }
                        if fresh.isUnread != incoming.isUnread {
                            fresh.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                                status: fresh.status,
                                stepCount: fresh.stepCount,
                                isUnread: fresh.isUnread,
                                isBackgroundWorking: fresh.isBackgroundWorking,
                                backgroundTaskCount: fresh.backgroundTaskCount,
                                hasRunningSubagents: fresh.hasRunningSubagents
                            )
                        }
                        byId[cid] = fresh
                        if !bareCid.isEmpty {
                            bareIdToKey[bareCid] = cid
                        }
                        if hadPriorSummaries && (fresh.status == .waiting || fresh.status == .blocked) {
                            pendingNotificationTransitions.append((previous: nil, updated: fresh))
                        }
                        if hadPriorSummaries
                            && !fresh.isArchived
                            && fresh.isUnread
                            && cid != self.activeCascadeId
                            && !AntigravityCloudDetector.matchesCascadeIdentifier(cid, self.activeCascadeId) {
                            newlyUnreadCascadeIds.append(cid)
                        }
                        if cid == self.activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(cid, self.activeCascadeId) {
                            let loadedSteps = self.stepsByCascadeId[cid] ?? self.stepsByCascadeId[self.activeCascadeId] ?? []
                            let loadedExtent = CascadeStep.coveredStepExtent(in: loadedSteps)
                            let freshIsActive = fresh.status == .inProgress
                                || fresh.status == .pending
                                || fresh.status == .waiting
                                || fresh.status == .blocked
                            let isShowingFailedEmptyLoad = loadedSteps.isEmpty
                                && self.stepLoadErrorText != nil
                                && self.lastFailedSendByCascadeId[cid] == nil
                            if isShowingFailedEmptyLoad ? freshIsActive : (loadedSteps.isEmpty || fresh.stepCount > loadedExtent || freshIsActive) {
                                shouldSyncActiveChat = true
                            }
                        }
                    }
                }

                // Offload summary sorting, project reconciliation, and deep equality diffing off `@MainActor`
                // so periodic background summary pushes never stall active chat scrolling.
                let snapshotValues = Array(byId.values)
                let workspacesSnapshot = self.workspaces
                let projectsSnapshot = self.projects
                let summariesSnapshot = self.summaries
                let sidebarRevisionAtSnapshot = self.sidebarSnapshotRevision
                let hostNameSnapshot = self.activeHost.hostname
                let shouldOffloadReconcile = !self.isVerificationMode && snapshotValues.count > 12
                let reconciledResult: (summaries: [CascadeSummary], projects: [ProjectWorkspace], summariesChanged: Bool, projectsChanged: Bool)
                if shouldOffloadReconcile {
                    reconciledResult = await Task.detached(priority: .userInitiated) {
                        var nextSummaries = snapshotValues.sorted { lhs, rhs in
                            if lhs.updatedAt != rhs.updatedAt {
                                return lhs.updatedAt > rhs.updatedAt
                            }
                            return lhs.cascadeId < rhs.cascadeId
                        }
                        let existingCloudProjects = projectsSnapshot.filter { $0.runtime == .cloud }
                        let nextProjects = AntigravitySessionStore.reconcileLiveProjects(
                            workspaces: workspacesSnapshot,
                            summaries: &nextSummaries,
                            existingProjects: projectsSnapshot,
                            hostName: hostNameSnapshot,
                            cloudProjects: existingCloudProjects
                        )
                        return (
                            summaries: nextSummaries,
                            projects: nextProjects,
                            summariesChanged: nextSummaries != summariesSnapshot,
                            projectsChanged: nextProjects != projectsSnapshot
                        )
                    }.value
                    guard !Task.isCancelled, self.summaryStreamGeneration == generation else { return }
                    if self.shouldDeferKmpSummaryMergeForScroll {
                        if self.deferredKmpSummaryGeneration != generation {
                            self.deferredKmpSummaryUpdatesById.removeAll()
                            self.deferredKmpSummaryGeneration = generation
                        }
                        for summary in updatedSummaries where self.deferredKmpSummaryUpdatesById[summary.cascadeId] == nil {
                            self.deferredKmpSummaryUpdatesById[summary.cascadeId] = summary
                        }
                        if !self.isUiBusyForPreload {
                            self.scheduleDeferredKmpSummaryFlushIfNeeded()
                        }
                        return
                    }
                } else {
                    var nextSummaries = snapshotValues.sorted { lhs, rhs in
                        if lhs.updatedAt != rhs.updatedAt {
                            return lhs.updatedAt > rhs.updatedAt
                        }
                        return lhs.cascadeId < rhs.cascadeId
                    }
                    let existingCloudProjects = projectsSnapshot.filter { $0.runtime == .cloud }
                    let nextProjects = Self.reconcileLiveProjects(
                        workspaces: workspacesSnapshot,
                        summaries: &nextSummaries,
                        existingProjects: projectsSnapshot,
                        hostName: hostNameSnapshot,
                        cloudProjects: existingCloudProjects
                    )
                    reconciledResult = (
                        summaries: nextSummaries,
                        projects: nextProjects,
                        summariesChanged: nextSummaries != summariesSnapshot,
                        projectsChanged: nextProjects != projectsSnapshot
                    )
                }

                let concurrentSidebarMutation = self.sidebarSnapshotRevision != sidebarRevisionAtSnapshot
                if reconciledResult.projectsChanged || (concurrentSidebarMutation && self.projects != reconciledResult.projects) {
                    self.projects = reconciledResult.projects
                }
                if reconciledResult.summariesChanged || (concurrentSidebarMutation && self.summaries != reconciledResult.summaries) {
                    self.summaries = reconciledResult.summaries
                }
                if !pendingNotificationTransitions.isEmpty {
                    self.processSummaryNotificationTransitions(pendingNotificationTransitions)
                }

                if self.isLiveBackendConnected && self.activeHost.isOnline {
                    let nextPhase: ConnectionLifecyclePhase = self.isCascadeStreaming ? .onlineStreaming : .onlineIdle
                    if self.connectionLifecyclePhase != nextPhase {
                        self.connectionLifecyclePhase = nextPhase
                    }
                }
                if shouldSyncActiveChat
                    && !self.activeCascadeId.isEmpty
                    && self.activeRoute == .cascadeChat(self.activeCascadeId) {
                    self.syncStepsForCascade(
                        self.activeCascadeId,
                        pollUntilIdle: true,
                        forceRefresh: false,
                        cancelInFlight: false,
                        preserveEmptyLoadError: true
                    )
                }
                if !newlyUnreadCascadeIds.isEmpty {
                    self.scheduleConversationPreload(priorityCascadeIds: newlyUnreadCascadeIds)
                }
                for viewedSummary in foregroundViewedToSync {
                    self.syncViewedReadStateToBackend(cascadeId: viewedSummary.cascadeId, summary: viewedSummary)
                }
    }

    internal func applyKmpWorkspaceUpdates(
        _ incomingWorkspaces: [WorkspaceInfo],
        generation: UInt64
    ) {
        guard !Task.isCancelled, self.summaryStreamGeneration == generation, !incomingWorkspaces.isEmpty else { return }

        func workspaceHostKey(_ ws: WorkspaceInfo) -> String {
            if ws.isCloud { return "cloud" }
            if let uuid = ws.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !uuid.isEmpty {
                return "host:\(uuid)"
            }
            if let host = ws.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines), !host.isEmpty {
                return "host:\(host)"
            }
            let fallbackId = activeHost.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
            if !fallbackId.isEmpty && fallbackId != "unpaired" {
                return "host:\(fallbackId)"
            }
            return "host:\(activeHost.hostname)"
        }

        func normalizeUri(_ uri: String) -> String {
            uri.trimmingCharacters(in: .whitespacesAndNewlines)
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                .lowercased()
        }

        let updatedHostKeys = Set(incomingWorkspaces.map(workspaceHostKey))
        var nextWorkspaces: [WorkspaceInfo] = []
        var seenLocalIds = Set<String>()
        var seenUris = Set<String>()

        func appendDeduped(_ ws: WorkspaceInfo) {
            let hk = workspaceHostKey(ws)
            if !ws.isCloud,
               let lid = ws.localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
               !lid.isEmpty,
               !seenLocalIds.insert("\(hk)|\(lid)").inserted {
                return
            }
            let normUri = normalizeUri(ws.workspaceUri)
            if !normUri.isEmpty && !seenUris.insert("\(hk)|\(normUri)").inserted {
                return
            }
            nextWorkspaces.append(ws)
        }

        for ws in incomingWorkspaces {
            appendDeduped(ws)
        }
        // Keep untouched hosts' cached workspaces intact while replacing updated hosts cleanly.
        for existing in self.workspaces where !updatedHostKeys.contains(workspaceHostKey(existing)) {
            appendDeduped(existing)
        }

        var nextSummaries = self.summaries
        let existingCloudProjects = self.projects.filter { $0.runtime == .cloud && !$0.isNoProject }
        let nextProjects = Self.reconcileLiveProjects(
            workspaces: nextWorkspaces,
            summaries: &nextSummaries,
            existingProjects: self.projects,
            hostName: self.activeHost.hostname,
            cloudProjects: existingCloudProjects
        )

        let workspacesChanged = nextWorkspaces != self.workspaces
        let projectsChanged = nextProjects != self.projects
        let summariesChanged = nextSummaries != self.summaries
        guard workspacesChanged || projectsChanged || summariesChanged else { return }

        if workspacesChanged {
            self.workspaces = nextWorkspaces
        }
        if projectsChanged {
            self.projects = nextProjects
        }
        if summariesChanged {
            self.summaries = nextSummaries
        }
        reconcileSelectedProjectForCurrentHostScope()
        if !updatedHostKeys.isEmpty {
            let keysSnapshot = updatedHostKeys
            Task { [weak self] in
                await self?.persistHostProjections(refreshedHostKeys: keysSnapshot)
            }
        }
    }

    public var isLowPowerModeEnabled: Bool {
        if let override = lowPowerModeOverrideForTesting {
            return override
        }
        return powerStateProvider.isLowPowerModeEnabled
    }

    public init(
        hosts: [RemoteHostInstance] = [],
        activeHost: RemoteHostInstance,
        projects: [ProjectWorkspace] = [],
        workspaces: [WorkspaceInfo] = [],
        selectedWorkspaceUri: String = "",
        summaries: [CascadeSummary] = [],
        automations: [AutomationItem] = [],
        contextCandidates: [ContextCandidateItem] = [],
        questionSteps: [StructuredQuestionStepItem] = [],
        activeQuestionStepIndex: Int = 1,
        planChanges: [PlanProposedFileChange] = [],
        planComments: [PlanInlineComment] = [],
        activeCascadeId: String = "",
        stepsByCascadeId: [String: [CascadeStep]] = [:],
        activeSteps: [CascadeStep] = [],
        activeArtifacts: [ArtifactSnapshot] = [],
        activeTurnDiffs: [FilePatchDiff] = [],
        selectedDiffTurn: Int = 3,
        selectedDiffFileIndex: Int = 0,
        activeLineCommentDraft: String = "",
        selectedModelConfig: CascadeModelConfig = CascadeModelConfig.catalog[0],
        availableModels: [CascadeModelConfig] = CascadeModelConfig.catalog,
        availableAgents: [String] = CascadeModelConfig.availableAgents,
        safeAutoAcceptEnabled: Bool = true,
        projectionStore: LocalProjectionStore = LocalProjectionStore(),
        secretStore: any SecretStore = KeychainStore.shared,
        networkMonitor: any NetworkReachabilityMonitoring = NetworkPathObserver(),
        powerStateProvider: any PowerStateProviding = SystemPowerStateProvider(),
        preferencesStore: any KeyValuePreferencesStore = UserDefaultsPreferencesStore(),
        kmpEngine: (any AntigravityKmpEnginePort)? = nil,
        createInitialRPCClient: Bool = true
    ) {
        self._hosts = hosts.isEmpty ? [activeHost] : hosts
        self._activeHost = activeHost
        self.projects = projects
        self.workspaces = workspaces
        self.selectedWorkspaceUri = selectedWorkspaceUri
        self.summaries = summaries
        self.automations = automations
        self.contextCandidates = contextCandidates
        self.questionSteps = questionSteps
        self.activeQuestionStepIndex = activeQuestionStepIndex
        self.planChanges = planChanges
        self.planComments = planComments
        self.activeCascadeId = activeCascadeId
        let initialActiveSummary = Self.resolveSummary(for: activeCascadeId, in: summaries)
        self.cachedActiveSummary = initialActiveSummary
        self.nonTrackingActiveWorkspaceURI = initialActiveSummary?.workspaceUri
        var mergedSteps = stepsByCascadeId
        if !activeCascadeId.isEmpty && mergedSteps[activeCascadeId] == nil && !activeSteps.isEmpty {
            mergedSteps[activeCascadeId] = activeSteps
        }
        self.stepsByCascadeId = mergedSteps
        self.activeArtifacts = activeArtifacts
        self.activeTurnDiffs = activeTurnDiffs
        self.selectedDiffTurn = selectedDiffTurn
        self.selectedDiffFileIndex = selectedDiffFileIndex
        self.activeLineCommentDraft = activeLineCommentDraft
        self.selectedModelConfig = selectedModelConfig
        self.availableModels = availableModels
        self.availableAgents = availableAgents
        self.safeAutoAcceptEnabled = safeAutoAcceptEnabled
        self.projectionStore = projectionStore
        self.secretStore = secretStore
        self.networkMonitor = networkMonitor
        self.powerStateProvider = powerStateProvider
        self.preferencesStore = preferencesStore
        self.kmpEngine = kmpEngine
        if createInitialRPCClient {
            self.rpcClient = AntigravityRPCClient(
                host: activeHost,
                csrfToken: "csrf-antigravity-ios-session-token"
            )
        } else {
            self.rpcClient = nil
        }
        self.harvestEmbedResources(from: activeArtifacts)
        for (_, stepList) in mergedSteps {
            self.harvestEmbedResources(from: stepList)
        }
        self.recordKnownCloudIds(from: summaries)
        self.reloadPendingMarkReadsFromPreferences()
        if !self.pendingMarkReadByCascadeId.isEmpty && !self.summaries.isEmpty {
            self.summaries = self.summaries.map { summary in
                let resolvedUnread = self.resolveMergedUnreadState(
                    cascadeId: summary.cascadeId,
                    fallbackUnread: summary.isUnread,
                    incoming: summary
                )
                if resolvedUnread != summary.isUnread {
                    var copy = summary
                    copy.isUnread = resolvedUnread
                    return copy
                }
                return summary
            }
        }
        kmpEngine?.setAutoPinOnMessage(displayOptions.autoPinOnMessage)
    }

    // MARK: - Persistent Composer Drafts (Home + Per-Conversation)

    private struct PersistedConversationDraft: Codable, Sendable, Equatable {
        let id: String
        let text: String
        let parts: [ComposerDraftPart]?

        init(id: String, text: String, parts: [ComposerDraftPart]? = nil) {
            self.id = id
            self.text = text
            self.parts = parts
        }
    }

    private struct PersistedComposerDraftsPayload: Codable, Sendable, Equatable {
        let home: String?
        let homeParts: [ComposerDraftPart]?
        let conversations: [PersistedConversationDraft]?

        init(home: String?, homeParts: [ComposerDraftPart]? = nil, conversations: [PersistedConversationDraft]?) {
            self.home = home
            self.homeParts = homeParts
            self.conversations = conversations
        }
    }

    internal static func canonicalDraftCascadeKey(_ cascadeId: String) -> String {
        AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
    }

    private static func normalizePersistedDraft(_ text: String?) -> String? {
        guard let text else { return nil }
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        if text.count > maxPersistedDraftLength {
            return String(text.prefix(maxPersistedDraftLength))
        }
        return text
    }

    private static func normalizePersistedDraftObject(_ draft: ComposerDraft?) -> ComposerDraft? {
        guard let draft, !draft.isBlank else { return nil }
        let plain = draft.plainText
        if plain.count > maxPersistedDraftLength {
            return ComposerDraft.plain(String(plain.prefix(maxPersistedDraftLength)))
        }
        return draft
    }

    public func savedDraftObject(forCascadeId cascadeId: String) -> ComposerDraft {
        let key = Self.canonicalDraftCascadeKey(cascadeId)
        guard !key.isEmpty else { return .empty }
        return draftObjectsByCascadeId[key] ?? .empty
    }

    public func savedDraft(forCascadeId cascadeId: String) -> String {
        savedDraftObject(forCascadeId: cascadeId).plainText
    }

    internal func withSuppressedDraftPersistence(_ body: () -> Void) {
        let previous = isApplyingPersistedDraftMutation
        isApplyingPersistedDraftMutation = true
        defer { isApplyingPersistedDraftMutation = previous }
        body()
    }

    internal func hydratePersistedComposerDrafts() {
        guard !isVerificationMode else { return }
        guard let raw = preferencesStore.string(forKey: Self.composerDraftsDefaultsKey),
              let data = raw.data(using: .utf8),
              let payload = try? JSONDecoder().decode(PersistedComposerDraftsPayload.self, from: data) else {
            withSuppressedDraftPersistence {
                homeDraft = .empty
                lastPersistedHomeDraft = nil
                draftObjectsByCascadeId = [:]
                draftCascadeOrder = []
                if pendingDraftConversation == nil {
                    composerDraft = .empty
                }
            }
            return
        }
        let normalizedHome: ComposerDraft? = {
            if let parts = payload.homeParts, !parts.isEmpty {
                return Self.normalizePersistedDraftObject(ComposerDraft(parts: parts))
            }
            return Self.normalizePersistedDraft(payload.home).map { ComposerDraft.fromLegacy(text: $0, known: knownCommands).draft }
        }()
        var loadedMap: [String: ComposerDraft] = [:]
        var loadedOrder: [String] = []
        for entry in payload.conversations ?? [] {
            let key = Self.canonicalDraftCascadeKey(entry.id)
            guard !key.isEmpty else { continue }
            let draftObj: ComposerDraft? = {
                if let parts = entry.parts, !parts.isEmpty {
                    return Self.normalizePersistedDraftObject(ComposerDraft(parts: parts))
                }
                return Self.normalizePersistedDraft(entry.text).map { ComposerDraft.fromLegacy(text: $0, known: knownCommands).draft }
            }()
            guard let draftObj else { continue }
            if loadedMap[key] != nil {
                loadedOrder.removeAll { $0 == key }
            }
            loadedMap[key] = draftObj
            loadedOrder.append(key)
        }
        while loadedOrder.count > Self.maxPersistedDraftConversations {
            let eldest = loadedOrder.removeFirst()
            loadedMap.removeValue(forKey: eldest)
        }
        withSuppressedDraftPersistence {
            homeDraft = normalizedHome ?? .empty
            lastPersistedHomeDraft = normalizedHome
            draftObjectsByCascadeId = loadedMap
            draftCascadeOrder = loadedOrder
            if pendingDraftConversation == nil {
                composerDraft = savedDraftObject(forCascadeId: activeCascadeId)
            }
        }
    }

    internal func persistHomeDraftIfNeeded(_ draft: ComposerDraft) {
        let normalized = Self.normalizePersistedDraftObject(draft)
        guard normalized != lastPersistedHomeDraft else { return }
        lastPersistedHomeDraft = normalized
        guard !isVerificationMode else { return }
        if normalized == nil {
            flushPendingComposerDraftPersistence(force: true)
        } else {
            scheduleDebouncedComposerDraftPersistence()
        }
    }

    internal func persistActiveConversationDraftIfNeeded(_ draft: ComposerDraft) {
        guard pendingDraftConversation == nil else { return }
        saveDraftObject(draft, forCascadeId: activeCascadeId)
    }

    internal func saveDraft(_ text: String, forCascadeId cascadeId: String) {
        saveDraftObject(ComposerDraft.plain(text), forCascadeId: cascadeId)
    }

    internal func saveDraftObject(_ draft: ComposerDraft, forCascadeId cascadeId: String) {
        let key = Self.canonicalDraftCascadeKey(cascadeId)
        guard !key.isEmpty else { return }
        let normalized = Self.normalizePersistedDraftObject(draft)
        let didChange: Bool
        if let normalized {
            if draftObjectsByCascadeId[key] == normalized && draftCascadeOrder.last == key {
                didChange = false
            } else {
                draftObjectsByCascadeId[key] = normalized
                draftCascadeOrder.removeAll { $0 == key }
                draftCascadeOrder.append(key)
                while draftCascadeOrder.count > Self.maxPersistedDraftConversations {
                    let eldest = draftCascadeOrder.removeFirst()
                    draftObjectsByCascadeId.removeValue(forKey: eldest)
                }
                didChange = true
            }
        } else {
            if draftObjectsByCascadeId.removeValue(forKey: key) != nil {
                draftCascadeOrder.removeAll { $0 == key }
                didChange = true
            } else {
                didChange = false
            }
        }
        if didChange && !isVerificationMode {
            if normalized == nil {
                flushPendingComposerDraftPersistence(force: true)
            } else {
                scheduleDebouncedComposerDraftPersistence()
            }
        }
    }

    internal func migrateDraft(from oldId: String, to newId: String) {
        let oldKey = Self.canonicalDraftCascadeKey(oldId)
        let newKey = Self.canonicalDraftCascadeKey(newId)
        guard !oldKey.isEmpty, oldKey != newKey else { return }
        guard let carried = draftObjectsByCascadeId.removeValue(forKey: oldKey) else { return }
        draftCascadeOrder.removeAll { $0 == oldKey }
        if !newKey.isEmpty && draftObjectsByCascadeId[newKey] == nil {
            draftObjectsByCascadeId[newKey] = carried
            draftCascadeOrder.removeAll { $0 == newKey }
            draftCascadeOrder.append(newKey)
        }
        if !isVerificationMode {
            flushPendingComposerDraftPersistence(force: true)
        }
    }

    public func removeDraft(forCascadeId cascadeId: String) {
        let key = Self.canonicalDraftCascadeKey(cascadeId)
        guard !key.isEmpty else { return }
        let removed = draftObjectsByCascadeId.removeValue(forKey: key) != nil
        if removed {
            draftCascadeOrder.removeAll { $0 == key }
        }
        if Self.canonicalDraftCascadeKey(activeCascadeId) == key && pendingDraftConversation == nil {
            withSuppressedDraftPersistence {
                composerDraft = .empty
            }
        }
        if removed && !isVerificationMode {
            flushPendingComposerDraftPersistence(force: true)
        }
    }

    private struct ComposerDraftPrefWrite: Sendable {
        let key: String
        let payload: PersistedComposerDraftsPayload?
        let preferencesStore: any KeyValuePreferencesStore
    }

    private nonisolated static func writeComposerDraftsToPreferences(
        _ payload: PersistedComposerDraftsPayload?,
        key: String,
        preferencesStore: any KeyValuePreferencesStore
    ) {
        guard let payload else {
            preferencesStore.set(nil, forKey: key)
            return
        }
        if let data = try? JSONEncoder().encode(payload),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: key)
        }
    }

    internal func clearAllComposerDrafts(clearPersisted: Bool) {
        composerDraftPersistDebounceTask?.cancel()
        composerDraftPersistDebounceTask = nil
        hasPendingComposerDraftPersist = false
        withSuppressedDraftPersistence {
            homeDraft = .empty
            lastPersistedHomeDraft = nil
            composerDraft = .empty
            draftObjectsByCascadeId = [:]
            draftCascadeOrder = []
        }
        if clearPersisted && !isVerificationMode {
            if preferencesStore is UserDefaultsPreferencesStore && isAppInForeground {
                composerDraftsPrefWriter.enqueue(
                    ComposerDraftPrefWrite(
                        key: Self.composerDraftsDefaultsKey,
                        payload: nil,
                        preferencesStore: preferencesStore
                    )
                )
            } else {
                preferencesStore.set(nil, forKey: Self.composerDraftsDefaultsKey)
            }
        }
    }

    private func scheduleDebouncedComposerDraftPersistence() {
        hasPendingComposerDraftPersist = true
        composerDraftPersistDebounceTask?.cancel()
        composerDraftPersistDebounceTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            self?.flushPendingComposerDraftPersistence()
        }
    }

    /// Flushes any debounced composer draft edits to `preferencesStore`
    /// (called on conversation switch, view disappear, stream stop, or backgrounding).
    /// Offloads `JSONEncoder` + `UserDefaults` writes off the main thread while foregrounded;
    /// writes synchronously on background suspension (`force && !isAppInForeground`) or in-memory test stores.
    public func flushPendingComposerDraftPersistence(force: Bool = false) {
        composerDraftPersistDebounceTask?.cancel()
        composerDraftPersistDebounceTask = nil
        guard !isVerificationMode, (force || hasPendingComposerDraftPersist) else { return }
        hasPendingComposerDraftPersist = false
        persistComposerDraftsToPreferences(forceSynchronous: force && !isAppInForeground)
    }

    private func persistComposerDraftsToPreferences(forceSynchronous: Bool = false) {
        let normalizedHome = Self.normalizePersistedDraftObject(homeDraft)
        lastPersistedHomeDraft = normalizedHome
        let orderedEntries: [PersistedConversationDraft] = draftCascadeOrder.compactMap { key in
            guard let value = draftObjectsByCascadeId[key],
                  let normalized = Self.normalizePersistedDraftObject(value) else {
                return nil
            }
            return PersistedConversationDraft(
                id: key,
                text: normalized.plainText,
                parts: normalized.hasNames ? normalized.parts : nil
            )
        }
        let payload: PersistedComposerDraftsPayload? = (normalizedHome == nil && orderedEntries.isEmpty)
            ? nil
            : PersistedComposerDraftsPayload(
                home: normalizedHome?.plainText,
                homeParts: normalizedHome?.hasNames == true ? normalizedHome?.parts : nil,
                conversations: Array(orderedEntries.suffix(Self.maxPersistedDraftConversations))
            )
        let key = Self.composerDraftsDefaultsKey
        if !forceSynchronous && preferencesStore is UserDefaultsPreferencesStore {
            composerDraftsPrefWriter.enqueue(
                ComposerDraftPrefWrite(
                    key: key,
                    payload: payload,
                    preferencesStore: preferencesStore
                )
            )
            return
        }
        Self.writeComposerDraftsToPreferences(payload, key: key, preferencesStore: preferencesStore)
    }

    internal func recordPendingPinOverride(
        cascadeId: String,
        isPinned: Bool,
        ttl: TimeInterval = 15.0
    ) {
        guard !cascadeId.isEmpty else { return }
        pendingPinOverrideByCascadeId[cascadeId] = PendingPinOverride(
            isPinned: isPinned,
            expiresAt: Date().addingTimeInterval(ttl)
        )
    }

    internal func clearPendingPinOverride(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let keysToRemove = pendingPinOverrideByCascadeId.keys.filter { key in
            key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
        }
        for key in keysToRemove {
            pendingPinOverrideByCascadeId.removeValue(forKey: key)
        }
    }

    internal func migratePendingPinOverride(from oldId: String, to newId: String) {
        guard !oldId.isEmpty, !newId.isEmpty, oldId != newId else { return }
        if let existing = pendingPinOverrideByCascadeId.removeValue(forKey: oldId) {
            pendingPinOverrideByCascadeId[newId] = existing
        }
    }

    internal func resolveMergedPinState(
        cascadeId: String,
        existingPinned: Bool,
        incoming: CascadeSummary,
        now: Date = Date()
    ) -> Bool {
        if !pendingPinOverrideByCascadeId.isEmpty {
            let matchedKey: String? = pendingPinOverrideByCascadeId[cascadeId] != nil
                ? cascadeId
                : pendingPinOverrideByCascadeId.keys.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
                })
            if let matchedKey, let override = pendingPinOverrideByCascadeId[matchedKey] {
                if override.expiresAt <= now
                    || (incoming.hasAuthoritativeAnnotations && incoming.isPinned == override.isPinned) {
                    pendingPinOverrideByCascadeId.removeValue(forKey: matchedKey)
                } else {
                    return override.isPinned
                }
            }
        }
        return incoming.hasAuthoritativeAnnotations ? incoming.isPinned : existingPinned
    }

    internal func recordPendingArchiveOverride(
        cascadeId: String,
        isArchived: Bool,
        ttl: TimeInterval = 15.0
    ) {
        guard !cascadeId.isEmpty else { return }
        pendingArchiveOverrideByCascadeId[cascadeId] = PendingArchiveOverride(
            isArchived: isArchived,
            expiresAt: Date().addingTimeInterval(ttl)
        )
    }

    internal func clearPendingArchiveOverride(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        pendingArchiveOverrideByCascadeId = pendingArchiveOverrideByCascadeId.filter { key, _ in
            !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
        }
    }

    internal func migratePendingArchiveOverride(from oldId: String, to newId: String) {
        guard !oldId.isEmpty, !newId.isEmpty, oldId != newId else { return }
        if let existing = pendingArchiveOverrideByCascadeId.removeValue(forKey: oldId) {
            pendingArchiveOverrideByCascadeId[newId] = existing
        }
    }

    /// Right after Archive or Undo a list can still be on its way that the computer made before it knew.
    internal func resolveMergedArchiveState(
        cascadeId: String,
        existingArchived: Bool,
        incoming: CascadeSummary,
        now: Date = Date()
    ) -> Bool {
        if let (key, override) = pendingArchiveOverrideByCascadeId.first(where: {
            AntigravityCloudDetector.matchesCascadeIdentifier($0.key, cascadeId)
        }) {
            let isSettled = incoming.hasAuthoritativeAnnotations && incoming.isArchived == override.isArchived
            if override.expiresAt > now, !isSettled {
                return override.isArchived
            }
            pendingArchiveOverrideByCascadeId.removeValue(forKey: key)
        }
        return incoming.hasAuthoritativeAnnotations ? incoming.isArchived : (existingArchived || incoming.isArchived)
    }

    internal func recordPendingUnreadOverride(
        cascadeId: String,
        isUnread: Bool,
        ttl: TimeInterval = 45.0
    ) {
        guard !cascadeId.isEmpty else { return }
        let current = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        pendingUnreadOverrideByCascadeId[cascadeId] = PendingUnreadOverride(
            isUnread: isUnread,
            expiresAt: Date().addingTimeInterval(ttl),
            baselineUpdatedAt: current?.updatedAt ?? .distantPast,
            baselineStepCount: current?.stepCount ?? 0
        )
    }

    internal func clearPendingUnreadOverride(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let keysToRemove = pendingUnreadOverrideByCascadeId.keys.filter { key in
            key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
        }
        for key in keysToRemove {
            pendingUnreadOverrideByCascadeId.removeValue(forKey: key)
        }
    }

    private static let pendingMarkReadPrefKey = "antigravity.pending_mark_read.v1"
    private static let confirmedReadGuardPrefKey = "antigravity.confirmed_read_guards.v1"

    internal func reloadPendingMarkReadsFromPreferences() {
        if let raw = preferencesStore.string(forKey: Self.pendingMarkReadPrefKey),
           !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           let data = raw.data(using: .utf8),
           let decoded = try? JSONDecoder().decode([PendingMarkReadRecord].self, from: data) {
            var map: [String: PendingMarkReadRecord] = [:]
            for record in decoded where !record.cascadeId.isEmpty {
                map[record.cascadeId] = record
            }
            pendingMarkReadByCascadeId = map
        } else {
            pendingMarkReadByCascadeId = [:]
        }
        reloadConfirmedReadGuardsFromPreferences()
    }

    internal func reloadConfirmedReadGuardsFromPreferences(now: Date = Date()) {
        guard let raw = preferencesStore.string(forKey: Self.confirmedReadGuardPrefKey),
              !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              let data = raw.data(using: .utf8),
              let decoded = try? JSONDecoder().decode([ConfirmedReadGuard].self, from: data) else {
            confirmedReadGuardByCascadeId = [:]
            return
        }
        let filtered = decoded
            .filter {
                !$0.cascadeId.isEmpty
                    && $0.confirmedViewedAt.timeIntervalSince1970 > 0
                    && ($0.confirmedWallClock.timeIntervalSince1970 <= 0
                        || now.timeIntervalSince($0.confirmedWallClock) <= ConfirmedReadGuard.maxAgeSeconds)
            }
            .sorted { $0.confirmedWallClock > $1.confirmedWallClock }
            .prefix(ConfirmedReadGuard.maxEntries)
        var map: [String: ConfirmedReadGuard] = [:]
        for guardRec in filtered {
            map[guardRec.cascadeId] = guardRec
        }
        confirmedReadGuardByCascadeId = map
    }

    private struct PendingMarkReadPrefWrite: Sendable {
        let key: String
        let records: [PendingMarkReadRecord]
        let preferencesStore: any KeyValuePreferencesStore
    }

    private struct ConfirmedReadGuardPrefWrite: Sendable {
        let key: String
        let guards: [ConfirmedReadGuard]
        let preferencesStore: any KeyValuePreferencesStore
    }

    private nonisolated static func writePendingMarkReadsToPreferences(
        _ records: [PendingMarkReadRecord],
        key: String,
        preferencesStore: any KeyValuePreferencesStore
    ) {
        if records.isEmpty {
            preferencesStore.set(nil, forKey: key)
        } else if let data = try? JSONEncoder().encode(records),
                  let encoded = String(data: data, encoding: .utf8) {
            preferencesStore.set(encoded, forKey: key)
        }
    }

    private nonisolated static func writeConfirmedReadGuardsToPreferences(
        _ guards: [ConfirmedReadGuard],
        key: String,
        preferencesStore: any KeyValuePreferencesStore
    ) {
        if guards.isEmpty {
            preferencesStore.set(nil, forKey: key)
        } else if let data = try? JSONEncoder().encode(guards),
                  let encoded = String(data: data, encoding: .utf8) {
            preferencesStore.set(encoded, forKey: key)
        }
    }

    private func persistPendingMarkReads() {
        let records = Array(pendingMarkReadByCascadeId.values)
        let key = Self.pendingMarkReadPrefKey
        if preferencesStore is UserDefaultsPreferencesStore {
            pendingMarkReadsPrefWriter.enqueue(
                PendingMarkReadPrefWrite(
                    key: key,
                    records: records,
                    preferencesStore: preferencesStore
                )
            )
        } else {
            Self.writePendingMarkReadsToPreferences(records, key: key, preferencesStore: preferencesStore)
        }
        let storeRef = projectionStore
        Task { await storeRef.savePendingMarkReadRecords(records) }
    }

    private func persistConfirmedReadGuards(now: Date = Date()) {
        let bounded = Array(
            confirmedReadGuardByCascadeId.values
                .filter {
                    !$0.cascadeId.isEmpty
                        && $0.confirmedViewedAt.timeIntervalSince1970 > 0
                        && ($0.confirmedWallClock.timeIntervalSince1970 <= 0
                            || now.timeIntervalSince($0.confirmedWallClock) <= ConfirmedReadGuard.maxAgeSeconds)
                }
                .sorted { $0.confirmedWallClock > $1.confirmedWallClock }
                .prefix(ConfirmedReadGuard.maxEntries)
        )
        let key = Self.confirmedReadGuardPrefKey
        if preferencesStore is UserDefaultsPreferencesStore {
            confirmedReadGuardsPrefWriter.enqueue(
                ConfirmedReadGuardPrefWrite(
                    key: key,
                    guards: bounded,
                    preferencesStore: preferencesStore
                )
            )
        } else {
            Self.writeConfirmedReadGuardsToPreferences(bounded, key: key, preferencesStore: preferencesStore)
        }
    }

    public func pendingMarkReadSnapshot() -> [PendingMarkReadRecord] {
        Array(pendingMarkReadByCascadeId.values)
    }

    public func confirmedReadGuardSnapshot() -> [ConfirmedReadGuard] {
        Array(confirmedReadGuardByCascadeId.values)
    }

    internal func recordPendingMarkRead(_ record: PendingMarkReadRecord) {
        guard !record.cascadeId.isEmpty else { return }
        let existingKeys = pendingMarkReadByCascadeId.keys.filter {
            $0 == record.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0, record.cascadeId)
        }
        for key in existingKeys {
            pendingMarkReadByCascadeId.removeValue(forKey: key)
        }
        pendingMarkReadByCascadeId[record.cascadeId] = record
        persistPendingMarkReads()
    }

    internal func recordConfirmedReadGuard(_ guardRec: ConfirmedReadGuard, now: Date = Date()) {
        guard !guardRec.cascadeId.isEmpty, guardRec.confirmedViewedAt.timeIntervalSince1970 > 0 else { return }
        let existingKeys = confirmedReadGuardByCascadeId.keys.filter {
            $0 == guardRec.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0, guardRec.cascadeId)
        }
        for key in existingKeys {
            confirmedReadGuardByCascadeId.removeValue(forKey: key)
        }
        confirmedReadGuardByCascadeId[guardRec.cascadeId] = guardRec
        if confirmedReadGuardByCascadeId.count > ConfirmedReadGuard.maxEntries {
            let trimmed = confirmedReadGuardByCascadeId.values
                .filter {
                    $0.confirmedWallClock.timeIntervalSince1970 <= 0
                        || now.timeIntervalSince($0.confirmedWallClock) <= ConfirmedReadGuard.maxAgeSeconds
                }
                .sorted { $0.confirmedWallClock > $1.confirmedWallClock }
                .prefix(ConfirmedReadGuard.maxEntries)
            confirmedReadGuardByCascadeId = Dictionary(uniqueKeysWithValues: trimmed.map { ($0.cascadeId, $0) })
        }
        persistConfirmedReadGuards(now: now)
    }

    internal func clearConfirmedReadGuard(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let keysToRemove = confirmedReadGuardByCascadeId.keys.filter {
            $0 == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
        }
        guard !keysToRemove.isEmpty else { return }
        for key in keysToRemove {
            confirmedReadGuardByCascadeId.removeValue(forKey: key)
        }
        persistConfirmedReadGuards()
    }

    internal func resolveActiveConfirmedReadGuard(
        cascadeId: String,
        incoming: CascadeSummary,
        now: Date = Date(),
        mutateOnConvergence: Bool = true
    ) -> ConfirmedReadGuard? {
        guard !confirmedReadGuardByCascadeId.isEmpty else { return nil }
        let matchedKey: String? = confirmedReadGuardByCascadeId[cascadeId] != nil
            ? cascadeId
            : confirmedReadGuardByCascadeId.keys.first(where: {
                AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
            })
        guard let matchedKey, let guardRec = confirmedReadGuardByCascadeId[matchedKey] else { return nil }
        if guardRec.confirmedWallClock.timeIntervalSince1970 > 0
            && now.timeIntervalSince(guardRec.confirmedWallClock) > ConfirmedReadGuard.maxAgeSeconds {
            if mutateOnConvergence { clearConfirmedReadGuard(cascadeId: matchedKey) }
            return nil
        }
        if guardRec.isSuperseded(by: incoming, now: now) {
            if mutateOnConvergence { clearConfirmedReadGuard(cascadeId: matchedKey) }
            return nil
        }
        if mutateOnConvergence
            && guardRec.initialServerMarkedAsUnread
            && incoming.hasAuthoritativeAnnotations
            && !incoming.isMarkedAsUnread {
            var settled = guardRec
            settled.initialServerMarkedAsUnread = false
            recordConfirmedReadGuard(settled, now: now)
            return settled
        }
        return guardRec
    }

    internal func clearAllPendingMarkReadsOnDisconnect() {
        pendingMarkReadByCascadeId.removeAll()
        confirmedReadGuardByCascadeId.removeAll()
        lastSyncedViewedMarkerByCascadeId.removeAll()
        openedWhileRunningCascadeIds.removeAll()
        let key = Self.pendingMarkReadPrefKey
        let guardKey = Self.confirmedReadGuardPrefKey
        if preferencesStore is UserDefaultsPreferencesStore {
            pendingMarkReadsPrefWriter.enqueue(
                PendingMarkReadPrefWrite(
                    key: key,
                    records: [],
                    preferencesStore: preferencesStore
                )
            )
            confirmedReadGuardsPrefWriter.enqueue(
                ConfirmedReadGuardPrefWrite(
                    key: guardKey,
                    guards: [],
                    preferencesStore: preferencesStore
                )
            )
        } else {
            preferencesStore.set(nil, forKey: key)
            preferencesStore.set(nil, forKey: guardKey)
        }
    }

    internal func clearPendingMarkRead(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let keysToRemove = pendingMarkReadByCascadeId.keys.filter {
            $0 == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
        }
        guard !keysToRemove.isEmpty else { return }
        for key in keysToRemove {
            pendingMarkReadByCascadeId.removeValue(forKey: key)
        }
        persistPendingMarkReads()
    }

    /// Classifies whether a mark-read write error represents an explicit host refusal
    /// (permission, capability unsupported, or non-transient 4xx rejection) rather than
    /// a network timeout, offline state, or connection loss.
    public static func isExplicitHostRefusalForMarkRead(_ error: Error) -> Bool {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return false }
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .interactionRejected, .interactionRejectedDetail:
                return true
            case .httpError(let statusCode, _):
                if ProtocolCompatibilityEngine.isMethodUnimplementedError(rpcErr) {
                    return true
                }
                return (400...499).contains(statusCode) && statusCode != 408 && statusCode != 429
            case .invalidEndpoint, .decodingError:
                return false
            }
        }
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            return true
        }
        if isBackendOfflineError(error) { return false }
        return false
    }

    @discardableResult
    internal func applyPendingMarkReadLocally(
        cascadeId: String,
        now: Date = Date(),
        instanceUuidOverride: String? = nil
    ) -> PendingMarkReadRecord {
        let idx = summaries.firstIndex(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let existing = idx.map { summaries[$0] }
        let priorRecord: PendingMarkReadRecord? = pendingMarkReadByCascadeId[cascadeId]
            ?? pendingMarkReadByCascadeId.first(where: {
                AntigravityCloudDetector.matchesCascadeIdentifier($0.key, cascadeId)
            })?.value
        let baselineUpdatedAt = max(
            existing?.updatedAt ?? Date(timeIntervalSince1970: 0),
            priorRecord?.baselineUpdatedAt ?? Date(timeIntervalSince1970: 0)
        )
        let baselineStepCount = max(existing?.stepCount ?? 0, priorRecord?.baselineStepCount ?? 0)
        let canonicalId = existing?.cascadeId ?? cascadeId
        let record = PendingMarkReadRecord(
            cascadeId: canonicalId,
            markedAt: max(now, priorRecord?.markedAt ?? Date(timeIntervalSince1970: 0)),
            baselineUpdatedAt: baselineUpdatedAt,
            baselineStepCount: baselineStepCount,
            instanceUuidOverride: instanceUuidOverride ?? existing?.originInstanceUuid ?? priorRecord?.instanceUuidOverride
        )
        recordPendingMarkRead(record)
        clearPendingUnreadOverride(cascadeId: canonicalId)
        let viewedAt = max(now, baselineUpdatedAt)
        locallyViewedAtByCascadeId[canonicalId] = viewedAt
        if let idx {
            summaries[idx].isUnread = false
            if hasPairedBackend || isLiveBackendConnected {
                summaries[idx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: summaries[idx].status,
                    stepCount: summaries[idx].stepCount,
                    isUnread: false
                )
            }
        }
        return record
    }

    internal func isServerViewBehind(_ summary: CascadeSummary) -> Bool {
        if summary.isArchived { return false }
        if resolveActiveConfirmedReadGuard(
            cascadeId: summary.cascadeId,
            incoming: summary,
            mutateOnConvergence: false
        ) != nil {
            return false
        }
        guard let serverViewed = summary.lastUserViewTime else {
            return summary.hasKnownTime || summary.stepCount > 0
        }
        guard summary.hasKnownTime else { return false }
        if summary.isCloud {
            return floor(summary.updatedAt.timeIntervalSince1970) > serverViewed.timeIntervalSince1970
        }
        return summary.updatedAt.timeIntervalSince(serverViewed) > 0.5
    }

    internal func confirmServerViewedTime(cascadeId: String, viewedAt: Date) {
        guard !cascadeId.isEmpty, viewedAt.timeIntervalSince1970 > 0 else { return }
        confirmServerViewedTimes([cascadeId: viewedAt])
    }

    internal func confirmServerViewedTimes(_ viewedAtByCascadeId: [String: Date], now: Date = Date()) {
        guard !viewedAtByCascadeId.isEmpty else { return }
        for (rawCid, confirmed) in viewedAtByCascadeId {
            guard !rawCid.isEmpty, confirmed.timeIntervalSince1970 > 0 else { continue }
            let matchedSummary = summaries.first(where: {
                $0.cascadeId == rawCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, rawCid)
            })
            let canonicalId = matchedSummary?.cascadeId ?? rawCid
            let priorPending = pendingMarkReadByCascadeId[canonicalId]
                ?? pendingMarkReadByCascadeId.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0.key, canonicalId)
                })?.value
            let priorGuard = confirmedReadGuardByCascadeId[canonicalId]
                ?? confirmedReadGuardByCascadeId.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0.key, canonicalId)
                })?.value
            let baselineUpdatedAt = max(
                matchedSummary?.updatedAt ?? Date(timeIntervalSince1970: 0),
                max(
                    priorPending?.baselineUpdatedAt ?? Date(timeIntervalSince1970: 0),
                    priorGuard?.baselineUpdatedAt ?? Date(timeIntervalSince1970: 0)
                )
            )
            let baselineStepCount = max(
                matchedSummary?.stepCount ?? 0,
                max(priorPending?.baselineStepCount ?? 0, priorGuard?.baselineStepCount ?? 0)
            )
            recordConfirmedReadGuard(
                ConfirmedReadGuard(
                    cascadeId: canonicalId,
                    confirmedViewedAt: max(confirmed, priorGuard?.confirmedViewedAt ?? Date(timeIntervalSince1970: 0)),
                    confirmedWallClock: max(now, priorGuard?.confirmedWallClock ?? Date(timeIntervalSince1970: 0)),
                    baselineUpdatedAt: baselineUpdatedAt,
                    baselineStepCount: baselineStepCount,
                    initialServerMarkedAsUnread: (matchedSummary?.isMarkedAsUnread == true)
                        || (priorGuard?.initialServerMarkedAsUnread == true)
                ),
                now: now
            )
        }
        for idx in summaries.indices {
            let cid = summaries[idx].cascadeId
            let confirmed = viewedAtByCascadeId[cid]
                ?? viewedAtByCascadeId.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier(cid, $0.key)
                })?.value
            guard let confirmed, confirmed.timeIntervalSince1970 > 0 else { continue }
            let nextViewed = max(summaries[idx].lastUserViewTime ?? .distantPast, confirmed)
            if summaries[idx].lastUserViewTime != nextViewed {
                summaries[idx].lastUserViewTime = nextViewed
            }
            if summaries[idx].isUnread {
                summaries[idx].isUnread = false
            }
            if summaries[idx].isMarkedAsUnread {
                summaries[idx].isMarkedAsUnread = false
            }
        }
    }

    internal func revertMarkReadToUnread(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        clearPendingMarkRead(cascadeId: cascadeId)
        clearPendingUnreadOverride(cascadeId: cascadeId)
        clearConfirmedReadGuard(cascadeId: cascadeId)
        locallyViewedAtByCascadeId.removeValue(forKey: cascadeId)
        if let idx = summaries.firstIndex(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        }) {
            summaries[idx].isUnread = true
            if hasPairedBackend || isLiveBackendConnected {
                summaries[idx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: summaries[idx].status,
                    stepCount: summaries[idx].stepCount,
                    isUnread: true
                )
            }
        }
    }

    /// Idempotently marks `cascadeId` as read (`isUnread = false`). Never toggles back to unread.
    ///
    /// Persists a durable pending mark-read record that survives syncs and app restarts until the
    /// host confirms the write, a newer reply arrives, or the host explicitly refuses the write.
    /// Network timeouts and offline states keep the conversation read and retry on next reconnect.
    @discardableResult
    public func markRead(
        _ cascadeId: String,
        instanceUuidOverride: String? = nil,
        now: Date = Date(),
        emitErrors: Bool = false
    ) async -> Bool {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let record = applyPendingMarkReadLocally(
            cascadeId: trimmed,
            now: now,
            instanceUuidOverride: instanceUuidOverride
        )
        onMarkReadNotificationClear?(record.cascadeId)
        let existing = summaries.first(where: {
            $0.cascadeId == record.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, record.cascadeId)
        })
        await projectionStore.saveProjectedSummaries(summaries)
        if let existing, !isVerificationMode {
            let hostKey = Self.projectionHostKey(
                isCloud: existing.isCloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.originHostName,
                fallbackHostId: activeHost.instanceId,
                fallbackHostName: activeHost.hostname
            )
            await persistHostProjections(refreshedHostKeys: [hostKey])
        }
        guard !isVerificationMode, !record.cascadeId.hasPrefix("cas-") else { return true }

        let isCloudTarget = existing?.isCloud == true
            || AntigravityCloudDetector.isCloudWorkspaceURI("", cascadeId: record.cascadeId)
        let canReachBackend = isDeviceNetworkReachable
            && !isNetworkingSuspended
            && (isLiveBackendConnected || (isCloudTarget && isCloudOnline))
        guard canReachBackend else { return true }

        do {
            if let engineRef = kmpEngine, engineRef.supportsNativePinSync {
                let outcome = try await engineRef.markRead(
                    cascadeId: record.cascadeId,
                    instanceUuidOverride: record.instanceUuidOverride
                )
                switch outcome {
                case .confirmed:
                    confirmServerViewedTime(
                        cascadeId: record.cascadeId,
                        viewedAt: max(Date(), record.baselineUpdatedAt)
                    )
                    clearPendingMarkRead(cascadeId: record.cascadeId)
                    return true
                case .queuedPending:
                    // KMP kept the write queued (offline or transient timeout): preserve Swift's pending record too.
                    return true
                case .refused:
                    revertMarkReadToUnread(cascadeId: record.cascadeId)
                    await projectionStore.saveProjectedSummaries(summaries)
                    if let existing {
                        let hostKey = Self.projectionHostKey(
                            isCloud: existing.isCloud,
                            instanceId: existing.originInstanceUuid,
                            hostname: existing.originHostName,
                            fallbackHostId: activeHost.instanceId,
                            fallbackHostName: activeHost.hostname
                        )
                        await persistHostProjections(refreshedHostKeys: [hostKey])
                    }
                    return false
                }
            } else if let activeClient = rpcClient {
                if let confirmedViewed = try await activeClient.setCascadeUnread(
                    cascadeId: record.cascadeId,
                    isUnread: false,
                    updatedAt: record.baselineUpdatedAt.timeIntervalSince1970 > 0 ? record.baselineUpdatedAt : nil,
                    instanceUuidOverride: record.instanceUuidOverride,
                    isCloud: isCloudTarget
                ) {
                    confirmServerViewedTime(cascadeId: record.cascadeId, viewedAt: confirmedViewed)
                }
                clearPendingMarkRead(cascadeId: record.cascadeId)
                return true
            } else {
                return true
            }
        } catch {
            if Self.isExplicitHostRefusalForMarkRead(error) {
                revertMarkReadToUnread(cascadeId: record.cascadeId)
                await projectionStore.saveProjectedSummaries(summaries)
                if let existing {
                    let hostKey = Self.projectionHostKey(
                        isCloud: existing.isCloud,
                        instanceId: existing.originInstanceUuid,
                        hostname: existing.originHostName,
                        fallbackHostId: activeHost.instanceId,
                        fallbackHostName: activeHost.hostname
                    )
                    await persistHostProjections(refreshedHostKeys: [hostKey])
                }
                if emitErrors {
                    await handleLiveCapabilityWriteError(
                        error,
                        capability: .conversationAnnotations,
                        what: ("mark as read", "标为已读"),
                        retry: { [weak self] in
                            Task { await self?.markRead(trimmed, instanceUuidOverride: instanceUuidOverride, emitErrors: true) }
                        }
                    )
                }
                return false
            }
            // Transient/offline/timeout error: keep pending record persisted for next reconnect.
            return true
        }
    }

    /// Flushes persisted offline mark-read records once a backend connection is available.
    @discardableResult
    public func flushPendingMarkReadRecords() async -> Int {
        guard !isVerificationMode, isDeviceNetworkReachable, !isNetworkingSuspended else { return 0 }
        let pending = pendingMarkReadSnapshot()
        guard !pending.isEmpty else { return 0 }

        var flushedCount = 0
        for record in pending {
            let existing = summaries.first(where: {
                $0.cascadeId == record.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, record.cascadeId)
            })
            if let existing, record.isSuperseded(by: existing) {
                clearPendingMarkRead(cascadeId: record.cascadeId)
                continue
            }
            let isCloudTarget = existing?.isCloud == true
                || AntigravityCloudDetector.isCloudWorkspaceURI("", cascadeId: record.cascadeId)
            let canReachForRecord = isLiveBackendConnected || (isCloudTarget && isCloudOnline)
            guard canReachForRecord else { continue }
            do {
                if let engineRef = kmpEngine, engineRef.supportsNativePinSync {
                    let outcome = try await engineRef.markRead(
                        cascadeId: record.cascadeId,
                        instanceUuidOverride: record.instanceUuidOverride ?? existing?.originInstanceUuid
                    )
                    switch outcome {
                    case .confirmed:
                        confirmServerViewedTime(
                            cascadeId: record.cascadeId,
                            viewedAt: max(Date(), record.baselineUpdatedAt)
                        )
                        clearPendingMarkRead(cascadeId: record.cascadeId)
                        flushedCount += 1
                    case .queuedPending:
                        // Still pending in KMP (offline or timeout): keep persisted for next reconnect.
                        break
                    case .refused:
                        revertMarkReadToUnread(cascadeId: record.cascadeId)
                        await projectionStore.saveProjectedSummaries(summaries)
                        if let existing {
                            let hostKey = Self.projectionHostKey(
                                isCloud: existing.isCloud,
                                instanceId: existing.originInstanceUuid,
                                hostname: existing.originHostName,
                                fallbackHostId: activeHost.instanceId,
                                fallbackHostName: activeHost.hostname
                            )
                            await persistHostProjections(refreshedHostKeys: [hostKey])
                        }
                    }
                } else if let activeClient = rpcClient {
                    if let confirmedViewed = try await activeClient.setCascadeUnread(
                        cascadeId: record.cascadeId,
                        isUnread: false,
                        updatedAt: record.baselineUpdatedAt.timeIntervalSince1970 > 0 ? record.baselineUpdatedAt : nil,
                        instanceUuidOverride: record.instanceUuidOverride ?? existing?.originInstanceUuid,
                        isCloud: isCloudTarget
                    ) {
                        confirmServerViewedTime(cascadeId: record.cascadeId, viewedAt: confirmedViewed)
                    }
                    clearPendingMarkRead(cascadeId: record.cascadeId)
                    flushedCount += 1
                }
            } catch {
                if Self.isExplicitHostRefusalForMarkRead(error) {
                    revertMarkReadToUnread(cascadeId: record.cascadeId)
                    await projectionStore.saveProjectedSummaries(summaries)
                    if let existing {
                        let hostKey = Self.projectionHostKey(
                            isCloud: existing.isCloud,
                            instanceId: existing.originInstanceUuid,
                            hostname: existing.originHostName,
                            fallbackHostId: activeHost.instanceId,
                            fallbackHostName: activeHost.hostname
                        )
                        await persistHostProjections(refreshedHostKeys: [hostKey])
                    }
                }
                // Transient/offline errors leave the record persisted for the next reconnect.
            }
        }
        return flushedCount
    }

    internal func resolveMergedUnreadState(
        cascadeId: String,
        fallbackUnread: Bool,
        incoming: CascadeSummary,
        now: Date = Date(),
        activeGuard: ConfirmedReadGuard? = nil
    ) -> Bool {
        if !pendingMarkReadByCascadeId.isEmpty {
            let matchedKey: String? = pendingMarkReadByCascadeId[cascadeId] != nil
                ? cascadeId
                : pendingMarkReadByCascadeId.keys.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
                })
            if let matchedKey, let record = pendingMarkReadByCascadeId[matchedKey] {
                if record.isSuperseded(by: incoming) {
                    clearPendingMarkRead(cascadeId: matchedKey)
                    return incoming.isUnread ? true : fallbackUnread
                } else {
                    return false
                }
            }
        }
        if !pendingUnreadOverrideByCascadeId.isEmpty {
            let matchedKey: String? = pendingUnreadOverrideByCascadeId[cascadeId] != nil
                ? cascadeId
                : pendingUnreadOverrideByCascadeId.keys.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
                })
            if let matchedKey, let override = pendingUnreadOverrideByCascadeId[matchedKey] {
                let supersededByNewerActivity = !override.isUnread && (
                    (override.baselineStepCount > 0 && incoming.stepCount > override.baselineStepCount)
                        || (override.baselineUpdatedAt > .distantPast
                            && incoming.updatedAt.timeIntervalSince(override.baselineUpdatedAt) > 1.0)
                )
                if override.expiresAt <= now
                    || supersededByNewerActivity
                    || (incoming.hasAuthoritativeAnnotations && incoming.isUnread == override.isUnread) {
                    pendingUnreadOverrideByCascadeId.removeValue(forKey: matchedKey)
                } else {
                    return override.isUnread
                }
            }
        }
        if (activeGuard ?? resolveActiveConfirmedReadGuard(cascadeId: cascadeId, incoming: incoming, now: now)) != nil {
            return false
        }
        return fallbackUnread
    }

    /// Resolves whether a summary with newer `stepCount`, `updatedAt`, or a background
    /// running-to-settled transition should become unread when the user is not currently viewing
    /// that conversation. Respects server/local view timestamps (`lastUserViewTime >= updatedAt`),
    /// cancelled runs, and pure metadata updates so neither brand-new Cloud completions stay read
    /// nor already-read conversations resurrect as unread.
    internal func resolveUnreadForNewSummaryActivity(
        existing: CascadeSummary? = nil,
        merged: CascadeSummary,
        incoming: CascadeSummary,
        stepCountAdvanced: Bool = false
    ) -> Bool {
        if merged.isArchived {
            return false
        }
        if merged.isEffectivelyRunning {
            return false
        }
        if merged.status == .waiting || merged.status == .blocked {
            return true
        }
        if merged.status == .cancelled {
            return incoming.isUnread
        }
        let latestViewed: Date? = incoming.hasAuthoritativeAnnotations
            ? incoming.lastUserViewTime
            : [existing?.lastUserViewTime, incoming.lastUserViewTime, merged.lastUserViewTime]
                .compactMap { $0 }
                .max()
        let coveredByViewTime: Bool = {
            guard let latestViewed, merged.hasKnownTime else { return false }
            if merged.isCloud || incoming.isCloud {
                return floor(merged.updatedAt.timeIntervalSince1970) <= latestViewed.timeIntervalSince1970
            }
            return merged.updatedAt.timeIntervalSince(latestViewed) <= 0.5
        }()
        let settledFromRunning = (existing?.isEffectivelyRunning == true) && !merged.isEffectivelyRunning
        if incoming.hasAuthoritativeAnnotations {
            if incoming.isUnread {
                return true
            }
            if settledFromRunning || stepCountAdvanced {
                return !coveredByViewTime && latestViewed == nil
            }
            return false
        }
        if settledFromRunning || stepCountAdvanced {
            if coveredByViewTime {
                return incoming.isUnread
            }
            return true
        }
        if coveredByViewTime && !incoming.isUnread {
            return false
        }
        return true
    }

    internal func handleForegroundRouteChange(
        from oldRoute: AntigravityNavigationRoute,
        to newRoute: AntigravityNavigationRoute
    ) {
        let oldViewedId: String? = {
            if case .cascadeChat(let cid) = oldRoute, !cid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return cid
            }
            return nil
        }()
        let newViewedId: String? = {
            if case .cascadeChat(let cid) = newRoute, !cid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return cid
            }
            return nil
        }()

        kmpEngine?.setForegroundViewedCascadeId(newViewedId)

        if let newViewedId,
           let nextSummary = summaries.first(where: {
               $0.cascadeId == newViewedId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newViewedId)
           }),
           nextSummary.isEffectivelyRunning {
            openedWhileRunningCascadeIds.insert(nextSummary.cascadeId)
        }

        if let oldViewedId,
           newViewedId == nil || (oldViewedId != newViewedId && !AntigravityCloudDetector.matchesCascadeIdentifier(oldViewedId, newViewedId ?? "")) {
            let prevSummary = summaries.first(where: {
                $0.cascadeId == oldViewedId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, oldViewedId)
            })
            let canonicalPrev = prevSummary?.cascadeId ?? oldViewedId
            let matchedRunningKeys = openedWhileRunningCascadeIds.filter {
                $0 == canonicalPrev || AntigravityCloudDetector.matchesCascadeIdentifier($0, canonicalPrev)
            }
            let wasOpenedRunning = !matchedRunningKeys.isEmpty
            for key in matchedRunningKeys {
                openedWhileRunningCascadeIds.remove(key)
            }
            if let prevSummary,
               !prevSummary.isEffectivelyRunning,
               prevSummary.status != .waiting,
               prevSummary.status != .blocked,
               (prevSummary.isUnread || wasOpenedRunning || isServerViewBehind(prevSummary)) {
                syncViewedReadStateToBackend(cascadeId: canonicalPrev, summary: prevSummary, force: prevSummary.isUnread)
            }
        }
    }

    /// Persists a durable local read record and synchronizes `lastUserViewTime` back to the host,
    /// preferring the shared KMP engine when active (so KMP `ConversationSyncStore` and live Cloud
    /// auth stay in sync) with fallback to the Swift RPC client.
    ///
    /// Unlike `markRead`, explicit host refusals (such as legacy Direct LAN 404 lacking
    /// `UpdateConversationAnnotations`) clear the pending retry record while preserving local read state.
    internal func syncViewedReadStateToBackend(
        cascadeId: String,
        summary: CascadeSummary?,
        force: Bool = false
    ) {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let matchedSummary = summary ?? summaries.first(where: {
            $0.cascadeId == trimmed || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, trimmed)
        })
        let canonicalId = matchedSummary?.cascadeId ?? trimmed
        guard !canonicalId.hasPrefix("cas-") || Self.esddFixtureCascadeIds.contains(canonicalId) else { return }

        let markerUpdatedAt = matchedSummary?.updatedAt ?? Date(timeIntervalSince1970: 0)
        let markerStepCount = matchedSummary?.stepCount ?? 0
        if !force,
           let prevSynced = lastSyncedViewedMarkerByCascadeId[canonicalId],
           prevSynced.updatedAt >= markerUpdatedAt,
           prevSynced.stepCount >= markerStepCount {
            return
        }

        let viewedNow = Date()
        let record = applyPendingMarkReadLocally(
            cascadeId: canonicalId,
            now: viewedNow,
            instanceUuidOverride: matchedSummary?.originInstanceUuid
        )
        onMarkReadNotificationClear?(canonicalId)

        guard !isVerificationMode else {
            clearPendingMarkRead(cascadeId: canonicalId)
            return
        }
        let snapshot = summaries
        let storeRef = projectionStore
        Task {
            await storeRef.saveProjectedSummaries(snapshot)
        }

        guard hasPairedBackend || isLiveBackendConnected,
              isSummaryHostOnline(matchedSummary) else { return }
        let targetUuid = matchedSummary?.originInstanceUuid ?? record.instanceUuidOverride
        let isCloudTarget = matchedSummary?.isCloud == true
            || AntigravityCloudDetector.isCloudWorkspaceURI("", cascadeId: canonicalId)
        let updatedAtForSync = max(markerUpdatedAt, record.baselineUpdatedAt)
        let clientRef = rpcClient
        let engineRef = kmpEngine

        Task { [weak self] in
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    let outcome = try await engineRef.syncConversationViewed(
                        cascadeId: canonicalId,
                        instanceUuidOverride: targetUuid
                    )
                    guard let self else { return }
                    switch outcome {
                    case .confirmed:
                        self.confirmServerViewedTime(
                            cascadeId: canonicalId,
                            viewedAt: max(Date(), updatedAtForSync)
                        )
                        self.clearPendingMarkRead(cascadeId: canonicalId)
                        self.lastSyncedViewedMarkerByCascadeId[canonicalId] = (updatedAt: updatedAtForSync, stepCount: max(markerStepCount, record.baselineStepCount))
                    case .refused:
                        // Legacy host (e.g. Direct LAN 404): drop retry record while preserving local read state.
                        self.clearPendingMarkRead(cascadeId: canonicalId)
                    case .queuedPending:
                        // Keep pending record persisted until reconnect flushes it.
                        break
                    }
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    let confirmedViewed = try await activeClient.setCascadeUnread(
                        cascadeId: canonicalId,
                        isUnread: false,
                        updatedAt: updatedAtForSync.timeIntervalSince1970 > 0 ? updatedAtForSync : nil,
                        instanceUuidOverride: targetUuid,
                        isCloud: isCloudTarget
                    )
                    guard let self else { return }
                    if let confirmedViewed {
                        self.confirmServerViewedTime(cascadeId: canonicalId, viewedAt: confirmedViewed)
                    }
                    self.clearPendingMarkRead(cascadeId: canonicalId)
                    self.lastSyncedViewedMarkerByCascadeId[canonicalId] = (updatedAt: updatedAtForSync, stepCount: max(markerStepCount, record.baselineStepCount))
                }
            } catch {
                guard let self else { return }
                if Self.isExplicitHostRefusalForMarkRead(error) {
                    self.clearPendingMarkRead(cascadeId: canonicalId)
                }
                await self.refreshHostCapabilitiesFromClient()
            }
        }
    }

    internal func resolveMergedPermissionPreset(
        existingPreset: AgentPermissionPreset?,
        incoming: CascadeSummary
    ) -> AgentPermissionPreset? {
        incoming.hasAuthoritativeAnnotations ? incoming.permissionPreset : (incoming.permissionPreset ?? existingPreset)
    }

    internal func syncAutoPinToBackend(
        cascadeId: String,
        instanceUuidOverride: String?,
        previousPinned: Bool,
        handledByNativeEngine: Bool
    ) async {
        guard !cascadeId.isEmpty,
              !cascadeId.hasPrefix("cas-"),
              !Self.esddFixtureCascadeIds.contains(cascadeId) else {
            return
        }
        recordPendingPinOverride(cascadeId: cascadeId, isPinned: true)
        if let idx = summaries.firstIndex(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        }) {
            summaries[idx].isPinned = true
            summaries[idx].hasAuthoritativeAnnotations = true
        }
        await projectionStore.saveProjectedSummaries(summaries)

        guard !isVerificationMode, !handledByNativeEngine else { return }
        let isLive = isLiveBackendActive
        do {
            if let engine = kmpEngine, engine.supportsNativePinSync {
                try await engine.pinConversation(
                    cascadeId: cascadeId,
                    isPinned: true,
                    instanceUuidOverride: instanceUuidOverride
                )
            } else if let client = rpcClient {
                try await client.pinCascade(
                    cascadeId: cascadeId,
                    isPinned: true,
                    instanceUuidOverride: instanceUuidOverride
                )
                await refreshHostCapabilitiesFromClient()
            }
        } catch {
            guard isLive else { return }
            clearPendingPinOverride(cascadeId: cascadeId)
            if let rIdx = summaries.firstIndex(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            }) {
                summaries[rIdx].isPinned = previousPinned
                await projectionStore.saveProjectedSummaries(summaries)
            }
            await handleLiveCapabilityWriteError(
                error,
                capability: .conversationAnnotations,
                what: ("pin the conversation", "置顶对话"),
                retry: { [weak self] in self?.pinCascade(cascadeId) }
            )
        }
    }


    /// Clean, empty production store used on real devices (`launchVerifyCase() == nil`).
    /// Contains zero mock/demo conversations, projects, automations, or context chips.
    public static func makeLiveStore(
        projectionStore: LocalProjectionStore = LocalProjectionStore(),
        secretStore: any SecretStore = KeychainStore.shared,
        networkMonitor: any NetworkReachabilityMonitoring = NetworkPathObserver(),
        powerStateProvider: any PowerStateProviding = SystemPowerStateProvider(),
        preferencesStore: any KeyValuePreferencesStore = UserDefaultsPreferencesStore(),
        kmpEngine: (any AntigravityKmpEnginePort)? = nil
    ) -> AntigravitySessionStore {
        let placeholderHost = RemoteHostInstance(
            instanceId: "unpaired",
            hostname: "Antigravity Desktop",
            version: "",
            channel: .cloudRelay,
            endpointURL: URL(string: SAPISIDHashGenerator.defaultOrigin)!,
            isOnline: false,
            latencyMs: 0
        )
        let store = AntigravitySessionStore(
            hosts: [],
            activeHost: placeholderHost,
            projects: [],
            workspaces: [],
            selectedWorkspaceUri: "",
            summaries: [],
            automations: [],
            contextCandidates: [],
            questionSteps: [],
            activeQuestionStepIndex: 1,
            planChanges: [],
            planComments: [],
            activeCascadeId: "",
            stepsByCascadeId: [:],
            activeArtifacts: [],
            activeTurnDiffs: [],
            selectedDiffTurn: 1,
            selectedDiffFileIndex: 0,
            activeLineCommentDraft: "",
            selectedModelConfig: CascadeModelConfig.liveDefaultCatalog[0],
            availableModels: CascadeModelConfig.liveDefaultCatalog,
            availableAgents: ["Default"],
            projectionStore: projectionStore,
            secretStore: secretStore,
            networkMonitor: networkMonitor,
            powerStateProvider: powerStateProvider,
            preferencesStore: preferencesStore,
            kmpEngine: kmpEngine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.isInitialSessionCheckComplete = false
        store.selectedProjectId = ""
        store.contextMenuTargetCascadeId = ""
        store.swipePreviewCascadeId = ""
        store.selectedArtifactPath = ""
        store.selectedDiffLineNumber = nil
        store.availableGitHubRepos = []
        store.composerAttachments = []
        store.withSuppressedDraftPersistence {
            store.composerDraftText = ""
        }
        store.hydratePersistedComposerDrafts()
        store.permissionRules = []
        store.connectionStatusText = "Not Connected"
        if let rawLocal = store.preferencesStore.string(forKey: Self.localPermissionDefaultsKey),
           let savedLocal = AgentPermissionPreset(rawValue: rawLocal) {
            store.localPermissionPreset = savedLocal
            store.appearancePreferences.globalPermissionPreset = savedLocal
            store.appearancePreferences.terminalSandboxEnabled = savedLocal.usesTerminalSandbox
        }
        if let rawRemote = store.preferencesStore.string(forKey: Self.remotePermissionDefaultsKey),
           let savedRemote = AgentPermissionPreset(rawValue: rawRemote) {
            store.remotePermissionPreset = savedRemote
        }
        if let rawAppearance = store.preferencesStore.string(forKey: Self.appearanceModeDefaultsKey),
           let savedAppearance = AppAppearanceMode(rawValue: rawAppearance) {
            store.appearancePreferences.appearanceMode = savedAppearance
        }
        if let rawLanguage = store.preferencesStore.string(forKey: Self.appLanguageDefaultsKey) {
            store.appearancePreferences.language = AppLanguage.fromTag(rawLanguage)
        }
        if let rawUserName = store.preferencesStore.string(forKey: Self.userDisplayNameDefaultsKey),
           let savedUserName = UserGreetingFormatter.formatGreetingName(rawUserName) {
            store.userDisplayName = savedUserName
        }
        return store
    }

    // MARK: - Value-Tiered Memory Budget & OS Memory Warning Governance (P0-3)

    /// Returns high-value cascade IDs (Active, Waiting, Running, Completed/Failed Unread,
    /// Pending Outbox, and Failed Sends) that must be protected ahead of ordinary read history.
    public func protectedHighValueCascadeIds() -> Set<String> {
        var ids = Set<String>()
        if !activeCascadeId.isEmpty {
            ids.insert(activeCascadeId)
        }
        for summary in summaries {
            let isWaiting = summary.status == .waiting || summary.status == .blocked
            let isRunning = summary.isEffectivelyRunning
            if isWaiting || isRunning || summary.isUnread {
                ids.insert(summary.cascadeId)
            }
        }
        for (cid, steps) in stepsByCascadeId {
            if steps.contains(where: {
                $0.isQueuedInOutbox ||
                    $0.status == .waiting ||
                    $0.status == .blocked ||
                    $0.status == .inProgress ||
                    $0.status == .pending
            }) {
                ids.insert(cid)
            }
        }
        for cid in lastFailedSendByCascadeId.keys {
            ids.insert(cid)
        }
        for cid in pendingOptimisticTurnsByCascadeId.keys where !(pendingOptimisticTurnsByCascadeId[cid]?.isEmpty ?? true) {
            ids.insert(cid)
        }
        return ids
    }

    /// Enforces a bounded in-memory step footprint on `AntigravitySessionStore` while keeping
    /// Active, Waiting, Running, Unread, and Pending Outbox sessions protected ahead of read history.
    public func enforceInMemoryStepBudget(maxSessions: Int = 48) {
        let protected = protectedHighValueCascadeIds()
        let storeRef = projectionStore
        Task(priority: .utility) {
            await storeRef.updateProtectedCascadeIds(protected)
        }
        guard stepsByCascadeId.count > maxSessions else { return }
        let summaryById = Dictionary(uniqueKeysWithValues: summaries.map { ($0.cascadeId, $0) })
        let evictable = stepsByCascadeId.keys
            .filter { !protected.contains($0) }
            .sorted { lhs, rhs in
                let lPin = summaryById[lhs]?.isPinned ?? false
                let rPin = summaryById[rhs]?.isPinned ?? false
                if lPin != rPin { return !lPin }
                let lTime = summaryById[lhs]?.updatedAt.timeIntervalSince1970 ?? 0
                let rTime = summaryById[rhs]?.updatedAt.timeIntervalSince1970 ?? 0
                if lTime != rTime { return lTime < rTime }
                return lhs < rhs
            }
        var overflow = stepsByCascadeId.count - maxSessions
        for cid in evictable where overflow > 0 {
            stepsByCascadeId.removeValue(forKey: cid)
            confirmedServerStepsByCascadeId.removeValue(forKey: cid)
            displayItemsCacheByCascadeId.removeValue(forKey: cid)
            foldedTimelineByCascadeId.removeValue(forKey: cid)
            overflow -= 1
        }
    }

    /// Responds to iOS memory warnings by dropping rebuildable embed/display caches first and
    /// trimming non-active low-value sessions across Swift `SessionStore`, `LocalProjectionStore`,
    /// and KMP `CascadeChatDomainStore` without losing Running, Waiting, Unread, or Outbox state.
    public func handleMemoryWarning() {
        resolvedEmbedCache.removeAll()
        let protected = protectedHighValueCascadeIds()
        enforceInMemoryStepBudget(maxSessions: 12)
        // Drop rebuildable display-item caches for every non-active conversation.
        for cid in Array(displayItemsCacheByCascadeId.keys) where cid != activeCascadeId {
            displayItemsCacheByCascadeId.removeValue(forKey: cid)
        }
        foldedTimelineByCascadeId = foldedTimelineByCascadeId.filter { $0.key == activeCascadeId }
        let storeRef = projectionStore
        Task(priority: .utility) {
            await storeRef.updateProtectedCascadeIds(protected)
            await storeRef.trimInMemoryCache(protectedIds: protected, maxEntries: 12)
        }
        kmpEngine?.handleMemoryPressure(levelCode: 2)
    }
}
