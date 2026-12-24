import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// State `UE07_CHAT_AND_COMPOSER`: Official Message List, 7-Segment Task Card, Face ID Command Gate & Composer (`iOS · 消息列表与输入框`).
/// Dynamically renders live `store.displayItems` (`CascadeStepCellView` / `CascadeEvidenceGroupCardView`)
/// for newly created sessions, sent messages, and live Connect-RPC streaming turns while preserving
/// exact 1:1 `UE07` showcase rendering on the `cas-rate-limiter` ESDD fixture.
public struct CascadeChatViewController: View {
    @Bindable public var store: AntigravitySessionStore
    public var onBack: (() -> Void)?
    public var onOpenSidebar: (() -> Void)?
    private struct ChatScrollLayoutSnapshot: Equatable, Sendable {
        let contentHeight: Int
        let containerHeight: Int
        let isOccluded: Bool

        static let empty = ChatScrollLayoutSnapshot(
            contentHeight: 0,
            containerHeight: 0,
            isOccluded: false
        )
    }

    /// Non-`@Observable` reference box for scroll geometry, task handles, and settle counters so
    /// high-frequency `.onScrollGeometryChange` / keyboard-animation updates never invalidate
    /// `CascadeChatViewController.body` or re-diff `ForEach(renderedItems)`.
    @MainActor
    private final class ChatScrollBookkeeping {
        var olderMessagesLoadTask: Task<Void, Never>?
        var autoScrollSettleTask: Task<Void, Never>?
        var latestScrollLayoutSnapshot: ChatScrollLayoutSnapshot = .empty
        var initialSettleSnapCount: Int = 0
        var settlingSnapCount: Int = 0
        var isSettlingAutoScroll: Bool = false
        var isForceSettlingAutoScroll: Bool = false
        #if canImport(UIKit)
        weak var attachedScrollView: UIScrollView?
        weak var timelineController: ChatTimelineViewController?
        #endif
        var isUserScrolling: Bool = false
        var isScrollPhaseIdle: Bool = true
        var isTopPaginationSentinelVisible: Bool = false
        var isAutoScrollPinnedSnapshot: Bool = true
        var hasSettledInitialScrollSnapshot: Bool = false
        var lastExplicitScrollToBottomUptime: TimeInterval = 0
        var deferredOlderLoadAction: (@MainActor () -> Void)? = nil
        var isLocalPagePrepInFlight: Bool = false
        var localPagePrepTask: Task<Void, Never>? = nil
        var localPagePrepToken: UInt64 = 0
        var isAwaitingTopReveal: Bool = false
        var topRevealToken: UInt64 = 0
        var topRevealWatcherTask: Task<Void, Never>? = nil
        var lastHistorySample: (String, TimeInterval)?
        var lastViewportHeightPts: Double = 800.0
        var lastDistanceFromBottomPts: Double = 0.0
        var lastDistanceToLocalTopPts: Double = 800.0
        var lastUnreadTrackingCascadeId: String = ""
        var lastUnreadTrackingSteps: [CascadeStep] = []

        func beginTopRevealWindow() -> UInt64 {
            topRevealWatcherTask?.cancel()
            topRevealWatcherTask = nil
            topRevealToken &+= 1
            isAwaitingTopReveal = true
            return topRevealToken
        }

        func endTopRevealWindow(token: UInt64) {
            if topRevealToken == token {
                isAwaitingTopReveal = false
                topRevealWatcherTask = nil
            }
        }

        func cancelAutoScrollSettle() {
            autoScrollSettleTask?.cancel()
            autoScrollSettleTask = nil
            isSettlingAutoScroll = false
            isForceSettlingAutoScroll = false
            settlingSnapCount = 0
        }

        func cancelAllTasks() {
            olderMessagesLoadTask?.cancel()
            olderMessagesLoadTask = nil
            localPagePrepTask?.cancel()
            localPagePrepTask = nil
            localPagePrepToken &+= 1
            isLocalPagePrepInFlight = false
            topRevealWatcherTask?.cancel()
            topRevealWatcherTask = nil
            topRevealToken &+= 1
            isAwaitingTopReveal = false
            isTopPaginationSentinelVisible = false
            deferredOlderLoadAction = nil
            cancelAutoScrollSettle()
        }

        #if canImport(UIKit)
        func haltScrollDeceleration() {
            if let timelineController {
                timelineController.haltScrollDeceleration()
                return
            }
            guard let scrollView = attachedScrollView else { return }
            if scrollView.isDecelerating || scrollView.isDragging {
                scrollView.setContentOffset(scrollView.contentOffset, animated: false)
            }
        }
        #endif
    }

    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var isTurnStopped: Bool = false
    @State private var isHistoryPageLoadSlow: Bool = false
    @State private var reconnectingReadSince: Date?

    private var activeReadTimeout: Date? {
        store.stepReadTimeoutCascadeId == store.activeCascadeId ? store.stepReadTimeoutSince : nil
    }
    @State private var backgroundCount = 0
    @State private var backgroundOwner = ""

    private var backgroundProbeKey: String {
        guard hasSettledInitialScroll, !store.isVerificationMode, store.activeSummary?.isCloud == false else { return "" }
        let summaryBgCount = store.activeSummary?.effectiveRunningBackgroundTaskCount ?? 0
        let runningCommandId = store.activeSteps.suffix(50).last(where: {
            $0.runCommand != nil && ($0.status == .inProgress || $0.status == .pending)
        })?.id
        guard summaryBgCount > 0 || runningCommandId != nil else { return "" }
        return [store.activeCascadeId, store.activeSummary?.originInstanceUuid ?? "",
                runningCommandId ?? "summary-bg-\(summaryBgCount)",
                String(store.isCascadeStreaming)].joined(separator: "|")
    }
    @State private var anchoredTopItemId: String? = nil
    @State private var anchoredHiddenPrefixCount: Int = 0
    @State private var hiddenSuffixCount: Int = 0
    @State private var lastTotalDisplayItemCount: Int = 0
    @State private var windowStateCascadeId: String = ""
    @State private var isLoadingOlderMessages: Bool = false
    @State private var isPullRefreshing: Bool = false
    @State private var isTimelineContentScrollable: Bool = true
    @State private var hasSettledInitialScroll: Bool = false
    @State private var idlePreloadedCascadeId: String? = nil
    @State private var anchoredCascadeId: String? = nil
    @State private var scrollOverlayState = ChatScrollOverlayState()
    @State private var scrollBookkeeping = ChatScrollBookkeeping()
    @Namespace private var longTextTransitionNamespace
    @State private var pendingRevertStep: CascadeStep? = nil
    @State private var inspectedArtifactURI: String? = nil
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var longTextPresentation: LongTextPresentation? = nil
    @State private var desktopOnlyLinkNotice: MarkdownDesktopOnlyLinkKind? = nil
    @State private var isRenameAlertPresented: Bool = false
    @State private var isDeleteAlertPresented: Bool = false
    @State private var renameDraftTitle: String = ""
    @State private var isHostInfoPopoverPresented: Bool = false
    @State private var didCopyHostPathInPopover: Bool = false
    @State private var topFloatingChromeHeight: CGFloat = 56
    @State private var draftState: ChatDraftUIState

    public init(
        store: AntigravitySessionStore,
        onBack: (() -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil
    ) {
        self.store = store
        self.onBack = onBack
        self.onOpenSidebar = onOpenSidebar
        let initialDraft: String
        if !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected {
            initialDraft = store.composerDraftText
        } else {
            initialDraft = store.composerDraftText.isEmpty ? "Use 1000/s instead — staging is smaller than prod." : store.composerDraftText
        }
        self._draftState = State(initialValue: ChatDraftUIState(draftText: initialDraft))
    }

    private var activeChatMentionWorkspaceUri: String {
        if let ws = activeProjectWorkspace?.workspaceUri, !ws.isEmpty {
            return ws
        }
        if let ws = store.activeSummary?.workspaceUri, !ws.isEmpty {
            return ws
        }
        return store.selectedWorkspaceUri
    }

    private var isStaticESDDFixtureView: Bool {
        store.isVerificationMode
            && !store.hasPairedBackend
            && !store.isLiveBackendConnected
            && store.activeCascadeId == "cas-rate-limiter"
            && store.activeSteps.count == 6
    }

    private var activePendingDraft: PendingDraftConversation? {
        store.activeCascadeId.isEmpty ? store.pendingDraftConversation : nil
    }

    private var activeProjectWorkspace: ProjectWorkspace? {
        if let draft = activePendingDraft {
            if AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug) {
                return nil
            }
            return store.projects.first(where: { $0.id == draft.projectSlug })
                ?? store.projects.first(where: {
                    $0.name == draft.projectSlug
                        && ($0.runtime == .cloud) == draft.isCloud
                        && (draft.isCloud
                            || draft.originInstanceUuid == nil
                            || $0.originInstanceUuid == draft.originInstanceUuid)
                })
                ?? store.projects.first(where: { $0.name == draft.projectSlug && ($0.runtime == .cloud) == draft.isCloud })
                ?? store.projects.first(where: { $0.name == draft.projectSlug })
        }
        if let summary = store.activeSummary {
            let summaryIsCloud = store.isSummaryCloudRuntime(summary)
            if AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug)
                && !summary.projectSlug.lowercased().hasPrefix("host:") {
                return nil
            }
            return store.projects.first(where: { $0.id == summary.projectSlug })
                ?? store.projects.first(where: {
                    $0.name == summary.projectSlug
                        && ($0.runtime == .cloud) == summaryIsCloud
                        && (summaryIsCloud
                            || summary.originInstanceUuid == nil
                            || $0.originInstanceUuid == summary.originInstanceUuid)
                })
                ?? store.projects.first(where: { $0.name == summary.projectSlug && ($0.runtime == .cloud) == summaryIsCloud })
                ?? store.projects.first(where: { $0.name == summary.projectSlug })
        }
        return store.selectedProject
    }

    private var isActiveSessionCloud: Bool {
        if let draft = activePendingDraft {
            return draft.isCloud
        }
        if let summary = store.activeSummary {
            return store.isSummaryCloudRuntime(summary)
        }
        return store.isActiveSessionCloud
    }

    private var isActiveSessionHostOnline: Bool {
        if isActiveSessionCloud {
            guard store.hasPairedBackend else { return true }
            guard store.isDeviceNetworkReachable else { return false }
            if store.activeHost.channel == .cloudRelay {
                return store.isCloudOnline && !store.isCloudReauthRequired
            }
            return store.isLiveBackendConnected && store.activeHost.isOnline
        }
        if !store.hasPairedBackend { return true }
        let targetUuid = activePendingDraft?.originInstanceUuid
            ?? store.activeSummary?.originInstanceUuid
            ?? activeProjectWorkspace?.originInstanceUuid
        let hostTitle = activePendingDraft?.originHostName
            ?? store.activeSummary?.originHostName
            ?? activeProjectWorkspace?.hostName
            ?? store.activeHost.hostname
        return store.isLocalHostOnline(
            instanceId: targetUuid,
            hostname: hostTitle
        )
    }

    private var isPendingDraftSendBlocked: Bool {
        guard activePendingDraft != nil else { return false }
        guard !store.isVerificationMode, (store.hasPairedBackend || store.isLiveBackendConnected) else { return false }
        return !store.isDeviceNetworkReachable || !isActiveSessionHostOnline
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    /// Spoken host name for the header subtitle. The v3 subtitle only shows `repo · branch`, so the
    /// VoiceOver label is the one place the runtime is announced: a paired Cloud chat would otherwise
    /// read as plain "Antigravity" and sound like a local host. Matches the popover's "Antigravity Cloud".
    private var activeHostAccessibilityName: String {
        let display = activeHostDisplayName
        guard isActiveSessionCloud else { return display }
        let cloudName = lang.t("Antigravity Cloud", "Antigravity 云端")
        if display == "Antigravity" { return cloudName }
        if display.hasSuffix("· Antigravity") {
            return String(display.dropLast("Antigravity".count)) + cloudName
        }
        return display
    }

    private var activeHostDisplayName: String {
        if isActiveSessionCloud {
            let base = (store.hasPairedBackend || store.isLiveBackendConnected) ? "Antigravity" : lang.t("Cloud", "云端")
            if store.hasPairedBackend && !isActiveSessionHostOnline {
                if store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting {
                    return lang.t("Connecting · \(base)", "连接中 · \(base)")
                }
                return lang.t("Offline · \(base)", "离线 · \(base)")
            }
            return base
        }
        let originUuid = activePendingDraft?.originInstanceUuid
            ?? store.activeSummary?.originInstanceUuid
            ?? activeProjectWorkspace?.originInstanceUuid
        return store.resolvedHostName(
            forInstanceUuid: originUuid,
            fallback: activePendingDraft?.originHostName
                ?? store.activeSummary?.originHostName
                ?? activeProjectWorkspace?.hostName
        )
    }

    private var effectiveHeaderHostLabel: String {
        let hostTitle = activeHostDisplayName
        if isActiveSessionCloud {
            return hostTitle
        }
        if store.hasPairedBackend && !isActiveSessionHostOnline {
            if !store.isLiveBackendConnected && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting) {
                return lang.t("Connecting · \(hostTitle)", "连接中 · \(hostTitle)")
            }
            return lang.t("Offline · \(hostTitle)", "离线 · \(hostTitle)")
        }
        return hostTitle
    }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    /// Tracks only the tail of the conversation (last step index, streaming lengths, status, waiting gate,
    /// active streaming flag, and final display item ID) so backfilling older pages at the top
    /// never triggers bogus scroll jumps.
    private var streamingFollowSignature: Int {
        let lastStep = store.activeSteps.last
        let lastStepIdx = lastStep?.stepIndex ?? -1
        let proseLen = lastStep?.plannerResponse?.response.utf16.count ?? 0
        let thoughtLen = lastStep?.plannerResponse?.thinking?.utf16.count ?? 0
        let userLen = lastStep?.userInput?.utf16.count ?? 0
        let cmdLen = lastStep?.runCommand?.outputPreview?.utf16.count ?? 0
        let statusRaw = lastStep?.status.rawValue ?? 0
        let waitingIdx = store.pendingWaitingStep?.stepIndex ?? -1
        let subagentWaitingHash = store.activeSubagentWaitingSteps.map(\.waitingInteractionKey).joined(separator: ",").hashValue
        let lastDisplayHash = store.displayItems.last?.id.hashValue ?? 0
        let streamingFlag = store.isCascadeStreamingForDisplay ? 1 : 0
        return (store.activeSteps.count &* 1_000_003)
            &+ (store.displayItems.count &* 131_071)
            &+ (lastStepIdx &* 8_191)
            &+ (proseLen &* 31)
            &+ (thoughtLen &* 7)
            &+ (userLen &* 13)
            &+ (cmdLen &* 17)
            &+ statusRaw
            &+ (waitingIdx &* 97)
            &+ (subagentWaitingHash &* 37)
            &+ (lastDisplayHash &* 29)
            &+ (streamingFlag &* 53)
    }

    /// True when the active conversation is known to have earlier server steps that have not
    /// been hydrated into memory yet (for example, when the user sends a message while history
    /// is still loading, leaving only the optimistic user step at `stepIndex > 0` in memory).
    private var isAwaitingHistoricalPrefix: Bool {
        guard !isStaticESDDFixtureView, activePendingDraft == nil else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        let steps = store.activeSteps
        let knownCount = store.activeSummary?.stepCount ?? 0
        guard knownCount > CascadeStep.coveredStepExtent(in: steps) || (steps.first?.stepIndex ?? 0) > 0 else {
            return false
        }
        if steps.isEmpty { return true }
        if CascadeStep.isHydratedTailSlice(in: steps)
            || ((steps.first?.stepIndex ?? 0) > 0
                && !steps.allSatisfy { $0.type == .userInput }
                && steps.contains(where: \.hasRenderableChatContent)) {
            return false
        }
        if (steps.first?.stepIndex ?? 0) > 0 {
            return true
        }
        return steps.allSatisfy { $0.type == .userInput }
            && !store.isCascadeStreaming
            && !store.isSendingActiveMessage
    }

    private var hasUnloadedServerHistoryPrefix: Bool {
        guard !isStaticESDDFixtureView, activePendingDraft == nil else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        guard !store.isUnsentLocalNewConversation(store.activeCascadeId) else { return false }
        let steps = store.activeSteps
        if CascadeStep.isHydratedTailSlice(in: steps) {
            return true
        }
        return (steps.first?.stepIndex ?? 0) > 0
            && !steps.allSatisfy { $0.type == .userInput }
            && steps.contains(where: \.hasRenderableChatContent)
    }

    private var isLoadingEarlierServerHistoryForActiveCascade: Bool {
        let cid = store.activeCascadeId
        guard !cid.isEmpty, let loadingCid = store.loadingEarlierHistoryCascadeId else { return false }
        return loadingCid == cid || AntigravityCloudDetector.matchesCascadeIdentifier(loadingCid, cid)
    }

    private var activeEarlierHistoryFailure: EarlierHistoryLoadFailure? {
        guard let firstStepIdx = store.activeSteps.first?.stepIndex, firstStepIdx > 0 else { return nil }
        guard let failure = store.earlierHistoryLoadFailureByCascadeId[store.activeCascadeId],
              failure.beforeStepIndex == firstStepIdx else {
            return nil
        }
        return failure
    }

    private var isActivelyConnectingForChat: Bool {
        guard activePendingDraft == nil, !isStaticESDDFixtureView else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        guard !store.isUnsentLocalNewConversation(store.activeCascadeId) else { return false }
        return !store.isLiveBackendConnected
            && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting)
    }

    private var isShowingHistoryLoadPill: Bool {
        guard !isPullRefreshing else { return false }
        guard activePendingDraft == nil, !isStaticESDDFixtureView else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        if store.isUnsentLocalNewConversation(store.activeCascadeId) {
            return false
        }
        if !store.displayItems.isEmpty && store.isSendingActiveMessage {
            return false
        }
        if isActivelyConnectingForChat || store.isSyncingLatestSteps {
            return true
        }
        if store.displayItems.isEmpty {
            return store.isLoadingInitialChat
                || store.isCascadeStreaming
        }
        if isLoadingEarlierServerHistoryForActiveCascade
            || store.activeHistoryPaginationTopState.shouldShowTopLoading {
            return false
        }
        return store.isLoadingInitialChat && (!store.isCascadeStreaming || isAwaitingHistoricalPrefix)
    }

    private var floatingHistoryLoadingPillState: (title: String, accessibilityId: String)? {
        if isPullRefreshing {
            return nil
        }
        // Strictly separate initial load, latest sync, and earlier history pagination:
        // earlier-history pagination renders exclusively in the constant-height top slot
        // (`historyTopStatusSlot`) — never in the floating pill, and never clobbering latest sync.
        if !store.displayItems.isEmpty
            && !store.isSyncingLatestSteps
            && !isActivelyConnectingForChat
            && (isLoadingEarlierServerHistoryForActiveCascade
                || store.activeHistoryPaginationTopState.shouldShowTopLoading) {
            return nil
        }
        guard isShowingHistoryLoadPill else { return nil }
        if isActivelyConnectingForChat {
            let cleanHost = effectiveHeaderHostLabel
                .replacingOccurrences(of: "Connecting · ", with: "")
                .replacingOccurrences(of: "连接中 · ", with: "")
            return (
                lang.t("Connecting to \(cleanHost)...", "正在连接 \(cleanHost)..."),
                "chat-loading-steps"
            )
        }
        if store.isSyncingLatestSteps {
            return (
                lang.t("Syncing latest messages...", "正在同步最新消息..."),
                "chat-syncing-latest-pill"
            )
        }
        if store.displayItems.isEmpty {
            if store.isFirstOpenSlowHintVisible(for: store.activeCascadeId) {
                return (
                    lang.t("Taking longer than usual...", "响应较慢，仍在加载..."),
                    "chat-loading-steps"
                )
            }
            return (
                lang.t("Loading conversation...", "正在加载对话..."),
                "chat-loading-steps"
            )
        }
        if isAwaitingHistoricalPrefix {
            return (
                lang.t("Loading older messages...", "正在加载历史消息..."),
                "chat-loading-steps"
            )
        }
        if CascadeStep.hasUnansweredLatestUserTurn(in: store.activeSteps)
            && !store.isCascadeStreaming
            && !store.isSendingActiveMessage {
            if store.isFirstOpenSlowHintVisible(for: store.activeCascadeId) {
                return (
                    lang.t("Taking longer than usual...", "响应较慢，仍在加载..."),
                    "chat-loading-steps"
                )
            }
            return (
                lang.t("Loading conversation...", "正在加载对话..."),
                "chat-loading-steps"
            )
        }
        return (
            lang.t("Syncing latest messages...", "正在同步最新消息..."),
            "chat-loading-steps"
        )
    }

    /// Resolves the unified `HistoryPaginationTopState` for the constant-height top status slot.
    private func resolvedHistoryTopPaginationState(
        allDisplayItemCount: Int,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int
    ) -> HistoryPaginationTopState {
        let cid = store.activeCascadeId
        guard !cid.isEmpty, !isStaticESDDFixtureView, activePendingDraft == nil else {
            return .idle
        }
        let storedState = store.historyPaginationTopState(for: cid)
        if storedState.phase == .loadingRemote {
            return storedState
        }
        if isLoadingEarlierServerHistoryForActiveCascade {
            return HistoryPaginationTopState(
                phase: .loadingRemote,
                isAtTopBoundary: true,
                isSilentPrefetchInFlight: false,
                isRemoteLoadInFlight: true,
                wasPromotedFromSilentPrefetch: storedState.wasPromotedFromSilentPrefetch,
                activeRequestRange: storedState.activeRequestRange
            )
        }
        if storedState.phase == .loadingLocalDelayed {
            return storedState
        }
        if hiddenPrefixCount > 0 || bufferedCachedSteps > 0 {
            return HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: storedState.isAtTopBoundary,
                isSilentPrefetchInFlight: storedState.isSilentPrefetchInFlight,
                isLocalExpandPending: storedState.isLocalExpandPending,
                localExpandStartedAtMonotonicMs: storedState.localExpandStartedAtMonotonicMs
            )
        }
        if let failure = activeEarlierHistoryFailure {
            return HistoryPaginationTopState(
                phase: .retryableError,
                isAtTopBoundary: storedState.isAtTopBoundary,
                failedBeforeStepIndex: failure.beforeStepIndex,
                errorMessage: failure.message
            )
        }
        if storedState.phase == .retryableError {
            return storedState
        }
        let stepMetrics = store.evaluateStepWindowMetrics(
            for: cid,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
        )
        let localWindow = LocalDisplayWindowMetrics(
            totalLocalDisplayItemCount: allDisplayItemCount,
            hiddenLocalPrefixItemCount: hiddenPrefixCount,
            estimatedHiddenPrefixHeightPts: 0
        )
        let canExhaust = HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps: stepMetrics,
            localWindow: localWindow,
            failedBoundary: activeEarlierHistoryFailure?.beforeStepIndex
        )
        if (!store.isDeviceNetworkReachable || store.isNetworkingSuspended) && !canExhaust {
            if hasUnloadedServerHistoryPrefix
                || !stepMetrics.missingGaps.isEmpty
                || (stepMetrics.loadedStepsNotEmpty && !stepMetrics.hasConfirmedBeginningOfHistory) {
                return HistoryPaginationTopState(
                    phase: .offlineCachedOnly,
                    isAtTopBoundary: storedState.isAtTopBoundary
                )
            }
        }
        if storedState.phase == .offlineCachedOnly && (!store.isDeviceNetworkReachable || store.isNetworkingSuspended) {
            return storedState
        }
        if canExhaust
            && allDisplayItemCount > ChatTailWindowPolicy.defaultPageSize
            && !store.isAutoScrollPinnedToBottom {
            return HistoryPaginationTopState(
                phase: .exhaustedEarliest,
                isAtTopBoundary: storedState.isAtTopBoundary
            )
        }
        return HistoryPaginationTopState(
            phase: .idle,
            isAtTopBoundary: storedState.isAtTopBoundary,
            isSilentPrefetchInFlight: storedState.isSilentPrefetchInFlight
        )
    }

    @MainActor
    private func primaryBottomScrollTargetId(
        alwaysTargetBottomAnchor: Bool
    ) -> String {
        if !alwaysTargetBottomAnchor, let waiting = store.pendingWaitingStep {
            return scrollTargetId(forWaitingStep: waiting)
        }
        guard !isStaticESDDFixtureView else {
            return "chat-bottom-anchor"
        }
        let drawnItems = store.timelineDisplayItems
        if let lastItem = drawnItems.last {
            if case .evidenceGroup(let groupId, let steps, let metadata) = lastItem {
                if store.expandedEvidenceGroupIds.contains(groupId),
                   let lastVisibleStep = steps.last(where: \.hasVisibleEvidenceRowContent) {
                    return "\(groupId)-step-\(lastVisibleStep.id)"
                }
                let hasPlan = metadata.stepPlan.map { !$0.steps.isEmpty } ?? false
                if store.isCascadeStreaming && steps.isEmpty && !hasPlan {
                    return drawnItems.dropLast().last?.id ?? "chat-bottom-anchor"
                }
            }
            return lastItem.id
        }
        return "chat-bottom-anchor"
    }

    @MainActor
    private func performBottomScrollTarget(
        scrollProxy: ScrollViewProxy,
        alwaysTargetBottomAnchor: Bool,
        useTrailingAnchor: Bool = false,
        animated: Bool = false
    ) {
        #if canImport(UIKit)
        if !isStaticESDDFixtureView, let timelineController = scrollBookkeeping.timelineController {
            let targetId: String? = (useTrailingAnchor || alwaysTargetBottomAnchor || store.pendingWaitingStep == nil)
                ? nil
                : primaryBottomScrollTargetId(alwaysTargetBottomAnchor: false)
            timelineController.scrollToBottom(targetId: targetId, animated: animated)
            return
        }
        #endif
        let targetId = useTrailingAnchor
            ? "chat-bottom-anchor"
            : primaryBottomScrollTargetId(alwaysTargetBottomAnchor: alwaysTargetBottomAnchor)
        scrollProxy.scrollTo(targetId, anchor: .bottom)
    }

    @MainActor
    private func snapToBottomEdge(
        scrollProxy: ScrollViewProxy,
        alwaysTargetBottomAnchor: Bool = false,
        useTrailingAnchor: Bool = false
    ) {
        #if canImport(UIKit)
        if !isStaticESDDFixtureView, let timelineController = scrollBookkeeping.timelineController {
            let targetId: String? = (useTrailingAnchor || alwaysTargetBottomAnchor || store.pendingWaitingStep == nil)
                ? nil
                : primaryBottomScrollTargetId(alwaysTargetBottomAnchor: false)
            timelineController.scrollToBottom(targetId: targetId, animated: false)
            return
        }
        #endif
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction) {
            performBottomScrollTarget(
                scrollProxy: scrollProxy,
                alwaysTargetBottomAnchor: alwaysTargetBottomAnchor,
                useTrailingAnchor: useTrailingAnchor
            )
        }
    }

    @MainActor
    private func settleInitialScrollToBottom(
        scrollProxy: ScrollViewProxy,
        cascadeId: String
    ) async {
        hasSettledInitialScroll = false
        scrollBookkeeping.hasSettledInitialScrollSnapshot = false
        scrollBookkeeping.initialSettleSnapCount = 0

        // IMPORTANT: Do NOT clobber `isContentOccludedBelowComposer = false` here while the
        // ScrollView is mounted — `onScrollGeometryChange(for: Bool.self)` only fires on value
        // transitions, so overwriting an already-`true` binding desynchronizes occlusion tracking.
        // `.defaultScrollAnchor(.bottom, for: .initialOffset)` already positions normal opens at
        // the bottom on Frame 0; only snap immediately when targeting a specific waiting gate,
        // otherwise yield once so SwiftUI measures before checking whether occlusion exists.
        await Task.yield()
        if !Task.isCancelled,
           store.activeCascadeId == cascadeId,
           !scrollBookkeeping.isUserScrolling,
           store.isAutoScrollPinnedToBottom,
           (scrollOverlayState.isContentOccludedBelowComposer || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded) {
            snapToBottomEdge(scrollProxy: scrollProxy)
        }

        if shouldAnimateLive {
            // Variable-height LazyVStack Markdown / TextKit / image rows can expand contentSize.height
            // across layout passes during the push transition or initial step hydration. Re-snap
            // without animation ONLY when actually occluded, exiting early once 2 consecutive
            // checks confirm flush bottom alignment, and yielding immediately if the user scrolls.
            let settleDelaysMs = [40, 100, 180, 260, 340]
            var consecutiveSettledChecks = 0
            for (idx, delayMs) in settleDelaysMs.enumerated() {
                try? await Task.sleep(for: .milliseconds(delayMs))
                guard !Task.isCancelled,
                      store.activeCascadeId == cascadeId,
                      !scrollBookkeeping.isUserScrolling,
                      store.isAutoScrollPinnedToBottom else {
                    break
                }
                let currentlyOccluded = scrollOverlayState.isContentOccludedBelowComposer
                    || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded
                if currentlyOccluded && store.pendingWaitingStep == nil {
                    consecutiveSettledChecks = 0
                    snapToBottomEdge(scrollProxy: scrollProxy)
                } else if scrollBookkeeping.latestScrollLayoutSnapshot.containerHeight > 0 {
                    consecutiveSettledChecks += 1
                    if consecutiveSettledChecks >= 2
                        && idx >= 1
                        && !store.isLoadingSteps
                        && !isAwaitingHistoricalPrefix {
                        break
                    }
                }
            }
        } else {
            // Deterministic non-animated verification / test path: yield so LazyVStack
            // tail cells measure and snap once more if occluded.
            await Task.yield()
            if !Task.isCancelled,
               store.activeCascadeId == cascadeId,
               !scrollBookkeeping.isUserScrolling,
               store.isAutoScrollPinnedToBottom,
               scrollOverlayState.isContentOccludedBelowComposer || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded {
                snapToBottomEdge(scrollProxy: scrollProxy)
            }
        }

        if !Task.isCancelled && store.activeCascadeId == cascadeId {
            if !isAwaitingHistoricalPrefix {
                anchoredCascadeId = cascadeId
            }
            if !store.displayItems.isEmpty || !store.isLoadingSteps {
                hasSettledInitialScroll = true
                scrollBookkeeping.hasSettledInitialScrollSnapshot = true
            }
        }
    }

    @MainActor
    private func loadOlderMessages(
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        currentHiddenPrefixCount: Int,
        anchorItemId: String?,
        pageSize: Int = ChatTailWindowPolicy.defaultPageSize,
        triggerDistanceFromTopPts: Double? = nil
    ) {
        guard !isPullRefreshing else { return }
        guard !scrollBookkeeping.isLocalPagePrepInFlight else { return }
        guard currentHiddenPrefixCount > 0 else { return }

        let prepStartNs = DispatchTime.now().uptimeNanoseconds
        if let triggerDistanceFromTopPts {
            store.historyPagingEngine.instrumentation.recordLocalExpandTriggered(
                distanceFromTopPts: triggerDistanceFromTopPts
            )
        }
        scrollBookkeeping.localPagePrepToken &+= 1
        let prepToken = scrollBookkeeping.localPagePrepToken
        scrollBookkeeping.isLocalPagePrepInFlight = true
        isLoadingOlderMessages = true
        scrollBookkeeping.autoScrollSettleTask?.cancel()
        scrollBookkeeping.autoScrollSettleTask = nil
        scrollBookkeeping.isSettlingAutoScroll = false
        scrollBookkeeping.isForceSettlingAutoScroll = false
        scrollBookkeeping.settlingSnapCount = 0
        scrollBookkeeping.isAutoScrollPinnedSnapshot = false
        store.isAutoScrollPinnedToBottom = false
        scrollBookkeeping.olderMessagesLoadTask?.cancel()
        scrollBookkeeping.localPagePrepTask?.cancel()

        // Separate prepare from commit: compute expanded prefix & bounded tail trim deterministically.
        // Never blocked by unrelated remote `store.isLoadingSteps`, dragging, or deceleration.
        let targetCascadeId = store.activeCascadeId
        let expanded = ChatTailWindowPolicy.expandOlderPage(
            itemIds: allItemIds,
            currentHiddenPrefixCount: currentHiddenPrefixCount,
            pageSize: pageSize
        )
        let env = store.currentPagingEnvironmentState(
            for: targetCascadeId,
            isPullRefreshing: isPullRefreshing,
            isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix
        )
        let nextHiddenSuffix = ChatTailWindowPolicy.boundedHiddenSuffixCount(
            totalItemCount: allItemIds.count,
            hiddenPrefixCount: expanded.hiddenPrefixCount,
            currentHiddenSuffixCount: hiddenSuffixCount,
            maxRenderedItems: env.maxRenderedDisplayItems,
            isPinnedToBottom: false,
            distanceFromBottomPts: scrollBookkeeping.lastDistanceFromBottomPts,
            viewportHeightPts: scrollBookkeeping.lastViewportHeightPts
        )

        let newlyRevealedCount = max(0, currentHiddenPrefixCount - expanded.hiddenPrefixCount)
        let shouldPrepOffMain = !store.isVerificationMode && newlyRevealedCount > 40
        let effectiveDistanceFromTop = triggerDistanceFromTopPts ?? scrollBookkeeping.lastDistanceToLocalTopPts
        let isAtTopBoundary = effectiveDistanceFromTop <= ChatHistoryPagingConstants.topBoundaryEpsilonPts
        _ = store.beginLocalHistoryExpand(
            cascadeId: targetCascadeId,
            isAtTopBoundary: isAtTopBoundary,
            scheduleDelayTimer: shouldPrepOffMain
        )
        let commitExpandedWindow: @MainActor () -> Void = {
            var transaction = Transaction()
            transaction.disablesAnimations = true
            withTransaction(transaction) {
                anchoredTopItemId = expanded.anchoredTopItemId
                anchoredHiddenPrefixCount = expanded.hiddenPrefixCount
                hiddenSuffixCount = nextHiddenSuffix
                lastTotalDisplayItemCount = allItemIds.count
                _ = store.completeLocalHistoryExpand(cascadeId: targetCascadeId)
            }
            let elapsedMs = Double(DispatchTime.now().uptimeNanoseconds &- prepStartNs) / 1_000_000.0
            store.historyPagingEngine.instrumentation.recordLocalPrepLatency(ms: elapsedMs)

            scrollBookkeeping.olderMessagesLoadTask = Task { @MainActor in
                await Task.yield()
                defer {
                    if scrollBookkeeping.localPagePrepToken == prepToken {
                        isLoadingOlderMessages = false
                        scrollBookkeeping.isLocalPagePrepInFlight = false
                    }
                }
                guard !Task.isCancelled,
                      scrollBookkeeping.localPagePrepToken == prepToken,
                      store.activeCascadeId == targetCascadeId else { return }
                #if canImport(UIKit)
                let usesCollectionView = !isStaticESDDFixtureView && scrollBookkeeping.timelineController != nil
                #else
                let usesCollectionView = false
                #endif
                if !usesCollectionView, let anchorItemId {
                    var snapTx = Transaction()
                    snapTx.disablesAnimations = true
                    withTransaction(snapTx) {
                        scrollProxy.scrollTo(anchorItemId, anchor: .top)
                    }
                }
            }
        }

        if shouldPrepOffMain {
            let drawnItems = store.timelineDisplayItems
            let sliceStart = min(expanded.hiddenPrefixCount, drawnItems.count)
            let itemsSlice = Array(drawnItems[sliceStart..<max(sliceStart, min(currentHiddenPrefixCount, drawnItems.count))])
            let expandedGroups = store.expandedEvidenceGroupIds
            let extraStepsByGroup = store.additionalEvidenceStepsByGroup
            let trailingId = CascadeDisplayItem.effectiveTrailingWorkItemId(in: drawnItems)
            scrollBookkeeping.localPagePrepTask = Task { @MainActor in
                // Pre-warm flattened row metadata off-main before committing window expansion.
                _ = await Task.detached(priority: .userInitiated) {
                    CascadeTimelineRow.flatten(
                        items: itemsSlice,
                        expandedEvidenceGroupIds: expandedGroups,
                        trailingDisplayItemId: trailingId,
                        additionalEvidenceStepsByGroup: extraStepsByGroup,
                        initialExpandedStepLimit: CascadeTimelineRow.defaultInitialExpandedStepLimit
                    )
                }.value
                guard !Task.isCancelled,
                      scrollBookkeeping.localPagePrepToken == prepToken,
                      store.activeCascadeId == targetCascadeId else {
                    if scrollBookkeeping.localPagePrepToken == prepToken {
                        isLoadingOlderMessages = false
                        scrollBookkeeping.isLocalPagePrepInFlight = false
                        _ = store.completeLocalHistoryExpand(cascadeId: targetCascadeId)
                    }
                    return
                }
                commitExpandedWindow()
            }
        } else {
            commitExpandedWindow()
        }
    }

    @MainActor
    private func dispatchExplicitEarlierHistoryReveal(
        cascadeId: String,
        beforeStepIndex: Int? = nil,
        pageSize: Int? = nil,
        remainingSearchSteps: Int = ChatHistoryPagingConstants.processSpanSearchBudgetSteps
    ) {
        let revealToken = scrollBookkeeping.beginTopRevealWindow()
        let initialBoundary = store.activeSteps.first?.stepIndex ?? 0
        let pagingScope = store.currentPagingScopeKey(for: cascadeId)
        let loadTask = store.requestEarlierHistoryPage(
            cascadeId: cascadeId,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: beforeStepIndex,
            pageSize: pageSize,
            applyToVisibleTimeline: true,
            remainingSearchSteps: remainingSearchSteps
        )
        guard let loadTask else {
            scrollBookkeeping.endTopRevealWindow(token: revealToken)
            return
        }
        scrollBookkeeping.topRevealWatcherTask = Task { @MainActor in
            await loadTask.value
            var boundary = initialBoundary
            var remaining = remainingSearchSteps
            // One user demand may span at most a bounded number of pages across a process-only
            // prefix so long tool-call bursts do not require repeated pulls. Silent prefetch never loops.
            for _ in 0..<ChatHistoryPagingConstants.maxProcessSpanFollowUpPages {
                guard !Task.isCancelled, scrollBookkeeping.topRevealToken == revealToken,
                      store.activeCascadeId == cascadeId, store.isAppInForegroundForPaging,
                      !store.isNetworkingSuspended,
                      (!scrollBookkeeping.isAutoScrollPinnedSnapshot || !isTimelineContentScrollable),
                      store.currentPagingScopeKey(for: cascadeId) == pagingScope,
                      store.earlierHistoryLoadFailureByCascadeId[cascadeId] == nil,
                      let start = StepWindowMetrics.processOnlyPrefix(store.activeSteps, before: boundary, remaining: remaining)
                else { break }
                remaining -= boundary - start
                boundary = start
                guard let next = store.requestEarlierHistoryPage(
                    cascadeId: cascadeId, triggerSource: .explicitTopOrRetry,
                    beforeStepIndex: start, applyToVisibleTimeline: true, remainingSearchSteps: remaining
                ) else { break }
                await next.value
            }
            // Yield once so SwiftUI resolves any newly prepended prefix before disarming reveal,
            // and always clear on failure/cancellation/no-progress so speculative prefetches never leak.
            await Task.yield()
            scrollBookkeeping.endTopRevealWindow(token: revealToken)
        }
    }

    @MainActor
    private func handleQuantizedScrollViewport(
        signals: ViewportScrollSignals,
        topContentRowId: String?,
        distanceFromBottomPts: Double,
        scrollProxy: ScrollViewProxy,
        allDisplayItems: [CascadeDisplayItem],
        allItemIds: [String],
        hiddenPrefixCount: Int,
        hasUnloadedServerHistoryPrefix: Bool
    ) {
        let targetCid = store.activeCascadeId
        guard !targetCid.isEmpty, !isStaticESDDFixtureView else { return }

        scrollBookkeeping.lastViewportHeightPts = signals.viewportHeightPts
        scrollBookkeeping.lastDistanceFromBottomPts = distanceFromBottomPts
        scrollBookkeeping.lastDistanceToLocalTopPts = signals.distanceToLocalTopPts

        // Re-expand trimmed bottom suffix smoothly when scrolling downward toward latest messages.
        if hiddenSuffixCount > 0 && distanceFromBottomPts <= signals.viewportHeightPts * 1.5 {
            var tx = Transaction()
            tx.disablesAnimations = true
            withTransaction(tx) {
                hiddenSuffixCount = ChatTailWindowPolicy.expandNewerPage(
                    currentHiddenSuffixCount: hiddenSuffixCount,
                    pageSize: ChatTailWindowPolicy.defaultPageSize
                )
            }
        }

        // O(1) mid-list fast-path: skip `evaluateStepWindowMetrics`, `currentPagingEnvironmentState`
        // (and its cloud-runtime URL checks), and paging-engine evaluation on every scroll bucket
        // when the viewport is strictly below all local/remote prefetch trigger thresholds.
        let bufferedStepsHint = store.bufferedCachedStepsAboveLoaded(for: targetCid)
        let hasRemoteOrBufferedPrefix = hasUnloadedServerHistoryPrefix || bufferedStepsHint > 0
        let safeMidListThresholdPts: Double = hasRemoteOrBufferedPrefix
            ? max(signals.viewportHeightPts * 5.6, 5_000.0)
            : max(signals.viewportHeightPts * 3.2, 2_800.0)
        let isTopStateAlreadyIdle = (store.historyPaginationTopStateByCascadeId[targetCid] ?? .idle) == .idle
        let isFastDownwardReversal = signals.upwardVelocityPtsPerSec <= ChatHistoryPagingConstants.fastDownwardReversalVelocityPtsPerSec
        let canSkipMidListPagingEval = !signals.isPullingPastTopEdge
            && hiddenSuffixCount == 0
            && signals.distanceToLocalTopPts > safeMidListThresholdPts
            && (!hasRemoteOrBufferedPrefix || (isTopStateAlreadyIdle && !isFastDownwardReversal))
        if canSkipMidListPagingEval {
            let now = ProcessInfo.processInfo.systemUptime
            let previous = scrollBookkeeping.lastHistorySample
            let canSample = previous?.0 != targetCid || now - (previous?.1 ?? 0) >= 0.1
            #if canImport(UIKit)
            if canSample, signals.distanceToLocalTopPts > 5_000, signals.upwardVelocityPtsPerSec < 0,
               !signals.isProgrammaticOrBottomSnap, signals.hasSettledInitialScroll,
               let keep = scrollBookkeeping.timelineController?.historySafetyStep() {
                scrollBookkeeping.lastHistorySample = (targetCid, now)
                store.kmpEngine?.trimHistorySubscription(cascadeId: targetCid, keepFrom: keep)
            }
            #endif
            return
        }

        let stepMetrics = store.evaluateStepWindowMetrics(
            for: targetCid,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
        )
        let bufferedSteps = stepMetrics.bufferedCachedStepsAboveLoaded
        // Convert raw cached step count to estimated visible display items using the observed
        // step-to-display-item compression ratio (typically 5x–10x on real sessions), rather than
        // treating every hidden tool/thinking step as a full 92pt message cell.
        let loadedStepCount = store.activeSteps.count
        let visibleDisplayItemCount = allDisplayItems.count
        let stepsPerDisplayItem: Double = {
            guard loadedStepCount > 0, visibleDisplayItemCount > 0 else { return 5.0 }
            return max(1.0, Double(loadedStepCount) / Double(visibleDisplayItemCount))
        }()
        let estimatedBufferedDisplayItems = Double(bufferedSteps) / stepsPerDisplayItem
        let estimatedHiddenHeight = (Double(hiddenPrefixCount) + estimatedBufferedDisplayItems)
            * ChatHistoryPagingConstants.defaultEstimatedDisplayItemHeightPts
        let localMetrics = LocalDisplayWindowMetrics(
            totalLocalDisplayItemCount: allDisplayItems.count,
            hiddenLocalPrefixItemCount: hiddenPrefixCount,
            estimatedHiddenPrefixHeightPts: estimatedHiddenHeight
        )
        let scope = store.currentPagingScopeKey(for: targetCid)
        let env = store.currentPagingEnvironmentState(
            for: targetCid,
            isPullRefreshing: isPullRefreshing,
            isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix
        )

        let decision = store.historyPagingEngine.evaluate(
            scope: scope,
            viewport: signals,
            steps: stepMetrics,
            localWindow: localMetrics,
            env: env,
            triggerSource: .scrollProgress,
            localPageSize: ChatTailWindowPolicy.defaultPageSize
        )
        store.setHistoryPaginationTopState(decision.topState, for: targetCid)

        if decision.cancelSpeculativePrefetch {
            store.cancelSpeculativeHistoryPrefetch(
                cascadeId: targetCid,
                reason: decision.cancelReason ?? "fast-downward-reversal"
            )
            scrollBookkeeping.isAwaitingTopReveal = false
        }

        // 1. Pure-local expansion (never blocked by `store.isLoadingSteps`, drag, or deceleration).
        if decision.localExpandPlan.shouldExpand {
            loadOlderMessages(
                scrollProxy: scrollProxy,
                allItemIds: allItemIds,
                currentHiddenPrefixCount: hiddenPrefixCount,
                anchorItemId: topContentRowId,
                pageSize: decision.localExpandPlan.pageSize,
                triggerDistanceFromTopPts: signals.distanceToLocalTopPts
            )
        } else if hiddenPrefixCount == 0
                    && bufferedSteps > 0
                    && signals.hasSettledInitialScroll
                    && !signals.isProgrammaticOrBottomSnap
                    && (!signals.isPinnedToBottom || signals.isPullingPastTopEdge)
                    && signals.distanceToLocalTopPts <= decision.localExpandPlan.localThresholdPts
                    && !scrollBookkeeping.isLocalPagePrepInFlight {
            // Seamlessly reveal already-prefetched contiguous range cache into active timeline (zero network wait!).
            scrollBookkeeping.localPagePrepToken &+= 1
            let prepToken = scrollBookkeeping.localPagePrepToken
            let revealToken = scrollBookkeeping.beginTopRevealWindow()
            scrollBookkeeping.isLocalPagePrepInFlight = true
            _ = store.beginLocalHistoryExpand(
                cascadeId: targetCid,
                isAtTopBoundary: signals.isAtTopBoundary,
                scheduleDelayTimer: true
            )
            scrollBookkeeping.localPagePrepTask?.cancel()
            let boundaryBeforeCacheReveal = store.activeSteps.first?.stepIndex ?? 0
            let cacheRevealScope = scope
            scrollBookkeeping.localPagePrepTask = Task { @MainActor in
                defer {
                    if scrollBookkeeping.localPagePrepToken == prepToken {
                        scrollBookkeeping.isLocalPagePrepInFlight = false
                    }
                    _ = store.completeLocalHistoryExpand(cascadeId: targetCid)
                    scrollBookkeeping.endTopRevealWindow(token: revealToken)
                }
                let revealed = await store.revealCachedEarlierHistoryPage(
                    cascadeId: targetCid,
                    maxSteps: min(ChatHistoryPagingConstants.processSpanSearchBudgetSteps, bufferedSteps)
                )
                await Task.yield()
                // If the revealed cached slice contained ONLY collapsed process/tool steps
                // (zero readable body messages, zero waiting interactions, zero gaps),
                // bridge directly into the bounded explicit reveal loop instead of stopping
                // with a silent background replenish that traps the user in repeated pulls.
                if revealed,
                   !Task.isCancelled,
                   store.activeCascadeId == targetCid,
                   store.isAppInForegroundForPaging,
                   !store.isNetworkingSuspended,
                   !store.isAutoScrollPinnedToBottom,
                   store.currentPagingScopeKey(for: targetCid) == cacheRevealScope,
                   store.earlierHistoryLoadFailureByCascadeId[targetCid] == nil,
                   let nextStart = StepWindowMetrics.processOnlyPrefix(
                       store.activeSteps,
                       before: boundaryBeforeCacheReveal,
                       remaining: ChatHistoryPagingConstants.processSpanSearchBudgetSteps
                   ) {
                    let consumed = max(0, boundaryBeforeCacheReveal - nextStart)
                    let remainingAfterCache = max(
                        1,
                        ChatHistoryPagingConstants.processSpanSearchBudgetSteps - consumed
                    )
                    scrollBookkeeping.isAutoScrollPinnedSnapshot = false
                    store.isAutoScrollPinnedToBottom = false
                    dispatchExplicitEarlierHistoryReveal(
                        cascadeId: targetCid,
                        beforeStepIndex: nextStart,
                        remainingSearchSteps: remainingAfterCache
                    )
                    return
                }
                // Conveyor-belt replenish: consuming a cached page immediately refills the next lead page in the background.
                if revealed,
                   !Task.isCancelled,
                   store.activeCascadeId == targetCid,
                   !store.isAutoScrollPinnedToBottom,
                   !store.isCascadeStreaming {
                    let followEnv = store.currentPagingEnvironmentState(
                        for: targetCid,
                        isPullRefreshing: isPullRefreshing,
                        isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix
                    )
                    let maxLead = followEnv.effectiveAdjacentPagePrefetchDepth
                    if maxLead > 0 {
                        let postSteps = store.evaluateStepWindowMetrics(
                            for: targetCid,
                            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
                        )
                        if postSteps.hasRemoteGapBeforeContiguousCache,
                           postSteps.bufferedCachedStepsAboveLoaded < (followEnv.recommendedRemotePageSteps * maxLead) {
                            store.requestEarlierHistoryPage(
                                cascadeId: targetCid,
                                triggerSource: .scrollProgress,
                                beforeStepIndex: postSteps.nextRemoteGapEndExclusive,
                                pageSize: followEnv.recommendedRemotePageSteps,
                                applyToVisibleTimeline: false
                            )
                        }
                    }
                }
            }
        }

        // Sample subscription changes only. Never delay local scroll work, promotion or explicit retry.
        let now = ProcessInfo.processInfo.systemUptime
        let previous = scrollBookkeeping.lastHistorySample
        let canSample = previous?.0 != targetCid || now - (previous?.1 ?? 0) >= 0.1
        #if canImport(UIKit)
        if canSample, signals.distanceToLocalTopPts > 5_000, signals.upwardVelocityPtsPerSec < 0,
           !signals.isProgrammaticOrBottomSnap, signals.hasSettledInitialScroll,
           let keep = scrollBookkeeping.timelineController?.historySafetyStep() {
            scrollBookkeeping.lastHistorySample = (targetCid, now)
            store.kmpEngine?.trimHistorySubscription(cascadeId: targetCid, keepFrom: keep)
        }
        #endif

        // 2. Unified remote relay dispatch (silent prefetch-to-cache, zero-duplicate in-flight promotion, or explicit load).
        switch decision.remotePrefetchPlan.action {
        case .prefetchToCache:
            guard canSample else { return }
            scrollBookkeeping.lastHistorySample = (targetCid, now)
            if let range = decision.remotePrefetchPlan.targetRange {
                store.requestEarlierHistoryPage(
                    cascadeId: targetCid,
                    triggerSource: decision.remotePrefetchPlan.triggerSource,
                    beforeStepIndex: range.endExclusive,
                    pageSize: range.length,
                    applyToVisibleTimeline: false
                )
            }
        case .adoptInFlightAsExplicit:
            scrollBookkeeping.isAutoScrollPinnedSnapshot = false
            store.isAutoScrollPinnedToBottom = false
            // The explicit entry adopts a matching in-flight task and checks the revealed page.
            dispatchExplicitEarlierHistoryReveal(
                cascadeId: targetCid, beforeStepIndex: decision.remotePrefetchPlan.targetRange?.endExclusive
            )
        case .explicitLoad:
            scrollBookkeeping.isAutoScrollPinnedSnapshot = false
            store.isAutoScrollPinnedToBottom = false
            if let range = decision.remotePrefetchPlan.targetRange {
                dispatchExplicitEarlierHistoryReveal(
                    cascadeId: targetCid,
                    beforeStepIndex: range.endExclusive,
                    pageSize: range.length
                )
            }
        case .cancelSpeculative:
            store.cancelSpeculativeHistoryPrefetch(
                cascadeId: targetCid,
                reason: decision.remotePrefetchPlan.reason
            )
        case .none:
            break
        }
    }

    @MainActor
    private func runUnifiedIdleEarlierHistoryPrefetch(
        hiddenPrefixCount: Int,
        hasUnloadedServerHistoryPrefix: Bool
    ) async {
        let targetCid = store.activeCascadeId
        guard !targetCid.isEmpty, hasSettledInitialScroll, hasUnloadedServerHistoryPrefix else { return }
        guard idlePreloadedCascadeId != targetCid else { return }

        let evaluateIdle: @MainActor () -> RemotePrefetchPlan = {
            let stepsMetrics = store.evaluateStepWindowMetrics(
                for: targetCid,
                hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
            )
            let localMetrics = LocalDisplayWindowMetrics(
                totalLocalDisplayItemCount: store.timelineDisplayItems.count,
                hiddenLocalPrefixItemCount: hiddenPrefixCount,
                estimatedHiddenPrefixHeightPts: Double(hiddenPrefixCount) * ChatHistoryPagingConstants.defaultEstimatedDisplayItemHeightPts
            )
            let viewport = ViewportScrollSignals(
                viewportHeightPts: scrollBookkeeping.lastViewportHeightPts,
                distanceToLocalTopPts: scrollBookkeeping.lastViewportHeightPts * 2.0,
                upwardVelocityPtsPerSec: 0.0,
                isPinnedToBottom: store.isAutoScrollPinnedToBottom,
                hasSettledInitialScroll: hasSettledInitialScroll
            )
            return store.historyPagingEngine.evaluate(
                scope: store.currentPagingScopeKey(for: targetCid),
                viewport: viewport,
                steps: stepsMetrics,
                localWindow: localMetrics,
                env: store.currentPagingEnvironmentState(
                    for: targetCid,
                    isPullRefreshing: isPullRefreshing,
                    isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix
                ),
                triggerSource: .postEntryIdle
            ).remotePrefetchPlan
        }

        guard evaluateIdle().action == .prefetchToCache else { return }
        try? await Task.sleep(nanoseconds: ChatHistoryPagingConstants.idlePrefetchDelayNanoseconds)
        guard !Task.isCancelled, store.activeCascadeId == targetCid else { return }
        let settledPlan = evaluateIdle()
        guard settledPlan.action == .prefetchToCache, let range = settledPlan.targetRange else { return }
        idlePreloadedCascadeId = targetCid
        store.requestEarlierHistoryPage(
            cascadeId: targetCid,
            triggerSource: .postEntryIdle,
            beforeStepIndex: range.endExclusive,
            pageSize: range.length,
            applyToVisibleTimeline: false
        )
    }

    @MainActor
    private func scrollToBottom(
        scrollProxy: ScrollViewProxy,
        forceSettle: Bool,
        preferTrailingAnchor: Bool = false
    ) {
        if forceSettle && preferTrailingAnchor {
            let nowUptime = ProcessInfo.processInfo.systemUptime
            if scrollBookkeeping.isForceSettlingAutoScroll
                && nowUptime - scrollBookkeeping.lastExplicitScrollToBottomUptime < 0.12 {
                return
            }
            scrollBookkeeping.lastExplicitScrollToBottomUptime = nowUptime
        }
        #if canImport(UIKit)
        if forceSettle {
            scrollBookkeeping.haltScrollDeceleration()
            // A tap on the button means no finger is on the list. If a drag ended without its end
            // callback (seen after the keyboard was dismissed by that drag), the stale flag would make
            // every settle pass below return early and leave the button showing above the composer.
            if let timelineController = scrollBookkeeping.timelineController,
               !timelineController.isFingerOnList {
                scrollBookkeeping.isUserScrolling = false
            }
        }
        #endif
        if forceSettle {
            scrollBookkeeping.olderMessagesLoadTask?.cancel()
            scrollBookkeeping.olderMessagesLoadTask = nil
            scrollBookkeeping.localPagePrepTask?.cancel()
            scrollBookkeeping.localPagePrepTask = nil
            scrollBookkeeping.localPagePrepToken &+= 1
            scrollBookkeeping.isLocalPagePrepInFlight = false
            scrollBookkeeping.topRevealWatcherTask?.cancel()
            scrollBookkeeping.topRevealWatcherTask = nil
            scrollBookkeeping.topRevealToken &+= 1
            scrollBookkeeping.isAwaitingTopReveal = false
            isLoadingOlderMessages = false
            if hiddenSuffixCount != 0 {
                hiddenSuffixCount = 0
            }
            store.cancelSpeculativeHistoryPrefetch(cascadeId: store.activeCascadeId, reason: "scroll-to-bottom")
            scrollBookkeeping.isAutoScrollPinnedSnapshot = true
            store.isAutoScrollPinnedToBottom = true
        } else if scrollBookkeeping.isForceSettlingAutoScroll {
            // An explicit user-send / backfill / tap-to-bottom force-settle is already running;
            // let it converge instead of stacking redundant LazyVStack scrollTo passes.
            return
        }

        let targetCascadeId = store.activeCascadeId
        scrollBookkeeping.isSettlingAutoScroll = true
        scrollBookkeeping.isForceSettlingAutoScroll = forceSettle
        scrollBookkeeping.settlingSnapCount = 0
        // Always materialize the concrete tail row inside LazyVStack first (never jump straight
        // to the external 1pt `chat-bottom-anchor` or mutate UIKit `contentOffset` directly, which
        // desyncs LazyVStack virtualization and flashes a blank viewport during history hydration).
        snapToBottomEdge(
            scrollProxy: scrollProxy,
            alwaysTargetBottomAnchor: true,
            useTrailingAnchor: false
        )

        scrollBookkeeping.autoScrollSettleTask?.cancel()
        scrollBookkeeping.autoScrollSettleTask = Task { @MainActor in
            defer {
                scrollBookkeeping.isSettlingAutoScroll = false
                scrollBookkeeping.isForceSettlingAutoScroll = false
                scrollBookkeeping.settlingSnapCount = 0
            }
            // An explicit tap gets one later pass too: a layout pass after the first two (rows that
            // finish measuring, or the keyboard frame settling) can leave the tail under the composer.
            let settleDelaysMs = (shouldAnimateLive ? [60, 180] : [20, 60]) + (forceSettle ? [300] : [])
            for (idx, delayMs) in settleDelaysMs.enumerated() {
                try? await Task.sleep(for: .milliseconds(delayMs))
                guard !Task.isCancelled,
                      store.activeCascadeId == targetCascadeId,
                      !scrollBookkeeping.isUserScrolling else { return }
                if forceSettle {
                    #if canImport(UIKit)
                    scrollBookkeeping.haltScrollDeceleration()
                    #endif
                    store.isAutoScrollPinnedToBottom = true
                } else {
                    guard store.isAutoScrollPinnedToBottom else { return }
                }
                let currentlyOccluded = scrollOverlayState.isContentOccludedBelowComposer
                    || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded
                if currentlyOccluded {
                    snapToBottomEdge(
                        scrollProxy: scrollProxy,
                        alwaysTargetBottomAnchor: true,
                        useTrailingAnchor: preferTrailingAnchor && idx > 0
                    )
                } else {
                    return
                }
            }
        }
    }

    #if canImport(UIKit)
    /// Constant-height (`44pt`) top feedback slot so toggling between `.idle`, `.loadingLocalDelayed`,
    /// `.loadingRemote`, `.retryableError`, `.offlineCachedOnly`, and `.exhaustedEarliest` NEVER
    /// inserts/deletes cells, changes cell height, shifts visible messages, or interrupts fling inertia.
    private static let topStatusSlotHeight: CGFloat = 44

    @ViewBuilder
    private func historyTopStatusSlotView(
        topState: HistoryPaginationTopState,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        showExplicitLoadEarlierPill: Bool,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        firstRenderedItemId: String?
    ) -> some View {
        ZStack {
            switch topState.phase {
            case .exhaustedEarliest:
                HStack(spacing: 8) {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline.opacity(0.6))
                        .frame(height: 0.5)
                    Text(lang.t("Reached earliest message", "已到达最早消息"))
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .fixedSize()
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline.opacity(0.6))
                        .frame(height: 0.5)
                }
                .padding(.horizontal, 12)
                .accessibilityIdentifier("chat-beginning-of-conversation")

            case .loadingLocalDelayed, .loadingRemote:
                let loadingLabel: String = (topState.phase == .loadingRemote && isHistoryPageLoadSlow)
                    ? lang.t("Slow network · Loading earlier messages...", "网络较慢，正在加载更早消息...")
                    : lang.t("Loading earlier messages...", "正在加载更早消息...")
                let accessibilityId = (topState.phase == .loadingLocalDelayed)
                    ? "btn-load-earlier-messages"
                    : "btn-load-earlier-server-history"
                HStack(spacing: 6) {
                    ProgressView()
                        .controlSize(.mini)
                        .tint(AntigravityTheme.textSecondary)
                    Text(loadingLabel)
                        .font(.system(size: 12.5, weight: .medium))
                        .lineLimit(1)
                }
                .foregroundStyle(AntigravityTheme.textSecondary)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .frame(minHeight: 30)
                .background(AntigravityTheme.surfaceElevated.opacity(0.9), in: Capsule())
                .overlay(
                    Capsule()
                        .stroke(AntigravityTheme.glassHairline.opacity(0.65), lineWidth: 0.75)
                )
                .accessibilityLabel(loadingLabel)
                .accessibilityIdentifier(accessibilityId)

            case .retryableError:
                let retryLabel = lang.t("Retry loading earlier messages", "加载失败，点击重试")
                Button {
                    scrollBookkeeping.isAutoScrollPinnedSnapshot = false
                    store.isAutoScrollPinnedToBottom = false
                    store.clearHistoryPagingFailureBoundary(for: store.activeCascadeId)
                    dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 12, weight: .medium))
                        Text(retryLabel)
                            .font(.system(size: 12.5, weight: .medium))
                            .lineLimit(1)
                    }
                    .foregroundStyle(AntigravityTheme.statusError)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .frame(minHeight: 30)
                    .background(AntigravityTheme.surfaceElevated.opacity(0.9), in: Capsule())
                    .overlay(
                        Capsule()
                            .stroke(AntigravityTheme.statusError.opacity(0.45), lineWidth: 0.75)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityLabel(retryLabel)
                .accessibilityIdentifier("btn-load-earlier-server-history")

            case .offlineCachedOnly:
                let offlineLabel = lang.t(
                    "Offline · Showing cached messages only",
                    "当前离线，仅显示已缓存消息"
                )
                HStack(spacing: 6) {
                    Image(systemName: "wifi.slash")
                        .font(.system(size: 12, weight: .medium))
                    Text(offlineLabel)
                        .font(.system(size: 12.5, weight: .medium))
                        .lineLimit(1)
                }
                .foregroundStyle(AntigravityTheme.inkMuted)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .frame(minHeight: 30)
                .background(AntigravityTheme.surfaceElevated.opacity(0.9), in: Capsule())
                .overlay(
                    Capsule()
                        .stroke(AntigravityTheme.glassHairline.opacity(0.65), lineWidth: 0.75)
                )
                .accessibilityLabel(offlineLabel)
                .accessibilityIdentifier("btn-load-earlier-server-history")

            case .idle:
                if showExplicitLoadEarlierPill {
                    let loadLabel = lang.t("Load earlier messages", "加载更早消息")
                    Button {
                        if hiddenPrefixCount > 0 {
                            loadOlderMessages(
                                scrollProxy: scrollProxy,
                                allItemIds: allItemIds,
                                currentHiddenPrefixCount: hiddenPrefixCount,
                                anchorItemId: firstRenderedItemId
                            )
                        } else {
                            scrollBookkeeping.isAutoScrollPinnedSnapshot = false
                            store.isAutoScrollPinnedToBottom = false
                            dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "arrow.up")
                                .font(.system(size: 11.5, weight: .semibold))
                            Text(loadLabel)
                                .font(.system(size: 12.5, weight: .medium))
                                .lineLimit(1)
                        }
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .frame(minHeight: 30)
                        .background(AntigravityTheme.surfaceElevated.opacity(0.9), in: Capsule())
                        .overlay(
                            Capsule()
                                .stroke(AntigravityTheme.glassHairline.opacity(0.65), lineWidth: 0.75)
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(loadLabel)
                    .accessibilityIdentifier(
                        hiddenPrefixCount > 0 ? "btn-load-earlier-messages" : "btn-load-earlier-server-history"
                    )
                } else if hiddenPrefixCount > 0 || bufferedCachedSteps > 0 {
                    Button {
                        if hiddenPrefixCount > 0 {
                            loadOlderMessages(
                                scrollProxy: scrollProxy,
                                allItemIds: allItemIds,
                                currentHiddenPrefixCount: hiddenPrefixCount,
                                anchorItemId: firstRenderedItemId
                            )
                        } else {
                            scrollBookkeeping.isAutoScrollPinnedSnapshot = false
                            store.isAutoScrollPinnedToBottom = false
                            dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
                        }
                    } label: {
                        Color.clear
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Load earlier messages", "加载更早消息"))
                    .accessibilityIdentifier("btn-load-earlier-messages")
                } else {
                    Color.clear
                        .accessibilityHidden(true)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: Self.topStatusSlotHeight)
    }

    #if canImport(UIKit)
    private func buildLiveTimelineEntries(
        renderedRows: [CascadeTimelineRow],
        activePendingWaitingStep: CascadeStep?,
        isTurnWaitingForApproval: Bool,
        allDisplayItemCount: Int,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        resolvedTopPaginationState: HistoryPaginationTopState,
        showExplicitLoadEarlierPill: Bool,
        assistantFooterEligibleStepIds: Set<String>,
        latestConversationalStepIndex: Int,
        lastUserStepIndex: Int?,
        isCurrentTargetHostOnline: Bool,
        isHeaderOffline: Bool
    ) -> (entries: [ChatTimelineEntry], inlineSubagentWaitingsCount: Int) {
        let subagentWaitings = store.activeSubagentWaitingSteps
        let dockedWaitingKey: String? = {
            guard !isTurnStopped,
                  let docked = activePendingWaitingStep,
                  docked.effectiveRequestedInteraction != nil else { return nil }
            return docked.waitingInteractionKey
        }()
        let inlineSubagentWaitings = subagentWaitings.filter {
            $0.waitingInteractionKey != dockedWaitingKey && $0.effectiveRequestedInteraction != nil
        }
        let hasExpandedEvidenceStepRow = renderedRows.contains(where: {
            if case .evidenceStepRow = $0 { return true }
            return false
        })
        var runCommandStepsByIndex: [Int: CascadeStep] = [:]
        if hasExpandedEvidenceStepRow {
            for s in store.activeSteps where s.runCommand != nil {
                runCommandStepsByIndex[s.stepIndex] = s
            }
        }
        var entries: [ChatTimelineEntry] = []
        entries.reserveCapacity(renderedRows.count + inlineSubagentWaitings.count + 6)

        // What follows the messages, known first: a reply that ends the conversation keeps the space under its actions
        // that the live line had, so the end of a turn changes no heights below the answer.
        let summaryBackgroundCount = store.activeSummary?.effectiveRunningBackgroundTaskCount ?? 0
        let probedBackgroundCount = backgroundOwner == store.activeCascadeId ? backgroundCount : 0
        let effectiveBackgroundCount = max(summaryBackgroundCount, probedBackgroundCount)
        let trailingLiveEntry = resolvedTrailingLiveRunningEntry(
            renderedRows: renderedRows,
            isHeaderOffline: isHeaderOffline,
            hasBackgroundTasksLine: effectiveBackgroundCount > 0
        )
        let queuedInlineSlots = isStaticESDDFixtureView ? [] : mappedQueuedInlineSlots()
        let showsOfflineLine = (isHeaderOffline || (reconnectingReadSince != nil && reconnectingReadSince == activeReadTimeout && store.activeFailedSend == nil))
            && activePendingDraft == nil && !isStaticESDDFixtureView
        let endsWithMessages = subagentWaitings.isEmpty
            && trailingLiveEntry == nil
            && queuedInlineSlots.isEmpty
            && !showsOfflineLine
            && effectiveBackgroundCount == 0
        var spacing = ChatRowSpacingPolicy()
        let firstStepIdx = store.activeSteps.first?.stepIndex ?? 0
        if !renderedRows.isEmpty {
            // Persistent constant-ID, constant-height (`44pt`) top status slot:
            // never inserted/removed across phase transitions -> 0pt jump & 0 inertia interruption.
            entries.append(
                .historyTopStatusSlot(
                    topState: resolvedTopPaginationState,
                    hiddenPrefixCount: hiddenPrefixCount,
                    bufferedCachedSteps: bufferedCachedSteps,
                    earlierCount: firstStepIdx,
                    showExplicitLoadEarlierPill: showExplicitLoadEarlierPill
                )
            )
        }
        let latestReplyStepId = latestAssistantReplyStepId
        for (rowIndex, row) in renderedRows.enumerated() {
            let showsActions = endsWithReplyActions(
                row,
                latestReplyStepId: latestReplyStepId,
                eligibleStepIds: assistantFooterEligibleStepIds
            )
            let spaceAbove = spacing.gap(above: row, showsActions: showsActions)
            switch row {
            case .singleStep(let step, let isTrailingItem):
                let showFooter = assistantFooterEligibleStepIds.contains(step.id)
                let isLatestReply = step.id == latestReplyStepId
                let gap = ChatRowGap(
                    top: spaceAbove,
                    bottom: showsActions && endsWithMessages && rowIndex == renderedRows.count - 1
                        ? ChatRowSpacingPolicy.lineBottom
                        : 0
                )
                let isHistoricalFork = showFooter && isLatestReply && step.stepIndex < latestConversationalStepIndex
                let isLastUserStepForFailedMatch = store.activeFailedSend != nil
                    && step.type == .userInput
                    && step.stepIndex == lastUserStepIndex
                let isAgentReplyInCurrentTurn = CascadeTimelineCompleteness.isAgentReplyBodyStep(step)
                    && (isLatestReply || lastUserStepIndex == nil || step.stepIndex > lastUserStepIndex!)
                // Scope global reachability / workspace / fork flags strictly to rows whose rendered
                // UI depends on them so reconnect ticks never trigger full-viewport `reconfigureItems`.
                let rowNeedsHostOnline = isTrailingItem
                    || step.isQueuedInOutbox
                    || step.isWaitingForUser
                    || step.isErrorMessageStep
                    || step.showsStepError
                    || isLastUserStepForFailedMatch
                let rowTargetHostOnline = rowNeedsHostOnline ? isCurrentTargetHostOnline : true
                let rowHasWorkspace = showFooter ? activeWorkspaceHasUri : false
                let rowIsForking = showFooter ? store.isForkingConversation : false
                entries.append(
                    .singleStep(
                        step: step,
                        isTrailingItem: isTrailingItem,
                        gap: gap,
                        feedback: store.feedbackKind(for: step),
                        isTargetHostOnline: rowTargetHostOnline,
                        isCloudConversation: isActiveSessionCloud,
                        hasWorkspace: rowHasWorkspace,
                        isHistoricalFork: isHistoricalFork,
                        isLastUserStepForFailedMatch: isLastUserStepForFailedMatch,
                        isForkingConversation: rowIsForking,
                        showAssistantFooter: showFooter,
                        isLatestAssistantReply: isLatestReply,
                        isAgentReplyInCurrentTurn: isAgentReplyInCurrentTurn
                    )
                )
            case .evidenceGroupHeader(
                let groupId,
                let stepCount,
                let hasActiveStep,
                let metadata,
                let currentStep,
                let isExpanded,
                let isTrailingItem
            ):
                // Waiting turns are paused for user approval: keep prior steps folded behind the
                // "Worked for" header directly above the amber "Waiting for you" row (Android parity).
                let isActivelyStreamingTrailing = isTrailingItem && store.isCascadeStreamingForDisplay && !isTurnWaitingForApproval
                entries.append(
                    .evidenceGroupHeader(
                        groupId: groupId,
                        stepCount: stepCount,
                        hasActiveStep: hasActiveStep,
                        metadata: metadata,
                        currentStep: currentStep,
                        resolvedOutcome: resolvedEvidenceOutcome(
                            metadata: metadata,
                            isTrailingItem: isTrailingItem
                        ),
                        isExpanded: isExpanded,
                        isTrailingItem: isTrailingItem,
                        isPlanExpanded: store.expandedStepPlanGroupIds.contains(groupId),
                        isActivelyStreamingTrailing: isActivelyStreamingTrailing
                    )
                )
            case .toolGroup(let key, let summary, let expanded, let position):
                entries.append(.toolGroup(key, summary, expanded, position))
            case .evidenceNoteRow(let groupId, let step, let position):
                entries.append(.evidenceNoteRow(groupId: groupId, step: step, position: position))
            case .evidenceWorkRow(let groupId, let key, let summary, let expanded, let position):
                entries.append(
                    .evidenceWorkRow(
                        groupId: groupId,
                        key: key,
                        summary: summary,
                        expanded: expanded,
                        position: position
                    )
                )
            case .evidenceStepRow(let groupId, let step, let position, let isLiveTail):
                entries.append(
                    .evidenceStepRow(
                        groupId: groupId,
                        step: step,
                        position: position,
                        isLiveTail: isLiveTail,
                        isTerminalExpanded: store.isTerminalOutputExpanded(for: step),
                        outputSource: StepDisplayPathFormatter.outputSource(for: step, stepsByIndex: runCommandStepsByIndex)
                    )
                )
            case .evidenceShowMoreRow(let groupId, let remainingCount, let position):
                entries.append(
                    .evidenceShowMoreRow(
                        groupId: groupId,
                        remainingCount: remainingCount,
                        position: position
                    )
                )
            case .evidenceLiveStatusRow(let groupId, let label, let position):
                entries.append(
                    .evidenceLiveStatusRow(
                        groupId: groupId,
                        label: label,
                        position: position
                    )
                )
            case .evidenceWaitingRow(let groupId, let step, let position):
                entries.append(
                    .evidenceWaitingRow(
                        groupId: groupId,
                        step: step,
                        position: position
                    )
                )
            }
        }
        if !subagentWaitings.isEmpty {
            entries.append(.subagentBlockedHeader(count: subagentWaitings.count))
            for subStep in inlineSubagentWaitings {
                entries.append(.subagentWaiting(subStep))
            }
            spacing.passBlock()
        }
        if let trailingLiveEntry {
            entries.append(trailingLiveEntry)
            spacing.passLine()
        }
        if !queuedInlineSlots.isEmpty {
            let captionState: QueuedInlineCaptionState = {
                if store.isEditingQueuedMessage { return .editingInPlace }
                if isHeaderOffline { return .offline(hostName: activeHostDisplayName) }
                return .online
            }()
            entries.append(
                .queuedInlineSection(
                    slots: queuedInlineSlots,
                    editingItemId: store.editingQueuedMessageId,
                    captionState: captionState,
                    topSpacing: spacing.gapAboveQueuedMessages()
                )
            )
        }
        if showsOfflineLine {
            entries.append(
                .offlineReconnecting(
                    isNoInternet: store.hasPairedBackend && !store.isDeviceNetworkReachable,
                    hostName: activeHostDisplayName,
                    lastUpdatedAt: resolvedOfflineLastUpdatedAt,
                    pendingOutboxCount: store.pendingOutboxCount,
                    isUncachedEmpty: !store.isBrandNewEmptyCascade(store.activeCascadeId) && store.activeSteps.isEmpty
                )
            )
            spacing.passBlock()
        }
        // Tasks that go on after the turn always sit last.
        if effectiveBackgroundCount > 0 {
            entries.append(.backgroundSummary(effectiveBackgroundCount, topSpacing: spacing.gapAboveTaskLine()))
        }
        return (entries, inlineSubagentWaitings.count)
    }

    /// The Copy / Fork / Good / Bad row is the last thing in this reply (`CascadeStepCellView` draws it on the same terms).
    private func endsWithReplyActions(
        _ row: CascadeTimelineRow,
        latestReplyStepId: String?,
        eligibleStepIds: Set<String>
    ) -> Bool {
        guard case .singleStep(let step, let isTrailingItem) = row,
              step.id == latestReplyStepId, eligibleStepIds.contains(step.id),
              shouldAnimateLive,
              step.type == .plannerResponse || step.type == .notifyUser,
              !step.showsStepError,
              let reply = step.plannerResponse, !reply.response.isEmpty,
              reply.referencedFiles.isEmpty, step.voiceSummary == nil else {
            return false
        }
        let isActive = (step.status == .inProgress || step.status == .pending)
            && isTrailingItem
            && store.isCascadeStreamingForDisplay
        return !isActive
    }

    private func computeTimelineRenderFingerprint(
        allDisplayItemsCount: Int,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        effectiveHiddenSuffixCount: Int,
        showExplicitLoadEarlierPill: Bool,
        resolvedTopPaginationState: HistoryPaginationTopState,
        renderedRowsCount: Int,
        isCurrentTargetHostOnline: Bool,
        isHeaderOffline: Bool,
        latestConversationalStepIndex: Int,
        lastUserStepIndex: Int?,
        assistantFooterEligibleCount: Int,
        inlineSubagentWaitingsCount: Int
    ) -> Int {
        var hasher = Hasher()
        hasher.combine(store.displayItemsRevisionByCascadeId[store.activeCascadeId] ?? 0)
        hasher.combine(store.timelineFoldGeneration)
        hasher.combine(store.timelineInteractionRevision)
        hasher.combine(store.queuedMessages.count)
        hasher.combine(store.editingQueuedMessageId)
        hasher.combine(store.unsentQueuedMessages.count)
        for tombstone in store.unsentQueuedMessages {
            hasher.combine(tombstone.id)
        }
        hasher.combine(latestAssistantReplyStepId)
        hasher.combine(allDisplayItemsCount)
        hasher.combine(hiddenPrefixCount)
        hasher.combine(bufferedCachedSteps)
        hasher.combine(effectiveHiddenSuffixCount)
        hasher.combine(hasUnloadedServerHistoryPrefix)
        hasher.combine(showExplicitLoadEarlierPill)
        hasher.combine(resolvedTopPaginationState)
        hasher.combine(activeEarlierHistoryFailure?.message)
        hasher.combine(renderedRowsCount)
        hasher.combine(store.isCascadeStreamingForDisplay)
        hasher.combine(store.isSendingActiveMessage)
        hasher.combine(store.activeTurnLatestFocus)
        hasher.combine(store.activeFailedSend != nil)
        hasher.combine(isTurnStopped)
        hasher.combine(isCurrentTargetHostOnline)
        hasher.combine(isHeaderOffline)
        hasher.combine(store.isDeviceNetworkReachable)
        hasher.combine(activeHostDisplayName)
        hasher.combine(store.pendingOutboxCount)
        hasher.combine(resolvedOfflineLastUpdatedAt.map { Int($0.timeIntervalSince1970 / 60) })
        hasher.combine(isActiveSessionCloud)
        hasher.combine(activeWorkspaceHasUri)
        hasher.combine(latestConversationalStepIndex)
        hasher.combine(lastUserStepIndex)
        hasher.combine(store.isForkingConversation)
        hasher.combine(assistantFooterEligibleCount)
        hasher.combine(store.expandedEvidenceGroupIds.count)
        hasher.combine(store.collapsedLiveEvidenceGroupIds.count)
        hasher.combine(store.additionalEvidenceStepsByGroup)
        hasher.combine(store.expandedStepPlanGroupIds.count)
        hasher.combine(backgroundCount)
        hasher.combine(store.activeSummary?.effectiveRunningBackgroundTaskCount ?? 0)
        hasher.combine(store.activeSummary?.hasRunningSubagents == true)
        hasher.combine(store.activeSummary?.isBackgroundWorking == true)
        hasher.combine(store.expandedTerminalStepIds.count)
        hasher.combine(store.collapsedFailedTerminalStepIds.count)
        hasher.combine(store.stepFeedbackByStepId.count)
        hasher.combine(inlineSubagentWaitingsCount)
        return hasher.finalize()
    }

    private func liveTimelineCollectionView(
        timelineEntries: [ChatTimelineEntry],
        timelineRenderFingerprint: Int,
        effectiveTopInset: CGFloat,
        pullToRefreshPolicy: ChatPullToRefreshPolicy,
        hiddenPrefixCount: Int,
        firstRenderedItemId: String?,
        scrollProxy: ScrollViewProxy,
        allDisplayItems: [CascadeDisplayItem],
        allItemIds: [String]
    ) -> some View {
        let liveLineEntryId: String? = timelineEntries.last(where: { entry in
            switch entry {
            case .evidenceStepRow(_, _, _, let isLiveTail, _, _):
                return isLiveTail
            case .evidenceLiveStatusRow, .evidenceWaitingRow, .trailingLiveRunning:
                return true
            case .evidenceGroupHeader(
                _, _, _, _, let currentStep, _, _, let isTrailing, _, let isActivelyStreamingTrailing
            ):
                return isTrailing && isActivelyStreamingTrailing && currentStep != nil
            default:
                return false
            }
        })?.id
        let migratedFromCascadeId = store.migratedSourceCascadeId(for: store.activeCascadeId)
        let storeRef = store
        return ChatTimelineCollectionView(
            cascadeId: store.activeCascadeId,
            migratedFromCascadeId: migratedFromCascadeId,
            selectionGeneration: store.chatSelectionGeneration,
            entries: timelineEntries,
            renderFingerprint: timelineRenderFingerprint,
            foldGeneration: store.timelineFoldGeneration,
            expandedEvidenceGroupCount: store.expandedEvidenceGroupIds.count,
            topContentInset: effectiveTopInset,
            canSupportPullToRefresh: pullToRefreshPolicy.canSupportPullToRefresh,
            isPullToRefreshEnabled: pullToRefreshPolicy.isRefreshControlEnabled,
            isCascadeStreaming: store.isCascadeStreamingForDisplay,
            isVerificationMode: !shouldAnimateLive,
            hiddenPrefixCount: hiddenPrefixCount,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex: store.activeSteps.first?.stepIndex ?? 0,
            firstRenderedItemId: firstRenderedItemId,
            liveLineItemId: liveLineEntryId,
            isAutoScrollPinnedToBottom: store.isAutoScrollPinnedToBottom,
            scrollToBottomNonce: store.userScrollToBottomNonce,
            hasSettledInitialScroll: hasSettledInitialScroll,
            onAttachController: { [weak storeRef] controller in
                controller?.onVisibilityMilestone = { [weak storeRef] id, stage in
                    storeRef?.recordChatOpenStage(stage, for: id)
                }
                controller?.onFirstReadableContent = { [weak storeRef] id in
                    storeRef?.kmpEngine?.recordChatOpenStage(cascadeId: id, stage: "readable")
                }
                scrollBookkeeping.timelineController = controller
            },
            onPullToRefresh: {
                await performPullToRefresh(hiddenPrefixCount: hiddenPrefixCount)
            },
            onOcclusionChanged: { occluded in
                scrollBookkeeping.latestScrollLayoutSnapshot = ChatScrollLayoutSnapshot(
                    contentHeight: scrollBookkeeping.latestScrollLayoutSnapshot.contentHeight,
                    containerHeight: max(1, scrollBookkeeping.latestScrollLayoutSnapshot.containerHeight),
                    isOccluded: occluded
                )
                if scrollOverlayState.isContentOccludedBelowComposer != occluded {
                    scrollOverlayState.isContentOccludedBelowComposer = occluded
                }
            },
            onScrollabilityChanged: { scrollable in
                if isTimelineContentScrollable != scrollable {
                    isTimelineContentScrollable = scrollable
                }
            },
            onLiveLineVisibilityChanged: { isVisible in
                if scrollOverlayState.isLiveLineVisible != isVisible {
                    scrollOverlayState.isLiveLineVisible = isVisible
                }
            },
            onUserScrollingChanged: { userDriving in
                scrollBookkeeping.isUserScrolling = userDriving
                store.isUiBusyForPreload = userDriving
                if userDriving {
                    scrollBookkeeping.cancelAutoScrollSettle()
                }
            },
            onAutoScrollPinnedChanged: { isPinned in
                scrollBookkeeping.isAutoScrollPinnedSnapshot = isPinned
                if isPinned {
                    scrollBookkeeping.isAwaitingTopReveal = false
                    if hiddenSuffixCount != 0 {
                        hiddenSuffixCount = 0
                    }
                }
                if store.isAutoScrollPinnedToBottom != isPinned {
                    store.isAutoScrollPinnedToBottom = isPinned
                }
                if scrollOverlayState.isPinnedToBottom != isPinned {
                    scrollOverlayState.isPinnedToBottom = isPinned
                }
                if isPinned && scrollOverlayState.unreadTailMessageCount != 0 {
                    scrollOverlayState.unreadTailMessageCount = 0
                }
            },
            onScrollViewportChanged: { signals, topContentRowId, distanceFromBottomPts in
                handleQuantizedScrollViewport(
                    signals: signals,
                    topContentRowId: topContentRowId,
                    distanceFromBottomPts: distanceFromBottomPts,
                    scrollProxy: scrollProxy,
                    allDisplayItems: allDisplayItems,
                    allItemIds: allItemIds,
                    hiddenPrefixCount: hiddenPrefixCount,
                    hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
                )
            },
            onRecordAnchorDrift: { driftPts in
                store.historyPagingEngine.instrumentation.recordAnchorDrift(pts: driftPts)
            },
            onTopStallStateChanged: { isStalled in
                let nowMs = store.historyPagingEngine.nowMonotonicMs()
                if isStalled {
                    store.historyPagingEngine.instrumentation.beginTopStallIfNeeded(nowMs: nowMs)
                } else {
                    store.historyPagingEngine.instrumentation.endTopStallIfActive(nowMs: nowMs)
                }
            },
            cellContent: { (entry: ChatTimelineEntry) in
                configuredTimelineCellView(
                    for: entry,
                    scrollProxy: scrollProxy,
                    allItemIds: allItemIds,
                    hiddenPrefixCount: hiddenPrefixCount,
                    firstRenderedItemId: firstRenderedItemId
                )
            }
        )
        .antigravitySoftTopScrollEdge(fadeHeight: 24)
    }
    #endif

    private func configuredTimelineCellView(
        for entry: ChatTimelineEntry,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        hiddenPrefixCount: Int,
        firstRenderedItemId: String?
    ) -> some View {
        timelineCellView(
            for: entry,
            scrollProxy: scrollProxy,
            allItemIds: allItemIds,
            hiddenPrefixCount: hiddenPrefixCount,
            firstRenderedItemId: firstRenderedItemId
        )
        .environment(\.antigravityInspectArtifact) { uri in
            inspectedArtifactURI = uri
        }
        .environment(\.antigravityOpenImagePreview) { presentation in
            imagePreviewPresentation = presentation
        }
        .environment(\.antigravityOpenLongText) { presentation in
            longTextPresentation = presentation
        }
        .environment(\.antigravityLongTextNamespace, longTextTransitionNamespace)
        .environment(\.antigravityShowDesktopOnlyLinkNotice) { kind in
            handleDesktopOnlyLink(kind)
        }
        // Chat cells already provide native `.contextMenu` Copy/Quote/Edit;
        // disable per-paragraph SwiftUI `.textSelection(.enabled)` so cell
        // reuse never allocates/tears down `UITextInteraction` + gesture trees.
        .environment(\.antigravityInlineTextSelectionEnabled, false)
        // `UIHostingConfiguration` cells don't inherit custom SwiftUI
        // environment, so forward the Duo profile for the 720pt readable measure.
        .antigravityReadableContentWidth()
        .environment(\.antigravityDuoLayoutProfile, duoLayout)
    }

    @ViewBuilder
    private func timelineCellView(
        for entry: ChatTimelineEntry,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        hiddenPrefixCount: Int,
        firstRenderedItemId: String?
    ) -> some View {
        switch entry {
        case .historyTopStatusSlot(let topState, let slotHiddenPrefix, let slotBufferedCached, _, let slotShowExplicitPill):
            historyTopStatusSlotView(
                topState: topState,
                hiddenPrefixCount: slotHiddenPrefix,
                bufferedCachedSteps: slotBufferedCached,
                showExplicitLoadEarlierPill: slotShowExplicitPill,
                scrollProxy: scrollProxy,
                allItemIds: allItemIds,
                firstRenderedItemId: firstRenderedItemId
            )
        case .singleStep(
            let step,
            let isTrailingItem,
            let gap,
            let currentFeedback,
            let isTargetHostOnline,
            let isCloudConversation,
            let hasWorkspace,
            let isHistoricalFork,
            let isLastUserStepForFailedMatch,
            let isForkingConversation,
            let showAssistantFooter,
            let isLatestAssistantReply,
            _
        ):
            let stepCell = CascadeStepCellView(
                store: store,
                step: step,
                isTargetHostOnline: isTargetHostOnline,
                isCloudConversation: isCloudConversation,
                isTrailingItem: isTrailingItem,
                precomputedHasWorkspace: hasWorkspace,
                precomputedIsHistoricalFork: isHistoricalFork,
                precomputedIsLastUserStep: isLastUserStepForFailedMatch,
                showAssistantFooter: showAssistantFooter,
                isLatestAssistantReply: isLatestAssistantReply,
                onRequestRevert: {
                    pendingRevertStep = step
                }
            )
            Group {
                if ChatMessageContextPreviewFormatter.isConversationalContextMenuStepType(step.type) {
                    stepCell
                        .contentShape(
                            .contextMenuPreview,
                            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        )
                        .contextMenu {
                            if step.type == .userInput {
                                let fullUserText: String = {
                                    let direct = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                                    if !direct.isEmpty { return direct }
                                    return step.userInputItems.map(\.plainText).joined().trimmingCharacters(in: .whitespacesAndNewlines)
                                }()
                                if let userText = fullUserText.isEmpty ? nil : fullUserText {
                                    Button {
                                        MarkdownClipboardHelper.copyText(userText)
                                    } label: {
                                        Label(lang.t("Copy", "复制"), systemImage: "doc.on.doc")
                                    }
                                    Button {
                                        store.restorePromptIntoComposer(
                                            promptText: userText,
                                            userInputItems: step.userInputItems,
                                            limit: LongTextDeviceThreshold.lineLimit
                                        )
                                    } label: {
                                        Label(lang.t("Edit", "编辑"), systemImage: "pencil")
                                    }
                                }
                                if store.isStepRevertible(
                                    step,
                                    isCloudConversation: isCloudConversation
                                ) {
                                    Button(role: .destructive) {
                                        pendingRevertStep = step
                                    } label: {
                                        Label(lang.t("Rewind", "回退"), systemImage: "arrow.uturn.backward")
                                    }
                                }
                            } else {
                                if let responseText = step.plannerResponse?.response, !responseText.isEmpty {
                                    Button {
                                        MarkdownClipboardHelper.copyText(responseText)
                                    } label: {
                                        Label(lang.t("Copy", "复制"), systemImage: "doc.on.doc")
                                    }
                                    Button {
                                        store.composerDraftText += (store.composerDraftText.isEmpty ? "" : "\n") + "> \(String(responseText.prefix(240)))\n"
                                    } label: {
                                        Label(lang.t("Quote in Reply", "引用回复"), systemImage: "text.quote")
                                    }
                                }
                                if showAssistantFooter,
                                   (step.type == .plannerResponse || step.type == .notifyUser),
                                   let responseText = step.plannerResponse?.response,
                                   !responseText.isEmpty,
                                   step.status != .inProgress,
                                   step.status != .pending,
                                   step.status != .error {
                                    Button {
                                        store.toggleStepFeedback(for: step, kind: .positive)
                                    } label: {
                                        Label(
                                            lang.t("Good", "赞"),
                                            systemImage: currentFeedback == .positive ? "hand.thumbsup.fill" : "hand.thumbsup"
                                        )
                                    }
                                    Button {
                                        store.toggleStepFeedback(for: step, kind: .negative)
                                    } label: {
                                        Label(
                                            lang.t("Bad", "踩"),
                                            systemImage: currentFeedback == .negative ? "hand.thumbsdown.fill" : "hand.thumbsdown"
                                        )
                                    }
                                    if store.canForkStep(
                                        step,
                                        isCloudConversation: isCloudConversation,
                                        isStepActivelyStreaming: false
                                    ) {
                                        Menu {
                                            ForEach(ForkConversationResult.availableTargets(hasWorkspace: hasWorkspace), id: \.self) { target in
                                                Button {
                                                    store.forkConversation(fromStep: step, target: target)
                                                } label: {
                                                    Label(
                                                        target == .newWorktree
                                                            ? lang.t("Fork in New Git Worktree", "在新的 Git Worktree 中分叉")
                                                            : lang.t("Fork in Current Folder", "在当前文件夹中分叉"),
                                                        systemImage: target == .newWorktree ? "arrow.triangle.branch" : "folder"
                                                    )
                                                }
                                                .disabled(isForkingConversation)
                                            }
                                        } label: {
                                            Label(
                                                lang.t("Fork", "分叉"),
                                                systemImage: "arrow.triangle.branch"
                                            )
                                        }
                                    }
                                }
                            }
                        } preview: {
                            if step.type == .userInput {
                                ChatMessageContextPreviewCard(
                                    style: .user,
                                    text: ChatMessageContextPreviewFormatter.userExcerpt(
                                        promptText: step.userInput,
                                        contextChips: step.attachedMentions,
                                        userInputItems: step.userInputItems,
                                        attachmentCount: step.attachedMedia.count,
                                        isChinese: lang == .zhHans
                                    )
                                )
                            } else {
                                ChatMessageContextPreviewCard(
                                    style: .assistant,
                                    text: ChatMessageContextPreviewFormatter.assistantExcerpt(
                                        from: step.plannerResponse?.response ?? ""
                                    )
                                )
                            }
                        }
                } else {
                    stepCell
                }
            }
            .padding(.top, gap.top)
            .padding(.bottom, gap.bottom)
            // A cell that draws nothing still needs a height, or self-sizing falls back to the estimate.
            .frame(minHeight: 1)
        case .evidenceGroupHeader(
            let groupId,
            let stepCount,
            let hasActiveStep,
            let metadata,
            let currentStep,
            let resolvedOutcome,
            let isExpanded,
            let isTrailingItem,
            let isPlanExpanded,
            let isActivelyStreamingTrailing
        ):
            let workspacePath = store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri
            CascadeEvidenceGroupHeaderView(
                groupId: groupId,
                stepCount: stepCount,
                hasActiveStep: hasActiveStep,
                metadata: metadata,
                currentStep: currentStep,
                resolvedOutcome: resolvedOutcome,
                isExpanded: isExpanded,
                isPlanExpanded: isPlanExpanded,
                isTrailingItem: isTrailingItem,
                isCascadeStreaming: isActivelyStreamingTrailing,
                shouldAnimateLive: shouldAnimateLive,
                workspacePath: workspacePath,
                turnStartedAt: isTrailingItem ? store.activeTurnStartedAt : nil,
                lang: lang,
                onToggleExpanded: {
                    scrollBookkeeping.timelineController?.holdTappedRow(groupId)
                    store.toggleEvidenceGroupExpanded(groupId: groupId)
                },
                onTogglePlanExpanded: {
                    scrollBookkeeping.timelineController?.holdTappedRow(groupId)
                    store.toggleStepPlanExpanded(groupId: groupId)
                },
                onOpenPlanReview: {
                    store.currentRoute = .planReview
                }
            )
            .equatable()
            .frame(minHeight: 1)
        case .toolGroup(let key, let summary, let expanded, let position):
            StepsRailToolGroupRowView(
                key: key,
                summary: summary,
                expanded: expanded,
                position: position,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang,
                onToggle: {
                    scrollBookkeeping.timelineController?.holdTappedRow(key)
                    store.toggleEvidenceGroupExpanded(groupId: key)
                }
            )
            .equatable()
        case .evidenceNoteRow(_, let step, _):
            StepsRailNoteRowView(step: step, store: store)
                .equatable()
        case .evidenceWorkRow(_, let key, let summary, let expanded, let position):
            StepsRailWorkRowView(
                key: key,
                summary: summary,
                expanded: expanded,
                position: position,
                lang: lang,
                onToggle: {
                    scrollBookkeeping.timelineController?.holdTappedRow(key)
                    store.toggleEvidenceGroupExpanded(groupId: key)
                }
            )
            .equatable()
        case .evidenceStepRow(let groupId, let step, let position, let isLiveTail, let isTerminalExpanded, let outputSource):
            let workspacePath = store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri
            let hostLabel: String? = {
                let origin = store.activeSummary?.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines)
                if let origin, !origin.isEmpty { return origin }
                let active = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                return active.isEmpty ? nil : active
            }()
            CascadeEvidenceStepRowView(
                groupId: groupId,
                step: step,
                outputSource: outputSource,
                position: position,
                isLiveTail: isLiveTail,
                isTerminalExpanded: isTerminalExpanded,
                turnStartedAt: nil,
                shouldAnimateLive: shouldAnimateLive,
                workspacePath: workspacePath,
                lang: lang,
                onOpenCodeAction: { ca, stepIdx in
                    let embedKind = MarkdownEmbedKind.detect(from: ca.targetFileUri)
                    if ca.isArtifactFile {
                        let lower = ca.targetFileUri.lowercased()
                        if lower.contains("plan") && lower.hasSuffix(".md") {
                            store.currentRoute = .planReview
                        } else if store.activeArtifacts.contains(where: { $0.artifactPath == ca.targetFileUri }) {
                            store.presentedSheet = .richArtifactViewer(artifactPath: ca.targetFileUri)
                        } else if embedKind.prefersRichPreviewForViewFile {
                            inspectedArtifactURI = ca.targetFileUri
                        } else {
                            store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                        }
                    } else if embedKind.isBinaryRichPreview {
                        inspectedArtifactURI = ca.targetFileUri
                    } else {
                        store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                    }
                },
                onOpenViewFile: { vf, stepIdx in
                    let embedKind = MarkdownEmbedKind.detect(from: vf.fileUri)
                    if embedKind.prefersRichPreviewForViewFile {
                        inspectedArtifactURI = vf.fileUri
                    } else {
                        store.presentedSheet = .fileDiffPreview(filePath: vf.fileUri, stepIndex: stepIdx)
                    }
                },
                onToggleTerminalOutput: { _ in
                    scrollBookkeeping.timelineController?.holdTappedRow(entry.id)
                    store.toggleTerminalOutputExpanded(for: step)
                },
                onOpenFullScreenCommand: { cmd, isRunning in
                    store.presentedSheet = .commandOutput(
                        commandLine: cmd.commandLine,
                        output: cmd.outputPreview ?? "",
                        exitCode: cmd.exitCode,
                        durationMs: cmd.durationMs,
                        hostLabel: hostLabel,
                        isRunning: isRunning
                    )
                },
                onWillToggleInlineDetail: {
                    scrollBookkeeping.timelineController?.holdTappedRow(entry.id)
                }
            )
            .equatable()
        case .evidenceShowMoreRow(let groupId, let remainingCount, let position):
            CascadeEvidenceShowMoreRowView(
                groupId: groupId,
                remainingCount: remainingCount,
                position: position,
                lang: lang,
                onShowMore: {
                    scrollBookkeeping.timelineController?.holdTappedRow(entry.id)
                    store.revealEarlierEvidenceSteps(groupId: groupId)
                }
            )
            .equatable()
        case .evidenceLiveStatusRow(let groupId, let label, let position):
            StepsRailLiveStatusRowView(
                groupId: groupId,
                label: label,
                position: position,
                turnStartedAt: store.activeTurnStartedAt,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang
            )
            .equatable()
        case .evidenceWaitingRow(let groupId, let step, let position):
            StepsRailWaitingRowView(
                groupId: groupId,
                step: step,
                position: position,
                lang: lang
            )
            .equatable()
        case .subagentBlockedHeader(let count):
            HStack(spacing: 6) {
                Circle()
                    .fill(AntigravityTheme.statusWaiting)
                    .frame(width: 7, height: 7)
                Text(
                    count == 1
                        ? lang.t("1 subagent blocked", "1 个子代理等待审批")
                        : lang.t("\(count) subagents blocked", "\(count) 个子代理等待审批")
                )
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, ChatRowSpacingPolicy.message)
            .accessibilityIdentifier("chat-subagent-blocked-header")
        case .subagentWaiting(let subStep):
            if subStep.effectiveRequestedInteraction != nil {
                let roleTitle = subStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines)
                let summaryText = subStep.displayToolSummary?.trimmingCharacters(in: .whitespacesAndNewlines)
                VStack(alignment: .leading, spacing: 3) {
                    Text(
                        (roleTitle?.isEmpty == false ? roleTitle! : nil)
                            ?? (summaryText?.isEmpty == false ? summaryText! : nil)
                            ?? lang.t("Subagent action pending approval", "子代理操作等待审批")
                    )
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(2)
                    Text(lang.t("Waiting for user input.", "等待你的确认。"))
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 4)
                .accessibilityIdentifier("row-subagent-waiting-status-\(subStep.stepIndex)")
            }
        case .backgroundSummary(let count, let topSpacing):
            ChatBackgroundTasksLineView(
                count: count,
                topSpacing: topSpacing,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang,
                onOpen: {
                    store.presentedSheet = .activityCenter(initialTab: .tasks, initialTaskId: nil)
                }
            )
            .equatable()
        case .trailingLiveRunning(let sentence, let startedAt, let showClock):
            StepsRailStandaloneLiveRowView(
                sentence: sentence,
                startedAt: showClock ? startedAt : nil,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang
            )
            .equatable()
            .accessibilityIdentifier("chat-trailing-live-running-line")
        case .offlineReconnecting(
            let isNoInternet,
            let hostName,
            let lastUpdatedAt,
            let pendingOutboxCount,
            let isUncachedEmpty
        ):
            ChatOfflineReconnectingLiveLine(
                isNoInternet: isNoInternet,
                hostDisplayName: hostName,
                lastUpdatedAt: lastUpdatedAt,
                pendingOutboxCount: pendingOutboxCount,
                isUncachedEmpty: isUncachedEmpty,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang
            )
            .padding(.top, PocketIonSpacing.s12)
        case .queuedInlineSection(let slots, let editingItemId, let captionState, let topSpacing):
            QueuedInlineBubblesView(
                slots: slots,
                editingItemId: editingItemId,
                captionState: captionState,
                lang: lang,
                onEdit: { item in
                    store.beginEditingQueuedMessage(id: item.id)
                    draftState.draftText = store.composerDraftText
                },
                onUnsend: { item in
                    store.unsendQueuedMessage(id: item.id)
                    draftState.draftText = store.composerDraftText
                },
                onSendNow: {
                    store.sendAllQueuedMessagesNow()
                },
                onReedit: { unsent in
                    store.reeditUnsentQueuedMessage(id: unsent.id)
                    draftState.draftText = store.composerDraftText
                }
            )
            .equatable()
            .padding(.top, topSpacing)
        }
    }

    private func toolGroupTitle(_ summary: ToolGroupSummary) -> String {
        var labels: [String] = []
        if summary.files > 0 {
            labels.append(lang.t(summary.files == 1 ? "Explored 1 file" : "Explored \(summary.files) files", "浏览了 \(summary.files) 个文件"))
        } else if summary.other { labels.append(lang.t("Explored", "已查看")) }
        if summary.searches > 0 {
            labels.append(lang.t(summary.searches == 1 ? "1 search" : "\(summary.searches) searches", "\(summary.searches) 次搜索"))
        }
        if summary.commands > 0 {
            let verb = labels.isEmpty ? "Ran" : "ran"
            labels.append(lang.t(verb + (summary.commands == 1 ? " command" : " commands"), "执行了命令"))
        }
        if summary.edits > 0 {
            labels.append(lang.t(labels.isEmpty ? "Edited files" : "edited files", "编辑了文件"))
        }
        return labels.joined(separator: lang.t(", ", "，"))
    }

    private func resolvedEvidenceOutcome(
        metadata: CascadeEvidenceGroupMetadata,
        isTrailingItem: Bool
    ) -> CascadeEvidenceGroupOutcome {
        if metadata.outcome != .completed {
            return metadata.outcome
        }
        guard isTrailingItem else { return .completed }
        if isTurnStopped {
            return .stopped
        }
        return store.activeTurnTerminalOutcome
    }

    private func resolvedTrailingLiveRunningEntry(
        renderedRows: [CascadeTimelineRow],
        isHeaderOffline: Bool,
        hasBackgroundTasksLine: Bool
    ) -> ChatTimelineEntry? {
        guard !isStaticESDDFixtureView else { return nil }
        let trailingEvidenceHeaderRendersLiveLine: Bool = {
            guard let lastRow = renderedRows.last(where: { if case .evidenceGroupHeader = $0 { return true }; return false }),
                  case .evidenceGroupHeader(_, _, let hasActiveStep, let metadata, let currentStep, let isExpanded, let isTrailingItem) = lastRow else {
                return false
            }
            guard isTrailingItem && store.isCascadeStreamingForDisplay else { return false }
            let hasFocus = !(metadata.latestFocus?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            return currentStep != nil || hasFocus || hasActiveStep
        }()
        let hasQueuedOutbox = store.activeSteps.contains(where: \.isQueuedInOutbox)
        guard let liveStatus = CascadeDisplayItem.resolveTrailingLiveStatus(
            in: store.displayItems,
            steps: store.activeSteps,
            isSending: store.isSendingActiveMessage,
            isCascadeStreaming: store.isCascadeStreamingForDisplay,
            isOfflineReconnecting: isHeaderOffline,
            isTurnStopped: isTurnStopped,
            hasPendingWaitingStep: store.pendingWaitingStep != nil,
            trailingEvidenceHeaderRendersLiveLine: trailingEvidenceHeaderRendersLiveLine,
            hasFailedSend: store.activeFailedSend != nil,
            hasQueuedOutbox: hasQueuedOutbox,
            hasRunningSubagents: store.activeSummary?.hasRunningSubagents == true,
            // "1 task running" already says it, at the end of the conversation.
            isBackgroundWorking: store.activeSummary?.isBackgroundWorking == true && !hasBackgroundTasksLine
        ) else {
            return nil
        }
        let isZh = (lang == .zhHans)
        let workspacePath = store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri
        let sentence: String = {
            switch liveStatus.kind {
            case .sending:
                return lang.t("Sending…", "正在发送…")
            case .working:
                return lang.t("Working…", "处理中…")
            case .thinking:
                return lang.t("Thinking…", "思考中…")
            case .focus:
                if let rawFocus = liveStatus.focusText {
                    let sanitized = StepDisplayPathFormatter.sanitizeDisplayText(
                        rawFocus,
                        workspacePath: workspacePath,
                        isChinese: isZh
                    )
                    if !sanitized.isEmpty {
                        return sanitized
                    }
                }
                return lang.t("Working…", "处理中…")
            case .subagentsRunning:
                return lang.t("Subagents running…", "子代理运行中…")
            case .backgroundWorking:
                return lang.t("Background tasks running…", "后台任务运行中…")
            }
        }()
        return .trailingLiveRunning(
            sentence: sentence,
            startedAt: liveStatus.showsClock ? store.activeTurnStartedAt : nil,
            showClock: liveStatus.showsClock
        )
    }

    private var latestAssistantReplyStepId: String? {
        store.activeSteps.last {
            ($0.type == .plannerResponse || $0.type == .notifyUser)
                && !($0.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                && $0.status != .error
        }?.id
    }

    private func mappedQueuedInlineSlots() -> [QueuedInlineSlot] {
        store.queuedChatSlots(for: store.activeCascadeId).map { slot in
            switch slot {
            case .queued(let item):
                return .queued(item)
            case .unsent(let tombstone):
                return .unsent(
                    QueuedUnsentMessage(
                        id: tombstone.id,
                        text: tombstone.text,
                        attachments: tombstone.attachments,
                        unsentAt: tombstone.unsentAt
                    )
                )
            }
        }
    }

    #endif

    private func handleDesktopOnlyLink(_ kind: MarkdownDesktopOnlyLinkKind) {
        if kind == .swarmUI {
            store.presentedSheet = .activityCenter(initialTab: .swarm, initialTaskId: nil)
        } else {
            desktopOnlyLinkNotice = kind
        }
    }

    private func runOfflineReconnectWatch() async {
        guard !store.isVerificationMode,
              !isActiveSessionCloud,
              store.hasPairedBackend,
              store.isDeviceNetworkReachable,
              !isActiveSessionHostOnline,
              activePendingDraft == nil,
              !store.isBrandNewEmptyCascade(store.activeCascadeId) else {
            return
        }
        let intervalNs: UInt64 = store.isLowPowerModeEnabled
            ? 25_000_000_000
            : 10_000_000_000
        while !Task.isCancelled
            && store.isDeviceNetworkReachable
            && !isActiveSessionHostOnline {
            if store.activeHost.channel == .cloudRelay {
                await store.refreshAvailableRelayHostsIfStale(
                    minIntervalSeconds: 8.0,
                    verifyEndToEnd: false
                )
            }
            if Task.isCancelled || isActiveSessionHostOnline {
                break
            }
            try? await Task.sleep(nanoseconds: intervalNs)
        }
    }

    private var activeWorkspaceHasUri: Bool {
        if let ws = activeProjectWorkspace?.workspaceUri,
           !ws.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if let ws = store.activeSummary?.workspaceUri,
           !ws.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        return false
    }

    private func resolveLatestStepIndices(in steps: [CascadeStep]) -> (latestConversational: Int, lastUser: Int?) {
        var latestConversational = -1
        var lastUser: Int? = nil
        for step in steps.reversed() {
            if latestConversational < 0
                && (step.type == .userInput || step.type == .plannerResponse || step.type == .notifyUser) {
                latestConversational = step.stepIndex
            }
            if lastUser == nil && step.type == .userInput {
                lastUser = step.stepIndex
            }
            if latestConversational >= 0 && lastUser != nil {
                break
            }
        }
        return (latestConversational, lastUser)
    }

    private func hasInlineFailedBubble(lastUserStepIndex: Int?) -> Bool {
        guard let failed = store.activeFailedSend else { return false }
        let trimmedFailed = failed.message.trimmingCharacters(in: .whitespacesAndNewlines)
        return store.activeSteps.contains { step in
            guard step.type == .userInput else { return false }
            if step.stepIndex == failed.stepIndex { return true }
            return step.stepIndex == lastUserStepIndex
                && !trimmedFailed.isEmpty
                && step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedFailed
        }
    }

    private func chatInlineErrorBanner(errText: String) -> some View {
        HStack(alignment: .center, spacing: 8) {
            Circle()
                .fill(AntigravityTheme.statusError)
                .frame(width: 7, height: 7)
            Text(errText)
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.statusError)
                .lineLimit(4)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 4)
            HStack(spacing: 10) {
                Button(lang.t("Retry", "重试")) {
                    if store.activeFailedSend != nil {
                        store.retryLastFailedSend()
                    } else {
                        store.stepLoadErrorText = nil
                        store.syncStepsForCascade(
                            store.activeCascadeId,
                            pollUntilIdle: true,
                            forceRefresh: true,
                            showLatestSyncIndicator: true
                        )
                    }
                }
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                .buttonStyle(.plain)
                .accessibilityIdentifier("chat-inline-error-retry")

                Button(lang.t("Dismiss", "关闭")) {
                    if store.activeFailedSend != nil {
                        store.dismissFailedSend()
                    } else {
                        store.stepLoadErrorText = nil
                    }
                }
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .buttonStyle(.plain)
                .accessibilityIdentifier("chat-inline-error-dismiss")
            }
            .fixedSize()
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, 4)
    }

    public var body: some View {
        applyChatAlertModifiers(
            applyChatToolbar(
                applyChatSheetModifiers(
                    applyChatLifecycleModifiers(chatContentColumn)
                )
            )
        )
    }

    private var activeChatMentionInstanceUuidOverride: String? {
        if let draftUuid = activePendingDraft?.originInstanceUuid, !draftUuid.isEmpty {
            return draftUuid
        }
        if let summaryUuid = store.activeSummary?.originInstanceUuid, !summaryUuid.isEmpty {
            return summaryUuid
        }
        if let projectUuid = activeProjectWorkspace?.originInstanceUuid, !projectUuid.isEmpty {
            return projectUuid
        }
        if case let .localHost(id, _) = store.selectedHostScope, !id.isEmpty {
            return id
        }
        return nil
    }

    private var chatAutocompleteOverlay: some View {
        CascadeAutocompleteOverlay(
            store: store,
            draftState: draftState,
            isActiveSessionCloud: isActiveSessionCloud,
            isNewConversation: activePendingDraft != nil,
            workspaceUri: activeChatMentionWorkspaceUri,
            instanceUuidOverride: activeChatMentionInstanceUuidOverride,
            hostDisplayName: activeHostDisplayName,
            topChromeHeight: topFloatingChromeHeight,
            lang: lang
        )
        .antigravityReadableContentWidth()
    }

    private var chatContentColumn: some View {
        // Finished turns are folded into one line of work plus the answer; `displayItems` stays the plain projection.
        let allDisplayItems = store.timelineDisplayItems
        let allItemIds = allDisplayItems.map(\.id)
        let isSameWindowCascade = windowStateCascadeId == store.activeCascadeId
        let tailWindow = ChatTailWindowPolicy.resolve(
            itemIds: allItemIds,
            anchoredTopItemId: isSameWindowCascade ? anchoredTopItemId : nil,
            anchoredHiddenPrefixCount: isSameWindowCascade ? anchoredHiddenPrefixCount : 0,
            previousTotalCount: isSameWindowCascade ? lastTotalDisplayItemCount : 0,
            pageSize: ChatTailWindowPolicy.defaultPageSize,
            disableWindowing: store.isVerificationMode && !store.isLiveBackendConnected,
            revealPrependedPrefix: !store.isAutoScrollPinnedToBottom && scrollBookkeeping.isAwaitingTopReveal
        )
        let hiddenPrefixCount = tailWindow.hiddenPrefixCount
        let effectiveHiddenSuffixCount: Int = {
            guard isSameWindowCascade, !store.isAutoScrollPinnedToBottom, hiddenSuffixCount > 0 else { return 0 }
            let availableAfterPrefix = max(0, allDisplayItems.count - hiddenPrefixCount)
            return min(hiddenSuffixCount, max(0, availableAfterPrefix - ChatTailWindowPolicy.defaultPageSize))
        }()
        let renderedItems: [CascadeDisplayItem] = {
            if hiddenPrefixCount == 0 && effectiveHiddenSuffixCount == 0 {
                return allDisplayItems
            }
            let start = min(hiddenPrefixCount, allDisplayItems.count)
            let end = max(start, allDisplayItems.count - effectiveHiddenSuffixCount)
            return Array(allDisplayItems[start..<end])
        }()
        let trailingDisplayItemId = CascadeDisplayItem.effectiveTrailingWorkItemId(in: allDisplayItems)
        let activePendingWaitingStep = store.pendingWaitingStep
        let isTurnWaitingForApproval = !isTurnStopped && activePendingWaitingStep != nil
        let bottomDockedApproval: (step: CascadeStep, req: RequestedInteraction)? = {
            guard !isStaticESDDFixtureView,
                  activePendingDraft == nil,
                  !isTurnStopped,
                  let waitingStep = activePendingWaitingStep,
                  let waitingReq = waitingStep.effectiveRequestedInteraction,
                  waitingReq.kind != .askQuestion,
                  waitingReq.kind != .elicitation else { return nil }
            return (waitingStep, waitingReq)
        }()
        let renderedRows = CascadeTimelineRow.flatten(
            items: renderedItems,
            expandedEvidenceGroupIds: store.expandedEvidenceGroupIds,
            trailingDisplayItemId: trailingDisplayItemId,
            additionalEvidenceStepsByGroup: store.additionalEvidenceStepsByGroup,
            initialExpandedStepLimit: CascadeTimelineRow.defaultInitialExpandedStepLimit,
            autoExpandTrailingRunning: false,
            trailingWaitingStep: bottomDockedApproval?.step,
            collapsedLiveEvidenceGroupIds: store.collapsedLiveEvidenceGroupIds
        )
        let stepIndices = resolveLatestStepIndices(in: store.activeSteps)
        let latestConversationalStepIndex: Int = stepIndices.latestConversational
        let lastUserStepIndex: Int? = stepIndices.lastUser
        let assistantFooterEligibleStepIds = CascadeDisplayItem.assistantFooterEligibleStepIds(
            in: allDisplayItems,
            isSessionStreaming: store.isCascadeStreamingForDisplay
        )
        let isCurrentTargetHostOnline = store.isDeviceNetworkReachable
            && isActiveSessionHostOnline
            && (isActiveSessionCloud || store.isLiveBackendConnected)
        let isHeaderOffline = store.hasPairedBackend && (!store.isDeviceNetworkReachable || !isActiveSessionHostOnline)
        let hasReadableBodyInDisplayItems = allDisplayItems.contains(where: {
            CascadeTimelineCompleteness.displayItemHasReadableBody($0)
        })
        let showExplicitLoadEarlierPill = StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
            hasReadableBody: hasReadableBodyInDisplayItems,
            visibleDisplayItemCount: renderedItems.count,
            isContentScrollable: isTimelineContentScrollable
        )
        let pullToRefreshPolicy = currentPullToRefreshPolicy(
            hiddenPrefixCount: hiddenPrefixCount,
            hasUnloadedPrefixOnShortList: hasUnloadedServerHistoryPrefix
                && (!hasReadableBodyInDisplayItems || !isTimelineContentScrollable)
        )
        let floatingPill = floatingHistoryLoadingPillState
        let activeFloatingPillModel: CascadeFloatingSyncPillModel? =
            (!isStaticESDDFixtureView && !isHeaderOffline && activePendingDraft == nil)
                ? floatingPill.map { CascadeFloatingSyncPillModel(title: $0.title, accessibilityId: $0.accessibilityId) }
                : nil
        let effectiveTopInset = max(56, topFloatingChromeHeight)

        return ZStack(alignment: .top) {
            // Avoid wrapping the chat scroll view + docked composer in a `GeometryReader`
            // with an explicit fixed frame so SwiftUI's native keyboard safe-area layout
            // tracks `.scrollDismissesKeyboard(.interactively)` smoothly frame-by-frame.
            ZStack(alignment: .bottom) {
                AntigravityDuoFoldedOverlayContainer {
                    ScrollViewReader { scrollProxy in
                ZStack(alignment: .top) {
                    if !isStaticESDDFixtureView && allDisplayItems.isEmpty {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 9) {
                                emptyOrLoadingSessionCard(isFloatingPillActive: activeFloatingPillModel != nil)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.top, effectiveTopInset + 4)
                            .padding(.bottom, 8)
                            .antigravityReadableContentWidth()
                            .background(
                                ChatScrollViewPullToRefreshBridge(
                                    isEnabled: pullToRefreshPolicy.isRefreshControlEnabled
                                ) {
                                    await performPullToRefresh(hiddenPrefixCount: hiddenPrefixCount)
                                }
                            )
                        }
                        .scrollBounceBehavior(.always, axes: .vertical)
                        .scrollDismissesKeyboard(.interactively)
                    } else {
                        Group {
                            #if canImport(UIKit)
                            if !isStaticESDDFixtureView {
                                let bufferedCachedSteps = store.bufferedCachedStepsAboveLoaded(for: store.activeCascadeId)
                                let resolvedTopPaginationState = resolvedHistoryTopPaginationState(
                                    allDisplayItemCount: allDisplayItems.count,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    bufferedCachedSteps: bufferedCachedSteps
                                )
                                let builtTimeline = buildLiveTimelineEntries(
                                    renderedRows: renderedRows,
                                    activePendingWaitingStep: activePendingWaitingStep,
                                    isTurnWaitingForApproval: isTurnWaitingForApproval,
                                    allDisplayItemCount: allDisplayItems.count,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    bufferedCachedSteps: bufferedCachedSteps,
                                    resolvedTopPaginationState: resolvedTopPaginationState,
                                    showExplicitLoadEarlierPill: showExplicitLoadEarlierPill,
                                    assistantFooterEligibleStepIds: assistantFooterEligibleStepIds,
                                    latestConversationalStepIndex: latestConversationalStepIndex,
                                    lastUserStepIndex: lastUserStepIndex,
                                    isCurrentTargetHostOnline: isCurrentTargetHostOnline,
                                    isHeaderOffline: isHeaderOffline
                                )
                                let timelineRenderFingerprint = computeTimelineRenderFingerprint(
                                    allDisplayItemsCount: allDisplayItems.count,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    bufferedCachedSteps: bufferedCachedSteps,
                                    effectiveHiddenSuffixCount: effectiveHiddenSuffixCount,
                                    showExplicitLoadEarlierPill: showExplicitLoadEarlierPill,
                                    resolvedTopPaginationState: resolvedTopPaginationState,
                                    renderedRowsCount: renderedRows.count,
                                    isCurrentTargetHostOnline: isCurrentTargetHostOnline,
                                    isHeaderOffline: isHeaderOffline,
                                    latestConversationalStepIndex: latestConversationalStepIndex,
                                    lastUserStepIndex: lastUserStepIndex,
                                    assistantFooterEligibleCount: assistantFooterEligibleStepIds.count,
                                    inlineSubagentWaitingsCount: builtTimeline.inlineSubagentWaitingsCount
                                )
                                liveTimelineCollectionView(
                                    timelineEntries: builtTimeline.entries,
                                    timelineRenderFingerprint: timelineRenderFingerprint,
                                    effectiveTopInset: effectiveTopInset,
                                    pullToRefreshPolicy: pullToRefreshPolicy,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    firstRenderedItemId: renderedItems.first?.id,
                                    scrollProxy: scrollProxy,
                                    allDisplayItems: allDisplayItems,
                                    allItemIds: allItemIds
                                )
                            } else {
                                ScrollView {
                                    VStack(alignment: .leading, spacing: 9) {
                                        staticRateLimiterShowcaseBody
                                        // The anchor is the bottom clearance itself, so scrolling to it reaches
                                        // the true end and hides the scroll arrow (else it covers Deny / Allow).
                                        Color.clear
                                            .frame(height: 64)
                                            .id("chat-bottom-anchor")
                                    }
                                    .padding(.horizontal, PocketIonSpacing.s16)
                                    .padding(.top, effectiveTopInset + 4)
                                    .antigravityReadableContentWidth()
                                }
                                .id("chat-scroll-esdd")
                                .antigravitySoftTopScrollEdge(fadeHeight: 24)
                                .scrollBounceBehavior(.always, axes: .vertical)
                                .scrollDismissesKeyboard(.interactively)
                                .antigravityTrackBottomOcclusion(
                                    isOccluded: Binding(
                                        get: { scrollOverlayState.isContentOccludedBelowComposer },
                                        set: { scrollOverlayState.isContentOccludedBelowComposer = $0 }
                                    ),
                                    isUserScrolling: Binding(
                                        get: { scrollBookkeeping.isUserScrolling },
                                        set: { scrollBookkeeping.isUserScrolling = $0 }
                                    )
                                ) { isPinned in
                                    scrollBookkeeping.isAutoScrollPinnedSnapshot = isPinned
                                    if store.isAutoScrollPinnedToBottom != isPinned {
                                        store.isAutoScrollPinnedToBottom = isPinned
                                    }
                                    if scrollOverlayState.isPinnedToBottom != isPinned {
                                        scrollOverlayState.isPinnedToBottom = isPinned
                                    }
                                }
                            }
                            #else
                            ScrollView {
                                VStack(alignment: .leading, spacing: 9) {
                                    staticRateLimiterShowcaseBody
                                    Color.clear
                                        .frame(height: 1)
                                        .id("chat-bottom-anchor")
                                }
                                .padding(.horizontal, PocketIonSpacing.s16)
                                .padding(.vertical, 8)
                                .antigravityReadableContentWidth()
                            }
                            .id(isStaticESDDFixtureView ? "chat-scroll-esdd" : "chat-scroll-\(store.activeCascadeId)")
                            #endif
                        }
                        .onAppear {
                            windowStateCascadeId = store.activeCascadeId
                            anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                            anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                            lastTotalDisplayItemCount = allDisplayItems.count
                            if isStaticESDDFixtureView {
                                scrollProxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                                DispatchQueue.main.async {
                                    scrollProxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                                }
                            }
                        }
                        .task(id: store.activeCascadeId) {
                            guard !isStaticESDDFixtureView else { return }
                            let targetCascadeId = store.activeCascadeId
                            if let anchored = anchoredCascadeId,
                               store.isInPlaceCascadeMigration(from: anchored, to: targetCascadeId) {
                                anchoredCascadeId = targetCascadeId
                                if !hasSettledInitialScroll {
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }
                            guard anchoredCascadeId != targetCascadeId else {
                                if !hasSettledInitialScroll {
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }
                            await settleInitialScrollToBottom(
                                scrollProxy: scrollProxy,
                                cascadeId: targetCascadeId
                            )
                        }
                        .onChange(of: store.userScrollToBottomNonce) { _, _ in
                            guard !isStaticESDDFixtureView else { return }
                            windowStateCascadeId = store.activeCascadeId
                            anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                            anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                            lastTotalDisplayItemCount = allDisplayItems.count
                            scrollToBottom(
                                scrollProxy: scrollProxy,
                                forceSettle: true
                            )
                        }
                        .onChange(of: streamingFollowSignature) { _, _ in
                            let currentCascadeId = store.activeCascadeId
                            let currentSteps = store.activeSteps
                            let isSameUnreadCascade = !currentCascadeId.isEmpty
                                && (scrollBookkeeping.lastUnreadTrackingCascadeId == currentCascadeId
                                    || store.isInPlaceCascadeMigration(
                                        from: scrollBookkeeping.lastUnreadTrackingCascadeId,
                                        to: currentCascadeId
                                    ))
                            if !isStaticESDDFixtureView && isSameUnreadCascade {
                                let unreadDelta = ChatUnreadTailCounter.computeUnreadTailDelta(
                                    previousSteps: scrollBookkeeping.lastUnreadTrackingSteps,
                                    newSteps: currentSteps,
                                    isPinnedToBottom: store.isAutoScrollPinnedToBottom,
                                    isSameCascade: true
                                )
                                if unreadDelta > 0 {
                                    scrollOverlayState.unreadTailMessageCount = min(
                                        99,
                                        scrollOverlayState.unreadTailMessageCount + unreadDelta
                                    )
                                }
                            } else if !isSameUnreadCascade {
                                scrollOverlayState.unreadTailMessageCount = 0
                            }
                            scrollBookkeeping.lastUnreadTrackingCascadeId = currentCascadeId
                            scrollBookkeeping.lastUnreadTrackingSteps = currentSteps

                            let didBackfillHistoryPrepend = tailWindow.didBackfillHistoryPrepend
                            let didGrowTotalCount = allDisplayItems.count > lastTotalDisplayItemCount
                            windowStateCascadeId = store.activeCascadeId
                            anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                            anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                            lastTotalDisplayItemCount = allDisplayItems.count

                            guard !isStaticESDDFixtureView,
                                  !scrollBookkeeping.isUserScrolling,
                                  store.isAutoScrollPinnedToBottom else { return }

                            if didBackfillHistoryPrepend {
                                // Historical messages arrived above a freshly sent optimistic message
                                // (e.g. 1 -> 60+ items). Cancel any spurious top pagination and snap
                                // directly to the bottom without animation so LazyVStack materializes
                                // the tail cleanly instead of overshooting into a blank viewport.
                                scrollBookkeeping.olderMessagesLoadTask?.cancel()
                                scrollBookkeeping.olderMessagesLoadTask = nil
                                isLoadingOlderMessages = false
                                scrollToBottom(
                                    scrollProxy: scrollProxy,
                                    forceSettle: true
                                )
                                if !isAwaitingHistoricalPrefix {
                                    anchoredCascadeId = store.activeCascadeId
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }

                            guard !isLoadingOlderMessages else { return }
                            if !hasSettledInitialScroll {
                                // Steps arrived/updated while initial entry scroll is still settling
                                // (e.g. fresh server sync replacing cached steps). Only snap when
                                // occluded or new items were added so unchanged idle syncs never flash.
                                if didGrowTotalCount
                                    || store.isCascadeStreaming
                                    || scrollOverlayState.isContentOccludedBelowComposer
                                    || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded {
                                    snapToBottomEdge(scrollProxy: scrollProxy)
                                }
                                if !isAwaitingHistoricalPrefix && !store.isLoadingSteps {
                                    anchoredCascadeId = store.activeCascadeId
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }
                            if !store.isCascadeStreaming
                                && !didGrowTotalCount
                                && !scrollOverlayState.isContentOccludedBelowComposer
                                && !scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded {
                                // Already flush at the bottom on an idle sync update; skip redundant scroll.
                                return
                            }
                            scrollToBottom(
                                scrollProxy: scrollProxy,
                                forceSettle: false
                            )
                        }
                        .onDisappear {
                            scrollBookkeeping.cancelAutoScrollSettle()
                        }
                        .onChange(of: store.isCascadeStreaming) { wasStreaming, nowStreaming in
                            if wasStreaming && !nowStreaming {
                                store.flushNextQueuedMessageIfIdle()
                            }
                        }
                        .onChange(of: store.isLiveBackendConnected) { _, connected in
                            if connected && !store.isCascadeStreaming {
                                store.flushNextQueuedMessageIfIdle()
                            }
                        }
                        .onAppear {
                            if !store.isCascadeStreaming {
                                store.flushNextQueuedMessageIfIdle()
                            }
                        }
                        .task(id: "\(store.activeCascadeId)|\(hasSettledInitialScroll)|\(hasUnloadedServerHistoryPrefix)|\(store.isCascadeStreaming)") {
                            await runUnifiedIdleEarlierHistoryPrefetch(
                                hiddenPrefixCount: hiddenPrefixCount,
                                hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
                            )
                        }
                    }

                }
                .antigravityDismissKeyboardOnTap(
                    isEnabled: !draftState.isAutocompletePopupVisible
                )
                .modifier(
                    CascadeScrollToBottomOverlayHost(
                        overlayState: scrollOverlayState,
                        isBaseEligible: isStaticESDDFixtureView || hasSettledInitialScroll,
                        hasItems: isStaticESDDFixtureView || !allDisplayItems.isEmpty,
                        isChinese: lang == .zhHans,
                        accessibilityLabel: lang.t("Scroll to bottom", "滚动到底部"),
                        isAnimated: shouldAnimateLive
                    ) {
                        scrollOverlayState.unreadTailMessageCount = 0
                        scrollBookkeeping.deferredOlderLoadAction = nil
                        if isStaticESDDFixtureView {
                            scrollProxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                        } else {
                            scrollToBottom(
                                scrollProxy: scrollProxy,
                                forceSettle: true,
                                preferTrailingAnchor: true
                            )
                        }
                    }
                )
                .environment(\.antigravityInspectArtifact) { uri in
                    inspectedArtifactURI = uri
                }
                .environment(\.antigravityOpenImagePreview) { presentation in
                    imagePreviewPresentation = presentation
                }
                .environment(\.antigravityOpenLongText) { presentation in
                    longTextPresentation = presentation
                }
                .environment(\.antigravityLongTextNamespace, longTextTransitionNamespace)
                .environment(\.antigravityShowDesktopOnlyLinkNotice) { kind in
                    handleDesktopOnlyLink(kind)
                }

                let hasInlineFailedBubble: Bool = {
                    guard let failed = store.activeFailedSend else { return false }
                    let trimmedFailed = failed.message.trimmingCharacters(in: .whitespacesAndNewlines)
                    return store.activeSteps.contains { step in
                        step.type == .userInput && (
                            step.stepIndex == failed.stepIndex
                                || (!trimmedFailed.isEmpty
                                    && step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedFailed)
                        )
                    }
                }()
                if store.isForkingConversation {
                    let progressText: String = {
                        switch store.forkProgressTarget {
                        case .newWorktree:
                            return lang.t(
                                "Creating git worktree for the forked conversation...",
                                "正在为分叉对话创建 Git Worktree…"
                            )
                        case .newWorkspace:
                            return lang.t(
                                "Creating workspace for the forked conversation...",
                                "正在为分叉对话创建工作区…"
                            )
                        default:
                            return lang.t(
                                "Creating the forked conversation...",
                                "正在创建分叉对话…"
                            )
                        }
                    }()
                    HStack(alignment: .center, spacing: 8) {
                        ProgressView()
                            .controlSize(.small)
                            .tint(AntigravityTheme.accentPeriwinkle)
                        Text(progressText)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        Spacer(minLength: 4)
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.bottom, 6)
                    .accessibilityIdentifier("chat-fork-progress-banner")
                }

                if !isStaticESDDFixtureView {
                    ChatDesktopCompatBannerSection(
                        store: store,
                        lang: lang
                    )
                }

                if let forkWarning = store.forkWarningBannerText, !forkWarning.isEmpty {
                    HStack(alignment: .center, spacing: 8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(forkWarning)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 4)
                        Button(lang.t("Dismiss", "关闭")) {
                            store.dismissForkWarning()
                        }
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("chat-fork-warning-dismiss")
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.statusWaiting.opacity(0.4), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.bottom, 6)
                    .accessibilityIdentifier("chat-fork-warning-banner")
                }

                let hasInlineDockedApprovalFailure = !isStaticESDDFixtureView
                    && store.pendingWaitingStep.flatMap { store.approvalFailureMessage(for: $0) } != nil
                let shouldHideDuplicateApprovalBanner = hasInlineDockedApprovalFailure
                    && (store.stepLoadErrorText?.hasPrefix("Approval failed:") == true)
                if !allDisplayItems.isEmpty, !hasInlineFailedBubble, !shouldHideDuplicateApprovalBanner, let errText = store.stepLoadErrorText {
                    HStack(alignment: .center, spacing: 8) {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 7, height: 7)
                        Text(errText)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 4)
                        HStack(spacing: 10) {
                            Button(lang.t("Retry", "重试")) {
                                if store.activeFailedSend != nil {
                                    store.retryLastFailedSend()
                                } else {
                                    store.stepLoadErrorText = nil
                                    store.syncStepsForCascade(
                                        store.activeCascadeId,
                                        pollUntilIdle: true,
                                        forceRefresh: true,
                                        showLatestSyncIndicator: true
                                    )
                                }
                            }
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("chat-inline-error-retry")

                            Button(lang.t("Dismiss", "关闭")) {
                                if store.activeFailedSend != nil {
                                    store.dismissFailedSend()
                                } else {
                                    store.stepLoadErrorText = nil
                                }
                            }
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("chat-inline-error-dismiss")
                        }
                        .fixedSize()
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, 4)
                }
            }
                } overlay: {
                        // Docked Bottom Area (UE v3 Simple):
                        // One surface above the composer (approval OR agent question, one at a time with "1 of N").
                        let pendingAsks = store.pendingWaitingSteps(for: store.activeCascadeId)
                        let pendingAskTotal = max(1, pendingAsks.count)
                        let pendingAskQueueCountLabel: String? = pendingAskTotal > 1
                            ? lang.t("1 of \(pendingAskTotal)", "1 / \(pendingAskTotal)")
                            : nil
                        let bottomDockedQuestionStep: CascadeStep? = {
                            guard !isStaticESDDFixtureView,
                                  activePendingDraft == nil,
                                  !isTurnStopped,
                                  bottomDockedApproval == nil else { return nil }
                            return V3DockedQuestionPanelView.activeQuestionStep(in: store)
                        }()
                        VStack(spacing: PocketIonSpacing.s8) {
                            if let approval = bottomDockedApproval {
                                StepInlineApprovalCardView(
                                    store: store,
                                    step: approval.step,
                                    requested: approval.req,
                                    presentationStyle: .docked,
                                    pendingAskIndex: 1,
                                    pendingAskTotal: pendingAskTotal
                                )
                                .padding(.horizontal, PocketIonSpacing.s16)
                                .padding(.top, 4)
                                .antigravityReadableContentWidth()
                                .layoutPriority(1)
                                .transition(.move(edge: .bottom).combined(with: .opacity))
                            } else if let questionStep = bottomDockedQuestionStep {
                                V3DockedQuestionPanelView(
                                    store: store,
                                    stepIndex: questionStep.stepIndex,
                                    queueCountLabel: pendingAskQueueCountLabel
                                )
                                .padding(.horizontal, PocketIonSpacing.s16)
                                .padding(.top, 4)
                                .antigravityReadableContentWidth()
                                .layoutPriority(1)
                                .transition(.move(edge: .bottom).combined(with: .opacity))
                            }

                            // Docked Bottom Composer (isolated in child view so typing never invalidates the message list)
                            CascadeComposerDockSection(
                                store: store,
                                draftState: draftState,
                                isActiveSessionCloud: isActiveSessionCloud,
                                isHostOffline: isHeaderOffline,
                                isSendBlocked: isPendingDraftSendBlocked,
                                isWaitingForApproval: bottomDockedApproval != nil,
                                isWaitingForQuestion: bottomDockedQuestionStep != nil,
                                persistsDraftToStore: !isStaticESDDFixtureView
                            ) {
                                if let draft = activePendingDraft {
                                    CascadeDraftTargetSelectorBarView(
                                        store: store,
                                        draft: draft,
                                        activeProjectWorkspaceName: activeProjectWorkspace?.name,
                                        activeHostDisplayName: activeHostDisplayName,
                                        isPendingDraftSendBlocked: isPendingDraftSendBlocked
                                    )
                                    .padding(.horizontal, PocketIonSpacing.s16)
                                    .padding(.top, PocketIonSpacing.s10)
                                    .padding(.bottom, PocketIonSpacing.s8)
                                }
                            }
                            .antigravityReadableContentWidth()
                        }
                    }

                    CascadeAutocompleteOverlay(
                        store: store,
                        draftState: draftState,
                        isActiveSessionCloud: isActiveSessionCloud,
                        isNewConversation: activePendingDraft != nil,
                        workspaceUri: activeChatMentionWorkspaceUri,
                        instanceUuidOverride: activeChatMentionInstanceUuidOverride,
                        hostDisplayName: activeHostDisplayName,
                        topChromeHeight: topFloatingChromeHeight,
                        lang: lang
                    )
                    .antigravityReadableContentWidth()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                guard newHeight > 1 else { return }
                draftState.latestChatBodyHeight = newHeight
                if draftState.isAutocompletePopupVisible,
                   abs(draftState.chatBodyHeight - newHeight) > 1 {
                    draftState.chatBodyHeight = newHeight
                }
            }

            // Floating Liquid Glass Top Bar over soft top canvas backdrop (v3 Simple: no top status strip in any state)
            VStack(spacing: PocketIonSpacing.s8) {
                chatTopNavigationBar
                    .antigravityDismissKeyboardOnTap()
                    .padding(.bottom, PocketIonSpacing.s6)
                    .antigravityTopChromeBackdrop(fadeHeight: 20)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                        if newHeight > 1, abs(topFloatingChromeHeight - newHeight) > 1 {
                            topFloatingChromeHeight = newHeight
                        }
                    }

                CascadeFloatingSyncPillHost(
                    pill: activeFloatingPillModel,
                    hasVisibleContent: !allDisplayItems.isEmpty,
                    isVerificationMode: !shouldAnimateLive,
                    isAnimated: shouldAnimateLive
                )
                .id(store.activeCascadeId)
            }
        }
        .background(AntigravityTheme.canvasObsidian)
    }

    private func applyChatLifecycleModifiers<Content: View>(_ content: Content) -> some View {
        content
            .task(id: activeReadTimeout) {
                reconnectingReadSince = nil
                guard let since = activeReadTimeout else { return }
                do {
                    try await Task.sleep(for: .seconds(max(0, 10 + since.timeIntervalSinceNow)))
                    try Task.checkCancellation()
                    reconnectingReadSince = since
                } catch { return }
            }
            .task(id: backgroundProbeKey) {
                let key = backgroundProbeKey
                backgroundCount = 0
                guard !key.isEmpty else { return }
                do {
                    try await Task.sleep(for: .milliseconds(600))
                    let tasks = try await store.listRunningTasks()
                    try Task.checkCancellation()
                    guard key == backgroundProbeKey else { return }
                    backgroundOwner = store.activeCascadeId
                    backgroundCount = tasks.count
                } catch {
                    // Keep command rows available when this optional enhancement is unavailable.
                    if !Task.isCancelled { backgroundCount = 0 }
                }
            }
            .onChange(of: store.isCascadeStreaming) { _, streaming in
                if streaming {
                    isTurnStopped = false
                }
            }
            .onChange(of: store.isSendingActiveMessage) { _, sending in
                if sending {
                    isTurnStopped = false
                }
            }
            .onChange(of: store.isLiveBackendConnected) { wasConnected, nowConnected in
                if nowConnected && !store.activeCascadeId.isEmpty
                    && !store.isUnsentLocalNewConversation(store.activeCascadeId)
                    && !store.isBrandNewEmptyCascade(store.activeCascadeId) {
                    store.syncStepsForCascade(
                        store.activeCascadeId,
                        pollUntilIdle: true,
                        forceRefresh: false,
                        bypassIdleCache: true,
                        showLatestSyncIndicator: store.isSyncingLatestSteps
                    )
                    store.flushNextQueuedMessageIfIdle()
                    if !wasConnected,
                       !store.isAutoScrollPinnedToBottom,
                       hasUnloadedServerHistoryPrefix {
                        let phase = store.activeHistoryPaginationTopState.phase
                        if phase == .retryableError || phase == .offlineCachedOnly {
                            store.clearHistoryPagingFailureBoundary(for: store.activeCascadeId)
                            dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
                        }
                    }
                }
            }
            .onChange(of: store.isDeviceNetworkReachable) { wasReachable, nowReachable in
                if !wasReachable && nowReachable,
                   !store.activeCascadeId.isEmpty,
                   !store.isAutoScrollPinnedToBottom,
                   hasUnloadedServerHistoryPrefix {
                    let phase = store.activeHistoryPaginationTopState.phase
                    if phase == .retryableError || phase == .offlineCachedOnly {
                        store.clearHistoryPagingFailureBoundary(for: store.activeCascadeId)
                        dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
                    }
                }
            }
            .task(id: store.activeHistoryPaginationTopState.phase == .loadingRemote) {
                isHistoryPageLoadSlow = false
                guard store.activeHistoryPaginationTopState.phase == .loadingRemote else { return }
                try? await Task.sleep(nanoseconds: 2_500_000_000)
                guard !Task.isCancelled,
                      store.activeHistoryPaginationTopState.phase == .loadingRemote else { return }
                isHistoryPageLoadSlow = true
            }
            .onChange(of: isActiveSessionHostOnline) { wasOnline, nowOnline in
                if !wasOnline && nowOnline && !store.activeCascadeId.isEmpty {
                    if !store.isUnsentLocalNewConversation(store.activeCascadeId)
                        && !store.isBrandNewEmptyCascade(store.activeCascadeId) {
                        store.syncStepsForCascade(
                            store.activeCascadeId,
                            pollUntilIdle: true,
                            forceRefresh: false,
                            bypassIdleCache: true
                        )
                    }
                    store.flushNextQueuedMessageIfIdle()
                }
            }
            .onChange(of: store.activeCascadeId) { _, newCid in
                isHostInfoPopoverPresented = false
                didCopyHostPathInPopover = false
                if (store.hasPairedBackend || store.isLiveBackendConnected)
                    && !newCid.isEmpty
                    && (store.stepsByCascadeId[newCid] ?? []).isEmpty
                    && !store.isUnsentLocalNewConversation(newCid)
                    && !store.isBrandNewEmptyCascade(newCid)
                    && !store.hasActiveStepSync(for: newCid) {
                    store.syncStepsForCascade(newCid, pollUntilIdle: true, forceRefresh: false)
                }
            }
            .task(id: store.activeCascadeId) {
                await handleActiveCascadeTask()
            }
            .task(id: "\(store.activeCascadeId)|\(store.activeSteps.isEmpty)") {
                await prewarmInlineWebPreviews()
            }
            .onDisappear {
                handleChatDisappear()
            }
    }

    @MainActor
    private func handleActiveCascadeTask() async {
        if !isStaticESDDFixtureView && draftState.draftText != store.composerDraftText {
            draftState.draftText = store.composerDraftText
        }
        let isMigratedInPlace = store.isInPlaceCascadeMigration(
            from: windowStateCascadeId,
            to: store.activeCascadeId
        ) || anchoredCascadeId.map {
            store.isInPlaceCascadeMigration(from: $0, to: store.activeCascadeId)
        } == true
        if isMigratedInPlace {
            windowStateCascadeId = store.activeCascadeId
            anchoredCascadeId = store.activeCascadeId
        } else {
            isTurnStopped = false
            isHostInfoPopoverPresented = false
            didCopyHostPathInPopover = false
            draftState.isMentionPopupDismissed = false
            pendingRevertStep = nil
            scrollBookkeeping.cancelAllTasks()
            isLoadingOlderMessages = false
            isPullRefreshing = false
            scrollBookkeeping.isUserScrolling = false
            scrollBookkeeping.isScrollPhaseIdle = true
            // This also runs when a screen on top of the chat closes. The list is still where the reader
            // left it then, so only a newly opened conversation starts at the newest message.
            let isBackAtReadingPosition = hasSettledInitialScroll
                && anchoredCascadeId == store.activeCascadeId
                && windowStateCascadeId == store.activeCascadeId
            if !isBackAtReadingPosition {
                isTimelineContentScrollable = true
                scrollBookkeeping.isAutoScrollPinnedSnapshot = true
                store.isAutoScrollPinnedToBottom = true
                scrollOverlayState.isLiveLineVisible = false
                scrollOverlayState.unreadTailMessageCount = 0
                scrollBookkeeping.lastUnreadTrackingCascadeId = store.activeCascadeId
                scrollBookkeeping.lastUnreadTrackingSteps = store.activeSteps
            }
            if windowStateCascadeId != store.activeCascadeId {
                windowStateCascadeId = store.activeCascadeId
                anchoredTopItemId = nil
                anchoredHiddenPrefixCount = 0
                hiddenSuffixCount = 0
                lastTotalDisplayItemCount = 0
            }
            if anchoredCascadeId != store.activeCascadeId {
                hasSettledInitialScroll = false
                scrollBookkeeping.hasSettledInitialScrollSnapshot = false
                scrollBookkeeping.initialSettleSnapCount = 0
                if store.displayItems.isEmpty {
                    scrollOverlayState.isContentOccludedBelowComposer = false
                    scrollBookkeeping.latestScrollLayoutSnapshot = .empty
                }
            }
        }
        if (store.hasPairedBackend || store.isLiveBackendConnected)
            && !store.activeCascadeId.isEmpty
            && !store.hasActiveStepSync(for: store.activeCascadeId) {
            if store.isUnsentLocalNewConversation(store.activeCascadeId)
                || AntigravitySessionStore.isOptimisticLocalDraftId(store.activeCascadeId) {
                store.isLoadingSteps = false
            } else {
                store.syncStepsForCascade(
                    store.activeCascadeId,
                    pollUntilIdle: true,
                    forceRefresh: false
                )
            }
        }
        if !store.isCascadeStreaming && isActiveSessionHostOnline {
            store.flushNextQueuedMessageIfIdle()
        }
        if activePendingDraft != nil,
           !store.isVerificationMode,
           store.hasPairedBackend,
           store.isDeviceNetworkReachable,
           store.activeHost.channel == .cloudRelay {
            await store.refreshAvailableRelayHostsIfStale(
                minIntervalSeconds: 3.0,
                verifyEndToEnd: false
            )
        }
    }

    @MainActor
    private func prewarmInlineWebPreviews() async {
        #if canImport(WebKit) && canImport(UIKit)
        guard !store.isVerificationMode else { return }
        TurnDiffReviewViewController.warmUpListTypes()
        await InlineWebPreviewPrewarmer.prewarmIfNeeded(for: store.activeSteps) { store.isUiBusyForPreload }
        #endif
    }

    private func handleChatDisappear() {
        pendingRevertStep = nil
        isRenameAlertPresented = false
        store.isUiBusyForPreload = false
        scrollBookkeeping.cancelAllTasks()
        store.cancelSpeculativeHistoryPrefetch(cascadeId: store.activeCascadeId, reason: "chat-disappear")
        isLoadingOlderMessages = false
        isPullRefreshing = false
        if case .cascadeChat = store.activeRoute {
            return
        }
        dismissChatKeyboard()
        scrollBookkeeping.isUserScrolling = false
        scrollBookkeeping.isScrollPhaseIdle = true
        // A chat that follows its newest message goes to it again on return, also when it grew in the meantime.
        if !store.activeRoute.coversOpenChat || store.isAutoScrollPinnedToBottom {
            forgetReadingPosition()
        }
        Task { @MainActor in
            if case .cascadeChat = store.activeRoute {
                return
            }
            store.stopLiveChatStream()
        }
    }

    /// Makes the next opening of a conversation start at its newest message.
    private func forgetReadingPosition() {
        anchoredCascadeId = nil
        windowStateCascadeId = ""
        anchoredTopItemId = nil
        anchoredHiddenPrefixCount = 0
        hiddenSuffixCount = 0
        lastTotalDisplayItemCount = 0
        hasSettledInitialScroll = false
        scrollBookkeeping.hasSettledInitialScrollSnapshot = false
        scrollBookkeeping.initialSettleSnapCount = 0
        scrollBookkeeping.latestScrollLayoutSnapshot = .empty
    }

    private func applyChatSheetModifiers<Content: View>(_ content: Content) -> some View {
        content
            .sheet(item: $pendingRevertStep) { target in
                RevertConfirmationSheetView(
                    store: store,
                    targetStep: target,
                    onCancel: {
                        pendingRevertStep = nil
                    },
                    onConfirm: { conversationOnly in
                        store.revertUserMessage(
                            target,
                            conversationOnly: conversationOnly,
                            longTextLimit: LongTextDeviceThreshold.lineLimit
                        )
                        pendingRevertStep = nil
                    }
                )
                .antigravityAdaptiveSheet(detents: [.height(320), .medium])
            }
            .background {
                // Dedicated sibling anchors for hoisted artifact & full-screen image preview modals
                // (eliminates per-cell `.sheet` / `.fullScreenCover` hosts inside `LazyVStack`, CLI-IOS-008).
                Color.clear
                    .frame(width: 0, height: 0)
                    .sheet(
                        isPresented: Binding(
                            get: { inspectedArtifactURI != nil },
                            set: { if !$0 { inspectedArtifactURI = nil } }
                        )
                    ) {
                        if let uri = inspectedArtifactURI {
                            RemoteArtifactPreviewSheet(uri: uri, store: store)
                        }
                    }
            }
            .background {
                #if os(iOS)
                Color.clear
                    .frame(width: 0, height: 0)
                    .fullScreenCover(item: $imagePreviewPresentation) { presentation in
                        FullScreenImagePreviewSheet(
                            items: presentation.items,
                            initialIndex: presentation.initialIndex,
                            store: store
                        )
                    }
                Color.clear
                    .frame(width: 0, height: 0)
                    .fullScreenCover(item: $longTextPresentation) { presentation in
                        LongTextZoomDestinationView(
                            presentation: presentation,
                            namespace: longTextTransitionNamespace,
                            store: store,
                            onClose: { longTextPresentation = nil }
                        )
                    }
                #else
                Color.clear
                    .frame(width: 0, height: 0)
                    .sheet(item: $imagePreviewPresentation) { presentation in
                        FullScreenImagePreviewSheet(
                            items: presentation.items,
                            initialIndex: presentation.initialIndex,
                            store: store
                        )
                    }
                Color.clear
                    .frame(width: 0, height: 0)
                    .sheet(item: $longTextPresentation) { presentation in
                        LongTextViewerView(
                            card: presentation.card,
                            store: store,
                            onClose: { longTextPresentation = nil }
                        )
                    }
                #endif
            }
    }

    private func applyChatToolbar<Content: View>(_ content: Content) -> some View {
        content
            .toolbar {
                if duoLayout.usesVerticalSystemBar {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            store.presentedSheet = .conversationOverview
                        } label: {
                            Label(
                                lang.t("Artifacts", "产物"),
                                systemImage: "plus.forwardslash.minus"
                            )
                        }
                        .accessibilityIdentifier("toolbar-chat-overview")
                    }
                    .antigravityDuoToolbarVisibilityPriority(.automatic)

                    if activePendingDraft == nil {
                        ToolbarItem(placement: .primaryAction) {
                            ChatHeaderActivityToolbarButton(store: store)
                        }
                        .antigravityDuoToolbarVisibilityPriority(.automatic)
                    }

                    if activePendingDraft == nil && !store.activeCascadeId.isEmpty {
                        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
                        if #available(iOS 27.0, *) {
                            ToolbarOverflowMenu {
                                chatOverflowMenuActions
                            }
                        } else {
                            ToolbarItem(placement: .primaryAction) {
                                Menu {
                                    chatOverflowMenuActions
                                } label: {
                                    Label(lang.t("More options", "更多操作"), systemImage: "ellipsis")
                                }
                            }
                        }
                        #else
                        ToolbarItem(placement: .primaryAction) {
                            Menu {
                                chatOverflowMenuActions
                            } label: {
                                Label(lang.t("More options", "更多操作"), systemImage: "ellipsis")
                            }
                        }
                        #endif
                    }
                }
            }
    }

    private func applyChatAlertModifiers<Content: View>(_ content: Content) -> some View {
        content
            .background {
                Color.clear
                    .frame(width: 0, height: 0)
                    .alert(
                        desktopOnlyLinkNotice?.alertTitle(language: lang) ?? "",
                        isPresented: Binding(
                            get: { desktopOnlyLinkNotice != nil },
                            set: { if !$0 { desktopOnlyLinkNotice = nil } }
                        ),
                        presenting: desktopOnlyLinkNotice
                    ) { _ in
                        Button(lang.t("OK", "知道了"), role: .cancel) {
                            desktopOnlyLinkNotice = nil
                        }
                    } message: { kind in
                        Text(kind.alertMessage(language: lang))
                    }
            }
            .alert(lang.t("Rename Conversation", "重命名会话"), isPresented: $isRenameAlertPresented) {
                TextField(lang.t("Conversation name", "会话名称"), text: $renameDraftTitle)
                Button(lang.t("Cancel", "取消"), role: .cancel) {}
                Button(lang.t("Save", "保存")) {
                    let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty && !store.activeCascadeId.isEmpty {
                        store.renameCascade(store.activeCascadeId, newTitle: trimmed)
                    }
                }
                .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .alert(lang.t("Delete Conversation", "删除会话"), isPresented: $isDeleteAlertPresented) {
                Button(lang.t("Cancel", "取消"), role: .cancel) {}
                Button(lang.t("Delete", "删除"), role: .destructive) {
                    if !store.activeCascadeId.isEmpty {
                        store.deleteCascade(store.activeCascadeId)
                        store.activeRoute = .tabRoot
                    }
                }
            } message: {
                Text(lang.t("This conversation will be permanently deleted.", "此会话将被永久删除。"))
            }
    }

    @ViewBuilder
    private var staticRateLimiterShowcaseBody: some View {
        UserPromptContextBubbleView(
            promptText: nil,
            contextChips: ["@transfers.go", "Skill · go-testing"]
        )

        CollapsibleThoughtRowView(durationSeconds: 14)

        Text("Plan approved with your 2 comments. Tests pass — next is a load test, which needs your OK.")
            .font(.system(size: 15))
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineSpacing(2.5)
            .fixedSize(horizontal: false, vertical: true)

        EmbeddedImplementationPlanCardView(
            title: "Implementation Plan",
            statusSubtitle: "Approved · 2 comments addressed"
        ) {
            store.currentRoute = .planReview
        }

        SevenSegmentTaskProgressCardView(
            completedCount: 4,
            totalCount: 7,
            elapsedLabel: "2m 41s"
        )

        InlineCommandApprovalCardView(store: store)
    }

    @ViewBuilder
    private func emptyOrLoadingSessionCard(isFloatingPillActive: Bool) -> some View {
        if let draft = activePendingDraft {
            let isAutomationDraft = (draft.workflowCommand?.lowercased() == "/automation")
            let isNoInternet = store.hasPairedBackend && !store.isDeviceNetworkReachable
            let hasAnotherOnlineLocalHost = store.pairedLocalHosts.contains { host in
                let isCurrent = (draft.originInstanceUuid == host.instanceId)
                    || (draft.originInstanceUuid == nil && host.instanceId == store.activeHost.instanceId)
                return !isCurrent && store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
            }
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    Image(
                        systemName: isPendingDraftSendBlocked
                            ? (isNoInternet ? "wifi.slash" : "desktopcomputer")
                            : (isAutomationDraft ? "sparkles" : "bubble.left.and.bubble.right")
                    )
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(isPendingDraftSendBlocked ? AntigravityTheme.statusError : AntigravityTheme.accentPeriwinkle)
                    Text(
                        isPendingDraftSendBlocked
                            ? (isNoInternet
                                ? lang.t("No internet connection", "无网络连接")
                                : lang.t("\(activeHostDisplayName) is offline", "\(activeHostDisplayName) 已离线"))
                            : (isAutomationDraft
                                ? lang.t("Create Automation with Prompt", "用提示词创建自动化")
                                : lang.t("New Conversation", "新建对话"))
                    )
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                Text(
                    isPendingDraftSendBlocked
                        ? (isNoInternet
                            ? lang.t(
                                "Connect to the internet before sending to create this automation.",
                                "当前无网络连接，无法发送。联网后再试。"
                            )
                            : (hasAnotherOnlineLocalHost
                                ? lang.t(
                                    "\(activeHostDisplayName) is offline and cannot send. Switch to an online device below to continue.",
                                    "\(activeHostDisplayName) 已离线，无法发送。请在下方切换到在线设备后发送。"
                                )
                                : lang.t(
                                    "\(activeHostDisplayName) is offline and cannot send. Bring it online, then tap Send.",
                                    "\(activeHostDisplayName) 已离线，无法发送。请等待设备上线后再发送。"
                                )))
                        : (isAutomationDraft
                            ? lang.t(
                                "Review or edit the prompt below, then tap Send. Antigravity on \(activeHostDisplayName) will guide you through setting up the schedule and instructions.",
                                "检查或编辑下方提示词后点击发送。\(activeHostDisplayName) 上的 Antigravity 将引导你完成计划与指令配置。"
                            )
                            : lang.t(
                                "Draft ready on \(activeHostDisplayName). Edit your message below and tap Send to start.",
                                "草稿已在 \(activeHostDisplayName) 就绪。编辑下方消息并点击发送即可开始。"
                            ))
                )
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineSpacing(2)

                if isPendingDraftSendBlocked {
                    Button {
                        triggerRetryOrReconnect()
                    } label: {
                        HStack(spacing: 6) {
                            if store.isRefreshingRelayHosts {
                                ProgressView()
                                    .controlSize(.mini)
                                    .tint(AntigravityTheme.accentPeriwinkle)
                            }
                            Text(lang.t("Check Again", "重新检测"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .padding(.horizontal, 12)
                        .frame(minHeight: 34)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .disabled(store.isRefreshingRelayHosts)
                    .accessibilityIdentifier("btn-draft-recheck-host")
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(
                        isPendingDraftSendBlocked ? AntigravityTheme.statusError.opacity(0.32) : AntigravityTheme.cardBorder,
                        lineWidth: 1
                    )
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.top, 12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("chat-pending-draft-card")
        } else if isFloatingPillActive {
            // The floating top loading pill owns the loading indicator; never render an inline duplicate.
            EmptyView()
        } else if let failed = store.activeFailedSend {
            let trimmedReason = failed.errorMessage.trimmingCharacters(in: .whitespacesAndNewlines)
            let retrySuffix = failed.attemptCount > 0
                ? lang.t(" (retried \(failed.attemptCount)×)", "（已重试 \(failed.attemptCount) 次）")
                : ""
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 20, height: 20)
                        Image(systemName: "exclamationmark")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(.white)
                    }
                    Text(lang.t("Message failed to send\(retrySuffix)", "消息发送失败\(retrySuffix)"))
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                if !failed.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(failed.message)
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(4)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                if !trimmedReason.isEmpty {
                    Text(trimmedReason)
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.statusError)
                }
                HStack(spacing: 10) {
                    Button {
                        store.retryLastFailedSend(for: failed.cascadeId)
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11.5, weight: .semibold))
                            Text(lang.t("Retry Send", "重试发送"))
                                .font(.system(size: 13.5, weight: .semibold))
                        }
                        .foregroundStyle(.white)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 36)
                        .background(Capsule().fill(AntigravityTheme.statusError))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-empty-failed-retry")

                    Button {
                        store.dismissFailedSend(for: failed.cascadeId)
                    } label: {
                        Text(lang.t("Delete", "删除"))
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 12)
                            .frame(minHeight: 36)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-empty-failed-dismiss")
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(AntigravityTheme.surfaceErrorCardTint)
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(AntigravityTheme.borderErrorCard, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.top, 12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("chat-empty-failed-send-card")
        } else {
            let isNoInternet = store.hasPairedBackend && !store.isDeviceNetworkReachable
            let isOfflinePaired = (!isActiveSessionCloud && store.hasPairedBackend && !isActiveSessionHostOnline)
            let isHeaderOffline = store.hasPairedBackend && (!store.isDeviceNetworkReachable || !isActiveSessionHostOnline)
            let isBrandNewEmpty = activePendingDraft != nil || store.isBrandNewEmptyCascade(store.activeCascadeId)
            if isHeaderOffline || isNoInternet || isOfflinePaired {
                if activePendingDraft == nil {
                    ChatOfflineReconnectingLiveLine(
                        isNoInternet: isNoInternet,
                        hostDisplayName: activeHostDisplayName,
                        lastUpdatedAt: resolvedOfflineLastUpdatedAt,
                        pendingOutboxCount: store.pendingOutboxCount,
                        isUncachedEmpty: !isBrandNewEmpty && store.activeSteps.isEmpty,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang
                    )
                    .padding(.top, PocketIonSpacing.s12)
                } else {
                    EmptyView()
                }
            } else if (store.hasPairedBackend || store.isLiveBackendConnected), let err = store.stepLoadErrorText {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 8, height: 8)
                        Text(lang.t("Could not load trajectory steps", "无法加载对话轨迹步骤"))
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(err)
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Button {
                        triggerRetryOrReconnect()
                    } label: {
                        Text(lang.t("Retry", "重试"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
            } else if (store.hasPairedBackend || store.isLiveBackendConnected) && !isBrandNewEmpty {
                let rawStepCount = store.activeSteps.count
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Image(systemName: "arrow.clockwise.circle")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(
                            rawStepCount > 0
                                ? lang.t("No visible messages in this conversation", "该对话暂无可显示的消息")
                                : lang.t("No conversation history loaded", "未加载到对话记录")
                        )
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(
                        rawStepCount > 0
                            ? lang.t(
                                "\(rawStepCount) internal steps were synced from \(effectiveHeaderHostLabel). Tap Reload to refresh.",
                                "已从 \(effectiveHeaderHostLabel) 同步 \(rawStepCount) 条内部步骤，可点击重新加载刷新。"
                            )
                            : lang.t(
                                "\(effectiveHeaderHostLabel) returned no trajectory steps for this conversation yet. Tap Reload to try again.",
                                "\(effectiveHeaderHostLabel) 暂未返回此对话的执行轨迹，可点击重新加载重试。"
                            )
                    )
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Button {
                        triggerRetryOrReconnect()
                    } label: {
                        Text(lang.t("Reload", "重新加载"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-chat-reload-empty")
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("chat-empty-history-card")
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) {
                        Image(systemName: "sparkles")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        Text(lang.t("Conversation Ready", "会话已就绪"))
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(lang.t(
                        "Type a message below to start collaborating with Antigravity on \(effectiveHeaderHostLabel).",
                        "在下方输入消息，即可开始与 \(effectiveHeaderHostLabel) 上的 Antigravity 协作。"
                    ))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineSpacing(2)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
                .accessibilityIdentifier("chat-empty-ready-card")
            }
        }
    }

    private var resolvedOfflineLastUpdatedAt: Date? {
        if let stepDate = store.activeSteps.last(where: { $0.createdAt.timeIntervalSince1970 > 1.0 })?.createdAt {
            return stepDate
        }
        if let summaryDate = store.activeSummary?.updatedAt, summaryDate.timeIntervalSince1970 > 1.0 {
            return summaryDate
        }
        return nil
    }

    private var offlineReconnectWatchKey: String {
        let shouldWatch = !store.isVerificationMode
            && !isActiveSessionCloud
            && store.hasPairedBackend
            && store.isDeviceNetworkReachable
            && !isActiveSessionHostOnline
            && activePendingDraft == nil
            && !store.isBrandNewEmptyCascade(store.activeCascadeId)
        return shouldWatch ? "\(store.activeCascadeId)|\(store.activeHost.channel.rawValue)" : ""
    }

    private func currentPullToRefreshPolicy(
        hiddenPrefixCount: Int,
        hasUnloadedPrefixOnShortList: Bool = false
    ) -> ChatPullToRefreshPolicy {
        let isConnectingNow = !store.isLiveBackendConnected
            && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting)
        let hasInFlightSync = !store.activeCascadeId.isEmpty
            && store.inFlightStepSyncCascadeId == store.activeCascadeId
        return ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: isStaticESDDFixtureView
                || (store.isVerificationMode && !store.hasPairedBackend && !store.isLiveBackendConnected),
            hasPendingDraft: activePendingDraft != nil,
            activeCascadeId: store.activeCascadeId,
            isUnsentLocalNewConversation: store.isUnsentLocalNewConversation(store.activeCascadeId),
            hasPairedOrConnectedBackend: store.hasPairedBackend || store.isLiveBackendConnected,
            isLoadingSteps: store.isLoadingSteps,
            hasInFlightStepSync: hasInFlightSync,
            isLoadingOlderMessages: isLoadingOlderMessages,
            hiddenPrefixCount: hiddenPrefixCount,
            isCascadeStreaming: store.isCascadeStreaming,
            isConnectingToBackend: isConnectingNow,
            isRefreshingRelayHosts: store.isRefreshingRelayHosts,
            isPullRefreshing: isPullRefreshing,
            hasUnloadedPrefixOnShortList: hasUnloadedPrefixOnShortList
        )
    }

    @MainActor
    private func performPullToRefresh(hiddenPrefixCount: Int) async {
        let policy = currentPullToRefreshPolicy(hiddenPrefixCount: hiddenPrefixCount)
        guard policy.canStartRefresh else { return }
        let targetCascadeId = store.activeCascadeId
        isPullRefreshing = true
        defer { isPullRefreshing = false }

        if store.lastFailedSendByCascadeId[targetCascadeId] == nil {
            store.stepLoadErrorText = nil
        }

        if !store.isDeviceNetworkReachable || !isActiveSessionHostOnline {
            if !isActiveSessionCloud && store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                guard !Task.isCancelled, store.activeCascadeId == targetCascadeId else { return }
                if store.isSummaryHostOnline(store.activeSummary) {
                    await store.refreshStepsForCascade(targetCascadeId)
                    return
                }
            }
            if !isActiveSessionCloud,
               let originId = store.activeSummary?.originInstanceUuid ?? activeProjectWorkspace?.originInstanceUuid,
               !originId.isEmpty {
                let hostLabel = store.resolvedHostName(
                    forInstanceUuid: originId,
                    fallback: store.activeSummary?.originHostName ?? activeProjectWorkspace?.hostName
                )
                let hostReachable = await store.refreshConversationsForHostScope(
                    .localHost(id: originId, name: hostLabel),
                    forceFullSync: true,
                    isUserInitiated: true
                )
                guard !Task.isCancelled, store.activeCascadeId == targetCascadeId else { return }
                if hostReachable {
                    await store.refreshStepsForCascade(targetCascadeId)
                }
            } else {
                await store.reconnectNow(userInitiated: true)
                guard !Task.isCancelled, store.activeCascadeId == targetCascadeId else { return }
                if isActiveSessionHostOnline {
                    await store.refreshStepsForCascade(targetCascadeId)
                }
            }
        } else {
            await store.refreshStepsForCascade(targetCascadeId)
        }
    }

    private func triggerRetryOrReconnect() {
        if activePendingDraft != nil {
            Task {
                if store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                } else {
                    await store.reconnectNow(userInitiated: true)
                }
            }
            return
        }
        if !store.isDeviceNetworkReachable || !isActiveSessionHostOnline {
            Task {
                if !isActiveSessionCloud && store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                    // Run a fast `ListInstances` check first so woken/rotated Macs heal without stale roster lockouts.
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                    if store.isSummaryHostOnline(store.activeSummary) {
                        store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
                        return
                    }
                }
                if !isActiveSessionCloud,
                   let originId = store.activeSummary?.originInstanceUuid ?? activeProjectWorkspace?.originInstanceUuid,
                   !originId.isEmpty {
                    let hostLabel = store.resolvedHostName(
                        forInstanceUuid: originId,
                        fallback: store.activeSummary?.originHostName ?? activeProjectWorkspace?.hostName
                    )
                    let hostReachable = await store.refreshConversationsForHostScope(
                        .localHost(id: originId, name: hostLabel),
                        forceFullSync: true,
                        isUserInitiated: true
                    )
                    if hostReachable {
                        store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
                    }
                } else {
                    await store.reconnectNow(userInitiated: true)
                }
            }
        } else {
            store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
        }
    }

    // MARK: - Top Navigation Bar

    private func resolvedActiveRemoteHost() -> RemoteHostInstance? {
        guard !isActiveSessionCloud else { return nil }
        let originUuid = activePendingDraft?.originInstanceUuid
            ?? store.activeSummary?.originInstanceUuid
            ?? activeProjectWorkspace?.originInstanceUuid
        if let originUuid, !originUuid.isEmpty,
           let matched = store.pairedLocalHosts.first(where: { $0.instanceId == originUuid }) {
            return matched
        }
        let hostTitle = activePendingDraft?.originHostName
            ?? store.activeSummary?.originHostName
            ?? activeProjectWorkspace?.hostName
        if let hostTitle, !hostTitle.isEmpty,
           let matched = store.pairedLocalHosts.first(where: { $0.hostname.caseInsensitiveCompare(hostTitle) == .orderedSame }) {
            return matched
        }
        if store.activeHost.instanceId != "unpaired" {
            return store.activeHost
        }
        return nil
    }

    private func tildeCollapsedPath(_ rawPath: String) -> String {
        let trimmed = rawPath.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        // Collapse /Users/<name>/... or /home/<name>/... into ~/... per Board 037
        let components = trimmed.split(separator: "/", omittingEmptySubsequences: true)
        if components.count >= 2 && (components[0] == "Users" || components[0] == "home") {
            let tail = components.dropFirst(2).joined(separator: "/")
            return tail.isEmpty ? "~" : "~/\(tail)"
        }
        return trimmed
    }

    private func chatHostInfoPopoverContent(
        projectLabel: String,
        branchLabel: String,
        isHeaderOffline: Bool
    ) -> some View {
        let matchedHost = resolvedActiveRemoteHost()
        let fullHostName: String = {
            if isActiveSessionCloud {
                return lang.t("Antigravity Cloud", "Antigravity 云端")
            }
            let candidates = [
                matchedHost?.hostname,
                activePendingDraft?.originHostName,
                store.activeSummary?.originHostName,
                activeProjectWorkspace?.hostName,
                activeHostDisplayName
            ]
            for raw in candidates {
                let cleaned = (raw ?? "")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                    .replacingOccurrences(of: "Offline · ", with: "")
                    .replacingOccurrences(of: "Connecting · ", with: "")
                    .replacingOccurrences(of: "离线 · ", with: "")
                    .replacingOccurrences(of: "连接中 · ", with: "")
                if !cleaned.isEmpty { return cleaned }
            }
            return lang.t("Desktop", "桌面设备")
        }()
        let statusSlot: PocketIonAccentSlot = {
            if isHeaderOffline { return .coral }
            return isActiveSessionCloud ? .ionBlue : .emerald
        }()
        let statusSubtitle: String = {
            if isHeaderOffline {
                let isConnecting = store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting
                return isConnecting
                    ? lang.t("Reconnecting…", "正在重连…")
                    : lang.t("Offline", "已离线")
            }
            if isActiveSessionCloud {
                return lang.t("Online · Managed Cloud VM", "在线 · 云端托管环境")
            }
            return lang.t("Online · This computer", "在线 · 此电脑")
        }()
        let rawWorkspacePath: String = {
            let candidates = [
                store.activeSummary?.workspaceUri,
                activeProjectWorkspace?.workspaceUri,
                activeProjectWorkspace?.pathDisplay
            ]
            for raw in candidates {
                let trimmed = (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { continue }
                if trimmed.lowercased().hasPrefix("file://") {
                    let stripped = String(trimmed.dropFirst("file://".count))
                    return stripped.removingPercentEncoding ?? stripped
                }
                return trimmed
            }
            return ""
        }()
        let displayWorkspacePath = tildeCollapsedPath(rawWorkspacePath)

        // Board 037: 292pt compact icon-led running location popover
        return VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                // Row 1: Host + Online status
                HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                    Image(systemName: isActiveSessionCloud ? "cloud.fill" : "laptopcomputer")
                        .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 20, height: 20)
                        .padding(.top, 1)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(fullHostName)
                            .pocketIonFont(.chrome, maxPointSize: 17)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("chat-host-popover-hostname")

                        HStack(spacing: PocketIonSpacing.s6) {
                            PocketIonStatusDot(slot: statusSlot, diameter: 7)
                            Text(statusSubtitle)
                                .pocketIonFont(.caption1, maxPointSize: 14)
                                .foregroundStyle(statusSlot.textColor)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)

                // Row 2: Project + tilde mono path
                HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                    Image(systemName: "folder")
                        .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 20, height: 20)
                        .padding(.top, 1)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(projectLabel)
                            .pocketIonFont(.chrome, maxPointSize: 17)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)

                        if !displayWorkspacePath.isEmpty {
                            Text(displayWorkspacePath)
                                .pocketIonFont(.monoSmall, maxPointSize: 14)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(2)
                                .fixedSize(horizontal: false, vertical: true)
                                .textSelection(.enabled)
                                .accessibilityIdentifier("chat-host-popover-path")
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)

                // Row 3: Branch
                if !branchLabel.isEmpty {
                    HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                        Image(systemName: "arrow.triangle.branch")
                            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 20, height: 20)

                        Text(branchLabel)
                            .pocketIonFont(.mono, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.middle)

                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s10)
                }
            }
            .padding(.vertical, PocketIonSpacing.s4)

            if !rawWorkspacePath.isEmpty {
                PocketIonInsetDivider(leadingInset: 0)

                Button {
                    #if canImport(UIKit)
                    UIPasteboard.general.string = rawWorkspacePath
                    #endif
                    AntigravityHaptics.selection()
                    didCopyHostPathInPopover = true
                    store.postActionFeedback(
                        ActionFeedback(
                            kind: .general,
                            textEn: "Path copied",
                            textZh: "已复制路径",
                            tone: .success
                        )
                    )
                } label: {
                    HStack(spacing: PocketIonSpacing.s12) {
                        Image(systemName: didCopyHostPathInPopover ? "checkmark" : "doc.on.doc")
                            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                            .foregroundStyle(didCopyHostPathInPopover ? PocketIonAccentSlot.emerald.glyphColor : AntigravityTheme.inkReading)
                            .frame(width: 20, height: 20)

                        Text(didCopyHostPathInPopover ? lang.t("Copied", "已复制") : lang.t("Copy path", "复制路径"))
                            .pocketIonFont(.subhead, maxPointSize: 17)
                            .foregroundStyle(didCopyHostPathInPopover ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkReading)

                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-host-popover-copy-path")
            }

            if isHeaderOffline {
                PocketIonInsetDivider(leadingInset: 0)

                Button {
                    isHostInfoPopoverPresented = false
                    triggerRetryOrReconnect()
                } label: {
                    HStack(spacing: PocketIonSpacing.s12) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.coral.glyphColor)
                            .frame(width: 20, height: 20)

                        Text(lang.t("Reconnect", "重新连接"))
                            .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)

                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-host-popover-reconnect")
            }
        }
        .frame(minWidth: 272, idealWidth: 292, maxWidth: 312, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chat-host-info-popover")
    }

    private var conversationTitle: String {
        activePendingDraft?.title
            ?? store.activeSummary.map { store.displayTitle(for: $0) }
            ?? (store.isVerificationMode ? "Add rate limiter to /transfers" : lang.t("Conversation", "对话"))
    }

    private var chatTopNavigationBar: some View {
        let isLiveOrPaired = store.hasPairedBackend || store.isLiveBackendConnected
        let navTitle = conversationTitle
        let rawProjectLabel = activeProjectWorkspace?.name
            ?? activePendingDraft?.projectSlug
            ?? store.activeSummary?.projectSlug
            ?? (store.isVerificationMode ? "ledger-svc" : AntigravityCloudDetector.noProjectDisplayName)
        let strippedProjectLabel = AntigravityCloudDetector.stripProjectScopePrefix(rawProjectLabel)
        let isNoProjChat = (activePendingDraft != nil || isLiveOrPaired)
            && ((activeProjectWorkspace?.isNoProject == true) || AntigravityCloudDetector.isNoProjectSlug(strippedProjectLabel))
        let projectLabel = isNoProjChat ? lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近") : strippedProjectLabel
        let branchLabel: String = {
            if isNoProjChat { return "" }
            if let summaryBranch = store.activeSummary?.branchName.trimmingCharacters(in: .whitespacesAndNewlines),
               !summaryBranch.isEmpty {
                return summaryBranch
            }
            if let proj = activeProjectWorkspace {
                if proj.runtime != .cloud,
                   let liveBranch = store.cachedRepoBranches(
                       forRepoUri: proj.workspaceUri,
                       instanceUuid: proj.originInstanceUuid
                   )?.currentBranchName?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !liveBranch.isEmpty {
                    return liveBranch
                }
                let projBranch = proj.activeBranch.trimmingCharacters(in: .whitespacesAndNewlines)
                if !projBranch.isEmpty {
                    return projBranch
                }
            }
            return ""
        }()
        let targetCascadeId = activePendingDraft == nil ? store.activeCascadeId : ""
        let hasPersistedConversation = !targetCascadeId.isEmpty
        let isHeaderOffline = store.hasPairedBackend && (!store.isDeviceNetworkReachable || !isActiveSessionHostOnline)

        return HStack(spacing: PocketIonSpacing.s8) {
            if !duoLayout.usesVerticalSystemBar {
                if let onOpenSidebar {
                    AntigravityGlassIconButton(
                        systemImage: "sidebar.left",
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: 17,
                        iconWeight: .medium,
                        accessibilityLabel: lang.t("Open conversations", "打开会话列表"),
                        accessibilityIdentifier: "btn-back-sessions"
                    ) {
                        dismissChatKeyboard()
                        onOpenSidebar()
                    }
                } else {
                    AntigravityBackButton(
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: 16,
                        accessibilityLabel: lang.t("Back", "返回"),
                        accessibilityIdentifier: "btn-back-sessions"
                    ) {
                        dismissChatKeyboard()
                        store.discardPendingDraftConversation()
                        store.discardUnsentEmptyLocalDrafts()
                        if let onBack {
                            onBack()
                        } else {
                            store.activeRoute = .tabRoot
                        }
                    }
                }
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(navTitle)
                    .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .accessibilityIdentifier("chat-nav-title")

                // Clean tappable subtitle (`[dot if offline] repo · ⎇ branch ⌄`) anchoring Board 037 popover
                Button {
                    AntigravityHaptics.selection()
                    didCopyHostPathInPopover = false
                    isHostInfoPopoverPresented.toggle()
                } label: {
                    HStack(spacing: PocketIonSpacing.s4) {
                        if isHeaderOffline {
                            PocketIonStatusDot(slot: .coral, diameter: 7)
                        }
                        Text(projectLabel)
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .foregroundStyle(isHeaderOffline ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        if !branchLabel.isEmpty {
                            Text("·")
                                .pocketIonFont(.caption1, maxPointSize: 14)
                                .foregroundStyle(AntigravityTheme.inkMuted)
                            Image(systemName: "arrow.triangle.branch")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .accessibilityHidden(true)
                            Text(branchLabel)
                                .pocketIonFont(.caption1, maxPointSize: 14)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }

                        Image(systemName: "chevron.down")
                            .font(.system(size: 9.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .accessibilityHidden(true)
                    }
                    .padding(.horizontal, isHostInfoPopoverPresented ? PocketIonSpacing.s8 : 0)
                    .padding(.vertical, isHostInfoPopoverPresented ? PocketIonSpacing.s2 : 0)
                    .background(
                        Capsule()
                            .fill(isHostInfoPopoverPresented ? AntigravityTheme.attachmentChipFill : Color.clear)
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(
                    branchLabel.isEmpty
                        ? "\(projectLabel), \(activeHostAccessibilityName)"
                        : "\(projectLabel), \(branchLabel), \(activeHostAccessibilityName)"
                )
                .accessibilityIdentifier("btn-chat-header-host-info")
                .popover(
                    isPresented: $isHostInfoPopoverPresented,
                    attachmentAnchor: .rect(.bounds),
                    arrowEdge: .top
                ) {
                    chatHostInfoPopoverContent(
                        projectLabel: projectLabel,
                        branchLabel: branchLabel,
                        isHeaderOffline: isHeaderOffline
                    )
                    .presentationCompactAdaptation(.popover)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if !duoLayout.usesVerticalSystemBar {
                if activePendingDraft == nil || hasPersistedConversation {
                    Menu {
                        chatOverflowMenuActions
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 17, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(
                                width: PocketIonMetrics.GlassControl.iconButtonSize,
                                height: PocketIonMetrics.GlassControl.iconButtonSize
                            )
                            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Session menu", "会话菜单"))
                    .accessibilityIdentifier(PocketIonAccessibilityID.ChatMenu.moreButton)
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, PocketIonSpacing.s4)
        .padding(.bottom, PocketIonSpacing.s4)
    }

    /// Finished replies stay forkable while a turn runs, as on Android and on each message. Hiding
    /// Fork then would change the rows, and replace an open menu, at every turn boundary.
    private var latestForkableStepForMenu: CascadeStep? {
        guard !isActiveSessionCloud else { return nil }
        return store.activeSteps.reversed().first { step in
            store.canForkStep(
                step,
                isCloudConversation: isActiveSessionCloud,
                isStepActivelyStreaming: false
            )
        }
    }

    private func resolvedMenuDiffCounts(isLiveOrPaired: Bool) -> (additions: Int, deletions: Int) {
        if isLiveOrPaired
            && !store.isLiveBackendConnected
            && store.activeTurnDiffs.isEmpty
            && store.activeSummary?.totalAdditions == nil
            && store.activeSummary?.totalDeletions == nil {
            let stepAdds = store.activeSteps.compactMap(\.codeAction).reduce(0) { $0 + $1.additions }
            let stepDels = store.activeSteps.compactMap(\.codeAction).reduce(0) { $0 + $1.deletions }
            return (max(0, stepAdds), max(0, stepDels))
        }
        return (max(0, store.totalDiffAdditions), max(0, store.totalDiffDeletions))
    }

    private var chatOverflowMenuSnapshot: ChatOverflowMenuSnapshot {
        let isLiveOrPaired = store.hasPairedBackend || store.isLiveBackendConnected
        let diffCounts = resolvedMenuDiffCounts(isLiveOrPaired: isLiveOrPaired)
        let cascadeId = activePendingDraft == nil ? store.activeCascadeId : ""
        let hasWorkspace = [activeProjectWorkspace?.workspaceUri, store.activeSummary?.workspaceUri]
            .contains { !($0 ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        return ChatOverflowMenuSnapshot(
            cascadeId: cascadeId,
            isArchived: store.activeSummary?.isArchived ?? false,
            groups: ConversationMenuModel.build(
                surface: .chat,
                conversation: store.activeSummary,
                additionsOverride: diffCounts.additions,
                deletionsOverride: diffCounts.deletions,
                hasForkableStep: latestForkableStepForMenu != nil,
                forkTargets: ForkConversationResult.availableTargets(hasWorkspace: hasWorkspace),
                isPersistedOverride: !cascadeId.isEmpty,
                showOverview: activePendingDraft == nil
            ),
            isChinese: lang == .zhHans
        )
    }

    private var chatOverflowMenuActions: some View {
        ChatOverflowMenuContent(snapshot: chatOverflowMenuSnapshot, onSelect: performChatOverflowMenuAction)
            .equatable()
    }

    private func performChatOverflowMenuAction(
        _ item: ConversationMenuItemID,
        forkTarget: ForkConversationTarget?,
        on menu: ChatOverflowMenuSnapshot
    ) {
        switch item {
        case .overview:
            AntigravityHaptics.selection()
            store.presentedSheet = .conversationOverview
        case .pinToggle:
            AntigravityHaptics.selection()
            guard !menu.cascadeId.isEmpty else { return }
            store.togglePinCascade(menu.cascadeId)
        case .rename:
            renameDraftTitle = conversationTitle
            isRenameAlertPresented = true
        case .fork:
            guard let forkTarget, let forkStep = latestForkableStepForMenu, !store.isForkingConversation else { return }
            store.forkConversation(fromStep: forkStep, target: forkTarget)
        case .backgroundTasks:
            AntigravityHaptics.selection()
            store.presentedSheet = .activityCenter(initialTab: nil, initialTaskId: nil)
        case .copyID:
            guard !menu.cascadeId.isEmpty else { return }
            #if canImport(UIKit)
            UIPasteboard.general.string = menu.cascadeId
            #endif
            AntigravityHaptics.selection()
            store.notifyConversationIdCopied(menu.cascadeId)
        case .archiveToggle:
            AntigravityHaptics.selection()
            guard !menu.cascadeId.isEmpty else { return }
            store.setCascadeArchived(menu.cascadeId, isArchived: !menu.isArchived)
        case .delete:
            isDeleteAlertPresented = true
        case .stop, .unreadToggle:
            break // Home list only; never built for `.chat`.
        }
    }

    // MARK: - Above-Composer Status Strip

    private func scrollTargetId(forStepIndex stepIndex: Int) -> String {
        CascadeTimelineRow.rowId(
            forStepIndex: stepIndex,
            in: store.timelineDisplayItems,
            expandedEvidenceGroupIds: store.expandedEvidenceGroupIds
        ) ?? "chat-bottom-anchor"
    }

    private func scrollTargetId(forWaitingStep waiting: CascadeStep) -> String {
        if waiting.isSubagentWaitingStep {
            return "chat-subagent-blocked-header"
        }
        return scrollTargetId(forStepIndex: waiting.stepIndex)
    }

    private func openPendingApproval(for waiting: CascadeStep, scrollProxy: ScrollViewProxy) {
        withAnimation(.easeOut(duration: 0.2)) {
            scrollProxy.scrollTo(scrollTargetId(forWaitingStep: waiting), anchor: .bottom)
        }
        let effective = waiting.effectiveRequestedInteraction
        let kind = effective?.kind
        if kind == .askQuestion || kind == .elicitation {
            store.syncActiveLiveQuestionFromSteps(stepIndex: waiting.stepIndex)
            store.presentedSheet = .askQuestion(stepIndex: waiting.stepIndex)
        } else if effective?.isUnrecognizedWireMember == true && (effective?.rawMemberKey?.isEmpty != false) {
            // Newer desktop-only schema: keep scrolled to the inline notice without opening a modal sheet.
            return
        } else {
            // Match Antigravity Browser: 1-tap inline approval directly without wrapping in a second modal sheet.
            store.resolveWaitingStep(stepIndex: waiting.stepIndex, decision: .allowOnce, stepOverride: waiting)
        }
    }

    private func dockedQuestionPromptCard(
        for waitingStep: CascadeStep,
        requested: RequestedInteraction
    ) -> some View {
        let previewText: String = {
            if let q = requested.askQuestion?.question.trimmingCharacters(in: .whitespacesAndNewlines), !q.isEmpty {
                return q
            }
            if let summary = requested.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !summary.isEmpty {
                return summary
            }
            return lang.t("Tap to answer agent question", "点击回答 Agent 的问题")
        }()
        let subtitleText: String = {
            if let role = waitingStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines), !role.isEmpty {
                return lang.t("\(role) · Question pending", "\(role) · 待回答问题")
            }
            if waitingStep.isSubagentWaitingStep {
                return lang.t("Subagent question · Step \(waitingStep.stepIndex + 1)", "子代理提问 · 第 \(waitingStep.stepIndex + 1) 步")
            }
            return lang.t("Question pending · Step \(waitingStep.stepIndex + 1)", "待回答问题 · 第 \(waitingStep.stepIndex + 1) 步")
        }()

        return Button {
            AntigravityHaptics.lightImpact()
            store.syncActiveLiveQuestionFromSteps(stepIndex: waitingStep.stepIndex)
            store.presentedSheet = .askQuestion(stepIndex: waitingStep.stepIndex)
        } label: {
            HStack(spacing: 12) {
                Circle()
                    .fill(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 8, height: 8)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 3) {
                    Text(previewText)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(subtitleText)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: 6)

                Text(lang.t("Answer", "回答"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 34)
                    .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985))
        .accessibilityIdentifier("card-docked-question-\(waitingStep.stepIndex)")
    }
}

/// Native adaptive Revert confirmation sheet aligned with Antigravity Browser's `Confirm Undo` modal:
/// displays affected workspace files (`GetRevertPreview` on Desktop, local step derivation on Cloud),
/// offers a persistent "Revert file changes" (`!conversationOnly`) toggle, and clarifies that the
/// message returns to the composer for edit-and-resend.
private struct RevertConfirmationSheetView: View {
    @Bindable var store: AntigravitySessionStore
    let targetStep: CascadeStep
    let onCancel: () -> Void
    let onConfirm: (Bool) -> Void

    @Environment(\.appLanguage) private var lang
    @AppStorage("antigravity.revertConversationOnly.v1") private var savedConversationOnly: Bool = false
    @State private var preview: RevertPreviewResult? = nil
    @State private var isLoadingPreview: Bool = true

    private var supportsConversationOnly: Bool {
        preview?.supportsConversationOnly ?? true
    }

    private var effectiveConversationOnly: Bool {
        supportsConversationOnly ? savedConversationOnly : false
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center, spacing: 10) {
                Image(systemName: "arrow.uturn.backward.circle.fill")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.statusError)
                Text(lang.t("Confirm Undo", "确认回退"))
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer(minLength: 0)
            }

            Text(
                effectiveConversationOnly
                    ? lang.t(
                        "Rewinds conversation only and keeps workspace files as-is.",
                        "仅回退对话记录，保留当前工作区文件。"
                    )
                    : lang.t(
                        "Removes this message and later steps, and restores it to the input box.",
                        "移除此消息及后续步骤，并将原消息回填到输入框。"
                    )
            )
            .font(.system(size: 13.5, weight: .regular))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)

            VStack(alignment: .leading, spacing: 6) {
                Toggle(
                    isOn: Binding(
                        get: { !effectiveConversationOnly },
                        set: { revertFiles in
                            guard supportsConversationOnly else { return }
                            AntigravityHaptics.selection()
                            savedConversationOnly = !revertFiles
                        }
                    )
                ) {
                    Text(lang.t("Revert file changes", "同时还原文件改动"))
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .disabled(!supportsConversationOnly)
                .tint(AntigravityTheme.accentPeriwinkle)
                .accessibilityIdentifier("toggle-revert-files")

                if !supportsConversationOnly {
                    Text(
                        lang.t(
                            "Conversation-only undo requires Antigravity Desktop 2.15+.",
                            "仅回退对话需要 Antigravity Desktop 2.15 及以上版本。"
                        )
                    )
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
            )

            previewSection
                .opacity(effectiveConversationOnly ? 0.45 : 1.0)

            Spacer(minLength: 0)

            HStack(spacing: 12) {
                Button {
                    onCancel()
                } label: {
                    Text(lang.t("Cancel", "取消"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, minHeight: 42)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.surfaceCard)
                                .overlay(
                                    Capsule()
                                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                                )
                        )
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityIdentifier("btn-cancel-user-revert")

                Button {
                    AntigravityHaptics.lightImpact()
                    onConfirm(effectiveConversationOnly)
                } label: {
                    Text(lang.t("Revert", "回退"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 42)
                        .background(Capsule().fill(AntigravityTheme.statusError))
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityIdentifier("btn-confirm-user-revert")
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 18)
        .padding(.bottom, 14)
        .antigravitySheetContentBackground(isPresentedAsNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("dialog-confirm-user-revert")
        .task(id: targetStep.id) {
            isLoadingPreview = true
            let result = await store.fetchRevertPreview(forUserStepIndex: targetStep.stepIndex)
            guard !Task.isCancelled else { return }
            preview = result
            isLoadingPreview = false
        }
    }

    @ViewBuilder
    private var previewSection: some View {
        if isLoadingPreview {
            HStack(spacing: 8) {
                ProgressView()
                    .controlSize(.small)
                Text(lang.t("Checking affected files…", "正在检查受影响的文件…"))
                    .font(.system(size: 13, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            .padding(.horizontal, 4)
        } else if let preview {
            let hasPreviewError = !(preview.errorMessage?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            VStack(alignment: .leading, spacing: 8) {
                if let errMsg = preview.errorMessage?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !errMsg.isEmpty {
                    Text(errMsg)
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if preview.files.isEmpty {
                    if !hasPreviewError {
                        Text(
                            lang.t(
                                "No workspace file changes to revert.",
                                "本次回退不涉及工作区文件改动。"
                            )
                        )
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                } else {
                    Text(
                        lang.t(
                            "Affected files (\(preview.files.count))",
                            "受影响的文件（\(preview.files.count)）"
                        )
                    )
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                    ScrollView {
                        VStack(alignment: .leading, spacing: 6) {
                            ForEach(preview.files) { file in
                                HStack(spacing: 8) {
                                    AntigravityFileIconView(path: file.displayPath, size: 18)
                                    Text(file.displayPath)
                                        .font(.system(size: 13, weight: .medium, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    Spacer(minLength: 4)
                                    if file.additions > 0 || file.deletions > 0 {
                                        HStack(spacing: 4) {
                                            if file.additions > 0 {
                                                Text("+\(file.additions)")
                                                    .foregroundStyle(AntigravityTheme.statusDone)
                                            }
                                            if file.deletions > 0 {
                                                Text("-\(file.deletions)")
                                                    .foregroundStyle(AntigravityTheme.statusError)
                                            }
                                        }
                                        .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                                    }
                                    Text(file.actionType.localizedBadge(language: lang))
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(badgeColor(for: file.actionType))
                                        .padding(.horizontal, 7)
                                        .padding(.vertical, 2)
                                        .background(
                                            Capsule().fill(badgeColor(for: file.actionType).opacity(0.14))
                                        )
                                }
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .background(
                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                        .fill(AntigravityTheme.surfaceCard)
                                )
                            }
                        }
                    }
                    .frame(maxHeight: 110)
                }
            }
        }
    }

    private func badgeColor(for action: RevertCodeActionType) -> Color {
        switch action {
        case .create: return AntigravityTheme.statusDone
        case .delete: return AntigravityTheme.statusError
        case .modify, .unspecified: return AntigravityTheme.accentPeriwinkle
        }
    }
}

/// Shared by the chat screen and its isolated autocomplete overlay so every dismissal path
/// (back, route exit, client-action slash commands) fully ends editing across scenes.
@MainActor
private func dismissChatKeyboard() {
    #if canImport(UIKit)
    dismissActiveKeyboard()
    #endif
}

/// Isolated draft/composer UI state so typing and composer-height adjustments never invalidate
/// `CascadeChatViewController.body` or trigger full message-list diffing.
@MainActor
@Observable
private final class ChatDraftUIState {
    var draftText: String
    var composerHeight: CGFloat = 100
    /// Isolated from `CascadeChatViewController.body` so keyboard show/hide and interactive
    /// keyboard-dismiss animations never trigger message-list re-flattening or diffing.
    var chatBodyHeight: CGFloat = 520
    @ObservationIgnored var latestComposerHeight: CGFloat = 100
    @ObservationIgnored var latestChatBodyHeight: CGFloat = 520
    var isMentionPopupDismissed: Bool = false
    /// Set by the composer "Actions" button when the draft cannot take a `/` trigger.
    var isSlashPopupForced: Bool = false
    /// Published by `CascadeAutocompleteOverlay`; only flips when a popup opens or closes, so the
    /// parent's tap-to-dismiss gate does not re-render the message list on every keystroke.
    var isAutocompletePopupVisible: Bool = false
    @ObservationIgnored var topSlashCommand: SlashCommandItem? = nil
    @ObservationIgnored var topMentionCandidate: ContextCandidateItem? = nil
    @ObservationIgnored var selectHighlightedAutocomplete: (() -> Bool)? = nil

    init(draftText: String) {
        self.draftText = draftText
    }
}

/// Isolated occlusion & pin state so toggling the floating scroll-to-bottom button while
/// scrolling up and down never invalidates `CascadeChatViewController.body` or `ChatTimelineCollectionView`.
@MainActor
@Observable
private final class ChatScrollOverlayState {
    var isContentOccludedBelowComposer: Bool = false
    var isPinnedToBottom: Bool = true
    var isLiveLineVisible: Bool = false
    var unreadTailMessageCount: Int = 0
}

private struct CascadeScrollToBottomOverlayHost: ViewModifier {
    let overlayState: ChatScrollOverlayState
    let isBaseEligible: Bool
    let hasItems: Bool
    let isChinese: Bool
    let accessibilityLabel: String
    let isAnimated: Bool
    let action: () -> Void

    func body(content: Content) -> some View {
        let isEligible = (isBaseEligible || !overlayState.isPinnedToBottom) && hasItems
        let unreadCount = overlayState.isPinnedToBottom ? 0 : overlayState.unreadTailMessageCount
        let badgeLabel = ChatUnreadTailCounter.formattedBadgeLabel(
            count: unreadCount,
            isChinese: isChinese
        )
        content.antigravityScrollToBottomOverlay(
            isVisible: isEligible && overlayState.isContentOccludedBelowComposer,
            unreadCount: unreadCount,
            unreadBadgeLabel: badgeLabel,
            accessibilityLabel: accessibilityLabel,
            isAnimated: isAnimated,
            onScrollToBottom: action
        )
    }
}

private struct CascadeFloatingSyncPillModel: Equatable, Sendable {
    let title: String
    let accessibilityId: String
}

/// Leaf host for `AntigravityFloatingLoadingPill` implementing Board 154 hysteresis
/// (`300ms` show delay + `500ms` minimum dwell when cached messages are already visible)
/// and binding an explicit spring animation to the pill's top-edge transition so it never
/// hard-flashes in 0ms. Isolated from `CascadeChatViewController.body` to avoid parent redraws.
private struct CascadeFloatingSyncPillHost: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let pill: CascadeFloatingSyncPillModel?
    let hasVisibleContent: Bool
    let isVerificationMode: Bool
    let isAnimated: Bool

    @State private var displayedPill: CascadeFloatingSyncPillModel?
    @State private var shownAtUptime: TimeInterval?

    init(
        pill: CascadeFloatingSyncPillModel?,
        hasVisibleContent: Bool,
        isVerificationMode: Bool,
        isAnimated: Bool
    ) {
        self.pill = pill
        self.hasVisibleContent = hasVisibleContent
        self.isVerificationMode = isVerificationMode
        self.isAnimated = isAnimated
        let showImmediately = pill != nil && !ChatFloatingPillHysteresisPolicy.shouldDelayShow(
            hasVisibleContent: hasVisibleContent,
            isVerificationMode: isVerificationMode
        )
        _displayedPill = State(initialValue: showImmediately ? pill : nil)
        _shownAtUptime = State(initialValue: nil)
    }

    private var taskKey: String {
        let pillKey = pill.map { "\($0.accessibilityId)|\($0.title)" } ?? "none"
        return "\(pillKey)|\(hasVisibleContent)|\(isVerificationMode)"
    }

    private var effectiveDisplayedPill: CascadeFloatingSyncPillModel? {
        ChatFloatingPillHysteresisPolicy.effectivePill(
            targetPill: pill,
            hysteresisDisplayedPill: displayedPill,
            hasVisibleContent: hasVisibleContent,
            isVerificationMode: isVerificationMode
        )
    }

    var body: some View {
        let transition: AnyTransition = reduceMotion
            ? .opacity
            : .move(edge: .top).combined(with: .opacity)
        let activePill = effectiveDisplayedPill

        // Always keep a concrete mounted leaf inside `ZStack` (never a conditional `Group`, which
        // drops `.task(id:)` when its child `if let` evaluates to nil so the pill can never appear).
        ZStack {
            Color.clear
                .frame(width: 0, height: 0)
                .accessibilityHidden(true)

            if let activePill {
                AntigravityFloatingLoadingPill(
                    title: activePill.title,
                    isAnimated: isAnimated
                )
                .allowsHitTesting(false)
                .transition(transition)
                .accessibilityIdentifier(activePill.accessibilityId)
            }
        }
        .allowsHitTesting(false)
        .animation(
            isAnimated ? AntigravityMotion.disclosure(reduceMotion: reduceMotion) : nil,
            value: activePill
        )
        .task(id: taskKey) {
            if let target = pill {
                if displayedPill != nil {
                    if displayedPill != target {
                        displayedPill = target
                    }
                    return
                }
                let useDelay = ChatFloatingPillHysteresisPolicy.shouldDelayShow(
                    hasVisibleContent: hasVisibleContent,
                    isVerificationMode: isVerificationMode
                )
                if useDelay {
                    try? await Task.sleep(for: .seconds(ChatFloatingPillHysteresisPolicy.showDelaySeconds))
                    guard !Task.isCancelled else { return }
                }
                shownAtUptime = useDelay ? ProcessInfo.processInfo.systemUptime : nil
                displayedPill = target
            } else if displayedPill != nil {
                if ChatFloatingPillHysteresisPolicy.shouldEnforceMinDwell(
                    hasVisibleContent: hasVisibleContent,
                    isVerificationMode: isVerificationMode
                ), let shownAt = shownAtUptime {
                    let elapsed = ProcessInfo.processInfo.systemUptime - shownAt
                    let remaining = ChatFloatingPillHysteresisPolicy.minVisibleSeconds - elapsed
                    if remaining > 0.01 {
                        try? await Task.sleep(for: .seconds(remaining))
                        guard !Task.isCancelled else { return }
                    }
                }
                shownAtUptime = nil
                displayedPill = nil
            }
        }
    }
}

/// Isolated draft target (project + host) `Menu` bar so unrelated chat/composer updates
/// never diff UIKit's `UIMenu` mid-animation, and live selections run after the collapse morph.
private struct CascadeDraftTargetSelectorBarView: View {
    @Bindable var store: AntigravitySessionStore
    let draft: PendingDraftConversation
    let activeProjectWorkspaceName: String?
    let activeHostDisplayName: String
    let isPendingDraftSendBlocked: Bool

    @State private var deferredSelectionTask: Task<Void, Never>?

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var localSelectableProjects: [ProjectWorkspace] {
        let draftHostId = draft.originInstanceUuid ?? store.activeHost.instanceId
        let draftHostName = draft.originHostName ?? store.activeHost.hostname
        let activeHostScope = AgentsHostFilterScope.localHost(
            id: draftHostId,
            name: draftHostName
        )
        return store.projects.filter { proj in
            guard proj.runtime != .cloud && !proj.isNoProject else { return false }
            if store.pairedLocalHosts.count > 1 {
                return store.projectMatchesHostScope(proj, scope: activeHostScope)
            }
            return true
        }
    }

    private func performAfterMenuCollapse(_ action: @escaping @MainActor () -> Void) {
        deferredSelectionTask?.cancel()
        if store.isVerificationMode {
            action()
            return
        }
        deferredSelectionTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(140))
            guard !Task.isCancelled else { return }
            action()
        }
    }

    var body: some View {
        let isNoProj = AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug)
        let localizedNoProject = lang.t("No Project", "无项目")
        let currentLabel = isNoProj
            ? localizedNoProject
            : (activeProjectWorkspaceName ?? AntigravityCloudDetector.stripProjectScopePrefix(draft.projectSlug))
        let projects = localSelectableProjects

        HStack(spacing: 8) {
            Menu {
                Button {
                    performAfterMenuCollapse {
                        store.updatePendingDraftProject(AntigravityCloudDetector.noProjectDisplayName)
                    }
                } label: {
                    if isNoProj {
                        Label(localizedNoProject, systemImage: "checkmark")
                    } else {
                        Text(localizedNoProject)
                    }
                }
                if !projects.isEmpty {
                    Divider()
                    ForEach(projects) { proj in
                        Button {
                            performAfterMenuCollapse {
                                store.updatePendingDraftProject(proj.id)
                            }
                        } label: {
                            if !isNoProj && (draft.projectSlug == proj.id || draft.projectSlug == proj.name) {
                                Label(proj.name, systemImage: "checkmark")
                            } else {
                                Text(proj.name)
                            }
                        }
                    }
                }
            } label: {
                HStack(spacing: 5) {
                    Text(currentLabel)
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(.horizontal, 11)
                .frame(minHeight: 32)
                .background(AntigravityTheme.surfacePill)
                .overlay(
                    Capsule()
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(Capsule())
            }
            .accessibilityIdentifier("draft-project-selector")

            Spacer(minLength: 8)

            let localHosts = store.pairedLocalHosts
            let selectedHostId = draft.originInstanceUuid ?? store.activeHost.instanceId
            let selectedHostOnline = !isPendingDraftSendBlocked
            let hostDotColor = store.displaySyncState(for: .localHost(id: selectedHostId, name: activeHostDisplayName))
                .hostStatusSlot().swatchColor
            let hostPillLabel = HStack(spacing: 6) {
                Circle()
                    .fill(hostDotColor)
                    .frame(width: 7, height: 7)
                Image(systemName: "desktopcomputer")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(selectedHostOnline ? AntigravityTheme.inkSecondary : AntigravityTheme.statusError)
                Text(activeHostDisplayName)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(selectedHostOnline ? AntigravityTheme.inkReading : AntigravityTheme.statusError)
                    .lineLimit(1)
                    .truncationMode(.tail)
                if localHosts.count > 1 {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }
            .padding(.horizontal, 11)
            .frame(minHeight: 32)
            .background(AntigravityTheme.surfacePill)
            .overlay(
                Capsule()
                    .stroke(
                        selectedHostOnline ? AntigravityTheme.cardBorder : AntigravityTheme.statusError.opacity(0.36),
                        lineWidth: 1
                    )
            )
            .clipShape(Capsule())

            if localHosts.count > 1 {
                Menu {
                    Section(lang.t("Target Device", "目标设备")) {
                        ForEach(localHosts, id: \.instanceId) { host in
                            let isSelected = (host.instanceId == selectedHostId)
                                || (draft.originInstanceUuid == nil && host.hostname == activeHostDisplayName)
                            let status = store.displaySyncState(for: .localHost(id: host.instanceId, name: host.hostname))
                            let hostOnline = status != .unavailable
                            Button {
                                performAfterMenuCollapse {
                                    store.updatePendingDraftHost(instanceId: host.instanceId, hostname: host.hostname)
                                }
                            } label: {
                                Label {
                                    Text(host.hostname)
                                    Text(status.hostStatusText(lang))
                                } icon: {
                                    Image(systemName: isSelected ? "checkmark" : (hostOnline ? "laptopcomputer" : "laptopcomputer.slash"))
                                }
                            }
                            .accessibilityIdentifier("draft-host-option-\(host.instanceId)")
                        }
                    }
                } label: {
                    hostPillLabel
                }
                .accessibilityLabel(lang.t("Switch target device, \(activeHostDisplayName)", "切换目标设备，当前 \(activeHostDisplayName)"))
                .accessibilityIdentifier("draft-host-selector")
            } else {
                hostPillLabel
                    .accessibilityIdentifier("draft-host-selector")
            }
        }
        .onDisappear {
            deferredSelectionTask?.cancel()
            deferredSelectionTask = nil
        }
    }
}

private struct CascadeComposerDockSection<Header: View>: View {
    @Bindable var store: AntigravitySessionStore
    @Bindable var draftState: ChatDraftUIState
    let isActiveSessionCloud: Bool
    let isHostOffline: Bool
    let isSendBlocked: Bool
    var isWaitingForApproval: Bool = false
    var isWaitingForQuestion: Bool = false
    /// False for the static ESDD fixture view, whose sample draft must not overwrite the store draft.
    let persistsDraftToStore: Bool
    @ViewBuilder let header: () -> Header
    @State private var draftSyncTask: Task<Void, Never>? = nil

    var body: some View {
        VStack(spacing: 0) {
            if !draftState.isAutocompletePopupVisible {
                header()
            }

            ChatComposerView(
                store: store,
                isHostOffline: isHostOffline,
                isRemoteSessionOverride: isActiveSessionCloud,
                externalDraftText: $draftState.draftText,
                presentsInlineSlashPopup: false,
                presentsInlineMentionPopup: false,
                isSendBlocked: isSendBlocked,
                onRequestOpenMentions: { token in
                    draftState.isSlashPopupForced = false
                    let updated = MentionAutocompleteEngine.appendMentionTrigger(toDraft: draftState.draftText, token: token)
                    draftState.draftText = updated
                    store.composerDraftText = updated
                    draftState.isMentionPopupDismissed = false
                },
                onRequestOpenActions: {
                    draftState.isMentionPopupDismissed = true
                    store.isSlashPopupDismissedManually = false
                    if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: draftState.draftText) {
                        draftState.draftText = prepared
                        store.composerDraftText = prepared
                        draftState.isSlashPopupForced = false
                    } else {
                        draftState.isSlashPopupForced = true
                    }
                },
                isWaitingForApproval: isWaitingForApproval,
                isWaitingForQuestion: isWaitingForQuestion,
                showsQueuedMessagesPill: false,
                isEditingQueuedMessage: store.isEditingQueuedMessage,
                onConfirmQueuedEdit: {
                    store.commitEditingQueuedMessage(newText: draftState.draftText)
                    draftState.draftText = store.composerDraftText
                },
                onUnsendQueuedEdit: {
                    store.commitEditingQueuedMessage(newText: "")
                    draftState.draftText = store.composerDraftText
                },
                onCancelQueuedEdit: {
                    store.cancelEditingQueuedMessage()
                    draftState.draftText = store.composerDraftText
                },
                onSubmitApprovalFeedback: { text in
                    _ = store.denyPendingApprovalAndSendMessage(text)
                    draftState.draftText = ""
                },
                onSubmitQuestionAnswer: { text in
                    _ = V3DockedQuestionPanelView.submitComposerFreeText(
                        text,
                        store: store,
                        onAnswered: {
                            draftState.draftText = ""
                            store.composerDraftText = ""
                        }
                    )
                },
                onSelectHighlightedAutocomplete: {
                    draftState.selectHighlightedAutocomplete?() ?? false
                }
            )
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, 0)
            .padding(.bottom, 8)
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
            guard newHeight > 1 else { return }
            draftState.latestComposerHeight = newHeight
            if draftState.isAutocompletePopupVisible,
               abs(draftState.composerHeight - newHeight) > 1 {
                draftState.composerHeight = newHeight
            }
        }
        .onChange(of: draftState.draftText) { _, newValue in
            // Debounce per-keystroke writes to global `@Observable store.composerDraftText` (180ms)
            // so rapid typing during pull-to-refresh or history loading never triggers global store churn.
            draftSyncTask?.cancel()
            draftSyncTask = nil
            if persistsDraftToStore {
                if newValue.isEmpty || store.isVerificationMode {
                    if store.composerDraftText != newValue {
                        store.composerDraftText = newValue
                    }
                } else {
                    let pendingText = newValue
                    draftSyncTask = Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(180))
                        guard !Task.isCancelled else { return }
                        draftSyncTask = nil
                        if store.composerDraftText != pendingText {
                            store.composerDraftText = pendingText
                        }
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
        .onChange(of: store.composerDraftText) { _, newValue in
            if draftSyncTask == nil && draftState.draftText != newValue {
                draftState.draftText = newValue
            }
        }
        .onDisappear {
            draftSyncTask?.cancel()
            draftSyncTask = nil
            if persistsDraftToStore && store.composerDraftText != draftState.draftText {
                store.composerDraftText = draftState.draftText
            }
            store.flushPendingComposerDraftPersistence()
        }
    }
}

private struct CascadeAutocompleteOverlay: View {
    @Bindable var store: AntigravitySessionStore
    let draftState: ChatDraftUIState
    let isActiveSessionCloud: Bool
    let isNewConversation: Bool
    let workspaceUri: String
    let instanceUuidOverride: String?
    let hostDisplayName: String?
    let topChromeHeight: CGFloat
    let lang: AppLanguage

    private var activeChatSlashCommands: [SlashCommandItem] {
        guard !store.isSlashPopupDismissedManually else { return [] }
        if draftState.isSlashPopupForced {
            return store.filteredSlashCommands(
                for: "/",
                isRemoteOverride: isActiveSessionCloud,
                isNewConversation: isNewConversation
            )
        }
        return store.filteredSlashCommands(
            for: draftState.draftText,
            isRemoteOverride: isActiveSessionCloud,
            isNewConversation: isNewConversation
        )
    }

    private func handleChatSlashSelection(_ cmd: SlashCommandItem) {
        draftState.isSlashPopupForced = false
        if !cmd.insertsDraftOnSelection {
            draftState.draftText = ""
            store.composerDraftText = ""
            dismissChatKeyboard()
            _ = store.executeImmediateSlashClientAction(cmd)
            return
        }
        let updated = SlashCommandItem.applySelection(cmd, toDraft: draftState.draftText)
        draftState.draftText = updated
        store.composerDraftText = updated
    }

    private var isAwaitingChatSlashMatches: Bool {
        !store.isSlashPopupDismissedManually && store.isAwaitingSlashMatches(
            draft: draftState.draftText,
            hasMatches: false,
            isRemoteAgent: isActiveSessionCloud
        )
    }

    private func activeChatMentionContext(isSlashPopupVisible: Bool) -> MentionMatchContext? {
        guard !draftState.isMentionPopupDismissed, !isSlashPopupVisible else { return nil }
        return MentionAutocompleteEngine.activeMentionContext(in: draftState.draftText)
    }

    private func handleChatMentionSelection(_ candidate: ContextCandidateItem) {
        let chip = MentionAutocompleteEngine.toAttachmentChip(
            candidate: candidate,
            workspaceUri: workspaceUri
        )
        if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
            store.composerAttachments.append(chip)
        }
        let updated = MentionAutocompleteEngine.applySelection(toDraft: draftState.draftText)
        draftState.draftText = updated
        store.composerDraftText = updated
    }

    var body: some View {
        let chatSlashMatches = activeChatSlashCommands
        let isSlashPopupVisible = !chatSlashMatches.isEmpty || isAwaitingChatSlashMatches
        let chatMentionContext = activeChatMentionContext(isSlashPopupVisible: isSlashPopupVisible)
        let isPopupVisible = isSlashPopupVisible || chatMentionContext != nil
        let effectiveTopChrome = max(topChromeHeight, 56)
        let activeComposerHeight: CGFloat = isPopupVisible
            ? (draftState.isAutocompletePopupVisible ? draftState.composerHeight : draftState.latestComposerHeight)
            : 100
        let activeChatBodyHeight: CGFloat = isPopupVisible
            ? (draftState.isAutocompletePopupVisible ? draftState.chatBodyHeight : draftState.latestChatBodyHeight)
            : 520
        let bottomOffset = max(activeComposerHeight, 92) + PocketIonSpacing.s8
        let popupMaxHeight = max(120, activeChatBodyHeight - effectiveTopChrome - bottomOffset - PocketIonSpacing.s2)

        ZStack(alignment: .bottom) {
            if isPopupVisible {
                Color.clear
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.bottom, max(activeComposerHeight, 92))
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
                let workspaceShortName: String? = {
                    let trimmed = workspaceUri
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                        .replacingOccurrences(of: "file://", with: "")
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                    let last = trimmed.split(separator: "/").last.map(String.init)
                    return (last?.isEmpty ?? true) ? nil : last
                }()
                let hasActiveSlashQuery = !draftState.isSlashPopupForced
                    && !(SlashCommandItem.activeSlashContext(in: draftState.draftText)?.query.isEmpty ?? true)
                let showSlashRetry = !isActiveSessionCloud && store.canRetrySlashCommandsDiscovery
                let wsUrisForRetry = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [workspaceUri]
                let cidForRetry: String? = {
                    let raw = store.activeCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !raw.isEmpty, !raw.hasPrefix("cas-"), !raw.hasPrefix("cascade-new-") else { return nil }
                    return raw
                }()
                SlashCommandAutocompletePopupView(
                    commands: chatSlashMatches,
                    workspaceName: workspaceShortName,
                    language: lang,
                    maxHeight: popupMaxHeight,
                    hasActiveQuery: hasActiveSlashQuery,
                    isLoading: !isActiveSessionCloud && store.isRefreshingSlashCommands,
                    onRetry: showSlashRetry ? {
                        Task { @MainActor in
                            await store.refreshSlashCommands(
                                workspaceUris: wsUrisForRetry,
                                cascadeId: cidForRetry,
                                instanceUuidOverride: instanceUuidOverride,
                                force: true,
                                userInitiated: true
                            )
                        }
                    } : nil,
                    onSelect: { cmd in
                        handleChatSlashSelection(cmd)
                    },
                    onTopCommandChanged: { top in
                        draftState.topSlashCommand = top
                        draftState.selectHighlightedAutocomplete = top.map { cmd in
                            {
                                handleChatSlashSelection(cmd)
                                return true
                            }
                        }
                    },
                    onDismiss: {
                        store.isSlashPopupDismissedManually = true
                        draftState.isSlashPopupForced = false
                    }
                )
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, bottomOffset)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            } else if let mentionContext = chatMentionContext {
                ComposerMentionAutocompleteHostView(
                    store: store,
                    mentionContext: mentionContext,
                    isCloudSession: isActiveSessionCloud,
                    workspaceUri: workspaceUri,
                    instanceUuidOverride: instanceUuidOverride,
                    hostDisplayNameOverride: hostDisplayName,
                    language: lang,
                    maxHeight: popupMaxHeight,
                    onSelectCandidate: { candidate in
                        handleChatMentionSelection(candidate)
                    },
                    onSelectGoogleDrive: {
                        if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                            let base = MentionAutocompleteEngine.applySelection(toDraft: draftState.draftText)
                            let updated = MentionAutocompleteEngine.appendMentionTrigger(toDraft: base, token: "@drive:")
                            draftState.draftText = updated
                            store.composerDraftText = updated
                            draftState.isMentionPopupDismissed = false
                        } else {
                            draftState.isMentionPopupDismissed = true
                            dismissChatKeyboard()
                            store.openGlobalCustomizations()
                        }
                    },
                    onTopCandidateChanged: { top in
                        draftState.topMentionCandidate = top
                        draftState.selectHighlightedAutocomplete = top.map { candidate in
                            {
                                handleChatMentionSelection(candidate)
                                return true
                            }
                        }
                    },
                    onDismiss: {
                        draftState.isMentionPopupDismissed = true
                    }
                )
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, bottomOffset)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        // Only animate popup show/hide transitions; animating on every filtered match ID change
        // forces frame-by-frame Liquid Glass material re-resolution on every keystroke.
        .animation(.easeOut(duration: 0.16), value: isPopupVisible)
        .onChange(of: isPopupVisible, initial: true) { _, visible in
            if visible {
                if abs(draftState.chatBodyHeight - draftState.latestChatBodyHeight) > 1 {
                    draftState.chatBodyHeight = draftState.latestChatBodyHeight
                }
                if abs(draftState.composerHeight - draftState.latestComposerHeight) > 1 {
                    draftState.composerHeight = draftState.latestComposerHeight
                }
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
            of: "\(isSlashPopupVisible)|\(store.isLiveBackendConnected)|\(workspaceUri)|\(instanceUuidOverride ?? "")",
            initial: true
        ) { _, _ in
            let wsUris = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [workspaceUri]
            let cid: String? = {
                let raw = store.activeCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !raw.isEmpty, !raw.hasPrefix("cas-"), !raw.hasPrefix("cascade-new-") else { return nil }
                return raw
            }()
            let hostOverride = instanceUuidOverride
            guard isSlashPopupVisible,
                  !isActiveSessionCloud,
                  !store.isVerificationMode,
                  store.hasPairedBackend || store.isLiveBackendConnected,
                  store.needsSlashCommandsRefresh(workspaceUris: wsUris, instanceUuidOverride: hostOverride) else {
                return
            }
            Task { @MainActor in
                await store.refreshSlashCommands(
                    workspaceUris: wsUris,
                    cascadeId: cid,
                    instanceUuidOverride: hostOverride,
                    force: false,
                    userInitiated: true
                )
            }
        }
    }
}

#if canImport(UIKit)
/// Bridges a native `UIRefreshControl` directly onto the enclosing `UIScrollView` so pull-to-refresh
/// can be dynamically enabled/disabled without changing SwiftUI `ScrollView` structural identity
/// (never resetting scroll position) and without showing a phantom spinner while loading.
private struct ChatScrollViewPullToRefreshBridge: UIViewRepresentable {
    let isEnabled: Bool
    var onAttachScrollView: ((UIScrollView?) -> Void)? = nil
    let action: @MainActor () async -> Void

    final class ProbeView: UIView {
        var onHierarchyChanged: (() -> Void)?

        override func didMoveToSuperview() {
            super.didMoveToSuperview()
            onHierarchyChanged?()
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            onHierarchyChanged?()
        }
    }

    @MainActor
    final class Coordinator: NSObject {
        var isEnabled: Bool
        var onAttachScrollView: ((UIScrollView?) -> Void)?
        var action: @MainActor () async -> Void
        let refreshControl = AntigravityRefreshControl()
        weak var attachedScrollView: UIScrollView?
        private var refreshTask: Task<Void, Never>?

        init(
            isEnabled: Bool,
            onAttachScrollView: ((UIScrollView?) -> Void)?,
            action: @escaping @MainActor () async -> Void
        ) {
            self.isEnabled = isEnabled
            self.onAttachScrollView = onAttachScrollView
            self.action = action
            super.init()
            refreshControl.addTarget(self, action: #selector(handleValueChanged), for: .valueChanged)
        }

        func sync(from probeView: UIView) {
            if attachedScrollView == nil {
                attachedScrollView = findEnclosingScrollView(from: probeView)
                if let scrollView = attachedScrollView {
                    onAttachScrollView?(scrollView)
                }
            }
            guard let scrollView = attachedScrollView else { return }
            if isEnabled {
                if scrollView.refreshControl !== refreshControl {
                    scrollView.refreshControl = refreshControl
                }
            } else if !refreshControl.isRefreshing {
                if scrollView.refreshControl === refreshControl {
                    scrollView.refreshControl = nil
                }
            }
        }

        func detach() {
            refreshTask?.cancel()
            refreshTask = nil
            if refreshControl.isRefreshing {
                refreshControl.endRefreshing()
            }
            if attachedScrollView?.refreshControl === refreshControl {
                attachedScrollView?.refreshControl = nil
            }
            attachedScrollView = nil
            onAttachScrollView?(nil)
        }

        @objc private func handleValueChanged() {
            guard isEnabled, refreshTask == nil else {
                refreshControl.endRefreshing()
                return
            }
            let runAction = action
            refreshTask = Task { @MainActor [weak self] in
                defer {
                    self?.refreshTask = nil
                    self?.refreshControl.endRefreshing()
                    if let self, !self.isEnabled, self.attachedScrollView?.refreshControl === self.refreshControl {
                        self.attachedScrollView?.refreshControl = nil
                    }
                }
                await runAction()
            }
        }

        private func findEnclosingScrollView(from view: UIView) -> UIScrollView? {
            var current: UIView? = view.superview
            while let candidate = current {
                if let scrollView = candidate as? UIScrollView {
                    return scrollView
                }
                current = candidate.superview
            }
            return nil
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(isEnabled: isEnabled, onAttachScrollView: onAttachScrollView, action: action)
    }

    func makeUIView(context: Context) -> ProbeView {
        let view = ProbeView(frame: .zero)
        view.isHidden = true
        view.isUserInteractionEnabled = false
        let coordinator = context.coordinator
        view.onHierarchyChanged = { [weak view] in
            guard let view else { return }
            coordinator.sync(from: view)
        }
        return view
    }

    func updateUIView(_ uiView: ProbeView, context: Context) {
        context.coordinator.isEnabled = isEnabled
        context.coordinator.onAttachScrollView = onAttachScrollView
        context.coordinator.action = action
        context.coordinator.sync(from: uiView)
    }

    static func dismantleUIView(_ uiView: ProbeView, coordinator: Coordinator) {
        uiView.onHierarchyChanged = nil
        coordinator.detach()
    }
}
// MARK: - UICollectionView-Backed Live Chat Timeline (Long-Term Root-Cause Fix)

/// Space around a message, worked out once while the list is built (`ChatRowSpacingPolicy`).
private struct ChatRowGap: Equatable {
    var top: CGFloat = 0
    var bottom: CGFloat = 0
}

/// Lightweight equatable row descriptor for `UICollectionViewDiffableDataSource` so only rows
/// whose own rendered fields actually changed are reconfigured in place.
/// Keeping `.evidenceGroupHeader` and `.evidenceStepRow` isolated from unrelated streaming/host
/// fields prevents expanded historical tool-call cards from reconfiguring on every streaming tick.
private enum ChatTimelineEntry: Identifiable, Equatable {
    static let historyTopStatusSlotId = "chat-history-top-status-slot"

    case historyTopStatusSlot(
        topState: HistoryPaginationTopState,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        earlierCount: Int,
        showExplicitLoadEarlierPill: Bool = false
    )
    case singleStep(
        step: CascadeStep,
        isTrailingItem: Bool,
        gap: ChatRowGap,
        feedback: MessageFeedbackKind?,
        isTargetHostOnline: Bool,
        isCloudConversation: Bool,
        hasWorkspace: Bool,
        isHistoricalFork: Bool,
        isLastUserStepForFailedMatch: Bool,
        isForkingConversation: Bool,
        showAssistantFooter: Bool,
        isLatestAssistantReply: Bool,
        isAgentReplyInCurrentTurn: Bool
    )
    case evidenceGroupHeader(
        groupId: String,
        stepCount: Int,
        hasActiveStep: Bool,
        metadata: CascadeEvidenceGroupMetadata,
        currentStep: CascadeStep?,
        resolvedOutcome: CascadeEvidenceGroupOutcome,
        isExpanded: Bool,
        isTrailingItem: Bool,
        isPlanExpanded: Bool,
        isActivelyStreamingTrailing: Bool
    )
    case toolGroup(String, ToolGroupSummary, Bool, EvidenceRowPosition)
    case evidenceNoteRow(groupId: String, step: CascadeStep, position: EvidenceRowPosition)
    case evidenceWorkRow(
        groupId: String,
        key: String,
        summary: EvidenceWorkSummary,
        expanded: Bool,
        position: EvidenceRowPosition
    )
    case evidenceStepRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition,
        isLiveTail: Bool,
        isTerminalExpanded: Bool,
        outputSource: String?
    )
    case evidenceShowMoreRow(
        groupId: String,
        remainingCount: Int,
        position: EvidenceRowPosition
    )
    case evidenceLiveStatusRow(
        groupId: String,
        label: String?,
        position: EvidenceRowPosition
    )
    case evidenceWaitingRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition
    )
    case subagentBlockedHeader(count: Int)
    case subagentWaiting(CascadeStep)
    case backgroundSummary(Int, topSpacing: CGFloat)
    case trailingLiveRunning(sentence: String, startedAt: Date?, showClock: Bool)
    case offlineReconnecting(
        isNoInternet: Bool,
        hostName: String,
        lastUpdatedAt: Date?,
        pendingOutboxCount: Int,
        isUncachedEmpty: Bool
    )
    case queuedInlineSection(
        slots: [QueuedInlineSlot],
        editingItemId: String?,
        captionState: QueuedInlineCaptionState,
        topSpacing: CGFloat
    )

    var id: String {
        switch self {
        case .historyTopStatusSlot:
            return Self.historyTopStatusSlotId
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _):
            return "\(step.displayId)-\(step.type.rawValue)"
        case .evidenceGroupHeader(let groupId, _, _, _, _, _, _, _, _, _):
            return groupId
        case .toolGroup(let key, _, _, _):
            return key
        case .evidenceNoteRow(let groupId, let step, _):
            return "\(groupId)-note-\(step.id)"
        case .evidenceWorkRow(_, let key, _, _, _):
            return key
        case .evidenceStepRow(let groupId, let step, _, _, _, _):
            return "\(groupId)-step-\(step.displayId)"
        case .evidenceShowMoreRow(let groupId, _, _):
            return "\(groupId)-show-more"
        case .evidenceLiveStatusRow(let groupId, _, _):
            return "\(groupId)-live-status"
        case .evidenceWaitingRow(let groupId, let step, _):
            return "\(groupId)-waiting-\(step.displayId)"
        case .subagentBlockedHeader:
            return "chat-subagent-blocked-header"
        case .subagentWaiting(let step):
            return "subagent-waiting-\(step.waitingInteractionKey)"
        case .backgroundSummary: return "chat-background-tasks"
        case .trailingLiveRunning:
            return "chat-trailing-live-running-line"
        case .offlineReconnecting:
            return "chat-offline-reconnecting-line"
        case .queuedInlineSection:
            return "chat-queued-inline-section"
        }
    }

    var isContentRow: Bool {
        if case .historyTopStatusSlot = self { return false }
        return true
    }

    /// Empty space at the top of the cell, above what the reader sees of the row.
    var spaceAbove: CGFloat {
        if case .singleStep(_, _, let gap, _, _, _, _, _, _, _, _, _, _) = self { return gap.top }
        return 0
    }

    /// Classifies rows by SwiftUI view tree shape so `UICollectionView` only recycles cells across
    /// compatible `UIHostingConfiguration` graphs and never tears down markdown/WebView subtrees on reuse.
    enum CellReuseKind {
        case userPrompt
        case assistantMarkdown
        case assistantRichEmbed
        case evidenceGroupHeader
        case evidenceNoteRow
        case evidenceStepRow
        case evidenceShowMoreRow
        case evidenceRailChrome
        case interactiveOrSpecial
        case chrome
    }

    var reuseKind: CellReuseKind {
        switch self {
        case .historyTopStatusSlot, .subagentBlockedHeader, .backgroundSummary, .offlineReconnecting:
            return .chrome
        case .evidenceGroupHeader:
            return .evidenceGroupHeader
        case .evidenceNoteRow:
            return .evidenceNoteRow
        case .evidenceStepRow:
            return .evidenceStepRow
        case .evidenceShowMoreRow:
            return .evidenceShowMoreRow
        case .toolGroup, .evidenceWorkRow, .evidenceLiveStatusRow, .evidenceWaitingRow, .trailingLiveRunning:
            return .evidenceRailChrome
        case .subagentWaiting, .queuedInlineSection:
            return .interactiveOrSpecial
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _):
            if step.isWaitingForUser || step.effectiveRequestedInteraction != nil {
                return .interactiveOrSpecial
            }
            switch step.type {
            case .userInput:
                return .userPrompt
            case .plannerResponse, .notifyUser:
                if let text = step.plannerResponse?.response,
                   (text.contains("<agent-embed") || text.contains("```mermaid") || text.contains("~~~mermaid")) {
                    return .assistantRichEmbed
                }
                return .assistantMarkdown
            default:
                return .interactiveOrSpecial
            }
        }
    }
}

/// Minimal `UICollectionView` subclass that notifies `ChatTimelineViewController` whenever
/// `contentSize` or `bounds.size` changes (for example, `UIHostingConfiguration` self-sizing
/// or composer height changes) so bottom-pinned timelines stay flush and occlusion never goes stale.
private final class TimelineCollectionView: UICollectionView {
    private var lastReportedContentSize: CGSize = .zero
    private var lastReportedBoundsSize: CGSize = .zero
    var onWillLayoutForBoundsChange: (@MainActor () -> Void)?
    var onLayoutMetricsChanged: (@MainActor (_ contentSizeChanged: Bool, _ boundsSizeChanged: Bool) -> Void)?

    override func layoutSubviews() {
        let boundsHeightChanged = lastReportedBoundsSize.height > 0.5
            && abs(bounds.size.height - lastReportedBoundsSize.height) > 0.5
        if boundsHeightChanged {
            onWillLayoutForBoundsChange?()
        }
        super.layoutSubviews()
        let contentSizeChanged = abs(contentSize.width - lastReportedContentSize.width) > 0.5
            || abs(contentSize.height - lastReportedContentSize.height) > 0.5
        let boundsSizeChanged = abs(bounds.size.width - lastReportedBoundsSize.width) > 0.5
            || abs(bounds.size.height - lastReportedBoundsSize.height) > 0.5
        if contentSizeChanged || boundsSizeChanged {
            lastReportedContentSize = contentSize
            lastReportedBoundsSize = bounds.size
            onLayoutMetricsChanged?(contentSizeChanged, boundsSizeChanged)
        }
    }
}

/// UIKit `UICollectionView` timeline controller using `UICollectionViewCompositionalLayout`,
/// `UICollectionViewDiffableDataSource`, and iOS 16+ `UIHostingConfiguration` for true cell
/// recycling, atomic top-prepend `contentOffset` compensation, native `UIRefreshControl`,
/// and interactive keyboard dismissal — permanently eliminating SwiftUI `LazyVStack`
/// virtualization blank-screen flashes and scroll-to-bottom overshoot.
@MainActor
private final class ChatTimelineViewController: UIViewController, UICollectionViewDelegate {
    private var collectionView: TimelineCollectionView!
    private var dataSource: UICollectionViewDiffableDataSource<Int, String>!
    private var refreshControlInstance: AntigravityRefreshControl?

    private struct PendingDeferredUpdate {
        let cascadeId: String
        let migratedFromCascadeId: String?
        let selectionGeneration: UInt64
        let entries: [ChatTimelineEntry]
        let renderFingerprint: Int
        let foldGeneration: UInt64
        let expandedEvidenceGroupCount: Int
        let topContentInset: CGFloat
        let canSupportPullToRefresh: Bool
        let isPullToRefreshEnabled: Bool
        let isCascadeStreaming: Bool
        let isVerificationMode: Bool
        let hiddenPrefixCount: Int
        let hasUnloadedServerHistoryPrefix: Bool
        let oldestLoadedStepIndex: Int
        let firstRenderedItemId: String?
        let liveLineItemId: String?
        let isAutoScrollPinnedToBottom: Bool
        let scrollToBottomNonce: Int
        let hasSettledInitialScroll: Bool
    }

    private var entriesById: [String: ChatTimelineEntry] = [:]
    private var reuseKindById: [String: ChatTimelineEntry.CellReuseKind] = [:]
    private var currentItemIds: [String] = []
    private var liveLineIndexPath: IndexPath?
    private var pendingDeferredUpdate: PendingDeferredUpdate?
    private var lastCascadeId: String = ""
    private var lastSelectionGeneration: UInt64 = 0
    private var reportedFirstRowVisible = false
    private var reportedReadableBodyVisible = false
    private var reportedLatestReplyVisible = false
    private var reportedTerminalOutcomeVisible = false
    private var reportedVisibleContent = false
    private var reportedReadableContent = false
    private var snapshotHasContentEntry = false
    private var snapshotHasReadableBodyEntry = false
    private var snapshotHasReadableContentEntry = false
    private var snapshotHasLatestReplyEntry = false
    private var snapshotHasTerminalOutcomeEntry = false

    private var hasSatisfiedAllVisibleMilestones: Bool {
        (!snapshotHasContentEntry || (reportedFirstRowVisible && reportedVisibleContent))
            && (!snapshotHasReadableBodyEntry || reportedReadableBodyVisible)
            && (!snapshotHasReadableContentEntry || reportedReadableContent)
            && (!snapshotHasLatestReplyEntry || reportedLatestReplyVisible)
            && (!snapshotHasTerminalOutcomeEntry || reportedTerminalOutcomeVisible)
    }
    var onVisibilityMilestone: (@MainActor (String, String) -> Void)?
    var onFirstVisibleContent: (@MainActor (String) -> Void)?
    var onFirstReadableContent: (@MainActor (String) -> Void)?
    private var lastRenderFingerprint: Int = 0
    private var lastFoldGeneration: UInt64 = 0
    private var lastScrollToBottomNonce: Int = 0
    private var lastExpandedEvidenceGroupCount: Int = 0
    private var canSupportPullToRefresh: Bool = false
    private var isPullToRefreshEnabled: Bool = false
    private var isCascadeStreaming: Bool = false
    private var isVerificationMode: Bool = false
    private var lastRefreshEndedAtUptime: TimeInterval = 0
    private var refreshInitialItemCount: Int = 0
    private var hiddenPrefixCount: Int = 0
    private var hasUnloadedServerHistoryPrefix: Bool = false
    private var oldestLoadedStepIndex: Int = 0
    private var firstRenderedItemId: String?
    private var liveLineItemId: String?
    private var isAutoScrollPinnedToBottom: Bool = true
    private var hasSettledInitialScroll: Bool = false
    private var shouldPinToBottomOnLayout: Bool = false
    private var isAdjustingContentOffset: Bool = false
    private var isInLayoutCallback: Bool = false
    private var isUserDragging: Bool = false
    private var lastReportedOccluded: Bool?
    private var lastReportedScrollable: Bool?
    private var lastReportedLiveLineVisible: Bool?
    private var lastBoundsHeight: CGFloat = 0
    /// Height of the header over the list.
    private var topContentInset: CGFloat = 0
    /// What the safe area adds to the list's own inset.
    private var safeTopInset: CGFloat = 0
    private var isPerformingRefresh: Bool = false
    private var isUpdatingFromSwiftUI: Bool = false
    private var isTopStallActive: Bool = false
    private var velocitySmoother = ChatScrollVelocitySmoother()
    private var lastQuantizedScrollKey: ChatScrollQuantizedKey?
    private var activeApplyConfiguredIds: ((String) -> Void)?

    /// A row that keeps its place on screen while rows above or below it come and go.
    private struct HeldRow {
        let id: String
        /// Top of what the reader sees of it, from the top of the list's bounds.
        let screenY: CGFloat
    }

    private struct TappedRow {
        let id: String
        let uptime: TimeInterval
        let contentHeight: CGFloat
        /// Its change is on screen; what still comes while the row is held is not animated.
        var isShown = false
    }

    /// What was on screen before rows folded or opened, for the short fade after it.
    private struct FoldMotion {
        enum Kind { case turnEnded, opened, closed }
        let kind: Kind
        let held: HeldRow
        /// First row below the tapped one that is there before and after.
        let following: HeldRow?
        /// Picture of the rows that leave: they are gone from the list by the time they fade.
        let leaving: UIView?
        let leavingScreenY: CGFloat
    }

    /// Within this distance from the end the list follows new messages.
    private static let followDistance: CGFloat = 48
    private var tappedRow: TappedRow?
    private weak var leavingRowsPicture: UIView?

    var onPullToRefresh: (@MainActor () async -> Void)?
    var onOcclusionChanged: (@MainActor (Bool) -> Void)?
    var onScrollabilityChanged: (@MainActor (Bool) -> Void)?
    var onLiveLineVisibilityChanged: (@MainActor (Bool) -> Void)?
    var onUserScrollingChanged: (@MainActor (Bool) -> Void)?
    var onAutoScrollPinnedChanged: (@MainActor (Bool) -> Void)?
    var onScrollViewportChanged: (@MainActor (_ signals: ViewportScrollSignals, _ topContentRowId: String?, _ distanceFromBottomPts: Double) -> Void)?
    var onRecordAnchorDrift: (@MainActor (_ driftPts: Double) -> Void)?
    var onTopStallStateChanged: (@MainActor (_ isStalled: Bool) -> Void)?
    var configureCell: (@MainActor (UICollectionViewCell, ChatTimelineEntry) -> Void)?

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear

        let layout = Self.makeLayout()
        collectionView = TimelineCollectionView(frame: view.bounds, collectionViewLayout: layout)
        collectionView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        collectionView.backgroundColor = .clear
        collectionView.alwaysBounceVertical = true
        collectionView.keyboardDismissMode = .interactive
        collectionView.selfSizingInvalidation = .enabledIncludingConstraints
        collectionView.contentInsetAdjustmentBehavior = .automatic
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            collectionView.topEdgeEffect.style = .soft
        }
        #endif
        collectionView.delegate = self
        collectionView.accessibilityIdentifier = "chat-steps-list"
        collectionView.onWillLayoutForBoundsChange = { [weak self] in
            self?.preAlignContentOffsetForBoundsChangeIfNeeded()
        }
        collectionView.onLayoutMetricsChanged = { [weak self] contentSizeChanged, boundsSizeChanged in
            self?.handleLayoutMetricsChanged(
                contentSizeChanged: contentSizeChanged,
                boundsSizeChanged: boundsSizeChanged
            )
        }
        view.addSubview(collectionView)

        func makeRegistration() -> UICollectionView.CellRegistration<UICollectionViewCell, String> {
            UICollectionView.CellRegistration<UICollectionViewCell, String> { [weak self] cell, _, itemId in
                guard let self else {
                    cell.contentConfiguration = nil
                    return
                }
                self.activeApplyConfiguredIds?(itemId)
                self.applyContentConfiguration(to: cell, itemId: itemId)
            }
        }
        let userPromptRegistration = makeRegistration()
        let assistantMarkdownRegistration = makeRegistration()
        let assistantRichEmbedRegistration = makeRegistration()
        let evidenceHeaderRegistration = makeRegistration()
        let evidenceNoteRegistration = makeRegistration()
        let evidenceStepRegistration = makeRegistration()
        let evidenceShowMoreRegistration = makeRegistration()
        let evidenceRailChromeRegistration = makeRegistration()
        let interactiveSpecialRegistration = makeRegistration()
        let chromeRegistration = makeRegistration()

        dataSource = UICollectionViewDiffableDataSource<Int, String>(collectionView: collectionView) { [weak self] collectionView, indexPath, itemId in
            let reuseKind = self?.reuseKindById[itemId] ?? .interactiveOrSpecial
            let registration: UICollectionView.CellRegistration<UICollectionViewCell, String>
            switch reuseKind {
            case .userPrompt:
                registration = userPromptRegistration
            case .assistantMarkdown:
                registration = assistantMarkdownRegistration
            case .assistantRichEmbed:
                registration = assistantRichEmbedRegistration
            case .evidenceGroupHeader:
                registration = evidenceHeaderRegistration
            case .evidenceNoteRow:
                registration = evidenceNoteRegistration
            case .evidenceStepRow:
                registration = evidenceStepRegistration
            case .evidenceShowMoreRow:
                registration = evidenceShowMoreRegistration
            case .evidenceRailChrome:
                registration = evidenceRailChromeRegistration
            case .interactiveOrSpecial:
                registration = interactiveSpecialRegistration
            case .chrome:
                registration = chromeRegistration
            }
            return collectionView.dequeueConfiguredReusableCell(using: registration, for: indexPath, item: itemId)
        }
    }

    private func applyContentConfiguration(to cell: UICollectionViewCell, itemId: String) {
        guard let entry = entriesById[itemId], let configureCell else {
            cell.contentConfiguration = nil
            return
        }
        configureCell(cell, entry)
    }

    private static func makeLayout() -> UICollectionViewCompositionalLayout {
        UICollectionViewCompositionalLayout { _, _ in
            let itemSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(44)
            )
            let item = NSCollectionLayoutItem(layoutSize: itemSize)
            let groupSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(44)
            )
            let group = NSCollectionLayoutGroup.vertical(layoutSize: groupSize, subitems: [item])
            let section = NSCollectionLayoutSection(group: group)
            section.contentInsets = NSDirectionalEdgeInsets(
                top: 8,
                leading: PocketIonSpacing.s16,
                bottom: 64,
                trailing: PocketIonSpacing.s16
            )
            return section
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let currentHeight = collectionView.bounds.height
        let boundsHeightChanged = abs(currentHeight - lastBoundsHeight) > 0.5
        if currentHeight > 0
            && !isUserDragging
            && !isAdjustingContentOffset
            && !currentItemIds.isEmpty
            && (shouldPinToBottomOnLayout || (isAutoScrollPinnedToBottom && boundsHeightChanged)) {
            if lastBoundsHeight == 0 {
                scrollToBottom(targetId: nil, animated: false)
            } else {
                snapContentOffsetFlushToBottomIfNeeded()
            }
        }
        if currentHeight > 0 {
            lastBoundsHeight = currentHeight
        }
        reportOcclusionIfNeeded(deferCallback: true)
    }

    private func handleLayoutMetricsChanged(contentSizeChanged: Bool, boundsSizeChanged: Bool) {
        guard let collectionView, !isInLayoutCallback else { return }
        isInLayoutCallback = true
        defer { isInLayoutCallback = false }
        applyTopInset()
        if isHoldingTappedRow {
            // A row opened its own detail: the row stays, so the end of the list is not followed.
            if contentSizeChanged && !isAdjustingContentOffset && !isUserDragging {
                followEndAfterTap()
            }
        } else if !isAdjustingContentOffset
            && !isUserDragging
            && !currentItemIds.isEmpty
            && collectionView.bounds.height > 0
            && (shouldPinToBottomOnLayout || (isAutoScrollPinnedToBottom && (contentSizeChanged || boundsSizeChanged))) {
            snapContentOffsetFlushToBottomIfNeeded()
        }
        reportOcclusionIfNeeded(deferCallback: true)
    }

    /// A short conversation sits above the input box, so the answer stays where it is when the work folds: the room that
    /// is left goes above the first message. A long one starts under the header.
    private func applyTopInset() {
        guard let collectionView else { return }
        let insets = collectionView.adjustedContentInset
        let isRefreshing = isRefreshControlSettling
        // A refresh adds its own height to the inset; the room must not follow it.
        if !isRefreshing { safeTopInset = insets.top - collectionView.contentInset.top }
        let room = currentItemIds.isEmpty
            ? 0
            : collectionView.bounds.height - insets.bottom - collectionView.contentSize.height - safeTopInset
        let top = max(topContentInset, room)
        if top < collectionView.contentInset.top - 0.5 || (!isRefreshing && top > collectionView.contentInset.top + 0.5) {
            collectionView.contentInset.top = top
        }
        if abs(collectionView.verticalScrollIndicatorInsets.top - topContentInset) > 0.5 {
            collectionView.verticalScrollIndicatorInsets.top = topContentInset
        }
        let minY = -(top + safeTopInset)
        guard !isRefreshing, !isAdjustingContentOffset, !collectionView.isTracking, !collectionView.isDecelerating,
              room > topContentInset || collectionView.contentOffset.y < minY,
              abs(collectionView.contentOffset.y - minY) > 0.5 else { return }
        isAdjustingContentOffset = true
        defer { isAdjustingContentOffset = false }
        collectionView.contentOffset.y = minY
    }

    private func preAlignContentOffsetForBoundsChangeIfNeeded() {
        guard let collectionView,
              !isAdjustingContentOffset,
              !isUserDragging,
              !currentItemIds.isEmpty,
              collectionView.bounds.height > 0,
              (shouldPinToBottomOnLayout || isAutoScrollPinnedToBottom) else {
            return
        }
        let minY = -collectionView.adjustedContentInset.top
        let maxY = max(
            minY,
            collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
        )
        guard abs(collectionView.bounds.origin.y - maxY) > 0.5 else { return }
        isAdjustingContentOffset = true
        defer { isAdjustingContentOffset = false }
        collectionView.bounds.origin.y = maxY
    }

    private var isRefreshControlSettling: Bool {
        if refreshControlInstance?.isRefreshing == true || isPerformingRefresh {
            return true
        }
        return lastRefreshEndedAtUptime > 0
            && (ProcessInfo.processInfo.systemUptime - lastRefreshEndedAtUptime) < 0.30
    }

    // MARK: Rows that stay where they are

    /// The reader taps a row that opens or closes: what is under it changes, the row itself stays.
    func holdTappedRow(_ rowId: String) {
        guard let collectionView else { return }
        tappedRow = TappedRow(
            id: rowId,
            uptime: ProcessInfo.processInfo.systemUptime,
            contentHeight: collectionView.contentSize.height
        )
        shouldPinToBottomOnLayout = false
    }

    /// Long enough for the change to reach the list and for a row to finish its own animation.
    private var isHoldingTappedRow: Bool {
        guard let tappedRow else { return false }
        return ProcessInfo.processInfo.systemUptime - tappedRow.uptime < 0.6
    }

    private var distanceFromEnd: CGFloat {
        AntigravityScrollOcclusionMetrics.distanceFromBottom(
            contentOffsetY: collectionView.contentOffset.y,
            contentHeight: collectionView.contentSize.height,
            containerHeight: collectionView.bounds.height,
            bottomInset: collectionView.adjustedContentInset.bottom
        )
    }

    /// More below than before the tap: the reader is in the middle of it now, so new messages must not pull them away.
    private func followEndAfterTap() {
        guard let tappedRow else { return }
        let hasGrown = collectionView.contentSize.height > tappedRow.contentHeight + 0.5
        setFollowsEnd(distanceFromEnd <= (hasGrown ? 1 : Self.followDistance))
    }

    private func setFollowsEnd(_ follows: Bool) {
        guard isAutoScrollPinnedToBottom != follows else { return }
        isAutoScrollPinnedToBottom = follows
        Task { @MainActor [weak self] in
            guard let self, self.isAutoScrollPinnedToBottom == follows else { return }
            self.onAutoScrollPinnedChanged?(follows)
        }
    }

    /// Place of a visible row that is there before and after the update. The space above a row can change with what
    /// stands over it, so its text is what is held, not its cell.
    private func heldRow(
        _ rowId: String,
        from previousEntriesById: [String: ChatTimelineEntry]
    ) -> HeldRow? {
        guard let previous = previousEntriesById[rowId],
              let next = entriesById[rowId],
              let indexPath = dataSource.indexPath(for: rowId),
              collectionView.cellForItem(at: indexPath) != nil,
              let attributes = collectionView.layoutAttributesForItem(at: indexPath) else {
            return nil
        }
        return HeldRow(
            id: rowId,
            screenY: attributes.frame.minY + previous.spaceAbove - next.spaceAbove - collectionView.contentOffset.y
        )
    }

    /// Scrolls, without animation, until `row` is where it was. Rows that come into view above it are measured for the
    /// first time, so it can take a second pass. At the ends of the list the row moves by what is missing.
    private func keepInPlace(_ row: HeldRow) {
        guard let indexPath = dataSource.indexPath(for: row.id) else { return }
        for _ in 0..<3 {
            guard let attributes = collectionView.layoutAttributesForItem(at: indexPath) else { return }
            let minY = -collectionView.adjustedContentInset.top
            let maxY = max(
                minY,
                collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
            )
            let targetY = min(maxY, max(minY, attributes.frame.minY - row.screenY))
            guard abs(targetY - collectionView.contentOffset.y) > 0.5 else { return }
            collectionView.contentOffset = CGPoint(x: collectionView.contentOffset.x, y: targetY)
            collectionView.layoutIfNeeded()
        }
    }

    private func screenY(ofRow rowId: String) -> CGFloat? {
        guard let indexPath = dataSource.indexPath(for: rowId),
              let attributes = collectionView.layoutAttributesForItem(at: indexPath) else {
            return nil
        }
        return attributes.frame.minY - collectionView.contentOffset.y
    }

    /// Call before the snapshot is applied: notes where rows are and takes a picture of the ones that leave.
    private func prepareFoldMotion(
        around held: HeldRow,
        isTap: Bool,
        previousIds: [String],
        newIds: [String]
    ) -> FoldMotion? {
        guard !isVerificationMode, !isCascadeStreaming, !isUserDragging,
              !UIAccessibility.isReduceMotionEnabled,
              collectionView.window != nil else {
            return nil
        }
        let bounds = collectionView.bounds
        func picture(from start: CGFloat, to end: CGFloat) -> UIView? {
            let top = max(0, start)
            let height = min(bounds.height, end) - top
            guard height > 1 else { return nil }
            return collectionView.resizableSnapshotView(
                from: CGRect(x: bounds.minX, y: bounds.minY + top, width: bounds.width, height: height),
                afterScreenUpdates: false,
                withCapInsets: .zero
            )
        }
        guard let before = previousIds.firstIndex(of: held.id),
              let after = newIds.firstIndex(of: held.id) else {
            return nil
        }
        guard isTap else {
            // A turn without work has nothing to fold.
            guard previousIds[..<before] != newIds[..<after] else { return nil }
            return FoldMotion(
                kind: .turnEnded,
                held: held,
                following: nil,
                leaving: picture(from: 0, to: held.screenY),
                leavingScreenY: 0
            )
        }
        let nextBefore = before + 1 < previousIds.count ? previousIds[before + 1] : nil
        let nextAfter = after + 1 < newIds.count ? newIds[after + 1] : nil
        // Rows went in between when the row that followed is still there, further down.
        let isOpening = nextBefore == nextAfter || (nextBefore.map { entriesById[$0] != nil } ?? true)
        let following = (isOpening ? nextBefore : nextAfter).flatMap { id in
            screenY(ofRow: id).map { HeldRow(id: id, screenY: $0) }
        }
        let endOfTapped = dataSource.indexPath(for: held.id)
            .flatMap { collectionView.layoutAttributesForItem(at: $0) }
            .map { $0.frame.maxY - bounds.minY } ?? held.screenY
        let leavingTop = isOpening ? (following?.screenY ?? bounds.height) : endOfTapped
        let leavingBottom = isOpening ? bounds.height : (following?.screenY ?? bounds.height)
        return FoldMotion(
            kind: isOpening ? .opened : .closed,
            held: held,
            following: following,
            leaving: picture(from: leavingTop, to: leavingBottom),
            leavingScreenY: max(0, leavingTop)
        )
    }

    /// Opacity and position of the cells on screen, on the GPU, after the list is in its final layout: rows that leave
    /// fade out, rows that arrive fade in, and what is below glides to its new place.
    private func playFoldMotion(_ motion: FoldMotion, previousEntriesById: [String: ChatTimelineEntry]) {
        guard let heldPath = dataSource.indexPath(for: motion.held.id) else { return }
        let visible = collectionView.indexPathsForVisibleItems
        let heldShift = screenY(ofRow: motion.held.id).map { motion.held.screenY - $0 } ?? 0
        let followingPath = motion.following.flatMap { dataSource.indexPath(for: $0.id) }
        var followingShift: CGFloat = 0
        if let following = motion.following, let nowY = screenY(ofRow: following.id) {
            // Rows from far below come in from the edge of the screen, not from where they were.
            followingShift = min(following.screenY, collectionView.bounds.height) - nowY
        }

        var arriving: [UIView] = []
        var moving: [UIView] = []
        for indexPath in visible {
            guard let cell = collectionView.cellForItem(at: indexPath),
                  let rowId = dataSource.itemIdentifier(for: indexPath) else { continue }
            let isNew = previousEntriesById[rowId] == nil
            let fades = motion.kind == .turnEnded ? (indexPath < heldPath || isNew) : isNew
            if fades {
                cell.contentView.alpha = 0
                arriving.append(cell.contentView)
                continue
            }
            let shift: CGFloat
            if let followingPath, indexPath >= followingPath {
                shift = followingShift
            } else {
                shift = heldShift
            }
            if abs(shift) > 0.5 {
                cell.contentView.transform = CGAffineTransform(translationX: 0, y: shift)
                moving.append(cell.contentView)
            }
        }
        if motion.kind != .turnEnded, let cell = collectionView.cellForItem(at: heldPath) {
            // The plan inside the tapped cell, and a command's output, come and go with its content.
            let fade = CATransition()
            fade.type = .fade
            fade.duration = 0.25
            fade.timingFunction = CAMediaTimingFunction(name: .easeOut)
            cell.layer.add(fade, forKey: "chatFoldDissolve")
        }

        let showsFollowing = followingPath.map { collectionView.cellForItem(at: $0) != nil } ?? false
        if let leaving = motion.leaving, motion.kind != .opened || !showsFollowing {
            leavingRowsPicture = leaving
            leaving.isUserInteractionEnabled = false
            leaving.accessibilityElementsHidden = true
            leaving.frame.origin = CGPoint(
                x: collectionView.bounds.minX,
                y: collectionView.bounds.minY + motion.leavingScreenY
            )
            leaving.layer.zPosition = 1
            collectionView.addSubview(leaving)
            // Opening pushes the rows below out of the screen; otherwise they fade where they are.
            let travel = motion.kind == .opened ? collectionView.bounds.height - motion.leavingScreenY : 0
            UIView.animate(
                withDuration: motion.kind == .opened ? 0.4 : 0.2,
                delay: 0,
                options: [.curveEaseInOut, .allowUserInteraction]
            ) {
                leaving.alpha = 0
                leaving.transform = CGAffineTransform(translationX: 0, y: travel)
            } completion: { _ in
                leaving.removeFromSuperview()
            }
        }
        if !arriving.isEmpty {
            UIView.animate(
                withDuration: motion.kind == .turnEnded ? 0.2 : 0.25,
                delay: 0,
                options: [.curveEaseOut, .allowUserInteraction, .beginFromCurrentState]
            ) {
                for view in arriving { view.alpha = 1 }
            }
        }
        if !moving.isEmpty {
            UIView.animate(
                withDuration: 0.4,
                delay: 0,
                options: [.curveEaseInOut, .allowUserInteraction, .beginFromCurrentState]
            ) {
                for view in moving { view.transform = .identity }
            }
        }
    }

    private func snapContentOffsetFlushToBottomIfNeeded() {
        guard let collectionView,
              !isAdjustingContentOffset,
              !isUserDragging,
              !isRefreshControlSettling,
              !currentItemIds.isEmpty,
              collectionView.bounds.height > 0 else {
            return
        }
        let minY = -collectionView.adjustedContentInset.top
        let maxY = max(
            minY,
            collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
        )
        guard abs(collectionView.contentOffset.y - maxY) > 0.5 else { return }
        isAdjustingContentOffset = true
        defer { isAdjustingContentOffset = false }
        collectionView.setContentOffset(CGPoint(x: 0, y: maxY), animated: false)
    }

    func update(
        cascadeId: String,
        migratedFromCascadeId: String?,
        selectionGeneration: UInt64,
        entries: [ChatTimelineEntry],
        renderFingerprint: Int,
        foldGeneration: UInt64,
        expandedEvidenceGroupCount: Int,
        topContentInset: CGFloat,
        canSupportPullToRefresh: Bool,
        isPullToRefreshEnabled: Bool,
        isCascadeStreaming: Bool,
        isVerificationMode: Bool,
        hiddenPrefixCount: Int,
        hasUnloadedServerHistoryPrefix: Bool,
        oldestLoadedStepIndex: Int,
        firstRenderedItemId: String?,
        liveLineItemId: String?,
        isAutoScrollPinnedToBottom: Bool,
        scrollToBottomNonce: Int,
        hasSettledInitialScroll: Bool
    ) {
        isUpdatingFromSwiftUI = true
        defer { isUpdatingFromSwiftUI = false }
        self.topContentInset = topContentInset
        applyTopInset()
        let boundaryChanged = (self.hiddenPrefixCount != hiddenPrefixCount)
            || (self.oldestLoadedStepIndex != oldestLoadedStepIndex)
            || (self.hasSettledInitialScroll != hasSettledInitialScroll)
        self.hiddenPrefixCount = hiddenPrefixCount
        self.hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix
        self.oldestLoadedStepIndex = oldestLoadedStepIndex
        self.firstRenderedItemId = firstRenderedItemId
        self.liveLineItemId = liveLineItemId
        self.isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom
        self.hasSettledInitialScroll = hasSettledInitialScroll
        self.isCascadeStreaming = isCascadeStreaming
        self.isVerificationMode = isVerificationMode
        if boundaryChanged {
            lastQuantizedScrollKey = nil
        }
        syncRefreshControl(canSupport: canSupportPullToRefresh, isEnabled: isPullToRefreshEnabled)

        let isFirstUpdate = lastCascadeId.isEmpty
        let isInPlaceMigration = !isFirstUpdate
            && cascadeId != lastCascadeId
            && migratedFromCascadeId == lastCascadeId
        let didSwitchCascade = (cascadeId != lastCascadeId) && !isInPlaceMigration
        let didChangeSelection = didSwitchCascade || (selectionGeneration != lastSelectionGeneration)
        if didChangeSelection {
            reportedFirstRowVisible = false
            reportedReadableBodyVisible = false
            reportedLatestReplyVisible = false
            reportedTerminalOutcomeVisible = false
            reportedVisibleContent = false
            reportedReadableContent = false
            lastSelectionGeneration = selectionGeneration
        }
        let didRequestExplicitScroll = !isFirstUpdate && (scrollToBottomNonce != lastScrollToBottomNonce)
        self.lastScrollToBottomNonce = scrollToBottomNonce
        if didRequestExplicitScroll || didChangeSelection {
            tappedRow = nil
        }
        if didSwitchCascade {
            lastReportedScrollable = nil
            velocitySmoother.reset()
            lastQuantizedScrollKey = nil
            if isTopStallActive {
                isTopStallActive = false
                onTopStallStateChanged?(false)
            }
        }

        if !isAutoScrollPinnedToBottom && !didRequestExplicitScroll {
            shouldPinToBottomOnLayout = false
        }

        let isTapHeld = isHoldingTappedRow && !didSwitchCascade && !didRequestExplicitScroll
        let didExpandEvidenceGroup = !didSwitchCascade && expandedEvidenceGroupCount > lastExpandedEvidenceGroupCount
        self.lastExpandedEvidenceGroupCount = expandedEvidenceGroupCount

        // O(1) fast-path: skip dictionary building and O(N) deep `ChatTimelineEntry` equality
        // when unrelated store updates (e.g. summaries reconnect, keyboard frames, loading pills)
        // re-invoke `updateUIViewController` without altering the active timeline.
        if !didSwitchCascade
            && !isInPlaceMigration
            && !didRequestExplicitScroll
            && pendingDeferredUpdate == nil
            && !currentItemIds.isEmpty
            && renderFingerprint == lastRenderFingerprint
            && entries.count == currentItemIds.count {
            reportOcclusionIfNeeded(deferCallback: true)
            return
        }

        // Scroll-time tail update deferral (mirrors Android `ChatScrollLiveUpdateGate`):
        // While the user is actively dragging or flinging through history (`!isAutoScrollPinnedToBottom`),
        // defer pure tail streaming snapshot applies (`dataSource.apply` + `layoutIfNeeded`) until
        // scrolling settles so live streaming ticks never stutter 120Hz scrolling. Never defer
        // conversation switches, explicit scroll-to-bottom, group expansions, or top history prepends.
        let isActivelyScrolling = isUserDragging
            || (collectionView?.isDragging == true)
            || (collectionView?.isDecelerating == true)
        let firstContentIdBefore = currentItemIds.first(where: { $0 != ChatTimelineEntry.historyTopStatusSlotId })
        let firstContentIdIncoming = entries.first(where: { $0.isContentRow })?.id
        let isPureTailUpdateWhileScrolling = isActivelyScrolling
            && !isAutoScrollPinnedToBottom
            && !didSwitchCascade
            && !isInPlaceMigration
            && !didRequestExplicitScroll
            && !didExpandEvidenceGroup
            && !isTapHeld
            && !currentItemIds.isEmpty
            && !boundaryChanged
            && firstContentIdBefore != nil
            && firstContentIdBefore == firstContentIdIncoming
            && entries.count >= currentItemIds.count
        if isPureTailUpdateWhileScrolling {
            pendingDeferredUpdate = PendingDeferredUpdate(
                cascadeId: cascadeId,
                migratedFromCascadeId: migratedFromCascadeId,
                selectionGeneration: selectionGeneration,
                entries: entries,
                renderFingerprint: renderFingerprint,
                foldGeneration: foldGeneration,
                expandedEvidenceGroupCount: expandedEvidenceGroupCount,
                topContentInset: topContentInset,
                canSupportPullToRefresh: canSupportPullToRefresh,
                isPullToRefreshEnabled: isPullToRefreshEnabled,
                isCascadeStreaming: isCascadeStreaming,
                isVerificationMode: isVerificationMode,
                hiddenPrefixCount: hiddenPrefixCount,
                hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
                oldestLoadedStepIndex: oldestLoadedStepIndex,
                firstRenderedItemId: firstRenderedItemId,
                liveLineItemId: liveLineItemId,
                isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom,
                scrollToBottomNonce: scrollToBottomNonce,
                hasSettledInitialScroll: hasSettledInitialScroll
            )
            return
        }
        pendingDeferredUpdate = nil
        let didTurnEnd = !isFirstUpdate && !didChangeSelection && foldGeneration != lastFoldGeneration
        lastFoldGeneration = foldGeneration

        var newIds: [String] = []
        newIds.reserveCapacity(entries.count)
        var newEntriesById: [String: ChatTimelineEntry] = Dictionary(minimumCapacity: entries.count)
        var newReuseKindById: [String: ChatTimelineEntry.CellReuseKind] = Dictionary(minimumCapacity: entries.count)
        var duplicateUiCount = 0
        var hasContentEntry = false
        var hasReadableBodyEntry = false
        var hasReadableContentEntry = false
        var hasLatestReplyEntry = false
        var hasTerminalOutcomeEntry = false
        for entry in entries {
            if newEntriesById[entry.id] != nil {
                duplicateUiCount += 1
                continue
            }
            newIds.append(entry.id)
            newEntriesById[entry.id] = entry
            newReuseKindById[entry.id] = entry.reuseKind
            switch entry {
            case .evidenceGroupHeader(_, _, let hasActiveStep, _, _, let resolvedOutcome, _, let isTrailingItem, _, _):
                hasContentEntry = true
                if isTrailingItem && !hasActiveStep && (resolvedOutcome == .failed || resolvedOutcome == .stopped) {
                    hasTerminalOutcomeEntry = true
                }
            case .evidenceStepRow, .evidenceNoteRow, .evidenceWorkRow:
                hasContentEntry = true
            case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, let isAgentReplyInCurrentTurn):
                hasContentEntry = true
                let hasBody = CascadeTimelineCompleteness.hasReadableBodyStep(step)
                if hasBody {
                    hasReadableBodyEntry = true
                    hasReadableContentEntry = true
                } else if step.hasReadableConversationText {
                    hasReadableContentEntry = true
                }
                if isAgentReplyInCurrentTurn {
                    hasLatestReplyEntry = true
                }
                if step.isErrorMessageStep || step.status == .error || step.status == .cancelled {
                    hasTerminalOutcomeEntry = true
                }
            default:
                break
            }
        }
        self.snapshotHasContentEntry = hasContentEntry
        self.snapshotHasReadableBodyEntry = hasReadableBodyEntry
        self.snapshotHasReadableContentEntry = hasReadableContentEntry
        self.snapshotHasLatestReplyEntry = hasLatestReplyEntry
        self.snapshotHasTerminalOutcomeEntry = hasTerminalOutcomeEntry
        if duplicateUiCount > 0 {
            MessageDeliveryDiagnostics.shared.recordAnomaly(
                kind: .duplicateUiNode,
                cascadeId: cascadeId,
                detail: "ios_diffable_snapshot_\(duplicateUiCount)"
            )
        }

        let previousEntriesById = self.entriesById
        let previousReuseKindById = self.reuseKindById
        let previousIds = self.currentItemIds

        self.entriesById = newEntriesById
        self.reuseKindById = newReuseKindById
        self.currentItemIds = newIds
        self.liveLineIndexPath = liveLineItemId.flatMap { targetId in
            newIds.lastIndex(of: targetId).map { IndexPath(item: $0, section: 0) }
        }
        if didSwitchCascade {
            if !lastCascadeId.isEmpty {
                onVisibilityMilestone?(lastCascadeId, "leave")
            }
            reportedFirstRowVisible = false
            reportedReadableBodyVisible = false
            reportedLatestReplyVisible = false
            reportedTerminalOutcomeVisible = false
            reportedVisibleContent = false
            reportedReadableContent = false
        }
        self.lastCascadeId = cascadeId
        self.lastRenderFingerprint = renderFingerprint

        leavingRowsPicture?.removeFromSuperview()

        var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
        snapshot.appendSections([0])
        snapshot.appendItems(newIds, toSection: 0)

        if didSwitchCascade || previousIds.isEmpty {
            let shouldColdFadeIn = previousIds.isEmpty
                && !newIds.isEmpty
                && !isVerificationMode
            if didRequestExplicitScroll {
                haltScrollDeceleration()
                shouldPinToBottomOnLayout = true
            } else {
                shouldPinToBottomOnLayout = isAutoScrollPinnedToBottom
            }
            UIView.performWithoutAnimation {
                dataSource.applySnapshotUsingReloadData(snapshot)
                collectionView.layoutIfNeeded()
                if !newIds.isEmpty && (didRequestExplicitScroll || isAutoScrollPinnedToBottom) {
                    scrollToBottom(targetId: nil, animated: false)
                }
            }
            if shouldColdFadeIn {
                let reduceMotion = UIAccessibility.isReduceMotionEnabled
                collectionView.layer.removeAllAnimations()
                collectionView.alpha = 0
                collectionView.transform = reduceMotion ? .identity : CGAffineTransform(translationX: 0, y: 6)
                UIView.animate(
                    withDuration: reduceMotion ? 0.12 : 0.16,
                    delay: 0,
                    options: [.curveEaseOut, .allowUserInteraction, .beginFromCurrentState]
                ) {
                    self.collectionView.alpha = 1
                    self.collectionView.transform = .identity
                }
            } else {
                collectionView.layer.removeAllAnimations()
                if collectionView.alpha != 1 { collectionView.alpha = 1 }
                if collectionView.transform != .identity { collectionView.transform = .identity }
            }
            reportOcclusionIfNeeded(deferCallback: true)
            return
        }

        // Nothing jumps: a tapped line stays while its work opens under it, and when a turn ends its work folds above the
        // answer while the answer stays. With the reader scrolled up a turn does not fold (`TurnFoldTracker`).
        let heldRow: HeldRow? = {
            if isTapHeld, let tappedRow {
                return self.heldRow(tappedRow.id, from: previousEntriesById)
            }
            guard didTurnEnd, isAutoScrollPinnedToBottom, !didRequestExplicitScroll else { return nil }
            let answerId = newIds.last { id in
                guard let entry = newEntriesById[id],
                      case .singleStep(_, _, _, _, _, _, _, _, _, _, _, let isLatestReply, _) = entry else {
                    return false
                }
                return isLatestReply
            }
            return answerId.flatMap { self.heldRow($0, from: previousEntriesById) }
        }()

        // Detect true top prepend (loading older messages or server history backfill ABOVE the
        // viewport): inspect ONLY the topmost visible content row so mid-list insertions such as
        // expanding a `Worked for` evidence group never yank the scroll offset downward.
        let topPrependAnchor: (id: String, topOffset: CGFloat)? = {
            guard heldRow == nil, !isAutoScrollPinnedToBottom && !didRequestExplicitScroll else { return nil }
            let visibleIndexPaths = collectionView.indexPathsForVisibleItems.sorted()
            guard !visibleIndexPaths.isEmpty else { return nil }
            var visibleOrderedContentIds: [String] = []
            visibleOrderedContentIds.reserveCapacity(visibleIndexPaths.count)
            var indexPathByVisibleId: [String: IndexPath] = Dictionary(minimumCapacity: visibleIndexPaths.count)
            for indexPath in visibleIndexPaths {
                guard let visibleId = dataSource.itemIdentifier(for: indexPath),
                      let entry = previousEntriesById[visibleId],
                      entry.isContentRow else {
                    continue
                }
                visibleOrderedContentIds.append(visibleId)
                indexPathByVisibleId[visibleId] = indexPath
            }
            guard !visibleOrderedContentIds.isEmpty else { return nil }
            let previousContentIds = previousIds.filter { previousEntriesById[$0]?.isContentRow == true }
            let newContentIds = newIds.filter { newEntriesById[$0]?.isContentRow == true }
            guard let anchorId = ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: previousContentIds,
                newContentIds: newContentIds,
                visibleOrderedContentIds: visibleOrderedContentIds,
                isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom
            ),
                  let anchorIndexPath = indexPathByVisibleId[anchorId],
                  let attrs = collectionView.layoutAttributesForItem(at: anchorIndexPath) else {
                return nil
            }
            // The first message of the list gets its space above once there is something over it.
            let spaceChange = (previousEntriesById[anchorId]?.spaceAbove ?? 0) - (newEntriesById[anchorId]?.spaceAbove ?? 0)
            return (anchorId, attrs.frame.minY + spaceChange - collectionView.contentOffset.y)
        }()

        // Classify surviving items into disjoint `reloadItems` (when cell registration / reuseKind
        // changed) vs `reconfigureItems` (same reuseKind, payload changed). Never pass a reuseKind-
        // changed item to `reconfigureItems`: UIKit throws NSInternalInconsistencyException when
        // cellProvider dequeues a different CellRegistration during in-place reconfiguration.
        let changePlan = CollectionSnapshotChangePlan.plan(
            newIds: newIds,
            previousReuseKindById: previousReuseKindById,
            newReuseKindById: newReuseKindById
        ) { id in
            guard let oldEntry = previousEntriesById[id],
                  let newEntry = newEntriesById[id] else {
                return false
            }
            return oldEntry != newEntry
        }
        // Short-circuit completely when neither item order/IDs nor any item payload/reuseKind changed:
        // prevents redundant `dataSource.apply` + UIKit layout passes during typing, pull-to-refresh, or occlusion toggles.
        if newIds == previousIds && changePlan.isEmpty {
            if didRequestExplicitScroll {
                haltScrollDeceleration()
                shouldPinToBottomOnLayout = true
                scrollToBottom(targetId: nil, animated: false)
            } else {
                reportOcclusionIfNeeded(deferCallback: true)
            }
            return
        }
        // Zero-jump / zero-inertia-interruption fast-path: when ONLY the constant-height (`44pt`)
        // persistent top status slot changed phase/content, reconfigure that cell directly in-place
        // without calling `dataSource.apply` or `layoutIfNeeded()`, preserving exact scroll offset
        // and active fling deceleration velocity.
        if newIds == previousIds
            && changePlan.reloadIds.isEmpty
            && changePlan.reconfigureIds.count == 1
            && changePlan.reconfigureIds[0] == ChatTimelineEntry.historyTopStatusSlotId
            && !didRequestExplicitScroll {
            if let indexPath = dataSource.indexPath(for: ChatTimelineEntry.historyTopStatusSlotId),
               let cell = collectionView.cellForItem(at: indexPath) {
                UIView.performWithoutAnimation {
                    applyContentConfiguration(to: cell, itemId: ChatTimelineEntry.historyTopStatusSlotId)
                }
            }
            reportOcclusionIfNeeded(deferCallback: true)
            return
        }
        if !changePlan.reloadIds.isEmpty {
            snapshot.reloadItems(changePlan.reloadIds)
        }
        if !changePlan.reconfigureIds.isEmpty {
            snapshot.reconfigureItems(changePlan.reconfigureIds)
        }

        let didTailChange: Bool = {
            guard topPrependAnchor == nil, !newIds.isEmpty else { return false }
            if newIds.last != previousIds.last {
                return true
            }
            let tailWindowCount = min(4, newIds.count)
            for id in newIds.suffix(tailWindowCount) {
                if previousEntriesById[id] == nil || previousEntriesById[id] != newEntriesById[id] {
                    return true
                }
            }
            return false
        }()

        let shouldSnapToBottomAfterApply = didRequestExplicitScroll
            || (heldRow == nil && isAutoScrollPinnedToBottom && !isUserDragging && didTailChange)
        if didRequestExplicitScroll {
            haltScrollDeceleration()
        }
        if topPrependAnchor != nil || heldRow != nil {
            shouldPinToBottomOnLayout = false
        } else if shouldSnapToBottomAfterApply {
            shouldPinToBottomOnLayout = true
        } else if !isAutoScrollPinnedToBottom {
            shouldPinToBottomOnLayout = false
        }

        let previousContentIdsForTransition = previousIds.filter { previousEntriesById[$0]?.isContentRow == true }
        let newContentIdsForTransition = newIds.filter { newEntriesById[$0]?.isContentRow == true }
        let isPureInPlaceStreamingGrowth = isCascadeStreaming
            && newContentIdsForTransition == previousContentIdsForTransition
        let transitionMode = heldRow != nil
            ? ChatTimelineTransitionMode.atomicNoAnimation
            : ChatTimelineTransitionMode.classify(
                didSwitchCascade: didSwitchCascade,
                isInPlaceMigration: isInPlaceMigration,
                isTopPrepend: topPrependAnchor != nil,
                previousContentIds: previousContentIdsForTransition,
                newContentIds: newContentIdsForTransition,
                isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom,
                isUserDragging: isUserDragging,
                isActivelyStreamingTailGrowth: isPureInPlaceStreamingGrowth,
                isVerificationMode: isVerificationMode,
                reduceMotion: UIAccessibility.isReduceMotionEnabled
            )
        let preApplyOffsetY = collectionView.contentOffset.y
        let foldMotion = isTapHeld && tappedRow?.isShown == true ? nil : heldRow.flatMap {
            prepareFoldMotion(around: $0, isTap: isTapHeld, previousIds: previousIds, newIds: newIds)
        }

        var configuredIdsInApply: Set<String> = []
        configuredIdsInApply.reserveCapacity(changePlan.reconfigureIds.count + changePlan.reloadIds.count)
        activeApplyConfiguredIds = { id in configuredIdsInApply.insert(id) }
        defer { activeApplyConfiguredIds = nil }

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        UIView.performWithoutAnimation {
            let wasAdjustingForHeldRow = isAdjustingContentOffset
            if heldRow != nil { isAdjustingContentOffset = true }
            defer { isAdjustingContentOffset = wasAdjustingForHeldRow }
            dataSource.apply(snapshot, animatingDifferences: false)
            // Guard against UIKit coalescing `reconfigureItems` on visible cells during a
            // simultaneous structural insert/delete with `animatingDifferences: false` (e.g.
            // leaving an expanded `Worked for` header chevron stuck on `>`).
            for itemId in changePlan.reconfigureIds where !configuredIdsInApply.contains(itemId) {
                if let indexPath = dataSource.indexPath(for: itemId),
                   let cell = collectionView.cellForItem(at: indexPath) {
                    applyContentConfiguration(to: cell, itemId: itemId)
                }
            }
            // Perform self-sizing layout synchronously inside `performWithoutAnimation` so newly
            // inserted evidence rows never flash from estimated height to intrinsic height across frames.
            collectionView.layoutIfNeeded()
            if let heldRow {
                keepInPlace(heldRow)
                if !isTapHeld && distanceFromEnd > Self.followDistance {
                    // The turn ended with more than a line under the answer: that is what to read next.
                    scrollToBottom(targetId: nil, animated: false)
                }
            } else if let anchor = topPrependAnchor {
                if let newIndexPath = dataSource.indexPath(for: anchor.id),
                   let newAttrs = collectionView.layoutAttributesForItem(at: newIndexPath) {
                    let minOffsetY = -collectionView.adjustedContentInset.top
                    let maxOffsetY = max(
                        minOffsetY,
                        collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
                    )
                    let targetY = min(maxOffsetY, max(minOffsetY, newAttrs.frame.minY - anchor.topOffset))
                    let deltaY = targetY - collectionView.contentOffset.y
                    if abs(deltaY) > 0.5 {
                        let wasAdjusting = isAdjustingContentOffset
                        isAdjustingContentOffset = true
                        defer { isAdjustingContentOffset = wasAdjusting }
                        if collectionView.isDecelerating {
                            // Preserve active fling inertia using UIKit's layout invalidation
                            // `contentOffsetAdjustment` instead of `setContentOffset(_, animated: false)`,
                            // which would cancel deceleration and stall continuous scrolling.
                            let ctx = collectionView.collectionViewLayout.invalidationContext(forBoundsChange: collectionView.bounds)
                            ctx.contentOffsetAdjustment = CGPoint(x: 0, y: deltaY)
                            collectionView.collectionViewLayout.invalidateLayout(with: ctx)
                            collectionView.layoutIfNeeded()
                            if let postAttrs = collectionView.layoutAttributesForItem(at: newIndexPath) {
                                let residual = (postAttrs.frame.minY - anchor.topOffset) - collectionView.contentOffset.y
                                if abs(residual) > 2.0 {
                                    let clampedOriginY = min(maxOffsetY, max(minOffsetY, collectionView.bounds.origin.y + residual))
                                    collectionView.bounds.origin.y = clampedOriginY
                                }
                            }
                        } else {
                            // During active finger drag or rest, direct offset adjustment shifts content
                            // atomically without killing pan gesture tracking or triggering loops.
                            collectionView.contentOffset = CGPoint(x: collectionView.contentOffset.x, y: targetY)
                        }
                        let compensatedTop = max(0.0, Double(collectionView.contentOffset.y + collectionView.adjustedContentInset.top))
                        _ = velocitySmoother.recordSample(
                            distanceFromTopPts: compensatedTop,
                            timestampSeconds: ProcessInfo.processInfo.systemUptime,
                            isProgrammaticOrCompensating: true,
                            isPullToRefreshActive: false,
                            isOverscrollBouncing: false
                        )
                    }
                    if let finalAttrs = collectionView.layoutAttributesForItem(at: newIndexPath) {
                        let driftPts = abs(Double((finalAttrs.frame.minY - collectionView.contentOffset.y) - anchor.topOffset))
                        if let onRecordAnchorDrift {
                            Task { @MainActor in
                                onRecordAnchorDrift(driftPts)
                            }
                        }
                    }
                }
            } else if shouldSnapToBottomAfterApply {
                collectionView.layoutIfNeeded()
                if case .tailAppend = transitionMode, !isRefreshControlSettling {
                    // Defer offset glide to the smooth GPU transition block right after `CATransaction.commit()`.
                } else if !isRefreshControlSettling || didRequestExplicitScroll {
                    scrollToBottom(targetId: nil, animated: false)
                }
            }
        }
        CATransaction.commit()
        if let foldMotion {
            playFoldMotion(foldMotion, previousEntriesById: previousEntriesById)
        }
        if isTapHeld {
            tappedRow?.isShown = true
            followEndAfterTap()
        }

        switch transitionMode {
        case .tailAppend(let insertedIds):
            animateTailAppendTransition(
                insertedIds: insertedIds,
                shouldGlideToBottom: shouldSnapToBottomAfterApply && !isRefreshControlSettling,
                previousOffsetY: preApplyOffsetY
            )
        case .batchCrossDissolve:
            let fade = CATransition()
            fade.type = .fade
            fade.duration = 0.16
            fade.timingFunction = CAMediaTimingFunction(name: .easeOut)
            collectionView.layer.add(fade, forKey: "chatBatchSyncDissolve")
        case .atomicNoAnimation, .coldContentFadeIn:
            break
        }
        let occludedAfterUpdate = AntigravityScrollOcclusionMetrics.isContentOccludedBelow(
            contentOffsetY: collectionView.contentOffset.y,
            contentHeight: collectionView.contentSize.height,
            containerHeight: collectionView.bounds.height,
            topInset: collectionView.adjustedContentInset.top,
            bottomInset: collectionView.adjustedContentInset.bottom
        )
        if didExpandEvidenceGroup && occludedAfterUpdate && self.isAutoScrollPinnedToBottom {
            // User explicitly expanded an evidence group and it now extends below the fold;
            // unpin bottom-follow so incoming streaming ticks do not yank them away from it.
            self.isAutoScrollPinnedToBottom = false
            Task { @MainActor [weak self] in
                guard let self, !self.isAutoScrollPinnedToBottom else { return }
                self.onAutoScrollPinnedChanged?(false)
            }
        }
        reportOcclusionIfNeeded(deferCallback: true)
    }

    /// True while a finger is on the list. A tap on the scroll-to-bottom button is not one.
    ///
    /// Reads the pan recognizer instead of `isDragging`: when a drag hands off to interactive keyboard
    /// dismissal (`keyboardDismissMode = .interactive`), UIKit can skip `scrollViewDidEndDragging` and leave
    /// `isDragging`/`isUserDragging` set with no finger down. A stale flag then blocks every bottom pin, so a
    /// tap on the scroll-to-bottom button stopped short of the bottom and the button stayed up (Batch #61).
    var isFingerOnList: Bool {
        guard let collectionView else { return false }
        let panState = collectionView.panGestureRecognizer.state
        return collectionView.isTracking || panState == .began || panState == .changed
    }

    func haltScrollDeceleration() {
        guard let collectionView else { return }
        if collectionView.isDecelerating || collectionView.isDragging {
            collectionView.setContentOffset(collectionView.contentOffset, animated: false)
        }
        if !isFingerOnList && isUserDragging {
            isUserDragging = false
            flushDeferredUpdateIfNeeded()
            if isUpdatingFromSwiftUI {
                Task { @MainActor [weak self] in
                    guard let self, !self.isUserDragging else { return }
                    self.onUserScrollingChanged?(false)
                }
            } else {
                onUserScrollingChanged?(false)
            }
        }
    }

    func scrollToBottom(targetId: String?, animated: Bool) {
        // New messages do not pull a row away the moment it is tapped; `update` lets go of it for an explicit scroll.
        guard let collectionView, !currentItemIds.isEmpty, !isHoldingTappedRow else { return }
        if targetId == nil && !isUserDragging {
            shouldPinToBottomOnLayout = true
        }
        let resolvedId: String? = {
            if let targetId, entriesById[targetId] != nil {
                return targetId
            }
            return currentItemIds.last
        }()
        guard let resolvedId, let indexPath = dataSource.indexPath(for: resolvedId) else { return }
        if animated {
            collectionView.scrollToItem(at: indexPath, at: .bottom, animated: true)
        } else {
            let wasAdjusting = isAdjustingContentOffset
            isAdjustingContentOffset = true
            defer { isAdjustingContentOffset = wasAdjusting }
            UIView.performWithoutAnimation {
                collectionView.scrollToItem(at: indexPath, at: .bottom, animated: false)
                collectionView.layoutIfNeeded()
                if resolvedId == currentItemIds.last, collectionView.bounds.height > 0 {
                    let minY = -collectionView.adjustedContentInset.top
                    let maxY = max(
                        minY,
                        collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
                    )
                    if maxY > collectionView.contentOffset.y + 0.5
                        || (abs(maxY - collectionView.contentOffset.y) > 0.5 && shouldPinToBottomOnLayout) {
                        collectionView.setContentOffset(CGPoint(x: 0, y: maxY), animated: false)
                    }
                }
            }
        }
        reportOcclusionIfNeeded(deferCallback: isUpdatingFromSwiftUI)
    }

    /// GPU-composited fade + subtle upward rise on 1...5 newly inserted tail cells paired with
    /// a critically damped contentOffset glide to the bottom (zero extra UIKit layout passes).
    private func animateTailAppendTransition(
        insertedIds: [String],
        shouldGlideToBottom: Bool,
        previousOffsetY: CGFloat
    ) {
        guard let collectionView else { return }
        if shouldGlideToBottom && collectionView.bounds.height > 0 {
            let minY = -collectionView.adjustedContentInset.top
            let maxY = max(
                minY,
                collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
            )
            if abs(maxY - previousOffsetY) > 0.5 {
                let wasAdjusting = isAdjustingContentOffset
                isAdjustingContentOffset = true
                UIView.animate(
                    withDuration: 0.26,
                    delay: 0,
                    usingSpringWithDamping: 0.94,
                    initialSpringVelocity: 0.35,
                    options: [.allowUserInteraction, .beginFromCurrentState]
                ) {
                    collectionView.contentOffset = CGPoint(x: collectionView.contentOffset.x, y: maxY)
                } completion: { [weak self] _ in
                    self?.isAdjustingContentOffset = wasAdjusting
                    self?.reportOcclusionIfNeeded(deferCallback: true)
                }
            }
        }

        var newlyInsertedCells: [UICollectionViewCell] = []
        newlyInsertedCells.reserveCapacity(insertedIds.count)
        for itemId in insertedIds {
            if let indexPath = dataSource.indexPath(for: itemId),
               let cell = collectionView.cellForItem(at: indexPath) {
                cell.contentView.alpha = 0
                cell.contentView.transform = CGAffineTransform(translationX: 0, y: 8)
                newlyInsertedCells.append(cell)
            }
        }
        guard !newlyInsertedCells.isEmpty else { return }
        UIView.animate(
            withDuration: 0.22,
            delay: 0,
            usingSpringWithDamping: 0.92,
            initialSpringVelocity: 0.2,
            options: [.allowUserInteraction, .beginFromCurrentState]
        ) {
            for cell in newlyInsertedCells {
                cell.contentView.alpha = 1
                cell.contentView.transform = .identity
            }
        }
    }

    private func syncRefreshControl(canSupport: Bool, isEnabled: Bool) {
        guard let collectionView else { return }
        self.canSupportPullToRefresh = canSupport
        self.isPullToRefreshEnabled = isEnabled
        if canSupport {
            if refreshControlInstance == nil {
                let rc = AntigravityRefreshControl()
                rc.addTarget(self, action: #selector(handlePullToRefresh), for: .valueChanged)
                refreshControlInstance = rc
            }
            // Keep `refreshControl` mounted while the chat supports pull-to-refresh so background
            // syncs toggling `isPullToRefreshEnabled` never tear down the control or jitter `adjustedContentInset`.
            if collectionView.refreshControl !== refreshControlInstance {
                collectionView.refreshControl = refreshControlInstance
            }
        } else {
            if let rc = refreshControlInstance {
                if rc.isRefreshing { rc.endRefreshing() }
                if collectionView.refreshControl === rc {
                    collectionView.refreshControl = nil
                }
            }
        }
    }

    @objc private func handlePullToRefresh() {
        guard isPullToRefreshEnabled, !isPerformingRefresh, let action = onPullToRefresh else {
            lastRefreshEndedAtUptime = ProcessInfo.processInfo.systemUptime
            refreshControlInstance?.endRefreshing()
            return
        }
        isPerformingRefresh = true
        refreshInitialItemCount = currentItemIds.count
        Task { @MainActor [weak self] in
            defer {
                if let self {
                    let didReceiveNewItems = self.currentItemIds.count > self.refreshInitialItemCount
                    self.isPerformingRefresh = false
                    self.lastRefreshEndedAtUptime = ProcessInfo.processInfo.systemUptime
                    self.refreshControlInstance?.endRefreshing()
                    if !didReceiveNewItems {
                        AntigravityHaptics.lightImpact()
                    }
                }
            }
            await action()
        }
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        reportVisibleContentIfNeeded()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        if !lastCascadeId.isEmpty {
            onVisibilityMilestone?(lastCascadeId, "leave")
        }
    }

    private func reportVisibleContentIfNeeded() {
        guard !hasSatisfiedAllVisibleMilestones,
              !lastCascadeId.isEmpty,
              (onVisibilityMilestone != nil || onFirstVisibleContent != nil || onFirstReadableContent != nil),
              let collectionView, collectionView.window != nil, !collectionView.isHidden else { return }
        for path in collectionView.indexPathsForVisibleItems {
            guard let id = dataSource.itemIdentifier(for: path), let entry = entriesById[id] else { continue }
            switch entry {
            case .evidenceGroupHeader(_, _, let hasActiveStep, _, _, let resolvedOutcome, _, let isTrailingItem, _, _):
                if !reportedFirstRowVisible {
                    reportedFirstRowVisible = true
                    // Emit legacy "visible" AND "firstRowVisible" WITHOUT closing timeline on process-only headers!
                    onVisibilityMilestone?(lastCascadeId, "visible")
                    onVisibilityMilestone?(lastCascadeId, "firstRowVisible")
                }
                if !reportedVisibleContent {
                    reportedVisibleContent = true
                    onFirstVisibleContent?(lastCascadeId)
                }
                if isTrailingItem && !hasActiveStep && (resolvedOutcome == .failed || resolvedOutcome == .stopped) && !reportedTerminalOutcomeVisible {
                    reportedTerminalOutcomeVisible = true
                    onVisibilityMilestone?(lastCascadeId, "terminalOutcomeVisible")
                }
            case .evidenceStepRow, .evidenceNoteRow, .evidenceWorkRow, .toolGroup, .evidenceShowMoreRow,
                 .evidenceLiveStatusRow, .evidenceWaitingRow:
                if !reportedFirstRowVisible {
                    reportedFirstRowVisible = true
                    onVisibilityMilestone?(lastCascadeId, "visible")
                    onVisibilityMilestone?(lastCascadeId, "firstRowVisible")
                }
                if !reportedVisibleContent {
                    reportedVisibleContent = true
                    onFirstVisibleContent?(lastCascadeId)
                }
            case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, let isAgentReplyInCurrentTurn):
                if !reportedFirstRowVisible {
                    reportedFirstRowVisible = true
                    onVisibilityMilestone?(lastCascadeId, "visible")
                    onVisibilityMilestone?(lastCascadeId, "firstRowVisible")
                }
                if !reportedVisibleContent {
                    reportedVisibleContent = true
                    onFirstVisibleContent?(lastCascadeId)
                }
                if !reportedReadableBodyVisible && CascadeTimelineCompleteness.hasReadableBodyStep(step) {
                    reportedReadableBodyVisible = true
                    onVisibilityMilestone?(lastCascadeId, "firstReadableBodyVisible")
                }
                if !reportedReadableContent && (step.hasReadableConversationText || CascadeTimelineCompleteness.hasReadableBodyStep(step)) {
                    reportedReadableContent = true
                    onFirstReadableContent?(lastCascadeId)
                }
                if !reportedLatestReplyVisible && isAgentReplyInCurrentTurn {
                    reportedLatestReplyVisible = true
                    onVisibilityMilestone?(lastCascadeId, "latestReplyVisible")
                }
                if !reportedTerminalOutcomeVisible && (step.isErrorMessageStep || step.status == .error || step.status == .cancelled) {
                    reportedTerminalOutcomeVisible = true
                    onVisibilityMilestone?(lastCascadeId, "terminalOutcomeVisible")
                }
            default:
                continue
            }
            if hasSatisfiedAllVisibleMilestones {
                return
            }
        }
    }

    private func reportOcclusionIfNeeded(deferCallback: Bool = false) {
        if !hasSatisfiedAllVisibleMilestones {
            reportVisibleContentIfNeeded()
        }
        guard let collectionView else { return }
        let occluded: Bool
        if isAutoScrollPinnedToBottom && !isUserDragging && !currentItemIds.isEmpty {
            occluded = false
        } else {
            occluded = AntigravityScrollOcclusionMetrics.isContentOccludedBelow(
                contentOffsetY: collectionView.contentOffset.y,
                contentHeight: collectionView.contentSize.height,
                containerHeight: collectionView.bounds.height,
                topInset: collectionView.adjustedContentInset.top,
                bottomInset: collectionView.adjustedContentInset.bottom
            )
        }
        if lastReportedOccluded != occluded {
            lastReportedOccluded = occluded
            if deferCallback || isUpdatingFromSwiftUI {
                Task { @MainActor [weak self] in
                    guard let self, let latest = self.lastReportedOccluded else { return }
                    self.onOcclusionChanged?(latest)
                }
            } else {
                onOcclusionChanged?(occluded)
            }
        }
        let visibleViewportHeight = max(
            1,
            collectionView.bounds.height - collectionView.adjustedContentInset.top - collectionView.adjustedContentInset.bottom
        )
        let scrollable = collectionView.contentSize.height > visibleViewportHeight + 2
        if lastReportedScrollable != scrollable {
            lastReportedScrollable = scrollable
            if deferCallback || isUpdatingFromSwiftUI {
                Task { @MainActor [weak self] in
                    guard let self, let latest = self.lastReportedScrollable else { return }
                    self.onScrollabilityChanged?(latest)
                }
            } else {
                onScrollabilityChanged?(scrollable)
            }
        }

        let liveVisible: Bool = {
            guard liveLineItemId != nil, let idxPath = liveLineIndexPath else { return false }
            // O(1) visible-cell lookup instead of calling `collectionView.layoutAttributesForItem`
            // on the trailing row at 120Hz when scrolled screens away from the bottom.
            guard let cell = collectionView.cellForItem(at: idxPath) else {
                return false
            }
            let visibleRect = CGRect(
                x: collectionView.contentOffset.x,
                y: collectionView.contentOffset.y + collectionView.adjustedContentInset.top,
                width: collectionView.bounds.width,
                height: max(1, collectionView.bounds.height - collectionView.adjustedContentInset.top - collectionView.adjustedContentInset.bottom)
            )
            return cell.frame.intersects(visibleRect)
        }()
        if lastReportedLiveLineVisible != liveVisible {
            lastReportedLiveLineVisible = liveVisible
            if deferCallback || isUpdatingFromSwiftUI {
                Task { @MainActor [weak self] in
                    guard let self, let latest = self.lastReportedLiveLineVisible else { return }
                    self.onLiveLineVisibilityChanged?(latest)
                }
            } else {
                onLiveLineVisibilityChanged?(liveVisible)
            }
        }
    }

    private func updatePinnedFromCurrentOffset() {
        guard let collectionView else { return }
        let remaining = AntigravityScrollOcclusionMetrics.distanceFromBottom(
            contentOffsetY: collectionView.contentOffset.y,
            contentHeight: collectionView.contentSize.height,
            containerHeight: collectionView.bounds.height,
            bottomInset: collectionView.adjustedContentInset.bottom
        )
        let isPinned = remaining <= Self.followDistance
        if !isPinned {
            shouldPinToBottomOnLayout = false
        }
        if isAutoScrollPinnedToBottom != isPinned {
            isAutoScrollPinnedToBottom = isPinned
            onAutoScrollPinnedChanged?(isPinned)
        }
    }

    // MARK: - UIScrollViewDelegate

    func historySafetyStep() -> Int? {
        guard let collectionView else { return nil }
        let point = CGPoint(x: collectionView.bounds.midX, y: collectionView.bounds.minY - 3_000)
        guard let path = collectionView.indexPathForItem(at: point),
              let id = dataSource?.itemIdentifier(for: path),
              let entry = entriesById[id] else { return nil }
        switch entry {
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _),
             .evidenceStepRow(_, let step, _, _, _, _),
             .evidenceNoteRow(_, let step, _),
             .evidenceWaitingRow(_, let step, _):
            return step.stepIndex
        default:
            return nil
        }
    }

    private func topmostVisibleContentRowId() -> String? {
        guard let collectionView else { return firstRenderedItemId }
        let visibleIndexPaths = collectionView.indexPathsForVisibleItems.sorted()
        for indexPath in visibleIndexPaths {
            if let itemId = dataSource?.itemIdentifier(for: indexPath),
               let entry = entriesById[itemId],
               entry.isContentRow {
                return itemId
            }
        }
        return firstRenderedItemId
    }

    private func emitQuantizedScrollSignalsIfNeeded(_ scrollView: UIScrollView, forceEmit: Bool = false) {
        guard !isAdjustingContentOffset, !isUpdatingFromSwiftUI, !isInLayoutCallback else {
            return
        }
        let visibleHeight = max(
            1.0,
            Double(scrollView.bounds.height - scrollView.adjustedContentInset.top - scrollView.adjustedContentInset.bottom)
        )
        let rawDistanceFromTop = Double(scrollView.contentOffset.y + scrollView.adjustedContentInset.top)
        let minOffsetY = -scrollView.adjustedContentInset.top
        let maxOffsetY = max(
            minOffsetY,
            scrollView.contentSize.height + scrollView.adjustedContentInset.bottom - scrollView.bounds.height
        )
        let distanceFromBottom = max(0.0, Double(maxOffsetY - scrollView.contentOffset.y))
        let isOverscrollBouncing = (scrollView.contentOffset.y < minOffsetY - 1.0)
            || (scrollView.contentOffset.y > maxOffsetY + 1.0)
        let isPullToRefreshActive = isPerformingRefresh || (refreshControlInstance?.isRefreshing == true)
        let isProgrammaticOrBottomSnap = (!scrollView.isDragging && !scrollView.isDecelerating && !forceEmit)
            || shouldPinToBottomOnLayout

        let smoothedVelocity = velocitySmoother.recordSample(
            distanceFromTopPts: max(0.0, rawDistanceFromTop),
            timestampSeconds: ProcessInfo.processInfo.systemUptime,
            isProgrammaticOrCompensating: isProgrammaticOrBottomSnap,
            isPullToRefreshActive: isPullToRefreshActive,
            isOverscrollBouncing: isOverscrollBouncing
        )
        let isPullingPastTop = scrollView.isDragging && rawDistanceFromTop <= -16.0

        let stalledNow = rawDistanceFromTop <= 4.0
            && !isAutoScrollPinnedToBottom
            && hasSettledInitialScroll
            && (hiddenPrefixCount > 0 || hasUnloadedServerHistoryPrefix)
        if stalledNow != isTopStallActive {
            isTopStallActive = stalledNow
            onTopStallStateChanged?(stalledNow)
        }

        let signals = ViewportScrollSignals(
            viewportHeightPts: visibleHeight,
            distanceToLocalTopPts: max(0.0, rawDistanceFromTop),
            upwardVelocityPtsPerSec: smoothedVelocity,
            isDragging: scrollView.isDragging,
            isDecelerating: scrollView.isDecelerating,
            isProgrammaticOrBottomSnap: isProgrammaticOrBottomSnap,
            isPullToRefreshActive: isPullToRefreshActive,
            isOverscrollBouncing: isOverscrollBouncing,
            isPinnedToBottom: isAutoScrollPinnedToBottom,
            hasSettledInitialScroll: hasSettledInitialScroll,
            isPullingPastTopEdge: isPullingPastTop
        )

        let quantized = ChatScrollQuantizedKey.quantize(
            signals: signals,
            hiddenPrefixCount: hiddenPrefixCount,
            oldestLoadedStepIndex: oldestLoadedStepIndex
        )
        guard forceEmit || quantized != lastQuantizedScrollKey else {
            return
        }
        lastQuantizedScrollKey = quantized
        onScrollViewportChanged?(signals, topmostVisibleContentRowId(), distanceFromBottom)
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        isUserDragging = true
        shouldPinToBottomOnLayout = false
        let currentTop = max(0.0, Double(scrollView.contentOffset.y + scrollView.adjustedContentInset.top))
        _ = velocitySmoother.recordSample(
            distanceFromTopPts: currentTop,
            timestampSeconds: ProcessInfo.processInfo.systemUptime,
            isProgrammaticOrCompensating: true,
            isPullToRefreshActive: false,
            isOverscrollBouncing: false
        )
        onUserScrollingChanged?(true)
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        if isAdjustingContentOffset || isUpdatingFromSwiftUI {
            let currentTop = max(0.0, Double(scrollView.contentOffset.y + scrollView.adjustedContentInset.top))
            _ = velocitySmoother.recordSample(
                distanceFromTopPts: currentTop,
                timestampSeconds: ProcessInfo.processInfo.systemUptime,
                isProgrammaticOrCompensating: true,
                isPullToRefreshActive: false,
                isOverscrollBouncing: false
            )
            return
        }
        reportOcclusionIfNeeded()
        if scrollView.isDragging || scrollView.isDecelerating {
            updatePinnedFromCurrentOffset()
        }
        emitQuantizedScrollSignalsIfNeeded(scrollView, forceEmit: false)
    }

    private func flushDeferredUpdateIfNeeded() {
        guard let pending = pendingDeferredUpdate else { return }
        pendingDeferredUpdate = nil
        update(
            cascadeId: pending.cascadeId,
            migratedFromCascadeId: pending.migratedFromCascadeId,
            selectionGeneration: pending.selectionGeneration,
            entries: pending.entries,
            renderFingerprint: pending.renderFingerprint,
            foldGeneration: pending.foldGeneration,
            expandedEvidenceGroupCount: pending.expandedEvidenceGroupCount,
            topContentInset: pending.topContentInset,
            canSupportPullToRefresh: pending.canSupportPullToRefresh,
            isPullToRefreshEnabled: pending.isPullToRefreshEnabled,
            isCascadeStreaming: pending.isCascadeStreaming,
            isVerificationMode: pending.isVerificationMode,
            hiddenPrefixCount: pending.hiddenPrefixCount,
            hasUnloadedServerHistoryPrefix: pending.hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex: pending.oldestLoadedStepIndex,
            firstRenderedItemId: pending.firstRenderedItemId,
            liveLineItemId: pending.liveLineItemId,
            isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom,
            scrollToBottomNonce: pending.scrollToBottomNonce,
            hasSettledInitialScroll: pending.hasSettledInitialScroll
        )
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        if !decelerate {
            isUserDragging = false
            onUserScrollingChanged?(false)
            updatePinnedFromCurrentOffset()
            flushDeferredUpdateIfNeeded()
            emitQuantizedScrollSignalsIfNeeded(scrollView, forceEmit: true)
        }
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        isUserDragging = false
        onUserScrollingChanged?(false)
        updatePinnedFromCurrentOffset()
        velocitySmoother.reset()
        flushDeferredUpdateIfNeeded()
        emitQuantizedScrollSignalsIfNeeded(scrollView, forceEmit: true)
    }

    func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
        reportOcclusionIfNeeded()
    }
}

private struct ChatTimelineCollectionView<CellContent: View>: UIViewControllerRepresentable {
    let cascadeId: String
    let migratedFromCascadeId: String?
    let selectionGeneration: UInt64
    let entries: [ChatTimelineEntry]
    let renderFingerprint: Int
    let foldGeneration: UInt64
    let expandedEvidenceGroupCount: Int
    let topContentInset: CGFloat
    let canSupportPullToRefresh: Bool
    let isPullToRefreshEnabled: Bool
    let isCascadeStreaming: Bool
    let isVerificationMode: Bool
    let hiddenPrefixCount: Int
    let hasUnloadedServerHistoryPrefix: Bool
    let oldestLoadedStepIndex: Int
    let firstRenderedItemId: String?
    let liveLineItemId: String?
    let isAutoScrollPinnedToBottom: Bool
    let scrollToBottomNonce: Int
    let hasSettledInitialScroll: Bool
    let onAttachController: @MainActor (ChatTimelineViewController?) -> Void
    let onPullToRefresh: @MainActor () async -> Void
    let onOcclusionChanged: @MainActor (Bool) -> Void
    let onScrollabilityChanged: @MainActor (Bool) -> Void
    let onLiveLineVisibilityChanged: @MainActor (Bool) -> Void
    let onUserScrollingChanged: @MainActor (Bool) -> Void
    let onAutoScrollPinnedChanged: @MainActor (Bool) -> Void
    let onScrollViewportChanged: @MainActor (_ signals: ViewportScrollSignals, _ topContentRowId: String?, _ distanceFromBottomPts: Double) -> Void
    let onRecordAnchorDrift: @MainActor (_ driftPts: Double) -> Void
    let onTopStallStateChanged: @MainActor (_ isStalled: Bool) -> Void
    @ViewBuilder let cellContent: @MainActor (ChatTimelineEntry) -> CellContent

    private func makeCellConfigurator() -> @MainActor (UICollectionViewCell, ChatTimelineEntry) -> Void {
        let builder = cellContent
        return { cell, entry in
            if cell.backgroundConfiguration == nil {
                cell.backgroundConfiguration = UIBackgroundConfiguration.clear()
            }
            if cell.contentView.alpha != 1 {
                cell.contentView.alpha = 1
            }
            if cell.contentView.transform != .identity {
                cell.contentView.transform = .identity
            }
            // Keep `.id(entry.id)` ONLY on rare stateful approval/error/workflow cards so local
            // form state never leaks; omit `.id` on standard message/markdown/evidence cells so
            // `UIHostingContentView` reuses its SwiftUI ViewGraph and inline WebViews in place.
            if entry.reuseKind == .interactiveOrSpecial {
                cell.contentConfiguration = UIHostingConfiguration {
                    builder(entry)
                        .id(entry.id)
                }
                .margins(.all, 0)
                .background(Color.clear)
            } else {
                cell.contentConfiguration = UIHostingConfiguration {
                    builder(entry)
                }
                .margins(.all, 0)
                .background(Color.clear)
            }
        }
    }

    func makeUIViewController(context: Context) -> ChatTimelineViewController {
        let controller = ChatTimelineViewController()
        controller.onPullToRefresh = onPullToRefresh
        controller.onOcclusionChanged = onOcclusionChanged
        controller.onScrollabilityChanged = onScrollabilityChanged
        controller.onLiveLineVisibilityChanged = onLiveLineVisibilityChanged
        controller.onUserScrollingChanged = onUserScrollingChanged
        controller.onAutoScrollPinnedChanged = onAutoScrollPinnedChanged
        controller.onScrollViewportChanged = onScrollViewportChanged
        controller.onRecordAnchorDrift = onRecordAnchorDrift
        controller.onTopStallStateChanged = onTopStallStateChanged
        controller.configureCell = makeCellConfigurator()
        onAttachController(controller)
        return controller
    }

    func updateUIViewController(_ uiViewController: ChatTimelineViewController, context: Context) {
        uiViewController.onPullToRefresh = onPullToRefresh
        uiViewController.onOcclusionChanged = onOcclusionChanged
        uiViewController.onScrollabilityChanged = onScrollabilityChanged
        uiViewController.onLiveLineVisibilityChanged = onLiveLineVisibilityChanged
        uiViewController.onUserScrollingChanged = onUserScrollingChanged
        uiViewController.onAutoScrollPinnedChanged = onAutoScrollPinnedChanged
        uiViewController.onScrollViewportChanged = onScrollViewportChanged
        uiViewController.onRecordAnchorDrift = onRecordAnchorDrift
        uiViewController.onTopStallStateChanged = onTopStallStateChanged
        uiViewController.configureCell = makeCellConfigurator()
        onAttachController(uiViewController)
        uiViewController.update(
            cascadeId: cascadeId,
            migratedFromCascadeId: migratedFromCascadeId,
            selectionGeneration: selectionGeneration,
            entries: entries,
            renderFingerprint: renderFingerprint,
            foldGeneration: foldGeneration,
            expandedEvidenceGroupCount: expandedEvidenceGroupCount,
            topContentInset: topContentInset,
            canSupportPullToRefresh: canSupportPullToRefresh,
            isPullToRefreshEnabled: isPullToRefreshEnabled,
            isCascadeStreaming: isCascadeStreaming,
            isVerificationMode: isVerificationMode,
            hiddenPrefixCount: hiddenPrefixCount,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex: oldestLoadedStepIndex,
            firstRenderedItemId: firstRenderedItemId,
            liveLineItemId: liveLineItemId,
            isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom,
            scrollToBottomNonce: scrollToBottomNonce,
            hasSettledInitialScroll: hasSettledInitialScroll
        )
    }

    static func dismantleUIViewController(_ uiViewController: ChatTimelineViewController, coordinator: ()) {
        uiViewController.onVisibilityMilestone = nil
        uiViewController.onFirstVisibleContent = nil
        uiViewController.onFirstReadableContent = nil
        uiViewController.onPullToRefresh = nil
        uiViewController.onOcclusionChanged = nil
        uiViewController.onScrollabilityChanged = nil
        uiViewController.onLiveLineVisibilityChanged = nil
        uiViewController.onUserScrollingChanged = nil
        uiViewController.onAutoScrollPinnedChanged = nil
        uiViewController.onScrollViewportChanged = nil
        uiViewController.onRecordAnchorDrift = nil
        uiViewController.onTopStallStateChanged = nil
        uiViewController.configureCell = nil
    }
}
#else
private struct ChatScrollViewPullToRefreshBridge: View {
    let isEnabled: Bool
    var onAttachScrollView: ((AnyObject?) -> Void)? = nil
    let action: @MainActor () async -> Void

    var body: some View {
        Color.clear
    }
}
#endif

/// Calm in-stream live-line status row rendered at the end of the chat stream when the host
/// or device network is offline (`v2-ios-chat-offline`): spinner + `"Reconnecting to <Host>…"`
/// + subtle last-update subtitle, with zero banner card and zero Retry button.
private struct ChatOfflineReconnectingLiveLine: View {
    let isNoInternet: Bool
    let hostDisplayName: String
    let lastUpdatedAt: Date?
    let pendingOutboxCount: Int
    let isUncachedEmpty: Bool
    let shouldAnimateLive: Bool
    let lang: AppLanguage

    private var cleanHostName: String {
        hostDisplayName
            .replacingOccurrences(of: "Offline · ", with: "")
            .replacingOccurrences(of: "Connecting · ", with: "")
            .replacingOccurrences(of: "离线 · ", with: "")
            .replacingOccurrences(of: "连接中 · ", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var titleText: String {
        if isNoInternet {
            return lang.t("No Internet Connection", "无网络连接")
        }
        let host = cleanHostName.isEmpty ? lang.t("host", "主机") : cleanHostName
        return lang.t("Reconnecting to \(host)…", "正在重连 \(host)…")
    }

    private var relativeLastUpdateLabel: String? {
        guard let lastUpdatedAt else { return nil }
        let seconds = max(0, Int(Date().timeIntervalSince(lastUpdatedAt)))
        if seconds < 60 {
            return lang.t("just now", "刚刚")
        }
        let minutes = seconds / 60
        if minutes < 60 {
            return lang.t("\(minutes) min ago", "\(minutes) 分钟前")
        }
        let hours = minutes / 60
        if hours < 24 {
            return lang.t("\(hours) hr ago", "\(hours) 小时前")
        }
        let days = hours / 24
        return lang.t("\(days)d ago", "\(days) 天前")
    }

    private var subtitleText: String {
        if isUncachedEmpty {
            return isNoInternet
                ? lang.t("No internet · history loads when back online", "无网络连接 · 恢复联网后自动加载历史")
                : lang.t("Not cached on this device · history loads on reconnect", "当前设备未缓存 · 重连后自动加载历史")
        }
        if isNoInternet {
            if pendingOutboxCount > 0 {
                return lang.t(
                    "No internet · \(pendingOutboxCount) queued until back online",
                    "无网络连接 · \(pendingOutboxCount) 条消息将在恢复联网后发送"
                )
            }
            return lang.t(
                "No internet · messages queue until back online",
                "无网络连接 · 消息将在恢复联网后自动发送"
            )
        }
        if pendingOutboxCount > 0 {
            if let relative = relativeLastUpdateLabel {
                return lang.t(
                    "\(pendingOutboxCount) queued for reconnect · last synced \(relative)",
                    "\(pendingOutboxCount) 条消息将在重连后发送 · 上次同步 \(relative)"
                )
            }
            return lang.t(
                "\(pendingOutboxCount) queued for reconnect · showing cached state",
                "\(pendingOutboxCount) 条消息将在重连后发送 · 当前展示缓存状态"
            )
        }
        if let relative = relativeLastUpdateLabel {
            return lang.t(
                "Last synced \(relative) · showing state as of last sync",
                "上次同步 \(relative) · 当前展示为上次同步时的状态"
            )
        }
        return lang.t("Offline · showing state as of last sync", "离线 · 当前展示为上次同步时的状态")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: PocketIonSpacing.s8) {
                if isNoInternet {
                    Image(systemName: "wifi.slash")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 16, height: 16)
                } else {
                    AntigravityRunningArcIndicatorView(
                        isAnimated: shouldAnimateLive,
                        size: 12,
                        tint: AntigravityTheme.inkSecondary
                    )
                    .frame(width: 16, height: 16)
                }

                Text(titleText)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .frame(minHeight: 24, alignment: .leading)

            Text(subtitleText)
                .font(.system(size: 12, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.leading, 24)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, PocketIonSpacing.s4)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(titleText). \(subtitleText)")
        .accessibilityIdentifier("chat-offline-reconnecting-line")
    }
}
