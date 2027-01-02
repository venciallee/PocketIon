import Foundation

/// Constants mirrored 1:1 with KMP `ChatHistoryPagingConstants` (`shared/core-domain`).
public enum ChatHistoryPagingConstants {
    public static let idlePrefetchDelayMs: Int64 = 300
    public static let idlePrefetchDelayNanoseconds: UInt64 = 300_000_000
    public static let defaultLocalPageItems: Int = 60

    public static let slowVelocityThresholdPtsPerSec: Double = 350.0
    public static let normalVelocityThresholdPtsPerSec: Double = 1_400.0
    public static let localSlowThresholdMultiplier: Double = 0.75
    public static let localNormalThresholdMultiplier: Double = 1.5
    public static let localFastThresholdMultiplier: Double = 2.5
    public static let localFastMinMultiplier: Double = 2.0
    public static let localFastMaxMultiplier: Double = 3.0
    public static let localMinThresholdPts: Double = 240.0

    public static let remoteMinThresholdMultiplier: Double = 0.75
    public static let remoteMaxThresholdMultiplier: Double = 4.0
    public static let hysteresisExitMultiplier: Double = 1.35
    public static let zeroVelocityEpsilonPtsPerSec: Double = 1.0
    public static let fastDownwardReversalVelocityPtsPerSec: Double = -900.0

    public static let safetyMarginMs: Int64 = 180
    public static let defaultDecodeMergePrepMs: Int64 = 60
    public static let defaultLayoutPrepMs: Int64 = 40
    public static let defaultEstimatedDisplayItemHeightPts: Double = 92.0

    /// Bounded render window ceiling (display items) so scrolling an entire 3,000+ step
    /// conversation never permanently mounts every row in memory.
    public static let defaultMaxRenderedDisplayItems: Int = 240
    public static let pressuredMaxRenderedDisplayItems: Int = 120

    /// Local-expand loading delay threshold (`~150ms`, mirrored 1:1 with KMP `LOCAL_EXPAND_LOADING_DELAY_MS`).
    /// Local reveals finishing within `<= 150ms` never flash a loading indicator.
    public static let localExpandLoadingDelayMs: Int64 = 150
    public static let localExpandLoadingDelayNanoseconds: UInt64 = 150_000_000
    /// Distance-from-top epsilon (pt) defining arrival at the top boundary (`TOP_BOUNDARY_EPSILON_PTS`).
    public static let topBoundaryEpsilonPts: Double = 4.0

    /// Bounded step budget for bridging a collapsed process-only prefix in a single user pull.
    /// Keeps long tool-call bursts (e.g. 20+ minute runs) from requiring multiple pulls while
    /// strictly preventing unbounded `0..N` sweeps.
    public static let processSpanSearchBudgetSteps: Int = 600
    /// Maximum bounded follow-up pages per explicit user demand when bridging process-only steps.
    public static let maxProcessSpanFollowUpPages: Int = 3
    /// Maximum bounded remote pages automatically fetched on conversation open to fill an underfilled
    /// viewport until it scrolls (`v2-ds-top-of-list`: "for three pages at most, once each time it is opened").
    public static let maxOpenFillPages: Int = 3
    /// Safety cap on local/cache reveal iterations during a single conversation open-fill pass.
    public static let maxOpenFillLocalReveals: Int = 6
}

/// Unified trigger source across all 3 history paging paths (post-entry idle, scroll progress,
/// and explicit top-reach / manual retry).
public enum ChatHistoryTriggerSource: String, Sendable, Equatable {
    case postEntryIdle = "POST_ENTRY_IDLE"
    case scrollProgress = "SCROLL_PROGRESS"
    case explicitTopOrRetry = "EXPLICIT_TOP_OR_RETRY"
}

/// Deterministic action emitted by `ChatOpenScreenFillPolicy` for filling an underfilled viewport
/// on conversation open (`v2-ds-top-of-list` — "A full screen").
/// Kotlin twin: `ChatOpenScreenFillAction`.
public enum ChatOpenScreenFillAction: Sendable, Equatable {
    case wait
    case revealLocal
    case revealCached
    case fetchRemotePage
    case settle
}

public struct ChatOpenScreenFillInput: Sendable, Equatable {
    public let hasRenderedItems: Bool
    public let hasSettledInitialScroll: Bool
    public let hasMeasuredScrollability: Bool
    public let isContentScrollable: Bool
    public let isPinnedToBottom: Bool
    public let isUserDragging: Bool
    public let hiddenLocalPrefixCount: Int
    public let bufferedCachedSteps: Int
    public let hasUnloadedServerHistoryPrefix: Bool
    public let oldestLoadedStepIndex: Int
    public let isInitialStepsLoading: Bool
    public let isAwaitingHistoricalPrefix: Bool
    public let isConnecting: Bool
    public let isRemoteLoadInFlight: Bool
    public let isLocalExpandInFlight: Bool
    public let isPullRefreshing: Bool
    public let hasFailedBoundary: Bool
    public let canFetchFromServer: Bool
    public let isVerificationMode: Bool

    public init(
        hasRenderedItems: Bool,
        hasSettledInitialScroll: Bool,
        hasMeasuredScrollability: Bool,
        isContentScrollable: Bool,
        isPinnedToBottom: Bool,
        isUserDragging: Bool,
        hiddenLocalPrefixCount: Int,
        bufferedCachedSteps: Int,
        hasUnloadedServerHistoryPrefix: Bool,
        oldestLoadedStepIndex: Int,
        isInitialStepsLoading: Bool,
        isAwaitingHistoricalPrefix: Bool,
        isConnecting: Bool,
        isRemoteLoadInFlight: Bool,
        isLocalExpandInFlight: Bool,
        isPullRefreshing: Bool,
        hasFailedBoundary: Bool,
        canFetchFromServer: Bool,
        isVerificationMode: Bool
    ) {
        self.hasRenderedItems = hasRenderedItems
        self.hasSettledInitialScroll = hasSettledInitialScroll
        self.hasMeasuredScrollability = hasMeasuredScrollability
        self.isContentScrollable = isContentScrollable
        self.isPinnedToBottom = isPinnedToBottom
        self.isUserDragging = isUserDragging
        self.hiddenLocalPrefixCount = hiddenLocalPrefixCount
        self.bufferedCachedSteps = bufferedCachedSteps
        self.hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix
        self.oldestLoadedStepIndex = oldestLoadedStepIndex
        self.isInitialStepsLoading = isInitialStepsLoading
        self.isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix
        self.isConnecting = isConnecting
        self.isRemoteLoadInFlight = isRemoteLoadInFlight
        self.isLocalExpandInFlight = isLocalExpandInFlight
        self.isPullRefreshing = isPullRefreshing
        self.hasFailedBoundary = hasFailedBoundary
        self.canFetchFromServer = canFetchFromServer
        self.isVerificationMode = isVerificationMode
    }
}

public struct ChatOpenScreenFillState: Sendable, Equatable {
    public let remotePagesFetched: Int
    public let localRevealsUsed: Int
    public let isSettled: Bool
    public let activeRemotePageBeforeStepIndex: Int?
    /// Oldest loaded step index at the time open-fill settled because the viewport looked full or
    /// had no earlier server prefix (e.g. stale local cache `[0, 120)`). `nil` when settled for a
    /// terminal reason (user drag/unpin, failure, offline, or 3-page cap) that must never re-arm.
    public let settledAtOldestStepIndex: Int?

    public init(
        remotePagesFetched: Int = 0,
        localRevealsUsed: Int = 0,
        isSettled: Bool = false,
        activeRemotePageBeforeStepIndex: Int? = nil,
        settledAtOldestStepIndex: Int? = nil
    ) {
        self.remotePagesFetched = remotePagesFetched
        self.localRevealsUsed = localRevealsUsed
        self.isSettled = isSettled
        self.activeRemotePageBeforeStepIndex = activeRemotePageBeforeStepIndex
        self.settledAtOldestStepIndex = settledAtOldestStepIndex
    }

    public var isActive: Bool { !isSettled }

    /// True when a previously full/origin-settled open-fill state can re-arm once because a
    /// disjoint fresh tail replaced the stale cached prefix (`oldestLoadedStepIndex` jumped forward).
    public func canRearmForDisjointTail(
        oldestLoadedStepIndex: Int,
        hasUnloadedServerHistoryPrefix: Bool,
        isPinnedToBottom: Bool,
        canFetchFromServer: Bool
    ) -> Bool {
        guard isSettled,
              hasUnloadedServerHistoryPrefix,
              isPinnedToBottom,
              canFetchFromServer,
              let prevFloor = settledAtOldestStepIndex else {
            return false
        }
        return oldestLoadedStepIndex > prevFloor
            && remotePagesFetched < ChatHistoryPagingConstants.maxOpenFillPages
    }
}

public struct ChatOpenScreenFillDecision: Sendable, Equatable {
    public let action: ChatOpenScreenFillAction
    public let nextState: ChatOpenScreenFillState

    public init(action: ChatOpenScreenFillAction, nextState: ChatOpenScreenFillState) {
        self.action = action
        self.nextState = nextState
    }
}

/// Pure, deterministic state machine implementing the UE "A full screen" rule.
/// Kotlin twin: `ChatOpenScreenFillPolicy`.
public enum ChatOpenScreenFillPolicy {
    public static func step(
        state: ChatOpenScreenFillState,
        input: ChatOpenScreenFillInput
    ) -> ChatOpenScreenFillDecision {
        if state.isSettled {
            let canRearm = state.canRearmForDisjointTail(
                oldestLoadedStepIndex: input.oldestLoadedStepIndex,
                hasUnloadedServerHistoryPrefix: input.hasUnloadedServerHistoryPrefix,
                isPinnedToBottom: input.isPinnedToBottom,
                canFetchFromServer: input.canFetchFromServer
            )
            if !canRearm
                || input.isVerificationMode
                || input.isUserDragging
                || !input.hasRenderedItems
                || !input.hasSettledInitialScroll
                || !input.hasMeasuredScrollability
                || input.isContentScrollable
                || input.isInitialStepsLoading
                || input.isAwaitingHistoricalPrefix
                || input.isPullRefreshing
                || input.hasFailedBoundary {
                return ChatOpenScreenFillDecision(action: .settle, nextState: state)
            }
            let rearmed = ChatOpenScreenFillState(
                remotePagesFetched: state.remotePagesFetched,
                localRevealsUsed: state.localRevealsUsed,
                isSettled: false,
                activeRemotePageBeforeStepIndex: nil,
                settledAtOldestStepIndex: nil
            )
            return step(state: rearmed, input: input)
        }
        if input.isVerificationMode {
            return settle(state)
        }
        if input.isUserDragging || !input.isPinnedToBottom {
            return settle(state)
        }
        if !input.hasRenderedItems
            || !input.hasSettledInitialScroll
            || !input.hasMeasuredScrollability
            || input.isInitialStepsLoading
            || input.isAwaitingHistoricalPrefix
            || input.isPullRefreshing {
            return ChatOpenScreenFillDecision(action: .wait, nextState: state)
        }
        if input.isContentScrollable {
            return settle(state, settledAtOldestStepIndex: input.oldestLoadedStepIndex)
        }
        if input.isLocalExpandInFlight || input.isRemoteLoadInFlight {
            return ChatOpenScreenFillDecision(action: .wait, nextState: state)
        }

        let workingState: ChatOpenScreenFillState
        if let activeBefore = state.activeRemotePageBeforeStepIndex {
            if input.hasFailedBoundary || input.oldestLoadedStepIndex >= activeBefore {
                return settle(state)
            }
            workingState = ChatOpenScreenFillState(
                remotePagesFetched: state.remotePagesFetched,
                localRevealsUsed: state.localRevealsUsed,
                isSettled: false,
                activeRemotePageBeforeStepIndex: nil,
                settledAtOldestStepIndex: nil
            )
        } else {
            workingState = state
        }

        if input.hiddenLocalPrefixCount > 0
            && workingState.localRevealsUsed < ChatHistoryPagingConstants.maxOpenFillLocalReveals {
            return ChatOpenScreenFillDecision(
                action: .revealLocal,
                nextState: ChatOpenScreenFillState(
                    remotePagesFetched: workingState.remotePagesFetched,
                    localRevealsUsed: workingState.localRevealsUsed + 1,
                    isSettled: false,
                    activeRemotePageBeforeStepIndex: nil,
                    settledAtOldestStepIndex: nil
                )
            )
        }
        if input.bufferedCachedSteps > 0
            && workingState.localRevealsUsed < ChatHistoryPagingConstants.maxOpenFillLocalReveals {
            return ChatOpenScreenFillDecision(
                action: .revealCached,
                nextState: ChatOpenScreenFillState(
                    remotePagesFetched: workingState.remotePagesFetched,
                    localRevealsUsed: workingState.localRevealsUsed + 1,
                    isSettled: false,
                    activeRemotePageBeforeStepIndex: nil,
                    settledAtOldestStepIndex: nil
                )
            )
        }

        if !input.hasUnloadedServerHistoryPrefix || input.oldestLoadedStepIndex <= 0 {
            return settle(workingState, settledAtOldestStepIndex: input.oldestLoadedStepIndex)
        }
        if input.isConnecting && !input.canFetchFromServer {
            return ChatOpenScreenFillDecision(action: .wait, nextState: workingState)
        }
        if input.hasFailedBoundary || !input.canFetchFromServer {
            return settle(workingState)
        }
        if workingState.remotePagesFetched >= ChatHistoryPagingConstants.maxOpenFillPages {
            return settle(workingState)
        }

        return ChatOpenScreenFillDecision(
            action: .fetchRemotePage,
            nextState: ChatOpenScreenFillState(
                remotePagesFetched: workingState.remotePagesFetched + 1,
                localRevealsUsed: workingState.localRevealsUsed,
                isSettled: false,
                activeRemotePageBeforeStepIndex: input.oldestLoadedStepIndex,
                settledAtOldestStepIndex: nil
            )
        )
    }

    private static func settle(
        _ state: ChatOpenScreenFillState,
        settledAtOldestStepIndex: Int? = nil
    ) -> ChatOpenScreenFillDecision {
        ChatOpenScreenFillDecision(
            action: .settle,
            nextState: ChatOpenScreenFillState(
                remotePagesFetched: state.remotePagesFetched,
                localRevealsUsed: state.localRevealsUsed,
                isSettled: true,
                activeRemotePageBeforeStepIndex: nil,
                settledAtOldestStepIndex: settledAtOldestStepIndex
            )
        )
    }
}

/// Unit 1: Server absolute step indices. Never conflate with local display items or layout rows.
public struct StepWindowMetrics: Sendable, Equatable {
    /// Never cross a gap, an actionable step, or a readable message on a follow-up read.
    public static func processOnlyPrefix(_ steps: [CascadeStep], before: Int, remaining: Int) -> Int? {
        guard let start = steps.first?.stepIndex, start > 0, start < before,
              before - start <= remaining - 5, steps.count >= before - start else { return nil }
        for offset in 0..<(before - start) {
            let step = steps[offset]
            if step.stepIndex != start + offset || step.isWaitingForUser ||
                CascadeTimelineCompleteness.hasReadableBodyStep(step) { return nil }
        }
        return start
    }

    /// Mirrors KMP `ChatViewportHistory.expansion(windowSize, hiddenAtEdge)` so Swift-only
    /// paths and tests apply the exact same bounded doubling curve.
    public static func historyExpansion(windowSize: Int, hiddenAtEdge: Int) -> Int {
        let batch = min(50, max(15, windowSize / 2))
        var count = batch
        let ceiling = min(windowSize, hiddenAtEdge)
        while count < batch * 8 && count <= ceiling {
            count *= 2
        }
        return count
    }

    /// Only a known, continuous band of process steps can justify a larger request.
    public static func hiddenOlderEdge(_ steps: [CascadeStep], before: Int) -> Int {
        var hidden = 0
        for step in steps.prefix(200) {
            if step.stepIndex != before + hidden || step.isWaitingForUser
                || CascadeTimelineCompleteness.hasReadableBodyStep(step) { break }
            hidden += 1
        }
        return hidden
    }

    /// Counts contiguous process-only steps starting at `before`, walking through any contiguous
    /// prefetched range-cache prefix before continuing into loaded `steps`. Stops strictly at
    /// the first gap, waiting interaction, readable body step, or 200-step scan cap.
    public static func hiddenOlderEdge(
        _ steps: [CascadeStep],
        cachedByIndex: [Int: CascadeStep],
        before: Int
    ) -> Int {
        guard before >= 0 else { return 0 }
        let oldestLoaded = steps.first?.stepIndex
        if cachedByIndex.isEmpty || oldestLoaded == before {
            return hiddenOlderEdge(steps, before: before)
        }
        var hidden = 0
        while hidden < 200 {
            let expectedIndex = before + hidden
            if let oldest = oldestLoaded, expectedIndex >= oldest {
                let loadedOffset = expectedIndex - oldest
                guard loadedOffset < steps.count else { break }
                let step = steps[loadedOffset]
                if step.stepIndex != expectedIndex || step.isWaitingForUser
                    || CascadeTimelineCompleteness.hasReadableBodyStep(step) { break }
                hidden += 1
            } else {
                guard let cachedStep = cachedByIndex[expectedIndex] else { break }
                if cachedStep.stepIndex != expectedIndex || cachedStep.isWaitingForUser
                    || CascadeTimelineCompleteness.hasReadableBodyStep(cachedStep) { break }
                hidden += 1
            }
        }
        return hidden
    }

    /// Counts contiguous prefetched steps in `cachedByIndex` immediately bridging `[before, oldestLoaded)`.
    public static func contiguousCachedBridgeCount(
        _ steps: [CascadeStep],
        cachedByIndex: [Int: CascadeStep],
        before: Int
    ) -> Int {
        guard let oldestLoaded = steps.first?.stepIndex,
              before >= 0,
              before < oldestLoaded,
              !cachedByIndex.isEmpty else { return 0 }
        var idx = before
        while idx < oldestLoaded, let step = cachedByIndex[idx], step.stepIndex == idx {
            idx += 1
        }
        return idx == oldestLoaded ? (oldestLoaded - before) : 0
    }

    /// True when the initially loaded bounded tail starts after step 0 (`oldest > 0`) and contains
    /// only tool/thinking/process steps with no readable user prompt or assistant prose yet.
    public static func needsProcessOnlyInitialBackfill(_ steps: [CascadeStep]) -> Bool {
        guard let firstIndex = steps.first?.stepIndex, firstIndex > 0 else { return false }
        return !steps.contains(where: { CascadeTimelineCompleteness.hasReadableBodyStep($0) })
    }

    /// True when the constant-height top status slot should show an explicit, tappable
    /// "Earlier messages" capsule while idle (short/unscrollable lists or process-only tails
    /// where the user cannot scroll upward away from bottom to trigger scroll-based paging).
    public static func shouldOfferExplicitLoadEarlierPill(
        hasUnloadedServerHistoryPrefix: Bool,
        hasReadableBody: Bool,
        visibleDisplayItemCount: Int,
        isContentScrollable: Bool
    ) -> Bool {
        guard hasUnloadedServerHistoryPrefix else { return false }
        return !hasReadableBody || !isContentScrollable || visibleDisplayItemCount <= 2
    }


    /// Oldest server step index currently visible/loaded in the active timeline.
    public let oldestLoadedStepIndex: Int
    /// Oldest server step index contiguously covered in local cache (stopping at the first gap).
    public let oldestContiguousCachedStepIndex: Int
    /// Known total step count from summary/metadata (`0` if unknown).
    public let knownTotalStepCount: Int
    /// True when earlier server steps exist before `oldestLoadedStepIndex` (or `oldestContiguousCachedStepIndex`).
    public let hasUnloadedServerHistoryPrefix: Bool
    /// True ONLY when step 0 has been confirmed as the true beginning of history with no unconfirmed prefix.
    public let hasConfirmedBeginningOfHistory: Bool
    /// Any detected missing step intervals inside the loaded timeline (non-empty forbids `exhaustedEarliest`).
    public let missingGaps: [StepInterval]
    /// True when the active timeline currently holds at least one loaded step.
    public let loadedStepsNotEmpty: Bool

    public init(
        oldestLoadedStepIndex: Int,
        oldestContiguousCachedStepIndex: Int,
        knownTotalStepCount: Int = 0,
        hasUnloadedServerHistoryPrefix: Bool,
        hasConfirmedBeginningOfHistory: Bool? = nil,
        missingGaps: [StepInterval] = [],
        loadedStepsNotEmpty: Bool? = nil
    ) {
        let clampedOldest = max(0, oldestLoadedStepIndex)
        let clampedTotal = max(0, knownTotalStepCount)
        self.oldestLoadedStepIndex = clampedOldest
        self.oldestContiguousCachedStepIndex = max(0, min(clampedOldest, oldestContiguousCachedStepIndex))
        self.knownTotalStepCount = clampedTotal
        self.hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix
        self.missingGaps = missingGaps
        self.hasConfirmedBeginningOfHistory = hasConfirmedBeginningOfHistory
            ?? (clampedOldest == 0 && !hasUnloadedServerHistoryPrefix && clampedTotal > 0)
        self.loadedStepsNotEmpty = loadedStepsNotEmpty
            ?? (clampedTotal > 0 || clampedOldest > 0)
    }

    /// Exclusive upper bound of the next missing remote range immediately preceding the contiguous cache.
    public var nextRemoteGapEndExclusive: Int {
        oldestContiguousCachedStepIndex
    }

    /// Number of contiguous cached steps buffered above `oldestLoadedStepIndex` (available locally without network).
    public var bufferedCachedStepsAboveLoaded: Int {
        max(0, oldestLoadedStepIndex - oldestContiguousCachedStepIndex)
    }

    public var hasRemoteGapBeforeContiguousCache: Bool {
        hasUnloadedServerHistoryPrefix && nextRemoteGapEndExclusive > 0
    }
}

/// Unit 2: Local display-item window metrics (stopping at the first cache gap).
public struct LocalDisplayWindowMetrics: Sendable, Equatable {
    public let totalLocalDisplayItemCount: Int
    public let hiddenLocalPrefixItemCount: Int
    /// Estimated vertical height (pt) of contiguous cached-but-hidden local items before the first remote gap.
    public let estimatedHiddenPrefixHeightPts: Double

    public init(
        totalLocalDisplayItemCount: Int,
        hiddenLocalPrefixItemCount: Int,
        estimatedHiddenPrefixHeightPts: Double
    ) {
        self.totalLocalDisplayItemCount = max(0, totalLocalDisplayItemCount)
        self.hiddenLocalPrefixItemCount = max(0, hiddenLocalPrefixItemCount)
        self.estimatedHiddenPrefixHeightPts = max(0.0, estimatedHiddenPrefixHeightPts)
    }
}

/// Unit 3: Native screen viewport & scroll signals (excluding programmatic/bounce/compensation).
public struct ViewportScrollSignals: Sendable, Equatable {
    public let viewportHeightPts: Double
    /// Inset-adjusted distance from the top of the currently unfolded local list (`>= 0`; negative values represent overscroll pull).
    public let distanceToLocalTopPts: Double
    /// Smoothed upward velocity toward older history (`> 0` scrolling up toward older, `< 0` scrolling down toward latest).
    public let upwardVelocityPtsPerSec: Double
    public let isDragging: Bool
    public let isDecelerating: Bool
    public let isProgrammaticOrBottomSnap: Bool
    public let isPullToRefreshActive: Bool
    public let isOverscrollBouncing: Bool
    public let isPinnedToBottom: Bool
    public let hasSettledInitialScroll: Bool
    public let isPullingPastTopEdge: Bool
    /// True when the user has arrived at the top boundary (`distanceToLocalTopPts <= 4.0 && !isPinnedToBottom`).
    public let isAtTopBoundary: Bool

    public init(
        viewportHeightPts: Double,
        distanceToLocalTopPts: Double,
        upwardVelocityPtsPerSec: Double,
        isDragging: Bool = false,
        isDecelerating: Bool = false,
        isProgrammaticOrBottomSnap: Bool = false,
        isPullToRefreshActive: Bool = false,
        isOverscrollBouncing: Bool = false,
        isPinnedToBottom: Bool = false,
        hasSettledInitialScroll: Bool = true,
        isPullingPastTopEdge: Bool = false,
        isAtTopBoundary: Bool? = nil
    ) {
        self.viewportHeightPts = max(1.0, viewportHeightPts)
        self.distanceToLocalTopPts = distanceToLocalTopPts
        self.upwardVelocityPtsPerSec = upwardVelocityPtsPerSec
        self.isDragging = isDragging
        self.isDecelerating = isDecelerating
        self.isProgrammaticOrBottomSnap = isProgrammaticOrBottomSnap
        self.isPullToRefreshActive = isPullToRefreshActive
        self.isOverscrollBouncing = isOverscrollBouncing
        self.isPinnedToBottom = isPinnedToBottom
        self.hasSettledInitialScroll = hasSettledInitialScroll
        self.isPullingPastTopEdge = isPullingPastTopEdge
        self.isAtTopBoundary = isAtTopBoundary
            ?? ((distanceToLocalTopPts <= ChatHistoryPagingConstants.topBoundaryEpsilonPts && !isPinnedToBottom) || isPullingPastTopEdge)
    }
}

/// Isolation key scoping paging state, latency buckets, and stale-response rejection.
public struct ChatPagingScopeKey: Sendable, Hashable {
    public let accountKey: String
    public let channel: String
    public let hostId: String
    public let cascadeId: String
    public let connectionGeneration: Int64
    public let dataVersion: Int64

    public init(
        accountKey: String = "default",
        channel: String,
        hostId: String,
        cascadeId: String,
        connectionGeneration: Int64 = 0,
        dataVersion: Int64 = 0
    ) {
        self.accountKey = accountKey
        self.channel = channel
        self.hostId = hostId
        self.cascadeId = cascadeId
        self.connectionGeneration = connectionGeneration
        self.dataVersion = dataVersion
    }

    public var conversationKey: String {
        "\(accountKey)|\(channel)|\(hostId)|\(cascadeId)"
    }
}

/// Network, power, pressure, and session flags governing speculative vs explicit remote paging.
public struct ChatPagingEnvironmentState: Sendable, Equatable {
    public let networkTier: NetworkQualityTier
    public let adjacentPagePrefetchDepth: Int
    public let recommendedRemotePageSteps: Int
    public let isNetworkReachable: Bool
    public let isLowPowerMode: Bool
    public let isThermalThrottled: Bool
    public let isMemoryUnderPressure: Bool
    public let isCircuitBreakerOpen: Bool
    public let enableSpeculativePreload: Bool
    public let isCascadeStreaming: Bool
    public let isCloudSession: Bool
    public let isVerificationMode: Bool
    public let isAppInForeground: Bool
    public let isInitialStepsLoading: Bool
    public let isAwaitingHistoricalPrefix: Bool
    public let isPullRefreshing: Bool

    public init(
        networkTier: NetworkQualityTier = .excellentWiFi,
        adjacentPagePrefetchDepth: Int? = nil,
        recommendedRemotePageSteps: Int? = nil,
        isNetworkReachable: Bool = true,
        isLowPowerMode: Bool = false,
        isThermalThrottled: Bool = false,
        isMemoryUnderPressure: Bool = false,
        isCircuitBreakerOpen: Bool = false,
        enableSpeculativePreload: Bool = ConnectionPowerPolicy.enableSpeculativePreload,
        isCascadeStreaming: Bool = false,
        isCloudSession: Bool = false,
        isVerificationMode: Bool = false,
        isAppInForeground: Bool = true,
        isInitialStepsLoading: Bool = false,
        isAwaitingHistoricalPrefix: Bool = false,
        isPullRefreshing: Bool = false
    ) {
        let budget = NetworkQualityBudget.forTier(networkTier)
        self.networkTier = networkTier
        self.adjacentPagePrefetchDepth = adjacentPagePrefetchDepth ?? budget.adjacentPagePrefetchDepth
        self.recommendedRemotePageSteps = max(1, recommendedRemotePageSteps ?? budget.historyPageSteps)
        self.isNetworkReachable = isNetworkReachable
        self.isLowPowerMode = isLowPowerMode
        self.isThermalThrottled = isThermalThrottled
        self.isMemoryUnderPressure = isMemoryUnderPressure
        self.isCircuitBreakerOpen = isCircuitBreakerOpen
        self.enableSpeculativePreload = enableSpeculativePreload
        self.isCascadeStreaming = isCascadeStreaming
        self.isCloudSession = isCloudSession
        self.isVerificationMode = isVerificationMode
        self.isAppInForeground = isAppInForeground
        self.isInitialStepsLoading = isInitialStepsLoading
        self.isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix
        self.isPullRefreshing = isPullRefreshing
    }

    /// Effective max speculative lead pages: up to 2 on healthy excellent Wi-Fi, 1 on normal Wi-Fi / 5G, 0 on weak/pressure/guarded states.
    public var effectiveAdjacentPagePrefetchDepth: Int {
        guard isNetworkReachable,
              isAppInForeground,
              enableSpeculativePreload,
              !isLowPowerMode,
              !isThermalThrottled,
              !isMemoryUnderPressure,
              !isCircuitBreakerOpen,
              !isVerificationMode,
              !isCloudSession else {
            return 0
        }
        switch networkTier {
        case .excellentWiFi:
            return min(2, max(0, adjacentPagePrefetchDepth))
        case .normalWiFi, .cellular5G:
            return min(1, max(0, adjacentPagePrefetchDepth))
        case .weak, .veryWeak, .temporarilyUnreachable:
            return 0
        }
    }

    public var maxRenderedDisplayItems: Int {
        (isMemoryUnderPressure || isThermalThrottled || isLowPowerMode)
            ? ChatHistoryPagingConstants.pressuredMaxRenderedDisplayItems
            : ChatHistoryPagingConstants.defaultMaxRenderedDisplayItems
    }
}

public struct LocalExpandPlan: Sendable, Equatable {
    public let shouldExpand: Bool
    public let pageSize: Int
    public let targetHiddenPrefixCount: Int
    public let localThresholdPts: Double
    public let reason: String

    public init(
        shouldExpand: Bool,
        pageSize: Int,
        targetHiddenPrefixCount: Int,
        localThresholdPts: Double,
        reason: String
    ) {
        self.shouldExpand = shouldExpand
        self.pageSize = pageSize
        self.targetHiddenPrefixCount = targetHiddenPrefixCount
        self.localThresholdPts = localThresholdPts
        self.reason = reason
    }
}

public enum RemotePrefetchAction: String, Sendable, Equatable {
    case none = "NONE"
    case prefetchToCache = "PREFETCH_TO_CACHE"
    case explicitLoad = "EXPLICIT_LOAD"
    case adoptInFlightAsExplicit = "ADOPT_IN_FLIGHT_AS_EXPLICIT"
    case cancelSpeculative = "CANCEL_SPECULATIVE"
}

public struct RemotePrefetchPlan: Sendable, Equatable {
    public let action: RemotePrefetchAction
    public let targetRange: StepInterval?
    public let priority: ReadRequestPriority
    public let triggerSource: ChatHistoryTriggerSource
    public let remoteThresholdPts: Double
    public let distanceToRemoteGapPts: Double
    public let etaToLocalBoundaryMs: Int64?
    public let etaToRemoteGapMs: Int64?
    public let prepTimeEstimateMs: Int64
    public let reason: String

    public init(
        action: RemotePrefetchAction,
        targetRange: StepInterval?,
        priority: ReadRequestPriority,
        triggerSource: ChatHistoryTriggerSource,
        remoteThresholdPts: Double,
        distanceToRemoteGapPts: Double,
        etaToLocalBoundaryMs: Int64?,
        etaToRemoteGapMs: Int64?,
        prepTimeEstimateMs: Int64,
        reason: String
    ) {
        self.action = action
        self.targetRange = targetRange
        self.priority = priority
        self.triggerSource = triggerSource
        self.remoteThresholdPts = remoteThresholdPts
        self.distanceToRemoteGapPts = distanceToRemoteGapPts
        self.etaToLocalBoundaryMs = etaToLocalBoundaryMs
        self.etaToRemoteGapMs = etaToRemoteGapMs
        self.prepTimeEstimateMs = prepTimeEstimateMs
        self.reason = reason
    }
}

/// Unified history pagination top-slot phase mirrored 1:1 with KMP `HistoryPaginationPhase`.
public enum HistoryPaginationPhase: String, Sendable, Equatable, Hashable {
    case idle = "IDLE"
    case loadingLocalDelayed = "LOADING_LOCAL_DELAYED"
    case loadingRemote = "LOADING_REMOTE"
    case retryableError = "RETRYABLE_ERROR"
    case offlineCachedOnly = "OFFLINE_CACHED_ONLY"
    case exhaustedEarliest = "EXHAUSTED_EARLIEST"
}

/// Unified history pagination top-slot state mirrored 1:1 with KMP `HistoryPaginationTopState`.
/// Strictly isolated from initial chat loading (`isLoadingInitialChat`) and latest message sync (`isSyncingLatestSteps`).
public struct HistoryPaginationTopState: Sendable, Equatable, Hashable {
    public let phase: HistoryPaginationPhase
    public let isAtTopBoundary: Bool
    public let isSilentPrefetchInFlight: Bool
    public let isRemoteLoadInFlight: Bool
    public let wasPromotedFromSilentPrefetch: Bool
    public let isLocalExpandPending: Bool
    public let localExpandStartedAtMonotonicMs: Int64?
    public let activeRequestRange: StepInterval?
    public let failedBeforeStepIndex: Int?
    public let errorMessage: String?

    public init(
        phase: HistoryPaginationPhase = .idle,
        isAtTopBoundary: Bool = false,
        isSilentPrefetchInFlight: Bool = false,
        isRemoteLoadInFlight: Bool = false,
        wasPromotedFromSilentPrefetch: Bool = false,
        isLocalExpandPending: Bool = false,
        localExpandStartedAtMonotonicMs: Int64? = nil,
        activeRequestRange: StepInterval? = nil,
        failedBeforeStepIndex: Int? = nil,
        errorMessage: String? = nil
    ) {
        self.phase = phase
        self.isAtTopBoundary = isAtTopBoundary
        self.isSilentPrefetchInFlight = isSilentPrefetchInFlight
        self.isRemoteLoadInFlight = isRemoteLoadInFlight
        self.wasPromotedFromSilentPrefetch = wasPromotedFromSilentPrefetch
        self.isLocalExpandPending = isLocalExpandPending
        self.localExpandStartedAtMonotonicMs = localExpandStartedAtMonotonicMs
        self.activeRequestRange = activeRequestRange
        self.failedBeforeStepIndex = failedBeforeStepIndex
        self.errorMessage = errorMessage
    }

    public static let idle = HistoryPaginationTopState()

    public var shouldShowTopLoading: Bool {
        phase == .loadingLocalDelayed || phase == .loadingRemote
    }

    public var shouldShowRetry: Bool {
        phase == .retryableError
    }

    public var shouldShowOfflineNotice: Bool {
        phase == .offlineCachedOnly
    }

    public var shouldShowExhaustedEarliest: Bool {
        phase == .exhaustedEarliest
    }

    /// Strict guard: NEVER emit `exhaustedEarliest` when total is unknown with unconfirmed prefix,
    /// when paging failed, when any history gap exists, or when local/buffered prefix remains.
    public static func canEmitExhaustedEarliest(
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        failedBoundary: Int?
    ) -> Bool {
        guard localWindow.hiddenLocalPrefixItemCount <= 0,
              steps.bufferedCachedStepsAboveLoaded == 0,
              steps.oldestLoadedStepIndex == 0,
              steps.hasConfirmedBeginningOfHistory,
              steps.missingGaps.isEmpty,
              failedBoundary == nil,
              !steps.hasUnloadedServerHistoryPrefix else {
            return false
        }
        return steps.knownTotalStepCount > 0
            || (steps.hasConfirmedBeginningOfHistory && steps.loadedStepsNotEmpty)
    }

    /// Older messages exist, or nobody has confirmed yet that there are none. An empty conversation has nothing to say.
    static func canBeMoreOnTheComputer(_ steps: StepWindowMetrics) -> Bool {
        steps.hasUnloadedServerHistoryPrefix
            || !steps.missingGaps.isEmpty
            || (steps.loadedStepsNotEmpty && !steps.hasConfirmedBeginningOfHistory)
    }

    /// What stands on top while nothing loads and the phone has nothing older. Offline comes before a failure: another try
    /// could only fail again.
    public static func atRest(
        stored: HistoryPaginationTopState,
        failure: EarlierHistoryLoadFailure?,
        isOffline: Bool,
        saysBeginning: Bool,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics
    ) -> HistoryPaginationTopState {
        let canExhaust = canEmitExhaustedEarliest(
            steps: steps, localWindow: localWindow, failedBoundary: failure?.beforeStepIndex
        )
        if isOffline {
            if !canExhaust && canBeMoreOnTheComputer(steps) {
                return HistoryPaginationTopState(phase: .offlineCachedOnly, isAtTopBoundary: stored.isAtTopBoundary)
            }
            if stored.phase == .offlineCachedOnly { return stored }
        }
        if let failure {
            return HistoryPaginationTopState(
                phase: .retryableError,
                isAtTopBoundary: stored.isAtTopBoundary,
                failedBeforeStepIndex: failure.beforeStepIndex,
                errorMessage: failure.message
            )
        }
        if stored.phase == .retryableError {
            if let failedBefore = stored.failedBeforeStepIndex,
               steps.oldestLoadedStepIndex > 0,
               steps.oldestLoadedStepIndex < failedBefore {
                // Loaded floor already advanced past the failed boundary (e.g. live stream delivered a wider tail).
            } else {
                return stored
            }
        }
        if canExhaust && saysBeginning {
            return HistoryPaginationTopState(phase: .exhaustedEarliest, isAtTopBoundary: stored.isAtTopBoundary)
        }
        return HistoryPaginationTopState(
            phase: .idle,
            isAtTopBoundary: stored.isAtTopBoundary,
            isSilentPrefetchInFlight: stored.isSilentPrefetchInFlight
        )
    }

    /// Strict `> 150ms` threshold for delayed local expand loading (`<= 150ms` stays `.idle`).
    public static func shouldShowDelayedLocalLoading(
        startedAtMonotonicMs: Int64?,
        nowMonotonicMs: Int64,
        isAtTopBoundary: Bool
    ) -> Bool {
        guard isAtTopBoundary, let started = startedAtMonotonicMs else { return false }
        return (nowMonotonicMs - started) > ChatHistoryPagingConstants.localExpandLoadingDelayMs
    }

    public var legacyFeedbackState: ChatHistoryTopFeedbackState {
        switch phase {
        case .idle:
            return .none
        case .loadingLocalDelayed:
            return ChatHistoryTopFeedbackState(kind: .loadingLocalDelayed)
        case .loadingRemote:
            return ChatHistoryTopFeedbackState(kind: .loadingRemote)
        case .retryableError:
            return ChatHistoryTopFeedbackState(
                kind: .retryableError,
                failedBeforeStepIndex: failedBeforeStepIndex,
                errorMessage: errorMessage
            )
        case .offlineCachedOnly:
            return ChatHistoryTopFeedbackState(kind: .offlineCachedOnly)
        case .exhaustedEarliest:
            return ChatHistoryTopFeedbackState(kind: .endOfHistory)
        }
    }
}

/// Result of promoting an in-flight silent prefetch to user-waiting explicit demand (zero duplicate RPC).
public struct HistoryPrefetchPromotionResult: Sendable, Equatable {
    public let promoted: Bool
    public let cascadeId: String
    public let activeRange: StepInterval?
    public let topState: HistoryPaginationTopState

    public init(
        promoted: Bool,
        cascadeId: String,
        activeRange: StepInterval? = nil,
        topState: HistoryPaginationTopState = .idle
    ) {
        self.promoted = promoted
        self.cascadeId = cascadeId
        self.activeRange = activeRange
        self.topState = topState
    }
}

public enum ChatHistoryTopFeedbackKind: String, Sendable, Equatable {
    case none = "NONE"
    case loadingLocalDelayed = "LOADING_LOCAL_DELAYED"
    case loadingRemote = "LOADING_REMOTE"
    case retryableError = "RETRYABLE_ERROR"
    case offlineCachedOnly = "OFFLINE_CACHED_ONLY"
    case endOfHistory = "END_OF_HISTORY"
}

public struct ChatHistoryTopFeedbackState: Sendable, Equatable {
    public let kind: ChatHistoryTopFeedbackKind
    public let failedBeforeStepIndex: Int?
    public let errorMessage: String?

    public init(
        kind: ChatHistoryTopFeedbackKind,
        failedBeforeStepIndex: Int? = nil,
        errorMessage: String? = nil
    ) {
        self.kind = kind
        self.failedBeforeStepIndex = failedBeforeStepIndex
        self.errorMessage = errorMessage
    }

    public static let none = ChatHistoryTopFeedbackState(kind: .none)
}

public struct ChatHistoryPagingDecision: Sendable, Equatable {
    public let localExpandPlan: LocalExpandPlan
    public let remotePrefetchPlan: RemotePrefetchPlan
    public let topFeedbackState: ChatHistoryTopFeedbackState
    public let topState: HistoryPaginationTopState
    public let cancelSpeculativePrefetch: Bool
    public let cancelReason: String?

    public init(
        localExpandPlan: LocalExpandPlan,
        remotePrefetchPlan: RemotePrefetchPlan,
        topFeedbackState: ChatHistoryTopFeedbackState,
        topState: HistoryPaginationTopState = .idle,
        cancelSpeculativePrefetch: Bool,
        cancelReason: String?
    ) {
        self.localExpandPlan = localExpandPlan
        self.remotePrefetchPlan = remotePrefetchPlan
        self.topFeedbackState = topFeedbackState
        self.topState = topState
        self.cancelSpeculativePrefetch = cancelSpeculativePrefetch
        self.cancelReason = cancelReason
    }
}

/// Smoothed upward velocity estimator that strictly ignores programmatic scroll, auto-bottom-snap,
/// layout offset compensation, overscroll bounce, and pull-to-refresh.
public struct ChatScrollVelocitySmoother: Sendable, Equatable {
    private static let ewmaAlpha: Double = 0.35
    private static let maxSampleDeltaSeconds: Double = 0.25
    private static let minSampleDeltaSeconds: Double = 0.004
    private static let maxAbsVelocityPtsPerSec: Double = 12_000.0

    private var lastTimestampSeconds: Double?
    private var lastDistanceFromTopPts: Double?
    public private(set) var smoothedUpwardVelocityPtsPerSec: Double = 0.0

    public init() {}

    public mutating func reset() {
        lastTimestampSeconds = nil
        lastDistanceFromTopPts = nil
        smoothedUpwardVelocityPtsPerSec = 0.0
    }

    /// Feeds a new scroll offset sample and returns the smoothed upward velocity (pt/s).
    /// Positive = scrolling up toward older messages; negative = scrolling down toward latest.
    @discardableResult
    public mutating func recordSample(
        distanceFromTopPts: Double,
        timestampSeconds: Double,
        isProgrammaticOrCompensating: Bool,
        isPullToRefreshActive: Bool,
        isOverscrollBouncing: Bool
    ) -> Double {
        if isProgrammaticOrCompensating || isPullToRefreshActive || isOverscrollBouncing {
            // Re-anchor reference position without polluting velocity with synthetic jumps/bounce.
            lastTimestampSeconds = timestampSeconds
            lastDistanceFromTopPts = distanceFromTopPts
            if isProgrammaticOrCompensating || isPullToRefreshActive {
                smoothedUpwardVelocityPtsPerSec = 0.0
            }
            return smoothedUpwardVelocityPtsPerSec
        }

        defer {
            lastTimestampSeconds = timestampSeconds
            lastDistanceFromTopPts = distanceFromTopPts
        }

        guard let prevTs = lastTimestampSeconds,
              let prevDist = lastDistanceFromTopPts else {
            return smoothedUpwardVelocityPtsPerSec
        }
        let dt = timestampSeconds - prevTs
        if dt <= 0 || dt > Self.maxSampleDeltaSeconds {
            smoothedUpwardVelocityPtsPerSec = 0.0
            return 0.0
        }
        guard dt >= Self.minSampleDeltaSeconds else {
            return smoothedUpwardVelocityPtsPerSec
        }
        let rawVelocity = -(distanceFromTopPts - prevDist) / dt
        let clamped = min(Self.maxAbsVelocityPtsPerSec, max(-Self.maxAbsVelocityPtsPerSec, rawVelocity))
        if abs(smoothedUpwardVelocityPtsPerSec) < 0.001 {
            smoothedUpwardVelocityPtsPerSec = clamped
        } else {
            smoothedUpwardVelocityPtsPerSec = Self.ewmaAlpha * clamped + (1.0 - Self.ewmaAlpha) * smoothedUpwardVelocityPtsPerSec
        }
        return smoothedUpwardVelocityPtsPerSec
    }
}

/// Coarse quantized scroll state so native views only notify the paging policy when direction,
/// distance band, velocity tier, or boundary state actually transitions (zero per-frame spam).
public struct ChatScrollQuantizedKey: Sendable, Equatable {
    public enum Direction: Int, Sendable, Equatable {
        case idle = 0
        case upward = 1
        case downward = -1
    }

    public enum VelocityTier: Int, Sendable, Equatable {
        case stationary = 0
        case slow = 1
        case normal = 2
        case fast = 3
        case fastReversal = -1
    }

    public let distanceBand: Int
    public let direction: Direction
    public let velocityTier: VelocityTier
    public let isPullingPastTop: Bool
    public let isDragging: Bool
    public let isDecelerating: Bool
    public let hiddenPrefixCount: Int
    public let oldestLoadedStepIndex: Int

    public static func quantize(
        signals: ViewportScrollSignals,
        hiddenPrefixCount: Int,
        oldestLoadedStepIndex: Int
    ) -> ChatScrollQuantizedKey {
        let h = max(1.0, signals.viewportHeightPts)
        let ratio = max(0.0, signals.distanceToLocalTopPts) / h
        let band: Int
        if signals.distanceToLocalTopPts <= 4.0 {
            band = 0
        } else if ratio <= 0.25 {
            band = 1
        } else if ratio <= 0.75 {
            band = 2
        } else if ratio <= 1.5 {
            band = 3
        } else if ratio <= 2.5 {
            band = 4
        } else if ratio <= 4.0 {
            band = 5
        } else {
            band = 6
        }

        let v = signals.upwardVelocityPtsPerSec
        let direction: Direction
        if v >= ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec {
            direction = .upward
        } else if v <= -ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec {
            direction = .downward
        } else {
            direction = .idle
        }

        let tier: VelocityTier
        if v <= ChatHistoryPagingConstants.fastDownwardReversalVelocityPtsPerSec {
            tier = .fastReversal
        } else if v < ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec {
            tier = .stationary
        } else if v <= ChatHistoryPagingConstants.slowVelocityThresholdPtsPerSec {
            tier = .slow
        } else if v < ChatHistoryPagingConstants.normalVelocityThresholdPtsPerSec {
            tier = .normal
        } else {
            tier = .fast
        }

        return ChatScrollQuantizedKey(
            distanceBand: band,
            direction: direction,
            velocityTier: tier,
            isPullingPastTop: signals.isPullingPastTopEdge,
            isDragging: signals.isDragging,
            isDecelerating: signals.isDecelerating,
            hiddenPrefixCount: hiddenPrefixCount,
            oldestLoadedStepIndex: oldestLoadedStepIndex
        )
    }
}

/// Per-`(channel, hostId, networkTier)` P90 latency tracker for history page preparation.
/// Separates success latency samples from failure/cancel statistics and uses conservative cold defaults.
public final class ChatHistoryLatencyTracker: @unchecked Sendable {
    public struct BucketKey: Sendable, Hashable {
        public let channel: String
        public let hostId: String
        public let networkTier: NetworkQualityTier

        public init(channel: String, hostId: String, networkTier: NetworkQualityTier) {
            self.channel = channel
            self.hostId = hostId
            self.networkTier = networkTier
        }
    }

    public struct BucketStats: Sendable, Equatable {
        public var successNetworkMsSamples: [Int64] = []
        public var decodeMergeMsSamples: [Int64] = []
        public var layoutPrepMsSamples: [Int64] = []
        public var failureCount: Int = 0
        public var cancelCount: Int = 0
    }

    private static let maxSamplesPerBucket: Int = 24
    private static let maxTrackedBuckets: Int = 64

    private let lock = NSLock()
    private var buckets: [BucketKey: BucketStats] = [:]
    private var bucketAccessOrder: [BucketKey] = []

    public init() {}

    public func recordSuccess(
        channel: String,
        hostId: String,
        networkTier: NetworkQualityTier,
        networkMs: Int64,
        decodeMergeMs: Int64 = ChatHistoryPagingConstants.defaultDecodeMergePrepMs,
        layoutPrepMs: Int64 = ChatHistoryPagingConstants.defaultLayoutPrepMs
    ) {
        let key = BucketKey(channel: channel, hostId: hostId, networkTier: networkTier)
        let clampedNet = max(1, min(networkMs, 30_000))
        let clampedDecode = max(0, min(decodeMergeMs, 5_000))
        let clampedLayout = max(0, min(layoutPrepMs, 5_000))
        lock.lock()
        defer { lock.unlock() }
        var stats = buckets[key] ?? BucketStats()
        Self.appendBounded(&stats.successNetworkMsSamples, value: clampedNet)
        Self.appendBounded(&stats.decodeMergeMsSamples, value: clampedDecode)
        Self.appendBounded(&stats.layoutPrepMsSamples, value: clampedLayout)
        buckets[key] = stats
        touchBucketLocked(key)
    }

    public func recordFailure(channel: String, hostId: String, networkTier: NetworkQualityTier) {
        let key = BucketKey(channel: channel, hostId: hostId, networkTier: networkTier)
        lock.lock()
        defer { lock.unlock() }
        var stats = buckets[key] ?? BucketStats()
        stats.failureCount += 1
        buckets[key] = stats
        touchBucketLocked(key)
    }

    public func recordCancel(channel: String, hostId: String, networkTier: NetworkQualityTier) {
        let key = BucketKey(channel: channel, hostId: hostId, networkTier: networkTier)
        lock.lock()
        defer { lock.unlock() }
        var stats = buckets[key] ?? BucketStats()
        stats.cancelCount += 1
        buckets[key] = stats
        touchBucketLocked(key)
    }

    public func statsSnapshot(channel: String, hostId: String, networkTier: NetworkQualityTier) -> BucketStats {
        let key = BucketKey(channel: channel, hostId: hostId, networkTier: networkTier)
        lock.lock()
        defer { lock.unlock() }
        return buckets[key] ?? BucketStats()
    }

    /// Returns total estimated preparation time in ms:
    /// `p90(network) + p90(decode/merge) + p90(layout) + safetyMarginMs`.
    public func estimatedPrepTimeMs(
        channel: String,
        hostId: String,
        networkTier: NetworkQualityTier
    ) -> Int64 {
        let key = BucketKey(channel: channel, hostId: hostId, networkTier: networkTier)
        lock.lock()
        let stats = buckets[key]
        lock.unlock()

        let networkP90 = stats.flatMap { Self.p90($0.successNetworkMsSamples) }
            ?? Self.conservativeDefaultNetworkMs(channel: channel, networkTier: networkTier)
        let decodeP90 = stats.flatMap { Self.p90($0.decodeMergeMsSamples) }
            ?? ChatHistoryPagingConstants.defaultDecodeMergePrepMs
        let layoutP90 = stats.flatMap { Self.p90($0.layoutPrepMsSamples) }
            ?? ChatHistoryPagingConstants.defaultLayoutPrepMs
        return networkP90 + decodeP90 + layoutP90 + ChatHistoryPagingConstants.safetyMarginMs
    }

    public static func conservativeDefaultNetworkMs(
        channel: String,
        networkTier: NetworkQualityTier
    ) -> Int64 {
        let isRelay = channel.lowercased().contains("relay") || channel.lowercased().contains("cloud")
        switch networkTier {
        case .excellentWiFi:
            return isRelay ? 1_200 : 280
        case .normalWiFi:
            return isRelay ? 1_800 : 520
        case .cellular5G:
            return isRelay ? 2_200 : 850
        case .weak:
            return isRelay ? 2_400 : 1_600
        case .veryWeak, .temporarilyUnreachable:
            return isRelay ? 3_500 : 2_500
        }
    }

    public static func p90(_ samples: [Int64]) -> Int64? {
        guard !samples.isEmpty else { return nil }
        let sorted = samples.sorted()
        let rank = Int(ceil(0.9 * Double(sorted.count))) - 1
        let idx = max(0, min(sorted.count - 1, rank))
        return sorted[idx]
    }

    private static func appendBounded(_ array: inout [Int64], value: Int64) {
        if array.count >= maxSamplesPerBucket {
            array.removeFirst()
        }
        array.append(value)
    }

    private func touchBucketLocked(_ key: BucketKey) {
        bucketAccessOrder.removeAll { $0 == key }
        bucketAccessOrder.append(key)
        if bucketAccessOrder.count > Self.maxTrackedBuckets {
            let evicted = bucketAccessOrder.removeFirst()
            buckets.removeValue(forKey: evicted)
        }
    }
}

/// Lightweight instrumentation counters for scroll-pagination benchmarks & tests (zero UX overhead).
public final class ChatHistoryScrollInstrumentation: @unchecked Sendable {
    public struct Snapshot: Sendable, Equatable {
        public let firstTriggerTopDistancePts: Double?
        public let localExpandTriggerCount: Int
        public let localPrepLatenciesMs: [Double]
        public let anchorDriftsPts: [Double]
        public let maxAnchorDriftPts: Double
        public let topStallCount: Int
        public let totalTopStallDurationMs: Double
        public let remotePrefetchStartedCount: Int
        public let remotePrefetchHitCount: Int
        public let remotePrefetchCancelledCount: Int
        public let remotePrefetchWastedBytes: Int64
        public let remoteExplicitLoadCount: Int
        public let coalescedInFlightHitCount: Int
    }

    private static let maxRingSamples: Int = 64
    private let lock = NSLock()
    private var firstTriggerTopDistancePts: Double?
    private var localExpandTriggerCount: Int = 0
    private var localPrepLatenciesMs: [Double] = []
    private var anchorDriftsPts: [Double] = []
    private var maxAnchorDriftPts: Double = 0.0
    private var topStallCount: Int = 0
    private var totalTopStallDurationMs: Double = 0.0
    private var activeTopStallStartedMs: Int64?
    private var remotePrefetchStartedCount: Int = 0
    private var remotePrefetchHitCount: Int = 0
    private var remotePrefetchCancelledCount: Int = 0
    private var remotePrefetchWastedBytes: Int64 = 0
    private var remoteExplicitLoadCount: Int = 0
    private var coalescedInFlightHitCount: Int = 0

    public init() {}

    public func reset() {
        lock.lock()
        defer { lock.unlock() }
        firstTriggerTopDistancePts = nil
        localExpandTriggerCount = 0
        localPrepLatenciesMs.removeAll()
        anchorDriftsPts.removeAll()
        maxAnchorDriftPts = 0.0
        topStallCount = 0
        totalTopStallDurationMs = 0.0
        activeTopStallStartedMs = nil
        remotePrefetchStartedCount = 0
        remotePrefetchHitCount = 0
        remotePrefetchCancelledCount = 0
        remotePrefetchWastedBytes = 0
        remoteExplicitLoadCount = 0
        coalescedInFlightHitCount = 0
    }

    public func recordLocalExpandTriggered(distanceFromTopPts: Double) {
        lock.lock()
        defer { lock.unlock() }
        if firstTriggerTopDistancePts == nil {
            firstTriggerTopDistancePts = distanceFromTopPts
        }
        localExpandTriggerCount += 1
    }

    public func recordLocalPrepLatency(ms: Double) {
        guard ms >= 0 else { return }
        lock.lock()
        defer { lock.unlock() }
        if localPrepLatenciesMs.count >= Self.maxRingSamples {
            localPrepLatenciesMs.removeFirst()
        }
        localPrepLatenciesMs.append(ms)
    }

    public func recordAnchorDrift(pts: Double) {
        let absDrift = abs(pts)
        lock.lock()
        defer { lock.unlock() }
        if anchorDriftsPts.count >= Self.maxRingSamples {
            anchorDriftsPts.removeFirst()
        }
        anchorDriftsPts.append(absDrift)
        if absDrift > maxAnchorDriftPts {
            maxAnchorDriftPts = absDrift
        }
    }

    public func beginTopStallIfNeeded(nowMs: Int64) {
        lock.lock()
        defer { lock.unlock() }
        if activeTopStallStartedMs == nil {
            activeTopStallStartedMs = nowMs
            topStallCount += 1
        }
    }

    public func endTopStallIfActive(nowMs: Int64) {
        lock.lock()
        defer { lock.unlock() }
        guard let started = activeTopStallStartedMs else { return }
        activeTopStallStartedMs = nil
        if nowMs >= started {
            totalTopStallDurationMs += Double(nowMs - started)
        }
    }

    public func recordRemotePrefetchStarted() {
        lock.lock()
        defer { lock.unlock() }
        remotePrefetchStartedCount += 1
    }

    public func recordRemotePrefetchHit() {
        lock.lock()
        defer { lock.unlock() }
        remotePrefetchHitCount += 1
    }

    public func recordRemotePrefetchCancelled(wastedBytes: Int64 = 0) {
        lock.lock()
        defer { lock.unlock() }
        remotePrefetchCancelledCount += 1
        if wastedBytes > 0 {
            remotePrefetchWastedBytes += wastedBytes
        }
    }

    public func recordRemotePrefetchAbandoned(wastedBytes: Int64) {
        guard wastedBytes > 0 else { return }
        lock.lock()
        defer { lock.unlock() }
        remotePrefetchWastedBytes += wastedBytes
    }

    public func recordRemoteExplicitLoad() {
        lock.lock()
        defer { lock.unlock() }
        remoteExplicitLoadCount += 1
    }

    public func recordCoalescedInFlightHit() {
        lock.lock()
        defer { lock.unlock() }
        coalescedInFlightHitCount += 1
    }

    public func snapshot() -> Snapshot {
        lock.lock()
        defer { lock.unlock() }
        return Snapshot(
            firstTriggerTopDistancePts: firstTriggerTopDistancePts,
            localExpandTriggerCount: localExpandTriggerCount,
            localPrepLatenciesMs: localPrepLatenciesMs,
            anchorDriftsPts: anchorDriftsPts,
            maxAnchorDriftPts: maxAnchorDriftPts,
            topStallCount: topStallCount,
            totalTopStallDurationMs: totalTopStallDurationMs,
            remotePrefetchStartedCount: remotePrefetchStartedCount,
            remotePrefetchHitCount: remotePrefetchHitCount,
            remotePrefetchCancelledCount: remotePrefetchCancelledCount,
            remotePrefetchWastedBytes: remotePrefetchWastedBytes,
            remoteExplicitLoadCount: remoteExplicitLoadCount,
            coalescedInFlightHitCount: coalescedInFlightHitCount
        )
    }
}

/// Deterministic, monotonic-clock shared paging & prefetch state machine mirrored 1:1 from KMP
/// `ChatHistoryScrollPagingEngine`.
///
/// Enforces:
/// - Pure-local expansion completely decoupled from `isLoadingSteps`, dragging/deceleration, and network.
/// - Remote speculative prefetch allowed while `hiddenPrefixCount > 0` when ETA to remote gap warrants it.
/// - Single unified decision path across `POST_ENTRY_IDLE`, `SCROLL_PROGRESS`, and `EXPLICIT_TOP_OR_RETRY`.
/// - Max 1-page lead budget (`effectiveAdjacentPagePrefetchDepth`), no auto-loop on page arrival.
/// - Hysteresis (`1.35x`), zero-velocity safety (`1.0 pt/s`), fast downward reversal cancel (`<= -900 pt/s`).
/// - Failed-boundary pause until explicit retry, data version change, or recovery.
public final class ChatHistoryScrollPagingEngine: @unchecked Sendable {
    private struct ConversationPagingState {
        var lastScopeKey: ChatPagingScopeKey
        var idlePrefetchConsumed: Bool = false
        var idlePrefetchCount: Int = 0
        var remotePrefetchHysteresisArmed: Bool = true
        /// Tracks the `oldestLoadedStepIndex` at which the last speculative prefetch was issued
        /// so arriving pages or list growth NEVER auto-trigger a sweep without forward user progress.
        var lastSpeculativeAnchorLoadedStepIndex: Int?
        var inFlightSpeculativeRange: StepInterval?
        var inFlightExplicitRange: StepInterval?
        var inFlightSpeculativePromotedToUserWaiting: Bool = false
        var isAtTopBoundary: Bool = false
        var isLocalExpandPending: Bool = false
        var localExpandStartedAtMonotonicMs: Int64?
        var failedBeforeStepIndex: Int?
        var failureMessage: String?
        /// Unconsumed speculative prefetched range (for hit/waste telemetry).
        var unconsumedPrefetchedRange: StepInterval?
        var unconsumedPrefetchedBytes: Int64 = 0
        var currentTopState: HistoryPaginationTopState = .idle
        var lastStepsMetrics: StepWindowMetrics?
        var lastLocalWindowMetrics: LocalDisplayWindowMetrics?
        var lastIsNetworkReachable: Bool = true
    }

    private let lock = NSLock()
    private let monotonicClockMs: @Sendable () -> Int64
    public let latencyTracker: ChatHistoryLatencyTracker
    public let instrumentation: ChatHistoryScrollInstrumentation
    private var statesByConversationKey: [String: ConversationPagingState] = [:]

    public init(
        monotonicClockMs: @escaping @Sendable () -> Int64 = ReadRequestCoordinator.defaultMonotonicClockMs,
        latencyTracker: ChatHistoryLatencyTracker = ChatHistoryLatencyTracker(),
        instrumentation: ChatHistoryScrollInstrumentation = ChatHistoryScrollInstrumentation()
    ) {
        self.monotonicClockMs = monotonicClockMs
        self.latencyTracker = latencyTracker
        self.instrumentation = instrumentation
    }

    /// Computes the velocity-aware local expand threshold in points for viewport height `H`.
    public static func localExpandThresholdPts(
        viewportHeightPts: Double,
        upwardVelocityPtsPerSec: Double
    ) -> Double {
        let h = max(1.0, viewportHeightPts)
        let v = max(0.0, upwardVelocityPtsPerSec)
        let multiplier: Double
        if v <= ChatHistoryPagingConstants.slowVelocityThresholdPtsPerSec {
            multiplier = ChatHistoryPagingConstants.localSlowThresholdMultiplier
        } else if v < ChatHistoryPagingConstants.normalVelocityThresholdPtsPerSec {
            multiplier = ChatHistoryPagingConstants.localNormalThresholdMultiplier
        } else {
            multiplier = min(
                ChatHistoryPagingConstants.localFastMaxMultiplier,
                max(ChatHistoryPagingConstants.localFastMinMultiplier, ChatHistoryPagingConstants.localFastThresholdMultiplier)
            )
        }
        return max(ChatHistoryPagingConstants.localMinThresholdPts, h * multiplier)
    }

    /// Computes the ETA-based remote prefetch distance threshold:
    /// `clamp(upwardVelocity * prepTimeSec, 0.75 * H, 4.0 * H)`.
    public static func remotePrefetchThresholdPts(
        viewportHeightPts: Double,
        upwardVelocityPtsPerSec: Double,
        prepTimeEstimateMs: Int64
    ) -> Double {
        let h = max(1.0, viewportHeightPts)
        let minT = h * ChatHistoryPagingConstants.remoteMinThresholdMultiplier
        let maxT = h * ChatHistoryPagingConstants.remoteMaxThresholdMultiplier
        let prepSec = max(0.0, Double(prepTimeEstimateMs) / 1_000.0)
        let raw = max(0.0, upwardVelocityPtsPerSec) * prepSec
        return min(maxT, max(minT, raw))
    }

    /// Evaluates both local window expansion and remote prefetch/explicit-load decisions for a quantized update.
    public func evaluate(
        scope: ChatPagingScopeKey,
        viewport: ViewportScrollSignals,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        triggerSource: ChatHistoryTriggerSource = .scrollProgress,
        localPageSize: Int = ChatHistoryPagingConstants.defaultLocalPageItems
    ) -> ChatHistoryPagingDecision {
        lock.lock()
        var state = ensureStateLocked(for: scope)

        // Reset failure boundary if data version moved or loaded boundary advanced past it.
        if let failedIdx = state.failedBeforeStepIndex,
           failedIdx != steps.nextRemoteGapEndExclusive {
            state.failedBeforeStepIndex = nil
            state.failureMessage = nil
        }

        // If the user has advanced past the previous speculative anchor, re-arm the 1-page speculative slot.
        if let prevAnchor = state.lastSpeculativeAnchorLoadedStepIndex,
           steps.oldestLoadedStepIndex < prevAnchor {
            state.lastSpeculativeAnchorLoadedStepIndex = nil
            state.remotePrefetchHysteresisArmed = true
        }

        let safeLocalPageSize = max(1, localPageSize)
        let localThreshold = Self.localExpandThresholdPts(
            viewportHeightPts: viewport.viewportHeightPts,
            upwardVelocityPtsPerSec: viewport.upwardVelocityPtsPerSec
        )

        // 1. Evaluate PURE-LOCAL expansion (NEVER blocked by isInitialStepsLoading / network / drag / deceleration).
        let localPlan: LocalExpandPlan = {
            guard localWindow.hiddenLocalPrefixItemCount > 0 else {
                return LocalExpandPlan(
                    shouldExpand: false,
                    pageSize: safeLocalPageSize,
                    targetHiddenPrefixCount: 0,
                    localThresholdPts: localThreshold,
                    reason: "no-hidden-local-prefix"
                )
            }
            if triggerSource == .explicitTopOrRetry {
                let targetHidden = max(0, localWindow.hiddenLocalPrefixItemCount - safeLocalPageSize)
                return LocalExpandPlan(
                    shouldExpand: true,
                    pageSize: safeLocalPageSize,
                    targetHiddenPrefixCount: targetHidden,
                    localThresholdPts: localThreshold,
                    reason: "explicit-local-expand"
                )
            }
            guard viewport.hasSettledInitialScroll,
                  !viewport.isProgrammaticOrBottomSnap,
                  !viewport.isPullToRefreshActive,
                  !env.isPullRefreshing else {
                return LocalExpandPlan(
                    shouldExpand: false,
                    pageSize: safeLocalPageSize,
                    targetHiddenPrefixCount: localWindow.hiddenLocalPrefixItemCount,
                    localThresholdPts: localThreshold,
                    reason: "suppressed-cold-or-programmatic"
                )
            }
            let canTriggerWhenPinned = viewport.isPullingPastTopEdge
            if viewport.isPinnedToBottom && !canTriggerWhenPinned {
                return LocalExpandPlan(
                    shouldExpand: false,
                    pageSize: safeLocalPageSize,
                    targetHiddenPrefixCount: localWindow.hiddenLocalPrefixItemCount,
                    localThresholdPts: localThreshold,
                    reason: "pinned-to-bottom"
                )
            }
            // Allow near-edge low-speed drag or velocity-aware threshold while approaching top.
            let nearTopEdge = viewport.distanceToLocalTopPts <= max(160.0, viewport.viewportHeightPts * 0.5)
            let movingDownwardFast = viewport.upwardVelocityPtsPerSec <= ChatHistoryPagingConstants.fastDownwardReversalVelocityPtsPerSec
            let withinThreshold = viewport.distanceToLocalTopPts <= localThreshold
            let shouldExpandLocal: Bool
            let reason: String
            if viewport.isPullingPastTopEdge {
                shouldExpandLocal = true
                reason = "pull-past-top-local-expand"
            } else if movingDownwardFast {
                shouldExpandLocal = false
                reason = "fast-downward-reversal"
            } else if withinThreshold && (viewport.upwardVelocityPtsPerSec >= ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec || nearTopEdge) {
                shouldExpandLocal = true
                reason = viewport.upwardVelocityPtsPerSec >= ChatHistoryPagingConstants.normalVelocityThresholdPtsPerSec
                    ? "fast-upward-local-expand"
                    : (nearTopEdge ? "near-edge-local-expand" : "velocity-local-expand")
            } else {
                shouldExpandLocal = false
                reason = "outside-local-threshold"
            }
            let targetHidden = shouldExpandLocal
                ? max(0, localWindow.hiddenLocalPrefixItemCount - safeLocalPageSize)
                : localWindow.hiddenLocalPrefixItemCount
            return LocalExpandPlan(
                shouldExpand: shouldExpandLocal,
                pageSize: safeLocalPageSize,
                targetHiddenPrefixCount: targetHidden,
                localThresholdPts: localThreshold,
                reason: reason
            )
        }()

        // 2. Compute ETA metrics & remote threshold.
        let prepTimeMs = latencyTracker.estimatedPrepTimeMs(
            channel: scope.channel,
            hostId: scope.hostId,
            networkTier: env.networkTier
        )
        let remoteThreshold = Self.remotePrefetchThresholdPts(
            viewportHeightPts: viewport.viewportHeightPts,
            upwardVelocityPtsPerSec: viewport.upwardVelocityPtsPerSec,
            prepTimeEstimateMs: prepTimeMs
        )
        let hysteresisExitThreshold = remoteThreshold * ChatHistoryPagingConstants.hysteresisExitMultiplier
        let clampedLocalTop = max(0.0, viewport.distanceToLocalTopPts)
        let distanceToRemoteGap = clampedLocalTop + localWindow.estimatedHiddenPrefixHeightPts

        let etaToLocalMs: Int64? = {
            guard viewport.upwardVelocityPtsPerSec >= ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec else {
                return nil
            }
            return Int64(((clampedLocalTop / viewport.upwardVelocityPtsPerSec) * 1_000.0).rounded())
        }()
        let etaToRemoteGapMs: Int64? = {
            guard viewport.upwardVelocityPtsPerSec >= ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec else {
                return nil
            }
            return Int64(((distanceToRemoteGap / viewport.upwardVelocityPtsPerSec) * 1_000.0).rounded())
        }()

        // Re-arm hysteresis once user scrolls clearly outside the exit threshold.
        if distanceToRemoteGap > hysteresisExitThreshold {
            state.remotePrefetchHysteresisArmed = true
        }

        // 3. Fast downward reversal cancels in-flight speculative prefetch (preserves explicit P1 tasks).
        let shouldCancelSpeculative = viewport.upwardVelocityPtsPerSec <= ChatHistoryPagingConstants.fastDownwardReversalVelocityPtsPerSec
            && state.inFlightSpeculativeRange != nil
        if shouldCancelSpeculative {
            state.remotePrefetchHysteresisArmed = true
        }

        state.isAtTopBoundary = viewport.isAtTopBoundary
        state.lastStepsMetrics = steps
        state.lastLocalWindowMetrics = localWindow
        state.lastIsNetworkReachable = env.isNetworkReachable
        let nowMs = monotonicClockMs()

        // 4. Target remote range immediately preceding the contiguous cache floor (Unit 1: Server Step Indices).
        let remotePageSteps = max(1, env.recommendedRemotePageSteps)
        let nextRemoteRange: StepInterval? = {
            guard steps.hasRemoteGapBeforeContiguousCache else { return nil }
            let endExclusive = steps.nextRemoteGapEndExclusive
            let startInclusive = max(0, endExclusive - remotePageSteps)
            guard endExclusive > startInclusive else { return nil }
            return StepInterval(startInclusive: startInclusive, endExclusive: endExclusive)
        }()

        let isFailedAtCurrentBoundary: Bool = {
            guard let failedIdx = state.failedBeforeStepIndex else { return false }
            return failedIdx == steps.nextRemoteGapEndExclusive
        }()

        // 5. Evaluate unified REMOTE decision across all 3 trigger sources.
        let remotePlan: RemotePrefetchPlan = {
            if shouldCancelSpeculative {
                return RemotePrefetchPlan(
                    action: .cancelSpeculative,
                    targetRange: state.inFlightSpeculativeRange,
                    priority: .p3Preload,
                    triggerSource: triggerSource,
                    remoteThresholdPts: remoteThreshold,
                    distanceToRemoteGapPts: distanceToRemoteGap,
                    etaToLocalBoundaryMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeEstimateMs: prepTimeMs,
                    reason: "fast-downward-reversal-cancel"
                )
            }

            // Explicit top reach / manual retry: works online even when speculative prefetch is OFF (cellular/weak/low-power).
            if triggerSource == .explicitTopOrRetry {
                // Reuse any already in-flight silent prefetch instead of launching a duplicate RPC.
                if let inFlightSpec = state.inFlightSpeculativeRange {
                    state.inFlightExplicitRange = inFlightSpec
                    state.inFlightSpeculativeRange = nil
                    state.inFlightSpeculativePromotedToUserWaiting = true
                    state.failedBeforeStepIndex = nil
                    state.failureMessage = nil
                    instrumentation.recordCoalescedInFlightHit()
                    return RemotePrefetchPlan(
                        action: .adoptInFlightAsExplicit,
                        targetRange: inFlightSpec,
                        priority: .p1ActiveChat,
                        triggerSource: .explicitTopOrRetry,
                        remoteThresholdPts: remoteThreshold,
                        distanceToRemoteGapPts: distanceToRemoteGap,
                        etaToLocalBoundaryMs: etaToLocalMs,
                        etaToRemoteGapMs: etaToRemoteGapMs,
                        prepTimeEstimateMs: prepTimeMs,
                        reason: "promote-in-flight-prefetch-explicit"
                    )
                }
                guard !env.isCloudSession else {
                    return Self.noRemotePlan(
                        triggerSource: triggerSource,
                        remoteThreshold: remoteThreshold,
                        distanceToRemoteGap: distanceToRemoteGap,
                        etaToLocalMs: etaToLocalMs,
                        etaToRemoteGapMs: etaToRemoteGapMs,
                        prepTimeMs: prepTimeMs,
                        reason: "cloud-session-unsupported"
                    )
                }
                guard env.isNetworkReachable else {
                    return Self.noRemotePlan(
                        triggerSource: triggerSource,
                        remoteThreshold: remoteThreshold,
                        distanceToRemoteGap: distanceToRemoteGap,
                        etaToLocalMs: etaToLocalMs,
                        etaToRemoteGapMs: etaToRemoteGapMs,
                        prepTimeMs: prepTimeMs,
                        reason: "offline"
                    )
                }
                guard let range = nextRemoteRange else {
                    return Self.noRemotePlan(
                        triggerSource: triggerSource,
                        remoteThreshold: remoteThreshold,
                        distanceToRemoteGap: distanceToRemoteGap,
                        etaToLocalMs: etaToLocalMs,
                        etaToRemoteGapMs: etaToRemoteGapMs,
                        prepTimeMs: prepTimeMs,
                        reason: "no-remote-gap"
                    )
                }
                // Explicit retry clears any paused failure at this boundary.
                state.failedBeforeStepIndex = nil
                state.failureMessage = nil
                return RemotePrefetchPlan(
                    action: .explicitLoad,
                    targetRange: range,
                    priority: .p1ActiveChat,
                    triggerSource: .explicitTopOrRetry,
                    remoteThresholdPts: remoteThreshold,
                    distanceToRemoteGapPts: distanceToRemoteGap,
                    etaToLocalBoundaryMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeEstimateMs: prepTimeMs,
                    reason: "explicit-top-or-retry"
                )
            }

            // Speculative triggers (POST_ENTRY_IDLE or SCROLL_PROGRESS):
            // 1. User reached top boundary while a silent prefetch is ALREADY in flight:
            //    promote it in-place (`ADOPT_IN_FLIGHT_AS_EXPLICIT`) with ZERO duplicate RPC!
            if triggerSource == .scrollProgress
                && viewport.isAtTopBoundary
                && localWindow.hiddenLocalPrefixItemCount == 0
                && steps.bufferedCachedStepsAboveLoaded == 0,
               let inFlightSpec = state.inFlightSpeculativeRange {
                state.inFlightExplicitRange = inFlightSpec
                state.inFlightSpeculativeRange = nil
                state.inFlightSpeculativePromotedToUserWaiting = true
                instrumentation.recordCoalescedInFlightHit()
                return RemotePrefetchPlan(
                    action: .adoptInFlightAsExplicit,
                    targetRange: inFlightSpec,
                    priority: .p1ActiveChat,
                    triggerSource: .explicitTopOrRetry,
                    remoteThresholdPts: remoteThreshold,
                    distanceToRemoteGapPts: distanceToRemoteGap,
                    etaToLocalBoundaryMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeEstimateMs: prepTimeMs,
                    reason: "promote-in-flight-prefetch-at-top"
                )
            }

            // 2. Arriving at top boundary (or pulling past top) when already at remote boundary
            //    with no local/buffered prefix and no in-flight request: dispatch explicit P1 load
            //    so slow/cellular/non-speculative networks immediately show Loading and fetch!
            let reachedTopExplicitly = triggerSource == .scrollProgress
                && (viewport.isPullingPastTopEdge
                    || (viewport.isAtTopBoundary
                        && viewport.hasSettledInitialScroll
                        && !viewport.isProgrammaticOrBottomSnap
                        && !viewport.isPullToRefreshActive
                        && !viewport.isPinnedToBottom))
            if reachedTopExplicitly
                && localWindow.hiddenLocalPrefixItemCount == 0
                && steps.bufferedCachedStepsAboveLoaded == 0
                && state.inFlightExplicitRange == nil
                && state.inFlightSpeculativeRange == nil
                && (!isFailedAtCurrentBoundary || viewport.isPullingPastTopEdge)
                && !env.isCloudSession
                && env.isNetworkReachable
                && !env.isPullRefreshing
                && !env.isInitialStepsLoading
                && !env.isAwaitingHistoricalPrefix,
               let range = nextRemoteRange {
                return RemotePrefetchPlan(
                    action: .explicitLoad,
                    targetRange: range,
                    priority: .p1ActiveChat,
                    triggerSource: .explicitTopOrRetry,
                    remoteThresholdPts: remoteThreshold,
                    distanceToRemoteGapPts: distanceToRemoteGap,
                    etaToLocalBoundaryMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeEstimateMs: prepTimeMs,
                    reason: viewport.isPullingPastTopEdge ? "pull-past-top-explicit" : "top-boundary-explicit"
                )
            }

            // Speculative budget & environment guards.
            let maxLeadPages = env.effectiveAdjacentPagePrefetchDepth
            guard maxLeadPages > 0 else {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "speculative-budget-disabled"
                )
            }
            guard !env.isInitialStepsLoading,
                  !env.isAwaitingHistoricalPrefix,
                  !env.isPullRefreshing,
                  !isFailedAtCurrentBoundary,
                  let range = nextRemoteRange else {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: isFailedAtCurrentBoundary ? "paused-at-failed-boundary" : "busy-or-no-gap"
                )
            }

            // Enforce max lead = `maxLeadPages` ahead (`effectiveAdjacentPagePrefetchDepth`):
            // If we already buffered >= maxLeadPages remote pages in cache ahead of the currently loaded window,
            // or already issued a speculative prefetch for the current loaded anchor, DO NOT sweep!
            let alreadyHasFullLeadPageBuffered = steps.bufferedCachedStepsAboveLoaded >= (remotePageSteps * maxLeadPages)
            if alreadyHasFullLeadPageBuffered {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "lead-budget-satisfied-by-cache"
                )
            }
            if state.inFlightSpeculativeRange != nil || state.inFlightExplicitRange != nil {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "already-in-flight"
                )
            }

            if triggerSource == .postEntryIdle {
                guard viewport.hasSettledInitialScroll,
                      state.idlePrefetchCount < maxLeadPages,
                      !env.isCascadeStreaming else {
                    return Self.noRemotePlan(
                        triggerSource: triggerSource,
                        remoteThreshold: remoteThreshold,
                        distanceToRemoteGap: distanceToRemoteGap,
                        etaToLocalMs: etaToLocalMs,
                        etaToRemoteGapMs: etaToRemoteGapMs,
                        prepTimeMs: prepTimeMs,
                        reason: state.idlePrefetchCount >= maxLeadPages ? "idle-already-consumed" : "idle-guard-blocked"
                    )
                }
                return RemotePrefetchPlan(
                    action: .prefetchToCache,
                    targetRange: range,
                    priority: .p3Preload,
                    triggerSource: .postEntryIdle,
                    remoteThresholdPts: remoteThreshold,
                    distanceToRemoteGapPts: distanceToRemoteGap,
                    etaToLocalBoundaryMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeEstimateMs: prepTimeMs,
                    reason: "post-entry-idle-one-shot"
                )
            }

            // triggerSource == .scrollProgress:
            guard viewport.hasSettledInitialScroll,
                  !viewport.isProgrammaticOrBottomSnap,
                  !viewport.isPullToRefreshActive,
                  !viewport.isOverscrollBouncing,
                  !viewport.isPinnedToBottom else {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "scroll-guard-blocked"
                )
            }

            // Zero-velocity safety: stationary viewport never auto-triggers speculative remote scroll prefetch.
            guard viewport.upwardVelocityPtsPerSec >= ChatHistoryPagingConstants.zeroVelocityEpsilonPtsPerSec else {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "zero-or-downward-velocity"
                )
            }

            // No auto-replenish without forward user progress once lead budget is saturated or single-page lead is active.
            let canFillMultiPageLead = maxLeadPages >= 2 && steps.bufferedCachedStepsAboveLoaded < (remotePageSteps * maxLeadPages)
            if !canFillMultiPageLead,
               let lastAnchor = state.lastSpeculativeAnchorLoadedStepIndex,
               steps.oldestLoadedStepIndex >= lastAnchor {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "awaiting-forward-user-progress"
                )
            }

            guard state.remotePrefetchHysteresisArmed || canFillMultiPageLead else {
                return Self.noRemotePlan(
                    triggerSource: triggerSource,
                    remoteThreshold: remoteThreshold,
                    distanceToRemoteGap: distanceToRemoteGap,
                    etaToLocalMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeMs: prepTimeMs,
                    reason: "hysteresis-disarmed"
                )
            }

            // Trigger speculative prefetch even when `hiddenLocalPrefixItemCount > 0`
            // IF total distance to the actual remote gap is within the ETA-based threshold!
            let etaWarrantsPrefetch = (etaToRemoteGapMs ?? Int64.max) <= prepTimeMs
            if distanceToRemoteGap <= max(600, remoteThreshold) || etaWarrantsPrefetch {
                return RemotePrefetchPlan(
                    action: .prefetchToCache,
                    targetRange: range,
                    priority: .p3Preload,
                    triggerSource: .scrollProgress,
                    remoteThresholdPts: remoteThreshold,
                    distanceToRemoteGapPts: distanceToRemoteGap,
                    etaToLocalBoundaryMs: etaToLocalMs,
                    etaToRemoteGapMs: etaToRemoteGapMs,
                    prepTimeEstimateMs: prepTimeMs,
                    reason: localWindow.hiddenLocalPrefixItemCount > 0
                        ? "eta-prefetch-through-hidden-local"
                        : "eta-prefetch-at-remote-boundary"
                )
            }

            return Self.noRemotePlan(
                triggerSource: triggerSource,
                remoteThreshold: remoteThreshold,
                distanceToRemoteGap: distanceToRemoteGap,
                etaToLocalMs: etaToLocalMs,
                etaToRemoteGapMs: etaToRemoteGapMs,
                prepTimeMs: prepTimeMs,
                reason: "outside-remote-threshold"
            )
        }()

        // 6. Compute unified `HistoryPaginationTopState` (1:1 with KMP contract):
        //    - Silent while user is away from top during background/scroll prefetch (`phase == .idle`).
        //    - Immediate `.loadingRemote` when user is at top waiting on active or promoted remote load.
        //    - Delayed `.loadingLocalDelayed` ONLY when local expand exceeds 150ms while user is at top.
        //    - Strict `canEmitExhaustedEarliest` guard prevents false exhausted on unknown total / gap / failure.
        let topState: HistoryPaginationTopState = {
            let silentInFlight = (state.inFlightSpeculativeRange != nil)
                || (remotePlan.action == .prefetchToCache)
            let remoteInFlight = (state.inFlightExplicitRange != nil)
                || (remotePlan.action == .explicitLoad)
                || (remotePlan.action == .adoptInFlightAsExplicit)
            let activeRange = state.inFlightExplicitRange
                ?? state.inFlightSpeculativeRange
                ?? remotePlan.targetRange
            let wasPromoted = state.inFlightSpeculativePromotedToUserWaiting
                || (remotePlan.action == .adoptInFlightAsExplicit)

            if remoteInFlight {
                return HistoryPaginationTopState(
                    phase: .loadingRemote,
                    isAtTopBoundary: viewport.isAtTopBoundary || triggerSource == .explicitTopOrRetry,
                    isSilentPrefetchInFlight: false,
                    isRemoteLoadInFlight: true,
                    wasPromotedFromSilentPrefetch: wasPromoted,
                    isLocalExpandPending: state.isLocalExpandPending,
                    localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    activeRequestRange: activeRange
                )
            }
            if state.isLocalExpandPending
                && HistoryPaginationTopState.shouldShowDelayedLocalLoading(
                    startedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    nowMonotonicMs: nowMs,
                    isAtTopBoundary: viewport.isAtTopBoundary
                ) {
                return HistoryPaginationTopState(
                    phase: .loadingLocalDelayed,
                    isAtTopBoundary: viewport.isAtTopBoundary,
                    isSilentPrefetchInFlight: silentInFlight,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false,
                    isLocalExpandPending: true,
                    localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    activeRequestRange: activeRange
                )
            }
            if localWindow.hiddenLocalPrefixItemCount > 0 || steps.bufferedCachedStepsAboveLoaded > 0 {
                // Local cached history is immediately available (<= 150ms) — stay silent!
                return HistoryPaginationTopState(
                    phase: .idle,
                    isAtTopBoundary: viewport.isAtTopBoundary,
                    isSilentPrefetchInFlight: silentInFlight,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false,
                    isLocalExpandPending: state.isLocalExpandPending,
                    localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    activeRequestRange: activeRange
                )
            }
            let canExhaust = HistoryPaginationTopState.canEmitExhaustedEarliest(
                steps: steps,
                localWindow: localWindow,
                failedBoundary: state.failedBeforeStepIndex
            )
            // Before a failure: offline another try could only fail again.
            if !env.isNetworkReachable && !canExhaust && HistoryPaginationTopState.canBeMoreOnTheComputer(steps) {
                return HistoryPaginationTopState(
                    phase: .offlineCachedOnly,
                    isAtTopBoundary: viewport.isAtTopBoundary,
                    isSilentPrefetchInFlight: false,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false
                )
            }
            if isFailedAtCurrentBoundary {
                return HistoryPaginationTopState(
                    phase: .retryableError,
                    isAtTopBoundary: viewport.isAtTopBoundary,
                    isSilentPrefetchInFlight: false,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false,
                    failedBeforeStepIndex: state.failedBeforeStepIndex,
                    errorMessage: state.failureMessage
                )
            }
            if canExhaust && localWindow.totalLocalDisplayItemCount > 0 {
                return HistoryPaginationTopState(
                    phase: .exhaustedEarliest,
                    isAtTopBoundary: viewport.isAtTopBoundary,
                    isSilentPrefetchInFlight: false,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false
                )
            }
            return HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: viewport.isAtTopBoundary,
                isSilentPrefetchInFlight: silentInFlight,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false,
                activeRequestRange: activeRange
            )
        }()

        state.currentTopState = topState
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()

        return ChatHistoryPagingDecision(
            localExpandPlan: localPlan,
            remotePrefetchPlan: remotePlan,
            topFeedbackState: topState.legacyFeedbackState,
            topState: topState,
            cancelSpeculativePrefetch: shouldCancelSpeculative,
            cancelReason: shouldCancelSpeculative ? "fast-downward-reversal" : nil
        )
    }

    // MARK: - Unified Top State, Promotion & Local 150ms Delay Hooks

    /// Returns the latest unified `HistoryPaginationTopState` for `cascadeId`.
    public func topStateFor(cascadeId: String) -> HistoryPaginationTopState {
        lock.lock()
        defer { lock.unlock() }
        if let state = statesByConversationKey.values.first(where: { $0.lastScopeKey.cascadeId == cascadeId }) {
            return state.currentTopState
        }
        return .idle
    }

    /// Returns the top state of exactly `scope`. The same chat can still have a load under an earlier host, channel or
    /// connection, and its answer is dropped on arrival, so that load must not show as this one.
    public func topStateFor(scope: ChatPagingScopeKey) -> HistoryPaginationTopState {
        lock.lock()
        defer { lock.unlock() }
        guard let state = statesByConversationKey[scope.conversationKey], state.lastScopeKey == scope else { return .idle }
        return state.currentTopState
    }

    /// Returns a snapshot map of all tracked `HistoryPaginationTopState` entries keyed by `cascadeId`.
    public func topStateSnapshotByCascadeId() -> [String: HistoryPaginationTopState] {
        lock.lock()
        defer { lock.unlock() }
        var map: [String: HistoryPaginationTopState] = Dictionary(minimumCapacity: statesByConversationKey.count)
        for state in statesByConversationKey.values {
            map[state.lastScopeKey.cascadeId] = state.currentTopState
        }
        return map
    }

    /// Promotes an already in-flight silent prefetch to user-waiting explicit demand with ZERO duplicate RPC.
    @discardableResult
    public func promoteInFlightPrefetchToUserWaiting(
        cascadeId: String,
        beforeStepIndex: Int? = nil,
        revealOnCompletion: Bool = true
    ) -> HistoryPrefetchPromotionResult {
        lock.lock()
        defer { lock.unlock() }
        guard let matchingKey = statesByConversationKey.first(where: { $0.value.lastScopeKey.cascadeId == cascadeId })?.key,
              var state = statesByConversationKey[matchingKey] else {
            return HistoryPrefetchPromotionResult(promoted: false, cascadeId: cascadeId)
        }
        return promoteLocked(
            conversationKey: matchingKey,
            state: &state,
            cascadeId: cascadeId,
            beforeStepIndex: beforeStepIndex,
            revealOnCompletion: revealOnCompletion
        )
    }

    /// Scope-exact overload for promoting an already in-flight silent prefetch to user-waiting demand.
    @discardableResult
    public func promoteInFlightPrefetchToUserWaiting(
        scope: ChatPagingScopeKey,
        beforeStepIndex: Int? = nil,
        revealOnCompletion: Bool = true
    ) -> HistoryPrefetchPromotionResult {
        lock.lock()
        defer { lock.unlock() }
        var state = ensureStateLocked(for: scope)
        return promoteLocked(
            conversationKey: scope.conversationKey,
            state: &state,
            cascadeId: scope.cascadeId,
            beforeStepIndex: beforeStepIndex,
            revealOnCompletion: revealOnCompletion
        )
    }

    private func promoteLocked(
        conversationKey: String,
        state: inout ConversationPagingState,
        cascadeId: String,
        beforeStepIndex: Int?,
        revealOnCompletion: Bool
    ) -> HistoryPrefetchPromotionResult {
        if let specRange = state.inFlightSpeculativeRange {
            let compatible: Bool = {
                guard let beforeStepIndex else { return true }
                return specRange.endExclusive == beforeStepIndex
                    || (beforeStepIndex > specRange.startInclusive && beforeStepIndex <= specRange.endExclusive)
            }()
            if compatible {
                state.inFlightExplicitRange = specRange
                state.inFlightSpeculativeRange = nil
                state.inFlightSpeculativePromotedToUserWaiting = revealOnCompletion
                state.isAtTopBoundary = true
                state.failedBeforeStepIndex = nil
                state.failureMessage = nil
                let promotedState = HistoryPaginationTopState(
                    phase: .loadingRemote,
                    isAtTopBoundary: true,
                    isSilentPrefetchInFlight: false,
                    isRemoteLoadInFlight: true,
                    wasPromotedFromSilentPrefetch: true,
                    isLocalExpandPending: state.isLocalExpandPending,
                    localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    activeRequestRange: specRange
                )
                state.currentTopState = promotedState
                statesByConversationKey[conversationKey] = state
                instrumentation.recordCoalescedInFlightHit()
                return HistoryPrefetchPromotionResult(
                    promoted: true,
                    cascadeId: cascadeId,
                    activeRange: specRange,
                    topState: promotedState
                )
            }
        }
        if let explicitRange = state.inFlightExplicitRange {
            state.isAtTopBoundary = true
            let waitingState = HistoryPaginationTopState(
                phase: .loadingRemote,
                isAtTopBoundary: true,
                isSilentPrefetchInFlight: false,
                isRemoteLoadInFlight: true,
                wasPromotedFromSilentPrefetch: state.inFlightSpeculativePromotedToUserWaiting,
                isLocalExpandPending: state.isLocalExpandPending,
                localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                activeRequestRange: explicitRange
            )
            state.currentTopState = waitingState
            statesByConversationKey[conversationKey] = state
            return HistoryPrefetchPromotionResult(
                promoted: false,
                cascadeId: cascadeId,
                activeRange: explicitRange,
                topState: waitingState
            )
        }
        return HistoryPrefetchPromotionResult(
            promoted: false,
            cascadeId: cascadeId,
            activeRange: nil,
            topState: state.currentTopState
        )
    }

    /// Marks the start of a local history expansion; stays `.idle` until elapsed `> 150ms` at top boundary.
    @discardableResult
    public func beginLocalHistoryExpand(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Bool = true,
        nowMonotonicMs: Int64? = nil
    ) -> HistoryPaginationTopState {
        let now = nowMonotonicMs ?? monotonicClockMs()
        lock.lock()
        var state = ensureStateLocked(for: scope)
        state.isLocalExpandPending = true
        state.localExpandStartedAtMonotonicMs = now
        state.isAtTopBoundary = isAtTopBoundary
        if state.inFlightExplicitRange == nil {
            state.currentTopState = HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false,
                isLocalExpandPending: true,
                localExpandStartedAtMonotonicMs: now,
                activeRequestRange: state.inFlightSpeculativeRange
            )
        }
        let result = state.currentTopState
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
        return result
    }

    /// Polls whether an in-flight local history expansion has exceeded `150ms` while user is at top.
    @discardableResult
    public func pollLocalHistoryExpandDelay(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Bool = true,
        nowMonotonicMs: Int64? = nil
    ) -> HistoryPaginationTopState {
        let now = nowMonotonicMs ?? monotonicClockMs()
        lock.lock()
        var state = ensureStateLocked(for: scope)
        state.isAtTopBoundary = isAtTopBoundary
        if state.isLocalExpandPending,
           state.inFlightExplicitRange == nil,
           HistoryPaginationTopState.shouldShowDelayedLocalLoading(
                startedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                nowMonotonicMs: now,
                isAtTopBoundary: isAtTopBoundary
           ) {
            state.currentTopState = HistoryPaginationTopState(
                phase: .loadingLocalDelayed,
                isAtTopBoundary: isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false,
                isLocalExpandPending: true,
                localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                activeRequestRange: state.inFlightSpeculativeRange
            )
        }
        let result = state.currentTopState
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
        return result
    }

    /// Completes an in-flight local history expansion, immediately clearing any `.loadingLocalDelayed` phase.
    @discardableResult
    public func completeLocalHistoryExpand(
        scope: ChatPagingScopeKey,
        nowMonotonicMs: Int64? = nil
    ) -> HistoryPaginationTopState {
        _ = nowMonotonicMs
        lock.lock()
        var state = ensureStateLocked(for: scope)
        state.isLocalExpandPending = false
        state.localExpandStartedAtMonotonicMs = nil
        if state.currentTopState.phase == .loadingLocalDelayed || state.currentTopState.isLocalExpandPending {
            let nextPhase: HistoryPaginationPhase = (state.inFlightExplicitRange != nil) ? .loadingRemote : .idle
            state.currentTopState = HistoryPaginationTopState(
                phase: nextPhase,
                isAtTopBoundary: state.isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: state.inFlightExplicitRange != nil,
                wasPromotedFromSilentPrefetch: state.inFlightSpeculativePromotedToUserWaiting,
                isLocalExpandPending: false,
                localExpandStartedAtMonotonicMs: nil,
                activeRequestRange: state.inFlightExplicitRange ?? state.inFlightSpeculativeRange
            )
        }
        let result = state.currentTopState
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
        return result
    }

    // MARK: - State Lifecycle Hooks

    public func markRemoteRequestStarted(
        scope: ChatPagingScopeKey,
        range: StepInterval,
        triggerSource: ChatHistoryTriggerSource,
        oldestLoadedStepIndex: Int
    ) {
        lock.lock()
        var state = ensureStateLocked(for: scope)
        switch triggerSource {
        case .postEntryIdle:
            state.idlePrefetchConsumed = true
            state.idlePrefetchCount += 1
            state.inFlightSpeculativeRange = range
            state.inFlightSpeculativePromotedToUserWaiting = false
            state.lastSpeculativeAnchorLoadedStepIndex = oldestLoadedStepIndex
            state.remotePrefetchHysteresisArmed = false
            if state.inFlightExplicitRange == nil && state.currentTopState.phase != .loadingLocalDelayed {
                state.currentTopState = HistoryPaginationTopState(
                    phase: .idle,
                    isAtTopBoundary: state.isAtTopBoundary,
                    isSilentPrefetchInFlight: true,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false,
                    isLocalExpandPending: state.isLocalExpandPending,
                    localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    activeRequestRange: range
                )
            }
            instrumentation.recordRemotePrefetchStarted()
        case .scrollProgress:
            state.inFlightSpeculativeRange = range
            state.inFlightSpeculativePromotedToUserWaiting = false
            state.lastSpeculativeAnchorLoadedStepIndex = oldestLoadedStepIndex
            state.remotePrefetchHysteresisArmed = false
            if state.inFlightExplicitRange == nil && state.currentTopState.phase != .loadingLocalDelayed {
                state.currentTopState = HistoryPaginationTopState(
                    phase: .idle,
                    isAtTopBoundary: state.isAtTopBoundary,
                    isSilentPrefetchInFlight: true,
                    isRemoteLoadInFlight: false,
                    wasPromotedFromSilentPrefetch: false,
                    isLocalExpandPending: state.isLocalExpandPending,
                    localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                    activeRequestRange: range
                )
            }
            instrumentation.recordRemotePrefetchStarted()
        case .explicitTopOrRetry:
            state.inFlightExplicitRange = range
            state.inFlightSpeculativePromotedToUserWaiting = false
            state.failedBeforeStepIndex = nil
            state.failureMessage = nil
            state.currentTopState = HistoryPaginationTopState(
                phase: .loadingRemote,
                isAtTopBoundary: true,
                isSilentPrefetchInFlight: false,
                isRemoteLoadInFlight: true,
                wasPromotedFromSilentPrefetch: false,
                isLocalExpandPending: state.isLocalExpandPending,
                localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                activeRequestRange: range
            )
            instrumentation.recordRemoteExplicitLoad()
        }
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
    }

    public func markRemoteRequestSucceeded(
        scope: ChatPagingScopeKey,
        range: StepInterval,
        triggerSource: ChatHistoryTriggerSource,
        networkTier: NetworkQualityTier,
        networkMs: Int64,
        decodeMergeMs: Int64 = ChatHistoryPagingConstants.defaultDecodeMergePrepMs,
        layoutPrepMs: Int64 = ChatHistoryPagingConstants.defaultLayoutPrepMs,
        estimatedBytes: Int64 = 0,
        revealedImmediately: Bool
    ) {
        latencyTracker.recordSuccess(
            channel: scope.channel,
            hostId: scope.hostId,
            networkTier: networkTier,
            networkMs: networkMs,
            decodeMergeMs: decodeMergeMs,
            layoutPrepMs: layoutPrepMs
        )
        lock.lock()
        var state = ensureStateLocked(for: scope)
        if state.inFlightSpeculativeRange == range {
            state.inFlightSpeculativeRange = nil
        }
        if state.inFlightExplicitRange == range {
            state.inFlightExplicitRange = nil
            state.inFlightSpeculativePromotedToUserWaiting = false
        }
        if state.failedBeforeStepIndex == range.endExclusive {
            state.failedBeforeStepIndex = nil
            state.failureMessage = nil
        }
        if triggerSource != .explicitTopOrRetry && !revealedImmediately {
            state.unconsumedPrefetchedRange = range
            state.unconsumedPrefetchedBytes = max(0, estimatedBytes)
        }
        if state.inFlightExplicitRange == nil {
            state.currentTopState = HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: state.isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false,
                isLocalExpandPending: state.isLocalExpandPending,
                localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs,
                activeRequestRange: state.inFlightSpeculativeRange
            )
        }
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
    }

    public func markRemoteRequestFailed(
        scope: ChatPagingScopeKey,
        range: StepInterval,
        triggerSource: ChatHistoryTriggerSource,
        networkTier: NetworkQualityTier,
        message: String,
        recordFailureBoundary: Bool
    ) {
        latencyTracker.recordFailure(channel: scope.channel, hostId: scope.hostId, networkTier: networkTier)
        lock.lock()
        var state = ensureStateLocked(for: scope)
        let wasPromoted = state.inFlightSpeculativePromotedToUserWaiting
        if state.inFlightSpeculativeRange == range {
            state.inFlightSpeculativeRange = nil
        }
        if state.inFlightExplicitRange == range {
            state.inFlightExplicitRange = nil
            state.inFlightSpeculativePromotedToUserWaiting = false
        }
        if recordFailureBoundary || wasPromoted {
            state.failedBeforeStepIndex = range.endExclusive
            state.failureMessage = message
            state.currentTopState = HistoryPaginationTopState(
                phase: .retryableError,
                isAtTopBoundary: state.isAtTopBoundary,
                isSilentPrefetchInFlight: false,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false,
                failedBeforeStepIndex: range.endExclusive,
                errorMessage: message
            )
        } else if state.inFlightExplicitRange == nil {
            state.currentTopState = HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: state.isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false
            )
        }
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
    }

    /// Releases a cancelled request, whether the user was waiting on it or not (KMP `onRemotePageCancelled` parity).
    /// `range == nil` drops only the speculative request and never an explicit load.
    public func markRemoteRequestCancelled(
        scope: ChatPagingScopeKey,
        range: StepInterval?,
        networkTier: NetworkQualityTier,
        wastedBytes: Int64 = 0
    ) {
        latencyTracker.recordCancel(channel: scope.channel, hostId: scope.hostId, networkTier: networkTier)
        lock.lock()
        // A late cancellation from an older connection or data version must not reset the current state.
        if range != nil, statesByConversationKey[scope.conversationKey]?.lastScopeKey != scope {
            lock.unlock()
            return
        }
        var state = ensureStateLocked(for: scope)
        // A leftover explicit range keeps the top spinner on and blocks every later load of this chat.
        let releasesExplicit = range != nil && state.inFlightExplicitRange == range
        if releasesExplicit {
            state.inFlightExplicitRange = nil
            state.inFlightSpeculativePromotedToUserWaiting = false
        } else {
            instrumentation.recordRemotePrefetchCancelled(wastedBytes: wastedBytes)
        }
        if range == nil || state.inFlightSpeculativeRange == range {
            state.inFlightSpeculativeRange = nil
        }
        state.remotePrefetchHysteresisArmed = true
        if state.inFlightExplicitRange == nil && (releasesExplicit || state.currentTopState.phase == .idle) {
            state.currentTopState = HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: state.isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: false,
                wasPromotedFromSilentPrefetch: false,
                isLocalExpandPending: state.isLocalExpandPending,
                localExpandStartedAtMonotonicMs: state.localExpandStartedAtMonotonicMs
            )
        }
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
    }

    /// Marks that previously prefetched cached steps were consumed/revealed into the visible timeline.
    public func markPrefetchedRangeConsumed(scope: ChatPagingScopeKey, newOldestLoadedStepIndex: Int) {
        lock.lock()
        var state = ensureStateLocked(for: scope)
        if let unconsumed = state.unconsumedPrefetchedRange,
           newOldestLoadedStepIndex < unconsumed.endExclusive {
            state.unconsumedPrefetchedRange = nil
            state.unconsumedPrefetchedBytes = 0
            instrumentation.recordRemotePrefetchHit()
        }
        if let prevAnchor = state.lastSpeculativeAnchorLoadedStepIndex,
           newOldestLoadedStepIndex < prevAnchor {
            state.lastSpeculativeAnchorLoadedStepIndex = nil
            state.remotePrefetchHysteresisArmed = true
        }
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
    }

    public func clearFailureBoundary(scope: ChatPagingScopeKey) {
        lock.lock()
        var state = ensureStateLocked(for: scope)
        state.failedBeforeStepIndex = nil
        state.failureMessage = nil
        if state.currentTopState.phase == .retryableError {
            state.currentTopState = HistoryPaginationTopState(
                phase: .idle,
                isAtTopBoundary: state.isAtTopBoundary,
                isSilentPrefetchInFlight: state.inFlightSpeculativeRange != nil,
                isRemoteLoadInFlight: state.inFlightExplicitRange != nil
            )
        }
        statesByConversationKey[scope.conversationKey] = state
        lock.unlock()
    }

    /// Resets transient session paging state on conversation switch / background / data rollback,
    /// accounting any unconsumed speculative bytes as wasted telemetry.
    public func resetConversationState(scope: ChatPagingScopeKey) {
        lock.lock()
        if let existing = statesByConversationKey.removeValue(forKey: scope.conversationKey) {
            if existing.unconsumedPrefetchedRange != nil && existing.unconsumedPrefetchedBytes > 0 {
                instrumentation.recordRemotePrefetchAbandoned(wastedBytes: existing.unconsumedPrefetchedBytes)
            }
        }
        lock.unlock()
    }

    public func isScopeCurrent(_ scope: ChatPagingScopeKey) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard let existing = statesByConversationKey[scope.conversationKey] else { return true }
        return existing.lastScopeKey.connectionGeneration == scope.connectionGeneration
            && existing.lastScopeKey.dataVersion == scope.dataVersion
    }

    public func nowMonotonicMs() -> Int64 {
        monotonicClockMs()
    }

    private func ensureStateLocked(for scope: ChatPagingScopeKey) -> ConversationPagingState {
        if var existing = statesByConversationKey[scope.conversationKey] {
            if existing.lastScopeKey.connectionGeneration != scope.connectionGeneration
                || existing.lastScopeKey.dataVersion != scope.dataVersion {
                if existing.unconsumedPrefetchedRange != nil && existing.unconsumedPrefetchedBytes > 0 {
                    instrumentation.recordRemotePrefetchAbandoned(wastedBytes: existing.unconsumedPrefetchedBytes)
                }
                existing = ConversationPagingState(lastScopeKey: scope)
                statesByConversationKey[scope.conversationKey] = existing
            }
            return existing
        }
        let fresh = ConversationPagingState(lastScopeKey: scope)
        statesByConversationKey[scope.conversationKey] = fresh
        return fresh
    }

    private static func noRemotePlan(
        triggerSource: ChatHistoryTriggerSource,
        remoteThreshold: Double,
        distanceToRemoteGap: Double,
        etaToLocalMs: Int64?,
        etaToRemoteGapMs: Int64?,
        prepTimeMs: Int64,
        reason: String
    ) -> RemotePrefetchPlan {
        RemotePrefetchPlan(
            action: .none,
            targetRange: nil,
            priority: .p4Background,
            triggerSource: triggerSource,
            remoteThresholdPts: remoteThreshold,
            distanceToRemoteGapPts: distanceToRemoteGap,
            etaToLocalBoundaryMs: etaToLocalMs,
            etaToRemoteGapMs: etaToRemoteGapMs,
            prepTimeEstimateMs: prepTimeMs,
            reason: reason
        )
    }
}
