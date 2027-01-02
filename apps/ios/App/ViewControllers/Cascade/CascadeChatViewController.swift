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
        struct CachedTimelineBuild {
            let preKey: Int
            let cascadeId: String
            let entries: [ChatTimelineEntry]
            let assistantReplyContextsByStepId: [String: AssistantReplyMenuContext]
            let renderFingerprint: Int
        }
        weak var attachedScrollView: UIScrollView?
        weak var timelineController: ChatTimelineViewController?
        var cachedTimelineBuild: CachedTimelineBuild?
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
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(PocketIonToastGround.self) private var toastGround: PocketIonToastGround?
    @State private var isCheckingDraftComputer: Bool = false
    @State private var isTurnStopped: Bool = false
    @State private var earlierMessagesTimer = EarlierMessagesTimer()
    @State private var delayedReadSince: Date?
    @State private var isShowingEndLineSignIn: Bool = false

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
    /// Why the card is there whose Retry runs: the store forgets it when the new try starts.
    @State private var retriedLoad: (cascadeId: String, failure: SheetListFailure?, text: String?)? = nil
    /// The conversation whose “is offline” card is tried again.
    @State private var reconnectingCascadeId: String? = nil
    /// The conversation whose grey bars have the room: messages that came in the meantime are laid out under them, unseen.
    @State private var messageBarsCascadeId: String? = nil
    private struct MeasuredScrollability: Equatable {
        let cascadeId: String
        let oldestStep: Int
        let entryCount: Int
        let isScrollable: Bool
    }
    @State private var isTimelineContentScrollable: Bool = true
    @State private var measuredScrollability: MeasuredScrollability? = nil
    @State private var openScreenFillState = ChatOpenScreenFillState()
    @State private var openScreenFillCascadeId: String = ""
    @State private var hasSettledInitialScroll: Bool = false
    @State private var idlePreloadedCascadeId: String? = nil
    @State private var anchoredCascadeId: String? = nil
    @State private var scrollOverlayState = ChatScrollOverlayState()
    @State private var scrollBookkeeping = ChatScrollBookkeeping()
    @Namespace private var longTextTransitionNamespace
    @State private var revertQuestion: RevertQuestion? = nil
    @State private var inspectedArtifactURI: String? = nil
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var mermaidFullScreenPresentation: MermaidFullScreenPresentation? = nil
    @State private var tableFullScreenPresentation: MarkdownTableFullScreenPresentation? = nil
    @State private var embedFullScreenPresentation: EmbedFullScreenPresentation? = nil
    @State private var toolDetails: CascadeStep? = nil
    @State private var longTextPresentation: LongTextPresentation? = nil
    @State private var messageTextSelectionPresentation: MessageTextSelectionPresentation? = nil
    @State private var desktopOnlyLinkNotice: MarkdownDesktopOnlyLinkKind? = nil
    @State private var isRenameAlertPresented: Bool = false
    @State private var isDeleteAlertPresented: Bool = false
    @State private var renameDraftTitle: String = ""
    @State private var isHostInfoPopoverPresented: Bool = false
    @State private var topFloatingChromeHeight: CGFloat = PocketIonSpec.Bar.height
    @State private var draftState: ChatDraftUIState
    @State private var pageNow = PageNow()

    public init(
        store: AntigravitySessionStore,
        onBack: (() -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil
    ) {
        self.store = store
        self.onBack = onBack
        self.onOpenSidebar = onOpenSidebar
        let initialDraft: ComposerDraft
        if !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected {
            initialDraft = store.composerDraft
        } else {
            if store.composerDraft.isEmpty {
                let ratelimit = ComposerNameRef(
                    kind: .file,
                    label: "ratelimit.go",
                    address: "file:///Users/dev/code/ledger-svc/ratelimit.go",
                    scopeKind: .file
                )
                initialDraft = ComposerDraft(parts: [.name(ratelimit), .text(" Use 1000/s instead — staging is smaller than prod.")])
            } else {
                initialDraft = store.composerDraft
            }
        }
        self._draftState = State(initialValue: ChatDraftUIState(draft: initialDraft))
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
        store.openConversationProject
    }

    private var isActiveSessionCloud: Bool {
        store.isOpenConversationInCloud
    }

    private var isActiveSessionHostOnline: Bool {
        store.isOpenConversationHostOnline
    }

    private var chatOfflinePresentation: ChatOfflinePresentation {
        ChatOfflinePresentation.evaluate(
            isVerificationMode: store.isVerificationMode || isStaticESDDFixtureView,
            hasPairedBackend: store.hasPairedBackend,
            isDeviceNetworkReachable: store.isDeviceNetworkReachable,
            isCloudConversation: isActiveSessionCloud,
            isCloudRelayChannel: store.activeHost.channel == .cloudRelay,
            isActiveSessionHostOnline: isActiveSessionHostOnline,
            isBackendConnecting: store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting,
            needsGoogleSignIn: store.needsGoogleSignIn
        )
    }

    /// The page as long as nothing was sent from it: the draft, or a new conversation that only this phone knows.
    private var unsentPage: PendingDraftConversation? {
        store.openUnsentConversation
    }

    private var isUnsentPageSendBlocked: Bool {
        guard unsentPage != nil else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        return chatOfflinePresentation.isOfflineShown
    }

    /// What the unsent page says of its computer, in the middle and in the pill.
    private var unsentPageHostStatus: HostStatusShown {
        let id = unsentPage?.originInstanceUuid ?? store.activeHost.instanceId
        let scope: AgentsHostFilterScope = isActiveSessionCloud ? .antigravityCloud : .localHost(id: id, name: activeHostDisplayName)
        return store.shownHostStatus(for: scope).forUnsentPage(
            isSendBlocked: isUnsentPageSendBlocked,
            isTooShortToShow: store.isHostLossTooShortToShow(for: scope),
            hasInternet: store.isDeviceNetworkReachable
        )
    }

    /// The middle goes with the first message. Under Reduce Motion it fades out.
    private var newPageLeaves: AnyTransition {
        guard reduceMotion, unsentPage != nil || store.isBrandNewEmptyCascade(store.activeCascadeId) else {
            return .identity
        }
        return .asymmetric(
            insertion: .identity,
            removal: .opacity.animation(AntigravityMotion.fade(PocketIonSpec.Motion.Base.fade, reduceMotion: true))
        )
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    /// What VoiceOver says after the project and the branch: where the conversation runs (the end says its state).
    private var activeHostAccessibilityName: String {
        PocketIonComputerWords.label(activeHostDisplayName, lang)
    }

    /// The computer as it was stored, or Cloud. Said through `PocketIonComputerWords`: it may be no name.
    private var activeHostDisplayName: String {
        if isActiveSessionCloud { return PocketIonWords.cloud(lang) }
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
        return chatOfflinePresentation.isConnecting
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

    private var activeHostStatusScope: AgentsHostFilterScope {
        if isActiveSessionCloud { return .antigravityCloud }
        let host = resolvedActiveRemoteHost()
        let id = host?.instanceId ?? activeOriginInstanceId ?? ""
        return .localHost(id: id, name: activeHostDisplayName)
    }

    private var activeHostShownStatus: HostStatusShown {
        guard (store.hasPairedBackend || store.isLiveBackendConnected),
              !store.isVerificationMode,
              !isStaticESDDFixtureView,
              activePendingDraft == nil else {
            return HostStatusShown(.online)
        }
        return store.shownHostStatus(for: activeHostStatusScope)
    }

    private var isTurnOpenOnHost: Bool {
        guard !isTurnStopped, store.activeTurnTerminalOutcome == .completed else { return false }
        switch store.activeSummary?.status {
        case .inProgress, .pending, .waiting, .blocked:
            return !store.activeSteps.isEmpty
        default:
            return false
        }
    }

    private var isEndLineSyncingLatest: Bool {
        guard !isPullRefreshing, !isRetryingLoad, activePendingDraft == nil, !isStaticESDDFixtureView else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        guard !store.isUnsentLocalNewConversation(store.activeCascadeId) else { return false }
        guard !store.isSendingActiveMessage, store.activeFailedSend == nil else { return false }
        return store.isSyncingLatestSteps
    }

    private var isEndLineDelayedRead: Bool {
        guard !isPullRefreshing, !isRetryingLoad, activePendingDraft == nil, !isStaticESDDFixtureView else { return false }
        guard !store.isSendingActiveMessage, store.activeFailedSend == nil else { return false }
        if let since = delayedReadSince, since == activeReadTimeout {
            return true
        }
        return CascadeStep.hasUnansweredLatestUserTurn(in: store.activeSteps)
            && store.activeSummary?.status != .cancelled
            && !store.isCascadeStreaming
            && store.isFirstOpenSlowHintVisible(for: store.activeCascadeId)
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
        return HistoryPaginationTopState.atRest(
            stored: storedState,
            failure: activeEarlierHistoryFailure,
            isOffline: !store.canAskForEarlierMessages(of: cid),
            saysBeginning: isTimelineContentScrollable
                && allDisplayItemCount > ChatTailWindowPolicy.defaultPageSize
                && !store.isAutoScrollPinnedToBottom,
            steps: store.evaluateStepWindowMetrics(
                for: cid,
                hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix
            ),
            localWindow: LocalDisplayWindowMetrics(
                totalLocalDisplayItemCount: allDisplayItemCount,
                hiddenLocalPrefixItemCount: hiddenPrefixCount,
                estimatedHiddenPrefixHeightPts: 0
            )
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
        triggerDistanceFromTopPts: Double? = nil,
        preserveBottomPin: Bool = false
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
        if !preserveBottomPin {
            scrollBookkeeping.autoScrollSettleTask?.cancel()
            scrollBookkeeping.autoScrollSettleTask = nil
            scrollBookkeeping.isSettlingAutoScroll = false
            scrollBookkeeping.isForceSettlingAutoScroll = false
            scrollBookkeeping.settlingSnapCount = 0
            scrollBookkeeping.isAutoScrollPinnedSnapshot = false
            store.isAutoScrollPinnedToBottom = false
        }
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
        let nextHiddenSuffix = preserveBottomPin ? 0 : ChatTailWindowPolicy.boundedHiddenSuffixCount(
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
    /// The top status row. It is always there and always as high (`EarlierMessagesPlace`), so toggling between its states
    /// NEVER inserts/deletes cells, changes cell height, shifts visible messages, or interrupts fling inertia.
    private func historyTopStatusSlotView(
        topState: HistoryPaginationTopState,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        showExplicitLoadEarlierPill: Bool,
        computer: String,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        firstRenderedItemId: String?
    ) -> some View {
        EarlierMessagesRow(
            phase: topState.phase,
            offersMore: showExplicitLoadEarlierPill,
            revealsOnTap: hiddenPrefixCount > 0 || bufferedCachedSteps > 0,
            hasHiddenMessages: hiddenPrefixCount > 0,
            computer: computer,
            language: lang,
            timer: earlierMessagesTimer,
            onLoad: {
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
            },
            onRetry: {
                scrollBookkeeping.isAutoScrollPinnedSnapshot = false
                store.isAutoScrollPinnedToBottom = false
                store.clearHistoryPagingFailureBoundary(for: store.activeCascadeId)
                dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
            }
        )
    }

    #if canImport(UIKit)
    private struct AssistantReplyMenuContext {
        let step: CascadeStep
        let isCloudConversation: Bool
    }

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
        pendingSteerBadgeStepIds: Set<String>,
        latestConversationalStepIndex: Int,
        lastUserStepIndex: Int?,
        isCurrentTargetHostOnline: Bool,
        isHeaderOffline: Bool
    ) -> (
        entries: [ChatTimelineEntry],
        inlineSubagentWaitingsCount: Int,
        assistantReplyContextsByStepId: [String: AssistantReplyMenuContext]
    ) {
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
        entries.reserveCapacity(renderedRows.count + inlineSubagentWaitings.count + 16)
        var assistantReplyContextsByStepId: [String: AssistantReplyMenuContext] = [:]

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
        let endsWithMessages = subagentWaitings.isEmpty
            && trailingLiveEntry == nil
            && queuedInlineSlots.isEmpty
            && effectiveBackgroundCount == 0
        var spacing = ChatRowSpacingPolicy()
        let firstStepIdx = store.activeSteps.first?.stepIndex ?? 0
        if !renderedRows.isEmpty {
            // Persistent constant-ID, constant-height top status slot:
            // always stands directly above the oldest message, never apart from it,
            // and never inserts/deletes cells across phase transitions -> 0pt jump.
            entries.append(
                .historyTopStatusSlot(
                    topState: resolvedTopPaginationState,
                    hiddenPrefixCount: hiddenPrefixCount,
                    bufferedCachedSteps: bufferedCachedSteps,
                    earlierCount: firstStepIdx,
                    showExplicitLoadEarlierPill: showExplicitLoadEarlierPill,
                    computer: store.openConversationComputerName(lang)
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
                let rowFeedback = store.feedbackKind(for: step)

                // Block-level virtualization for multi-block assistant replies so scrolled-off
                // `<agent-embed>` WebViews, Mermaid diagrams, tables, and dense inline-code
                // paragraphs recycle independently instead of living inside one monolithic cell.
                if (step.type == .plannerResponse || step.type == .notifyUser),
                   !step.showsStepError,
                   let prose = step.plannerResponse?.response,
                   !prose.isEmpty {
                    let plan = MarkdownBlockRenderPlanCache.plan(for: prose, variant: .assistant)
                    if plan.items.count > 1 {
                        assistantReplyContextsByStepId[step.id] = AssistantReplyMenuContext(
                            step: step,
                            isCloudConversation: isActiveSessionCloud
                        )
                        let stepIsActive = (step.status == .inProgress || step.status == .pending)
                            && store.isCascadeStreamingForDisplay
                            && isTrailingItem
                        let namedAutomations: [AutomationItem] = (!stepIsActive && !store.automations.isEmpty)
                            ? AutomationMentionsCache.newlyNamed(
                                cascadeId: step.cascadeId,
                                prose: prose,
                                stepIndex: step.stepIndex,
                                automations: store.automations,
                                originInstanceUuid: store.openConversationComputerId,
                                activeInstanceUuid: store.activeHost.instanceId,
                                steps: { store.untrackedStepsSnapshot(for: step.cascadeId) }
                            )
                            : []
                        let hasFooterChrome = showFooter && isLatestReply && !stepIsActive && shouldAnimateLive
                        let hasVoiceChrome = !store.isVerificationMode && step.voiceSummary != nil
                        let hasTurnChangesAnchor = !stepIsActive
                            && store.turnChangesAnchor(
                                forStepId: step.id,
                                cascadeId: step.cascadeId,
                                isRunning: store.isCascadeStreamingForDisplay
                            )?.hasEditOrCommand == true
                        let hasTurnDeliverables = !stepIsActive
                            && !(store.turnDeliverablesSlot(
                                forStepId: step.id,
                                cascadeId: step.cascadeId,
                                isRunning: store.isCascadeStreamingForDisplay
                            )?.isEmpty ?? true)
                        let hasTrailingChrome = !namedAutomations.isEmpty
                            || hasFooterChrome
                            || hasTurnChangesAnchor
                            || hasTurnDeliverables
                            || hasVoiceChrome

                        var seenBlockIds: Set<String> = []
                        seenBlockIds.reserveCapacity(plan.items.count)
                        let lastItemIndex = plan.items.count - 1
                        for (blockIdx, blockItem) in plan.items.enumerated() {
                            let baseBlockId = "\(step.displayId)-md-\(blockItem.id)"
                            let uniqueBlockId = seenBlockIds.insert(baseBlockId).inserted
                                ? baseBlockId
                                : "\(baseBlockId)#\(blockIdx)"
                            entries.append(
                                .assistantMarkdownBlock(
                                    id: uniqueBlockId,
                                    stepId: step.id,
                                    stepIndex: step.stepIndex,
                                    isFirstBlock: blockIdx == 0,
                                    isLastBlock: blockIdx == lastItemIndex && !hasTrailingChrome,
                                    isLatestAssistantReply: isLatestReply,
                                    isAgentReplyInCurrentTurn: isAgentReplyInCurrentTurn,
                                    topGap: blockIdx == 0 ? gap.top : 0,
                                    bottomGap: (blockIdx == lastItemIndex && !hasTrailingChrome) ? gap.bottom : 0,
                                    item: blockItem
                                )
                            )
                        }
                        if hasTrailingChrome {
                            entries.append(
                                .assistantReplyTrailing(
                                    step: step,
                                    isTrailingItem: isTrailingItem,
                                    bottomGap: gap.bottom,
                                    feedback: rowFeedback,
                                    isCloudConversation: isActiveSessionCloud,
                                    hasWorkspace: rowHasWorkspace,
                                    isHistoricalFork: isHistoricalFork,
                                    isForkingConversation: rowIsForking,
                                    showAssistantFooter: showFooter,
                                    isLatestAssistantReply: isLatestReply,
                                    namedAutomations: namedAutomations
                                )
                            )
                        }
                        break
                    }
                }

                entries.append(
                    .singleStep(
                        step: step,
                        isTrailingItem: isTrailingItem,
                        gap: gap,
                        feedback: rowFeedback,
                        isTargetHostOnline: rowTargetHostOnline,
                        isCloudConversation: isActiveSessionCloud,
                        hasWorkspace: rowHasWorkspace,
                        isHistoricalFork: isHistoricalFork,
                        isLastUserStepForFailedMatch: isLastUserStepForFailedMatch,
                        isForkingConversation: rowIsForking,
                        showAssistantFooter: showFooter,
                        isLatestAssistantReply: isLatestReply,
                        isAgentReplyInCurrentTurn: isAgentReplyInCurrentTurn,
                        showsPendingSteerBadge: pendingSteerBadgeStepIds.contains(step.id)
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
                var headerMetadata = metadata
                if isTrailingItem && isTurnOpenOnHost {
                    headerMetadata.hasActiveWork = true
                }
                if isActivelyStreamingTrailing, currentStep == nil, headerMetadata.latestFocus == nil {
                    // A plan and no step yet: the turn's focus came with an earlier group.
                    headerMetadata.latestFocus = store.activeTurnLatestFocus
                }
                entries.append(
                    .evidenceGroupHeader(
                        groupId: groupId,
                        stepCount: stepCount,
                        hasActiveStep: hasActiveStep,
                        metadata: headerMetadata,
                        currentStep: currentStep,
                        resolvedOutcome: resolvedEvidenceOutcome(
                            metadata: metadata,
                            isTrailingItem: isTrailingItem
                        ),
                        isExpanded: isExpanded,
                        isTrailingItem: isTrailingItem,
                        isOpen: store.expandedEvidenceGroupIds.contains(groupId),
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
        } else if CascadeDisplayItem.shouldShowStandaloneStoppedLine(
            in: store.displayItems,
            trailingTurnOutcome: isTurnStopped ? .stopped : store.activeTurnTerminalOutcome,
            isSending: store.isSendingActiveMessage,
            isCascadeStreaming: store.isCascadeStreamingForDisplay,
            hasPendingWaitingStep: !isTurnStopped && store.pendingWaitingStep != nil,
            hasFailedSend: store.activeFailedSend != nil,
            hasTrailingLiveStatus: false
        ) {
            entries.append(.trailingStoppedLine)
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
        // Tasks that go on after the turn sit above the computer's end slot.
        if effectiveBackgroundCount > 0 {
            entries.append(.backgroundSummary(effectiveBackgroundCount, topSpacing: spacing.gapAboveTaskLine()))
        }
        if !renderedRows.isEmpty && unsentPage == nil && !isStaticESDDFixtureView {
            entries.append(
                .offlineReconnecting(
                    hostStatus: activeHostShownStatus,
                    hostName: activeHostDisplayName,
                    lastUpdatedAt: resolvedOfflineLastUpdatedAt,
                    isSyncingLatest: isEndLineSyncingLatest,
                    isDelayedRead: isEndLineDelayedRead
                )
            )
        }
        return (entries, inlineSubagentWaitings.count, assistantReplyContextsByStepId)
    }

    private func resolveTimelineMenuContext(
        for entry: ChatTimelineEntry,
        assistantReplyContextsByStepId: [String: AssistantReplyMenuContext]
    ) -> AssistantReplyMenuContext? {
        switch entry {
        case .singleStep(
            let step, _, _, _, _, let isCloudConversation,
            _, _, _, _, _, _, _, _
        ):
            guard ChatMessageContextPreviewFormatter.isConversationalContextMenuStepType(step.type) else {
                return nil
            }
            return AssistantReplyMenuContext(
                step: step,
                isCloudConversation: isCloudConversation
            )
        case .assistantMarkdownBlock(_, let stepId, _, _, _, _, _, _, _, _):
            return assistantReplyContextsByStepId[stepId]
        case .assistantReplyTrailing(
            let step, _, _, _, let isCloudConversation, _,
            _, _, _, _, _
        ):
            return AssistantReplyMenuContext(
                step: step,
                isCloudConversation: isCloudConversation
            )
        default:
            return nil
        }
    }

    private func fullUserMessageText(for step: CascadeStep) -> String {
        let direct = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !step.userInputItems.isEmpty {
            let parsed = UserPromptCapsuleParser.parse(
                promptText: direct.isEmpty ? nil : direct,
                attachedMentions: step.attachedMentions,
                userInputItems: step.userInputItems,
                known: store.knownCommands
            )
            if parsed.hasInlineCapsules {
                let copied = parsed.copyText.trimmingCharacters(in: .whitespacesAndNewlines)
                if !copied.isEmpty { return copied }
            }
        }
        if !direct.isEmpty { return direct }
        return step.userInputItems.map(\.plainText).joined().trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func openMessageTextSelection(
        for entry: ChatTimelineEntry,
        assistantReplyContextsByStepId: [String: AssistantReplyMenuContext]
    ) {
        guard let context = resolveTimelineMenuContext(
            for: entry,
            assistantReplyContextsByStepId: assistantReplyContextsByStepId
        ) else {
            return
        }
        let step = context.step
        if step.type == .userInput {
            let fullUserText = fullUserMessageText(for: step)
            guard !fullUserText.isEmpty else { return }
            messageTextSelectionPresentation = MessageTextSelectionPresentation(
                text: fullUserText,
                allowsQuote: false
            )
        } else if let responseText = step.plannerResponse?.response,
                  !responseText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            messageTextSelectionPresentation = MessageTextSelectionPresentation(
                text: responseText,
                allowsQuote: true
            )
        }
    }

    /// Lazily builds UIKit `UIContextMenuConfiguration` ONLY on long-press so scrolling through
    /// messages never invokes `ChatMessageContextPreviewFormatter.assistantExcerpt` / regex scrubbing
    /// or allocates per-cell SwiftUI `.contextMenu` interactions. Works uniformly across monolithic
    /// `.singleStep` rows and block-virtualized `.assistantMarkdownBlock` / `.assistantReplyTrailing`
    /// rows (always targeting the full reply).
    private func makeTimelineContextMenuConfiguration(
        for entry: ChatTimelineEntry,
        assistantReplyContextsByStepId: [String: AssistantReplyMenuContext]
    ) -> UIContextMenuConfiguration? {
        guard let context = resolveTimelineMenuContext(
            for: entry,
            assistantReplyContextsByStepId: assistantReplyContextsByStepId
        ) else {
            return nil
        }

        let step = context.step
        let isCloudConversation = context.isCloudConversation
        if step.type != .userInput,
           (step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) {
            return nil
        }

        return UIContextMenuConfiguration(
            identifier: entry.id as NSString,
            previewProvider: { [self] in
                let previewView: ChatMessageContextPreviewCard
                if step.type == .userInput {
                    previewView = ChatMessageContextPreviewCard(
                        style: .user,
                        text: ChatMessageContextPreviewFormatter.userExcerpt(
                            promptText: step.userInput,
                            contextChips: step.attachedMentions,
                            userInputItems: step.userInputItems,
                            attachmentCount: step.attachedMedia.count,
                            isChinese: lang == .zhHans,
                            known: store.knownCommands
                        )
                    )
                } else {
                    previewView = ChatMessageContextPreviewCard(
                        style: .assistant,
                        text: ChatMessageContextPreviewFormatter.assistantExcerpt(
                            from: step.plannerResponse?.response ?? ""
                        )
                    )
                }
                let hosting = UIHostingController(
                    rootView: previewView
                        .environment(\.appLanguage, lang)
                        .environment(\.colorScheme, colorScheme)
                )
                hosting.view.backgroundColor = .clear
                let width: CGFloat = 312
                let fitting = hosting.sizeThatFits(
                    in: CGSize(width: width, height: UIView.layoutFittingExpandedSize.height)
                )
                hosting.preferredContentSize = CGSize(
                    width: max(width, ceil(fitting.width)),
                    height: max(56, ceil(fitting.height))
                )
                return hosting
            },
            actionProvider: { [self] _ in
                var elements: [UIMenuElement] = []
                if step.type == .userInput {
                    let fullUserText = fullUserMessageText(for: step)
                    if !fullUserText.isEmpty {
                        elements.append(
                            UIAction(
                                title: lang.t("Copy", "复制"),
                                image: UIImage(systemName: "doc.on.doc")
                            ) { _ in
                                MarkdownClipboardHelper.copyText(fullUserText)
                            }
                        )
                        elements.append(
                            UIAction(
                                title: PocketIonWords.selectText(lang),
                                image: UIImage(systemName: "selection.pin.in.out")
                            ) { _ in
                                messageTextSelectionPresentation = MessageTextSelectionPresentation(
                                    text: fullUserText,
                                    allowsQuote: false
                                )
                            }
                        )
                        elements.append(
                            UIAction(
                                title: PocketIonWords.edit(lang),
                                image: UIImage(systemName: "pencil")
                            ) { _ in
                                store.restorePromptIntoComposer(
                                    promptText: fullUserText,
                                    userInputItems: step.userInputItems,
                                    limit: LongTextDeviceThreshold.lineLimit
                                )
                            }
                        )
                    }
                    if store.isStepRevertible(step, isCloudConversation: isCloudConversation) {
                        elements.append(
                            UIAction(
                                title: lang.t("Rewind", "回退"),
                                image: UIImage(systemName: "arrow.uturn.backward"),
                                attributes: [.destructive]
                            ) { _ in
                                askToRevert(step)
                            }
                        )
                    }
                } else if let responseText = step.plannerResponse?.response, !responseText.isEmpty {
                    elements.append(
                        UIAction(
                            title: lang.t("Copy", "复制"),
                            image: UIImage(systemName: "doc.on.doc")
                        ) { _ in
                            MarkdownClipboardHelper.copyText(responseText)
                        }
                    )
                    elements.append(
                        UIAction(
                            title: PocketIonWords.selectText(lang),
                            image: UIImage(systemName: "selection.pin.in.out")
                        ) { _ in
                            messageTextSelectionPresentation = MessageTextSelectionPresentation(
                                text: responseText,
                                allowsQuote: true
                            )
                        }
                    )
                    elements.append(
                        UIAction(
                            title: PocketIonWords.quote(lang),
                            image: UIImage(systemName: "text.quote")
                        ) { _ in
                            store.quoteReplyToComposer(responseText)
                        }
                    )
                }
                return UIMenu(children: elements)
            }
        )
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

    private static func unorderedSetHash(_ set: Set<String>) -> Int {
        var xor = 0
        for value in set {
            var h = Hasher()
            h.combine(value)
            xor ^= h.finalize()
        }
        return xor
    }

    private func computeTimelinePreBuildKey(
        allDisplayItemsCount: Int,
        renderedItemsFirstId: String?,
        renderedItemsLastId: String?,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        effectiveHiddenSuffixCount: Int,
        showExplicitLoadEarlierPill: Bool,
        resolvedTopPaginationState: HistoryPaginationTopState,
        isCurrentTargetHostOnline: Bool,
        isHeaderOffline: Bool,
        activePendingWaitingKey: String?,
        bottomDockedApprovalKey: String?,
        isTurnWaitingForApproval: Bool
    ) -> Int {
        var hasher = Hasher()
        hasher.combine(store.activeCascadeId)
        hasher.combine(store.displayItemsRevisionByCascadeId[store.activeCascadeId] ?? 0)
        hasher.combine(store.timelineFoldGeneration)
        hasher.combine(store.timelineInteractionRevision)
        hasher.combine(streamingFollowSignature)
        hasher.combine(allDisplayItemsCount)
        hasher.combine(renderedItemsFirstId)
        hasher.combine(renderedItemsLastId)
        hasher.combine(store.activeSteps.first?.stepIndex)
        hasher.combine(store.activeSteps.last?.stepIndex)
        hasher.combine(hiddenPrefixCount)
        hasher.combine(bufferedCachedSteps)
        hasher.combine(effectiveHiddenSuffixCount)
        hasher.combine(hasUnloadedServerHistoryPrefix)
        hasher.combine(showExplicitLoadEarlierPill)
        hasher.combine(resolvedTopPaginationState)
        hasher.combine(isTimelineContentScrollable)
        hasher.combine(activeEarlierHistoryFailure?.message)
        hasher.combine(store.isCascadeStreamingForDisplay)
        hasher.combine(store.isSendingActiveMessage)
        hasher.combine(store.activeTurnLatestFocus)
        hasher.combine(store.activeFailedSend?.stepIndex)
        hasher.combine(store.activeFailedSend?.errorMessage)
        hasher.combine(isTurnStopped)
        hasher.combine(store.activeTurnTerminalOutcome)
        hasher.combine(isCurrentTargetHostOnline)
        hasher.combine(isHeaderOffline)
        hasher.combine(store.isDeviceNetworkReachable)
        hasher.combine(activeHostDisplayName)
        hasher.combine(store.openConversationComputerName(lang))
        hasher.combine(store.pendingOutboxCount)
        hasher.combine(resolvedOfflineLastUpdatedAt.map { Int($0.timeIntervalSince1970 / 60) })
        hasher.combine(isActiveSessionCloud)
        hasher.combine(activeWorkspaceHasUri)
        hasher.combine(store.isForkingConversation)
        hasher.combine(activePendingWaitingKey)
        hasher.combine(bottomDockedApprovalKey)
        hasher.combine(isTurnWaitingForApproval)
        hasher.combine(store.activeSubagentWaitingSteps.count)
        for sub in store.activeSubagentWaitingSteps {
            hasher.combine(sub.waitingInteractionKey)
            hasher.combine(sub.status.rawValue)
        }
        hasher.combine(store.expandedEvidenceGroupIds.count)
        hasher.combine(Self.unorderedSetHash(store.expandedEvidenceGroupIds))
        hasher.combine(store.collapsedLiveEvidenceGroupIds.count)
        hasher.combine(Self.unorderedSetHash(store.collapsedLiveEvidenceGroupIds))
        hasher.combine(store.additionalEvidenceStepsByGroup)
        hasher.combine(store.expandedTerminalStepIds.count)
        hasher.combine(Self.unorderedSetHash(store.expandedTerminalStepIds))
        hasher.combine(store.collapsedFailedTerminalStepIds.count)
        hasher.combine(Self.unorderedSetHash(store.collapsedFailedTerminalStepIds))
        hasher.combine(backgroundCount)
        hasher.combine(backgroundOwner == store.activeCascadeId)
        hasher.combine(store.activeSummary?.effectiveRunningBackgroundTaskCount ?? 0)
        hasher.combine(store.activeSummary?.hasRunningSubagents == true)
        hasher.combine(store.activeSummary?.isBackgroundWorking == true)
        hasher.combine(store.activeSummary?.status.rawValue)
        hasher.combine(store.queuedMessages.count)
        for queued in store.queuedMessages where queued.cascadeId == store.activeCascadeId {
            hasher.combine(queued.id)
            hasher.combine(queued.text)
            hasher.combine(queued.serverMessageId)
        }
        hasher.combine(store.editingQueuedMessageId)
        hasher.combine(store.unsentQueuedMessages.count)
        for tombstone in store.unsentQueuedMessages {
            hasher.combine(tombstone.id)
        }
        hasher.combine(store.stepFeedbackByStepId.count)
        var feedbackXor = 0
        for (stepId, feedback) in store.stepFeedbackByStepId {
            var entryHasher = Hasher()
            entryHasher.combine(stepId)
            entryHasher.combine(feedback)
            feedbackXor ^= entryHasher.finalize()
        }
        hasher.combine(feedbackXor)
        hasher.combine(store.automations.count)
        for automation in store.automations {
            hasher.combine(automation.id)
            hasher.combine(automation.isEnabled)
            hasher.combine(automation.title)
            hasher.combine(automation.scheduleSummary)
            hasher.combine(automation.lastRunText)
            hasher.combine(automation.lastRunAt)
            hasher.combine(automation.isRunningNow)
            hasher.combine(automation.needsReview)
            hasher.combine(automation.lastError)
        }
        hasher.combine(latestAssistantReplyStepId)
        hasher.combine(lang.rawValue)
        hasher.combine(shouldAnimateLive)
        hasher.combine(unsentPage != nil)
        return hasher.finalize()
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
        pendingSteerBadgeCount: Int,
        inlineSubagentWaitingsCount: Int
    ) -> Int {
        var hasher = Hasher()
        hasher.combine(store.displayItemsRevisionByCascadeId[store.activeCascadeId] ?? 0)
        hasher.combine(store.timelineFoldGeneration)
        hasher.combine(store.timelineInteractionRevision)
        hasher.combine(store.queuedMessages.count)
        for queued in store.queuedMessages where queued.cascadeId == store.activeCascadeId {
            hasher.combine(queued.id)
            hasher.combine(queued.text)
            hasher.combine(queued.serverMessageId)
        }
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
        hasher.combine(isTimelineContentScrollable)
        hasher.combine(activeEarlierHistoryFailure?.message)
        hasher.combine(renderedRowsCount)
        hasher.combine(store.isCascadeStreamingForDisplay)
        hasher.combine(store.isSendingActiveMessage)
        hasher.combine(store.activeTurnLatestFocus)
        hasher.combine(store.activeFailedSend != nil)
        hasher.combine(isTurnStopped)
        hasher.combine(store.activeTurnTerminalOutcome)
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
        hasher.combine(pendingSteerBadgeCount)
        hasher.combine(store.expandedEvidenceGroupIds.count)
        hasher.combine(store.collapsedLiveEvidenceGroupIds.count)
        hasher.combine(store.additionalEvidenceStepsByGroup)
        hasher.combine(backgroundCount)
        hasher.combine(store.activeSummary?.effectiveRunningBackgroundTaskCount ?? 0)
        hasher.combine(store.activeSummary?.hasRunningSubagents == true)
        hasher.combine(store.activeSummary?.isBackgroundWorking == true)
        hasher.combine(store.expandedTerminalStepIds.count)
        hasher.combine(store.collapsedFailedTerminalStepIds.count)
        hasher.combine(store.stepFeedbackByStepId.count)
        var feedbackXor = 0
        for (stepId, feedback) in store.stepFeedbackByStepId {
            var entryHasher = Hasher()
            entryHasher.combine(stepId)
            entryHasher.combine(feedback)
            feedbackXor ^= entryHasher.finalize()
        }
        hasher.combine(feedbackXor)
        hasher.combine(store.automations.count)
        for automation in store.automations {
            hasher.combine(automation.id)
            hasher.combine(automation.isEnabled)
            hasher.combine(automation.title)
            hasher.combine(automation.scheduleSummary)
            hasher.combine(automation.lastRunText)
            hasher.combine(automation.lastRunAt)
            hasher.combine(automation.isRunningNow)
            hasher.combine(automation.needsReview)
            hasher.combine(automation.lastError)
        }
        hasher.combine(inlineSubagentWaitingsCount)
        return hasher.finalize()
    }

    private func liveTimelineCollectionView(
        timelineEntries: [ChatTimelineEntry],
        assistantReplyContextsByStepId: [String: AssistantReplyMenuContext],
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
                _, _, _, let metadata, let currentStep, _, _, let isTrailing, _, let isActivelyStreamingTrailing
            ):
                let hasPlan = !(metadata.stepPlan?.steps.isEmpty ?? true)
                return isTrailing && isActivelyStreamingTrailing && (currentStep != nil || hasPlan)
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
            onScrollabilityChanged: { scrollable, measuredCid, measuredOldestStep, measuredEntryCount in
                if isTimelineContentScrollable != scrollable {
                    isTimelineContentScrollable = scrollable
                }
                let nextMeasured = MeasuredScrollability(
                    cascadeId: measuredCid,
                    oldestStep: measuredOldestStep,
                    entryCount: measuredEntryCount,
                    isScrollable: scrollable
                )
                if measuredScrollability != nextMeasured {
                    measuredScrollability = nextMeasured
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
            onContextMenuConfiguration: { entry in
                makeTimelineContextMenuConfiguration(
                    for: entry,
                    assistantReplyContextsByStepId: assistantReplyContextsByStepId
                )
            },
            onContextMenuPreviewAction: { entry in
                openMessageTextSelection(
                    for: entry,
                    assistantReplyContextsByStepId: assistantReplyContextsByStepId
                )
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
        .task(id: earlierMessagesWait(timelineEntries.first)) {
            guard let wait = earlierMessagesWait(timelineEntries.first) else { return }
            await earlierMessagesTimer.follow(wait.phase, in: wait.conversation, began: wait.began)
        }
        .task(id: openScreenFillTrigger(
            timelineEntryCount: timelineEntries.count,
            hiddenPrefixCount: hiddenPrefixCount,
            bufferedCachedSteps: store.bufferedCachedStepsAboveLoaded(for: store.activeCascadeId)
        )) {
            stepOpenScreenFillIfNeeded(
                timelineEntryCount: timelineEntries.count,
                hiddenPrefixCount: hiddenPrefixCount,
                bufferedCachedSteps: store.bufferedCachedStepsAboveLoaded(for: store.activeCascadeId),
                scrollProxy: scrollProxy,
                allItemIds: allItemIds,
                firstRenderedItemId: firstRenderedItemId
            )
        }
    }

    private struct OpenScreenFillTrigger: Equatable {
        let cascadeId: String
        let fillState: ChatOpenScreenFillState
        let hasSettledInitialScroll: Bool
        let measuredScrollability: MeasuredScrollability?
        let isPinnedToBottom: Bool
        let isUserDragging: Bool
        let hiddenPrefixCount: Int
        let bufferedCachedSteps: Int
        let hasUnloadedServerHistoryPrefix: Bool
        let oldestLoadedStepIndex: Int
        let timelineEntryCount: Int
        let isInitialStepsLoading: Bool
        let isSyncingLatestSteps: Bool
        let isAwaitingHistoricalPrefix: Bool
        let isConnecting: Bool
        let isRemoteLoadInFlight: Bool
        let isLocalExpandInFlight: Bool
        let isPullRefreshing: Bool
        let hasFailedBoundary: Bool
        let canFetchFromServer: Bool
    }

    private func openScreenFillTrigger(
        timelineEntryCount: Int,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int
    ) -> OpenScreenFillTrigger {
        let cid = store.activeCascadeId
        return OpenScreenFillTrigger(
            cascadeId: cid,
            fillState: openScreenFillCascadeId == cid ? openScreenFillState : ChatOpenScreenFillState(),
            hasSettledInitialScroll: hasSettledInitialScroll,
            measuredScrollability: measuredScrollability,
            isPinnedToBottom: store.isAutoScrollPinnedToBottom,
            isUserDragging: scrollBookkeeping.isUserScrolling,
            hiddenPrefixCount: hiddenPrefixCount,
            bufferedCachedSteps: bufferedCachedSteps,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex: store.activeSteps.first?.stepIndex ?? 0,
            timelineEntryCount: timelineEntryCount,
            isInitialStepsLoading: store.isLoadingSteps,
            isSyncingLatestSteps: store.isSyncingLatestSteps,
            isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix,
            isConnecting: isActivelyConnectingForChat,
            isRemoteLoadInFlight: isLoadingEarlierServerHistoryForActiveCascade,
            isLocalExpandInFlight: isLoadingOlderMessages || scrollBookkeeping.isLocalPagePrepInFlight,
            isPullRefreshing: isPullRefreshing,
            hasFailedBoundary: activeEarlierHistoryFailure != nil,
            canFetchFromServer: store.isAppInForegroundForPaging
                && store.canAskForEarlierMessages(of: cid)
                && !isActiveSessionCloud
                && !store.isVerificationMode
        )
    }

    @MainActor
    private func stepOpenScreenFillIfNeeded(
        timelineEntryCount: Int,
        hiddenPrefixCount: Int,
        bufferedCachedSteps: Int,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        firstRenderedItemId: String?
    ) {
        let targetCid = store.activeCascadeId
        guard !targetCid.isEmpty, !isStaticESDDFixtureView else { return }
        if openScreenFillCascadeId != targetCid {
            openScreenFillCascadeId = targetCid
            openScreenFillState = ChatOpenScreenFillState()
        }
        let oldestStep = store.activeSteps.first?.stepIndex ?? 0
        let hasMeasuredCurrentLayout = measuredScrollability?.cascadeId == targetCid
            && measuredScrollability?.oldestStep == oldestStep
            && measuredScrollability?.entryCount == timelineEntryCount
        let input = ChatOpenScreenFillInput(
            hasRenderedItems: timelineEntryCount > 1,
            hasSettledInitialScroll: hasSettledInitialScroll,
            hasMeasuredScrollability: hasMeasuredCurrentLayout,
            isContentScrollable: measuredScrollability?.isScrollable ?? isTimelineContentScrollable,
            isPinnedToBottom: store.isAutoScrollPinnedToBottom,
            isUserDragging: scrollBookkeeping.isUserScrolling,
            hiddenLocalPrefixCount: hiddenPrefixCount,
            bufferedCachedSteps: bufferedCachedSteps,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex: oldestStep,
            // Wait for newest messages before fetching earlier pages so two rings never turn at once.
            isInitialStepsLoading: store.isLoadingSteps || store.isSyncingLatestSteps,
            isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix,
            isConnecting: isActivelyConnectingForChat,
            isRemoteLoadInFlight: isLoadingEarlierServerHistoryForActiveCascade,
            isLocalExpandInFlight: isLoadingOlderMessages || scrollBookkeeping.isLocalPagePrepInFlight,
            isPullRefreshing: isPullRefreshing,
            hasFailedBoundary: activeEarlierHistoryFailure != nil,
            canFetchFromServer: store.isAppInForegroundForPaging
                && store.canAskForEarlierMessages(of: targetCid)
                && !isActiveSessionCloud
                && !store.isVerificationMode,
            isVerificationMode: store.isVerificationMode || isStaticESDDFixtureView
        )
        let decision = ChatOpenScreenFillPolicy.step(state: openScreenFillState, input: input)
        if openScreenFillState != decision.nextState {
            openScreenFillState = decision.nextState
        }
        switch decision.action {
        case .wait, .settle:
            break
        case .revealLocal:
            loadOlderMessages(
                scrollProxy: scrollProxy,
                allItemIds: allItemIds,
                currentHiddenPrefixCount: hiddenPrefixCount,
                anchorItemId: firstRenderedItemId,
                preserveBottomPin: true
            )
        case .revealCached:
            revealCachedEarlierHistoryForOpenFill(cascadeId: targetCid, maxSteps: bufferedCachedSteps)
        case .fetchRemotePage:
            dispatchOpenScreenFillRemotePage(cascadeId: targetCid)
        }
    }

    @MainActor
    private func revealCachedEarlierHistoryForOpenFill(cascadeId: String, maxSteps: Int) {
        guard maxSteps > 0, !scrollBookkeeping.isLocalPagePrepInFlight else { return }
        scrollBookkeeping.localPagePrepToken &+= 1
        let prepToken = scrollBookkeeping.localPagePrepToken
        let revealToken = scrollBookkeeping.beginTopRevealWindow()
        scrollBookkeeping.isLocalPagePrepInFlight = true
        isLoadingOlderMessages = true
        scrollBookkeeping.localPagePrepTask?.cancel()
        scrollBookkeeping.localPagePrepTask = Task { @MainActor in
            defer {
                if scrollBookkeeping.localPagePrepToken == prepToken {
                    scrollBookkeeping.isLocalPagePrepInFlight = false
                    isLoadingOlderMessages = false
                }
                scrollBookkeeping.endTopRevealWindow(token: revealToken)
            }
            let revealed = await store.revealCachedEarlierHistoryPage(
                cascadeId: cascadeId,
                maxSteps: min(ChatHistoryPagingConstants.processSpanSearchBudgetSteps, maxSteps)
            )
            await Task.yield()
            if !revealed && openScreenFillCascadeId == cascadeId {
                openScreenFillState = ChatOpenScreenFillState(
                    remotePagesFetched: openScreenFillState.remotePagesFetched,
                    localRevealsUsed: openScreenFillState.localRevealsUsed,
                    isSettled: true,
                    activeRemotePageBeforeStepIndex: nil
                )
            }
        }
    }

    @MainActor
    private func dispatchOpenScreenFillRemotePage(cascadeId: String) {
        let revealToken = scrollBookkeeping.beginTopRevealWindow()
        let loadTask = store.requestEarlierHistoryPage(
            cascadeId: cascadeId,
            triggerSource: .explicitTopOrRetry,
            applyToVisibleTimeline: true
        )
        guard let loadTask else {
            scrollBookkeeping.endTopRevealWindow(token: revealToken)
            if openScreenFillCascadeId == cascadeId {
                let canFetchNow = store.isAppInForegroundForPaging
                    && store.canAskForEarlierMessages(of: cascadeId)
                openScreenFillState = ChatOpenScreenFillState(
                    remotePagesFetched: canFetchNow
                        ? openScreenFillState.remotePagesFetched
                        : max(0, openScreenFillState.remotePagesFetched - 1),
                    localRevealsUsed: openScreenFillState.localRevealsUsed,
                    isSettled: canFetchNow,
                    activeRemotePageBeforeStepIndex: nil
                )
            }
            return
        }
        scrollBookkeeping.topRevealWatcherTask = Task { @MainActor in
            await loadTask.value
            await Task.yield()
            scrollBookkeeping.endTopRevealWindow(token: revealToken)
        }
    }

    /// What the timer of the top row waits for. It changes with the conversation and the phase, not with the text of a reply.
    private struct EarlierMessagesWait: Equatable {
        let conversation: String
        let phase: HistoryPaginationPhase
        let began: Int64?
    }

    private func earlierMessagesWait(_ entry: ChatTimelineEntry?) -> EarlierMessagesWait? {
        guard case .historyTopStatusSlot(let topState, _, _, _, _, _) = entry else { return nil }
        return EarlierMessagesWait(
            conversation: store.activeCascadeId,
            phase: topState.phase,
            began: topState.phase == .loadingLocalDelayed ? topState.localExpandStartedAtMonotonicMs : nil
        )
    }
    #endif

    @ViewBuilder
    private func configuredTimelineCellView(
        for entry: ChatTimelineEntry,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        hiddenPrefixCount: Int,
        firstRenderedItemId: String?
    ) -> some View {
        let base = timelineCellView(
            for: entry,
            scrollProxy: scrollProxy,
            allItemIds: allItemIds,
            hiddenPrefixCount: hiddenPrefixCount,
            firstRenderedItemId: firstRenderedItemId
        )
        .environment(\.openToolDetails) { step in
            toolDetails = step
        }
        .environment(\.antigravityInspectArtifact) { uri in
            inspectedArtifactURI = uri
        }
        .environment(\.antigravityOpenImagePreview) { presentation in
            imagePreviewPresentation = presentation
        }
        .environment(\.antigravityOpenMermaidFullScreen) { presentation in
            mermaidFullScreenPresentation = presentation
        }
        .environment(\.antigravityOpenTableFullScreen) { presentation in
            tableFullScreenPresentation = presentation
        }
        .environment(\.antigravityOpenEmbedFullScreen) { presentation in
            embedFullScreenPresentation = presentation
        }
        .environment(\.antigravityIsScrollingActive) { [weak store = store] in
            store?.isUiBusyForPreload == true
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
        // environment, so forward the Duo profile for the 720pt readable measure, the language,
        // and the store whose toast a table or a diagram shows on its own screen.
        .environment(\.pocketIonToastStore, store)
        .antigravityReadableContentWidth()
        .environment(\.antigravityDuoLayoutProfile, duoLayout)
        .environment(\.appLanguage, lang)
        .environment(pageNow)
        if entry.needsKnownCommands {
            base.knowsCommands(of: store)
        } else {
            base
        }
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
        case .historyTopStatusSlot(let topState, let slotHiddenPrefix, let slotBufferedCached, _, let slotShowExplicitPill, let computer):
            historyTopStatusSlotView(
                topState: topState,
                hiddenPrefixCount: slotHiddenPrefix,
                bufferedCachedSteps: slotBufferedCached,
                showExplicitLoadEarlierPill: slotShowExplicitPill,
                computer: computer,
                scrollProxy: scrollProxy,
                allItemIds: allItemIds,
                firstRenderedItemId: firstRenderedItemId
            )
        case .singleStep(
            let step,
            let isTrailingItem,
            let gap,
            _,
            let isTargetHostOnline,
            let isCloudConversation,
            let hasWorkspace,
            let isHistoricalFork,
            let isLastUserStepForFailedMatch,
            _,
            let showAssistantFooter,
            let isLatestAssistantReply,
            _,
            let showsPendingSteerBadge
        ):
            CascadeStepCellView(
                store: store,
                step: step,
                isTargetHostOnline: isTargetHostOnline,
                isCloudConversation: isCloudConversation,
                isTrailingItem: isTrailingItem,
                precomputedHasWorkspace: hasWorkspace,
                precomputedIsHistoricalFork: isHistoricalFork,
                precomputedIsLastUserStep: isLastUserStepForFailedMatch,
                precomputedShowsPendingSteerBadge: showsPendingSteerBadge,
                showAssistantFooter: showAssistantFooter,
                isLatestAssistantReply: isLatestAssistantReply,
                onRequestRevert: { askToRevert(step) },
                onEditFailedSend: { editFailedSend(for: step.cascadeId) }
            )
            .padding(.top, gap.top)
            .padding(.bottom, gap.bottom)
            // A cell that draws nothing still needs a height, or self-sizing falls back to the estimate.
            .frame(minHeight: 1)
        case .assistantMarkdownBlock(
            _,
            _,
            let stepIndex,
            let isFirstBlock,
            _,
            _,
            _,
            let topGap,
            let bottomGap,
            let item
        ):
            let blockView = AntigravityMarkdownBlockCellView(
                item: item,
                variant: .assistant,
                store: store
            )
            .padding(.top, topGap)
            .padding(.bottom, bottomGap)
            .frame(minHeight: 1)
            if isFirstBlock {
                blockView
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("step-prose-\(stepIndex)")
            } else {
                blockView
            }
        case .assistantReplyTrailing(
            let step,
            let isTrailingItem,
            let bottomGap,
            let feedback,
            let isCloudConversation,
            let hasWorkspace,
            let isHistoricalFork,
            let isForkingConversation,
            let showAssistantFooter,
            let isLatestAssistantReply,
            let namedAutomations
        ):
            AssistantReplyTrailingView(
                store: store,
                step: step,
                isCloudConversation: isCloudConversation,
                isTrailingItem: isTrailingItem,
                hasWorkspace: hasWorkspace,
                isHistoricalFork: isHistoricalFork,
                showAssistantFooter: showAssistantFooter,
                isLatestAssistantReply: isLatestAssistantReply,
                feedback: feedback,
                isForkingConversation: isForkingConversation,
                namedAutomations: namedAutomations
            )
            .padding(.bottom, bottomGap)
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
            let isOpen,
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
                isOpen: isOpen,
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
                onOpenFullScreenCommand: { cmd, sentence, isRunning in
                    store.presentedSheet = .commandOutput(
                        sentence: sentence,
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
            HStack(spacing: PocketIonSpacing.s6) {
                Circle()
                    .fill(AntigravityTheme.statusWaiting)
                    .frame(width: 7, height: 7)
                Text(PocketIonWords.subagentsNeedApproval(count, lang))
                .pocketIonFont(.footnoteSemibold)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, ChatRowSpacingPolicy.message)
            .accessibilityIdentifier("chat-subagent-blocked-header")
        case .subagentWaiting(let subStep):
            if subStep.effectiveRequestedInteraction != nil {
                let roleTitle = subStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines)
                let summaryText = subStep.displayToolSummary?.trimmingCharacters(in: .whitespacesAndNewlines)
                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(
                        (roleTitle?.isEmpty == false ? roleTitle! : nil)
                            ?? (summaryText?.isEmpty == false ? summaryText! : nil)
                            ?? lang.t("An action of a subagent", "子 Agent 的操作")
                    )
                    .pocketIonFont(.footnoteSemibold)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(2)
                    Text(PocketIonConversationState.needsYou.word(lang) ?? "")
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, PocketIonSpacing.s4)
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
        case .trailingStoppedLine:
            StepsRailStandaloneStoppedRowView(lang: lang)
                .equatable()
                .accessibilityIdentifier("chat-trailing-stopped-line")
        case .offlineReconnecting(
            let hostStatus,
            let hostName,
            let lastUpdatedAt,
            let isSyncingLatest,
            let isDelayedRead
        ):
            ChatOfflineReconnectingLiveLine(
                hostStatus: hostStatus,
                hostDisplayName: hostName,
                lastUpdatedAt: lastUpdatedAt,
                isSyncingLatest: isSyncingLatest,
                isDelayedRead: isDelayedRead,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang,
                onRetry: retryWaitInPill,
                onSignIn: { isShowingEndLineSignIn = true }
            )
        case .queuedInlineSection(let slots, let editingItemId, let captionState, let topSpacing):
            QueuedInlineBubblesView(
                slots: slots,
                editingItemId: editingItemId,
                captionState: captionState,
                lang: lang,
                onEdit: { item in
                    store.beginEditingQueuedMessage(id: item.id)
                    draftState.setDraft(store.composerDraft)
                },
                onUnsend: { item in
                    store.unsendQueuedMessage(id: item.id)
                    draftState.setDraft(store.composerDraft)
                },
                onSendNow: {
                    store.sendAllQueuedMessagesNow()
                },
                onReedit: { unsent in
                    store.reeditUnsentQueuedMessage(id: unsent.id)
                    draftState.setDraft(store.composerDraft)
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
                  case .evidenceGroupHeader(_, _, let hasActiveStep, let metadata, let currentStep, _, let isTrailingItem) = lastRow else {
                return false
            }
            guard isTrailingItem && store.isCascadeStreamingForDisplay else { return false }
            let hasFocus = !(metadata.latestFocus?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            let hasPlan = !(metadata.stepPlan?.steps.isEmpty ?? true)
            return currentStep != nil || hasFocus || hasActiveStep || hasPlan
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
                return PocketIonWords.nowWorking(lang)
            case .thinking:
                return PocketIonWords.nowThinking(lang)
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
                return PocketIonWords.nowWorking(lang)
            case .subagentsRunning:
                return lang.t("Subagents running…", "子 Agent 运行中…")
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

    public var body: some View {
        applyChatAlertModifiers(
            applyChatToolbar(
                applyChatSheetModifiers(
                    applyChatLifecycleModifiers(chatContentColumn)
                )
            )
        )
        .pageNow(pageNow)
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
            isNewConversation: unsentPage != nil,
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
        let isOpenFillActive = !isStaticESDDFixtureView
            && !store.isVerificationMode
            && (openScreenFillCascadeId != store.activeCascadeId || !openScreenFillState.isSettled)
        let tailWindow = ChatTailWindowPolicy.resolve(
            itemIds: allItemIds,
            anchoredTopItemId: isSameWindowCascade ? anchoredTopItemId : nil,
            anchoredHiddenPrefixCount: isSameWindowCascade ? anchoredHiddenPrefixCount : 0,
            previousTotalCount: isSameWindowCascade ? lastTotalDisplayItemCount : 0,
            pageSize: ChatTailWindowPolicy.defaultPageSize,
            disableWindowing: store.isVerificationMode && !store.isLiveBackendConnected,
            revealPrependedPrefix: (!store.isAutoScrollPinnedToBottom || isOpenFillActive) && scrollBookkeeping.isAwaitingTopReveal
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
        let activePendingWaitingStep = store.pendingWaitingStep
        let isTurnWaitingForApproval = !isTurnStopped && activePendingWaitingStep != nil
        let bottomDockedApproval: (step: CascadeStep, req: RequestedInteraction)? = {
            guard !isStaticESDDFixtureView,
                  activePendingDraft == nil,
                  !isTurnStopped else { return nil }
            let candidate = store.pendingWaitingSteps(for: store.activeCascadeId)
                .last { !$0.isSubagentWaitingStep && !$0.asksOnlyForReview }
            guard let waitingStep = candidate,
                  let waitingReq = waitingStep.effectiveRequestedInteraction,
                  waitingReq.kind != .askQuestion,
                  waitingReq.kind != .elicitation else { return nil }
            return (waitingStep, waitingReq)
        }()
        let isCurrentTargetHostOnline = store.isDeviceNetworkReachable
            && (isActiveSessionHostOnline
                || (isActiveSessionCloud && store.activeHost.channel == .cloudRelay && !store.needsGoogleSignIn))
            && (isActiveSessionCloud || store.isLiveBackendConnected)
        let isHeaderOffline = chatOfflinePresentation.isOfflineShown
        let hasReadableBodyInDisplayItems = allDisplayItems.contains(where: {
            CascadeTimelineCompleteness.displayItemHasReadableBody($0)
        })
        let showExplicitLoadEarlierPill = !isOpenFillActive
            && StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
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
        let effectiveTopInset = max(PocketIonSpec.Bar.height, topFloatingChromeHeight)
        let isAskDocked = !isStaticESDDFixtureView && activePendingDraft == nil && isTurnWaitingForApproval
        let isMiddleInFront = !isStaticESDDFixtureView && (allDisplayItems.isEmpty || areMessageBarsShowing)

        return ZStack(alignment: .top) {
            // Avoid wrapping the chat scroll view + docked composer in a `GeometryReader`
            // with an explicit fixed frame so SwiftUI's native keyboard safe-area layout
            // tracks `.scrollDismissesKeyboard(.interactively)` smoothly frame-by-frame.
            ZStack(alignment: .bottom) {
                AntigravityDuoFoldedOverlayContainer {
                    ScrollViewReader { scrollProxy in
                ZStack(alignment: .top) {
                    if isMiddleInFront {
                        // Around the scroll view alone: the composer below keeps following the keyboard by itself.
                        GeometryReader { room in
                            ScrollView {
                                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                    middleWithoutMessages(
                                        isWaiting: allDisplayItems.isEmpty && isShowingHistoryLoadPill &&
                                            !isHeaderOffline && store.stepLoadErrorText == nil,
                                        middleHeight: room.size.height - effectiveTopInset - TopBarPolicy.contentTop() - PocketIonSpacing.s8
                                    )
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, PocketIonSpacing.pageMargin)
                                .padding(.top, effectiveTopInset + TopBarPolicy.contentTop())
                                .padding(.bottom, PocketIonSpacing.s8)
                                .antigravityReadableContentWidth()
                                .background(
                                    ChatScrollViewPullToRefreshBridge(
                                        isEnabled: pullToRefreshPolicy.isRefreshControlEnabled,
                                        contentTop: effectiveTopInset
                                    ) {
                                        await performPullToRefresh(hiddenPrefixCount: hiddenPrefixCount)
                                    }
                                )
                            }
                            .scrollBounceBehavior(.always, axes: .vertical)
                            .scrollDismissesKeyboard(.interactively)
                        }
                        .transition(newPageLeaves)
                        .zIndex(1)
                    }
                    // Under the bars too, so that the messages are in their place when the bars go.
                    if isStaticESDDFixtureView || !allDisplayItems.isEmpty {
                        Group {
                            #if canImport(UIKit)
                            if !isStaticESDDFixtureView {
                                let bufferedCachedSteps = store.bufferedCachedStepsAboveLoaded(for: store.activeCascadeId)
                                let resolvedTopPaginationState = resolvedHistoryTopPaginationState(
                                    allDisplayItemCount: allDisplayItems.count,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    bufferedCachedSteps: bufferedCachedSteps
                                )
                                let preBuildKey = computeTimelinePreBuildKey(
                                    allDisplayItemsCount: allDisplayItems.count,
                                    renderedItemsFirstId: renderedItems.first?.id,
                                    renderedItemsLastId: renderedItems.last?.id,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    bufferedCachedSteps: bufferedCachedSteps,
                                    effectiveHiddenSuffixCount: effectiveHiddenSuffixCount,
                                    showExplicitLoadEarlierPill: showExplicitLoadEarlierPill,
                                    resolvedTopPaginationState: resolvedTopPaginationState,
                                    isCurrentTargetHostOnline: isCurrentTargetHostOnline,
                                    isHeaderOffline: isHeaderOffline,
                                    activePendingWaitingKey: activePendingWaitingStep?.waitingInteractionKey,
                                    bottomDockedApprovalKey: bottomDockedApproval?.step.waitingInteractionKey,
                                    isTurnWaitingForApproval: isTurnWaitingForApproval
                                )
                                let resolvedTimeline: ChatScrollBookkeeping.CachedTimelineBuild = {
                                    if let cached = scrollBookkeeping.cachedTimelineBuild,
                                       cached.preKey == preBuildKey,
                                       cached.cascadeId == store.activeCascadeId {
                                        return cached
                                    }
                                    let trailingDisplayItemId = CascadeDisplayItem.effectiveTrailingWorkItemId(in: allDisplayItems)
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
                                    let pendingSteerBadgeStepIds = CascadeStep.pendingSteerBadgeStepIds(
                                        in: store.activeSteps,
                                        isSessionStreaming: store.isCascadeStreamingForDisplay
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
                                        pendingSteerBadgeStepIds: pendingSteerBadgeStepIds,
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
                                        pendingSteerBadgeCount: pendingSteerBadgeStepIds.count,
                                        inlineSubagentWaitingsCount: builtTimeline.inlineSubagentWaitingsCount
                                    )
                                    let fresh = ChatScrollBookkeeping.CachedTimelineBuild(
                                        preKey: preBuildKey,
                                        cascadeId: store.activeCascadeId,
                                        entries: builtTimeline.entries,
                                        assistantReplyContextsByStepId: builtTimeline.assistantReplyContextsByStepId,
                                        renderFingerprint: timelineRenderFingerprint
                                    )
                                    scrollBookkeeping.cachedTimelineBuild = fresh
                                    return fresh
                                }()
                                liveTimelineCollectionView(
                                    timelineEntries: resolvedTimeline.entries,
                                    assistantReplyContextsByStepId: resolvedTimeline.assistantReplyContextsByStepId,
                                    timelineRenderFingerprint: resolvedTimeline.renderFingerprint,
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
                                    VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                        staticRateLimiterShowcaseBody
                                        // The anchor is the bottom clearance itself, so scrolling to it reaches
                                        // the true end and hides the scroll arrow (else it covers Deny / Allow).
                                        Color.clear
                                            .frame(height: AntigravityScrollOcclusionMetrics.roomBelowContent)
                                            .id("chat-bottom-anchor")
                                    }
                                    .padding(.horizontal, PocketIonSpacing.pageMargin)
                                    .padding(.top, effectiveTopInset + TopBarPolicy.contentTop())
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
                                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                    staticRateLimiterShowcaseBody
                                    Color.clear
                                        .frame(height: 1)
                                        .id("chat-bottom-anchor")
                                }
                                .padding(.horizontal, PocketIonSpacing.pageMargin)
                                .padding(.vertical, PocketIonSpacing.s8)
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
                            #if canImport(UIKit)
                            if ChatTimelineTransitionMode.shouldDelegateTailFollowToUIKitController(
                                hasUIKitTimelineController: scrollBookkeeping.timelineController != nil,
                                isStaticFixture: isStaticESDDFixtureView,
                                didBackfillHistoryPrepend: didBackfillHistoryPrepend,
                                hasSettledInitialScroll: hasSettledInitialScroll
                            ) {
                                // `ChatTimelineViewController.update(...)` is the single scroll owner for
                                // live UIKit timelines: skipping the legacy SwiftUI settle snap prevents
                                // cancelling `.tailAppend` spring glides, fighting turn-end fold anchors,
                                // and duplicating `layoutIfNeeded()` + timer Tasks on every streaming chunk.
                                return
                            }
                            #endif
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
                        .opacity(isMiddleInFront ? 0 : 1)
                        .allowsHitTesting(!isMiddleInFront)
                        .accessibilityHidden(isMiddleInFront)
                    }

                }
                // A card that opens grows upward and stops under the bar.
                .frame(minHeight: isAskDocked ? effectiveTopInset : nil)
                .antigravityDismissKeyboardOnTap(
                    isEnabled: !draftState.isAutocompletePopupVisible
                )
                .modifier(
                    CascadeScrollToBottomOverlayHost(
                        overlayState: scrollOverlayState,
                        isBaseEligible: isStaticESDDFixtureView || hasSettledInitialScroll,
                        hasItems: isStaticESDDFixtureView || !isMiddleInFront,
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
                .environment(\.antigravityOpenMermaidFullScreen) { presentation in
                    mermaidFullScreenPresentation = presentation
                }
                .environment(\.antigravityOpenTableFullScreen) { presentation in
                    tableFullScreenPresentation = presentation
                }
                .environment(\.antigravityOpenEmbedFullScreen) { presentation in
                    embedFullScreenPresentation = presentation
                }
                .environment(\.antigravityIsScrollingActive) { [weak store = store] in
                    store?.isUiBusyForPreload == true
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
                                "Creating a worktree for the forked conversation…",
                                "正在为分叉对话创建 Worktree…"
                            )
                        case .newWorkspace:
                            return lang.t(
                                "Creating a project for the forked conversation…",
                                "正在为分叉对话创建项目…"
                            )
                        default:
                            return lang.t(
                                "Creating the forked conversation…",
                                "正在创建分叉对话…"
                            )
                        }
                    }()
                    HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                        PocketIonRingSpinner(size: PocketIonSpec.Ring.inline)
                        Text(progressText)
                            .pocketIonFont(.footnoteSemibold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        Spacer(minLength: PocketIonSpacing.s4)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                    .padding(.horizontal, PocketIonSpacing.pageMargin)
                    .padding(.bottom, PocketIonSpacing.s8)
                    .accessibilityIdentifier("chat-fork-progress-banner")
                }

                // What the agent asks comes first. The banner is back after the answer.
                if !isStaticESDDFixtureView, !isAskDocked {
                    ChatDesktopCompatBannerSection(
                        store: store,
                        lang: lang
                    )
                }

                if let forkWarning = store.forkWarningBannerText, !forkWarning.isEmpty {
                    HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(forkWarning)
                            .pocketIonFont(.footnoteSemibold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: PocketIonSpacing.s4)
                        PocketIonBannerCloseButton(language: lang, identifier: "chat-fork-warning-dismiss") {
                            store.dismissForkWarning()
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                            .stroke(AntigravityTheme.statusWaiting.opacity(0.4), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                    .padding(.horizontal, PocketIonSpacing.pageMargin)
                    .padding(.bottom, PocketIonSpacing.s8)
                    .accessibilityIdentifier("chat-fork-warning-banner")
                }

                let inlineErrorText: String? = isRetryingLoad
                    ? (retriedLoad?.text ?? store.stepLoadErrorText)
                    : store.stepLoadErrorText
                let hasInlineDockedApprovalFailure = !isStaticESDDFixtureView
                    && store.pendingWaitingStep.flatMap { store.approvalFailureMessage(for: $0) } != nil
                let shouldHideDuplicateApprovalBanner = hasInlineDockedApprovalFailure
                    && (inlineErrorText?.hasPrefix("Approval failed:") == true)
                // The line at the end of the conversation says that the computer is away, and what waits to be sent.
                let saysOnlyWhatTheOfflineLineSays = isHeaderOffline && unsentPage == nil && store.activeFailedSend == nil
                    && PocketIonStoredErrorWords.saysOnlyThatTheComputerIsAway(inlineErrorText)
                if !allDisplayItems.isEmpty, !hasInlineFailedBubble, !shouldHideDuplicateApprovalBanner,
                   !saysOnlyWhatTheOfflineLineSays, let errText = inlineErrorText {
                    let missingSkill = MissingSkill.name(in: store.activeFailedSend?.errorMessage)
                    let isRetryingInlineLoad = isRetryingLoad && missingSkill == nil && store.activeFailedSend == nil
                    HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 7, height: 7)
                        Text(
                            missingSkill.map { PocketIonWords.couldntFind($0, lang) }
                                ?? PocketIonStoredErrorWords.line(
                                    errText,
                                    computer: activeHostDisplayName,
                                    lang,
                                    isCloudRelay: store.isOverRelay
                                )
                        )
                            .pocketIonFont(.footnoteSemibold)
                            .foregroundStyle(AntigravityTheme.statusError)
                            .lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: PocketIonSpacing.s4)
                        HStack(spacing: PocketIonSpacing.s4) {
                            PocketIonCapsuleButton(
                                missingSkill == nil ? PocketIonWords.retry(lang) : PocketIonWords.edit(lang),
                                role: .quiet,
                                size: .compact,
                                horizontalPadding: PocketIonSpacing.s8,
                                isLoading: isRetryingInlineLoad,
                                workingLabel: PocketIonWords.retrying(lang),
                                accessibilityIdentifier: missingSkill == nil ? "chat-inline-error-retry" : "chat-inline-error-edit"
                            ) {
                                if missingSkill != nil {
                                    editFailedSend(for: store.activeCascadeId)
                                } else if store.activeFailedSend != nil {
                                    store.retryLastFailedSend()
                                } else {
                                    // Keep the banner mounted in place while retrying so the VStack
                                    // never collapses and bounces the timeline UIScrollView.
                                    let cascadeId = store.activeCascadeId
                                    retriedLoad = (cascadeId, store.stepLoadFailure, errText)
                                    Task {
                                        await store.refreshStepsForCascade(cascadeId)
                                        if retriedLoad?.cascadeId == cascadeId { retriedLoad = nil }
                                    }
                                }
                            }

                            PocketIonBannerCloseButton(language: lang, identifier: "chat-inline-error-dismiss") {
                                if retriedLoad?.cascadeId == store.activeCascadeId {
                                    retriedLoad = nil
                                }
                                if store.activeFailedSend != nil {
                                    store.dismissFailedSend()
                                } else {
                                    store.stepLoadErrorText = nil
                                }
                            }
                        }
                        .fixedSize()
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                            .stroke(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("chat-step-load-error-banner")
                    .padding(.horizontal, PocketIonSpacing.pageMargin)
                    .padding(.top, PocketIonSpacing.s4)
                    .padding(.bottom, PocketIonSpacing.s8)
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
                            Group {
                            if let approval = bottomDockedApproval {
                                StepInlineApprovalCardView(
                                    store: store,
                                    step: approval.step,
                                    requested: approval.req,
                                    presentationStyle: .docked,
                                    pendingAskIndex: 1,
                                    pendingAskTotal: pendingAskTotal
                                )
                                .padding(.horizontal, PocketIonSpacing.pageMargin)
                                .padding(.top, PocketIonSpacing.s4)
                                .antigravityReadableContentWidth()
                                .layoutPriority(1)
                                .transition(.move(edge: .bottom).combined(with: .opacity))
                            } else if let questionStep = bottomDockedQuestionStep {
                                V3DockedQuestionPanelView(
                                    store: store,
                                    stepIndex: questionStep.stepIndex,
                                    queueCountLabel: pendingAskQueueCountLabel
                                )
                                .padding(.horizontal, PocketIonSpacing.pageMargin)
                                .padding(.top, PocketIonSpacing.s4)
                                .antigravityReadableContentWidth()
                                .layoutPriority(1)
                                .transition(.move(edge: .bottom).combined(with: .opacity))
                            }
                            }
                            // The suggestions stand in its place: nothing looks out from under them.
                            .opacity(draftState.isAutocompletePopupVisible ? 0 : 1)
                            .allowsHitTesting(!draftState.isAutocompletePopupVisible)
                            .accessibilityHidden(draftState.isAutocompletePopupVisible)

                            // Docked Bottom Composer (isolated in child view so typing never invalidates the message list)
                            CascadeComposerDockSection(
                                store: store,
                                draftState: draftState,
                                isActiveSessionCloud: isActiveSessionCloud,
                                isHostOffline: isHeaderOffline,
                                isSendBlocked: isUnsentPageSendBlocked,
                                isWaitingForApproval: bottomDockedApproval != nil,
                                isWaitingForQuestion: bottomDockedQuestionStep != nil,
                                persistsDraftToStore: !isStaticESDDFixtureView
                            ) {
                                if let draft = unsentPage {
                                    CascadeDraftTargetSelectorBarView(
                                        store: store,
                                        draft: draft,
                                        activeProjectWorkspaceName: activeProjectWorkspace?.name,
                                        hostName: activeHostDisplayName,
                                        hostStatus: unsentPageHostStatus
                                    )
                                    .padding(.horizontal, PocketIonSpacing.pageMargin)
                                    .padding(.vertical, PocketIonSpec.NewPage.pills)
                                }
                            }
                            .antigravityReadableContentWidth()
                            // First, so a long command scrolls in its card before the text you write is squeezed.
                            .layoutPriority(2)
                        }
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                            guard let toastGround, abs(toastGround.chat - newHeight) > 1 else { return }
                            toastGround.chat = newHeight
                        }
                        // The conversation gives way: with the same say in it, a card or large text gets half the page at
                        // most and is cut.
                        .layoutPriority(1)
                    }

                    CascadeAutocompleteOverlay(
                        store: store,
                        draftState: draftState,
                        isActiveSessionCloud: isActiveSessionCloud,
                        isNewConversation: unsentPage != nil,
                        workspaceUri: activeChatMentionWorkspaceUri,
                        instanceUuidOverride: activeChatMentionInstanceUuidOverride,
                        hostDisplayName: activeHostDisplayName,
                        topChromeHeight: topFloatingChromeHeight,
                        lang: lang
                    )
                    .antigravityReadableContentWidth()
            }
            // Never higher than the page: what has no room goes up under the bar, and the composer stays in reach.
            .frame(minHeight: 0, maxHeight: .infinity, alignment: .bottom)
            .frame(maxWidth: .infinity)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                guard newHeight > 1 else { return }
                draftState.latestChatBodyHeight = newHeight
                if draftState.isAutocompletePopupVisible,
                   abs(draftState.chatBodyHeight - newHeight) > 1 {
                    draftState.chatBodyHeight = newHeight
                }
            }

            // The page's bar lies over the timeline (no floating status strip or pill over messages).
            conversationBar
                .antigravityDismissKeyboardOnTap()
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                    if newHeight > 1, abs(topFloatingChromeHeight - newHeight) > 1 {
                        topFloatingChromeHeight = newHeight
                    }
                }
        }
        // Also behind the keyboard: its top corners are round and show what is under them.
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    private func applyChatLifecycleModifiers<Content: View>(_ content: Content) -> some View {
        content
            .task(id: activeReadTimeout) {
                delayedReadSince = nil
                guard let since = activeReadTimeout else { return }
                do {
                    try await Task.sleep(for: .seconds(max(0, PocketIonSpec.Wait.wayOut + since.timeIntervalSinceNow)))
                    try Task.checkCancellation()
                    delayedReadSince = since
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
                    if !wasConnected { askAgainForEarlierMessages() }
                }
            }
            .onChange(of: store.isDeviceNetworkReachable) { wasReachable, nowReachable in
                if !wasReachable && nowReachable { askAgainForEarlierMessages() }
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
                    askAgainForEarlierMessages()
                }
            }
            .onChange(of: store.activeCascadeId) { _, newCid in
                isHostInfoPopoverPresented = false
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
            .task(id: store.namedAutomationsLook) {
                await store.readAutomationsNamedInReplies()
            }
            .task(id: "\(store.activeCascadeId)|\(store.activeSteps.isEmpty)") {
                await prewarmInlineWebPreviews()
            }
            .onDisappear {
                handleChatDisappear()
            }
    }

    /// The network or the computer is back: clear any offline failure so waiting open-fill resumes after latest sync,
    /// and if the reader is already scrolled to the top, ask again for earlier messages.
    private func askAgainForEarlierMessages() {
        guard !store.activeCascadeId.isEmpty, hasUnloadedServerHistoryPrefix,
              store.canAskForEarlierMessages(of: store.activeCascadeId) else { return }
        if !openScreenFillState.isSettled {
            store.clearHistoryPagingFailureBoundary(for: store.activeCascadeId)
            return
        }
        guard !store.isAutoScrollPinnedToBottom else { return }
        let phase = store.activeHistoryPaginationTopState.phase
        guard phase == .retryableError || phase == .offlineCachedOnly else { return }
        store.clearHistoryPagingFailureBoundary(for: store.activeCascadeId)
        dispatchExplicitEarlierHistoryReveal(cascadeId: store.activeCascadeId)
    }

    /// The store gets what was typed a moment later than this page, so it gets it now.
    private func editFailedSend(for cascadeId: String) {
        if store.composerDraft != draftState.draft { store.composerDraft = draftState.draft }
        store.editFailedSend(for: cascadeId)
        draftState.setDraft(store.composerDraft)
    }

    @MainActor
    private func handleActiveCascadeTask() async {
        if !isStaticESDDFixtureView && draftState.draft != store.composerDraft {
            draftState.setDraft(store.composerDraft)
            draftState.hasTouched = false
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
            openScreenFillCascadeId = store.activeCascadeId
        } else {
            isTurnStopped = false
            isHostInfoPopoverPresented = false
            draftState.isMentionPopupDismissed = false
            revertQuestion = nil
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
                measuredScrollability = nil
                openScreenFillState = ChatOpenScreenFillState()
                openScreenFillCascadeId = store.activeCascadeId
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
        if unsentPage != nil,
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
        TurnDiffReviewViewController.warmUpListTypes()
        MarkdownDocumentCollectionViewController.warmUpListTypes()
        await ChatMarkdownPrewarmer.prewarmIfNeeded(
            for: store.activeSteps,
            textSize: dynamicTypeSize
        ) { store.isUiBusyForPreload }
        guard !Task.isCancelled, !store.isVerificationMode else { return }
        await InlineWebPreviewPrewarmer.prewarmIfNeeded(for: store.activeSteps) { store.isUiBusyForPreload }
        #endif
    }

    private func handleChatDisappear() {
        revertQuestion = nil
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
        messageBarsCascadeId = nil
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

    private struct RevertQuestion {
        let step: CascadeStep
        let preview: RevertPreviewResult
    }

    private func askToRevert(_ step: CascadeStep) {
        let conversationId = store.activeCascadeId
        Task {
            let preview = await store.quickRevertPreview(forUserStepIndex: step.stepIndex)
            guard store.activeCascadeId == conversationId else { return }
            revertQuestion = RevertQuestion(step: step, preview: preview)
        }
    }

    private func revert(to step: CascadeStep, keepingFiles: Bool) {
        store.revertUserMessage(step, conversationOnly: keepingFiles, longTextLimit: LongTextDeviceThreshold.lineLimit)
    }

    private func applyChatSheetModifiers<Content: View>(_ content: Content) -> some View {
        content
            .pocketIonAlert(
                $revertQuestion,
                language: lang,
                words: { .revertConversation(lang, files: $0.preview.changedFileNames) },
                alternative: { asked in
                    guard asked.preview.canKeepFiles else { return nil }
                    return PocketIonAlertAlternative(title: AlertWords.revertConversationOnly(lang)) {
                        revert(to: asked.step, keepingFiles: true)
                    }
                },
                onConfirm: { revert(to: $0.step, keepingFiles: false) }
            )
            .background {
                // Dedicated sibling anchors for hoisted artifact & full-screen image preview modals
                // (eliminates per-cell `.sheet` / `.fullScreenCover` hosts inside `LazyVStack`, CLI-IOS-008).
                Color.clear
                    .frame(width: 0, height: 0)
                    .remoteArtifactCover(uri: $inspectedArtifactURI, store: store)
                Color.clear
                    .frame(width: 0, height: 0)
                    .googleSignInSheet(isPresented: $isShowingEndLineSignIn, store: store, onSignedIn: triggerRetryOrReconnect)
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
                Color.clear
                    .frame(width: 0, height: 0)
                    .fullScreenCover(item: $messageTextSelectionPresentation) { presentation in
                        MessageTextSelectionView(
                            text: presentation.text,
                            onClose: { messageTextSelectionPresentation = nil },
                            onQuote: presentation.allowsQuote ? { passage in
                                store.quoteReplyToComposer(passage)
                            } : nil
                        )
                        .environment(\.appLanguage, lang)
                        .environment(\.pocketIonToastStore, store)
                    }
                    .pocketIonCoverFadesUnderReduceMotion(value: messageTextSelectionPresentation?.id)
                Color.clear
                    .frame(width: 0, height: 0)
                    .fullScreenCover(item: $mermaidFullScreenPresentation) { presentation in
                        MermaidFullScreenModalView(
                            source: presentation.source,
                            metadata: MermaidDocumentBuilder.inspect(presentation.source),
                            cachedDiagram: RenderedMermaidSVGCache.entry(
                                for: presentation.source,
                                isDarkMode: colorScheme == .dark
                            ),
                            showsSource: presentation.showsSource
                        )
                        .pocketIonZoomTransitionDestination(from: presentation.zoomSource)
                    }
                    .pocketIonCoverFadesUnderReduceMotion(value: mermaidFullScreenPresentation?.id)
                Color.clear
                    .frame(width: 0, height: 0)
                    .fullScreenCover(item: $tableFullScreenPresentation) { presentation in
                        MarkdownTableFullScreenView(written: presentation.written, shown: presentation.shown, title: presentation.title)
                            .pocketIonZoomTransitionDestination(from: presentation.zoomSource)
                    }
                    .pocketIonCoverFadesUnderReduceMotion(value: tableFullScreenPresentation?.id)
                Color.clear
                    .frame(width: 0, height: 0)
                    .fullScreenCover(item: $embedFullScreenPresentation) { presentation in
                        let modal = EmbedFullScreenModalView(
                            title: presentation.title,
                            src: presentation.src,
                            resolved: presentation.resolved,
                            store: store
                        )
                        if let zoomSource = presentation.zoomSource {
                            modal.pocketIonZoomTransitionDestination(from: zoomSource)
                        } else {
                            modal
                        }
                    }
                    .pocketIonCoverFadesUnderReduceMotion(value: embedFullScreenPresentation?.id)
                Color.clear
                    .frame(width: 0, height: 0)
                    .sheet(item: $toolDetails) { step in
                        ToolDetailsSheetView(
                            store: store,
                            opened: step,
                            onClose: { toolDetails = nil }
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
                Color.clear
                    .frame(width: 0, height: 0)
                    .sheet(item: $messageTextSelectionPresentation) { presentation in
                        MessageTextSelectionView(
                            text: presentation.text,
                            onClose: { messageTextSelectionPresentation = nil },
                            onQuote: presentation.allowsQuote ? { passage in
                                store.quoteReplyToComposer(passage)
                            } : nil
                        )
                        .environment(\.appLanguage, lang)
                        .environment(\.pocketIonToastStore, store)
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
                                    Label(PocketIonWords.moreOptions(lang), systemImage: "ellipsis")
                                }
                            }
                        }
                        #else
                        ToolbarItem(placement: .primaryAction) {
                            Menu {
                                chatOverflowMenuActions
                            } label: {
                                Label(PocketIonWords.moreOptions(lang), systemImage: "ellipsis")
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
            .alert(PocketIonWords.renameConversation(lang), isPresented: $isRenameAlertPresented) {
                TextField(PocketIonWords.conversationName(lang), text: $renameDraftTitle)
                Button(PocketIonWords.cancel(lang), role: .cancel) {}
                Button(lang.t("Save", "保存")) {
                    let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty && !store.activeCascadeId.isEmpty {
                        store.renameCascade(store.activeCascadeId, newTitle: trimmed)
                    }
                }
                .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .pocketIonAlert(.deleteConversation(lang), isPresented: $isDeleteAlertPresented, language: lang) {
                guard !store.activeCascadeId.isEmpty else { return }
                store.deleteCascade(store.activeCascadeId)
                store.activeRoute = .tabRoot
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
            .pocketIonFont(.subhead)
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

    private var isRetryingLoad: Bool { retriedLoad?.cascadeId == store.activeCascadeId }

    /// No message came and none is stored. The card stays while it is tried again, with a ring in its button.
    private var loadFailedCard: some View {
        let failure = isRetryingLoad ? retriedLoad?.failure : store.stepLoadFailure
        let text = isRetryingLoad ? retriedLoad?.text : store.stepLoadErrorText
        return LoadFailedCard(
            store: store,
            content: failure?.isRefusal == true ? .refused : .failed,
            computer: store.openConversationComputerName(lang),
            what: lang.t("load the conversation", "加载对话"),
            failure: failure,
            failedLine: failure == nil ? text : nil,
            isWorking: isRetryingLoad,
            retryIdentifier: "btn-chat-load-retry"
        ) {
            let cascadeId = store.activeCascadeId
            retriedLoad = (cascadeId, failure, text)
            Task {
                await store.refreshStepsForCascade(cascadeId)
                if retriedLoad?.cascadeId == cascadeId { retriedLoad = nil }
            }
        }
        .padding(.top, PocketIonSpacing.s12)
        .accessibilityIdentifier("chat-load-failed")
    }

    /// No message is stored and the computer or this phone is offline. Where some are stored a quiet line says it.
    private func offlineCard(isNoInternet: Bool) -> some View {
        let isWorking = reconnectingCascadeId == store.activeCascadeId
        let failure = store.failureWithoutClient
        return Group {
            if isNoInternet {
                PocketIonStateCard(
                    systemImage: "wifi.slash",
                    slot: .neutral,
                    title: PocketIonWords.noInternet(lang),
                    actionTitle: PocketIonWords.retry(lang),
                    isWorking: isWorking,
                    actionIdentifier: "btn-chat-load-retry",
                    onAction: retryOfflineConversation
                )
            } else {
                LoadFailedCard(
                    store: store,
                    content: failure?.isGoogleSignIn == true ? .failed : .offline,
                    computer: store.openConversationComputerName(lang),
                    what: lang.t("load the conversation", "加载对话"),
                    failure: failure,
                    isWorking: isWorking,
                    retryIdentifier: "btn-chat-load-retry",
                    onRetry: retryOfflineConversation
                )
            }
        }
        .padding(.top, PocketIonSpacing.s12)
        .accessibilityIdentifier("chat-offline-card")
    }

    private var areMessageBarsShowing: Bool {
        messageBarsCascadeId != nil && messageBarsCascadeId == store.activeCascadeId
    }

    private func messageBarsShowing(of cascadeId: String) -> Binding<Bool> {
        Binding {
            messageBarsCascadeId == cascadeId
        } set: { isShowing in
            if isShowing {
                messageBarsCascadeId = cascadeId
            } else if messageBarsCascadeId == cascadeId {
                messageBarsCascadeId = nil
            }
        }
    }

    private func retryOfflineConversation() {
        let cascadeId = store.activeCascadeId
        reconnectingCascadeId = cascadeId
        Task {
            await reconnectConversation()
            let canFetchStepsNow = isActiveSessionHostOnline
                || (isActiveSessionCloud && store.activeHost.channel == .cloudRelay && !store.isCloudReauthRequired)
            if store.activeCascadeId == cascadeId, store.isDeviceNetworkReachable, canFetchStepsNow {
                await store.refreshStepsForCascade(cascadeId)
            }
            if reconnectingCascadeId == cascadeId { reconnectingCascadeId = nil }
        }
    }

    /// What fills a conversation that shows no messages: its draft, why they are missing, or that there are none.
    /// `middleHeight` is the room between the bar and the composer. What is taller scrolls.
    @ViewBuilder
    private func middleWithoutMessages(isWaiting: Bool, middleHeight: CGFloat) -> some View {
        let isNoInternet = chatOfflinePresentation.isNoInternet
        if let draft = unsentPage {
            let status = unsentPageHostStatus
            NewConversationPage(
                middle: .of(
                    draft,
                    isComputerOffline: status.state == .offline,
                    hasInternet: status.reason != .noNetwork,
                    computerName: activeHostDisplayName,
                    computers: store.pairedLocalHosts.count
                ),
                lang: lang,
                isChecking: isCheckingDraftComputer || store.isRefreshingRelayHosts,
                onRetry: triggerRetryOrReconnect
            )
            .frame(minHeight: max(0, middleHeight))
            .accessibilityIdentifier(activePendingDraft == nil ? "chat-empty-ready-card" : "chat-pending-draft-card")
        } else if reconnectingCascadeId == store.activeCascadeId && !areMessageBarsShowing {
            offlineCard(isNoInternet: isNoInternet)
        } else if (isWaiting && !isRetryingLoad) || areMessageBarsShowing {
            PocketIonLoadingContent(
                isLoading: isWaiting && !isRetryingLoad,
                says: isActivelyConnectingForChat
                    ? PocketIonComputerWords.connectingTo(store.openConversationComputerName(lang), lang)
                    : PocketIonWords.syncing(lang),
                wayOut: (PocketIonWords.retry(lang), {
                    store.askAgainNow()
                    triggerRetryOrReconnect()
                }),
                isShowing: messageBarsShowing(of: store.activeCascadeId)
            ) {
                MessagesLoadingBars()
            } content: {
                EmptyView()
            }
            .padding(.top, PocketIonSpacing.s12)
            .id(store.activeCascadeId)
        } else if let failed = store.activeFailedSend {
            let missingSkill = MissingSkill.name(in: failed.errorMessage)
            let reason = missingSkill.map { PocketIonWords.couldntFind($0, lang) }
                ?? PocketIonStoredErrorWords.why(
                    failed.errorMessage,
                    computer: activeHostDisplayName,
                    lang,
                    isCloudRelay: store.isOverRelay
                )
            let retrySuffix = failed.attemptCount > 0
                ? lang.t(" (retried \(failed.attemptCount)×)", "（已重试 \(failed.attemptCount) 次）")
                : ""
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack(spacing: PocketIonSpacing.s8) {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 20, height: 20)
                        Image(systemName: "exclamationmark")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                            .foregroundStyle(.white)
                    }
                    Text(PocketIonWords.couldntSend(lang) + retrySuffix)
                        .pocketIonFont(.subheadSemibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                if !failed.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(failed.message)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(4)
                        .padding(PocketIonSpacing.s12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                }
                if let reason {
                    Text(reason)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.statusError)
                }
                HStack(spacing: PocketIonSpacing.s8) {
                    PocketIonCapsuleButton(
                        missingSkill == nil ? PocketIonWords.retry(lang) : PocketIonWords.edit(lang),
                        systemImage: missingSkill == nil ? "arrow.clockwise" : "pencil",
                        role: .secondary,
                        size: .compact,
                        accessibilityIdentifier: missingSkill == nil ? "btn-empty-failed-retry" : "btn-empty-failed-edit"
                    ) {
                        if missingSkill == nil {
                            store.retryLastFailedSend(for: failed.cascadeId)
                        } else {
                            editFailedSend(for: failed.cascadeId)
                        }
                    }

                    PocketIonCapsuleButton(
                        PocketIonWords.delete(lang),
                        role: .quietDestructive,
                        size: .compact,
                        accessibilityIdentifier: "btn-empty-failed-dismiss"
                    ) {
                        store.dismissFailedSend(for: failed.cascadeId)
                    }
                }
            }
            .padding(PocketIonSpacing.s16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                            .fill(AntigravityTheme.surfaceErrorCardTint)
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .stroke(AntigravityTheme.borderErrorCard, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            .padding(.top, PocketIonSpacing.s12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("chat-empty-failed-send-card")
        } else {
            let isOfflineShown = chatOfflinePresentation.isOfflineShown
            let isBrandNewEmpty = store.isBrandNewEmptyCascade(store.activeCascadeId)
            if isOfflineShown && !isBrandNewEmpty && store.activeSteps.isEmpty {
                offlineCard(isNoInternet: isNoInternet)
            } else if isOfflineShown {
                ChatOfflineReconnectingLiveLine(
                    hostStatus: activeHostShownStatus,
                    hostDisplayName: activeHostDisplayName,
                    lastUpdatedAt: resolvedOfflineLastUpdatedAt,
                    isSyncingLatest: false,
                    isDelayedRead: false,
                    shouldAnimateLive: shouldAnimateLive,
                    lang: lang,
                    onRetry: retryWaitInPill,
                    onSignIn: { isShowingEndLineSignIn = true }
                )
            } else if (store.hasPairedBackend || store.isLiveBackendConnected) && (store.stepLoadErrorText != nil || isRetryingLoad) {
                loadFailedCard
            } else if (store.hasPairedBackend || store.isLiveBackendConnected) && !isBrandNewEmpty {
                PocketIonStateCard(
                    systemImage: "bubble.left.fill",
                    title: store.activeSteps.isEmpty
                        ? lang.t("No conversation history loaded", "未加载到对话记录")
                        : PocketIonWords.nothingToShow(lang),
                    message: PocketIonComputerWords.fill(
                        lang.t("{name} has sent nothing to show yet.", "{name} 还没有发来可显示的内容。"),
                        store.openConversationComputerName(lang),
                        lang
                    ),
                    actionTitle: PocketIonWords.retry(lang),
                    actionIdentifier: "btn-chat-reload-empty",
                    onAction: triggerRetryOrReconnect
                )
                .padding(.top, PocketIonSpacing.s12)
                .accessibilityIdentifier("chat-empty-history-card")
            } else {
                NewConversationPage(middle: .conversation, lang: lang)
                    .frame(minHeight: max(0, middleHeight))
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
        isPullRefreshing = true
        defer { isPullRefreshing = false }
        await store.refreshConversationFromPull()
    }

    private func retryWaitInPill() {
        guard isActivelyConnectingForChat else { return triggerRetryOrReconnect() }
        Task { await store.reconnectNow(userInitiated: true) }
    }

    private func triggerRetryOrReconnect() {
        if unsentPage != nil {
            guard !isCheckingDraftComputer else { return }
            isCheckingDraftComputer = true
            Task {
                defer { isCheckingDraftComputer = false }
                if store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                } else {
                    await store.reconnectNow(userInitiated: true)
                }
            }
            return
        }
        if chatOfflinePresentation.isOfflineShown {
            Task { await reconnectConversation() }
        } else {
            store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
        }
    }

    private func reconnectConversation() async {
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

    // MARK: - Top Navigation Bar

    private var activeOriginInstanceId: String? {
        let id = activePendingDraft?.originInstanceUuid
            ?? store.activeSummary?.originInstanceUuid
            ?? activeProjectWorkspace?.originInstanceUuid
        return id?.isEmpty == false ? id : nil
    }

    private func resolvedActiveRemoteHost() -> RemoteHostInstance? {
        guard !isActiveSessionCloud else { return nil }
        if let originUuid = activeOriginInstanceId,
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

    /// The computer, the project's folder and the branch of this conversation, as they are right now.
    private func locationSheet(projectLabel: String, branchLabel: String) -> some View {
        let host = resolvedActiveRemoteHost()
        let name: String = {
            if isActiveSessionCloud { return PocketIonWords.cloud(lang) }
            let known = [
                host?.hostname,
                activePendingDraft?.originHostName,
                store.activeSummary?.originHostName,
                activeProjectWorkspace?.hostName,
            ]
            return known.lazy
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first { !$0.isEmpty } ?? PocketIonWords.thisComputer(lang)
        }()
        let path: String = {
            let known = [
                store.activeSummary?.workspaceUri,
                activeProjectWorkspace?.workspaceUri,
                activeProjectWorkspace?.pathDisplay,
            ]
            for raw in known {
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
        let scope: AgentsHostFilterScope = isActiveSessionCloud
            ? .antigravityCloud
            : .localHost(id: host?.instanceId ?? activeOriginInstanceId ?? "", name: name)

        return ChatLocationSheet(
            computer: name,
            place: store.conversationPlace(on: scope),
            project: projectLabel,
            path: path,
            branch: branchLabel,
            onReconnect: {
                isHostInfoPopoverPresented = false
                triggerRetryOrReconnect()
            },
            onClose: { isHostInfoPopoverPresented = false }
        )
    }

    private var conversationTitle: String {
        unsentPage?.barTitle(lang)
            ?? store.activeSummary.map { store.displayTitle(for: $0) }
            ?? (store.isVerificationMode ? "Add rate limiter to /transfers" : PocketIonWords.conversation(lang))
    }

    private var conversationBar: some View {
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

        return PocketIonPageBar(backdropFadeHeight: CascadeChatBar.fade) {
            VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                PocketIonPageBarName(navTitle, accessibilityIdentifier: "chat-nav-title")

                // Nothing under the name until it was sent: the pills above the composer say where it goes.
                if unsentPage == nil {
                    // Clean tappable subtitle (`repo · ⎇ branch ⌄`), opens Where it runs. The end says the computer's state.
                    Button {
                        isHostInfoPopoverPresented = true
                    } label: {
                        HStack(spacing: PocketIonSpacing.s4) {
                            Text(projectLabel)
                                .pocketIonPageBarDetailFont()
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.tail)

                            if !branchLabel.isEmpty {
                                Text("·")
                                    .pocketIonPageBarDetailFont()
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                                PocketIonGlyphView(.branchSmall, side: 11)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Text(branchLabel)
                                    .pocketIonPageBarDetailFont()
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                            }

                            PocketIonGlyphView(.chevronDownSmall, side: 11)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .background {
                            // Its highlight reaches out on all sides; the words stay still under the name.
                            Capsule()
                                .fill(isHostInfoPopoverPresented ? AntigravityTheme.attachmentChipFill : Color.clear)
                                .padding(.horizontal, -PocketIonSpacing.s8)
                                .padding(.vertical, -PocketIonSpacing.s2)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(
                        branchLabel.isEmpty
                            ? "\(projectLabel), \(activeHostAccessibilityName)"
                            : "\(projectLabel), \(branchLabel), \(activeHostAccessibilityName)"
                    )
                    .accessibilityIdentifier("btn-chat-header-host-info")
                    .sheet(isPresented: $isHostInfoPopoverPresented) {
                        locationSheet(projectLabel: projectLabel, branchLabel: branchLabel)
                    }
                }
            }
        } leading: {
            if let onOpenSidebar {
                AntigravityGlassIconButton(
                    systemImage: "sidebar.left",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                    accessibilityLabel: lang.t("Open conversations", "打开对话列表"),
                    accessibilityIdentifier: "btn-back-sessions"
                ) {
                    dismissChatKeyboard()
                    onOpenSidebar()
                }
            } else {
                AntigravityBackButton(
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    accessibilityLabel: PocketIonWords.back(lang),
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
        } trailing: {
            if activePendingDraft == nil || hasPersistedConversation {
                Menu {
                    chatOverflowMenuActions
                } label: {
                    PocketIonPageBarButtonFace(systemImage: "ellipsis")
                }
                .buttonStyle(.plain)
                .accessibilityLabel(PocketIonWords.moreOptions(lang))
                .accessibilityIdentifier(PocketIonAccessibilityID.ChatMenu.moreButton)
            }
        }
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
                showOverview: activePendingDraft == nil,
                notebookSyncSubtitle: NotebookLmService.shared.activeJob(for: cascadeId)?.menuProgressSubtitle(lang)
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
            store.presentedSheet = .conversationOverview
        case .syncToNotebookLM:
            store.presentedSheet = .syncToNotebookLM(preselectedArtifactPath: nil, openSavedNoteDirectly: false)
        case .pinToggle:
            guard !menu.cascadeId.isEmpty else { return }
            store.togglePinCascade(menu.cascadeId)
        case .rename:
            renameDraftTitle = conversationTitle
            isRenameAlertPresented = true
        case .fork:
            guard let forkTarget, let forkStep = latestForkableStepForMenu, !store.isForkingConversation else { return }
            store.forkConversation(fromStep: forkStep, target: forkTarget)
        case .backgroundTasks:
            store.presentedSheet = .activityCenter(initialTab: nil, initialTaskId: nil)
        case .copyID:
            guard !menu.cascadeId.isEmpty else { return }
            #if canImport(UIKit)
            UIPasteboard.general.string = menu.cascadeId
            #endif
            store.notifyConversationIdCopied(menu.cascadeId)
        case .archiveToggle:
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
            return lang.t("Tap to answer the agent’s question", "点击回答 Agent 的问题")
        }()
        let subtitleText: String = {
            if let role = waitingStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines), !role.isEmpty {
                return lang.t("\(role) · Question pending", "\(role) · 待回答问题")
            }
            if waitingStep.isSubagentWaitingStep {
                return lang.t("Subagent question · Step \(waitingStep.stepIndex + 1)", "子 Agent 提问 · 第 \(waitingStep.stepIndex + 1) 步")
            }
            return lang.t("Question pending · Step \(waitingStep.stepIndex + 1)", "待回答问题 · 第 \(waitingStep.stepIndex + 1) 步")
        }()

        return Button {
            store.syncActiveLiveQuestionFromSteps(stepIndex: waitingStep.stepIndex)
            store.presentedSheet = .askQuestion(stepIndex: waitingStep.stepIndex)
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                Circle()
                    .fill(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 8, height: 8)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(previewText)
                        .pocketIonFont(.footnoteSemibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(subtitleText)
                        .pocketIonFont(.caption1Bold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: PocketIonSpacing.s6)

                Text(PocketIonWords.answer(lang))
                    .pocketIonFont(.footnoteSemibold)
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .frame(minHeight: PocketIonMetrics.Button.compactHeight)
                    .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("card-docked-question-\(waitingStep.stepIndex)")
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
    var draft: ComposerDraft
    var cursorOffset: Int
    var hasTouched: Bool = false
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

/// Isolated draft target (project + host) `Menu` bar so unrelated chat/composer updates
/// never diff UIKit's `UIMenu` mid-animation, and live selections run after the collapse morph.
private struct CascadeDraftTargetSelectorBarView: View {
    @Bindable var store: AntigravitySessionStore
    let draft: PendingDraftConversation
    let activeProjectWorkspaceName: String?
    let hostName: String
    let hostStatus: HostStatusShown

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
            guard !proj.isNoProject else { return false }
            if proj.runtime == .cloud { return draft.isCloud }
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
        let localizedNoProject = PocketIonWords.noProject(lang)
        let currentLabel = isNoProj
            ? localizedNoProject
            : (activeProjectWorkspaceName ?? AntigravityCloudDetector.stripProjectScopePrefix(draft.projectSlug))
        let projects = localSelectableProjects

        HomeSelectorPillRowLayout(spacing: PocketIonSpec.NewPage.pills) {
            Menu {
                Button {
                    if !isNoProj { AntigravityHaptics.changed() }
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
                        let isSelected = !isNoProj && (draft.projectSlug == proj.id || draft.projectSlug == proj.name)
                        Button {
                            if !isSelected { AntigravityHaptics.changed() }
                            performAfterMenuCollapse {
                                store.updatePendingDraftProject(proj.id)
                            }
                        } label: {
                            if isSelected {
                                Label(proj.name, systemImage: "checkmark")
                            } else {
                                Text(proj.name)
                            }
                        }
                    }
                }
            } label: {
                ComposerTargetPill(title: currentLabel) {
                    ComposerProjectMark(hasProject: !isNoProj, isCloud: draft.isCloud)
                }
            }
            .accessibilityLabel(PocketIonWords.targetProject(currentLabel, lang))
            .accessibilityHint(PocketIonWords.pickAnotherProject(lang))
            .accessibilityIdentifier("draft-project-selector")

            // With one computer there is nothing to pick.
            let localHosts = store.pairedLocalHosts
            if localHosts.count > 1 {
                let selectedHostId = draft.originInstanceUuid ?? store.activeHost.instanceId
                Menu {
                    Section(lang.t("Computer", "电脑")) {
                        ForEach(localHosts, id: \.instanceId) { host in
                            let isSelected = !draft.isCloud && (host.instanceId == selectedHostId
                                || (draft.originInstanceUuid == nil && host.hostname == hostName))
                            let status = store.shownHostStatus(for: .localHost(id: host.instanceId, name: host.hostname))
                            let hostOnline = status.state != .offline
                            Button {
                                if !isSelected { AntigravityHaptics.changed() }
                                performAfterMenuCollapse {
                                    store.updatePendingDraftHost(instanceId: host.instanceId, hostname: host.hostname)
                                }
                            } label: {
                                // Side by side, not in a Label: a system menu makes the second text its second line only then.
                                Text(PocketIonComputerWords.label(host.hostname, lang))
                                Text(status.hostStatusText(lang))
                                Image(systemName: isSelected ? "checkmark" : (hostOnline ? "laptopcomputer" : "laptopcomputer.slash"))
                            }
                            .accessibilityIdentifier("draft-host-option-\(host.instanceId)")
                        }
                    }
                } label: {
                    ComposerTargetPill(title: PocketIonComputerWords.label(hostName, lang)) {
                        Circle()
                            .fill(hostStatus.hostStatusSlot().swatchColor)
                            .frame(width: PocketIonSpec.Computer.dot, height: PocketIonSpec.Computer.dot)
                    }
                }
                .accessibilityLabel(PocketIonWords.targetComputer(PocketIonComputerWords.label(hostName, lang), lang))
                .accessibilityValue(hostStatus.hostStatusText(lang))
                .accessibilityHint(PocketIonWords.pickAnotherComputer(lang))
                .accessibilityIdentifier("draft-host-selector")
            }
        }
        .composerTargetRow()
        .onDisappear {
            deferredSelectionTask?.cancel()
            deferredSelectionTask = nil
        }
    }
}

private struct CascadeDraftSyncObserver: View {
    let store: AntigravitySessionStore
    let draftState: ChatDraftUIState
    let persistsDraftToStore: Bool

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: draftState.draft) { _, newValue in
                // Debounce per-keystroke writes to global `@Observable store.composerDraft` (180ms)
                // so rapid typing during pull-to-refresh or history loading never triggers global store churn.
                draftState.draftSyncTask?.cancel()
                draftState.draftSyncTask = nil
                if persistsDraftToStore {
                    if newValue.isEmpty || store.isVerificationMode {
                        if store.composerDraft != newValue {
                            store.composerDraft = newValue
                        }
                    } else {
                        let pendingDraft = newValue
                        draftState.draftSyncTask = Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(180))
                            guard !Task.isCancelled else { return }
                            draftState.draftSyncTask = nil
                            if store.composerDraft != pendingDraft {
                                store.composerDraft = pendingDraft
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
            .onChange(of: store.composerDraft) { _, newValue in
                // The store can be a step ahead of `newValue`: the last character, deleted right after the delayed write
                // above, would come back.
                guard newValue == store.composerDraft else { return }
                if draftState.draftSyncTask == nil && draftState.draft != newValue {
                    draftState.setDraft(newValue)
                }
            }
            .onDisappear {
                draftState.draftSyncTask?.cancel()
                draftState.draftSyncTask = nil
                if persistsDraftToStore && store.composerDraft != draftState.draft {
                    store.composerDraft = draftState.draft
                }
                store.flushPendingComposerDraftPersistence()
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

    /// With the files beside the words, and with both back in the field when the answer isn't taken.
    private func answerRequest(_ text: String) {
        store.composerDraftText = text
        store.denyPendingApprovalAndSendMessage()
        draftState.setDraft(store.composerDraft)
    }

    var body: some View {
        VStack(spacing: 0) {
            if !draftState.isAutocompletePopupVisible {
                header()
            }

            ChatComposerView(
                store: store,
                isHostOffline: isHostOffline,
                isRemoteSessionOverride: isActiveSessionCloud,
                externalDraft: $draftState.draft,
                externalCursorOffset: $draftState.cursorOffset,
                externalHasTouched: $draftState.hasTouched,
                presentsInlineSlashPopup: false,
                presentsInlineMentionPopup: false,
                isSendBlocked: isSendBlocked,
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
                    store.composerDraft = res.draft
                    draftState.isMentionPopupDismissed = false
                },
                isWaitingForApproval: isWaitingForApproval,
                isWaitingForQuestion: isWaitingForQuestion,
                isEditingQueuedMessage: store.isEditingQueuedMessage,
                onConfirmQueuedEdit: {
                    store.composerDraft = draftState.draft
                    store.commitEditingQueuedMessage()
                    draftState.setDraft(store.composerDraft)
                },
                onUnsendQueuedEdit: {
                    store.commitEditingQueuedMessage(newText: "")
                    draftState.setDraft(store.composerDraft)
                },
                onCancelQueuedEdit: {
                    store.cancelEditingQueuedMessage()
                    draftState.setDraft(store.composerDraft)
                },
                onSubmitApprovalFeedback: answerRequest,
                onSubmitQuestionAnswer: answerRequest,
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
            .padding(.horizontal, PocketIonSpacing.pageMargin)
            .padding(.bottom, PocketIonSpacing.s8)
        }
        .background {
            CascadeDraftSyncObserver(
                store: store,
                draftState: draftState,
                persistsDraftToStore: persistsDraftToStore
            )
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
            guard newHeight > 1 else { return }
            draftState.latestComposerHeight = newHeight
            if draftState.isAutocompletePopupVisible,
               abs(draftState.composerHeight - newHeight) > 1 {
                draftState.composerHeight = newHeight
            }
        }
    }
}

private enum CascadeChatBar {
    /// What scrolls under the bar fades out over this much below it.
    static let fade: CGFloat = 20
}

private struct CascadeAutocompleteOverlay: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable var store: AntigravitySessionStore
    let draftState: ChatDraftUIState
    let isActiveSessionCloud: Bool
    let isNewConversation: Bool
    let workspaceUri: String
    let instanceUuidOverride: String?
    let hostDisplayName: String?
    let topChromeHeight: CGFloat
    let lang: AppLanguage

    private var activeTrigger: ActiveComposerTrigger? {
        draftState.draft.activeTrigger(atAttachmentCursor: draftState.cursorOffset)
    }

    private func activeChatSlashCommands(trigger: ActiveComposerTrigger?) -> [SlashCommandItem] {
        guard !store.isSlashPopupDismissedManually else { return [] }
        if draftState.isSlashPopupForced {
            let prefix = draftState.draft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
            return store.filteredSlashCommands(
                for: prefix.isEmpty ? "/" : "\(prefix) /",
                isRemoteOverride: isActiveSessionCloud,
                isNewConversation: isNewConversation
            )
        }
        guard case .slash(_, _, let endExclusive) = trigger else { return [] }
        let filterDraft = draftState.draft.copyText(forAttachmentRange: 0, endExclusive: endExclusive)
        return store.filteredSlashCommands(
            for: filterDraft,
            isRemoteOverride: isActiveSessionCloud,
            isNewConversation: isNewConversation
        )
    }

    private func handleChatSlashSelection(_ cmd: SlashCommandItem) {
        draftState.isSlashPopupForced = false
        if !cmd.insertsDraftOnSelection {
            draftState.setDraft(.empty, cursor: 0)
            store.composerDraft = .empty
            dismissChatKeyboard()
            _ = store.executeImmediateSlashClientAction(cmd)
            return
        }
        let ref = ComposerNameRef.fromSlashCommand(cmd)
        if case .slash(_, let start, let endExclusive) = activeTrigger {
            let res = draftState.draft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive)
            draftState.setDraft(res.draft, cursor: res.cursor)
            store.composerDraft = res.draft
        } else {
            let res = draftState.draft.insertingFromSheet(ref, atAttachmentCursor: draftState.cursorOffset, wasTouched: draftState.hasTouched)
            draftState.setDraft(res.draft, cursor: res.cursor)
            store.composerDraft = res.draft
        }
    }

    /// The letters after the `/`. The list stays as long as a command is being typed, also when nothing matches.
    private func typedSlashQuery(trigger: ActiveComposerTrigger?) -> String? {
        guard !store.isSlashPopupDismissedManually else { return nil }
        if draftState.isSlashPopupForced { return "" }
        if case .slash(let query, _, _) = trigger { return query }
        return nil
    }

    private func activeChatMentionContext(
        trigger: ActiveComposerTrigger?,
        isSlashPopupVisible: Bool
    ) -> MentionMatchContext? {
        guard !draftState.isMentionPopupDismissed, !isSlashPopupVisible else { return nil }
        if case .mention(let query, _, _) = trigger {
            return MentionMatchContext(query: query, tokenStartIndex: query.startIndex)
        }
        return nil
    }

    private func handleChatMentionSelection(_ candidate: ContextCandidateItem) {
        let ref = ComposerNameRef.fromMentionCandidate(candidate, workspaceUri: workspaceUri)
        if case .mention(_, let start, let endExclusive) = activeTrigger {
            let res = draftState.draft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive)
            draftState.setDraft(res.draft, cursor: res.cursor)
            store.composerDraft = res.draft
        } else {
            let res = draftState.draft.insertingFromSheet(ref, atAttachmentCursor: draftState.cursorOffset, wasTouched: draftState.hasTouched)
            draftState.setDraft(res.draft, cursor: res.cursor)
            store.composerDraft = res.draft
        }
    }

    var body: some View {
        let trigger = activeTrigger
        let resolvedSlashQuery = typedSlashQuery(trigger: trigger)
        let isSlashPopupVisible = resolvedSlashQuery != nil
        let chatSlashMatches = isSlashPopupVisible ? activeChatSlashCommands(trigger: trigger) : []
        let chatMentionContext = activeChatMentionContext(trigger: trigger, isSlashPopupVisible: isSlashPopupVisible)
        let isPopupVisible = isSlashPopupVisible || chatMentionContext != nil
        let effectiveTopChrome = max(topChromeHeight, PocketIonSpec.Bar.height)
        let activeComposerHeight: CGFloat = isPopupVisible
            ? (draftState.isAutocompletePopupVisible ? draftState.composerHeight : draftState.latestComposerHeight)
            : 100
        let activeChatBodyHeight: CGFloat = isPopupVisible
            ? (draftState.isAutocompletePopupVisible ? draftState.chatBodyHeight : draftState.latestChatBodyHeight)
            : 520
        let bottomOffset = activeComposerHeight + PocketIonSpec.Distance.inline
        // Clear of the fade under the bar too, or its upper edge disappears in it.
        let popupMaxHeight = max(120, activeChatBodyHeight - effectiveTopChrome - CascadeChatBar.fade - bottomOffset)

        ZStack(alignment: .bottom) {
            if isPopupVisible {
                Color.clear
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.bottom, activeComposerHeight)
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
                let showSlashRetry = !isActiveSessionCloud && store.canRetrySlashCommandsDiscovery
                let wsUrisForRetry = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? [] : [workspaceUri]
                let cidForRetry: String? = {
                    let raw = store.activeCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !raw.isEmpty, !raw.hasPrefix("cas-"), !raw.hasPrefix("cascade-new-") else { return nil }
                    return raw
                }()
                SlashCommandAutocompletePopupView(
                    commands: chatSlashMatches,
                    query: resolvedSlashQuery ?? "",
                    language: lang,
                    maxHeight: popupMaxHeight,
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
                .padding(.horizontal, PocketIonSpacing.pageMargin)
                .padding(.bottom, bottomOffset)
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion))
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
                                store.composerDraft = next
                            } else {
                                let res = draftState.draft.insertingText("@drive:", atAttachmentCursor: draftState.cursorOffset)
                                draftState.setDraft(res.draft, cursor: res.cursor)
                                store.composerDraft = res.draft
                            }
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
                .padding(.horizontal, PocketIonSpacing.pageMargin)
                .padding(.bottom, bottomOffset)
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion))
            }
        }
        // Only animate popup show/hide transitions; animating on every filtered match ID change
        // forces frame-by-frame Liquid Glass material re-resolution on every keystroke.
        .animation(PocketIonRise.animation, value: isPopupVisible)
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
    /// The header lies over the list, and the content starts below it.
    let contentTop: CGFloat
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
        context.coordinator.refreshControl.contentTop = contentTop
        context.coordinator.refreshControl.language = AppLanguage.fromTag(context.environment.locale.identifier)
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
        showExplicitLoadEarlierPill: Bool = false,
        computer: String = ""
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
        isAgentReplyInCurrentTurn: Bool,
        showsPendingSteerBadge: Bool
    )
    case assistantMarkdownBlock(
        id: String,
        stepId: String,
        stepIndex: Int,
        isFirstBlock: Bool,
        isLastBlock: Bool,
        isLatestAssistantReply: Bool,
        isAgentReplyInCurrentTurn: Bool,
        topGap: CGFloat,
        bottomGap: CGFloat,
        item: MarkdownBlockRenderPlan.Item
    )
    case assistantReplyTrailing(
        step: CascadeStep,
        isTrailingItem: Bool,
        bottomGap: CGFloat,
        feedback: MessageFeedbackKind?,
        isCloudConversation: Bool,
        hasWorkspace: Bool,
        isHistoricalFork: Bool,
        isForkingConversation: Bool,
        showAssistantFooter: Bool,
        isLatestAssistantReply: Bool,
        namedAutomations: [AutomationItem]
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
        isOpen: Bool,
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
    case trailingStoppedLine
    case offlineReconnecting(
        hostStatus: HostStatusShown,
        hostName: String,
        lastUpdatedAt: Date?,
        isSyncingLatest: Bool,
        isDelayedRead: Bool
    )
    case queuedInlineSection(
        slots: [QueuedInlineSlot],
        editingItemId: String?,
        captionState: QueuedInlineCaptionState,
        topSpacing: CGFloat
    )

    var needsKnownCommands: Bool {
        switch self {
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _, _):
            return step.type == .userInput
        case .queuedInlineSection:
            return true
        default:
            return false
        }
    }

    var id: String {
        switch self {
        case .historyTopStatusSlot:
            return Self.historyTopStatusSlotId
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _, _):
            return "\(step.displayId)-\(step.type.rawValue)"
        case .assistantMarkdownBlock(let id, _, _, _, _, _, _, _, _, _):
            return id
        case .assistantReplyTrailing(let step, _, _, _, _, _, _, _, _, _, _):
            return "\(step.displayId)-md-trailing"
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
        case .trailingStoppedLine:
            return "chat-trailing-stopped-line"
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
        switch self {
        case .singleStep(_, _, let gap, _, _, _, _, _, _, _, _, _, _, _):
            return gap.top
        case .assistantMarkdownBlock(_, _, _, _, _, _, _, let topGap, _, _):
            return topGap
        default:
            return 0
        }
    }

    /// Classifies rows by SwiftUI view tree shape so `UICollectionView` only recycles cells across
    /// compatible `UIHostingConfiguration` graphs and never tears down markdown/WebView subtrees on reuse.
    enum CellReuseKind {
        case userPrompt
        case assistantMarkdown
        case assistantRichEmbed
        case assistantMarkdownProse
        case assistantMarkdownCode
        case assistantMarkdownTable
        case assistantMarkdownMermaid
        case assistantMarkdownEmbed
        case assistantReplyTrailing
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
        case .assistantMarkdownBlock(_, _, _, _, _, _, _, _, _, let item):
            switch item.reuseCategory {
            case .prose: return .assistantMarkdownProse
            case .code: return .assistantMarkdownCode
            case .table: return .assistantMarkdownTable
            case .mermaid: return .assistantMarkdownMermaid
            case .embed: return .assistantMarkdownEmbed
            }
        case .assistantReplyTrailing:
            return .assistantReplyTrailing
        case .evidenceGroupHeader:
            return .evidenceGroupHeader
        case .evidenceNoteRow:
            return .evidenceNoteRow
        case .evidenceStepRow:
            return .evidenceStepRow
        case .evidenceShowMoreRow:
            return .evidenceShowMoreRow
        case .toolGroup, .evidenceWorkRow, .evidenceLiveStatusRow, .evidenceWaitingRow, .trailingLiveRunning, .trailingStoppedLine:
            return .evidenceRailChrome
        case .subagentWaiting, .queuedInlineSection:
            return .interactiveOrSpecial
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _, _):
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
    var refreshLanguage: AppLanguage = .english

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
    private var hiddenPrefixCount: Int = 0
    private var hasUnloadedServerHistoryPrefix: Bool = false
    private var oldestLoadedStepIndex: Int = 0
    private var firstRenderedItemId: String?
    private var liveLineItemId: String?
    private var isAutoScrollPinnedToBottom: Bool = true
    private var hasSettledInitialScroll: Bool = false
    private var shouldPinToBottomOnLayout: Bool = false
    private var isAdjustingContentOffset: Bool = false
    private var tailGlideGeneration: UInt64 = 0
    private var isInLayoutCallback: Bool = false
    private var isUserDragging: Bool = false
    private var lastReportedOccluded: Bool?
    private struct ReportedScrollabilityKey: Equatable {
        let scrollable: Bool
        let cascadeId: String
        let oldestStep: Int
        let entryCount: Int
    }
    private var lastReportedScrollable: ReportedScrollabilityKey?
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
    var onScrollabilityChanged: (@MainActor (Bool, String, Int, Int) -> Void)?
    var onLiveLineVisibilityChanged: (@MainActor (Bool) -> Void)?
    var onUserScrollingChanged: (@MainActor (Bool) -> Void)?
    var onAutoScrollPinnedChanged: (@MainActor (Bool) -> Void)?
    var onScrollViewportChanged: (@MainActor (_ signals: ViewportScrollSignals, _ topContentRowId: String?, _ distanceFromBottomPts: Double) -> Void)?
    var onRecordAnchorDrift: (@MainActor (_ driftPts: Double) -> Void)?
    var onTopStallStateChanged: (@MainActor (_ isStalled: Bool) -> Void)?
    var onContextMenuConfiguration: (@MainActor (ChatTimelineEntry) -> UIContextMenuConfiguration?)?
    var onContextMenuPreviewAction: (@MainActor (ChatTimelineEntry) -> Void)?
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
        let assistantMarkdownProseRegistration = makeRegistration()
        let assistantMarkdownCodeRegistration = makeRegistration()
        let assistantMarkdownTableRegistration = makeRegistration()
        let assistantMarkdownMermaidRegistration = makeRegistration()
        let assistantMarkdownEmbedRegistration = makeRegistration()
        let assistantReplyTrailingRegistration = makeRegistration()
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
            case .assistantMarkdownProse:
                registration = assistantMarkdownProseRegistration
            case .assistantMarkdownCode:
                registration = assistantMarkdownCodeRegistration
            case .assistantMarkdownTable:
                registration = assistantMarkdownTableRegistration
            case .assistantMarkdownMermaid:
                registration = assistantMarkdownMermaidRegistration
            case .assistantMarkdownEmbed:
                registration = assistantMarkdownEmbedRegistration
            case .assistantReplyTrailing:
                registration = assistantReplyTrailingRegistration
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
                heightDimension: .estimated(88)
            )
            let item = NSCollectionLayoutItem(layoutSize: itemSize)
            let groupSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(88)
            )
            let group = NSCollectionLayoutGroup.vertical(layoutSize: groupSize, subitems: [item])
            let section = NSCollectionLayoutSection(group: group)
            section.contentInsets = NSDirectionalEdgeInsets(
                top: TopBarPolicy.contentTop(),
                leading: PocketIonSpacing.pageMargin,
                bottom: PocketIonSpacing.s4,
                trailing: PocketIonSpacing.pageMargin
            )
            return section
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let replyWidth = floor(collectionView.bounds.width - PocketIonSpacing.pageMargin * 2)
        if replyWidth > 1, abs(MarkdownTableLayoutCache.lastWidth - replyWidth) > 0.5 {
            MarkdownTableLayoutCache.lastWidth = replyWidth
        }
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
        let room = CGFloat(
            ChatTimelineViewportPolicy.topRoomInset(
                hasItems: !currentItemIds.isEmpty,
                boundsHeight: Double(collectionView.bounds.height),
                contentHeight: Double(collectionView.contentSize.height),
                bottomInset: Double(insets.bottom),
                safeTopInset: Double(safeTopInset)
            )
        )
        let top = max(topContentInset, room)
        if top < collectionView.contentInset.top - 0.5 || (!isRefreshing && top > collectionView.contentInset.top + 0.5) {
            collectionView.contentInset.top = top
        }
        if abs(collectionView.verticalScrollIndicatorInsets.top - topContentInset) > 0.5 {
            collectionView.verticalScrollIndicatorInsets.top = topContentInset
        }
        refreshControlInstance?.visibleTopInset = topContentInset + safeTopInset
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
            recoverBlankViewportIfNeeded()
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
            case .assistantMarkdownBlock(_, _, _, _, _, _, let isAgentReplyInCurrentTurn, _, _, _):
                hasContentEntry = true
                hasReadableBodyEntry = true
                hasReadableContentEntry = true
                if isAgentReplyInCurrentTurn {
                    hasLatestReplyEntry = true
                }
            case .assistantReplyTrailing:
                hasContentEntry = true
            case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, let isAgentReplyInCurrentTurn, _):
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
                    withDuration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : 0.16,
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
                guard let entry = newEntriesById[id] else { return false }
                switch entry {
                case .singleStep(_, _, _, _, _, _, _, _, _, _, _, let isLatestReply, _, _):
                    return isLatestReply
                case .assistantMarkdownBlock(_, _, _, let isFirstBlock, _, let isLatestReply, _, _, _, _):
                    return isFirstBlock && isLatestReply
                default:
                    return false
                }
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

        let willGlideTailAppend = transitionMode.shouldDeferPreCommitBottomSnap(
            shouldSnapToBottomAfterApply: shouldSnapToBottomAfterApply,
            isRefreshControlSettling: isRefreshControlSettling
        )
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        UIView.performWithoutAnimation {
            let wasAdjustingForPreCommit = isAdjustingContentOffset
            if heldRow != nil || willGlideTailAppend { isAdjustingContentOffset = true }
            defer { isAdjustingContentOffset = wasAdjustingForPreCommit }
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
                if case .tailAppend = transitionMode, !isRefreshControlSettling {
                    // Defer offset glide to the smooth GPU transition block right after `CATransaction.commit()`.
                } else if !isRefreshControlSettling || didRequestExplicitScroll {
                    applyTopInset()
                    scrollToBottom(targetId: nil, animated: false)
                }
            } else if isAutoScrollPinnedToBottom && !isUserDragging && !isRefreshControlSettling && newIds != previousIds {
                // Earlier messages arrived above while pinned to bottom (open-fill): shrink top room and keep
                // the newest answer flush at the exact same screen point without animation.
                applyTopInset()
                snapContentOffsetFlushToBottomIfNeeded()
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
                tailGlideGeneration &+= 1
                let glideGen = tailGlideGeneration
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
                    guard let self else { return }
                    if self.tailGlideGeneration == glideGen {
                        self.isAdjustingContentOffset = false
                    }
                    self.reportOcclusionIfNeeded(deferCallback: true)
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
        defer {
            refreshControlInstance?.language = refreshLanguage
            // A pull that would refresh nothing shows nothing.
            refreshControlInstance?.isOrbSuppressed = !isEnabled && !isPerformingRefresh
        }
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
        Task { @MainActor [weak self] in
            defer {
                if let self {
                    self.isPerformingRefresh = false
                    self.lastRefreshEndedAtUptime = ProcessInfo.processInfo.systemUptime
                    self.refreshControlInstance?.endRefreshing()
                }
            }
            await action()
        }
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if isUserDragging && !isFingerOnList {
            isUserDragging = false
            onUserScrollingChanged?(false)
            flushDeferredUpdateIfNeeded()
        }
        recoverBlankViewportIfNeeded()
        reportVisibleContentIfNeeded()
    }

    private func needsBlankViewportRecovery() -> Bool {
        guard let collectionView,
              !isUserDragging,
              !collectionView.isTracking,
              !collectionView.isDecelerating,
              !isRefreshControlSettling else {
            return false
        }
        let minY = -collectionView.adjustedContentInset.top
        let maxY = max(
            minY,
            collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
        )
        return ChatTimelineViewportPolicy.needsBlankViewportRecovery(
            hasItems: !currentItemIds.isEmpty,
            isAttachedToWindow: collectionView.window != nil,
            boundsHeight: Double(collectionView.bounds.height),
            contentHeight: Double(collectionView.contentSize.height),
            visibleItemCount: collectionView.indexPathsForVisibleItems.count,
            contentOffsetY: Double(collectionView.contentOffset.y),
            minOffsetY: Double(minY),
            maxOffsetY: Double(maxY),
            collectionAlpha: Double(collectionView.alpha)
        )
    }

    private func recoverBlankViewportIfNeeded() {
        guard let collectionView, needsBlankViewportRecovery() else { return }
        let wasAdjusting = isAdjustingContentOffset
        isAdjustingContentOffset = true
        defer { isAdjustingContentOffset = wasAdjusting }
        UIView.performWithoutAnimation {
            collectionView.layer.removeAllAnimations()
            if collectionView.alpha != 1 { collectionView.alpha = 1 }
            if collectionView.transform != .identity { collectionView.transform = .identity }
            for cell in collectionView.visibleCells {
                if cell.contentView.alpha != 1 { cell.contentView.alpha = 1 }
                if cell.contentView.transform != .identity { cell.contentView.transform = .identity }
            }
            if collectionView.contentSize.height <= 0.5 || collectionView.indexPathsForVisibleItems.isEmpty {
                collectionView.collectionViewLayout.invalidateLayout()
                collectionView.layoutIfNeeded()
                if collectionView.indexPathsForVisibleItems.isEmpty && !currentItemIds.isEmpty {
                    var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
                    snapshot.appendSections([0])
                    snapshot.appendItems(currentItemIds, toSection: 0)
                    dataSource.applySnapshotUsingReloadData(snapshot)
                    collectionView.layoutIfNeeded()
                }
            }
        }
        applyTopInset()
        if shouldPinToBottomOnLayout || isAutoScrollPinnedToBottom {
            scrollToBottom(targetId: nil, animated: false)
        } else {
            let minY = -collectionView.adjustedContentInset.top
            let maxY = max(
                minY,
                collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
            )
            let clampedY = min(maxY, max(minY, collectionView.contentOffset.y))
            if abs(clampedY - collectionView.contentOffset.y) > 0.5 {
                collectionView.setContentOffset(CGPoint(x: collectionView.contentOffset.x, y: clampedY), animated: false)
            }
        }
        reportOcclusionIfNeeded(deferCallback: true)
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
            case .assistantMarkdownBlock(_, _, _, _, _, _, let isAgentReplyInCurrentTurn, _, _, _):
                if !reportedFirstRowVisible {
                    reportedFirstRowVisible = true
                    onVisibilityMilestone?(lastCascadeId, "visible")
                    onVisibilityMilestone?(lastCascadeId, "firstRowVisible")
                }
                if !reportedVisibleContent {
                    reportedVisibleContent = true
                    onFirstVisibleContent?(lastCascadeId)
                }
                if !reportedReadableBodyVisible {
                    reportedReadableBodyVisible = true
                    onVisibilityMilestone?(lastCascadeId, "firstReadableBodyVisible")
                }
                if !reportedReadableContent {
                    reportedReadableContent = true
                    onFirstReadableContent?(lastCascadeId)
                }
                if !reportedLatestReplyVisible && isAgentReplyInCurrentTurn {
                    reportedLatestReplyVisible = true
                    onVisibilityMilestone?(lastCascadeId, "latestReplyVisible")
                }
            case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, let isAgentReplyInCurrentTurn, _):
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
        // From the header down, not from the current inset: that one also holds the room above a short conversation
        // and the height of a running refresh.
        let visibleViewportHeight = max(
            1,
            collectionView.bounds.height - topContentInset - safeTopInset - collectionView.adjustedContentInset.bottom
        )
        let scrollable = collectionView.contentSize.height > visibleViewportHeight + 2
        if collectionView.bounds.height > 0 && !currentItemIds.isEmpty {
            let scrollabilityKey = ReportedScrollabilityKey(
                scrollable: scrollable,
                cascadeId: lastCascadeId,
                oldestStep: oldestLoadedStepIndex,
                entryCount: currentItemIds.count
            )
            if lastReportedScrollable != scrollabilityKey {
                lastReportedScrollable = scrollabilityKey
                if deferCallback || isUpdatingFromSwiftUI {
                    Task { @MainActor [weak self] in
                        guard let self, let latest = self.lastReportedScrollable else { return }
                        self.onScrollabilityChanged?(latest.scrollable, latest.cascadeId, latest.oldestStep, latest.entryCount)
                    }
                } else {
                    onScrollabilityChanged?(scrollabilityKey.scrollable, scrollabilityKey.cascadeId, scrollabilityKey.oldestStep, scrollabilityKey.entryCount)
                }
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
        case .singleStep(let step, _, _, _, _, _, _, _, _, _, _, _, _, _),
             .assistantReplyTrailing(let step, _, _, _, _, _, _, _, _, _, _),
             .evidenceStepRow(_, let step, _, _, _, _),
             .evidenceNoteRow(_, let step, _),
             .evidenceWaitingRow(_, let step, _):
            return step.stepIndex
        case .assistantMarkdownBlock(_, _, let stepIndex, _, _, _, _, _, _, _):
            return stepIndex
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
        tailGlideGeneration &+= 1
        isAdjustingContentOffset = false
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

    func collectionView(
        _ collectionView: UICollectionView,
        willPerformPreviewActionForMenuWith configuration: UIContextMenuConfiguration,
        animator: UIContextMenuInteractionCommitAnimating
    ) {
        guard let itemId = configuration.identifier as? String,
              entriesById[itemId] != nil,
              onContextMenuPreviewAction != nil else {
            return
        }
        animator.preferredCommitStyle = .dismiss
        animator.addCompletion { [weak self] in
            Task { @MainActor [weak self] in
                guard let self, let entry = self.entriesById[itemId] else { return }
                self.onContextMenuPreviewAction?(entry)
            }
        }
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
    let onScrollabilityChanged: @MainActor (Bool, String, Int, Int) -> Void
    let onLiveLineVisibilityChanged: @MainActor (Bool) -> Void
    let onUserScrollingChanged: @MainActor (Bool) -> Void
    let onAutoScrollPinnedChanged: @MainActor (Bool) -> Void
    let onScrollViewportChanged: @MainActor (_ signals: ViewportScrollSignals, _ topContentRowId: String?, _ distanceFromBottomPts: Double) -> Void
    let onRecordAnchorDrift: @MainActor (_ driftPts: Double) -> Void
    let onTopStallStateChanged: @MainActor (_ isStalled: Bool) -> Void
    let onContextMenuConfiguration: @MainActor (ChatTimelineEntry) -> UIContextMenuConfiguration?
    let onContextMenuPreviewAction: @MainActor (ChatTimelineEntry) -> Void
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
        controller.onContextMenuConfiguration = onContextMenuConfiguration
        controller.onContextMenuPreviewAction = onContextMenuPreviewAction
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
        uiViewController.onContextMenuConfiguration = onContextMenuConfiguration
        uiViewController.onContextMenuPreviewAction = onContextMenuPreviewAction
        uiViewController.refreshLanguage = AppLanguage.fromTag(context.environment.locale.identifier)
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
        uiViewController.onContextMenuConfiguration = nil
        uiViewController.onContextMenuPreviewAction = nil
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

/// Fixed-height end-of-conversation computer state line (`v2-ds-top-of-list`, `v2-ios-chat-offline`).
/// Always `PocketIonSpec.Top.end` (44pt) high at 100% text whether online (empty) or showing a state,
/// so no computer-state transition moves the messages above.
internal struct ChatOfflineReconnectingLiveLine: View {
    let hostStatus: HostStatusShown
    let hostDisplayName: String
    let lastUpdatedAt: Date?
    let isSyncingLatest: Bool
    let isDelayedRead: Bool
    let shouldAnimateLive: Bool
    let lang: AppLanguage
    var onRetry: (() -> Void)? = nil
    var onSignIn: (() -> Void)? = nil

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(PageNow.self) private var pageNow: PageNow?
    @State private var syncWait = LoadingWait()

    private enum DisplayKind: Equatable {
        case online
        case trying
        case offline
        case syncingRingOnly
        case syncing
        case slow
        case noInternet
        case signInNeeded
    }

    private struct SyncTaskKey: Hashable {
        let isWaiting: Bool
        let attempt: Int
    }

    private var needsLocalSyncWait: Bool {
        (hostStatus.state == .online || hostStatus.state == .catchingUp) && isSyncingLatest && !isDelayedRead
    }

    private var effectiveSyncPhase: LoadingPhase {
        guard needsLocalSyncWait else { return .nothing }
        return shouldAnimateLive ? syncWait.phase : .says
    }

    private var kind: DisplayKind {
        switch hostStatus.state {
        case .offline:
            switch hostStatus.reason {
            case .noNetwork: return .noInternet
            case .signIn: return .signInNeeded
            case .none, .reconnecting: return .offline
            }
        case .trying:
            return .trying
        case .delayed:
            return .slow
        case .syncing:
            return isDelayedRead ? .slow : .syncing
        case .online, .catchingUp:
            if isDelayedRead { return .slow }
            switch effectiveSyncPhase {
            case .nothing: return .online
            case .shows: return .syncingRingOnly
            case .says: return .syncing
            case .wayOut: return .slow
            }
        }
    }

    private func primaryText(ago: String?) -> String {
        func withLastSynced(_ base: String) -> String {
            guard let ago else { return base }
            return "\(base) · \(PocketIonWords.lastSyncedPart(ago, lang))"
        }
        switch kind {
        case .online, .syncingRingOnly:
            return ""
        case .trying:
            let sentence = PocketIonWords.reconnectingTo(PocketIonComputerWords.place, lang)
            return withLastSynced(PocketIonComputerWords.fill(sentence, hostDisplayName, lang))
        case .offline:
            return withLastSynced(PocketIonComputerWords.isOffline(hostDisplayName, lang))
        case .syncing:
            return PocketIonWords.syncing(lang)
        case .slow:
            return PocketIonWords.slowConnection(lang)
        case .noInternet:
            return withLastSynced(PocketIonWords.noInternet(lang))
        case .signInNeeded:
            return PocketIonWords.signInNeeded(lang)
        }
    }

    private var actionTitle: String? {
        switch kind {
        case .slow: return PocketIonWords.retry(lang)
        case .signInNeeded: return PocketIonWords.signInToGoogle(lang)
        default: return nil
        }
    }

    private func voiceText() -> String {
        let ago = lastUpdatedAt.flatMap { pageNow?.ago($0, .voice, lang) }
        switch kind {
        case .online:
            return ""
        case .syncingRingOnly:
            return PocketIonWords.syncing(lang)
        case .slow, .signInNeeded:
            let base = primaryText(ago: ago)
            if let actionTitle {
                return "\(base)\(lang.t(", ", "，"))\(actionTitle)"
            }
            return base
        case .trying, .offline, .syncing, .noInternet:
            return primaryText(ago: ago)
        }
    }

    private var usesRing: Bool {
        switch kind {
        case .trying, .syncingRingOnly, .syncing, .slow: return true
        default: return false
        }
    }

    private var usesCoralDot: Bool {
        switch kind {
        case .offline, .noInternet, .signInNeeded: return true
        default: return false
        }
    }

    private var actionHandler: (() -> Void)? {
        switch kind {
        case .slow:
            return {
                syncWait.startAgain()
                onRetry?()
            }
        case .signInNeeded:
            return onSignIn
        default:
            return nil
        }
    }

    var body: some View {
        ZStack(alignment: .leading) {
            Color.clear
                .frame(width: 0, height: 0)
                .accessibilityHidden(true)

            if kind != .online {
                rowContent
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Top.end, alignment: .leading)
        .animation(
            shouldAnimateLive ? AntigravityMotion.fade(PocketIonSpec.Motion.Base.fade, reduceMotion: reduceMotion) : nil,
            value: kind
        )
        .task(id: SyncTaskKey(isWaiting: needsLocalSyncWait, attempt: syncWait.attempt)) {
            if needsLocalSyncWait {
                await syncWait.run()
            } else {
                await syncWait.finish()
            }
        }
    }

    @ViewBuilder
    private var rowContent: some View {
        let content = HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
            if usesRing {
                PocketIonRingSpinner(
                    isAnimated: shouldAnimateLive,
                    size: PocketIonSpec.Top.ring,
                    tint: AntigravityTheme.inkMuted
                )
                .frame(width: PocketIonSpec.Top.ring, height: PocketIonSpec.Top.ring)
                .accessibilityHidden(true)
            } else if usesCoralDot {
                PocketIonStatusDot(slot: .coral, diameter: PocketIonSpec.Row.dot)
                    .accessibilityHidden(true)
            }

            if kind != .syncingRingOnly {
                lineText
                    .pocketIonFont(.footnote)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, minHeight: PocketIonSpec.Top.end, alignment: .leading)
        .contentShape(Rectangle())

        if let actionHandler {
            Button(action: actionHandler) {
                content
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(voiceText())
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("chat-offline-reconnecting-line")
        } else {
            content
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(voiceText())
                .accessibilityIdentifier("chat-offline-reconnecting-line")
        }
    }

    @ViewBuilder
    private var lineText: some View {
        if let actionTitle {
            let statusPart = Text(primaryText(ago: lastUpdatedAt.flatMap { pageNow?.ago($0, .line, lang) }))
                .foregroundStyle(AntigravityTheme.inkMuted)
            let actionPart = Text(actionTitle)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fontWeight(.medium)
            Text("\(statusPart)  \(actionPart)")
        } else {
            TimedText(lastUpdatedAt, lang) { ago in
                primaryText(ago: ago)
            }
            .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }
}
