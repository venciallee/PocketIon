import Foundation

/// Pure policy governing pull-to-refresh eligibility on the conversation detail screen.
/// Disables pull-to-refresh while initial loading, foreground sync, older-message pagination,
/// streaming, or host reconnect is in progress so state and trajectory data never race.
public struct ChatPullToRefreshPolicy: Equatable, Sendable {
    public let canSupportPullToRefresh: Bool
    public let isBusy: Bool
    public let canStartRefresh: Bool
    public let isRefreshControlEnabled: Bool

    public init(
        canSupportPullToRefresh: Bool,
        isBusy: Bool,
        canStartRefresh: Bool,
        isRefreshControlEnabled: Bool
    ) {
        self.canSupportPullToRefresh = canSupportPullToRefresh
        self.isBusy = isBusy
        self.canStartRefresh = canStartRefresh
        self.isRefreshControlEnabled = isRefreshControlEnabled
    }

    public static func evaluate(
        isVerificationOrFixture: Bool,
        hasPendingDraft: Bool,
        activeCascadeId: String,
        isUnsentLocalNewConversation: Bool,
        hasPairedOrConnectedBackend: Bool,
        isLoadingSteps: Bool,
        hasInFlightStepSync: Bool,
        isLoadingOlderMessages: Bool,
        hiddenPrefixCount: Int,
        isCascadeStreaming: Bool,
        isConnectingToBackend: Bool,
        isRefreshingRelayHosts: Bool,
        isPullRefreshing: Bool,
        hasUnloadedPrefixOnShortList: Bool = false
    ) -> ChatPullToRefreshPolicy {
        let canSupport = !isVerificationOrFixture
            && !hasPendingDraft
            && !activeCascadeId.isEmpty
            && !isUnsentLocalNewConversation
            && hasPairedOrConnectedBackend
        let busy = isLoadingSteps
            || hasInFlightStepSync
            || isLoadingOlderMessages
            || hiddenPrefixCount > 0
            || hasUnloadedPrefixOnShortList
            || isCascadeStreaming
            || isConnectingToBackend
            || isRefreshingRelayHosts
        let canStart = canSupport && !busy && !isPullRefreshing
        // Keep the native refresh control attached while an active pull-to-refresh is in flight
        // so SwiftUI does not tear down UIRefreshControl when `isLoadingSteps` flips to true mid-refresh.
        let controlEnabled = canSupport && (isPullRefreshing || !busy)
        return ChatPullToRefreshPolicy(
            canSupportPullToRefresh: canSupport,
            isBusy: busy,
            canStartRefresh: canStart,
            isRefreshControlEnabled: controlEnabled
        )
    }
}

/// Pure tail-window resolution policy for long chat timelines.
///
/// Anchors the top boundary of the rendered slice by `anchoredTopItemId` instead of taking a
/// sliding `suffix(visibleTailLimit)` on every render, so appending new user messages or streaming
/// steps at the tail NEVER evicts items from the top of `LazyVStack` / `LazyColumn` (preventing
/// top-shift blank viewports and scroll jumps), while still re-anchoring cleanly when a historical
/// prefix backfills above an optimistic message or when the user explicitly pages older messages.
public struct ChatTailWindowResolution: Equatable, Sendable {
    public let hiddenPrefixCount: Int
    public let nextAnchoredTopItemId: String?
    public let nextAnchoredHiddenPrefixCount: Int
    public let didBackfillHistoryPrepend: Bool

    public init(
        hiddenPrefixCount: Int,
        nextAnchoredTopItemId: String?,
        nextAnchoredHiddenPrefixCount: Int,
        didBackfillHistoryPrepend: Bool
    ) {
        self.hiddenPrefixCount = hiddenPrefixCount
        self.nextAnchoredTopItemId = nextAnchoredTopItemId
        self.nextAnchoredHiddenPrefixCount = nextAnchoredHiddenPrefixCount
        self.didBackfillHistoryPrepend = didBackfillHistoryPrepend
    }
}

public struct EarlierHistoryLoadFailure: Equatable, Sendable {
    public let beforeStepIndex: Int
    public let message: String

    public init(beforeStepIndex: Int, message: String) {
        self.beforeStepIndex = beforeStepIndex
        self.message = message
    }
}

public enum ChatEarlierServerHistoryAutoLoadPolicy {
    /// Idle settle delay before silently preloading one preceding page on entering a long tail-hydrated chat.
    public static let idlePreloadDelayNanoseconds: UInt64 = 1_200_000_000

    /// Preload distance from the top edge (in points) before the top pill enters the viewport.
    public static func preloadThreshold(viewportHeight: Double) -> Double {
        max(320.0, viewportHeight * 0.65)
    }

    /// Returns `true` when entering a long tail-hydrated chat should silently buffer one earlier
    /// server history page in memory during post-entry idle (zero scroll jump, once per open).
    public static func shouldIdlePreload(
        hasSettledInitialScroll: Bool,
        hiddenPrefixCount: Int,
        hasUnloadedServerHistoryPrefix: Bool,
        firstStepIndex: Int,
        isCascadeStreaming: Bool,
        isLoadingSteps: Bool,
        isLoadingEarlierServerHistory: Bool,
        isLoadingOlderMessages: Bool,
        isPullRefreshing: Bool,
        isAwaitingHistoricalPrefix: Bool,
        isNetworkReachable: Bool,
        isLowPowerMode: Bool,
        isVerificationMode: Bool,
        isCloudSession: Bool,
        hasAlreadyIdlePreloaded: Bool,
        failedBeforeStepIndex: Int?
    ) -> Bool {
        guard hasSettledInitialScroll,
              !hasAlreadyIdlePreloaded,
              hiddenPrefixCount == 0,
              hasUnloadedServerHistoryPrefix,
              firstStepIndex > 0,
              !isCascadeStreaming,
              !isLoadingSteps,
              !isLoadingEarlierServerHistory,
              !isLoadingOlderMessages,
              !isPullRefreshing,
              !isAwaitingHistoricalPrefix,
              isNetworkReachable,
              !isLowPowerMode,
              !isVerificationMode,
              !isCloudSession else {
            return false
        }
        if let failedIdx = failedBeforeStepIndex, failedIdx == firstStepIndex {
            return false
        }
        return true
    }

    public static func shouldAutoLoad(
        hasSettledInitialScroll: Bool,
        hiddenPrefixCount: Int,
        hasUnloadedServerHistoryPrefix: Bool,
        firstStepIndex: Int,
        isAutoScrollPinnedToBottom: Bool,
        isPullingPastTopEdge: Bool,
        isWithinPreloadThreshold: Bool,
        isLoadingSteps: Bool,
        isLoadingEarlierServerHistory: Bool,
        isLoadingOlderMessages: Bool,
        isPullRefreshing: Bool,
        isSettlingAutoScroll: Bool,
        isAwaitingHistoricalPrefix: Bool,
        isNetworkReachable: Bool,
        failedBeforeStepIndex: Int?
    ) -> Bool {
        guard hasSettledInitialScroll,
              hiddenPrefixCount == 0,
              hasUnloadedServerHistoryPrefix,
              firstStepIndex > 0,
              isNetworkReachable,
              !isLoadingSteps,
              !isLoadingEarlierServerHistory,
              !isLoadingOlderMessages,
              !isPullRefreshing,
              !isSettlingAutoScroll,
              !isAwaitingHistoricalPrefix else {
            return false
        }
        if let failedIdx = failedBeforeStepIndex, failedIdx == firstStepIndex {
            return false
        }
        if isPullingPastTopEdge {
            return true
        }
        return !isAutoScrollPinnedToBottom && isWithinPreloadThreshold
    }
}

public enum ChatTailWindowPolicy {
    public static let defaultPageSize: Int = 60

    public static func resolve(
        itemIds: [String],
        anchoredTopItemId: String?,
        anchoredHiddenPrefixCount: Int,
        previousTotalCount: Int,
        pageSize: Int = defaultPageSize,
        disableWindowing: Bool = false,
        revealPrependedPrefix: Bool = false
    ) -> ChatTailWindowResolution {
        let safePageSize = max(1, pageSize)
        guard !itemIds.isEmpty else {
            return ChatTailWindowResolution(
                hiddenPrefixCount: 0,
                nextAnchoredTopItemId: nil,
                nextAnchoredHiddenPrefixCount: 0,
                didBackfillHistoryPrepend: false
            )
        }
        if disableWindowing {
            return ChatTailWindowResolution(
                hiddenPrefixCount: 0,
                nextAnchoredTopItemId: itemIds[0],
                nextAnchoredHiddenPrefixCount: 0,
                didBackfillHistoryPrepend: false
            )
        }

        if let anchorId = anchoredTopItemId {
            if let foundIdx = itemIds.firstIndex(of: anchorId) {
                let prependedAboveAnchor = foundIdx - anchoredHiddenPrefixCount
                let previousVisibleCount = max(0, previousTotalCount - anchoredHiddenPrefixCount)
                if revealPrependedPrefix && anchoredHiddenPrefixCount == 0 && prependedAboveAnchor > 0 {
                    // Earlier server history page prepended above the top of the rendered window while
                    // the user is browsing upward: reveal up to `safePageSize` newly fetched items
                    // immediately without triggering a bottom-snap backfill.
                    let startIdx = max(0, foundIdx - safePageSize)
                    return ChatTailWindowResolution(
                        hiddenPrefixCount: startIdx,
                        nextAnchoredTopItemId: itemIds[startIdx],
                        nextAnchoredHiddenPrefixCount: startIdx,
                        didBackfillHistoryPrepend: false
                    )
                }
                if prependedAboveAnchor >= 3 && previousVisibleCount < min(safePageSize, 10) {
                    // Historical messages backfilled above a sparse/optimistic viewport (e.g. sent while loading).
                    let startIdx = max(0, itemIds.count - safePageSize)
                    return ChatTailWindowResolution(
                        hiddenPrefixCount: startIdx,
                        nextAnchoredTopItemId: itemIds[startIdx],
                        nextAnchoredHiddenPrefixCount: startIdx,
                        didBackfillHistoryPrepend: true
                    )
                }
                // Keep the top boundary pinned so tail appends never evict the oldest rendered row.
                // Only pull the top boundary back if a large revert shrank the visible slice drastically.
                let remainingVisible = itemIds.count - foundIdx
                if foundIdx > 0 && remainingVisible < min(safePageSize, 15) && itemIds.count < previousTotalCount {
                    let startIdx = max(0, itemIds.count - safePageSize)
                    return ChatTailWindowResolution(
                        hiddenPrefixCount: startIdx,
                        nextAnchoredTopItemId: itemIds[startIdx],
                        nextAnchoredHiddenPrefixCount: startIdx,
                        didBackfillHistoryPrepend: false
                    )
                }
                return ChatTailWindowResolution(
                    hiddenPrefixCount: foundIdx,
                    nextAnchoredTopItemId: anchorId,
                    nextAnchoredHiddenPrefixCount: foundIdx,
                    didBackfillHistoryPrepend: false
                )
            }

            // Anchor item is gone (e.g. a topmost `Worked for` evidence group absorbed newly prepended
            // tool steps and its first-step ID shifted, or an optimistic step re-indexed).
            if revealPrependedPrefix && anchoredHiddenPrefixCount == 0 && itemIds.count >= previousTotalCount {
                let prependedDelta = max(0, itemIds.count - previousTotalCount)
                let startIdx = max(0, prependedDelta - safePageSize)
                return ChatTailWindowResolution(
                    hiddenPrefixCount: startIdx,
                    nextAnchoredTopItemId: itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount: startIdx,
                    didBackfillHistoryPrepend: false
                )
            }
            if anchoredHiddenPrefixCount == 0 && previousTotalCount > safePageSize && itemIds.count >= previousTotalCount {
                let startIdx = max(0, itemIds.count - previousTotalCount)
                return ChatTailWindowResolution(
                    hiddenPrefixCount: startIdx,
                    nextAnchoredTopItemId: itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount: startIdx,
                    didBackfillHistoryPrepend: false
                )
            }
            let startIdx = max(0, itemIds.count - safePageSize)
            let didPrepend = (itemIds.count - previousTotalCount >= 3) && (itemIds[0] != anchorId)
            return ChatTailWindowResolution(
                hiddenPrefixCount: startIdx,
                nextAnchoredTopItemId: itemIds[startIdx],
                nextAnchoredHiddenPrefixCount: startIdx,
                didBackfillHistoryPrepend: didPrepend
            )
        }

        let startIdx = max(0, itemIds.count - safePageSize)
        return ChatTailWindowResolution(
            hiddenPrefixCount: startIdx,
            nextAnchoredTopItemId: itemIds[startIdx],
            nextAnchoredHiddenPrefixCount: startIdx,
            didBackfillHistoryPrepend: false
        )
    }

    public static func expandOlderPage(
        itemIds: [String],
        currentHiddenPrefixCount: Int,
        pageSize: Int = defaultPageSize
    ) -> (hiddenPrefixCount: Int, anchoredTopItemId: String?) {
        guard !itemIds.isEmpty else { return (0, nil) }
        let clampedCurrent = min(max(0, currentHiddenPrefixCount), itemIds.count - 1)
        let nextStartIdx = max(0, clampedCurrent - max(1, pageSize))
        return (nextStartIdx, itemIds[nextStartIdx])
    }

    /// Resolves the topmost visible content row ID to keep anchored across a timeline update
    /// when older items are prepended above the viewport.
    ///
    /// Inspects visible content rows in top-to-bottom order (comparing content-only indices so
    /// removing a top load-earlier sentinel does not mask a single-row prepend).
    /// - If the topmost visible content row survived AND its content index did NOT increase, any
    ///   insertions occurred inside or below the viewport (for example, expanding a `Worked for`
    ///   evidence group) and MUST return `nil` so the scroll view never jumps down to chase rows
    ///   pushed below the expanded header.
    /// - If the topmost visible content row disappeared during the update (e.g. re-grouped or
    ///   re-indexed), falls back to the nearest surviving visible content row whose content index
    ///   increased (never snapping to bottom as fallback).
    public static func resolveTopPrependAnchorId(
        previousContentIds: [String],
        newContentIds: [String],
        visibleOrderedContentIds: [String],
        isAutoScrollPinnedToBottom: Bool
    ) -> String? {
        guard !isAutoScrollPinnedToBottom,
              !visibleOrderedContentIds.isEmpty else {
            return nil
        }
        var oldIndexById: [String: Int] = Dictionary(minimumCapacity: previousContentIds.count)
        for (idx, id) in previousContentIds.enumerated() where oldIndexById[id] == nil {
            oldIndexById[id] = idx
        }
        var newIndexById: [String: Int] = Dictionary(minimumCapacity: newContentIds.count)
        for (idx, id) in newContentIds.enumerated() where newIndexById[id] == nil {
            newIndexById[id] = idx
        }

        if let topVisibleId = visibleOrderedContentIds.first,
           let oldIdx = oldIndexById[topVisibleId],
           let newIdx = newIndexById[topVisibleId] {
            return newIdx > oldIdx ? topVisibleId : nil
        }

        // Topmost visible content row disappeared: fall back to the nearest surviving visible content row.
        for candidateId in visibleOrderedContentIds.dropFirst() {
            if let oldIdx = oldIndexById[candidateId],
               let newIdx = newIndexById[candidateId] {
                return newIdx > oldIdx ? candidateId : nil
            }
        }
        return nil
    }

    /// Computes a bounded rendered suffix trim when the user has expanded far into older history,
    /// ensuring scrolling through 3,000+ items never permanently mounts every row in the collection view.
    /// Returns the number of trailing display items that can be safely trimmed offscreen (`>= 0`).
    public static func boundedHiddenSuffixCount(
        totalItemCount: Int,
        hiddenPrefixCount: Int,
        currentHiddenSuffixCount: Int,
        maxRenderedItems: Int,
        isPinnedToBottom: Bool,
        distanceFromBottomPts: Double,
        viewportHeightPts: Double
    ) -> Int {
        guard !isPinnedToBottom, totalItemCount > 0 else { return 0 }
        let safeMax = max(defaultPageSize, maxRenderedItems)
        let safePrefix = min(max(0, hiddenPrefixCount), totalItemCount)
        let safeCurrentSuffix = min(max(0, currentHiddenSuffixCount), max(0, totalItemCount - safePrefix))
        let renderedCount = totalItemCount - safePrefix - safeCurrentSuffix
        if renderedCount <= safeMax {
            return safeCurrentSuffix
        }
        // Only trim far-below-viewport tail rows when user is at least 3 viewports away from bottom.
        let safeViewport = max(1.0, viewportHeightPts)
        guard distanceFromBottomPts >= safeViewport * 3.0 else {
            return safeCurrentSuffix
        }
        let excess = renderedCount - safeMax
        let maxTrim = max(0, totalItemCount - safePrefix - safeMax)
        return min(maxTrim, safeCurrentSuffix + excess)
    }

    /// Re-expands a trimmed trailing suffix by one page as the user scrolls back down toward latest messages.
    public static func expandNewerPage(
        currentHiddenSuffixCount: Int,
        pageSize: Int = defaultPageSize
    ) -> Int {
        max(0, currentHiddenSuffixCount - max(1, pageSize))
    }
}

@MainActor
private final class DeadlineSyncRuntimeBox {
    weak var owner: AntigravitySessionStore?
    var clockMs: @Sendable () -> Int64 = OperationDeadlineBudget.defaultMonotonicClockMs
    var lastHistoryPageDeadlineTelemetry: OperationDeadlineTelemetrySnapshot? = nil
    var historyPageUxHintCascadeIds: Set<String> = []
    var latestDataWaitHintCascadeIds: Set<String> = []
    struct PageKey: Equatable {
        let scope: ChatPagingScopeKey
        let before: Int
        let count: Int
        let visible: Bool
    }
    var inFlightHistoryPageKey: PageKey? = nil
    var consecutiveLightTimeoutsByHostKey: [String: Int] = [:]
    var peerSummaryPublishTasksByKey: [String: Task<Void, Never>] = [:]

    init(owner: AntigravitySessionStore) {
        self.owner = owner
    }
}

@MainActor
private enum DeadlineSyncRuntimeRegistry {
    private static var boxes: [ObjectIdentifier: DeadlineSyncRuntimeBox] = [:]

    static func state(for store: AntigravitySessionStore) -> DeadlineSyncRuntimeBox {
        let key = ObjectIdentifier(store)
        if let existing = boxes[key], existing.owner === store {
            return existing
        }
        if boxes.count >= 32 {
            boxes = boxes.filter { $0.value.owner != nil }
        }
        let created = DeadlineSyncRuntimeBox(owner: store)
        boxes[key] = created
        return created
    }
}

/// Summary push streams, federated host/workspace synchronization, heartbeat, offline backoff, and step polling.
extension AntigravitySessionStore {
    internal var deadlineBudgetClockMs: @Sendable () -> Int64 {
        get { DeadlineSyncRuntimeRegistry.state(for: self).clockMs }
        set { DeadlineSyncRuntimeRegistry.state(for: self).clockMs = newValue }
    }

    public var lastHistoryPageDeadlineTelemetry: OperationDeadlineTelemetrySnapshot? {
        get { DeadlineSyncRuntimeRegistry.state(for: self).lastHistoryPageDeadlineTelemetry }
        set { DeadlineSyncRuntimeRegistry.state(for: self).lastHistoryPageDeadlineTelemetry = newValue }
    }

    public func isHistoryPageUxHintVisible(for cascadeId: String) -> Bool {
        DeadlineSyncRuntimeRegistry.state(for: self).historyPageUxHintCascadeIds.contains(cascadeId)
    }

    public func isLatestDataWaitHintVisible(for cascadeId: String) -> Bool {
        DeadlineSyncRuntimeRegistry.state(for: self).latestDataWaitHintCascadeIds.contains(cascadeId)
    }

    internal func setConsecutiveLightTimeoutsForTesting(hostKey: String, count: Int) {
        DeadlineSyncRuntimeRegistry.state(for: self).consecutiveLightTimeoutsByHostKey[hostKey] = max(0, count)
    }

    /// Evaluates the soft `WAIT_LATEST_DATA_HINT` (2s) without blocking cached reading, scrolling,
    /// or composer input, and NEVER marks a host offline.
    @discardableResult
    public func evaluateLatestDataWaitHint(
        for cascadeId: String,
        budget: OperationDeadlineBudget,
        nowMs: Int64? = nil
    ) -> DeadlineOutcomeDisposition {
        let disposition = budget.evaluateOutcomeDisposition(nowMs: nowMs)
        let box = DeadlineSyncRuntimeRegistry.state(for: self)
        if disposition.showUxHint {
            box.latestDataWaitHintCascadeIds.insert(cascadeId)
        } else {
            box.latestDataWaitHintCascadeIds.remove(cascadeId)
        }
        return disposition
    }

    /// Cancels stale in-flight foreground earlier-history pagination retries (and optionally peer
    /// summary tasks when `cascadeId == nil`) cleanly on page exit without flipping any host offline
    /// and WITHOUT cancelling active tail/live sync (`stepPollingTask`) or bumping `stepSyncGeneration`.
    public func cancelForegroundPagingAndPeerSync(for cascadeId: String? = nil) {
        let box = DeadlineSyncRuntimeRegistry.state(for: self)
        if let cascadeId {
            box.historyPageUxHintCascadeIds.remove(cascadeId)
            box.latestDataWaitHintCascadeIds.remove(cascadeId)
            if activeCascadeId == cascadeId {
                processOnlyInitialBackfillTask?.cancel()
                processOnlyInitialBackfillTask = nil
            }
            if loadingEarlierHistoryCascadeId == cascadeId {
                earlierHistoryExplicitTaskToken &+= 1
                earlierHistoryPageTask?.cancel()
                earlierHistoryPageTask = nil
                loadingEarlierHistoryCascadeId = nil
                box.inFlightHistoryPageKey = nil
            }
            cancelSpeculativeHistoryPrefetch(cascadeId: cascadeId, reason: "foreground-paging-cancel")
        } else {
            box.historyPageUxHintCascadeIds.removeAll()
            box.latestDataWaitHintCascadeIds.removeAll()
            processOnlyInitialBackfillTask?.cancel()
            processOnlyInitialBackfillTask = nil
            if loadingEarlierHistoryCascadeId != nil || earlierHistoryPageTask != nil {
                earlierHistoryExplicitTaskToken &+= 1
                earlierHistoryPageTask?.cancel()
                earlierHistoryPageTask = nil
                loadingEarlierHistoryCascadeId = nil
                box.inFlightHistoryPageKey = nil
            }
            cancelSpeculativeHistoryPrefetch(cascadeId: nil, reason: "foreground-paging-cancel-all")
            let tasks = Array(box.peerSummaryPublishTasksByKey.values)
            box.peerSummaryPublishTasksByKey.removeAll()
            for task in tasks {
                task.cancel()
            }
        }
    }

    /// Multi-host active-first non-blocking summary publication parity with KMP coordinator.
    ///
    /// Fetches and publishes the active host immediately without waiting for slow/offline peer
    /// hosts in a blocking group wait, then fans out peer hosts asynchronously so slow peers
    /// never block active-host summaries, scrolling, editing, or exiting.
    @discardableResult
    public func publishMultiHostSummariesActiveFirst(
        activeHostId: String,
        hosts: [(hostId: String, hostName: String)],
        fetchHostSummaries: @escaping @Sendable (_ hostId: String) async throws -> [CascadeSummary]
    ) async -> [CascadeSummary] {
        guard !hosts.isEmpty else { return [] }
        let generation = hostSwitchGeneration
        let activeEntry = hosts.first(where: { $0.hostId == activeHostId }) ?? hosts[0]
        let peerEntries = hosts.filter { $0.hostId != activeEntry.hostId }

        var activeSummaries: [CascadeSummary] = []
        do {
            activeSummaries = try await fetchHostSummaries(activeEntry.hostId)
            if !Task.isCancelled && hostSwitchGeneration == generation && !activeSummaries.isEmpty {
                applyDecodedJetboxSummaryBatch(
                    upserts: activeSummaries,
                    deletes: [],
                    singleEvent: nil,
                    forceCloud: false,
                    originInstanceUuid: activeEntry.hostId,
                    originHostName: activeEntry.hostName
                )
            }
        } catch {
            // Active host failure never blocks fan-out or falsely flips healthy peers offline.
        }

        let box = DeadlineSyncRuntimeRegistry.state(for: self)
        for peer in peerEntries {
            let key = "peer:\(peer.hostId)"
            box.peerSummaryPublishTasksByKey[key]?.cancel()
            let peerId = peer.hostId
            let peerName = peer.hostName
            let task = Task { [weak self] in
                do {
                    let peerSummaries = try await fetchHostSummaries(peerId)
                    guard let self,
                          !Task.isCancelled,
                          self.hostSwitchGeneration == generation else { return }
                    if !peerSummaries.isEmpty {
                        self.applyDecodedJetboxSummaryBatch(
                            upserts: peerSummaries,
                            deletes: [],
                            singleEvent: nil,
                            forceCloud: false,
                            originInstanceUuid: peerId,
                            originHostName: peerName
                        )
                    }
                } catch {
                    // Slow or offline peer host MUST NEVER block or flip the healthy active host offline.
                }
                if let self {
                    let runtime = DeadlineSyncRuntimeRegistry.state(for: self)
                    runtime.peerSummaryPublishTasksByKey.removeValue(forKey: key)
                }
            }
            box.peerSummaryPublishTasksByKey[key] = task
        }

        return activeSummaries
    }

    internal func activePeerSummaryPublishTaskCount() -> Int {
        DeadlineSyncRuntimeRegistry.state(for: self).peerSummaryPublishTasksByKey.count
    }

    /// Executes a single logical bounded history page load under one monotonic
    /// `OperationDeadlineBudget` (`HISTORY_PAGE_LOAD`: 6s single stage cap, 9s total budget,
    /// 3.5s UX retry hint). Stops immediately on budget exhaustion, gates shrink retry to at most
    /// one attempt using ONLY remaining budget, preserves cached steps, and never flips host offline.
    public func executeBoundedHistoryPageFetch(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        isSpeculativePreload: Bool = false,
        hostKey: String? = nil,
        isTargetHealthy: Bool = true,
        isCircuitOpen: Bool = false,
        allowShrinkRetry: Bool = true,
        budget overrideBudget: OperationDeadlineBudget? = nil,
        fetchAttempt: @escaping @Sendable (_ startIndex: Int, _ endIndexExclusive: Int, _ stageTimeoutMs: Int64) async throws -> [CascadeStep]
    ) async throws -> [CascadeStep] {
        let runtime = DeadlineSyncRuntimeRegistry.state(for: self)
        let clock = runtime.clockMs
        let budget = overrideBudget ?? OperationDeadlineBudget(
            kind: .historyPageLoad,
            clockMs: clock
        )
        let resolvedHostKey = hostKey ?? activeHost.instanceId
        let safePageSize = max(5, pageSize)
        var effectiveStartIndex = max(0, beforeStepIndex - safePageSize)
        let effectiveEndExclusive = max(effectiveStartIndex, beforeStepIndex)

        defer {
            runtime.lastHistoryPageDeadlineTelemetry = budget.telemetrySnapshot()
            runtime.historyPageUxHintCascadeIds.remove(cascadeId)
        }

        func runStage(startIdx: Int, endIdx: Int, isShrinkRetry: Bool) async throws -> [CascadeStep] {
            let stageTimeoutMs = budget.nextStageTimeoutMs()
            guard stageTimeoutMs > 0 else {
                throw AntigravityRPCError.httpError(
                    statusCode: 504,
                    body: "History page deadline budget exhausted (\(budget.totalBudgetMs)ms)"
                )
            }
            let attemptStartMs = clock()
            do {
                let steps = try await fetchAttempt(startIdx, endIdx, stageTimeoutMs)
                let attemptMs = max(0, clock() - attemptStartMs)
                budget.recordAttempt(
                    attemptMs: attemptMs,
                    stageTimeoutMs: stageTimeoutMs,
                    isShrinkRetry: isShrinkRetry,
                    succeeded: true
                )
                runtime.consecutiveLightTimeoutsByHostKey.removeValue(forKey: resolvedHostKey)
                return steps
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let attemptMs = max(0, clock() - attemptStartMs)
                let failureTag: String
                if OperationDeadlineBudget.isTunnelUnavailableError(error) {
                    failureTag = "tunnel-unavailable"
                } else if OperationDeadlineBudget.isCircuitOpenError(error) {
                    failureTag = "circuit-open"
                } else if OperationDeadlineBudget.isTimeoutLikeError(error) {
                    failureTag = "timeout"
                } else {
                    failureTag = "error"
                }
                budget.recordAttempt(
                    attemptMs: attemptMs,
                    stageTimeoutMs: stageTimeoutMs,
                    isShrinkRetry: isShrinkRetry,
                    succeeded: false,
                    failureTag: failureTag
                )
                if budget.shouldShowUxHint() {
                    runtime.historyPageUxHintCascadeIds.insert(cascadeId)
                }
                throw error
            }
        }

        do {
            return try await runStage(
                startIdx: effectiveStartIndex,
                endIdx: effectiveEndExclusive,
                isShrinkRetry: false
            )
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            guard allowShrinkRetry else { throw error }
            let isTunnelUnavailable = OperationDeadlineBudget.isTunnelUnavailableError(error)
            let isCircuitOpenErr = isCircuitOpen || OperationDeadlineBudget.isCircuitOpenError(error)
            let isTimeoutLike = OperationDeadlineBudget.isTimeoutLikeError(error)
            guard isTimeoutLike || isTunnelUnavailable || isCircuitOpenErr else {
                throw error
            }
            let requestedSpan = effectiveEndExclusive - effectiveStartIndex
            let compactSpan = requestedSpan > 10 ? max(5, requestedSpan / 2) : requestedSpan
            let consecutiveTimeouts = runtime.consecutiveLightTimeoutsByHostKey[resolvedHostKey] ?? 0
            let decision = budget.consumeShrinkRetry(
                requestedStepCount: requestedSpan,
                shrunkStepCount: compactSpan,
                isTargetHealthy: isTargetHealthy && !isTunnelUnavailable && !isCircuitOpenErr,
                isTunnelUnavailable: isTunnelUnavailable,
                isCircuitOpen: isCircuitOpenErr,
                isSpeculativePreload: isSpeculativePreload,
                consecutiveLightTimeouts: consecutiveTimeouts
            )
            guard isTimeoutLike && decision.allowed && decision.nextStageTimeoutMs > 0 else {
                throw error
            }
            effectiveStartIndex = max(0, effectiveEndExclusive - compactSpan)
            return try await runStage(
                startIdx: effectiveStartIndex,
                endIdx: effectiveEndExclusive,
                isShrinkRetry: true
            )
        }
    }
    internal func ensureSummaryEnvelopeStreamRunning() {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard let client = rpcClient else { return }

        if localSummaryStreamTasks.isEmpty && cloudSummaryStreamTask == nil {
            let sinceLastOpen = Date().timeIntervalSince(lastStreamReopenAttemptAt)
            guard sinceLastOpen >= ConnectionPowerPolicy.minStreamReopenSpacingSeconds else { return }
            lastStreamReopenAttemptAt = Date()
        }

        let localTargets: [(key: String, uuid: String?, hostName: String)] = {
            if activeHost.channel == .cloudRelay {
                let reachable = availableRelayInstances.filter(\.status.isReachable)
                if case .localHost(let selectedId, _) = selectedHostScope {
                    if let exact = reachable.first(where: { $0.uuid == selectedId }) {
                        return [(exact.uuid, exact.uuid, exact.name)]
                    }
                    if activeHost.isOnline && !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" {
                        return [(activeHost.instanceId, activeHost.instanceId, activeHost.hostname)]
                    }
                    return []
                }
                if !reachable.isEmpty {
                    // Cap permanent Cloud Relay summary streams to at most 2 hosts (active host first)
                    // so multi-instance accounts never exhaust per-host HTTP/2 or proxy connection limits.
                    let activeUuid = activeHost.instanceId
                    let ordered = reachable.sorted { lhs, rhs in
                        if lhs.uuid == activeUuid && rhs.uuid != activeUuid { return true }
                        if rhs.uuid == activeUuid && lhs.uuid != activeUuid { return false }
                        return lhs.uuid < rhs.uuid
                    }
                    return ordered.prefix(2).map { ($0.uuid, $0.uuid, $0.name) }
                }
                if activeHost.isOnline && !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" {
                    return [(activeHost.instanceId, activeHost.instanceId, activeHost.hostname)]
                }
                return []
            }
            return [("direct", nil, activeHost.hostname)]
        }()

        // Cancel local streams for instances that are no longer reachable or out of scope
        let activeTargetKeys = Set(localTargets.map(\.key))
        for (existingKey, existingTask) in localSummaryStreamTasks where !activeTargetKeys.contains(existingKey) {
            existingTask.cancel()
            localSummaryStreamTasks.removeValue(forKey: existingKey)
        }
        if localSummaryStreamTasks.isEmpty {
            hasReceivedLocalStreamEvent = false
        }

        let generation = self.summaryStreamGeneration
        let boundHostGen = self.hostSwitchGeneration

        let initialFallbackOriginUuid = activeHost.instanceId
        let initialCloudProjectsById: [String: ProjectWorkspace] = Dictionary(
            projects.filter { $0.runtime == .cloud }.map { cp in (cp.cloudProjectId ?? cp.id, cp) },
            uniquingKeysWith: { first, _ in first }
        )

        let isRelayChannelForLocalStream = activeHost.channel == .cloudRelay
        for target in localTargets where localSummaryStreamTasks[target.key] == nil {
            let targetKey = target.key
            let targetUuid = target.uuid
            let targetHostName = target.hostName
            let effectiveOriginUuid = targetUuid ?? initialFallbackOriginUuid
            localSummaryStreamTasks[targetKey] = Task.detached(priority: .utility) { [weak self] in
                final class StreamSilenceState: @unchecked Sendable {
                    private let lock = NSLock()
                    private let openedAt: Date = Date()
                    private var lastFrameAt: Date = Date()
                    private var receivedFrame: Bool = false
                    private var recycledByWatchdog: Bool = false
                    private var firstFrameTimedOut: Bool = false

                    func markFrameReceived() {
                        lock.withLock {
                            receivedFrame = true
                            lastFrameAt = Date()
                        }
                    }

                    func markProbeHealthy() {
                        lock.withLock {
                            lastFrameAt = Date()
                        }
                    }

                    func markRecycledByWatchdog() {
                        lock.withLock {
                            recycledByWatchdog = true
                        }
                    }

                    func markFirstFrameTimedOut() {
                        lock.withLock {
                            firstFrameTimedOut = true
                        }
                    }

                    func snapshot() -> (
                        openedAt: Date,
                        receivedFrame: Bool,
                        lastFrameAt: Date,
                        recycledByWatchdog: Bool,
                        firstFrameTimedOut: Bool
                    ) {
                        lock.withLock { (openedAt, receivedFrame, lastFrameAt, recycledByWatchdog, firstFrameTimedOut) }
                    }
                }

                guard let stream = try? await client.subscribeEnvelopeStream(
                    method: "JetboxSubscribeToSummaries",
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: false
                ) else {
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                            if self.localSummaryStreamTasks.isEmpty {
                                self.hasReceivedLocalStreamEvent = false
                            }
                        }
                    }
                    return
                }

                let silenceState = StreamSilenceState()
                let readerTask = Task<Void, Error> {
                    for try await event in stream {
                        guard !Task.isCancelled else { break }
                        silenceState.markFrameReceived()
                        // Decode push envelopes completely off `@MainActor` so rapid summary frames
                        // never stall UI scrolling, drawer gestures, or keyboard typing.
                        let decodedBatch = AntigravityRPCClient.decodeJetboxSummariesEvent(
                            event,
                            forceCloud: false,
                            originInstanceUuid: effectiveOriginUuid,
                            originHostName: targetHostName,
                            cloudProjectsById: initialCloudProjectsById
                        )
                        let singleEvent = Self.extractSingleCascadeSummaryEvent(from: event)
                        let shouldContinue = await MainActor.run { () -> Bool in
                            guard let self,
                                  !Task.isCancelled,
                                  self.summaryStreamGeneration == generation,
                                  self.hostSwitchGeneration == boundHostGen else { return false }
                            let isFirstLocalFrame = !self.hasReceivedLocalStreamEvent
                            if isFirstLocalFrame {
                                self.hasReceivedLocalStreamEvent = true
                            }
                            if self.consecutiveSwiftSummaryStreamErrors != 0 {
                                self.consecutiveSwiftSummaryStreamErrors = 0
                            }
                            if self.isSwiftSummaryStreamInShortPollingFallback {
                                self.isSwiftSummaryStreamInShortPollingFallback = false
                                self.nextSwiftSummaryStreamRetryAt = .distantPast
                                self.recordConnectionDiagnostic(
                                    code: "stream-recovered",
                                    detail: "Summary push stream recovered from HTTP short-polling fallback"
                                )
                            }
                            self.lastBackendActivityAt = Date()
                            self.applyDecodedJetboxSummaryBatch(
                                upserts: decodedBatch.upserts,
                                deletes: decodedBatch.deletes,
                                singleEvent: singleEvent,
                                forceCloud: false,
                                originInstanceUuid: targetUuid,
                                originHostName: targetHostName
                            )
                            if isFirstLocalFrame && self.needsActiveChatCatchUpOnNextStreamFrame {
                                self.needsActiveChatCatchUpOnNextStreamFrame = false
                                self.triggerActiveConversationSilentCatchUpIfNeeded(
                                    reason: "stream-reconnect",
                                    targetUuid: targetUuid
                                )
                            }
                            return true
                        }
                        if !shouldContinue { break }
                    }
                }

                let watchdogTask: Task<Void, Never>? = isRelayChannelForLocalStream ? Task.detached(priority: .utility) { [weak self] in
                    while !Task.isCancelled {
                        let config = await MainActor.run { () -> (active: Bool, hasRunning: Bool, activeSec: TimeInterval, idleSec: TimeInterval, firstFrameSec: TimeInterval)? in
                            guard let self,
                                  self.summaryStreamGeneration == generation,
                                  self.hostSwitchGeneration == boundHostGen,
                                  !self.isNetworkingSuspended,
                                  self.isDeviceNetworkReachable,
                                  self.isLiveBackendConnected else { return nil }
                            let running = self.summaries.contains { s in
                                s.isActivelyWorking && (targetUuid == nil || s.originInstanceUuid == targetUuid)
                            }
                            return (
                                active: true,
                                hasRunning: running,
                                activeSec: self.activeStreamSilenceWatchdogSeconds,
                                idleSec: self.idleStreamSilenceProbeSeconds,
                                firstFrameSec: self.streamFirstFrameTimeoutSeconds
                            )
                        }
                        guard let cfg = config, cfg.active, cfg.activeSec > 0, cfg.idleSec > 0 else {
                            break
                        }
                        let threshold = cfg.hasRunning ? cfg.activeSec : cfg.idleSec
                        let firstFrameCap = cfg.firstFrameSec > 0 ? cfg.firstFrameSec : 5.0
                        let checkInterval = max(0.02, min(min(cfg.activeSec, cfg.idleSec), min(firstFrameCap, 5.0)))
                        do {
                            try await Task.sleep(nanoseconds: UInt64(checkInterval * 1_000_000_000))
                        } catch {
                            break
                        }
                        if Task.isCancelled { break }
                        let snap = silenceState.snapshot()
                        let now = Date()
                        if !snap.receivedFrame {
                            if cfg.firstFrameSec > 0 && now.timeIntervalSince(snap.openedAt) >= cfg.firstFrameSec {
                                silenceState.markFirstFrameTimedOut()
                                // P0-C: First-frame timeout cancels & rebuilds the local stream subscription
                                // without tearing down shared connection pools.
                                readerTask.cancel()
                                break
                            }
                            continue
                        }
                        guard now.timeIntervalSince(snap.lastFrameAt) >= threshold else { continue }
                        let stillRunning = await MainActor.run { () -> Bool in
                            guard let self else { return false }
                            return self.summaries.contains { s in
                                s.isActivelyWorking && (targetUuid == nil || s.originInstanceUuid == targetUuid)
                            }
                        }
                        if stillRunning {
                            silenceState.markRecycledByWatchdog()
                            await client.resetTransportConnectionPool(
                                reason: "summary_stream_active_silence_watchdog",
                                force: false,
                                includeStreaming: true,
                                includeUnary: false
                            )
                            readerTask.cancel()
                            break
                        } else {
                            let probeOk = (try? await client.getWorkspaceInfos(
                                instanceUuidOverride: targetUuid,
                                timeoutInterval: 8.0
                            )) != nil
                            if !probeOk {
                                silenceState.markRecycledByWatchdog()
                                await client.resetTransportConnectionPool(
                                    reason: "summary_stream_idle_probe_failed",
                                    force: false,
                                    includeStreaming: true,
                                    includeUnary: false
                                )
                                readerTask.cancel()
                                break
                            } else {
                                silenceState.markProbeHealthy()
                            }
                        }
                    }
                } : nil

                defer {
                    watchdogTask?.cancel()
                    readerTask.cancel()
                }

                do {
                    try await readerTask.value
                    let finalSnap = silenceState.snapshot()
                    if finalSnap.firstFrameTimedOut {
                        await MainActor.run {
                            self?.summaryStreamFirstFrameTimeoutCount += 1
                        }
                        throw AntigravityRPCError.httpError(
                            statusCode: 504,
                            body: "Summary stream first-frame TTFB timed out"
                        )
                    }
                    let wasWatchdogRecycled = finalSnap.recycledByWatchdog
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                            if self.localSummaryStreamTasks.isEmpty {
                                self.hasReceivedLocalStreamEvent = false
                            }
                            if wasWatchdogRecycled {
                                self.needsActiveChatCatchUpOnNextStreamFrame = true
                                self.summaryStreamSilenceRecycleCount += 1
                                self.recordConnectionDiagnostic(
                                    code: "stream-silence-recycle",
                                    detail: "Recycled silent summary stream via VPN watchdog; reconnecting"
                                )
                                self.lastStreamReopenAttemptAt = .distantPast
                                self.ensureSummaryEnvelopeStreamRunning()
                            }
                        }
                    }
                } catch is CancellationError where silenceState.snapshot().recycledByWatchdog {
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                            if self.localSummaryStreamTasks.isEmpty {
                                self.hasReceivedLocalStreamEvent = false
                            }
                            self.needsActiveChatCatchUpOnNextStreamFrame = true
                            self.summaryStreamSilenceRecycleCount += 1
                            self.recordConnectionDiagnostic(
                                code: "stream-silence-recycle",
                                detail: "Recycled silent summary stream via VPN watchdog; reconnecting"
                            )
                            self.lastStreamReopenAttemptAt = .distantPast
                            self.ensureSummaryEnvelopeStreamRunning()
                        }
                    }
                } catch is CancellationError where silenceState.snapshot().firstFrameTimedOut {
                    await MainActor.run {
                        guard let self,
                              self.summaryStreamGeneration == generation,
                              self.hostSwitchGeneration == boundHostGen else { return }
                        self.needsActiveChatCatchUpOnNextStreamFrame = true
                        self.summaryStreamFirstFrameTimeoutCount += 1
                        self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                        if self.localSummaryStreamTasks.isEmpty {
                            self.hasReceivedLocalStreamEvent = false
                        }
                        self.consecutiveSwiftSummaryStreamErrors += 1
                        if self.consecutiveSwiftSummaryStreamErrors >= ConnectionPowerPolicy.streamShortPollDegradationThreshold {
                            if !self.isSwiftSummaryStreamInShortPollingFallback {
                                self.isSwiftSummaryStreamInShortPollingFallback = true
                                self.recordConnectionDiagnostic(
                                    code: "stream-fallback-http-poll",
                                    detail: "Summary push stream TTFB timed out; using unary HTTP short-polling fallback"
                                )
                            }
                            self.nextSwiftSummaryStreamRetryAt = Date().addingTimeInterval(
                                ConnectionPowerPolicy.streamShortPollDegradedRetrySeconds
                            )
                        } else {
                            self.lastStreamReopenAttemptAt = .distantPast
                            self.ensureSummaryEnvelopeStreamRunning()
                        }
                    }
                } catch {
                    let isAuthError: Bool = {
                        if case AntigravityRPCError.unauthorized = error { return true }
                        return false
                    }()
                    let droppedAt = Date()
                    let isUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                    let shouldSleepAndProbe = await MainActor.run { () -> Bool in
                        guard let self,
                              self.summaryStreamGeneration == generation,
                              self.hostSwitchGeneration == boundHostGen else { return false }
                        self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                        self.needsActiveChatCatchUpOnNextStreamFrame = true
                        if self.localSummaryStreamTasks.isEmpty {
                            self.hasReceivedLocalStreamEvent = false
                        }
                        guard !Task.isCancelled,
                              !self.isNetworkingSuspended,
                              self.isDeviceNetworkReachable,
                              self.isLiveBackendConnected else { return false }
                        if !isAuthError && !isUnregistered {
                            self.consecutiveSwiftSummaryStreamErrors += 1
                            if self.consecutiveSwiftSummaryStreamErrors >= ConnectionPowerPolicy.streamShortPollDegradationThreshold {
                                if !self.isSwiftSummaryStreamInShortPollingFallback {
                                    self.isSwiftSummaryStreamInShortPollingFallback = true
                                    self.recordConnectionDiagnostic(
                                        code: "stream-fallback-http-poll",
                                        detail: "Summary push stream degraded; using unary HTTP short-polling fallback"
                                    )
                                }
                                self.nextSwiftSummaryStreamRetryAt = Date().addingTimeInterval(
                                    ConnectionPowerPolicy.streamShortPollDegradedRetrySeconds
                                )
                                return false
                            }
                        }
                        return true
                    }
                    guard shouldSleepAndProbe else { return }
                    if !isAuthError {
                        if !isUnregistered {
                            await client.resetTransportConnectionPool(
                                reason: "summary_stream_error",
                                force: false,
                                includeStreaming: true,
                                includeUnary: false,
                                triggeringError: error
                            )
                        }
                        // Always settle briefly (including on INSTANCE_NOT_REGISTERED / tunnel drops)
                        // so Desktop's ~1.2-1.5s WebChannel drain/reconnect cycle does not flash red Offline.
                        do {
                            try await Task.sleep(nanoseconds: 2_000_000_000)
                        } catch {
                            return
                        }
                    }
                    await MainActor.run {
                        guard let self,
                              !Task.isCancelled,
                              self.summaryStreamGeneration == generation,
                              self.hostSwitchGeneration == boundHostGen,
                              !self.isNetworkingSuspended,
                              self.isDeviceNetworkReachable,
                              self.isLiveBackendConnected else { return }
                        if !isAuthError && (self.lastBackendActivityAt > droppedAt || self.hasReceivedLocalStreamEvent) {
                            return
                        }
                        self.scheduleBoundedTargetRecheck(
                            delaySeconds: 0.0,
                            generation: boundHostGen,
                            reason: "swift summary stream error verify"
                        )
                    }
                }
            }
        }

        if cloudSummaryStreamTask == nil {
            let isRelayChannel = activeHost.channel == .cloudRelay
            let hasReachableRelayMac = availableRelayInstances.contains(where: \.status.isReachable)
            let cloudTargetUuid: String? = isRelayChannel ? activeHost.instanceId : nil
            // Chrome Remote Control parity: when Direct OnePlatform Cloud (`aicode.clients6.google.com`)
            // is active or all Desktop Macs are offline, NEVER open `JetboxSubscribeToSummaries(REMOTE_AICODE)`
            // through a Desktop Relay `StreamProxyCommand` tunnel.
            if !isRelayChannel || hasReachableRelayMac {
                cloudSummaryStreamTask = Task.detached(priority: .utility) { [weak self] in
                    if isRelayChannel {
                        let shouldFallback = await client.shouldFallbackCloudToDesktopRelay()
                        let canUseDirectCloud = await client.canUseDirectOnePlatformCloud()
                        if !shouldFallback || canUseDirectCloud {
                            await MainActor.run {
                                if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                                    self.cloudSummaryStreamTask = nil
                                }
                            }
                            return
                        }
                    }
                    let resolvedCloudTarget: String?
                    if cloudTargetUuid != nil {
                        resolvedCloudTarget = await client.currentPreferredCloudInstanceUuid() ?? cloudTargetUuid
                    } else {
                        resolvedCloudTarget = nil
                    }
                    let effectiveOriginUuid = resolvedCloudTarget ?? initialFallbackOriginUuid

                    let payloads: [[String: JSONValue]] = [
                        ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")],
                        ["backendType": .string("BACKEND_TYPE_REMOTE_AICODE")]
                    ]
                    for (idx, payload) in payloads.enumerated() {
                        guard !Task.isCancelled else { break }
                        guard let stream = try? await client.subscribeEnvelopeStream(
                            method: "JetboxSubscribeToSummaries",
                            requestPayload: payload,
                            instanceUuidOverride: resolvedCloudTarget,
                            allowCrossHostFailover: true
                        ) else {
                            break
                        }
                        do {
                            for try await event in stream {
                                guard !Task.isCancelled else { break }
                                let decodedBatch = AntigravityRPCClient.decodeJetboxSummariesEvent(
                                    event,
                                    forceCloud: true,
                                    originInstanceUuid: effectiveOriginUuid,
                                    originHostName: "Antigravity",
                                    cloudProjectsById: initialCloudProjectsById
                                )
                                let singleEvent = Self.extractSingleCascadeSummaryEvent(from: event)
                                let shouldContinue = await MainActor.run { () -> Bool in
                                    guard let self,
                                          !Task.isCancelled,
                                          self.summaryStreamGeneration == generation,
                                          self.hostSwitchGeneration == boundHostGen else { return false }
                                    if !self.hasReceivedCloudStreamEvent {
                                        self.hasReceivedCloudStreamEvent = true
                                    }
                                    self.lastBackendActivityAt = Date()
                                    self.applyDecodedJetboxSummaryBatch(
                                        upserts: decodedBatch.upserts,
                                        deletes: decodedBatch.deletes,
                                        singleEvent: singleEvent,
                                        forceCloud: true,
                                        originInstanceUuid: resolvedCloudTarget,
                                        originHostName: "Antigravity"
                                    )
                                    return true
                                }
                                if !shouldContinue { break }
                            }
                            break
                        } catch let AntigravityRPCError.httpError(_, body)
                            where idx == 0 && ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)?.lowercased() == "backend" {
                            continue
                        } catch {
                            break
                        }
                    }
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.cloudSummaryStreamTask = nil
                            self.hasReceivedCloudStreamEvent = false
                        }
                    }
                }
            }
        }
    }

    /// Non-blocking background pagination (`boq-jetski` `backfillWalk`) that merges older pages of
    /// Direct OnePlatform Cloud conversations after initial handshake completes.
    internal func backfillNextCloudConversationsPageIfNeeded() async {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              activeHost.channel == .cloudRelay,
              kmpEngine == nil,
              let client = rpcClient else {
            return
        }
        let boundGen = hostSwitchGeneration
        for _ in 0..<2 {
            guard !Task.isCancelled,
                  hostSwitchGeneration == boundGen,
                  !isNetworkingSuspended,
                  await client.hasPendingCloudConversationsPage() else {
                break
            }
            let extraPage = await client.fetchNextCloudConversationsPageIfAvailable(pageSize: 100)
            guard !Task.isCancelled, hostSwitchGeneration == boundGen, !extraPage.isEmpty else { break }

            var existingById = Dictionary(
                summaries.map { ($0.cascadeId, $0) },
                uniquingKeysWith: { first, _ in first }
            )
            var addedAny = false
            for incoming in extraPage where existingById[incoming.cascadeId] == nil {
                existingById[incoming.cascadeId] = incoming
                addedAny = true
            }
            guard addedAny else { continue }
            var merged = existingById.values.sorted { lhs, rhs in
                if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                return lhs.cascadeId < rhs.cascadeId
            }
            let existingCloudProjects = projects.filter { $0.runtime == .cloud && $0.cloudProjectId != nil }
            projects = Self.reconcileLiveProjects(
                workspaces: workspaces,
                summaries: &merged,
                existingProjects: projects,
                hostName: activeHost.hostname,
                cloudProjects: existingCloudProjects
            )
            summaries = merged
            await persistHostProjections(refreshedHostKeys: ["cloud"])
        }
    }

    /// Subscribes to Connect-RPC 5-byte framed `JetboxSubscribeToSummaries` stream (Local & Cloud)
    /// AND runs a power-aware foreground scheduler:
    /// - Screen off / background (`isNetworkingSuspended`): zero streams, zero timers, zero radio wakeups.
    /// - iPhone no network (`!isDeviceNetworkReachable`): zero requests until `NWPathMonitor` reports recovery.
    /// - Online idle: relies on push stream + lightweight single-RPC heartbeat (`30s–60s` Relay / `15s–30s` LAN).
    /// - Host offline: exponential backoff with jitter (`3s → 6s → 12s → 24s → 45s → 60s`, ×2 in Low Power Mode).
    ///
    /// Pass `isFullSyncUnderway` when the caller has just started a full sync itself, so the heartbeat waits
    /// the usual retry interval instead of sending the same requests again two seconds later.
    @discardableResult
    public func startSummarySubscriptionStream(
        preserveKmpStream: Bool = false,
        forceRestart: Bool = false,
        isFullSyncUnderway: Bool = false
    ) -> Bool {
        let requestedTargetKey = "\(activeHost.channel.rawValue)|\(selectedHostScope.id)|\(activeHost.instanceId)"
        if !forceRestart,
           activeSummaryStreamTargetKey == requestedTargetKey,
           isSummaryStreamHealthy,
           summaryPollingTask != nil {
            return true
        }
        if !preserveKmpStream || kmpEngine == nil {
            cancelAllSummaryStreams()
        }
        summaryPollingTask?.cancel()
        summaryPollingTask = nil

        guard !isVerificationMode, !isNetworkingSuspended else { return false }
        guard kmpEngine != nil || rpcClient != nil else { return false }

        startNetworkPathMonitoringIfNeeded()
        guard isDeviceNetworkReachable else {
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            return false
        }

        if isLiveBackendConnected && activeHost.isOnline {
            lastStreamReopenAttemptAt = .distantPast
            ensureActiveSummaryStreamRunning()
            activeSummaryStreamTargetKey = requestedTargetKey
            connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
        }

        let boundGeneration = hostSwitchGeneration
        summaryPollingToken &+= 1
        let pollingToken = summaryPollingToken
        summaryPollingTask = Task { [weak self] in
            var incompleteSyncAttempt = 0
            var lastFullSyncAttemptAt = isFullSyncUnderway ? Date() : Date.distantPast
            defer {
                if let self, self.summaryPollingToken == pollingToken {
                    self.summaryPollingTask = nil
                    self.isSleepingInOnlineHeartbeat = false
                    self.isInsideSummaryPollingTick = false
                }
            }
            while !Task.isCancelled {
                let sleepPlan: (seconds: TimeInterval, isOnlineSleep: Bool)? = {
                    guard let self,
                          self.hostSwitchGeneration == boundGeneration,
                          !self.isNetworkingSuspended,
                          self.isDeviceNetworkReachable,
                          (self.hasPairedBackend || self.isLiveBackendConnected) else {
                        return nil
                    }
                    let isLowPower = self.isLowPowerModeEnabled
                    let hasActiveTasks = self.hasActiveLiveTasks
                    if self.isLiveBackendConnected && self.activeHost.isOnline {
                        let isRelay = (self.activeHost.channel == .cloudRelay)
                        let streamHealthy = self.isSummaryStreamHealthy
                        let reachableLocalCount = self.availableRelayInstances.filter(\.status.isReachable).count
                        let hasIncompleteSync = self.hasIncompleteSummarySync
                        let needsFastLocalSync = self.needsActiveLocalFullSyncPolling(
                            isRelay: isRelay,
                            streamHealthy: streamHealthy,
                            reachableLocalCount: reachableLocalCount
                        )
                        let needsFastCloudSync = isRelay
                            && self.isCloudOnline
                            && !self.isCloudReauthRequired
                            && self.hasActiveCloudLiveTasks
                        let needsFastActivePoll = needsFastLocalSync || needsFastCloudSync
                        let baseHeartbeat = isRelay
                            ? ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                                isLowPowerMode: isLowPower,
                                isExpensiveNetwork: self.isNetworkExpensiveOrConstrained
                            )
                            : ConnectionPowerPolicy.onlineHeartbeatInterval(
                                channel: self.activeHost.channel,
                                isLowPowerMode: isLowPower,
                                isExpensiveNetwork: self.isNetworkExpensiveOrConstrained,
                                isStreamHealthy: streamHealthy
                            )
                        let activeSync = ConnectionPowerPolicy.activeLiveSyncInterval(
                            channel: self.activeHost.channel,
                            isLowPowerMode: isLowPower
                        )
                        let heartbeatInterval: TimeInterval = {
                            if needsFastActivePoll { return min(baseHeartbeat, activeSync) }
                            guard hasIncompleteSync else { return baseHeartbeat }
                            return min(
                                baseHeartbeat,
                                ConnectionPowerPolicy.incompleteSyncRetryInterval(attempt: incompleteSyncAttempt)
                            )
                        }()
                        let referenceActivity: Date = {
                            // An incomplete sync never moves `lastFullSyncAt`, so count from the last try as well.
                            if needsFastLocalSync || hasIncompleteSync {
                                return max(self.lastFullSyncAt, lastFullSyncAttemptAt)
                            }
                            if needsFastCloudSync { return max(self.lastFullSyncAt, self.lastCloudActiveSyncAt) }
                            return isRelay ? self.lastRelayTopologyProbeAt : self.lastBackendActivityAt
                        }()
                        let elapsedSinceActivity = Date().timeIntervalSince(referenceActivity)
                        return (max(2.0, heartbeatInterval - elapsedSinceActivity), true)
                    } else {
                        if self.isAnyCloudSignInSheetPresented
                            || (self.activeHost.channel == .cloudRelay && self.isCloudReauthRequired) {
                            return nil
                        }
                        let attempt = self.reconnectAttemptCount
                        let baseDelay = ConnectionPowerPolicy.offlineBackoffDelay(
                            attempt: attempt,
                            isLowPowerMode: isLowPower,
                            applyJitter: true
                        )
                        let hasActiveCloudTasks = self.isCloudOnline && !self.isCloudReauthRequired && hasActiveTasks
                        let delaySeconds = hasActiveCloudTasks
                            ? min(
                                baseDelay,
                                ConnectionPowerPolicy.activeLiveSyncInterval(
                                    channel: self.activeHost.channel,
                                    isLowPowerMode: isLowPower
                                )
                            )
                            : baseDelay
                        self.nextReconnectAt = Date().addingTimeInterval(delaySeconds)
                        self.connectionLifecyclePhase = .offlineBackoff(
                            attempt: attempt,
                            nextRetrySeconds: delaySeconds
                        )
                        return (delaySeconds, false)
                    }
                }()
                guard let sleepPlan else { break }

                if let self {
                    self.isSleepingInOnlineHeartbeat = sleepPlan.isOnlineSleep
                }
                try? await Task.sleep(nanoseconds: UInt64(sleepPlan.seconds * 1_000_000_000))
                if let self {
                    self.isSleepingInOnlineHeartbeat = false
                }
                guard let self,
                      !Task.isCancelled,
                      self.hostSwitchGeneration == boundGeneration,
                      !self.isNetworkingSuspended,
                      self.isDeviceNetworkReachable,
                      (self.hasPairedBackend || self.isLiveBackendConnected) else {
                    break
                }

                if self.isLiveBackendConnected && self.activeHost.isOnline {
                    let streamHealthy = self.isSummaryStreamHealthy
                    let isRelay = (self.activeHost.channel == .cloudRelay)
                    let reachableLocalCount = self.availableRelayInstances.filter(\.status.isReachable).count
                    let nowNeedsFastLocalSync = self.needsActiveLocalFullSyncPolling(
                        isRelay: isRelay,
                        streamHealthy: streamHealthy,
                        reachableLocalCount: reachableLocalCount
                    )
                    let nowNeedsFastCloudSync = isRelay
                        && self.isCloudOnline
                        && !self.isCloudReauthRequired
                        && self.hasActiveCloudLiveTasks
                    let nowNeedsFastPoll = nowNeedsFastLocalSync || nowNeedsFastCloudSync
                    let baseHeartbeat = isRelay
                        ? ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                            isLowPowerMode: self.isLowPowerModeEnabled,
                            isExpensiveNetwork: self.isNetworkExpensiveOrConstrained
                        )
                        : ConnectionPowerPolicy.onlineHeartbeatInterval(
                            channel: self.activeHost.channel,
                            isLowPowerMode: self.isLowPowerModeEnabled,
                            isExpensiveNetwork: self.isNetworkExpensiveOrConstrained,
                            isStreamHealthy: streamHealthy
                        )
                    let activeSyncInterval = ConnectionPowerPolicy.activeLiveSyncInterval(
                        channel: self.activeHost.channel,
                        isLowPowerMode: self.isLowPowerModeEnabled
                    )
                    let onlineFullSyncInterval = ConnectionPowerPolicy.onlineFullSyncInterval(
                        channel: self.activeHost.channel,
                        isLowPowerMode: self.isLowPowerModeEnabled
                    )
                    let heartbeatInterval = nowNeedsFastPoll ? min(baseHeartbeat, activeSyncInterval) : baseHeartbeat
                    let localFullSyncInterval = nowNeedsFastLocalSync ? activeSyncInterval : onlineFullSyncInterval
                    let incompleteRetryInterval = ConnectionPowerPolicy.incompleteSyncRetryInterval(
                        attempt: incompleteSyncAttempt
                    )
                    // Running tasks keep their own pace while another host has not answered.
                    let isIncompleteRetryDue = Date().timeIntervalSince(lastFullSyncAttemptAt)
                        >= (nowNeedsFastLocalSync ? min(incompleteRetryInterval, activeSyncInterval) : incompleteRetryInterval)
                    let needsFullSync = !streamHealthy
                        || (self.hasIncompleteSummarySync
                            ? isIncompleteRetryDue
                            : Date().timeIntervalSince(self.lastFullSyncAt) >= localFullSyncInterval)
                    let needsCloudOnlySync = !needsFullSync
                        && nowNeedsFastCloudSync
                        && Date().timeIntervalSince(max(self.lastFullSyncAt, self.lastCloudActiveSyncAt)) >= activeSyncInterval
                    let referenceActivity: Date = {
                        if nowNeedsFastLocalSync { return self.lastFullSyncAt }
                        if nowNeedsFastCloudSync { return max(self.lastFullSyncAt, self.lastCloudActiveSyncAt) }
                        return isRelay ? self.lastRelayTopologyProbeAt : self.lastBackendActivityAt
                    }()
                    let refreshedElapsed = Date().timeIntervalSince(referenceActivity)

                    let smartDecision = self.kmpEngine?.evaluateSmartHeartbeatDecision(
                        isReadingActiveChat: !self.activeCascadeId.isEmpty
                    )
                    if let smartDecision {
                        if smartDecision.triggerReason == "discovery-backoff" { continue }
                        if smartDecision.isSkipPassiveFresh && !needsFullSync && !needsCloudOnlySync {
                            self.lastBackendActivityAt = Date()
                            continue
                        }
                        if smartDecision.shouldVerifySessionSync && !self.activeCascadeId.isEmpty,
                           self.routingSummary(for: self.activeCascadeId).map({
                               !self.hasFreshRunningTail(self.activeCascadeId, summary: $0)
                           }) ?? true {
                            self.syncStepsForCascade(
                                self.activeCascadeId,
                                pollUntilIdle: false,
                                forceRefresh: false,
                                cancelInFlight: false,
                                preserveEmptyLoadError: true
                            )
                            if !smartDecision.shouldProbeTargetLiveness
                                && !smartDecision.shouldRefreshRelayList
                                && !needsFullSync
                                && !needsCloudOnlySync {
                                continue
                            }
                        }
                    } else if refreshedElapsed < heartbeatInterval * 0.8 && !needsFullSync && !needsCloudOnlySync {
                        // Pure-Swift fallback: skip redundant heartbeat if recent activity already proved freshness
                        continue
                    }

                    // Never fire background summary/heartbeat RPCs while the user is actively
                    // scrolling or paging earlier history — defer cleanly to eliminate contention.
                    if self.isUiBusyForPreload
                        || self.loadingEarlierHistoryCascadeId != nil
                        || self.earlierHistoryPageTask != nil {
                        try? await Task.sleep(nanoseconds: 1_200_000_000)
                        continue
                    }

                    self.isInsideSummaryPollingTick = true
                    defer { self.isInsideSummaryPollingTick = false }
                    await self.performLightweightHeartbeatTick(
                        allowFullReconciliation: needsFullSync,
                        cloudOnlyReconciliation: needsCloudOnlySync,
                        smartDecision: smartDecision
                    )
                    if needsFullSync {
                        lastFullSyncAttemptAt = Date()
                        incompleteSyncAttempt = self.hasIncompleteSummarySync ? incompleteSyncAttempt + 1 : 0
                    }
                } else {
                    self.isInsideSummaryPollingTick = true
                    defer { self.isInsideSummaryPollingTick = false }
                    let recovered = await self.performOfflineRecoveryProbe()
                    if !recovered {
                        self.reconnectAttemptCount = min(
                            self.reconnectAttemptCount + 1,
                            ConnectionPowerPolicy.offlineBackoffScheduleSeconds.count
                        )
                    }
                }
            }
        }
        return false
    }

    /// Ensures the foreground offline recovery backoff loop is running immediately after a host
    /// transitions offline outside a heartbeat tick (e.g. KMP stream drop, send/sync failure, or
    /// cancelled reconnect) instead of remaining asleep on a 15-50s online heartbeat or stalled at `nil`.
    internal func ensureOfflineRecoveryLoopRunning() {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              hasPairedBackend,
              !isAnyCloudSignInSheetPresented,
              !(activeHost.channel == .cloudRelay && isCloudReauthRequired),
              (kmpEngine != nil || rpcClient != nil),
              (!isLiveBackendConnected || !activeHost.isOnline) else {
            return
        }
        guard !isInsideSummaryPollingTick else { return }
        if summaryPollingTask == nil || summaryPollingTask?.isCancelled == true || isSleepingInOnlineHeartbeat {
            startSummarySubscriptionStream(preserveKmpStream: true)
        }
    }

    /// Resolves the freshest known display name for a local host UUID from `availableRelayInstances` / `hosts`,
    /// falling back cleanly to `fallback` or `activeHost.hostname`.
    public func resolvedHostName(forInstanceUuid instanceUuid: String?, fallback: String? = nil) -> String {
        if let uuid = instanceUuid, !uuid.isEmpty {
            if let inst = availableRelayInstances.first(where: { $0.uuid == uuid }) {
                return inst.name
            }
            if let host = hosts.first(where: { $0.instanceId == uuid }) {
                return host.hostname
            }
            if activeHost.instanceId == uuid {
                return activeHost.hostname
            }
        }
        if let fallback, !fallback.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return fallback
        }
        return activeHost.hostname
    }

    /// Returns live online status for a specific host UUID (consistent with per-device Relay reachability).
    public func isHostOnline(forInstanceUuid instanceUuid: String?) -> Bool {
        guard hasPairedBackend else { return true }
        return isLocalHostOnline(instanceId: instanceUuid, hostname: nil)
    }

    internal func syncRelayInstancesToHosts(
        _ listedInstances: [RelayInstanceInfo],
        latencyMs: Int? = nil,
        preferredActiveInstance: RelayInstanceInfo? = nil,
        persistKeychainIfChanged: Bool = true
    ) {
        let relayInstances = withoutRemovedHosts(listedInstances)
        let preferredActiveInstance = preferredActiveInstance.flatMap { withoutRemovedHosts([$0]).first }
        guard !relayInstances.isEmpty else { return }
        lastRelayTopologyProbeAt = Date()
        let previousActiveId = activeHost.instanceId
        let previousActiveHostname = activeHost.hostname
        if Self.relayInstancesHaveSemanticDifference(availableRelayInstances, relayInstances) {
            availableRelayInstances = relayInstances
        }

        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
        let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let effectiveLatency = latencyMs ?? lastPingLatencyMs ?? activeHost.latencyMs
        let seenIds = Set(relayInstances.map(\.uuid))

        // Batch all `hosts` mutations in a local array and commit at most once so heartbeat ticks
        // never fire per-instance `@Observable` invalidation storms on Home/Drawer views.
        var updatedHosts = hosts
        updatedHosts.removeAll { $0.instanceId == "unpaired" }
        let existingLatencyById = Dictionary(
            updatedHosts.map { ($0.instanceId, $0.latencyMs) },
            uniquingKeysWith: { first, _ in first }
        )

        for inst in relayInstances {
            let instURL = URL(string: "\(originPrefix)/r/\(inst.uuid)") ?? activeHost.endpointURL
            let peerLatency = inst.status.isReachable ? effectiveLatency : (existingLatencyById[inst.uuid] ?? 0)
            let peerHost = RemoteHostInstance(
                instanceId: inst.uuid,
                hostname: inst.name,
                version: inst.version,
                channel: .cloudRelay,
                endpointURL: instURL,
                isOnline: inst.status.isReachable,
                latencyMs: peerLatency
            )
            if let idx = updatedHosts.firstIndex(where: { $0.instanceId == inst.uuid }) {
                updatedHosts[idx] = peerHost
                updatedHosts.removeAll {
                    $0.channel == .cloudRelay && $0.instanceId != inst.uuid && $0.instanceId == inst.name
                }
            } else if let slugIdx = updatedHosts.firstIndex(where: { $0.channel == .cloudRelay && $0.instanceId == inst.name }) {
                updatedHosts[slugIdx] = peerHost
            } else {
                updatedHosts.append(peerHost)
            }
        }

        // Any previously cached Cloud Relay device absent from the latest ListInstances snapshot is no longer online
        for idx in updatedHosts.indices where updatedHosts[idx].channel == .cloudRelay && !seenIds.contains(updatedHosts[idx].instanceId) {
            updatedHosts[idx].isOnline = false
        }

        var nextActiveHost = activeHost
        if let activeInst = preferredActiveInstance {
            let nextURL = URL(string: "\(originPrefix)/r/\(activeInst.uuid)") ?? activeHost.endpointURL
            let refreshedLatency = activeInst.status.isReachable
                ? effectiveLatency
                : (existingLatencyById[activeInst.uuid] ?? activeHost.latencyMs)
            let refreshedHost = RemoteHostInstance(
                instanceId: activeInst.uuid,
                hostname: activeInst.name,
                version: activeInst.version,
                channel: .cloudRelay,
                endpointURL: nextURL,
                isOnline: activeInst.status.isReachable,
                latencyMs: refreshedLatency
            )
            nextActiveHost = refreshedHost
            if let idx = updatedHosts.firstIndex(where: { $0.instanceId == refreshedHost.instanceId }) {
                updatedHosts[idx] = refreshedHost
            } else {
                updatedHosts.insert(refreshedHost, at: 0)
            }
        } else if nextActiveHost.channel == .cloudRelay {
            if let matchedActive = relayInstances.first(where: { $0.uuid == nextActiveHost.instanceId }) {
                nextActiveHost.hostname = matchedActive.name
                nextActiveHost.version = matchedActive.version
                nextActiveHost.isOnline = matchedActive.status.isReachable
                if matchedActive.status.isReachable {
                    nextActiveHost.latencyMs = effectiveLatency
                }
            } else if nextActiveHost.instanceId != "unpaired" && !nextActiveHost.instanceId.isEmpty {
                // Active Cloud Relay device disappeared from authoritative ListInstances roster -> mark offline cleanly.
                nextActiveHost.isOnline = false
            }
        }

        if Self.hostsHaveSemanticDifference(updatedHosts, hosts) {
            hosts = updatedHosts
        }
        if Self.hostHasSemanticDifference(nextActiveHost, activeHost) {
            activeHost = nextActiveHost
        }
        if activeHost.channel == .cloudRelay && !activeHost.isOnline && isLiveBackendConnected {
            isLiveBackendConnected = false
            ensureOfflineRecoveryLoopRunning()
        }
        if isLiveBackendConnected && activeHost.isOnline {
            let nextStatusText: String
            if let pingMs = latencyMs ?? lastPingLatencyMs {
                nextStatusText = "Connected · \(activeHost.hostname) · \(pingMs)ms"
            } else {
                nextStatusText = "Connected · \(activeHost.hostname)"
            }
            if connectionStatusText != nextStatusText {
                connectionStatusText = nextStatusText
            }
        } else if hasPairedBackend && !activeHost.isOnline {
            let isLocalScope: Bool = {
                if case .localHost = selectedHostScope { return true }
                return false
            }()
            let nextStatusText = (activeHost.channel == .cloudRelay && isCloudOnline && !isCloudReauthRequired && !isLocalScope)
                ? "Cloud Online · Local hosts offline"
                : "Offline · \(activeHost.hostname)"
            if connectionStatusText != nextStatusText {
                connectionStatusText = nextStatusText
            }
        }

        var newNameByUuid: [String: String] = [:]
        var reachableReplacementByOfflineUuid: [String: RelayInstanceInfo] = [:]
        let reachableRelays = relayInstances.filter(\.status.isReachable)
        for inst in relayInstances {
            newNameByUuid[inst.uuid] = inst.name
            if !inst.status.isReachable {
                if let replacement = reachableRelays.first(where: {
                    $0.uuid != inst.uuid
                        && $0.matchesRotatedFamily(as: inst.name)
                }) {
                    reachableReplacementByOfflineUuid[inst.uuid] = replacement
                }
            }
        }
        newNameByUuid[activeHost.instanceId] = activeHost.hostname

        let prevInstInList = relayInstances.first(where: { $0.uuid == previousActiveId })
        let activeUuidRotated = previousActiveId != activeHost.instanceId
            && previousActiveId != "unpaired"
            && previousActiveId != "auto"
            && !previousActiveId.isEmpty
            && (prevInstInList == nil || (!prevInstInList!.status.isReachable && activeHost.isOnline && (prevInstInList!.name == activeHost.hostname || prevInstInList!.sameHostFamily(as: activeHost.hostname))))
        let activeNameChanged = previousActiveHostname != activeHost.hostname
        let previousNameStillPresent = newNameByUuid.values.contains(previousActiveHostname)

        var updatedWorkspaces = workspaces
        var workspacesChanged = false
        for idx in updatedWorkspaces.indices where !updatedWorkspaces[idx].isCloud {
            if let u = updatedWorkspaces[idx].originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    if updatedWorkspaces[idx].originInstanceUuid != replacement.uuid || updatedWorkspaces[idx].originHostName != replacement.name {
                        updatedWorkspaces[idx].originInstanceUuid = replacement.uuid
                        updatedWorkspaces[idx].originHostName = replacement.name
                        workspacesChanged = true
                    }
                } else if activeUuidRotated && u == previousActiveId {
                    if updatedWorkspaces[idx].originInstanceUuid != activeHost.instanceId || updatedWorkspaces[idx].originHostName != activeHost.hostname {
                        updatedWorkspaces[idx].originInstanceUuid = activeHost.instanceId
                        updatedWorkspaces[idx].originHostName = activeHost.hostname
                        workspacesChanged = true
                    }
                } else if let freshName = newNameByUuid[u], updatedWorkspaces[idx].originHostName != freshName {
                    updatedWorkspaces[idx].originHostName = freshName
                    workspacesChanged = true
                }
            } else if activeNameChanged && !previousNameStillPresent && updatedWorkspaces[idx].originHostName == previousActiveHostname {
                updatedWorkspaces[idx].originHostName = activeHost.hostname
                workspacesChanged = true
            }
        }
        if workspacesChanged {
            workspaces = updatedWorkspaces
        }

        var updatedSummaries = summaries
        var summariesChanged = false
        for idx in updatedSummaries.indices where !updatedSummaries[idx].isCloud {
            if let u = updatedSummaries[idx].originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    updatedSummaries[idx].originInstanceUuid = replacement.uuid
                    updatedSummaries[idx].originHostName = replacement.name
                    summariesChanged = true
                } else if activeUuidRotated && u == previousActiveId {
                    updatedSummaries[idx].originInstanceUuid = activeHost.instanceId
                    updatedSummaries[idx].originHostName = activeHost.hostname
                    summariesChanged = true
                } else if let freshName = newNameByUuid[u] {
                    if updatedSummaries[idx].originHostName != freshName {
                        updatedSummaries[idx].originHostName = freshName
                        summariesChanged = true
                    }
                }
            } else if activeNameChanged && !previousNameStillPresent && updatedSummaries[idx].originHostName == previousActiveHostname {
                updatedSummaries[idx].originHostName = activeHost.hostname
                summariesChanged = true
            }
        }
        if summariesChanged {
            summaries = updatedSummaries
        }

        var updatedProjects = projects
        var projectsChanged = false
        for idx in updatedProjects.indices where updatedProjects[idx].runtime != .cloud {
            if let u = updatedProjects[idx].originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    updatedProjects[idx].originInstanceUuid = replacement.uuid
                    updatedProjects[idx].hostName = replacement.name
                    if updatedProjects[idx].isNoProject {
                        updatedProjects[idx].pathDisplay = "Unassigned · \(replacement.name)"
                    }
                    projectsChanged = true
                } else if activeUuidRotated && u == previousActiveId {
                    updatedProjects[idx].originInstanceUuid = activeHost.instanceId
                    updatedProjects[idx].hostName = activeHost.hostname
                    if updatedProjects[idx].isNoProject {
                        updatedProjects[idx].pathDisplay = "Unassigned · \(activeHost.hostname)"
                    }
                    projectsChanged = true
                } else if let freshName = newNameByUuid[u] {
                    if updatedProjects[idx].hostName != freshName {
                        updatedProjects[idx].hostName = freshName
                        if updatedProjects[idx].isNoProject {
                            updatedProjects[idx].pathDisplay = "Unassigned · \(freshName)"
                        }
                        projectsChanged = true
                    }
                }
            } else if activeNameChanged && !previousNameStillPresent && updatedProjects[idx].hostName == previousActiveHostname {
                updatedProjects[idx].hostName = activeHost.hostname
                if updatedProjects[idx].isNoProject {
                    updatedProjects[idx].pathDisplay = "Unassigned · \(activeHost.hostname)"
                }
                projectsChanged = true
            }
        }
        if projectsChanged {
            projects = updatedProjects
        }
        replaceStrandedDefaultProject()

        // Reconcile any active unsent pending draft's target host UUID/name when a host rotates after restart.
        if var draft = pendingDraftConversation, !draft.isCloud {
            if let u = draft.originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    draft.originInstanceUuid = replacement.uuid
                    draft.originHostName = replacement.name
                    pendingDraftConversation = draft
                } else if activeUuidRotated && u == previousActiveId {
                    draft.originInstanceUuid = activeHost.instanceId
                    draft.originHostName = activeHost.hostname
                    pendingDraftConversation = draft
                } else if let freshName = newNameByUuid[u], draft.originHostName != freshName {
                    draft.originHostName = freshName
                    pendingDraftConversation = draft
                }
            }
        }

        // Keep Swift `rpcClient` relay topology in sync with KMP/store updates so Swift-backed
        // RPCs (e.g. Automations fallback, ManageSidecar) never read a stale offline roster.
        if activeHost.channel == .cloudRelay, let client = rpcClient {
            let syncUuid = activeHost.instanceId
            let syncAuthUser = activeAuthUser
            let syncInstances = relayInstances
            Task {
                await client.seedRelayState(
                    resolvedInstanceUuid: syncUuid,
                    authUser: syncAuthUser,
                    relayApiKey: nil,
                    relayInstances: syncInstances
                )
            }
        }

        if !isVerificationMode && (projectsChanged || summariesChanged) {
            let localHostsSnapshot = pairedLocalHosts
            let storeRef = projectionStore
            Task { [weak self] in
                await self?.persistHostProjections()
                if !localHostsSnapshot.isEmpty {
                    await storeRef.saveKnownHosts(localHostsSnapshot)
                }
            }
        } else if !isVerificationMode && !pairedLocalHosts.isEmpty {
            let localHostsSnapshot = pairedLocalHosts
            let storeRef = projectionStore
            Task {
                await storeRef.saveKnownHosts(localHostsSnapshot)
            }
        }

        if persistKeychainIfChanged
            && !isVerificationMode
            && hasPairedBackend
            && activeHost.channel == .cloudRelay
            && (activeNameChanged || previousActiveId != activeHost.instanceId) {
            let updatedHostname = activeHost.hostname
            let updatedUuid = activeHost.instanceId
            let updatedEndpoint = activeHost.endpointURL.absoluteString
            let updatedAuthUser = activeAuthUser
            persistPairedHostLaunchHint(
                PairedHostLaunchHint(
                    instanceId: updatedUuid,
                    hostname: updatedHostname,
                    channel: .cloudRelay,
                    endpointURLString: updatedEndpoint
                )
            )
            persistActiveRelayHostCredentialsAsync(host: activeHost, authUser: updatedAuthUser)
        }
        reconcileSelectedHostScopeWithHosts()
    }

    internal func applyRelayProbeMetadata(
        _ rawProbe: HostReachabilityProbeResult,
        allowCrossHostFallback: Bool
    ) {
        let wasOnline = isLiveBackendConnected && activeHost.isOnline
        let isVerifiedRecovery = rawProbe.targetVerified && rawProbe.targetVerificationSource != "fresh_evidence"
        let probe: HostReachabilityProbeResult
        if rawProbe.isSelectedHostOnline && !wasOnline && activeHost.channel == .cloudRelay && !isVerifiedRecovery {
            let targetId = rawProbe.activeRelayInstance?.uuid ?? activeHost.instanceId
            let downgradedInstances = rawProbe.availableRelayInstances.map { inst in
                inst.uuid == targetId ? inst.withStatus(.disconnected) : inst
            }
            let downgradedActive = rawProbe.activeRelayInstance.map { inst in
                inst.uuid == targetId ? inst.withStatus(.disconnected) : inst
            }
            probe = HostReachabilityProbeResult(
                latencyMs: rawProbe.latencyMs,
                availableRelayInstances: downgradedInstances,
                activeRelayInstance: downgradedActive,
                relayTopologyChanged: rawProbe.relayTopologyChanged,
                relayMetadataChanged: rawProbe.relayMetadataChanged,
                isSelectedHostOnline: false,
                isCloudReachable: rawProbe.isCloudReachable,
                controlPlaneRttMs: rawProbe.controlPlaneRttMs,
                targetLatencyMs: rawProbe.targetLatencyMs,
                targetVerified: false,
                targetVerificationSource: rawProbe.targetVerificationSource,
                targetEvidenceAgeMs: rawProbe.targetEvidenceAgeMs
            )
        } else {
            probe = rawProbe
        }
        if probe.isSelectedHostOnline || (activeHost.channel == .cloudRelay && probe.isCloudReachable) {
            lastPingLatencyMs = probe.latencyMs
        } else if lastPingLatencyMs != nil {
            lastPingLatencyMs = nil
        }
        let approvedActiveInst: RelayInstanceInfo? = {
            guard let activeInst = probe.activeRelayInstance else { return nil }
            let matchesCurrentOrFamily = activeInst.uuid == activeHost.instanceId
                || activeInst.matches(identifier: activeHost.hostname)
                || activeInst.sameHostFamily(as: activeHost.hostname)
            return (allowCrossHostFallback || matchesCurrentOrFamily) ? activeInst : nil
        }()
        let rotatedLocalScopeTarget: RelayInstanceInfo? = {
            guard case .localHost(let scopeId, let scopeName) = selectedHostScope,
                  let activeInst = approvedActiveInst,
                  activeInst.status.isReachable,
                  activeInst.uuid != scopeId,
                  !probe.availableRelayInstances.contains(where: { $0.uuid == scopeId && $0.status.isReachable }),
                  activeInst.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != scopeName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
                  activeInst.sameHostFamily(as: scopeName) else {
                return nil
            }
            return activeInst
        }()

        if !probe.availableRelayInstances.isEmpty {
            syncRelayInstancesToHosts(
                probe.availableRelayInstances,
                latencyMs: probe.latencyMs,
                preferredActiveInstance: approvedActiveInst
            )
            if let rotated = rotatedLocalScopeTarget {
                selectedHostScope = .localHost(id: rotated.uuid, name: rotated.name)
                persistSelectedHostScope()
            }
        } else if let activeInst = approvedActiveInst {
            if probe.isSelectedHostOnline {
                syncRelayInstancesToHosts(
                    [activeInst],
                    latencyMs: probe.latencyMs,
                    preferredActiveInstance: activeInst
                )
            } else {
                let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
                let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                let nextURL = URL(string: "\(originPrefix)/r/\(activeInst.uuid)") ?? activeHost.endpointURL
                let refreshedHost = RemoteHostInstance(
                    instanceId: activeInst.uuid,
                    hostname: activeInst.name,
                    version: activeInst.version,
                    channel: .cloudRelay,
                    endpointURL: nextURL,
                    isOnline: false,
                    latencyMs: probe.latencyMs
                )
                activeHost = refreshedHost
                if let idx = hosts.firstIndex(where: { $0.instanceId == refreshedHost.instanceId }) {
                    hosts[idx] = refreshedHost
                } else {
                    hosts.insert(refreshedHost, at: 0)
                }
                reconcileSelectedHostScopeWithHosts()
            }
        } else {
            var updatedHost = activeHost
            if probe.isSelectedHostOnline {
                updatedHost.latencyMs = probe.latencyMs
            }
            updatedHost.isOnline = probe.isSelectedHostOnline
            if updatedHost != activeHost {
                activeHost = updatedHost
            }
            if let idx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }),
               hosts[idx] != updatedHost {
                hosts[idx] = updatedHost
            }
        }
        if probe.targetVerified && probe.isSelectedHostOnline, let verified = probe.activeRelayInstance {
            hostSyncHealthTracker.recordHeartbeatProbeSuccess(hostId: verified.uuid)
            syncHealthRevision &+= 1
        }
        let isOnlineNow = probe.isSelectedHostOnline && activeHost.isOnline
        if isOnlineNow || (activeHost.channel == .cloudRelay && probe.isCloudReachable) {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            shouldClearCookiesOnNextCloudReauth = false
        }
        let cloudOnlineNow: Bool
        if !isDeviceNetworkReachable {
            cloudOnlineNow = false
        } else if activeHost.channel == .cloudRelay {
            cloudOnlineNow = (probe.isCloudReachable || isOnlineNow || isCloudOnline) && !isCloudReauthRequired
        } else {
            cloudOnlineNow = isOnlineNow
        }
        let isLocalHostScope: Bool = {
            if case .localHost = selectedHostScope { return true }
            return false
        }()
        isLiveBackendConnected = isOnlineNow
        isCloudOnline = cloudOnlineNow
        if isOnlineNow {
            connectionErrorText = nil
            connectionStatusText = "Connected · \(activeHost.hostname) · \(probe.latencyMs)ms"
            connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
        } else {
            if cloudOnlineNow && activeHost.channel == .cloudRelay && !isLocalHostScope {
                connectionErrorText = nil
                connectionStatusText = "Cloud Online · Local hosts offline"
            } else {
                connectionStatusText = "Offline · \(activeHost.hostname)"
            }
            if !isNetworkingSuspended && isDeviceNetworkReachable && hasPairedBackend {
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: reconnectAttemptCount,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
            }
        }
    }

    /// Lightweight summary reconciliation used by iOS Dynamic Island's background grace window
    /// while active runs are in flight. Never runs when offline or suspended.
    public func refreshActiveLiveProgressOnce() async {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              hasPairedBackend,
              (kmpEngine != nil || rpcClient != nil) else {
            return
        }
        if isLiveBackendConnected && activeHost.isOnline {
            await refreshWorkspacesAndSummaries(
                forceFullSync: false,
                includeAutomations: false,
                skipRelayMetadataProbe: true
            )
        } else if isCloudOnline && !isCloudReauthRequired {
            await refreshWorkspacesAndSummaries(
                forceFullSync: false,
                includeAutomations: false,
                skipRelayMetadataProbe: true,
                targetScope: .antigravityCloud
            )
        }
    }

    /// Background-safe summary + priority tail-step refresh for Apple Watch live sync.
    /// Works even while iOS foreground networking is suspended by reusing the per-cycle warm
    /// transport pool (`ensureBackgroundActionTransportReady`), refreshing summaries via KMP or
    /// Swift RPC, and tail-syncing up to 2 priority sessions (Watch's focused session + top
    /// waiting/running session whose loaded steps are empty or behind).
    public func refreshForWatchSync(focusCascadeId: String? = nil) async {
        guard !isVerificationMode,
              isDeviceNetworkReachable,
              (hasPairedBackend || isLiveBackendConnected),
              (kmpEngine != nil || rpcClient != nil) else {
            return
        }
        let generation = hostSwitchGeneration
        if isNetworkingSuspended {
            await ensureBackgroundActionTransportReady(reason: "watch-sync")
            guard hostSwitchGeneration == generation else { return }
        }
        let targetScope: AgentsHostFilterScope? = {
            if isLiveBackendConnected && activeHost.isOnline {
                return nil
            }
            if isCloudOnline && !isCloudReauthRequired {
                return .antigravityCloud
            }
            return nil
        }()
        await refreshWorkspacesAndSummaries(
            forceFullSync: false,
            includeAutomations: false,
            skipRelayMetadataProbe: true,
            targetScope: targetScope,
            expectedGeneration: generation,
            silent: true,
            allowWhileNetworkingSuspended: true
        )
        guard hostSwitchGeneration == generation else { return }
        await settleApprovalsForWatchSync(focusCascadeId: focusCascadeId)
        guard hostSwitchGeneration == generation else { return }

        var prioritySummaries: [CascadeSummary] = []
        var seenCascadeIds = Set<String>()

        if let rawFocus = focusCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines),
           !rawFocus.isEmpty,
           let focused = summaries.first(where: {
               $0.cascadeId == rawFocus || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, rawFocus)
           }) {
            prioritySummaries.append(focused)
            seenCascadeIds.insert(focused.cascadeId)
        }

        let candidates = summaries
            .filter { !seenCascadeIds.contains($0.cascadeId) }
            .filter { summary in
                let isActive = summary.status == .waiting || summary.status == .blocked
                    || summary.status == .inProgress || summary.status == .pending
                guard isActive else { return false }
                let loaded = stepsByCascadeId[summary.cascadeId] ?? []
                if loaded.isEmpty { return true }
                if loaded.count < summary.stepCount { return true }
                if (summary.status == .waiting || summary.status == .blocked),
                   !loaded.contains(where: \.isWaitingForUser) {
                    return true
                }
                return false
            }
            .sorted { lhs, rhs in
                let lhsWaiting = (lhs.status == .waiting || lhs.status == .blocked)
                let rhsWaiting = (rhs.status == .waiting || rhs.status == .blocked)
                if lhsWaiting != rhsWaiting { return lhsWaiting }
                if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                return lhs.cascadeId < rhs.cascadeId
            }

        if let topCandidate = candidates.first, prioritySummaries.count < 2 {
            prioritySummaries.append(topCandidate)
        }

        for summary in prioritySummaries.prefix(2) {
            let cid = summary.cascadeId
            let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
            let fetched: [CascadeStep]?
            if let engine = kmpEngine {
                fetched = try? await engine.refreshLatestSteps(
                    cascadeId: cid,
                    knownStepCount: summary.stepCount,
                    isCloud: isCloud,
                    instanceUuidOverride: summary.originInstanceUuid
                )
            } else if let client = rpcClient {
                fetched = try? await client.fetchAllTrajectorySteps(
                    cascadeId: cid,
                    knownStepCount: summary.stepCount,
                    isCloud: isCloud,
                    instanceUuidOverride: summary.originInstanceUuid,
                    preferTailOnly: true
                )
            } else {
                fetched = nil
            }
            guard hostSwitchGeneration == generation else { return }
            guard let fetched, !fetched.isEmpty else { continue }
            let existing = stepsByCascadeId[cid] ?? []
            let totalHint = max(summary.stepCount, (fetched.map(\.stepIndex).max() ?? 0) + 1)
            let merged = CacheValueTierPolicy.mergeTailAwareStepSlices(
                existing: existing,
                incoming: fetched,
                totalLengthHint: totalHint
            )
            if !merged.isEmpty {
                stepsByCascadeId[cid] = merged
                if activeCascadeId == cid {
                    activeSteps = merged
                }
            }
        }
        if let focused = focusCascadeId.map(currentCascadeId(for:)) { await refreshWatchFilesIfNeeded(for: focused) }
    }

    internal enum HeartbeatTickIntent {
        case targetVerifyOnly
        case workspaceReconcile
    }

    internal func performLightweightHeartbeatTick(
        allowFullReconciliation: Bool,
        cloudOnlyReconciliation: Bool = false,
        smartDecision: SmartHeartbeatDecisionSnapshot? = nil,
        intent: HeartbeatTickIntent = .workspaceReconcile
    ) async {
        guard !isNetworkingSuspended, isDeviceNetworkReachable, (kmpEngine != nil || rpcClient != nil) else { return }
        let generation = hostSwitchGeneration
        let isRelay = (activeHost.channel == .cloudRelay)
        let probeTimeout: TimeInterval = isRelay ? 10.0 : 5.0
        let allowCrossHost = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
        let verifyTargetE2e = smartDecision?.isProbeTargetE2e == true

        do {
            let wasOfflineBeforeProbe = !isLiveBackendConnected || !activeHost.isOnline
            let shouldDeferKmpOffline = isRelay && !wasOfflineBeforeProbe && isDeviceNetworkReachable
            let probe: HostReachabilityProbeResult
            if let kmpEngine {
                probe = try await kmpEngine.probeHostReachability(
                    allowCrossHostFallback: allowCrossHost,
                    verifyEndToEnd: verifyTargetE2e,
                    deferOfflineTransition: shouldDeferKmpOffline
                )
            } else if let client = rpcClient {
                probe = try await client.probeHostReachability(
                    timeoutInterval: probeTimeout,
                    allowCrossHostFallback: allowCrossHost,
                    preserveLiveCacheOnOffline: shouldDeferKmpOffline
                )
            } else {
                return
            }
            guard self.hostSwitchGeneration == generation else { return }
            var effectiveProbe = probe

            // Soft-offline protection: absorb single transient Cloud Relay DISCONNECTED blips
            // on an already-online host via one confirmation recheck before flipping the UI offline.
            if !effectiveProbe.isSelectedHostOnline && !wasOfflineBeforeProbe && isRelay && isDeviceNetworkReachable {
                recordConnectionDiagnostic(
                    code: "soft-offline-pending",
                    detail: "Heartbeat reported host offline; rechecking before UI flip"
                )
                let confirmDelay = softOfflineConfirmDelaySeconds
                if confirmDelay > 0 {
                    try? await Task.sleep(nanoseconds: UInt64(confirmDelay * 1_000_000_000))
                }
                guard !Task.isCancelled,
                      self.hostSwitchGeneration == generation,
                      !self.isNetworkingSuspended,
                      self.isDeviceNetworkReachable else {
                    return
                }
                if let kmpEngine {
                    effectiveProbe = try await kmpEngine.probeHostReachability(
                        allowCrossHostFallback: allowCrossHost,
                        verifyEndToEnd: verifyTargetE2e,
                        deferOfflineTransition: false
                    )
                } else if let client = rpcClient {
                    effectiveProbe = try await client.probeHostReachability(
                        timeoutInterval: probeTimeout,
                        allowCrossHostFallback: allowCrossHost
                    )
                }
                guard self.hostSwitchGeneration == generation else { return }
                if effectiveProbe.isSelectedHostOnline {
                    recordConnectionDiagnostic(
                        code: "soft-offline-absorbed",
                        detail: "Transient heartbeat DISCONNECTED blip absorbed on recheck"
                    )
                } else {
                    recordConnectionDiagnostic(
                        code: "host-offline-confirmed",
                        detail: "Host confirmed offline on heartbeat recheck"
                    )
                }
            }

            if verifyTargetE2e, let smartDecision, let kmpEngine {
                kmpEngine.recordSmartHeartbeatIdleProbeOutcome(
                    isSuccess: effectiveProbe.isSelectedHostOnline,
                    elapsedSinceLastRealEvidenceMs: smartDecision.elapsedSinceLastRealEvidenceMs,
                    requiredIdleWindowMs: smartDecision.requiredIdleWindowMs,
                    isExcludedSample: false
                )
            }

            applyRelayProbeMetadata(effectiveProbe, allowCrossHostFallback: allowCrossHost)

            if !effectiveProbe.isSelectedHostOnline {
                let hasReachablePeers = effectiveProbe.availableRelayInstances.contains(where: \.status.isReachable)
                markBackendOffline(
                    error: AntigravityRPCError.httpError(
                        statusCode: 503,
                        body: "\(activeHost.hostname) is offline"
                    ),
                    preservePeerOnlineStates: hasReachablePeers,
                    preserveCloudOnline: effectiveProbe.isCloudReachable || (!verifyTargetE2e && isCloudOnline)
                )
                return
            }

            // P0-B: Only clear sync failures when end-to-end verification succeeded (or non-Relay),
            // NEVER on a weak ListInstances probe or `.targetVerifyOnly` check that hasn't verified sync!
            if verifyTargetE2e || !isRelay {
                resetSyncFailureCount(for: activeHost.instanceId)
            }
            if reconnectAttemptCount != 0 {
                reconnectAttemptCount = 0
            }
            if nextReconnectAt != nil {
                nextReconnectAt = nil
            }
            lastBackendActivityAt = Date()

            if wasOfflineBeforeProbe {
                markBackendReconnected(forceReconnectedActions: true)
            } else {
                connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
            }

            // P0-B: Verification-only checks submit reachability evidence and exit cleanly —
            // they NEVER recursively trigger `refreshWorkspacesAndSummaries`.
            if intent == .targetVerifyOnly {
                return
            }

            if effectiveProbe.relayTopologyChanged {
                // P0-C: Do not kill a healthy active live chat stream on unrelated peer topology changes.
                cancelAllSummaryStreams(includeLiveChat: false)
                lastStreamReopenAttemptAt = .distantPast
                ensureActiveSummaryStreamRunning()
                await refreshWorkspacesAndSummaries(
                    forceFullSync: true,
                    includeAutomations: false,
                    skipRelayMetadataProbe: true,
                    silent: true
                )
            } else {
                if let engine = kmpEngine {
                    if kmpSummaryStreamTask == nil {
                        startKmpSummarySubscriptionIfNeeded()
                    } else if kmpConnectionStateTask == nil {
                        startKmpConnectionStateSubscriptionIfNeeded()
                    }
                    if !engine.isSummaryStreamHealthy && !engine.isUsingShortPollingFallback {
                        _ = await engine.ensureSummaryStreamRunning(forceRestart: false)
                    }
                } else {
                    let missingLocalStream: Bool = {
                        if isRelay, case .localHost(let selectedId, _) = selectedHostScope {
                            return localSummaryStreamTasks[selectedId] == nil
                        }
                        return localSummaryStreamTasks.isEmpty
                            || (isRelay && availableRelayInstances.contains { $0.status.isReachable && localSummaryStreamTasks[$0.uuid] == nil })
                    }()
                    let missingCloudStream = (cloudSummaryStreamTask == nil)
                    var acceleratedStreamRecovery = false
                    if isSwiftSummaryStreamInShortPollingFallback, let rpc = rpcClient {
                        acceleratedStreamRecovery = await rpc.tryConsumeFastRecoveryEvidence(targetUuid: activeHost.instanceId)
                    }
                    if acceleratedStreamRecovery {
                        summaryStreamFastRecoveryCount += 1
                        nextSwiftSummaryStreamRetryAt = .distantPast
                        lastStreamReopenAttemptAt = .distantPast
                        recordConnectionDiagnostic(
                            code: "stream-fast-recovery-probe",
                            detail: "Accelerated push stream recovery after consecutive fast unary HTTPS probes"
                        )
                    }
                    let allowStreamReopen = !isSwiftSummaryStreamInShortPollingFallback
                        || Date() >= nextSwiftSummaryStreamRetryAt
                        || acceleratedStreamRecovery
                    if allowStreamReopen && (missingLocalStream || missingCloudStream) {
                        ensureSummaryEnvelopeStreamRunning()
                    }
                }
                if allowFullReconciliation {
                    await refreshWorkspacesAndSummaries(
                        forceFullSync: false,
                        includeAutomations: false,
                        skipRelayMetadataProbe: true,
                        silent: true
                    )
                } else if cloudOnlyReconciliation {
                    await refreshWorkspacesAndSummaries(
                        forceFullSync: false,
                        includeAutomations: false,
                        skipRelayMetadataProbe: true,
                        targetScope: .antigravityCloud,
                        silent: true
                    )
                }
            }
            if isRelay && !isCloudReauthRequired {
                Task { [weak self] in
                    await self?.triggerProactiveCloudSessionRenewalIfStale()
                }
            }
        } catch {
            guard self.hostSwitchGeneration == generation else { return }
            if Self.isBackendOfflineError(error) {
                consecutiveSyncFailures += 1
                let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                    channel: activeHost.channel,
                    error: error
                )
                if consecutiveSyncFailures >= threshold {
                    let isAllUnreachable: Bool = {
                        if case let AntigravityRPCError.httpError(code, body) = error,
                           code == 503 && body.localizedCaseInsensitiveContains("no reachable") {
                            return true
                        }
                        return false
                    }()
                    markBackendOffline(
                        error: error,
                        preserveCloudOnline: isRelay
                            && isCloudOnline
                            && !isCloudReauthRequired
                            && !isAllUnreachable
                    )
                }
            }
        }
    }

    /// Triggers foreground-only proactive headless browser renewal when rotating Google Cloud Relay
    /// cookies (`__Secure-1PSIDTS`, `SIDCC`) are older than 12 minutes. Zero background activity.
    public func triggerProactiveCloudSessionRenewalIfStale(force: Bool = false) async {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              hasPairedBackend,
              activeHost.channel == .cloudRelay,
              !isCloudReauthRequired else {
            return
        }
        if let kmpEngine {
            _ = await kmpEngine.renewCloudSessionIfStale(force: force)
            return
        }
        guard let client = rpcClient, let renewer = liveSessionRenewer else { return }
        let intervalSeconds: TimeInterval = 12 * 60
        let expiryLeadSeconds: TimeInterval = 60 * 60
        let expiryRetryCooldownSeconds: TimeInterval = 5 * 60
        let now = Date()
        let freshAt = await client.lastCookieFreshDate()
        let earliestExpiry = await client.earliestCookieExpiryDate()
        let elapsedSinceAttempt = now.timeIntervalSince(lastProactiveCloudRenewalCheckAt)
        let dueByExpiryLead = earliestExpiry.map { $0.timeIntervalSince(now) <= expiryLeadSeconds } == true
            && elapsedSinceAttempt >= expiryRetryCooldownSeconds
        let dueByRotationKeepAlive = now.timeIntervalSince(freshAt) >= intervalSeconds
            && elapsedSinceAttempt >= intervalSeconds
        if !force && !dueByExpiryLead && !dueByRotationKeepAlive {
            return
        }
        let renewalReason: String = force
            ? "forced-keepalive"
            : (dueByExpiryLead ? "expiring-within-1h" : "proactive-keepalive")
        lastProactiveCloudRenewalCheckAt = now
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        guard let outcome = await renewer(originPrefix, renewalReason),
              !outcome.requiresInteractiveSignIn,
              let freshCookie = outcome.cookieHeader,
              !freshCookie.isEmpty else {
            return
        }
        let applied = await client.applyRenewedSession(
            cookieHeader: freshCookie,
            relayApiKey: outcome.relayApiKey,
            authUser: outcome.authUser,
            earliestCookieExpiresAtEpochMs: outcome.earliestCookieExpiresAtEpochMs
        )
        if applied,
           let newKey = outcome.relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines),
           !newKey.isEmpty,
           !SAPISIDHashGenerator.isLoopbackOrigin(originPrefix) {
            await secretStore.saveRelayWebApiKey(newKey, forOrigin: originPrefix)
        }
    }

    internal func ensureActiveSummaryStreamRunning() {
        if let engine = kmpEngine {
            if kmpSummaryStreamTask == nil {
                startKmpSummarySubscriptionIfNeeded()
            }
            Task {
                _ = await engine.ensureSummaryStreamRunning(forceRestart: false)
            }
        } else {
            ensureSummaryEnvelopeStreamRunning()
        }
    }

    internal func performOfflineRecoveryProbe() async -> Bool {
        guard !isNetworkingSuspended,
              isDeviceNetworkReachable,
              !isAnyCloudSignInSheetPresented,
              !(activeHost.channel == .cloudRelay && isCloudReauthRequired),
              (kmpEngine != nil || rpcClient != nil) else {
            return false
        }
        let generation = hostSwitchGeneration
        let isRelay = (activeHost.channel == .cloudRelay)
        let probeTimeout: TimeInterval = isRelay ? 10.0 : 5.0
        let allowCrossHost = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)

        do {
            let probe: HostReachabilityProbeResult
            if let kmpEngine {
                probe = try await kmpEngine.probeHostReachability(
                    allowCrossHostFallback: allowCrossHost,
                    verifyEndToEnd: true
                )
            } else if let client = rpcClient {
                probe = try await client.probeHostReachability(
                    timeoutInterval: probeTimeout,
                    allowCrossHostFallback: allowCrossHost,
                    verifyEndToEnd: true
                )
            } else {
                return false
            }
            guard self.hostSwitchGeneration == generation else { return false }
            applyRelayProbeMetadata(probe, allowCrossHostFallback: allowCrossHost)
            guard probe.isSelectedHostOnline else {
                isLiveBackendConnected = false
                if isRelay && (probe.isCloudReachable || isCloudOnline) && !isCloudReauthRequired {
                    isCloudOnline = true
                    if allowCrossHost {
                        connectionErrorText = nil
                        connectionStatusText = "Cloud Online · Local hosts offline"
                    }
                    let cloudSyncInterval = self.hasActiveLiveTasks
                        ? ConnectionPowerPolicy.activeLiveSyncInterval(
                            channel: activeHost.channel,
                            isLowPowerMode: isLowPowerModeEnabled
                        )
                        : ConnectionPowerPolicy.onlineFullSyncInterval(
                            channel: activeHost.channel,
                            isLowPowerMode: isLowPowerModeEnabled
                        )
                    if Date().timeIntervalSince(lastFullSyncAt) >= cloudSyncInterval {
                        await refreshWorkspacesAndSummaries(
                            forceFullSync: false,
                            includeAutomations: false,
                            skipRelayMetadataProbe: true,
                            targetScope: .antigravityCloud
                        )
                    }
                    await replayPendingOutbox()
                } else {
                    isCloudOnline = false
                    connectionStatusText = "Offline · \(activeHost.hostname)"
                }
                return false
            }
            markBackendReconnected(forceReconnectedActions: true)
            await refreshWorkspacesAndSummaries(
                forceFullSync: true,
                includeAutomations: selectedTab == .automations,
                skipRelayMetadataProbe: true
            )
            return true
        } catch {
            guard self.hostSwitchGeneration == generation else { return false }
            let needsKmpClientRestore: Bool = {
                guard let kmpEngine else { return false }
                if !kmpEngine.hasActiveBackendClient { return true }
                if case let AntigravityRPCError.httpError(code, body) = error,
                   code == 503 && body.localizedCaseInsensitiveContains("no active backend client") {
                    return true
                }
                return false
            }()
            if needsKmpClientRestore {
                let priorAttempt = reconnectAttemptCount
                _ = await restoreSavedBackendSession(isBackgroundRecovery: true)
                if isLiveBackendConnected && activeHost.isOnline {
                    return true
                }
                // Preserve exponential backoff progression across restore retries instead of resetting to 3s.
                let nextAttempt = min(priorAttempt + 1, ConnectionPowerPolicy.offlineBackoffScheduleSeconds.count)
                reconnectAttemptCount = nextAttempt
                if !isNetworkingSuspended && isDeviceNetworkReachable && hasPairedBackend {
                    let delaySec = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                        attempt: nextAttempt,
                        isLowPowerMode: isLowPowerModeEnabled
                    )
                    nextReconnectAt = Date().addingTimeInterval(delaySec)
                    connectionLifecyclePhase = .offlineBackoff(attempt: nextAttempt, nextRetrySeconds: delaySec)
                }
                return false
            }
            if Self.isBackendOfflineError(error) {
                connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                if case AntigravityRPCError.unauthorized = error {
                    // Auth expired requires user re-sign-in; immediately cap backoff to avoid noisy 401 retries
                    if isRelay {
                        isCloudReauthRequired = true
                        shouldClearCookiesOnNextCloudReauth = false
                    } else {
                        signInRefusedHostId = activeHost.instanceId
                    }
                    isCloudOnline = false
                    reconnectAttemptCount = ConnectionPowerPolicy.offlineBackoffScheduleSeconds.count
                    connectionStatusText = isRelay ? "Google Sign-In Expired" : "Offline · \(activeHost.hostname) (Auth Expired)"
                } else {
                    if !isRelay {
                        isCloudOnline = false
                    }
                    connectionStatusText = "Offline · \(activeHost.hostname)"
                }
            }
            return false
        }
    }

    /// Handles both Antigravity 2.0.11+ `{"updates": {"<cascadeId>": {...}}, "deletes": [...]}` frames
    /// and single-cascade `{"cascadeId": "...", "status": "..."}` frames.
    internal struct DecodedSingleCascadeSummaryEvent: Sendable {
        let cascadeId: String
        let statusRaw: String
        let stepCount: Int?
        let title: String?
        let explicitSubtitle: String?
    }

    nonisolated internal static func extractSingleCascadeSummaryEvent(
        from event: [String: JSONValue]
    ) -> DecodedSingleCascadeSummaryEvent? {
        guard let cid = event["cascadeId"]?.stringValue else { return nil }
        return DecodedSingleCascadeSummaryEvent(
            cascadeId: cid,
            statusRaw: event["status"]?.stringValue ?? "CORTEX_STEP_STATUS_IN_PROGRESS",
            stepCount: event["stepCount"]?.intValue,
            title: event["title"]?.stringValue,
            explicitSubtitle: event["summary"]?.stringValue
        )
    }

    internal func applyJetboxSummaryEvent(
        _ event: [String: JSONValue],
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil
    ) {
        let existingCloudProjects = projects.filter { $0.runtime == .cloud }
        let cloudProjById: [String: ProjectWorkspace] = Dictionary(
            existingCloudProjects.map { cp in (cp.cloudProjectId ?? cp.id, cp) },
            uniquingKeysWith: { first, _ in first }
        )
        let effectiveOriginUuid = originInstanceUuid ?? activeHost.instanceId
        let effectiveOriginHost = forceCloud ? "Antigravity" : (originHostName ?? activeHost.hostname)

        let decodedBatch = AntigravityRPCClient.decodeJetboxSummariesEvent(
            event,
            forceCloud: forceCloud,
            originInstanceUuid: effectiveOriginUuid,
            originHostName: effectiveOriginHost,
            cloudProjectsById: cloudProjById
        )
        let singleEvent = Self.extractSingleCascadeSummaryEvent(from: event)
        applyDecodedJetboxSummaryBatch(
            upserts: decodedBatch.upserts,
            deletes: decodedBatch.deletes,
            singleEvent: singleEvent,
            forceCloud: forceCloud,
            originInstanceUuid: originInstanceUuid,
            originHostName: originHostName
        )
    }

    internal func applyDecodedJetboxSummaryBatch(
        upserts: [CascadeSummary],
        deletes: [String],
        singleEvent: DecodedSingleCascadeSummaryEvent?,
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil
    ) {
        var didMutateSummaries = false
        var activeChatNeedsStepSync = false
        let existingCloudProjects = projects.filter { $0.runtime == .cloud }
        let effectiveOriginUuid = originInstanceUuid ?? activeHost.instanceId
        let effectiveOriginHost = forceCloud ? "Antigravity" : (originHostName ?? activeHost.hostname)

        if !upserts.isEmpty || !deletes.isEmpty || singleEvent != nil {
            var owners = Set(upserts.compactMap { $0.isCloud ? "cloud" : $0.originInstanceUuid })
            if forceCloud { owners = ["cloud"] }
            if owners.isEmpty, let originInstanceUuid { owners.insert(originInstanceUuid) }
            for owner in owners where !owner.isEmpty {
                hostSyncHealthTracker.recordStreamFrame(hostId: owner)
            }
            if !owners.isEmpty { syncHealthRevision &+= 1 }
        }

        if !upserts.isEmpty {
            let now = Date()
            let hadPriorSummaries = !summaries.isEmpty
            var workingSummaries = summaries
            var indexById: [String: Int] = [:]
            indexById.reserveCapacity(workingSummaries.count + upserts.count)
            for (i, s) in workingSummaries.enumerated() where indexById[s.cascadeId] == nil {
                indexById[s.cascadeId] = i
            }
            var pendingNotificationTransitions: [(previous: CascadeSummary?, updated: CascadeSummary)] = []
            var newlyUnreadCascadeIds: [String] = []
            var newlyInserted: [CascadeSummary] = []
            var foregroundViewedToSync: [CascadeSummary] = []

            for decoded in upserts {
                let cid = decoded.cascadeId
                if let idx = indexById[cid] {
                    let existing = workingSummaries[idx]
                    let prevStepCount = existing.stepCount
                    var merged = decoded
                    merged.keepTime(of: existing)
                    if existing.hasResolvedTitle && !merged.hasResolvedTitle {
                        merged.title = existing.title
                        merged.hasResolvedTitle = true
                    } else if merged.hasResolvedTitle {
                        hydratingCascadeIds.remove(cid)
                        settledEmptyTitleCascadeIds.remove(cid)
                    }
                    if existing.isCloud && !merged.isCloud {
                        merged.isCloud = true
                        merged.originHostName = "Antigravity"
                    }
                    merged.isPinned = resolveMergedPinState(
                        cascadeId: cid,
                        existingPinned: existing.isPinned,
                        incoming: decoded,
                        now: now
                    )
                    merged.isArchived = resolveMergedArchiveState(
                        cascadeId: cid,
                        existingArchived: existing.isArchived,
                        incoming: decoded,
                        now: now
                    )
                    merged.permissionPreset = resolveMergedPermissionPreset(
                        existingPreset: existing.permissionPreset,
                        incoming: decoded
                    )
                    merged.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || decoded.hasAuthoritativeAnnotations
                    merged.stepCount = max(prevStepCount, decoded.stepCount)
                    merged.currentStepIndex = max(1, merged.stepCount)
                    merged.totalSteps = max(1, merged.stepCount)
                    merged.cloudProjectId = decoded.cloudProjectId ?? existing.cloudProjectId
                    merged.localProjectId = merged.isCloud ? nil : (decoded.localProjectId ?? existing.localProjectId)
                    if (merged.lastMessagePreview?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                       let existingPreview = existing.lastMessagePreview, !existingPreview.isEmpty {
                        merged.lastMessagePreview = existingPreview
                    }
                    preserveStableLocalProjectIfUnindexed(merged: &merged, existing: existing)

                    // Prevent a different peer window's stale IDLE snapshot from clobbering an active run at equal stepCount,
                    // and prevent a partial summary delta that omits `status` from clobbering an active status into `.unspecified`.
                    let decodedOriginTrimmed = decoded.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let existingOriginTrimmed = existing.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let normalizedDecodedOrigin = (decodedOriginTrimmed?.isEmpty == false) ? decodedOriginTrimmed : nil
                    let normalizedExistingOrigin = (existingOriginTrimmed?.isEmpty == false) ? existingOriginTrimmed : nil
                    let sameOrigin = (normalizedDecodedOrigin == nil)
                        || (normalizedExistingOrigin == nil)
                        || (normalizedDecodedOrigin == normalizedExistingOrigin)
                    let existingIsActive = existing.status == .inProgress
                        || existing.status == .pending
                        || existing.status == .waiting
                        || existing.status == .blocked
                        || existing.isEffectivelyRunning
                    let isStalePeerIdle = !sameOrigin
                        && decoded.stepCount <= prevStepCount
                        && existingIsActive
                        && !decoded.isEffectivelyRunning
                        && (merged.status == .unspecified || merged.status == .done)
                    if isStalePeerIdle {
                        merged.status = existing.status
                        merged.originInstanceUuid = existing.originInstanceUuid
                        merged.originHostName = existing.originHostName
                    } else if !decoded.hasExplicitStatus && existing.status != .unspecified {
                        merged.status = existing.status
                    }
                    merged.hasExplicitStatus = existing.hasExplicitStatus || decoded.hasExplicitStatus

                    let stepCountAdvanced = merged.stepCount > prevStepCount
                    let timestampAdvanced = decoded.isLater(than: existing)
                    applyApprovalPreservingSummaryMerge(
                        existing: existing,
                        merged: &merged,
                        incoming: decoded,
                        stepCountAdvanced: stepCountAdvanced,
                        timestampAdvanced: timestampAdvanced
                    )
                    applyActivityStatePreservingMerge(
                        existing: existing,
                        merged: &merged,
                        incoming: decoded,
                        preserveStalePeerIdle: isStalePeerIdle
                    )

                    let rawDecodedStatus = merged.status
                    if let optimisticExpiry = optimisticActiveUntilByCascadeId[cid],
                       optimisticExpiry > now,
                       merged.status != .waiting && merged.status != .blocked && merged.status != .error && merged.status != .cancelled {
                        merged.status = .inProgress
                    }

                    let activeGuard = resolveActiveConfirmedReadGuard(
                        cascadeId: cid,
                        incoming: decoded,
                        now: now
                    )
                    let rawLatestViewed: Date? = decoded.hasAuthoritativeAnnotations
                        ? decoded.lastUserViewTime
                        : [existing.lastUserViewTime, decoded.lastUserViewTime].compactMap { $0 }.max()
                    let latestViewed: Date? = activeGuard.map { guardRec in
                        max(rawLatestViewed ?? .distantPast, guardRec.confirmedViewedAt)
                    } ?? rawLatestViewed
                    merged.lastUserViewTime = latestViewed

                    let rawLeftActiveRun = (existing.status == .inProgress || existing.status == .pending)
                        && rawDecodedStatus != .inProgress
                        && rawDecodedStatus != .pending
                    let statusChanged = merged.status != existing.status
                        || rawDecodedStatus == .error
                        || rawDecodedStatus == .cancelled
                        || rawLeftActiveRun
                    let isActivelyRunningOrWaiting = merged.status == .inProgress
                        || merged.status == .pending
                        || merged.status == .waiting
                        || merged.status == .blocked
                    let hasNewActivity = stepCountAdvanced || timestampAdvanced
                    let settledFromRunning = existing.isEffectivelyRunning
                        && !merged.isEffectivelyRunning
                        && merged.status != .cancelled
                    let isForegroundViewing = activeRoute == .cascadeChat(cid)
                        || (activeRoute == .cascadeChat(activeCascadeId) && AntigravityCloudDetector.matchesCascadeIdentifier(cid, activeCascadeId))
                    if isForegroundViewing && !merged.isEffectivelyRunning && merged.status != .waiting && merged.status != .blocked {
                        merged.isUnread = false
                        if hasNewActivity || decoded.isUnread || existing.isEffectivelyRunning || isServerViewBehind(decoded) {
                            let viewedStamp = max(now, merged.updatedAt)
                            locallyViewedAtByCascadeId[cid] = viewedStamp
                            foregroundViewedToSync.append(merged)
                        }
                    } else if merged.isArchived {
                        merged.isUnread = false
                    } else if merged.isEffectivelyRunning {
                        merged.isUnread = false
                    } else if merged.status == .waiting || merged.status == .blocked {
                        merged.isUnread = true
                    } else if decoded.hasAuthoritativeAnnotations {
                        if decoded.isUnread {
                            merged.isUnread = true
                            locallyViewedAtByCascadeId.removeValue(forKey: cid)
                        } else if hasNewActivity || settledFromRunning {
                            let nextUnread = resolveUnreadForNewSummaryActivity(
                                existing: existing,
                                merged: merged,
                                incoming: decoded,
                                stepCountAdvanced: stepCountAdvanced
                            )
                            merged.isUnread = nextUnread
                            if nextUnread {
                                locallyViewedAtByCascadeId.removeValue(forKey: cid)
                            }
                        } else {
                            merged.isUnread = false
                        }
                    } else if hasNewActivity || settledFromRunning {
                        let nextUnread = resolveUnreadForNewSummaryActivity(
                            existing: existing,
                            merged: merged,
                            incoming: decoded,
                            stepCountAdvanced: stepCountAdvanced
                        )
                        merged.isUnread = nextUnread
                        if nextUnread {
                            locallyViewedAtByCascadeId.removeValue(forKey: cid)
                        }
                    } else if let latestViewed, merged.hasKnownTime {
                        merged.isUnread = merged.updatedAt.timeIntervalSince(latestViewed) > 0.5
                    } else {
                        merged.isUnread = decoded.isUnread || existing.isUnread
                    }

                    if !decoded.hasAuthoritativeAnnotations,
                       let localViewed = locallyViewedAtByCascadeId[cid],
                       merged.updatedAt <= localViewed {
                        merged.isUnread = false
                    }
                    merged.isUnread = resolveMergedUnreadState(
                        cascadeId: cid,
                        fallbackUnread: merged.isUnread,
                        incoming: decoded,
                        now: now,
                        activeGuard: activeGuard
                    )
                    merged.isMarkedAsUnread = !merged.isUnread
                        ? false
                        : (decoded.hasAuthoritativeAnnotations ? decoded.isMarkedAsUnread : (existing.isMarkedAsUnread || decoded.isMarkedAsUnread))

                    merged = approvalSyncCoordinator.projectSummaryWithTrackedApprovals(
                        merged,
                        hostId: merged.originInstanceUuid ?? (merged.isCloud ? "cloud" : activeHost.instanceId)
                    )
                    if merged.status == .waiting || merged.status == .blocked {
                        merged.pendingInteractionTitle = merged.pendingInteractionTitle
                            ?? decoded.pendingInteractionTitle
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
                    if merged != existing {
                        workingSummaries[idx] = merged
                        didMutateSummaries = true
                    }
                    if existing.status != merged.status {
                        pendingNotificationTransitions.append((previous: existing, updated: merged))
                    }
                    let existingLoadedSteps = stepsByCascadeId[cid] ?? []
                    let existingLoadedExtent = CascadeStep.coveredStepExtent(in: existingLoadedSteps)
                    let hasUnfetchedSteps = merged.stepCount > existingLoadedExtent
                    let isShowingFailedEmptyLoad = existingLoadedSteps.isEmpty
                        && stepLoadErrorText != nil
                        && lastFailedSendByCascadeId[cid] == nil
                    let needsActivityRead = (stepCountAdvanced || (timestampAdvanced && isActivelyRunningOrWaiting))
                        && !hasFreshRunningTail(cid, summary: merged)
                    if cid == activeCascadeId && (isShowingFailedEmptyLoad ? (needsActivityRead || statusChanged) : (needsActivityRead || hasUnfetchedSteps || statusChanged)) {
                        activeChatNeedsStepSync = true
                    } else if cid != activeCascadeId && !merged.isCloud && isActivelyRunningOrWaiting && (stepCountAdvanced || hasUnfetchedSteps) {
                        scheduleBoundedRunningApprovalCatchUp(
                            reason: .runningStepDelta,
                            targetHostId: merged.originInstanceUuid
                        )
                    } else if !merged.isArchived
                        && (cid != activeCascadeId || activeRoute != .cascadeChat(cid))
                        && merged.isUnread
                        && (!existing.isUnread || hasNewActivity)
                        && (existingLoadedSteps.isEmpty || hasUnfetchedSteps || !existing.isUnread) {
                        newlyUnreadCascadeIds.append(cid)
                    }
                } else {
                    var fresh = decoded
                    let freshGuard = resolveActiveConfirmedReadGuard(
                        cascadeId: cid,
                        incoming: decoded,
                        now: now
                    )
                    if let freshGuard {
                        fresh.lastUserViewTime = max(fresh.lastUserViewTime ?? .distantPast, freshGuard.confirmedViewedAt)
                    }
                    let isFreshForegroundViewing = activeRoute == .cascadeChat(cid)
                        || (activeRoute == .cascadeChat(activeCascadeId) && AntigravityCloudDetector.matchesCascadeIdentifier(cid, activeCascadeId))
                    if isFreshForegroundViewing && !fresh.isEffectivelyRunning && fresh.status != .waiting && fresh.status != .blocked {
                        fresh.isUnread = false
                        if decoded.isUnread || isServerViewBehind(decoded) {
                            foregroundViewedToSync.append(fresh)
                        }
                    } else {
                        if !fresh.hasAuthoritativeAnnotations,
                           let localViewed = locallyViewedAtByCascadeId[cid],
                           fresh.updatedAt <= localViewed {
                            fresh.isUnread = false
                        } else if fresh.hasAuthoritativeAnnotations && fresh.isUnread {
                            locallyViewedAtByCascadeId.removeValue(forKey: cid)
                        }
                        fresh.isUnread = resolveMergedUnreadState(
                            cascadeId: cid,
                            fallbackUnread: fresh.isUnread,
                            incoming: decoded,
                            now: now,
                            activeGuard: freshGuard
                        )
                    }
                    if !fresh.isUnread {
                        fresh.isMarkedAsUnread = false
                    }
                    if fresh.isUnread != decoded.isUnread {
                        fresh.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                            status: fresh.status,
                            stepCount: fresh.stepCount,
                            isUnread: fresh.isUnread,
                            isBackgroundWorking: fresh.isBackgroundWorking,
                            backgroundTaskCount: fresh.backgroundTaskCount,
                            hasRunningSubagents: fresh.hasRunningSubagents
                        )
                    }
                    newlyInserted.append(fresh)
                    indexById[cid] = -1
                    didMutateSummaries = true
                    if hadPriorSummaries && (fresh.status == .waiting || fresh.status == .blocked) {
                        pendingNotificationTransitions.append((previous: nil, updated: fresh))
                    }
                    if hadPriorSummaries && !fresh.isArchived && fresh.isUnread && cid != activeCascadeId {
                        newlyUnreadCascadeIds.append(cid)
                    }
                    if cid == activeCascadeId {
                        activeChatNeedsStepSync = true
                    }
                }
            }

            if didMutateSummaries {
                if !newlyInserted.isEmpty {
                    workingSummaries.insert(contentsOf: newlyInserted.reversed(), at: 0)
                }
                var byIdMap: [String: CascadeSummary] = Dictionary(
                    workingSummaries.map { ($0.cascadeId, $0) },
                    uniquingKeysWith: { first, _ in first }
                )
                AntigravityRPCClient.reconcileBatchUnreadStates(&byIdMap, now: now)
                for idx in workingSummaries.indices {
                    if let reconciled = byIdMap[workingSummaries[idx].cascadeId] {
                        if !reconciled.hasAuthoritativeAnnotations,
                           let localViewed = locallyViewedAtByCascadeId[reconciled.cascadeId],
                           reconciled.updatedAt <= localViewed {
                            continue
                        }
                        let resolvedUnread = resolveMergedUnreadState(
                            cascadeId: reconciled.cascadeId,
                            fallbackUnread: reconciled.isUnread,
                            incoming: reconciled,
                            now: now
                        )
                        if resolvedUnread != reconciled.isUnread {
                            continue
                        }
                        workingSummaries[idx] = reconciled
                    }
                }

                workingSummaries.sort { lhs, rhs in
                    if lhs.updatedAt != rhs.updatedAt {
                        return lhs.updatedAt > rhs.updatedAt
                    }
                    return lhs.cascadeId < rhs.cascadeId
                }
                let reconciledProjects = Self.reconcileLiveProjects(
                    workspaces: workspaces,
                    summaries: &workingSummaries,
                    existingProjects: projects,
                    hostName: activeHost.hostname,
                    cloudProjects: existingCloudProjects
                )
                if reconciledProjects != projects {
                    projects = reconciledProjects
                }
                if workingSummaries != summaries {
                    summaries = workingSummaries
                } else {
                    didMutateSummaries = false
                }
            }
            if !pendingNotificationTransitions.isEmpty {
                processSummaryNotificationTransitions(pendingNotificationTransitions)
            }
            if !newlyUnreadCascadeIds.isEmpty {
                scheduleConversationPreload(priorityCascadeIds: newlyUnreadCascadeIds)
            }
            for viewedSummary in foregroundViewedToSync {
                syncViewedReadStateToBackend(cascadeId: viewedSummary.cascadeId, summary: viewedSummary)
            }
        }

        var didDeleteAny = false
        if !deletes.isEmpty {
            let deletedIds = Set(deletes)
            let beforeCount = summaries.count
            var filtered = summaries
            filtered.removeAll { deletedIds.contains($0.cascadeId) }
            if filtered.count != beforeCount {
                summaries = filtered
                didDeleteAny = true
            }
        }

        if let single = singleEvent {
            let cid = single.cascadeId
            let newStatus = CortexStepStatus.from(jsonName: single.statusRaw)
            if cid == activeCascadeId {
                let covered = summaries.first(where: { $0.cascadeId == cid }).map {
                    $0.status == newStatus && (single.stepCount ?? $0.stepCount) == $0.stepCount
                        && hasFreshRunningTail(cid, summary: $0)
                } ?? false
                if !covered { activeChatNeedsStepSync = true }
            }
            if let idx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                var updated = summaries[idx]
                updated.status = newStatus
                if let stepCount = single.stepCount { updated.stepCount = stepCount }
                if let title = single.title, !CascadeSummaryTitleResolver.isPlaceholderTitle(title) {
                    updated.title = title
                    updated.hasResolvedTitle = true
                    hydratingCascadeIds.remove(cid)
                    settledEmptyTitleCascadeIds.remove(cid)
                }
                updated.updatedAt = Date()
                updated.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: newStatus,
                    stepCount: updated.stepCount,
                    isUnread: updated.isUnread,
                    explicitSubtitle: single.explicitSubtitle
                )
                summaries[idx] = updated
                didMutateSummaries = true
            }
        }

        if isLiveBackendConnected && activeHost.isOnline {
            let nextPhase: ConnectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
            if connectionLifecyclePhase != nextPhase {
                connectionLifecyclePhase = nextPhase
            }
        }

        if !activeCascadeId.isEmpty
            && activeRoute == .cascadeChat(activeCascadeId)
            && activeChatNeedsStepSync {
            syncStepsForCascade(
                activeCascadeId,
                pollUntilIdle: true,
                forceRefresh: false,
                bypassIdleCache: true,
                cancelInFlight: false,
                preserveEmptyLoadError: true
            )
        }

        if !isVerificationMode && (didMutateSummaries || didDeleteAny) {
            let touchedHostKey = Self.projectionHostKey(
                isCloud: forceCloud,
                instanceId: forceCloud ? nil : effectiveOriginUuid,
                hostname: forceCloud ? "Antigravity" : effectiveOriginHost,
                fallbackHostId: activeHost.instanceId,
                fallbackHostName: activeHost.hostname
            )
            scheduleDebouncedHostProjectionPersist(forHostKey: touchedHostKey)
        }
    }

    /// Reconciles summary streaming state from fetched trajectory steps without prematurely flipping
    /// an active turn to `.done` while the agent is preparing its first step or thinking between tool calls,
    /// while refusing to let buried or stale zombie `IN_PROGRESS` steps override an authoritative idle/done status.
    public static func reconcileSummaryStreamingStatus(
        currentStatus: CortexStepStatus,
        remoteSteps: [CascadeStep],
        withinOptimisticSendWindow: Bool,
        explicitServerRunStatus: CortexStepStatus? = nil,
        now: Date = Date(),
        ignoringOptimisticStepIndices: Set<Int> = []
    ) -> (status: CortexStepStatus, stillActive: Bool) {
        let terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(in: remoteSteps)
        if terminalTurnStatus == .error {
            return (.error, false)
        }
        if terminalTurnStatus == .cancelled {
            return (.cancelled, false)
        }
        let turnTail: ArraySlice<CascadeStep> = {
            if let lastUserIdx = remoteSteps.lastIndex(where: { $0.type == .userInput }) {
                return remoteSteps[(lastUserIdx + 1)...]
            }
            return remoteSteps[...]
        }()
        if !CascadeStep.activeMainWaitingSteps(
            in: remoteSteps,
            ignoringStepIndices: ignoringOptimisticStepIndices
        ).isEmpty {
            return (.waiting, false)
        }
        let hasCompletedAssistantReply = (terminalTurnStatus == .done)
        if let explicitServerRunStatus {
            if explicitServerRunStatus == .error || explicitServerRunStatus == .cancelled {
                return (explicitServerRunStatus, false)
            }
            if explicitServerRunStatus == .done || explicitServerRunStatus == .unspecified {
                if withinOptimisticSendWindow && !hasCompletedAssistantReply {
                    return (.inProgress, true)
                }
                if currentStatus == .cancelled && !hasCompletedAssistantReply {
                    return (.cancelled, false)
                }
                return (explicitServerRunStatus, false)
            }
        }
        let currentIsSettledIdle = currentStatus == .done
            || currentStatus == .unspecified
            || currentStatus == .error
            || currentStatus == .cancelled
        if CascadeStep.hasActiveTrailingStep(in: remoteSteps) {
            if !currentIsSettledIdle
                || withinOptimisticSendWindow
                || CascadeStep.hasFreshActiveTrailingStep(in: remoteSteps, now: now) {
                return (.inProgress, true)
            }
            return (currentStatus, false)
        }
        if let lastStep = remoteSteps.last {
            if lastStep.isErrorMessageStep {
                return (.error, false)
            }
            if lastStep.status == .cancelled {
                return (.cancelled, false)
            }
        }

        let lastVisible = remoteSteps.last(where: { $0.hasRenderableChatContent }) ?? remoteSteps.last
        let endsMidTurn: Bool = {
            guard let lastVisible else { return remoteSteps.isEmpty }
            if lastVisible.isErrorMessageStep || lastVisible.status == .cancelled {
                return false
            }
            switch lastVisible.type {
            case .userInput, .taskBoundary, .viewFile, .viewContentChunk, .search, .listDirectory, .codeAction, .generic:
                return true
            case .runCommand:
                return lastVisible.runCommand?.exitCode == nil || !hasCompletedAssistantReply
            default:
                return lastVisible.isGenericToolStep || lastVisible.isUnrecognizedForwardStep
            }
        }()

        if withinOptimisticSendWindow && !hasCompletedAssistantReply {
            return (.inProgress, true)
        }
        if currentStatus == .inProgress || currentStatus == .pending {
            let hasBackgroundInProgress = turnTail.contains(where: {
                !$0.isInternalHousekeepingStep
                    && ($0.status == .inProgress || ($0.status == .pending && !$0.isQueuedInOutbox))
            })
            if hasCompletedAssistantReply && !endsMidTurn && !hasBackgroundInProgress {
                return (.done, false)
            }
            if remoteSteps.isEmpty || endsMidTurn || !hasCompletedAssistantReply || hasBackgroundInProgress {
                return (.inProgress, true)
            }
            return (.done, false)
        }
        return (currentStatus, false)
    }

    /// Returns `true` when an in-flight foreground step synchronization task is already running for `cascadeId`.
    public func hasActiveStepSync(for cascadeId: String) -> Bool {
        !cascadeId.isEmpty && stepPollingTask != nil && activeStepSyncCascadeId == cascadeId
    }

    /// Runs a silent incremental `stepOffset` catch-up for the currently open conversation
    /// right after a push stream reconnects (or recovers from watchdog/TTFB/short-poll fallback),
    /// eliminating missed steps during transient VPN drops without flashing loading spinners.
    @MainActor
    internal func triggerActiveConversationSilentCatchUpIfNeeded(
        reason: String,
        targetUuid: String?
    ) {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              isLiveBackendConnected else {
            return
        }
        // Always schedule bounded Running/Waiting approval catch-up for non-open conversations on this host too.
        scheduleBoundedRunningApprovalCatchUp(
            reason: .streamReconnect,
            targetHostId: targetUuid
        )
        let activeId = activeCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !activeId.isEmpty, !activeId.hasPrefix("cas-") else { return }
        guard !hasActiveStepSync(for: activeId) else { return }
        let summary = summaries.first(where: { $0.cascadeId == activeId })
        if let targetUuid,
           let originUuid = summary?.originInstanceUuid,
           !originUuid.isEmpty,
           originUuid != targetUuid {
            return
        }
        let now = Date()
        guard now.timeIntervalSince(lastStreamReconnectCatchUpAt) >= 3.0 else { return }
        lastStreamReconnectCatchUpAt = now
        streamReconnectCatchUpCount += 1
        recordConnectionDiagnostic(
            code: "stream-reconnect-catchup",
            detail: "Silent delta catch-up for active conversation after \(reason)"
        )
        syncStepsForCascade(
            activeId,
            pollUntilIdle: false,
            forceRefresh: false,
            bypassIdleCache: true,
            cancelInFlight: false,
            showLatestSyncIndicator: false,
            preserveEmptyLoadError: true
        )
    }

    @MainActor
    public func scheduleBoundedRunningApprovalCatchUp(
        reason: CatchUpReason = .runningStaleCheck,
        targetHostId: String? = nil,
        maxItems: Int = 4
    ) {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        // When KMP engine has an active backend client, KMP owns bounded approval catch-up;
        // never spawn a duplicate legacy Swift catch-up task even when `rpcClient` stays non-nil as fallback.
        guard rpcClient != nil, kmpEngine?.hasActiveBackendClient != true else { return }
        guard boundedApprovalCatchUpTask == nil else { return }
        boundedApprovalCatchUpTask = Task { [weak self] in
            guard let self else { return }
            defer { self.boundedApprovalCatchUpTask = nil }
            _ = await self.runBoundedRunningApprovalCatchUp(
                reason: reason,
                targetHostId: targetHostId,
                maxItems: maxItems
            )
        }
    }

    /// Runs prioritized, strictly bounded delta/tail verification for non-open Running and stale Waiting
    /// conversations so Home discovers Desktop approvals without opening the chat and without full `offset = 0` reads.
    @MainActor
    @discardableResult
    public func runBoundedRunningApprovalCatchUp(
        reason: CatchUpReason = .runningStaleCheck,
        targetHostId: String? = nil,
        maxItems: Int = 4,
        stepFetcherOverride: (@Sendable (_ cascadeId: String, _ startIndex: Int, _ endIndex: Int, _ hostId: String) async throws -> [CascadeStep])? = nil
    ) async -> Int {
        guard !isNetworkingSuspended, isDeviceNetworkReachable else { return 0 }
        // When KMP engine has an active backend client (or there is no Swift RPC client / test
        // override), KMP owns bounded approval catch-up. Return early before calling
        // `recordSyncStarted` so Swift neither fires duplicate legacy `GetCascadeTrajectorySteps`
        // requests outside KMP's circuit/scheduler nor leaves Swift's local `hostSyncHealthTracker`
        // stuck in `.syncing` with 0 verified items.
        if stepFetcherOverride == nil && (rpcClient == nil || kmpEngine?.hasActiveBackendClient == true) {
            return 0
        }
        let resolvedHostId: String = {
            if let explicit = targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            if case .localHost(let id, _) = selectedHostScope, !id.isEmpty {
                return id
            }
            return activeHost.instanceId.isEmpty ? "default-host" : activeHost.instanceId
        }()
        if resolvedHostId == "cloud" { return 0 }

        let generation = hostSyncHealthTracker.currentGeneration(hostId: resolvedHostId)
        let plan = approvalSyncCoordinator.planBoundedCatchUp(
            hostId: resolvedHostId,
            activeCascadeId: activeCascadeId.isEmpty ? nil : activeCascadeId,
            summaries: summaries,
            reason: reason,
            maxItems: maxItems
        )
        guard !plan.isEmpty else { return 0 }

        hostSyncHealthTracker.recordSyncStarted(hostId: resolvedHostId, generation: generation)
        syncHealthRevision &+= 1
        var verifiedCount = 0
        var transientFailureByHost: [String: String] = [:]

        for item in plan {
            guard !Task.isCancelled else { break }
            let summary = summaries.first(where: {
                $0.cascadeId == item.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, item.cascadeId)
            })
            if summary?.isCloud == true { continue }
            let itemHost = summary?.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
            let effectiveHost = (itemHost?.isEmpty == false) ? itemHost! : item.hostId
            let endIndex = item.fetchStartIndex + item.fetchCount
            let attemptStart = Date()

            do {
                let fetchedSteps: [CascadeStep]
                if let stepFetcherOverride {
                    fetchedSteps = try await stepFetcherOverride(item.cascadeId, item.fetchStartIndex, endIndex, effectiveHost)
                } else if let clientRef = rpcClient {
                    fetchedSteps = try await clientRef.fetchTrajectoryStepsProtobuf(
                        cascadeId: item.cascadeId,
                        startIndex: item.fetchStartIndex,
                        endIndex: endIndex,
                        instanceUuidOverride: effectiveHost == "default-host" ? nil : effectiveHost,
                        allowCrossHostFailover: false,
                        allowNonCriticalRepair: false,
                        repairUnknownSteps: false,
                        timeoutInterval: 6.0
                    )
                } else {
                    continue
                }
                let elapsedMs = Int64(max(0, Date().timeIntervalSince(attemptStart) * 1000))
                let liveGen = hostSyncHealthTracker.currentGeneration(hostId: effectiveHost)
                if liveGen > generation { continue }

                let targetCtx = TargetContext(
                    accountId: activeAuthUser.isEmpty ? "default" : activeAuthUser,
                    hostId: effectiveHost,
                    generation: generation,
                    cascadeId: item.cascadeId,
                    requestPurpose: .approvalDiscovery
                )
                hostSyncHealthTracker.recordTargetRpcSuccess(context: targetCtx)

                let coveredEnd = max(endIndex, CascadeStep.coveredStepExtent(in: fetchedSteps))
                let totalHint = max(summary?.stepCount ?? 0, coveredEnd)
                let isComplete = item.fetchStartIndex == 0 && coveredEnd >= totalHint
                approvalSyncCoordinator.onStepPageReceived(
                    hostId: effectiveHost,
                    cascadeId: item.cascadeId,
                    steps: fetchedSteps,
                    coveredStartIndex: item.fetchStartIndex,
                    coveredEndExclusive: coveredEnd,
                    totalStepCount: totalHint,
                    isSnapshotComplete: isComplete,
                    generation: generation,
                    source: .boundedCatchUp
                )

                // Merge fetched slice into local step cache without dropping existing prefix/tail.
                if !fetchedSteps.isEmpty {
                    let existingSteps = stepsByCascadeId[item.cascadeId] ?? []
                    let merged = Self.mergeIncomingStepsPreservingCachedPrefix(
                        existing: existingSteps,
                        incoming: fetchedSteps,
                        preserveUnmatchedRecentSteers: true,
                        totalLengthHint: totalHint,
                        isSnapshotComplete: isComplete
                    )
                    stepsByCascadeId[item.cascadeId] = merged
                }

                // Project discovered approvals directly onto summaries so Home cards appear immediately!
                if let sumIdx = summaries.firstIndex(where: {
                    $0.cascadeId == item.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, item.cascadeId)
                }) {
                    var updated = summaries[sumIdx]
                    updated.stepCount = max(updated.stepCount, totalHint)
                    updated = approvalSyncCoordinator.projectSummaryWithTrackedApprovals(
                        updated,
                        hostId: effectiveHost
                    )
                    if approvalSyncCoordinator.hasPendingApproval(cascadeId: updated.cascadeId, hostId: effectiveHost) {
                        stepConfirmedWaitingCascadeIds.insert(updated.cascadeId)
                        updated.status = .waiting
                        updated.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                            status: updated.status,
                            stepCount: updated.stepCount,
                            isUnread: true
                        )
                    }
                    if updated != summaries[sumIdx] {
                        summaries[sumIdx] = updated
                    }
                }

                approvalSyncCoordinator.recordCatchUpOutcome(
                    hostId: effectiveHost,
                    cascadeId: item.cascadeId,
                    succeeded: true,
                    queueWaitMs: elapsedMs
                )
                verifiedCount += 1
            } catch {
                let isAuth: Bool = {
                    if case AntigravityRPCError.unauthorized = error { return true }
                    if case let AntigravityRPCError.httpError(code, _) = error, code == 401 || code == 403 { return true }
                    return false
                }()
                let isTunnel = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                let failLabel: String = {
                    if isAuth { return "auth-invalid" }
                    if isTunnel { return "tunnel-unavailable" }
                    if case let AntigravityRPCError.httpError(code, _) = error { return "http-\(code)" }
                    return "rpc-error"
                }()
                approvalSyncCoordinator.recordCatchUpOutcome(
                    hostId: effectiveHost,
                    cascadeId: item.cascadeId,
                    succeeded: false,
                    failureReason: failLabel
                )
                if isAuth || isTunnel {
                    hostSyncHealthTracker.recordSyncFailure(
                        hostId: effectiveHost,
                        reason: failLabel,
                        isTunnelUnavailable: isTunnel,
                        isAuthInvalidated: isAuth,
                        generation: generation
                    )
                } else {
                    transientFailureByHost[effectiveHost] = failLabel
                }
            }
        }

        if verifiedCount == 0 {
            // Several reads failing in one pass are one failed attempt, not proof that the host is down.
            for (failedHost, failLabel) in transientFailureByHost {
                hostSyncHealthTracker.recordSyncFailure(hostId: failedHost, reason: failLabel, generation: generation)
            }
        } else {
            hostSyncHealthTracker.recordApprovalVerified(
                hostId: resolvedHostId,
                fromCache: false,
                pendingCatchUpCount: 0,
                staleConversationCount: 0,
                generation: generation
            )
        }
        syncHealthRevision &+= 1
        return verifiedCount
    }

    /// Runs a single forced step synchronization pass for `cascadeId` and awaits its completion.
    /// Used by pull-to-refresh so the native refresh indicator stays active for the actual sync duration,
    /// then automatically resumes live polling if the conversation is still streaming.
    public func refreshStepsForCascade(_ cascadeId: String) async {
        guard !cascadeId.isEmpty else { return }
        if earlierHistoryLoadFailureByCascadeId[cascadeId] != nil {
            earlierHistoryLoadFailureByCascadeId.removeValue(forKey: cascadeId)
        }
        // Use incremental delta / tail-first refresh (`bypassIdleCache: true`, `forceRefresh: false`)
        // so pull-to-refresh never throws away cached tail steps and re-downloads multi-MB `0..N` history.
        syncStepsForCascade(
            cascadeId,
            pollUntilIdle: false,
            forceRefresh: false,
            bypassIdleCache: true,
            cancelInFlight: true,
            showLatestSyncIndicator: true
        )
        let activeTask = stepPollingTask
        await activeTask?.value
        guard !Task.isCancelled, activeCascadeId == cascadeId else { return }
        if isCascadeStreaming, !hasActiveStepSync(for: cascadeId) {
            syncStepsForCascade(cascadeId, pollUntilIdle: true, forceRefresh: false, cancelInFlight: false)
        }
    }

    nonisolated internal static func mergeIncomingStepsPreservingCachedPrefix(
        existing: [CascadeStep],
        incoming: [CascadeStep],
        preserveUnmatchedRecentSteers: Bool = true,
        totalLengthHint: Int? = nil,
        isSnapshotComplete: Bool = true,
        steerSourceSteps: [CascadeStep]? = nil,
        writeSemantics: StepWriteSemantics? = nil
    ) -> [CascadeStep] {
        guard !incoming.isEmpty else { return existing }
        let canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)
        guard !existing.isEmpty else { return canonicalIncoming }
        let canonicalExisting = CascadeStep.canonicalizeSteps(existing)
        let firstIncomingIdx = canonicalIncoming.first?.stepIndex ?? 0
        let lastIncomingIdx = canonicalIncoming.last?.stepIndex ?? -1
        let lastExistingIdx = canonicalExisting.last?.stepIndex ?? -1
        let resolvedSemantics: StepWriteSemantics = writeSemantics ?? (
            isSnapshotComplete
                ? .tailRefresh(
                    totalLengthHint: totalLengthHint,
                    isSnapshotComplete: true,
                    allowDisjointFreshTailAdoption: true
                )
                : (firstIncomingIdx == 0 && lastExistingIdx > lastIncomingIdx
                    ? .earlierPage(
                        approvedRange: StepInterval(
                            startInclusive: firstIncomingIdx,
                            endExclusive: lastIncomingIdx + 1
                        )
                    )
                    : .liveDelta(
                        totalLengthHint: totalLengthHint,
                        isSnapshotComplete: false
                    ))
        )
        let baseMerged = StepHistoryMergePolicy.merge(
            existing: canonicalExisting,
            incoming: canonicalIncoming,
            semantics: resolvedSemantics
        ).steps

        let steerSource = steerSourceSteps ?? existing
        let steeredExisting = steerSource.filter {
            $0.type == .userInput
                && $0.deliveryStrategy == .nextInvocation
                && !($0.userInput?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        guard !steeredExisting.isEmpty else { return baseMerged }

        // Match each steered message by occurrence count (`priorCount` of identical normalized user
        // messages strictly before it) rather than a global text Set so repeated short phrases like
        // "ok" / "continue" never collide with earlier turns and get dropped.
        var mergedUserPositionsByNorm: [String: [Int]] = [:]
        for (pos, step) in baseMerged.enumerated() where step.type == .userInput {
            let norm = Self.normalizeOptimisticPrompt(step.userInput)
            if !norm.isEmpty {
                mergedUserPositionsByNorm[norm, default: []].append(pos)
            }
        }
        var positionsToTag = Set<Int>()
        var unmatchedSteers: [CascadeStep] = []
        for localSteer in steeredExisting {
            let norm = Self.normalizeOptimisticPrompt(localSteer.userInput)
            guard !norm.isEmpty else { continue }
            let priorCount = steerSource.reduce(into: 0) { count, step in
                if step.type == .userInput
                    && step.stepIndex < localSteer.stepIndex
                    && Self.normalizeOptimisticPrompt(step.userInput) == norm {
                    count += 1
                }
            }
            let matchesInMerged = mergedUserPositionsByNorm[norm] ?? []
            if matchesInMerged.count > priorCount {
                positionsToTag.insert(matchesInMerged[priorCount])
            } else {
                unmatchedSteers.append(localSteer)
            }
        }

        let tagged: [CascadeStep] = positionsToTag.isEmpty
            ? baseMerged
            : baseMerged.enumerated().map { pos, step in
                guard positionsToTag.contains(pos), step.deliveryStrategy == .unspecified else {
                    return step
                }
                var copy = step
                copy.deliveryStrategy = .nextInvocation
                return copy
            }

        guard preserveUnmatchedRecentSteers, !unmatchedSteers.isEmpty else { return tagged }

        let now = Date()
        let isActivelyStreaming = Self.hasActiveOrPendingSteps(tagged)
        let maxKeepAge: TimeInterval = isActivelyStreaming ? 600.0 : 300.0
        let missingRecentSteers = unmatchedSteers.filter { localSteer in
            let age = now.timeIntervalSince(localSteer.createdAt)
            return age >= 0 && age <= maxKeepAge
        }
        guard !missingRecentSteers.isEmpty else { return tagged }
        var tailIdx = (tagged.map(\.stepIndex).max() ?? -1) + 1
        var result = tagged
        for steerStep in missingRecentSteers {
            var adjusted = steerStep
            adjusted.stepIndex = tailIdx
            tailIdx += 1
            result.append(adjusted)
        }
        return result
    }

    internal func isIdleCachedTrajectoryFresh(
        cascadeId: String,
        cachedSteps: [CascadeStep],
        summary: CascadeSummary?
    ) -> Bool {
        guard !cachedSteps.isEmpty, let summary else { return false }
        let hasOriginOrHydratedTail = (cachedSteps.first?.stepIndex ?? 0) == 0
            || CascadeStep.isHydratedTailSlice(in: cachedSteps)
        guard !CascadeStep.hasSuspiciousStepOrdering(in: cachedSteps),
              hasOriginOrHydratedTail else {
            return false
        }
        guard !isAwaitingUserTurn(for: cascadeId) else { return false }
        guard !summary.needsTitleHydration else { return false }
        // The bubble of a message that was not sent is no step of the host, and nobody is going to answer it.
        let hostSteps = cachedSteps.filter { !$0.isOptimisticLocal }
        guard summary.status == .cancelled || !CascadeStep.hasUnansweredLatestUserTurn(in: hostSteps) else { return false }
        let knownCount = summary.stepCount
        let cachedExtent = CascadeStep.coveredStepExtent(in: hostSteps)
        let marker = syncedStepsMarkerByCascadeId[cascadeId]
        let satisfiesKnownCountOrSyncedMarker =
            (knownCount > 0 && cachedExtent >= knownCount)
            || (knownCount == 0 && marker != nil && marker!.updatedAt >= summary.updatedAt)
        guard satisfiesKnownCountOrSyncedMarker else { return false }
        let hasActiveSteps = CascadeStep.hasActiveTrailingStep(in: cachedSteps)
            || cachedSteps.contains {
                $0.status == .waiting
                    || $0.status == .blocked
                    || $0.isQueuedInOutbox
            }
        guard !hasActiveSteps else { return false }

        // Completed Desktop conversations frequently report `CASCADE_RUN_STATUS_IDLE` (decoded as `.unspecified`).
        // Allow any non-active settled summary (`.done`, `.error`, `.cancelled`, `.unspecified`) to hit the 0-RTT
        // cache fast-path on cold start as well as warm switches when `cachedSteps.count >= summary.stepCount`.
        let isActiveSummary = summary.status == .inProgress
            || summary.status == .pending
            || summary.status == .waiting
            || summary.status == .blocked
        guard !isActiveSummary else { return false }
        guard !hasIncompleteSummarySync else { return false }
        let validatedAt = stepCacheValidatedAtByCascadeId[cascadeId]
        if let watermark = cacheRevalidationWatermarkAt {
            guard let validatedAt, validatedAt >= watermark else {
                return false
            }
        }
        if let validatedAt,
           stepCacheSoftTtlSeconds > 0,
           Date().timeIntervalSince(validatedAt) >= stepCacheSoftTtlSeconds {
            return false
        }
        if let marker {
            return marker.updatedAt >= summary.updatedAt && marker.stepCount >= knownCount
        }
        return true
    }

    /// Marks all in-session step caches stale for Stale-While-Revalidate (SWR) without discarding
    /// cached transcripts, so the next entry into any cached conversation paints in 0ms while
    /// silently running a lightweight incremental delta check against the server.
    internal func markAllStepCachesStaleForRevalidation() {
        cacheRevalidationWatermarkAt = Date()
        for cid in syncedStepsMarkerByCascadeId.keys {
            stepCacheValidatedAtByCascadeId[cid] = .distantPast
        }
        for cid in stepsByCascadeId.keys where !(stepsByCascadeId[cid]?.isEmpty ?? true) {
            stepCacheValidatedAtByCascadeId[cid] = .distantPast
        }
    }

    /// Resolves a possibly rotated Cloud Relay instance UUID from cached summaries to the currently
    /// reachable instance UUID in the same Mac host family (matching KMP `AntigravityCoreCoordinator`).
    internal func resolveLiveRelayTargetUuid(
        rawUuid: String?,
        hintHostName: String?
    ) -> String? {
        guard activeHost.channel == .cloudRelay, !availableRelayInstances.isEmpty else {
            return rawUuid
        }
        let trimmedUuid = rawUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedHint = hintHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !trimmedUuid.isEmpty,
           let exact = availableRelayInstances.first(where: { $0.uuid == trimmedUuid }) {
            if exact.status.isReachable { return exact.uuid }
            let exactName = exact.name.trimmingCharacters(in: .whitespacesAndNewlines)
            if !exactName.isEmpty,
               let rotated = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable && $0.sameHostFamily(as: exactName)
               }) {
                return rotated.uuid
            }
            if !trimmedHint.isEmpty,
               let rotatedByHint = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable && $0.sameHostFamily(as: trimmedHint)
               }) {
                return rotatedByHint.uuid
            }
            return exact.uuid
        }
        if !trimmedHint.isEmpty,
           let byName = availableRelayInstances.first(where: {
               $0.status.isReachable && ($0.name == trimmedHint || $0.sameHostFamily(as: trimmedHint))
           }) {
            return byName.uuid
        }
        return rawUuid
    }

    /// Synchronizes `GetCascadeTrajectorySteps` (local-default Binary Protobuf + targeted JSON repair + runtime JSON ceiling learning) for `cascadeId`.
    /// Polls adaptively ONLY while an agent turn is actively streaming (`500ms` LAN / `1.0s` Relay; slowed in Low Power Mode).
    /// When the conversation is idle and the push stream is healthy, stops polling completely (0 idle RPCs) and relies
    /// on `JetboxSubscribeToSummaries` to wake step sync on demand.
    public func syncStepsForCascade(
        _ cascadeId: String,
        pollUntilIdle: Bool = true,
        forceRefresh: Bool = false,
        bypassIdleCache: Bool = false,
        cancelInFlight: Bool = true,
        showLatestSyncIndicator: Bool = false,
        preserveEmptyLoadError: Bool = false
    ) {
        let existingStepsAtEntry = stepsByCascadeId[cascadeId] ?? []
        let entrySummary = routingSummary(for: cascadeId)
        let isActiveRunAtEntry = entrySummary?.status == .inProgress
            || entrySummary?.status == .pending
            || entrySummary?.status == .waiting
            || entrySummary?.status == .blocked
        let hasOptimisticSendAtEntry = (optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
            || isAwaitingUserTurn(for: cascadeId)
            || hasInFlightSend(for: cascadeId)
        let hasPendingPrioritizedRefresh: Bool = {
            guard !cascadeId.isEmpty, let pendingCid = pendingPrioritizedRefreshCascadeId, !pendingCid.isEmpty else {
                return false
            }
            return pendingCid == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(pendingCid, cascadeId)
        }()
        if hasPendingPrioritizedRefresh && hasOptimisticSendAtEntry {
            pendingPrioritizedRefreshCascadeId = nil
        }
        let effectivePendingPrioritizedRefresh = hasPendingPrioritizedRefresh && !hasOptimisticSendAtEntry
        let forceRefresh = forceRefresh || effectivePendingPrioritizedRefresh
        let showLatestSyncIndicator = (showLatestSyncIndicator || effectivePendingPrioritizedRefresh) && !hasOptimisticSendAtEntry
        let keepExistingLoadFailureCard = preserveEmptyLoadError
            && !forceRefresh
            && !showLatestSyncIndicator
            && activeCascadeId == cascadeId
            && existingStepsAtEntry.isEmpty
            && stepLoadErrorText != nil
            && lastFailedSendByCascadeId[cascadeId] == nil
        let isLocallyEmptyOrUnanswered = existingStepsAtEntry.isEmpty
            || (CascadeStep.hasUnansweredLatestUserTurn(in: existingStepsAtEntry)
                && entrySummary?.status != .cancelled
                && !isActiveRunAtEntry
                && !hasOptimisticSendAtEntry)
        let knownCountForSync = entrySummary?.stepCount ?? 0
        let existingExtentAtEntry = CascadeStep.coveredStepExtent(in: existingStepsAtEntry)
        let hasHydratedTailAtEntry = CascadeStep.isHydratedTailSlice(in: existingStepsAtEntry)
            || ((existingStepsAtEntry.first?.stepIndex ?? 0) > 0
                && !existingStepsAtEntry.allSatisfy { $0.type == .userInput }
                && existingStepsAtEntry.contains(where: \.hasRenderableChatContent))
        let hasMissingPrefixInMemory = !existingStepsAtEntry.isEmpty
            && !hasHydratedTailAtEntry
            && (
                (existingStepsAtEntry.first?.stepIndex ?? 0) > 0
                    || (knownCountForSync > existingExtentAtEntry
                        && existingStepsAtEntry.allSatisfy { $0.type == .userInput }
                        && !isActiveRunAtEntry
                        && !hasOptimisticSendAtEntry)
            )
        if !cascadeId.isEmpty,
           stepPollingTask != nil,
           activeStepSyncCascadeId == cascadeId {
            if !forceRefresh && !bypassIdleCache {
                if !keepExistingLoadFailureCard && (isLocallyEmptyOrUnanswered || hasMissingPrefixInMemory) && !isUnsentLocalNewConversation(cascadeId) {
                    isLoadingSteps = true
                }
                if showLatestSyncIndicator && !isUnsentLocalNewConversation(cascadeId) {
                    isSyncingLatestSteps = true
                }
                if pollUntilIdle {
                    activeStepSyncPollsUntilIdle = true
                }
                return
            }
            if !cancelInFlight && !isSleepingBetweenStepPolls {
                // Never cancel an active foreground step sync (disk cache read, preload coalescing,
                // live RPC fetch, or projection persist) because a push summary arrived mid-flight
                // (e.g. KMP `applyHydratedStepsMetadata` emitting right before returning steps).
                // Record a deferred re-check once the active iteration finishes.
                pendingStreamResyncCascadeId = cascadeId
                if !keepExistingLoadFailureCard && (isLocallyEmptyOrUnanswered || hasMissingPrefixInMemory) && !isUnsentLocalNewConversation(cascadeId) {
                    isLoadingSteps = true
                }
                if showLatestSyncIndicator && !isUnsentLocalNewConversation(cascadeId) {
                    isSyncingLatestSteps = true
                }
                if pollUntilIdle {
                    activeStepSyncPollsUntilIdle = true
                }
                return
            }
        }

        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        inFlightStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil
        stepSyncGeneration &+= 1
        let generation = stepSyncGeneration
        let readSourceTag: ChatStepReadSource = {
            if showLatestSyncIndicator { return .foregroundRecoveryTail }
            if forceRefresh { return .pullToRefresh }
            return .initialOpenTail
        }()
        lastReadSourceByCascadeId[cascadeId] = readSourceTag
        inFlightTailReadMetaByCascadeId[cascadeId] = StepReadRequestMeta(
            cascadeId: cascadeId,
            writeSemanticsName: StepWriteSemantics.tailRefresh().wireName,
            readSource: readSourceTag,
            historyGeneration: historyDataVersionByCascadeId[cascadeId] ?? 0,
            startContentRevision: stepContentRevisionByCascadeId[cascadeId] ?? 0
        )
        if isResettingTransportForForegroundResume && !isNetworkingSuspended {
            if !cascadeId.isEmpty && !isUnsentLocalNewConversation(cascadeId) {
                pendingStepSyncAfterForegroundResetCascadeId = cascadeId
                if !keepExistingLoadFailureCard && (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                    isLoadingSteps = true
                }
            }
            return
        }
        guard !isNetworkingSuspended else {
            isLoadingSteps = false
            if !showLatestSyncIndicator {
                isSyncingLatestSteps = false
            }
            return
        }
        guard (hasPairedBackend || isLiveBackendConnected), !cascadeId.isEmpty else {
            isLoadingSteps = false
            isSyncingLatestSteps = false
            return
        }

        let keepApprovalFailure = (stepLoadErrorText?.hasPrefix("Approval failed:") == true)
            && (stepsByCascadeId[cascadeId]?.contains(where: \.isWaitingForUser) == true)
        if let failed = lastFailedSendByCascadeId[cascadeId] {
            stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
        } else if !keepApprovalFailure && !keepExistingLoadFailureCard {
            stepLoadErrorText = nil
        }

        // Local optimistic IDs (`cas-<8hex>` / `cascade-new-*`) have not been materialized on the server
        // via `StartCascade` yet. Still load any disk-persisted steps (e.g. failed or queued offline messages)
        // so returning to the chat never renders a blank screen.
        if (cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId))
            || cascadeId.hasPrefix("cascade-new-") {
            isLoadingSteps = false
            isSyncingLatestSteps = false
            if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                let storeRef = projectionStore
                Task { [weak self] in
                    let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                    guard !cached.isEmpty, let self else { return }
                    if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty {
                        self.stepsByCascadeId[cascadeId] = cached
                        self.harvestEmbedResources(from: cached)
                        self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: cached, persist: false)
                    }
                }
            }
            return
        }

        let initialSummary = routingSummary(for: cascadeId)
        let initialSummaryIsCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: initialSummary)
        let withinInitialOptimisticSend = (optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
        let isBrandNewEmptySession = isUnsentLocalNewConversation(cascadeId)
        let summaryHostOnline = isSummaryHostOnline(initialSummary)
        let isKnownOfflineLocal = hasPairedBackend
            && !summaryHostOnline
            && !initialSummaryIsCloud
        let isKnownOfflineCloud = hasPairedBackend
            && !summaryHostOnline
            && initialSummaryIsCloud
        let isKnownOfflineTarget = isKnownOfflineLocal || isKnownOfflineCloud
        let isConfirmedOfflinePeerHost = isKnownOfflineLocal && isLiveBackendConnected
        let isActivelyConnectingNow = !isConfirmedOfflinePeerHost
            && !isLiveBackendConnected
            && (isConnectingToBackend || connectionLifecyclePhase == .connecting)
        let isConfirmedOfflineLocal = isKnownOfflineLocal && !isActivelyConnectingNow
        // Before the initial handshake finishes (`rpcClient == nil && !isLiveBackendConnected`),
        // `kmpEngine` may already be instantiated while its internal `activeClient()` is still `null`.
        // Treat pre-handshake cold starts as connecting/cached-only so we never clear `isLoadingSteps`
        // with a fake empty `[]` return before the network connection finishes.
        let canReachCloudViaKmp = kmpEngine != nil
            && activeHost.channel == .cloudRelay
            && initialSummaryIsCloud
            && hasPairedBackend
            && !isActivelyConnectingNow
        let canReachOnlinePeerViaKmp = kmpEngine != nil
            && (kmpEngine?.hasActiveBackendClient == true)
            && activeHost.channel == .cloudRelay
            && !initialSummaryIsCloud
            && summaryHostOnline
            && hasPairedBackend
            && !isActivelyConnectingNow
        let hasReadyRemoteClient = rpcClient != nil
            || (kmpEngine != nil && isLiveBackendConnected)
            || canReachCloudViaKmp
            || canReachOnlinePeerViaKmp
        let storeRef = projectionStore

        if isBrandNewEmptySession {
            isLoadingSteps = false
            isSyncingLatestSteps = false
            if isKnownOfflineTarget || !forceRefresh {
                return
            }
        }

        // Confirmed-offline local Mac (whether all local hosts are offline or a peer Mac is offline),
        // iPhone no-network, or pre-handshake cold start: serve persisted/cached steps immediately
        // without issuing doomed live RPCs that surface HTTP 503 banners over cached transcripts.
        guard isDeviceNetworkReachable, !isConfirmedOfflineLocal, hasReadyRemoteClient else {
            let offlineHostLabel = initialSummary?.originHostName ?? activeHost.hostname
            let shouldNoteUncachedOffline = (!isDeviceNetworkReachable || isKnownOfflineTarget)
                && !isBrandNewEmptySession
                && !isActivelyConnectingNow
            let keepSyncingWhileConnecting = isActivelyConnectingNow
                && showLatestSyncIndicator
                && !isBrandNewEmptySession
                && isDeviceNetworkReachable
                && !isConfirmedOfflineLocal
            if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                isLoadingSteps = !keepExistingLoadFailureCard && isActivelyConnectingNow && !isBrandNewEmptySession
                isSyncingLatestSteps = keepSyncingWhileConnecting
                activeStepSyncCascadeId = cascadeId
                inFlightStepSyncCascadeId = cascadeId
                activeStepSyncPollsUntilIdle = pollUntilIdle
                stepPollingTask = Task { [weak self] in
                    defer {
                        if let self, self.stepSyncGeneration == generation {
                            self.stepPollingTask = nil
                            self.activeStepSyncCascadeId = nil
                            if self.inFlightStepSyncCascadeId == cascadeId {
                                self.inFlightStepSyncCascadeId = nil
                            }
                            self.activeStepSyncPollsUntilIdle = false
                        }
                    }
                    let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                    guard let self, !Task.isCancelled, self.stepSyncGeneration == generation else { return }
                    let matchesActive = self.activeCascadeId == cascadeId
                        || AntigravityCloudDetector.matchesCascadeIdentifier(self.activeCascadeId, cascadeId)
                    if !cached.isEmpty {
                        if self.confirmedServerStepsByCascadeId[cascadeId] == nil {
                            self.confirmedServerStepsByCascadeId[cascadeId] = cached.filter { !$0.isQueuedInOutbox }
                        }
                        if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty {
                            self.stepsByCascadeId[cascadeId] = cached
                            self.harvestEmbedResources(from: cached)
                        }
                        self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: cached, persist: false)
                        if matchesActive {
                            let isCancelledSummary = self.summaries.first(where: { $0.cascadeId == cascadeId })?.status == .cancelled
                            let stillConnectingForUnanswered = isActivelyConnectingNow
                                && !isBrandNewEmptySession
                                && !isCancelledSummary
                                && CascadeStep.hasUnansweredLatestUserTurn(in: cached)
                            self.isLoadingSteps = stillConnectingForUnanswered
                            let stillConnecting = !self.isLiveBackendConnected
                                && (self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting)
                            if !stillConnecting {
                                self.isSyncingLatestSteps = false
                            }
                            self.stepLoadErrorText = nil
                        }
                    } else if shouldNoteUncachedOffline && matchesActive {
                        self.isLoadingSteps = false
                        self.isSyncingLatestSteps = false
                        if !(keepExistingLoadFailureCard && self.stepLoadErrorText != nil) {
                            if !self.isDeviceNetworkReachable {
                                self.stepLoadErrorText = "No internet connection and this conversation has not been cached on this device yet."
                            } else if isKnownOfflineCloud {
                                self.stepLoadErrorText = "All paired Antigravity Desktop hosts are currently offline and this conversation has not been cached on this device yet."
                            } else {
                                self.stepLoadErrorText = "\(offlineHostLabel) is currently offline and this conversation has not been cached on this device yet."
                            }
                        }
                        if self.isDeviceNetworkReachable && !isKnownOfflineCloud {
                            // When a peer Mac is marked offline behind an online Cloud Relay (or on explicit retry),
                            // run a lightweight `ListInstances` check so a recently woken/reconnected Mac heals automatically.
                            if (isConfirmedOfflinePeerHost || forceRefresh)
                                && self.activeHost.channel == .cloudRelay
                                && !self.isVerificationMode {
                                let probeInterval: TimeInterval = forceRefresh ? 0.0 : 5.0
                                Task { [weak self] in
                                    await self?.refreshAvailableRelayHostsIfStale(
                                        minIntervalSeconds: probeInterval,
                                        verifyEndToEnd: false
                                    )
                                }
                            }
                        }
                    } else {
                        let stillConnecting = !self.isLiveBackendConnected
                            && (self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting)
                        if !stillConnecting && matchesActive {
                            self.isLoadingSteps = false
                            self.isSyncingLatestSteps = false
                        }
                    }
                }
            } else {
                let existingCached = stepsByCascadeId[cascadeId] ?? []
                isLoadingSteps = isActivelyConnectingNow
                    && !isBrandNewEmptySession
                    && CascadeStep.hasUnansweredLatestUserTurn(in: existingCached)
                isSyncingLatestSteps = keepSyncingWhileConnecting
            }
            return
        }

        if hasPendingPrioritizedRefresh {
            pendingPrioritizedRefreshCascadeId = nil
        }

        let initialInMemorySteps = stepsByCascadeId[cascadeId] ?? []
        let initialKnownCount = initialSummary?.stepCount ?? 0
        let initialInMemoryExtent = CascadeStep.coveredStepExtent(in: initialInMemorySteps)
        let isActiveRunSummary = initialSummary?.status == .inProgress
            || initialSummary?.status == .pending
            || initialSummary?.status == .waiting
            || initialSummary?.status == .blocked
        let hasInitialOptimisticTurn = withinInitialOptimisticSend
            || isAwaitingUserTurn(for: cascadeId)
            || hasInFlightSend(for: cascadeId)
        let hasInitialHydratedTail = CascadeStep.isHydratedTailSlice(in: initialInMemorySteps)
            || ((initialInMemorySteps.first?.stepIndex ?? 0) > 0
                && !initialInMemorySteps.allSatisfy { $0.type == .userInput }
                && initialInMemorySteps.contains(where: \.hasRenderableChatContent))
        let hasMissingHistoryPrefix = !initialInMemorySteps.isEmpty
            && !isBrandNewEmptySession
            && !hasInitialHydratedTail
            && (
                (initialInMemorySteps.first?.stepIndex ?? 0) > 0
                    || (initialKnownCount > initialInMemoryExtent
                        && initialInMemorySteps.allSatisfy { $0.type == .userInput }
                        && !isActiveRunSummary
                        && !hasInitialOptimisticTurn)
            )
        let hasInitialUnansweredUserTurn = CascadeStep.hasUnansweredLatestUserTurn(in: initialInMemorySteps)
        let needsHistoryBackfill = !isBrandNewEmptySession && (
            hasMissingHistoryPrefix
                || (forceRefresh && !showLatestSyncIndicator && (initialInMemorySteps.isEmpty || (!isActiveRunSummary && !hasInitialOptimisticTurn)))
                || (!initialInMemorySteps.isEmpty
                    && (initialKnownCount > initialInMemoryExtent || hasInitialUnansweredUserTurn)
                    && !isActiveRunSummary
                    && !hasInitialOptimisticTurn)
        )
        if !keepExistingLoadFailureCard && ((initialInMemorySteps.isEmpty && !isBrandNewEmptySession) || needsHistoryBackfill) {
            isLoadingSteps = true
        } else {
            isLoadingSteps = false
        }
        if showLatestSyncIndicator && !isBrandNewEmptySession && !hasInitialOptimisticTurn {
            isSyncingLatestSteps = true
        }

        let clientRef = rpcClient
        let countsAsForeground = pollUntilIdle || activeRoute == .cascadeChat(cascadeId)
        activeStepSyncCascadeId = cascadeId
        inFlightStepSyncCascadeId = cascadeId
        activeStepSyncPollsUntilIdle = pollUntilIdle
        if countsAsForeground {
            activeForegroundStepSyncCount += 1
            let shouldPreemptTargetPreload = initialSummaryIsCloud || initialKnownCount >= 50
            preemptNonTargetPreloads(
                keeping: shouldPreemptTargetPreload ? nil : cascadeId,
                targetCascadeId: cascadeId
            )
            if !initialInMemorySteps.isEmpty {
                kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "memHit")
            }
        }
        let firstOpenBudget: OperationDeadlineBudget? = (countsAsForeground && !forceRefresh)
            ? OperationDeadlineBudget(
                kind: .chatFirstOpen,
                totalBudgetMs: firstOpenBudgetTotalMsOverrideForTesting ?? OperationDeadlineKind.chatFirstOpen.defaultTotalBudgetMs,
                uxHintAfterMs: firstOpenUxHintAfterMsOverrideForTesting.map { Optional($0) } ?? OperationDeadlineKind.chatFirstOpen.defaultUxHintAfterMs
            )
            : nil
        let slowHintTask: Task<Void, Never>? = {
            guard let budget = firstOpenBudget, let hintAfterMs = budget.uxHintAfterMs, hintAfterMs > 0 else {
                return nil
            }
            return Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(hintAfterMs) * 1_000_000)
                guard !Task.isCancelled, let self, self.stepSyncGeneration == generation else { return }
                let hasReadableNow = (self.stepsByCascadeId[cascadeId] ?? []).contains(where: \.hasReadableConversationText)
                if !hasReadableNow {
                    self.firstOpenSlowHintCascadeIds.insert(cascadeId)
                    self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "budgetHint")
                }
            }
        }()
        if pollUntilIdle, let engine = kmpEngine, engine.supportsNativeLiveChatStream {
            startKmpLiveChatSubscriptionIfNeeded()
            // P0-3: For Running sessions that already have cached steps, attach live stream immediately
            // without waiting for initial sync / wire repair to complete.
            if isActiveRunSummary && !initialInMemorySteps.isEmpty {
                engine.startLiveChatStream(
                    cascadeId: cascadeId,
                    isCloud: initialSummaryIsCloud,
                    instanceUuidOverride: initialSummary?.originInstanceUuid
                )
            }
        }
        stepPollingTask = Task { [weak self] in
            defer {
                slowHintTask?.cancel()
                if let self {
                    self.firstOpenSlowHintCascadeIds.remove(cascadeId)
                    if let firstOpenBudget {
                        self.lastFirstOpenDeadlineTelemetry = firstOpenBudget.telemetrySnapshot()
                    }
                    if countsAsForeground {
                        self.activeForegroundStepSyncCount = max(0, self.activeForegroundStepSyncCount - 1)
                    }
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = false
                        if self.pendingStreamResyncCascadeId == cascadeId {
                            self.pendingStreamResyncCascadeId = nil
                        }
                        if self.activeCascadeId == cascadeId
                            || AntigravityCloudDetector.matchesCascadeIdentifier(self.activeCascadeId, cascadeId) {
                            self.isLoadingSteps = false
                            self.isSyncingLatestSteps = false
                        }
                        self.stepPollingTask = nil
                        self.activeStepSyncCascadeId = nil
                        if self.inFlightStepSyncCascadeId == cascadeId {
                            self.inFlightStepSyncCascadeId = nil
                        }
                        self.inFlightTailReadMetaByCascadeId.removeValue(forKey: cascadeId)
                        self.activeStepSyncPollsUntilIdle = false
                    }
                }
            }
            let currentForDisk = self?.stepsByCascadeId[cascadeId] ?? []
            let needsDiskHydration = currentForDisk.isEmpty
                || ((currentForDisk.first?.stepIndex ?? 0) > 0
                    && !CascadeStep.isHydratedTailSlice(in: currentForDisk)
                    && initialKnownCount > currentForDisk.count)
            if needsDiskHydration {
                self?.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "disk")
                let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                if self?.stepSyncGeneration == generation {
                    self?.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: cached.isEmpty ? "diskMiss" : "diskHit")
                }
                if !cached.isEmpty, let self {
                    let latestNow = self.stepsByCascadeId[cascadeId] ?? []
                    let confirmedNow = self.confirmedServerSteps(for: cascadeId)
                    // Late disk read arriving after live/network steps: NEVER overwrite newer tail steps!
                    // Reconcile non-destructively so disk cache can only fill missing earlier prefix/holes.
                    let reconciledDisk: [CascadeStep] = {
                        if confirmedNow.isEmpty && latestNow.isEmpty {
                            return cached
                        }
                        return StepHistoryMergePolicy.merge(
                            existing: confirmedNow.isEmpty ? latestNow.filter { !$0.isQueuedInOutbox } : confirmedNow,
                            incoming: cached.filter { !$0.isQueuedInOutbox },
                            semantics: .tailRefresh(
                                totalLengthHint: nil,
                                isSnapshotComplete: false,
                                allowDisjointFreshTailAdoption: false
                            )
                        ).steps
                    }()
                    let diskAddedCoverage = latestNow.isEmpty
                        || reconciledDisk.count > confirmedNow.count
                        || ((reconciledDisk.first?.stepIndex ?? Int.max) < (confirmedNow.first?.stepIndex ?? Int.max))
                    if diskAddedCoverage {
                        self.confirmedServerStepsByCascadeId[cascadeId] = reconciledDisk.filter { !$0.isQueuedInOutbox }
                        let mergedCached = self.mergeRemoteStepsPreservingOptimisticTurn(
                            cascadeId: cascadeId,
                            remoteSteps: reconciledDisk,
                            source: .diskCache
                        )
                        if mergedCached != latestNow {
                            self.stepsByCascadeId[cascadeId] = mergedCached
                            self.harvestEmbedResources(from: mergedCached)
                        }
                        self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: mergedCached, persist: false)
                        let mergedCachedExtent = CascadeStep.coveredStepExtent(in: mergedCached)
                        let cachedNeedsMore = (forceRefresh && !showLatestSyncIndicator && !hasInitialOptimisticTurn)
                            || ((initialKnownCount > mergedCachedExtent || CascadeStep.hasUnansweredLatestUserTurn(in: mergedCached))
                                && !isActiveRunSummary
                                && !hasInitialOptimisticTurn)
                        if !cachedNeedsMore && self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                            self.isLoadingSteps = false
                        }
                    }
                }
            }

            // 0-RTT idle cached fast-path: if cached steps already match a settled terminal summary
            // with no active/pending/waiting/queued steps and are within the soft SWR TTL, render
            // immediately with zero network RTTs.
            if let self, !forceRefresh, !bypassIdleCache {
                let cachedNow = self.stepsByCascadeId[cascadeId] ?? []
                if let failedNow = self.lastFailedSendByCascadeId[cascadeId],
                   self.isFailedMessageOnHost(failedNow, in: cascadeId, steps: self.confirmedServerSteps(for: cascadeId)) {
                    self.clearResolvedFailedSend(for: cascadeId)
                }
                let currentSummary = self.routingSummary(for: cascadeId)
                let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                if !withinOptimistic,
                   self.isIdleCachedTrajectoryFresh(
                       cascadeId: cascadeId,
                       cachedSteps: cachedNow,
                       summary: currentSummary
                   ) {
                    if let currentSummary {
                        self.syncedStepsMarkerByCascadeId[cascadeId] = (
                            stepCount: max(currentSummary.stepCount, CascadeStep.coveredStepExtent(in: cachedNow)),
                            updatedAt: currentSummary.updatedAt
                        )
                    }
                    if self.stepCacheValidatedAtByCascadeId[cascadeId] == nil {
                        self.stepCacheValidatedAtByCascadeId[cascadeId] = Date()
                    }
                    if self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                        self.isLoadingSteps = false
                        self.isSyncingLatestSteps = false
                        if self.lastFailedSendByCascadeId[cascadeId] == nil {
                            self.stepLoadErrorText = nil
                        }
                    }
                    // If another chat has opened since, the one live stream belongs to that chat's sync.
                    if self.stepSyncGeneration == generation,
                       self.activeStepSyncPollsUntilIdle,
                       let engine = self.kmpEngine,
                       engine.supportsNativeLiveChatStream {
                        let isCloudChat = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: currentSummary)
                        if !self.shouldDeferIdleLargeRelayLiveStream(
                            cascadeId: cascadeId,
                            summary: currentSummary,
                            isCloud: isCloudChat
                        ) {
                            engine.startLiveChatStream(
                                cascadeId: cascadeId,
                                isCloud: isCloudChat,
                                instanceUuidOverride: currentSummary?.originInstanceUuid
                            )
                        }
                    }
                    self.scheduleInitialWindowBackfillIfNeeded(
                        cascadeId: cascadeId,
                        loadedSteps: cachedNow,
                        summary: currentSummary
                    )
                    return
                }
            }

            // P0-1: Bounded foreground preload takeover — verify host/generation compatibility and cap
            // waiting to `min(preloadTakeoverWaitCapMs, firstOpenBudget.remainingMs)` without blocking
            // on uncancellable child tasks. On timeout or mismatch, take over cleanly and force a fresh
            // foreground read so KMP never re-coalesces onto the stalled preload.
            var didTakeOverStalledPreload = false
            if let self, (!forceRefresh || !cancelInFlight), let inFlightPreload = self.inFlightPreloadTasksByCascadeId[cascadeId] {
                let preloadMeta = self.inFlightPreloadMetaByCascadeId[cascadeId]
                let expectedHostId = initialSummary?.originInstanceUuid ?? self.activeHost.instanceId
                let isCompatible = preloadMeta.map {
                    !$0.isTakenOver
                        && $0.hostSwitchGeneration == self.hostSwitchGeneration
                        && ($0.hostId.isEmpty || expectedHostId.isEmpty || $0.hostId == expectedHostId)
                } ?? true
                if !isCompatible || initialSummaryIsCloud {
                    preloadMeta?.isTakenOver = true
                    didTakeOverStalledPreload = true
                    self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "preloadTakeover")
                } else {
                    self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "preloadWait")
                    let budgetRemMs = firstOpenBudget?.remainingMs() ?? self.preloadTakeoverWaitCapMs
                    let boundedWaitMs = max(1, min(self.preloadTakeoverWaitCapMs, budgetRemMs))
                    let boundedPreloadResult = await Self.awaitPreloadTaskWithBoundedTimeout(
                        inFlightPreload,
                        timeoutMs: boundedWaitMs
                    )
                    guard !Task.isCancelled, self.stepSyncGeneration == generation else { return }
                    if let rawPreloadedSteps = boundedPreloadResult {
                        let serverOnlyPreload = MessageEchoReconciler.extractConfirmedServerSteps(rawPreloadedSteps)
                        self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: serverOnlyPreload.isEmpty ? "preloadEmpty" : "preloadHit")
                        if !serverOnlyPreload.isEmpty {
                    let confirmedBase = self.confirmedServerSteps(for: cascadeId)
                    let preloadSource: StepMergeSource = (serverOnlyPreload.first?.stepIndex ?? 0) == 0 ? .fullSnapshot : .tailPage
                    let confirmedPreloaded = MessageEchoReconciler.mergeServerSteps(
                        existingConfirmed: confirmedBase,
                        incomingSteps: serverOnlyPreload,
                        source: preloadSource,
                        isSnapshotComplete: preloadSource == .fullSnapshot
                    ).steps
                    self.confirmedServerStepsByCascadeId[cascadeId] = confirmedPreloaded
                    let (preloadedSteps, isFailedSendSettled) = self.mergeSettlingFailedSend(in: cascadeId) {
                        self.mergeRemoteStepsPreservingOptimisticTurn(
                            cascadeId: cascadeId,
                            remoteSteps: confirmedPreloaded,
                            source: preloadSource,
                            isSnapshotComplete: preloadSource == .fullSnapshot
                        )
                    }
                    if (self.stepsByCascadeId[cascadeId] ?? []) != preloadedSteps {
                        self.stepsByCascadeId[cascadeId] = preloadedSteps
                        self.harvestEmbedResources(from: preloadedSteps)
                    }
                    self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: preloadedSteps, persist: false)
                    let refreshedSummary = self.routingSummary(for: cascadeId)
                    let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                    let preloadIsFreshIdle = !withinOptimistic
                        && self.isIdleCachedTrajectoryFresh(
                            cascadeId: cascadeId,
                            cachedSteps: preloadedSteps,
                            summary: refreshedSummary
                        )
                    if isFailedSendSettled {
                        self.clearResolvedFailedSend(for: cascadeId)
                    } else if self.lastFailedSendByCascadeId[cascadeId]?.isDeliveryOutcomeUnknown == true {
                        self.scheduleAutoReconcileUnconfirmedSendIfNeeded(
                            for: cascadeId,
                            knownStepCount: max(
                                CascadeStep.coveredStepExtent(in: confirmedPreloaded),
                                refreshedSummary?.stepCount ?? 0
                            )
                        )
                    }
                    if self.activeCascadeId == cascadeId {
                        let preloadStillNeedsReply = !preloadIsFreshIdle
                            && CascadeStep.hasUnansweredLatestUserTurn(in: preloadedSteps)
                            && !withinOptimistic
                            && !self.hasPendingOptimisticUserTurn(for: cascadeId)
                            && !self.hasInFlightSend(for: cascadeId)
                        if !preloadStillNeedsReply {
                            self.isLoadingSteps = false
                        }
                        if self.lastFailedSendByCascadeId[cascadeId] == nil {
                            self.stepLoadErrorText = nil
                        }
                    }
                    if preloadIsFreshIdle {
                        if self.pendingStreamResyncCascadeId == cascadeId {
                            self.pendingStreamResyncCascadeId = nil
                        }
                        if let refreshedSummary {
                            self.syncedStepsMarkerByCascadeId[cascadeId] = (
                                stepCount: max(refreshedSummary.stepCount, CascadeStep.coveredStepExtent(in: preloadedSteps)),
                                updatedAt: refreshedSummary.updatedAt
                            )
                        }
                        if self.activeStepSyncPollsUntilIdle,
                           let engine = self.kmpEngine,
                           engine.supportsNativeLiveChatStream {
                            let isCloudChat = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: refreshedSummary)
                            if !self.shouldDeferIdleLargeRelayLiveStream(
                                cascadeId: cascadeId,
                                summary: refreshedSummary,
                                isCloud: isCloudChat
                            ) {
                                engine.startLiveChatStream(
                                    cascadeId: cascadeId,
                                    isCloud: isCloudChat,
                                    instanceUuidOverride: refreshedSummary?.originInstanceUuid
                                )
                            }
                        }
                        self.scheduleInitialWindowBackfillIfNeeded(
                            cascadeId: cascadeId,
                            loadedSteps: preloadedSteps,
                            summary: refreshedSummary
                        )
                        return
                    }
                }
                    } else {
                        preloadMeta?.isTakenOver = true
                        didTakeOverStalledPreload = true
                        self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "preloadTimeout")
                        self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "preloadTakeover")
                    }
                }
            }

            var attempts = 0
            var didAutoRetryUnexpectedEmpty = false
            var retryUnexpectedEmptyOnNextAttempt = false
            while !Task.isCancelled && attempts < 10_000 {
                guard let self, !self.isNetworkingSuspended, self.isDeviceNetworkReachable else { break }
                if let firstOpenBudget, firstOpenBudget.isExhausted() {
                    self.kmpEngine?.recordChatOpenStage(cascadeId: cascadeId, stage: "budgetExpired")
                    break
                }
                attempts += 1
                if attempts > 1,
                   self.activeCascadeId == cascadeId,
                   !self.isAutoScrollPinnedToBottom,
                   self.shouldDeferKmpSummaryMergeForScroll {
                    try? await Task.sleep(nanoseconds: 350_000_000)
                    guard !Task.isCancelled, !self.isNetworkingSuspended, self.stepSyncGeneration == generation else { return }
                    continue
                }
                let summaryMeta = self.routingSummary(for: cascadeId)
                let summaryIsCloud = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: summaryMeta)
                if let summaryMeta,
                   !summaryIsCloud,
                   self.hasPairedBackend,
                   !(self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting),
                   !self.isSummaryHostOnline(summaryMeta) {
                    break
                }
                let knownCount = summaryMeta?.stepCount ?? 0
                let originUuid: String? = summaryIsCloud
                    ? summaryMeta?.originInstanceUuid
                    : self.resolveLiveRelayTargetUuid(
                        rawUuid: summaryMeta?.originInstanceUuid,
                        hintHostName: summaryMeta?.originHostName
                    )
                let isEmptyNewSessionNow = self.locallyCreatedEmptyCascadeIds.contains(cascadeId)
                    && !(self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                let existingStepsSnapshot = self.stepsByCascadeId[cascadeId] ?? []
                let confirmedStepsSnapshot = self.confirmedServerSteps(for: cascadeId)
                let isUnexpectedEmptyRetry = retryUnexpectedEmptyOnNextAttempt
                retryUnexpectedEmptyOnNextAttempt = false
                let useForceOnThisAttempt = (forceRefresh && attempts == 1) || isUnexpectedEmptyRetry
                var stillActive = false
                var didFailFetch = false
                do {
                    let remoteSteps: [CascadeStep]
                    let effectiveBypassIdleCache = bypassIdleCache || didTakeOverStalledPreload
                    let allowIncrementalDelta = !useForceOnThisAttempt || showLatestSyncIndicator || effectiveBypassIdleCache
                    if let engine = self.kmpEngine {
                        if allowIncrementalDelta,
                           !summaryIsCloud,
                           !didTakeOverStalledPreload,
                           let deltaMerged = try await self.tryFetchKmpIncrementalBinaryDelta(
                               engine: engine,
                               cascadeId: cascadeId,
                               existingSteps: confirmedStepsSnapshot,
                               knownStepCount: knownCount,
                               instanceUuidOverride: originUuid
                           ) {
                            remoteSteps = deltaMerged
                        } else if (showLatestSyncIndicator || (effectiveBypassIdleCache && !useForceOnThisAttempt)) && attempts == 1 {
                            // Prioritized Dynamic Island / notification / foreground-resume / preload-takeover refreshes
                            // must bypass 0-RTT idle caches and stalled preloads while staying tail-first (`preferTailOnly = true`).
                            remoteSteps = try await engine.refreshLatestSteps(
                                cascadeId: cascadeId,
                                knownStepCount: knownCount,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: originUuid
                            )
                        } else if useForceOnThisAttempt || (effectiveBypassIdleCache && attempts == 1) {
                            remoteSteps = try await engine.forceSyncSteps(
                                cascadeId: cascadeId,
                                knownStepCount: knownCount,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: originUuid
                            )
                        } else {
                            remoteSteps = try await engine.syncSteps(
                                cascadeId: cascadeId,
                                knownStepCount: knownCount,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: originUuid
                            )
                        }
                        if self.stepSyncGeneration == generation {
                            engine.recordChatOpenStage(cascadeId: cascadeId, stage: "bridgeReturn")
                        }
                    } else if let clientRef {
                        remoteSteps = try await clientRef.fetchAllTrajectorySteps(
                            cascadeId: cascadeId,
                            knownStepCount: knownCount,
                            isCloud: summaryIsCloud,
                            instanceUuidOverride: originUuid,
                            existingSteps: (useForceOnThisAttempt && !showLatestSyncIndicator) ? [] : confirmedStepsSnapshot,
                            preferTailOnly: true,
                            forceRefresh: useForceOnThisAttempt && !showLatestSyncIndicator,
                            bypassDirectCloudMissingCache: forceRefresh || showLatestSyncIndicator,
                            onPartialSteps: { [weak self] partial in
                                await MainActor.run {
                                    guard let self, self.stepSyncGeneration == generation else { return }
                                    let partialUpdate = KmpLiveChatUpdate(
                                        cascadeId: cascadeId,
                                        steps: partial,
                                        totalLength: max(knownCount, CascadeStep.coveredStepExtent(in: partial)),
                                        isSnapshotComplete: false
                                    )
                                    if self.shouldDeferKmpSummaryMergeForScroll {
                                        self.enqueueDeferredKmpLiveChatUpdate(
                                            partialUpdate,
                                            generation: self.summaryStreamGeneration
                                        )
                                        if !self.isUiBusyForPreload {
                                            self.scheduleDeferredKmpSummaryFlushIfNeeded()
                                        }
                                        return
                                    }
                                    self.applyKmpLiveChatUpdate(partialUpdate)
                                }
                            },
                            onPartialStatus: { [weak self] runStatus, totalLength in
                                await MainActor.run {
                                    guard let self, self.stepSyncGeneration == generation else { return }
                                    let statusUpdate = KmpLiveChatUpdate(
                                        cascadeId: cascadeId,
                                        steps: [],
                                        totalLength: totalLength ?? max(knownCount, CascadeStep.coveredStepExtent(in: self.stepsByCascadeId[cascadeId] ?? [])),
                                        runStatus: runStatus?.jsonName,
                                        isSnapshotComplete: false
                                    )
                                    if self.shouldDeferKmpSummaryMergeForScroll {
                                        self.enqueueDeferredKmpLiveChatUpdate(
                                            statusUpdate,
                                            generation: self.summaryStreamGeneration
                                        )
                                        if !self.isUiBusyForPreload {
                                            self.scheduleDeferredKmpSummaryFlushIfNeeded()
                                        }
                                        return
                                    }
                                    self.applyKmpLiveChatUpdate(statusUpdate)
                                }
                            }
                        )
                    } else {
                        break
                    }
                    let liveRelaySnapshot: (instances: [RelayInstanceInfo], active: RelayInstanceInfo?)? =
                        (self.kmpEngine == nil && self.activeHost.channel == .cloudRelay && clientRef != nil)
                            ? await clientRef?.currentRelayInstancesSnapshot()
                            : nil
                    guard !Task.isCancelled, !self.isNetworkingSuspended else { return }

                    self.lastBackendActivityAt = Date()

                    if let liveRelaySnapshot, !liveRelaySnapshot.instances.isEmpty {
                        if liveRelaySnapshot.instances != self.availableRelayInstances {
                            self.syncRelayInstancesToHosts(liveRelaySnapshot.instances)
                        }
                        if !summaryIsCloud,
                           let sumIdx = self.summaries.firstIndex(where: {
                               $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                           }),
                           let existingUuid = self.summaries[sumIdx].originInstanceUuid,
                           let matchedPeer = liveRelaySnapshot.instances.first(where: { $0.uuid == existingUuid }) {
                            self.summaries[sumIdx].originHostName = matchedPeer.name
                        }
                    }

                    let belongsToActiveHost = !summaryIsCloud && (
                        originUuid == nil
                            || originUuid?.isEmpty == true
                            || originUuid == self.activeHost.instanceId
                    )
                    if belongsToActiveHost
                        && self.hasPairedBackend
                        && (!remoteSteps.isEmpty || self.rpcClient != nil)
                        && (!self.isLiveBackendConnected || !self.activeHost.isOnline) {
                        self.markBackendReconnected()
                    }
                    let currentCached = self.stepsByCascadeId[cascadeId] ?? []
                    let rawServerOnlyRemote = MessageEchoReconciler.extractConfirmedServerSteps(remoteSteps)
                    let effectiveRemoteSteps: [CascadeStep]
                    let stepsChanged: Bool
                    if rawServerOnlyRemote.isEmpty {
                        effectiveRemoteSteps = []
                        stepsChanged = false
                    } else {
                        let preMergeRev = self.stepContentRevisionByCascadeId[cascadeId] ?? 0
                        let confirmedBase = self.confirmedServerSteps(for: cascadeId)
                        let serverOnlyRemote = self.holdAcknowledgedApprovals(cascadeId: cascadeId, steps: rawServerOnlyRemote)
                        let syncSource: StepMergeSource = (serverOnlyRemote.first?.stepIndex ?? 0) == 0 ? .fullSnapshot : .tailPage
                        let shouldOffloadMerge = !self.isVerificationMode && (serverOnlyRemote.count > 40 || confirmedBase.count > 40 || currentCached.count > 40)
                        let confirmedMerged: [CascadeStep]
                        if shouldOffloadMerge {
                            let offMainMerged = await Task.detached(priority: .userInitiated) {
                                AntigravitySessionStore.mergeConfirmedServerPrefix(
                                    existingConfirmed: confirmedBase,
                                    incoming: serverOnlyRemote,
                                    source: syncSource,
                                    isSnapshotComplete: syncSource == .fullSnapshot
                                )
                            }.value
                            guard !Task.isCancelled, !self.isNetworkingSuspended, self.stepSyncGeneration == generation else { return }
                            if (self.stepContentRevisionByCascadeId[cascadeId] ?? 0) != preMergeRev {
                                let latestConfirmed = self.confirmedServerSteps(for: cascadeId)
                                confirmedMerged = Self.mergeConfirmedServerPrefix(
                                    existingConfirmed: latestConfirmed,
                                    incoming: serverOnlyRemote,
                                    source: syncSource,
                                    isSnapshotComplete: syncSource == .fullSnapshot
                                )
                            } else {
                                confirmedMerged = offMainMerged
                            }
                        } else {
                            confirmedMerged = Self.mergeConfirmedServerPrefix(
                                existingConfirmed: confirmedBase,
                                incoming: serverOnlyRemote,
                                source: syncSource,
                                isSnapshotComplete: syncSource == .fullSnapshot
                            )
                        }
                        self.confirmedServerStepsByCascadeId[cascadeId] = confirmedMerged
                        self.lastWriteSemanticsByCascadeId[cascadeId] = StepWriteSemantics.tailRefresh().wireName
                        let (rawEffectiveRemoteSteps, isFailedSendSettled) = self.mergeSettlingFailedSend(in: cascadeId) {
                            self.mergeRemoteStepsPreservingOptimisticTurn(
                                cascadeId: cascadeId,
                                remoteSteps: confirmedMerged,
                                source: syncSource,
                                isSnapshotComplete: syncSource == .fullSnapshot
                            )
                        }
                        // P0-3: Normalize missing timestamps (`<= 1.0`) consistently with `applyKmpLiveChatUpdate`
                        // so identical final returns have `stepsChanged == false` and avoid redundant re-projection.
                        if !currentCached.isEmpty {
                            let existingTsByIdx = Dictionary(
                                currentCached.map { ($0.stepIndex, $0.createdAt) },
                                uniquingKeysWith: { _, latest in latest }
                            )
                            effectiveRemoteSteps = rawEffectiveRemoteSteps.map { step in
                                if step.createdAt.timeIntervalSince1970 <= 1.0,
                                   let prevTs = existingTsByIdx[step.stepIndex],
                                   prevTs.timeIntervalSince1970 > 1.0 {
                                    var copy = step
                                    copy.createdAt = prevTs
                                    return copy
                                }
                                return step
                            }
                        } else {
                            effectiveRemoteSteps = rawEffectiveRemoteSteps
                        }
                        if shouldOffloadMerge {
                            stepsChanged = await Task.detached(priority: .userInitiated) {
                                currentCached != effectiveRemoteSteps
                            }.value
                            guard !Task.isCancelled, !self.isNetworkingSuspended, self.stepSyncGeneration == generation else { return }
                        } else {
                            stepsChanged = currentCached != effectiveRemoteSteps
                        }
                        if isFailedSendSettled {
                            self.clearResolvedFailedSend(for: cascadeId)
                        } else if self.lastFailedSendByCascadeId[cascadeId]?.isDeliveryOutcomeUnknown == true {
                            self.scheduleAutoReconcileUnconfirmedSendIfNeeded(
                                for: cascadeId,
                                knownStepCount: max(
                                    CascadeStep.coveredStepExtent(in: confirmedMerged),
                                    self.routingSummary(for: cascadeId)?.stepCount ?? 0
                                )
                            )
                        }
                    }
                    if self.stepReadTimeoutCascadeId == cascadeId { self.stepReadTimeoutSince = nil }
                    if (!keepExistingLoadFailureCard || !effectiveRemoteSteps.isEmpty)
                        && self.lastFailedSendByCascadeId[cascadeId] == nil {
                        self.stepLoadErrorText = nil
                    }
                    let withinOptimisticWindow = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                    var stepsToPersist: [CascadeStep]? = nil
                    if !effectiveRemoteSteps.isEmpty {
                        self.locallyCreatedEmptyCascadeIds.remove(cascadeId)
                        if stepsChanged {
                            if !self.isVerificationMode && effectiveRemoteSteps.count > 40 {
                                // Commit `stepsByCascadeId` atomically via revisioned write while keeping
                                // the previous valid projection mounted until off-main projection finishes.
                                self.stepsByCascadeId[cascadeId] = effectiveRemoteSteps
                                self.scheduleOffMainChatProjection(
                                    cascadeId: cascadeId,
                                    steps: effectiveRemoteSteps,
                                    includeEmbedHarvest: true,
                                    applyStepsToStore: false,
                                    expectedContentRevision: self.stepContentRevisionByCascadeId[cascadeId] ?? 0
                                )
                            } else {
                                self.stepsByCascadeId[cascadeId] = effectiveRemoteSteps
                                self.harvestEmbedResources(from: effectiveRemoteSteps)
                            }
                            if (effectiveRemoteSteps.first?.stepIndex ?? 0) == 0
                                || CascadeStep.isHydratedTailSlice(in: effectiveRemoteSteps) {
                                stepsToPersist = effectiveRemoteSteps
                            }
                        }
                        if !self.syncedConfigCascadeIds.contains(cascadeId),
                           let latestCfgStep = effectiveRemoteSteps.last(where: {
                               $0.type == .userInput && ($0.recordedExecutionMode != nil || $0.recordedModelId != nil)
                           }) {
                            self.syncedConfigCascadeIds.insert(cascadeId)
                            if self.activeCascadeId == cascadeId {
                                self.applyRecordedConversationConfig(from: latestCfgStep)
                            }
                        }
                        if let sumIdx = self.summaries.firstIndex(where: {
                            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                        }) {
                            var summaryDidMutate = false
                            let prevStepCount = self.summaries[sumIdx].stepCount
                            let confirmedExtentNow = CascadeStep.coveredStepExtent(in: self.confirmedServerSteps(for: cascadeId))
                            let nextStepCount = max(prevStepCount, confirmedExtentNow)
                            if nextStepCount != prevStepCount {
                                self.summaries[sumIdx].stepCount = nextStepCount
                                self.summaries[sumIdx].currentStepIndex = max(1, nextStepCount)
                                self.summaries[sumIdx].totalSteps = max(self.summaries[sumIdx].totalSteps, nextStepCount)
                                summaryDidMutate = true
                            }
                            let unconfirmedOptimisticIndices = self.unconfirmedOptimisticStepIndices(for: cascadeId)
                            let reconciled = Self.reconcileSummaryStreamingStatus(
                                currentStatus: self.summaries[sumIdx].status,
                                remoteSteps: effectiveRemoteSteps,
                                withinOptimisticSendWindow: withinOptimisticWindow,
                                ignoringOptimisticStepIndices: unconfirmedOptimisticIndices
                            )
                            if self.summaries[sumIdx].needsTitleHydration {
                                if let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: effectiveRemoteSteps) {
                                    self.summaries[sumIdx].title = derivedTitle
                                    self.summaries[sumIdx].hasResolvedTitle = true
                                    self.hydratingCascadeIds.remove(cascadeId)
                                    self.settledEmptyTitleCascadeIds.remove(cascadeId)
                                    summaryDidMutate = true
                                } else if !reconciled.stillActive {
                                    self.hydratingCascadeIds.remove(cascadeId)
                                    self.settledEmptyTitleCascadeIds.insert(cascadeId)
                                }
                            }
                            if let derivedPreview = CascadeSummaryTitleResolver.deriveLastMessagePreview(from: effectiveRemoteSteps),
                               derivedPreview != self.summaries[sumIdx].lastMessagePreview {
                                self.summaries[sumIdx].lastMessagePreview = derivedPreview
                                summaryDidMutate = true
                            }
                            let stepSyncHostId = self.summaries[sumIdx].originInstanceUuid
                                ?? (self.summaries[sumIdx].isCloud ? "cloud" : self.activeHost.instanceId)
                            let minStepIdx = effectiveRemoteSteps.map(\.stepIndex).min() ?? 0
                            let maxStepEnd = CascadeStep.coveredStepExtent(in: effectiveRemoteSteps)
                            let totalKnown = max(self.summaries[sumIdx].stepCount, maxStepEnd)
                            self.approvalSyncCoordinator.onStepPageReceived(
                                hostId: stepSyncHostId,
                                cascadeId: cascadeId,
                                steps: effectiveRemoteSteps,
                                coveredStartIndex: minStepIdx,
                                coveredEndExclusive: maxStepEnd,
                                totalStepCount: totalKnown,
                                isSnapshotComplete: minStepIdx == 0 && maxStepEnd >= totalKnown,
                                generation: self.hostSyncHealthTracker.currentGeneration(hostId: stepSyncHostId),
                                source: .boundedCatchUp
                            )
                            let stillTrackedApproval = self.approvalSyncCoordinator.hasPendingApproval(
                                cascadeId: cascadeId,
                                hostId: stepSyncHostId
                            )
                            let nextSummaryStatus: CortexStepStatus = stillTrackedApproval ? .waiting : reconciled.status
                            if self.summaries[sumIdx].status != nextSummaryStatus {
                                self.summaries[sumIdx].status = nextSummaryStatus
                                summaryDidMutate = true
                            }
                            if nextSummaryStatus == .waiting || nextSummaryStatus == .blocked {
                                self.stepConfirmedWaitingCascadeIds.insert(cascadeId)
                                if let waitingStep = Self.latestWaitingStepInLatestTurn(
                                    in: effectiveRemoteSteps,
                                    ignoringOptimisticStepIndices: unconfirmedOptimisticIndices
                                ),
                                   let title = Self.extractPendingInteractionTitle(from: waitingStep),
                                   self.summaries[sumIdx].pendingInteractionTitle != title {
                                    self.summaries[sumIdx].pendingInteractionTitle = title
                                    summaryDidMutate = true
                                }
                            } else if !stillTrackedApproval {
                                self.stepConfirmedWaitingCascadeIds.remove(cascadeId)
                            }
                            stillActive = reconciled.stillActive
                            if !reconciled.stillActive {
                                self.optimisticActiveUntilByCascadeId.removeValue(forKey: cascadeId)
                            }
                            let nextStatusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                                status: nextSummaryStatus,
                                stepCount: self.summaries[sumIdx].stepCount,
                                isUnread: self.summaries[sumIdx].isUnread
                            )
                            if self.summaries[sumIdx].statusSubtitle != nextStatusSubtitle {
                                self.summaries[sumIdx].statusSubtitle = nextStatusSubtitle
                                summaryDidMutate = true
                            }
                            if !self.isAwaitingUserTurn(for: cascadeId) {
                                self.syncedStepsMarkerByCascadeId[cascadeId] = (
                                    stepCount: self.summaries[sumIdx].stepCount,
                                    updatedAt: self.summaries[sumIdx].updatedAt
                                )
                                self.stepCacheValidatedAtByCascadeId[cascadeId] = Date()
                            }
                            if summaryDidMutate {
                                self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                            }
                        } else {
                            let reconciled = Self.reconcileSummaryStreamingStatus(
                                currentStatus: .done,
                                remoteSteps: effectiveRemoteSteps,
                                withinOptimisticSendWindow: withinOptimisticWindow,
                                ignoringOptimisticStepIndices: self.unconfirmedOptimisticStepIndices(for: cascadeId)
                            )
                            stillActive = reconciled.stillActive
                            let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: effectiveRemoteSteps)
                            let fallbackProj = self.selectedProject
                            let effectiveStepExtent = CascadeStep.coveredStepExtent(in: effectiveRemoteSteps)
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
                                cascadeId: cascadeId,
                                title: derivedTitle ?? CascadeSummaryTitleResolver.placeholderTitle,
                                projectSlug: fallbackProj?.id ?? AntigravityCloudDetector.noProjectDisplayName,
                                workspaceUri: fallbackProj?.workspaceUri ?? self.selectedWorkspaceUri,
                                branchName: synthBranch,
                                status: reconciled.status,
                                stepCount: effectiveStepExtent,
                                currentStepIndex: max(1, effectiveStepExtent),
                                totalSteps: max(1, effectiveStepExtent),
                                updatedAt: effectiveRemoteSteps.last(where: { $0.createdAt.timeIntervalSince1970 > 1.0 })?.createdAt ?? Date(timeIntervalSince1970: 0),
                                statusSubtitle: AntigravityRPCClient.buildLiveStatusSubtitle(
                                    status: reconciled.status,
                                    stepCount: effectiveStepExtent,
                                    isUnread: false
                                ),
                                isCloud: summaryIsCloud,
                                cloudProjectId: summaryIsCloud ? fallbackProj?.cloudProjectId : nil,
                                originInstanceUuid: summaryIsCloud ? nil : self.activeHost.instanceId,
                                originHostName: summaryIsCloud ? "Antigravity" : self.activeHost.hostname,
                                hasResolvedTitle: derivedTitle != nil
                            )
                            self.summaries.insert(synth, at: 0)
                            self.scheduleDebouncedHostProjectionPersist(for: synth)
                        }
                    } else {
                        let expectsExistingHistory = knownCount > 0 || (summaryMeta?.needsTitleHydration == false)
                        if !didAutoRetryUnexpectedEmpty
                            && !isEmptyNewSessionNow
                            && !self.isVerificationMode
                            && (self.stepsByCascadeId[cascadeId] ?? []).isEmpty
                            && expectsExistingHistory
                            && self.isDeviceNetworkReachable {
                            // A real titled conversation unexpectedly returned 0 steps on initial open
                            // (e.g. dormant Desktop trajectory hydrating or VPN socket hiccup):
                            // settle briefly and perform one clean force-refresh retry before showing empty UI.
                            didAutoRetryUnexpectedEmpty = true
                            retryUnexpectedEmptyOnNextAttempt = true
                            try? await Task.sleep(nanoseconds: 350_000_000)
                            guard !Task.isCancelled, !self.isNetworkingSuspended else { return }
                            continue
                        }
                        stillActive = withinOptimisticWindow
                            || summaryMeta?.status == .inProgress
                            || summaryMeta?.status == .pending
                        if !stillActive && !isEmptyNewSessionNow && summaryMeta?.needsTitleHydration == true {
                            self.hydratingCascadeIds.remove(cascadeId)
                            self.settledEmptyTitleCascadeIds.insert(cascadeId)
                        }
                        if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty
                            && knownCount > 0
                            && !isEmptyNewSessionNow
                            && !stillActive
                            && !(keepExistingLoadFailureCard && self.stepLoadErrorText != nil) {
                            self.stepLoadErrorText = PocketIonAppNotes.stepsNotLoaded
                            self.stepLoadFailure = SheetListFailure(kind: .other, detail: "0 of \(knownCount) steps")
                        }
                    }
                    let stillConnectingToBackend = !self.isLiveBackendConnected
                        && (self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting)
                    if self.stepSyncGeneration == generation
                        && self.activeCascadeId == cascadeId
                        && (!effectiveRemoteSteps.isEmpty || !stillConnectingToBackend) {
                        let storedNow = self.stepsByCascadeId[cascadeId] ?? []
                        let hasRenderableNow = storedNow.contains(where: \.hasRenderableChatContent)
                        let waitingForFirstVisibleStep = !hasRenderableNow && stillActive
                        self.isLoadingSteps = (keepExistingLoadFailureCard && storedNow.isEmpty) ? false : waitingForFirstVisibleStep
                        self.isSyncingLatestSteps = false
                    }
                    if summaryIsCloud && self.activeHost.channel == .cloudRelay && self.isDeviceNetworkReachable {
                        self.isCloudOnline = true
                        self.isCloudReauthRequired = false
                        self.hostSyncHealthTracker.recordHeartbeatProbeSuccess(hostId: "cloud")
                        self.syncHealthRevision &+= 1
                    }
                    if belongsToActiveHost {
                        self.connectionLifecyclePhase = stillActive ? .onlineStreaming : .onlineIdle
                    }
                    if !stillActive && cascadeId == self.activeCascadeId {
                        self.recordChatOpenStage("remoteConfirmedCaughtUp", for: cascadeId)
                        self.flushNextQueuedMessageIfIdle()
                    }
                    if self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                        let storedForBackfill = self.stepsByCascadeId[cascadeId] ?? []
                        if let oldestNow = storedForBackfill.first?.stepIndex {
                            self.clearStaleEarlierHistoryFailureIfAdvanced(
                                for: cascadeId,
                                currentOldestStepIndex: oldestNow
                            )
                        }
                        if StepWindowMetrics.needsProcessOnlyInitialBackfill(storedForBackfill) {
                            self.scheduleInitialWindowBackfillIfNeeded(
                                cascadeId: cascadeId,
                                loadedSteps: storedForBackfill,
                                summary: self.routingSummary(for: cascadeId)
                            )
                        }
                    }
                    if let stepsToPersist {
                        self.markStepsPersistedToDisk(stepsToPersist, for: cascadeId)
                        self.enqueueSerializedStepsPersist(
                            stepsToPersist,
                            for: cascadeId,
                            contentRevision: self.stepContentRevisionByCascadeId[cascadeId]
                        )
                    }
                } catch {
                    didFailFetch = true
                    if !Task.isCancelled {
                        if case let AntigravityRPCError.unauthorized(reason) = error,
                           self.activeHost.channel == .cloudRelay {
                            self.isCloudReauthRequired = true
                            self.shouldClearCookiesOnNextCloudReauth = false
                            self.markBackendOffline(error: error)
                            self.connectionStatusText = "Google Sign-In Expired"
                            self.connectionErrorText = "Google session unauthorized: please sign in again. (\(reason))"
                            if !self.isVerificationMode && self.hasPairedBackend && !self.isAnyCloudSignInSheetPresented {
                                self.isPresentingCloudReauthSheet = true
                            }
                        } else if !summaryIsCloud && Self.isLocalHostOfflineSyncError(error) {
                            let targetUuid = originUuid ?? self.activeHost.instanceId
                            var hostStillKnownLive = false
                            if self.activeHost.channel == .cloudRelay && !targetUuid.isEmpty {
                                if let engine = self.kmpEngine {
                                    hostStillKnownLive = await engine.isRelayInstanceKnownLive(targetUuid)
                                } else if let client = self.rpcClient {
                                    hostStillKnownLive = await client.isRelayInstanceKnownLive(targetUuid)
                                }
                            }
                            if !hostStillKnownLive {
                                self.markLocalHostOffline(
                                    instanceUuid: targetUuid,
                                    hostname: summaryMeta?.originHostName,
                                    error: error
                                )
                            }
                        } else if Self.isBackendOfflineError(error)
                            && self.activeHost.channel != .cloudRelay
                            && !OperationDeadlineBudget.isTimeoutLikeError(error) {
                            // P0-2 invariant: timeout/deadline expiry must NEVER directly flip a host offline.
                            self.markBackendOffline(error: error)
                        }
                        if self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                            self.isLoadingSteps = false
                            self.isSyncingLatestSteps = false
                            let currentSteps = self.stepsByCascadeId[cascadeId] ?? []
                            let hasServerSteps = currentSteps.contains(where: { $0.type != .userInput })
                            let isLocalHostOfflineError = !summaryIsCloud && Self.isLocalHostOfflineSyncError(error)
                            let summaryExpectsUpdates = summaryMeta?.status == .inProgress
                                || summaryMeta?.status == .pending
                                || summaryMeta?.status == .waiting
                                || summaryMeta?.status == .blocked
                                || knownCount > CascadeStep.coveredStepExtent(in: currentSteps)
                            let stepsExpectUpdates = CascadeStep.hasUnansweredLatestUserTurn(in: currentSteps)
                                || CascadeStep.hasActiveTrailingStep(in: currentSteps)
                                || !CascadeStep.activeMainWaitingSteps(
                                    in: currentSteps,
                                    ignoringStepIndices: self.unconfirmedOptimisticStepIndices(for: cascadeId)
                                ).isEmpty
                            let isTransientTimeout: Bool = {
                                if let urlErr = error as? URLError, urlErr.code == .timedOut {
                                    return true
                                }
                                if case let AntigravityRPCError.httpError(code, _) = error,
                                   code == 408 || code == 504 {
                                    return true
                                }
                                let lower = error.localizedDescription.lowercased()
                                return lower.contains("timed out") || lower.contains("timeout")
                            }()
                            let suppressPassiveTimeout = hasServerSteps && isTransientTimeout
                            if suppressPassiveTimeout {
                                if self.stepReadTimeoutSince == nil || self.stepReadTimeoutCascadeId != cascadeId {
                                    self.stepReadTimeoutCascadeId = cascadeId
                                    self.stepReadTimeoutSince = Date()
                                }
                            } else if self.stepReadTimeoutCascadeId == cascadeId {
                                self.stepReadTimeoutSince = nil
                            }
                            let shouldSurfaceLoadError = !suppressPassiveTimeout && (
                                forceRefresh
                                    || showLatestSyncIndicator
                                    || !hasServerSteps
                                    || summaryExpectsUpdates
                                    || stepsExpectUpdates
                            )
                            if self.lastFailedSendByCascadeId[cascadeId] == nil
                                && shouldSurfaceLoadError
                                && !(hasServerSteps && isLocalHostOfflineError)
                                && !isEmptyNewSessionNow
                                && !(keepExistingLoadFailureCard && self.stepLoadErrorText != nil) {
                                self.stepLoadErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                                self.stepLoadFailure = SheetListFailure.from(error, channel: self.activeHost.channel)
                            }
                        }
                    }
                    if didFailFetch && summaryIsCloud && self.activeHost.channel == .cloudRelay {
                        if !Task.isCancelled,
                           !self.isNetworkingSuspended,
                           self.isDeviceNetworkReachable,
                           !self.isCloudReauthRequired,
                           let engine = self.kmpEngine,
                           engine.supportsNativeLiveChatStream {
                            let isViewingNow = (self.activeRoute == .cascadeChat(cascadeId) && self.activeCascadeId == cascadeId)
                            let withinOptimisticNow = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                            if isViewingNow || withinOptimisticNow || self.activeStepSyncPollsUntilIdle {
                                engine.startLiveChatStream(
                                    cascadeId: cascadeId,
                                    isCloud: summaryIsCloud,
                                    instanceUuidOverride: originUuid
                                )
                            }
                        }
                        break
                    }
                    if !self.activeStepSyncPollsUntilIdle { break }
                }

                guard !Task.isCancelled, !self.isNetworkingSuspended, self.isDeviceNetworkReachable else { break }
                if self.pendingStreamResyncCascadeId == cascadeId {
                    self.pendingStreamResyncCascadeId = nil
                    let latestSummary = self.summaries.first(where: { $0.cascadeId == cascadeId })
                    let loadedCount = self.stepsByCascadeId[cascadeId]?.count ?? 0
                    let summaryNeedsFollowUp = (latestSummary?.stepCount ?? 0) > loadedCount
                        || latestSummary?.status == .inProgress
                        || latestSummary?.status == .pending
                        || latestSummary?.status == .waiting
                        || latestSummary?.status == .blocked
                    if summaryNeedsFollowUp {
                        continue
                    }
                }
                if !self.activeStepSyncPollsUntilIdle {
                    break
                }
                let isViewingThisChat = (self.activeRoute == .cascadeChat(cascadeId) && self.activeCascadeId == cascadeId)
                let isTargetHostOffline: Bool = {
                    if summaryIsCloud {
                        if self.activeHost.channel == .cloudRelay {
                            return !self.isDeviceNetworkReachable
                        }
                        return !self.isLiveBackendConnected || !self.activeHost.isOnline
                    }
                    if let originUuid, !originUuid.isEmpty {
                        return !self.isLocalHostOnline(instanceId: originUuid, hostname: summaryMeta?.originHostName)
                    }
                    return !self.isLiveBackendConnected || !self.activeHost.isOnline
                }()

                if isTargetHostOffline {
                    // Central exponential-backoff reconnect scheduler owns host recovery; do not spin here
                    break
                }

                // When running on the real KMP engine, hand off continuous real-time updates to
                // `StreamAgentStateUpdates` (with built-in legacy delta fallback) instead of running a duplicate Swift polling loop.
                if let engine = self.kmpEngine, engine.supportsNativeLiveChatStream {
                    if (isViewingThisChat || stillActive),
                       !self.shouldDeferIdleLargeRelayLiveStream(
                           cascadeId: cascadeId,
                           summary: summaryMeta,
                           isCloud: summaryIsCloud
                       ) {
                        engine.startLiveChatStream(
                            cascadeId: cascadeId,
                            isCloud: summaryIsCloud,
                            instanceUuidOverride: originUuid
                        )
                    }
                    break
                }

                // `Swift-URLSession` parity (local Xcode builds without prebuilt XCFramework):
                // stream active Cloud turns directly over 1-hop `JetskiRemoteAgentProxyService/StreamAgentStateUpdates`
                // before falling back to lightweight Tail-First `GetConversation` polling.
                if summaryIsCloud,
                   stillActive,
                   isViewingThisChat,
                   self.activeHost.channel == .cloudRelay,
                   let clientRef = self.rpcClient {
                    let seedSteps = self.confirmedServerSteps(for: cascadeId)
                    let streamedDirect: Bool
                    do {
                        streamedDirect = try await clientRef.subscribeAgentStateStreamDirectCloud(
                            cascadeId: cascadeId,
                            initialSteps: seedSteps
                        ) { [weak self] update in
                            await MainActor.run {
                                self?.applyKmpLiveChatUpdate(update)
                            }
                        }
                    } catch {
                        if Task.isCancelled { break }
                        streamedDirect = false
                    }
                    if streamedDirect {
                        try? await Task.sleep(nanoseconds: 350_000_000)
                        continue
                    }
                }

                if stillActive {
                    let interval = ConnectionPowerPolicy.activeStreamingStepPollInterval(
                        channel: self.activeHost.channel,
                        isLowPowerMode: self.isLowPowerModeEnabled
                    )
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = true
                        if self.inFlightStepSyncCascadeId == cascadeId {
                            self.inFlightStepSyncCascadeId = nil
                        }
                    }
                    try? await Task.sleep(nanoseconds: UInt64(interval * 1_000_000_000))
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = false
                        self.inFlightStepSyncCascadeId = cascadeId
                    }
                } else {
                    let streamCoversTarget: Bool = {
                        if summaryIsCloud {
                            return self.cloudSummaryStreamTask != nil && self.hasReceivedCloudStreamEvent
                        }
                        if self.activeHost.channel == .cloudRelay, let originUuid, !originUuid.isEmpty {
                            return self.localSummaryStreamTasks[originUuid] != nil && self.hasReceivedLocalStreamEvent
                        }
                        return self.isSummaryStreamHealthy
                    }()
                    guard isViewingThisChat,
                          let fallbackInterval = ConnectionPowerPolicy.idleChatFallbackStepPollInterval(
                              isStreamHealthy: streamCoversTarget,
                              isLowPowerMode: self.isLowPowerModeEnabled
                          ) else {
                        // Idle chat with healthy push stream -> stop polling completely (0 idle RPCs)
                        break
                    }
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = true
                        if self.inFlightStepSyncCascadeId == cascadeId {
                            self.inFlightStepSyncCascadeId = nil
                        }
                    }
                    try? await Task.sleep(nanoseconds: UInt64(fallbackInterval * 1_000_000_000))
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = false
                        self.inFlightStepSyncCascadeId = cascadeId
                    }
                }
            }
        }
    }

    /// Identifies RPC errors indicating the target local Desktop host is offline or unregistered
    /// (e.g. Cloud Relay HTTP 503 `Selected Antigravity Desktop host is offline` or `INSTANCE_NOT_REGISTERED`).
    internal static func isLocalHostOfflineSyncError(_ error: Error) -> Bool {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if case let AntigravityRPCError.httpError(code, body) = error, code == 503 {
            let lower = body.lowercased()
            return lower.contains("desktop host is offline")
                || lower.contains("host is offline")
                || lower.contains("no reachable")
                || lower.contains("is currently offline")
                || lower.contains("no active backend")
        }
        return false
    }

    /// Awaits an in-flight preload task up to `timeoutMs` without blocking on an uncancellable child
    /// task and without cancelling the underlying preload task if other consumers still depend on it.
    internal static func awaitPreloadTaskWithBoundedTimeout(
        _ task: Task<[CascadeStep], Never>,
        timeoutMs: Int64
    ) async -> [CascadeStep]? {
        let clampedNs = UInt64(max(1, timeoutMs)) * 1_000_000
        return await withCheckedContinuation { continuation in
            final class OnceGate: @unchecked Sendable {
                private let lock = NSLock()
                private var finished = false
                func tryClaim() -> Bool {
                    lock.lock()
                    defer { lock.unlock() }
                    if finished { return false }
                    finished = true
                    return true
                }
            }
            let gate = OnceGate()
            let valueWaiter = Task {
                let result = await task.value
                if gate.tryClaim() {
                    continuation.resume(returning: result)
                }
            }
            _ = Task {
                try? await Task.sleep(nanoseconds: clampedNs)
                if gate.tryClaim() {
                    valueWaiter.cancel()
                    continuation.resume(returning: nil)
                }
            }
        }
    }

    /// Cancels in-flight background preload tasks for other conversations so foreground chat opens
    /// immediately get full Relay/LAN bandwidth and Desktop server capacity.
    internal func preemptNonTargetPreloads(
        keeping cascadeId: String?,
        targetCascadeId: String? = nil
    ) {
        let keysToCancel = inFlightPreloadTasksByCascadeId.keys.filter { $0 != cascadeId }
        for cid in keysToCancel {
            inFlightPreloadMetaByCascadeId.removeValue(forKey: cid)?.isTakenOver = true
            inFlightPreloadTasksByCascadeId.removeValue(forKey: cid)?.cancel()
            preloadAttemptedAtByCascadeId.removeValue(forKey: cid)
            if cid != targetCascadeId {
                conversationPreloadQueue.removeAll { $0 == cid }
                conversationPreloadQueue.insert(cid, at: 0)
            }
        }
    }

    // MARK: - Unified Earlier-History Paging, Range Cache & Remote Relay

    public func currentPagingScopeKey(for cascadeId: String) -> ChatPagingScopeKey {
        let summary = routingSummary(for: cascadeId)
        let hostId = resolveLiveRelayTargetUuid(
            rawUuid: summary?.originInstanceUuid,
            hintHostName: summary?.originHostName
        ) ?? activeHost.instanceId
        return ChatPagingScopeKey(
            accountKey: activeHost.endpointURL.host ?? activeHost.instanceId,
            channel: activeHost.channel.rawValue,
            hostId: hostId,
            cascadeId: cascadeId,
            connectionGeneration: Int64(hostSwitchGeneration),
            dataVersion: historyDataVersionByCascadeId[cascadeId] ?? 0
        )
    }

    public func currentPagingEnvironmentState(
        for cascadeId: String,
        isPullRefreshing: Bool = false,
        isAwaitingHistoricalPrefix: Bool = false
    ) -> ChatPagingEnvironmentState {
        let summary = routingSummary(for: cascadeId)
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)
        let budget = currentNetworkBudget(targetId: summary?.originInstanceUuid)
        let recommendedSteps = recommendedHistoryPageSize(targetId: summary?.originInstanceUuid, cascadeId: cascadeId)
        let cleanSummaryTarget = summary?.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedTarget = (cleanSummaryTarget?.isEmpty == false) ? cleanSummaryTarget : activeLocalOriginInstanceUuid
        let circuitOpen = isHistoryCircuitBreakerOpenForTesting
            ?? (kmpEngine?.hostCircuitStateLabel(hostId: resolvedTarget) == "circuit-open"
                || adaptiveNetworkTracker.isTargetTemporarilyUnreachable(targetId: resolvedTarget))
        return ChatPagingEnvironmentState(
            networkTier: budget.tier,
            adjacentPagePrefetchDepth: budget.adjacentPagePrefetchDepth,
            recommendedRemotePageSteps: recommendedSteps,
            isNetworkReachable: canAskForEarlierMessages(of: cascadeId),
            isLowPowerMode: isLowPowerModeEnabled,
            isThermalThrottled: isThermalThrottled,
            isMemoryUnderPressure: isMemoryUnderPressure,
            isCircuitBreakerOpen: circuitOpen,
            enableSpeculativePreload: ConnectionPowerPolicy.enableSpeculativePreload,
            isCascadeStreaming: isCascadeStreaming && (activeCascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(activeCascadeId, cascadeId)),
            isCloudSession: isCloud,
            isVerificationMode: isVerificationMode,
            isAppInForeground: isAppInForegroundForPaging,
            isInitialStepsLoading: isLoadingSteps && (stepsByCascadeId[cascadeId]?.isEmpty ?? true),
            isAwaitingHistoricalPrefix: isAwaitingHistoricalPrefix,
            isPullRefreshing: isPullRefreshing
        )
    }

    internal struct CoveredStepIntervalsCacheEntry {
        struct LoadedSignature: Equatable {
            let count: Int
            let firstStepIndex: Int
            let lastStepIndex: Int
            let midStepIndex: Int
            let quarterStepIndex: Int
            let threeQuarterStepIndex: Int
        }
        struct PrefetchSignature: Equatable {
            let count: Int
            let firstKey: Int
            let lastKey: Int
        }
        let loadedSignature: LoadedSignature
        let prefetchedSignature: PrefetchSignature
        let loadedIntervals: [CascadeStep.StepInterval]
        let combinedIntervals: [CascadeStep.StepInterval]
        let interiorGaps: [StepInterval]
    }

    private func computeCoveredStepIntervalsCacheEntry(
        for cascadeId: String,
        loaded: [CascadeStep],
        prefetchedMap: [Int: CascadeStep]
    ) -> CoveredStepIntervalsCacheEntry {
        let count = loaded.count
        let loadedSig = CoveredStepIntervalsCacheEntry.LoadedSignature(
            count: count,
            firstStepIndex: count > 0 ? loaded[0].stepIndex : -1,
            lastStepIndex: count > 0 ? loaded[count - 1].stepIndex : -1,
            midStepIndex: count > 0 ? loaded[count / 2].stepIndex : -1,
            quarterStepIndex: count > 0 ? loaded[count / 4].stepIndex : -1,
            threeQuarterStepIndex: count > 0 ? loaded[(count * 3) / 4].stepIndex : -1
        )
        let prefetchedCount = prefetchedMap.count
        let prefetchedSig = CoveredStepIntervalsCacheEntry.PrefetchSignature(
            count: prefetchedCount,
            firstKey: prefetchedMap.keys.first ?? -1,
            lastKey: prefetchedCount > 0 ? (prefetchedMap.keys.reduce(0, ^)) : 0
        )
        if let cached = coveredStepIntervalsCacheByCascadeId[cascadeId],
           cached.loadedSignature == loadedSig && cached.prefetchedSignature == prefetchedSig {
            return cached
        }
        let loadedIntervals = CascadeStep.coveredStepIntervals(in: loaded)
        let combinedIntervals: [CascadeStep.StepInterval]
        if prefetchedCount == 0 {
            combinedIntervals = loadedIntervals
        } else {
            combinedIntervals = CascadeStep.coveredStepIntervals(in: loaded + Array(prefetchedMap.values))
        }
        let interiorGaps = StepHistoryMergePolicy.computeMissingGaps(coveredIntervals: loadedIntervals)
            .map { StepInterval(startInclusive: $0.startIndex, endExclusive: $0.endIndexExclusive) }
        let entry = CoveredStepIntervalsCacheEntry(
            loadedSignature: loadedSig,
            prefetchedSignature: prefetchedSig,
            loadedIntervals: loadedIntervals,
            combinedIntervals: combinedIntervals,
            interiorGaps: interiorGaps
        )
        if coveredStepIntervalsCacheByCascadeId.count >= 24 {
            coveredStepIntervalsCacheByCascadeId.removeAll(keepingCapacity: true)
        }
        coveredStepIntervalsCacheByCascadeId[cascadeId] = entry
        return entry
    }

    /// Returns all covered step intervals combining active visible steps and speculatively prefetched cache steps.
    public func cachedCoveredStepIntervals(for cascadeId: String) -> [CascadeStep.StepInterval] {
        let loaded = stepsByCascadeId[cascadeId] ?? []
        let prefetchedMap = prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
        return computeCoveredStepIntervalsCacheEntry(
            for: cascadeId,
            loaded: loaded,
            prefetchedMap: prefetchedMap
        ).combinedIntervals
    }

    /// Returns the oldest server step index contiguously covered in local cache immediately preceding
    /// `beforeStepIndex`, strictly stopping at the first cache hole.
    public func cachedContiguousFloorBefore(cascadeId: String, beforeStepIndex: Int) -> Int {
        let clampedBefore = max(0, beforeStepIndex)
        guard clampedBefore > 0 else { return 0 }
        let intervals = cachedCoveredStepIntervals(for: cascadeId)
        var floor = clampedBefore
        // Walk intervals from highest to lowest to find contiguous coverage reaching `floor`.
        for interval in intervals.reversed() {
            if interval.startIndex <= floor && interval.endIndexExclusive >= floor {
                floor = interval.startIndex
            } else if interval.endIndexExclusive < floor {
                break
            }
        }
        return floor
    }

    /// Returns the number of contiguous prefetched cached steps buffered immediately above
    /// `stepsByCascadeId[cascadeId].first?.stepIndex` (0 when no contiguous prefix is cached).
    public func bufferedCachedStepsAboveLoaded(for cascadeId: String) -> Int {
        guard let oldestLoaded = stepsByCascadeId[cascadeId]?.first?.stepIndex, oldestLoaded > 0 else {
            return 0
        }
        let contiguousFloor = cachedContiguousFloorBefore(cascadeId: cascadeId, beforeStepIndex: oldestLoaded)
        return max(0, oldestLoaded - contiguousFloor)
    }

    /// Builds unified `StepWindowMetrics` for `cascadeId` including interior `missingGaps`
    /// and strict beginning-of-history confirmation (`knownTotalStepCount > 0` required unless explicitly confirmed).
    public func evaluateStepWindowMetrics(
        for cascadeId: String,
        hasUnloadedServerHistoryPrefix: Bool
    ) -> StepWindowMetrics {
        let existingSteps = stepsByCascadeId[cascadeId] ?? []
        let prefetchedMap = prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
        let cachedEntry = computeCoveredStepIntervalsCacheEntry(
            for: cascadeId,
            loaded: existingSteps,
            prefetchedMap: prefetchedMap
        )
        let oldestLoaded = existingSteps.first?.stepIndex ?? 0
        let contiguousFloor: Int = {
            let clampedBefore = max(0, oldestLoaded)
            guard clampedBefore > 0 else { return 0 }
            var floor = clampedBefore
            for interval in cachedEntry.combinedIntervals.reversed() {
                if interval.startIndex <= floor && interval.endIndexExclusive >= floor {
                    floor = interval.startIndex
                } else if interval.endIndexExclusive < floor {
                    break
                }
            }
            return floor
        }()
        let summary: CascadeSummary?
        if cascadeId == activeCascadeId, let active = activeSummary {
            summary = active
        } else {
            summary = summaries.first(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            })
        }
        let knownTotal = max(0, summary?.stepCount ?? 0)
        let interiorGaps = cachedEntry.interiorGaps
        let loadedNotEmpty = !existingSteps.isEmpty
        let confirmedBeginning = loadedNotEmpty
            && oldestLoaded == 0
            && !hasUnloadedServerHistoryPrefix
            && interiorGaps.isEmpty
            && knownTotal > 0
        return StepWindowMetrics(
            oldestLoadedStepIndex: oldestLoaded,
            oldestContiguousCachedStepIndex: contiguousFloor,
            knownTotalStepCount: knownTotal,
            hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
            hasConfirmedBeginningOfHistory: confirmedBeginning,
            missingGaps: interiorGaps,
            loadedStepsNotEmpty: loadedNotEmpty
        )
    }

    /// Promotes an in-flight silent prefetch for `cascadeId` into active user-waiting demand
    /// without issuing a duplicate RPC, immediately surfacing `.loadingRemote` and marking it
    /// to reveal cleanly into the timeline on completion.
    @discardableResult
    public func promoteInFlightHistoryPrefetch(
        cascadeId: String,
        beforeStepIndex: Int? = nil,
        revealOnCompletion: Bool = true
    ) -> HistoryPrefetchPromotionResult {
        guard !cascadeId.isEmpty else {
            return HistoryPrefetchPromotionResult(promoted: false, cascadeId: cascadeId)
        }
        let scope = currentPagingScopeKey(for: cascadeId)
        if let box = activeSpeculativeHistoryPrefetchBox,
           box.cascadeId == cascadeId,
           let activeTask = speculativeHistoryPrefetchTask {
            let compatible: Bool = {
                guard let beforeStepIndex else { return true }
                return box.requestedInterval.endExclusive == beforeStepIndex
                    || (beforeStepIndex > box.requestedInterval.startInclusive && beforeStepIndex <= box.requestedInterval.endExclusive)
            }()
            if compatible {
                box.promotedToReveal = box.promotedToReveal || revealOnCompletion
                let result = historyPagingEngine.promoteInFlightPrefetchToUserWaiting(
                    scope: scope,
                    beforeStepIndex: beforeStepIndex,
                    revealOnCompletion: revealOnCompletion
                )
                loadingEarlierHistoryCascadeId = cascadeId
                earlierHistoryPageTask = activeTask
                earlierHistoryLoadFailureByCascadeId.removeValue(forKey: cascadeId)
                let promotedState = result.topState.phase == .loadingRemote
                    ? result.topState
                    : HistoryPaginationTopState(
                        phase: .loadingRemote,
                        isAtTopBoundary: true,
                        isSilentPrefetchInFlight: false,
                        isRemoteLoadInFlight: true,
                        wasPromotedFromSilentPrefetch: true,
                        activeRequestRange: box.requestedInterval
                    )
                setHistoryPaginationTopState(promotedState, for: cascadeId)
                return HistoryPrefetchPromotionResult(
                    promoted: true,
                    cascadeId: cascadeId,
                    activeRange: box.requestedInterval,
                    topState: promotedState
                )
            }
        }
        let fallback = historyPagingEngine.promoteInFlightPrefetchToUserWaiting(
            scope: scope,
            beforeStepIndex: beforeStepIndex,
            revealOnCompletion: revealOnCompletion
        )
        if fallback.promoted || fallback.topState.phase == .loadingRemote {
            setHistoryPaginationTopState(fallback.topState, for: cascadeId)
        }
        return fallback
    }

    /// Marks the start of a local history expansion; stays silent (`<= 150ms`) and only transitions
    /// to `.loadingLocalDelayed` if still pending after `150ms` while the user is at the top boundary.
    @discardableResult
    public func beginLocalHistoryExpand(
        cascadeId: String,
        isAtTopBoundary: Bool,
        nowMonotonicMs: Int64? = nil,
        scheduleDelayTimer: Bool = true
    ) -> HistoryPaginationTopState {
        guard !cascadeId.isEmpty else { return .idle }
        localExpandDelayTaskByCascadeId.removeValue(forKey: cascadeId)?.cancel()
        let scope = currentPagingScopeKey(for: cascadeId)
        let state = historyPagingEngine.beginLocalHistoryExpand(
            scope: scope,
            isAtTopBoundary: isAtTopBoundary,
            nowMonotonicMs: nowMonotonicMs
        )
        setHistoryPaginationTopState(state, for: cascadeId)
        if scheduleDelayTimer && isAtTopBoundary {
            let delayNs = ChatHistoryPagingConstants.localExpandLoadingDelayNanoseconds + 2_000_000
            localExpandDelayTaskByCascadeId[cascadeId] = Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: delayNs)
                guard !Task.isCancelled, let self else { return }
                _ = self.pollLocalHistoryExpandDelay(cascadeId: cascadeId, isAtTopBoundary: true)
            }
        }
        return state
    }

    /// Polls the monotonic 150ms local-expand delay threshold (controllable clock friendly).
    @discardableResult
    public func pollLocalHistoryExpandDelay(
        cascadeId: String,
        isAtTopBoundary: Bool = true,
        nowMonotonicMs: Int64? = nil
    ) -> HistoryPaginationTopState {
        guard !cascadeId.isEmpty else { return .idle }
        let scope = currentPagingScopeKey(for: cascadeId)
        let state = historyPagingEngine.pollLocalHistoryExpandDelay(
            scope: scope,
            isAtTopBoundary: isAtTopBoundary,
            nowMonotonicMs: nowMonotonicMs
        )
        setHistoryPaginationTopState(state, for: cascadeId)
        return state
    }

    /// Completes a local history expansion, cancelling any pending 150ms timer and clearing `.loadingLocalDelayed`.
    @discardableResult
    public func completeLocalHistoryExpand(
        cascadeId: String,
        nowMonotonicMs: Int64? = nil
    ) -> HistoryPaginationTopState {
        guard !cascadeId.isEmpty else { return .idle }
        localExpandDelayTaskByCascadeId.removeValue(forKey: cascadeId)?.cancel()
        let scope = currentPagingScopeKey(for: cascadeId)
        let state = historyPagingEngine.completeLocalHistoryExpand(
            scope: scope,
            nowMonotonicMs: nowMonotonicMs
        )
        setHistoryPaginationTopState(state, for: cascadeId)
        return state
    }

    /// Bumps the per-cascade data version and clears stale prefetched range cache (e.g. on revert/rollback).
    public func invalidateHistoryPagingDataVersion(for cascadeId: String, reason: String) {
        guard !cascadeId.isEmpty else { return }
        historyDataVersionByCascadeId[cascadeId] = (historyDataVersionByCascadeId[cascadeId] ?? 0) &+ 1
        stepContentRevisionByCascadeId[cascadeId] = (stepContentRevisionByCascadeId[cascadeId] ?? 0) &+ 1
        prefetchedHistoryStepsByCascadeId.removeValue(forKey: cascadeId)
        earlierHistoryLoadFailureByCascadeId.removeValue(forKey: cascadeId)
        displayItemsCacheByCascadeId.removeValue(forKey: cascadeId)
        lastProjectionIdentityByCascadeId.removeValue(forKey: cascadeId)
        verifiedTailDedupKeysByCascadeId.removeValue(forKey: cascadeId)
        localExpandDelayTaskByCascadeId.removeValue(forKey: cascadeId)?.cancel()
        cancelSpeculativeHistoryPrefetch(cascadeId: cascadeId, reason: reason)
        let scope = currentPagingScopeKey(for: cascadeId)
        historyPagingEngine.resetConversationState(scope: scope)
        setHistoryPaginationTopState(.idle, for: cascadeId)
        let coordinator = historyReadCoordinator
        Task {
            await coordinator.invalidateResource(
                targetHostId: scope.hostId,
                resourceId: cascadeId,
                reason: .revert
            )
        }
    }

    public func clearHistoryPagingFailureBoundary(for cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        earlierHistoryLoadFailureByCascadeId.removeValue(forKey: cascadeId)
        let scope = currentPagingScopeKey(for: cascadeId)
        historyPagingEngine.clearFailureBoundary(scope: scope)
        setHistoryPaginationTopState(historyPagingEngine.topStateFor(scope: scope), for: cascadeId)
    }

    /// Clears a previously recorded earlier-history failure once the loaded timeline floor moves
    /// strictly earlier than the failed boundary (for example, when a reconnected live stream
    /// delivers a wider tail window), and unlocks one bounded process-only backfill attempt at
    /// the strictly smaller boundary.
    @discardableResult
    public func clearStaleEarlierHistoryFailureIfAdvanced(
        for cascadeId: String,
        currentOldestStepIndex: Int
    ) -> Bool {
        guard !cascadeId.isEmpty else { return false }
        let failedBeforeFromMap = earlierHistoryLoadFailureByCascadeId[cascadeId]?.beforeStepIndex
        let storedTop = historyPaginationTopState(for: cascadeId)
        let failedBeforeFromTop: Int? = (storedTop.phase == .retryableError) ? storedTop.failedBeforeStepIndex : nil
        let failedBefore = failedBeforeFromMap ?? failedBeforeFromTop
        let isStaleFailure: Bool = {
            if let failedBefore {
                return currentOldestStepIndex < failedBefore
            }
            return storedTop.phase == .retryableError && currentOldestStepIndex == 0
        }()
        guard isStaleFailure else { return false }
        clearHistoryPagingFailureBoundary(for: cascadeId)
        let scope = currentPagingScopeKey(for: cascadeId)
        let dedupKey = "\(scope.conversationKey)|v:\(scope.dataVersion)|gen:\(scope.connectionGeneration)"
        processOnlyInitialBackfillAttemptedKeys.remove(dedupKey)
        processOnlyInitialBackfillRestartedKeys.remove(dedupKey)
        return true
    }

    /// After a network recovery or interface handoff reconnects the backend, permits at most one
    /// bounded automatic retry when the active chat is still a blank process-only tail whose
    /// initial backfill failed during the transient outage.
    internal func retryProcessOnlyInitialBackfillAfterNetworkRecoveryIfNeeded() {
        let cid = activeCascadeId
        guard !cid.isEmpty,
              !isVerificationMode,
              isLiveBackendConnected,
              isDeviceNetworkReachable,
              !isNetworkingSuspended,
              earlierHistoryLoadFailureByCascadeId[cid] != nil,
              loadingEarlierHistoryCascadeId != cid else {
            return
        }
        let currentSteps = stepsByCascadeId[cid] ?? []
        guard StepWindowMetrics.needsProcessOnlyInitialBackfill(currentSteps) else { return }
        let scope = currentPagingScopeKey(for: cid)
        let dedupKey = "\(scope.conversationKey)|v:\(scope.dataVersion)|gen:\(scope.connectionGeneration)"
        guard processOnlyInitialBackfillRestartedKeys.insert(dedupKey).inserted else { return }
        processOnlyInitialBackfillAttemptedKeys.remove(dedupKey)
        clearHistoryPagingFailureBoundary(for: cid)
        scheduleInitialWindowBackfillIfNeeded(
            cascadeId: cid,
            loadedSteps: currentSteps,
            summary: routingSummary(for: cid)
        )
    }

    /// Cancels any in-flight speculative prefetch waiter task without cancelling explicit P1 user loads
    /// (including silent prefetches that were promoted to user-waiting P1 demand!).
    public func cancelSpeculativeHistoryPrefetch(cascadeId: String? = nil, reason: String) {
        if let targetCid = cascadeId,
           let activeSpecCid = speculativeHistoryPrefetchCascadeId,
           targetCid != activeSpecCid {
            return
        }
        if activeSpeculativeHistoryPrefetchBox?.promotedToReveal == true {
            return
        }
        guard let task = speculativeHistoryPrefetchTask else { return }
        let cancelledCid = speculativeHistoryPrefetchCascadeId ?? cascadeId ?? activeCascadeId
        speculativeHistoryPrefetchTaskToken &+= 1
        speculativeHistoryPrefetchTask = nil
        speculativeHistoryPrefetchCascadeId = nil
        activeSpeculativeHistoryPrefetchBox = nil
        task.cancel()
        if !cancelledCid.isEmpty {
            let scope = currentPagingScopeKey(for: cancelledCid)
            let tier = currentNetworkBudget().tier
            historyPagingEngine.markRemoteRequestCancelled(scope: scope, range: nil, networkTier: tier)
            setHistoryPaginationTopState(historyPagingEngine.topStateFor(scope: scope), for: cancelledCid)
            kmpEngine?.cancelSpeculativeHistoryPrefetch(cascadeId: cancelledCid, reason: reason)
        }
    }

    /// Promotes up to `maxSteps` contiguous prefetched steps from `prefetchedHistoryStepsByCascadeId`
    /// into `stepsByCascadeId` + off-main projection when the user scrolls up to consume buffered history.
    /// Returns `true` when cached steps were promoted into the active timeline.
    @discardableResult
    public func revealCachedEarlierHistoryPage(
        cascadeId: String,
        maxSteps: Int = 60
    ) async -> Bool {
        guard !cascadeId.isEmpty,
              let existingSteps = stepsByCascadeId[cascadeId],
              let oldestLoaded = existingSteps.first?.stepIndex,
              oldestLoaded > 0,
              var cachedBucket = prefetchedHistoryStepsByCascadeId[cascadeId],
              !cachedBucket.isEmpty else {
            return false
        }
        let contiguousFloor = cachedContiguousFloorBefore(cascadeId: cascadeId, beforeStepIndex: oldestLoaded)
        guard contiguousFloor < oldestLoaded else { return false }

        let targetStart = max(contiguousFloor, oldestLoaded - max(1, maxSteps))
        var promoted: [CascadeStep] = []
        promoted.reserveCapacity(oldestLoaded - targetStart)
        for idx in targetStart..<oldestLoaded {
            if let step = cachedBucket.removeValue(forKey: idx) {
                promoted.append(step)
            }
        }
        guard !promoted.isEmpty else { return false }
        if cachedBucket.isEmpty {
            prefetchedHistoryStepsByCascadeId.removeValue(forKey: cascadeId)
        } else {
            prefetchedHistoryStepsByCascadeId[cascadeId] = cachedBucket
        }

        let approvedRange = StepInterval(startInclusive: targetStart, endExclusive: oldestLoaded)
        let capturedDataVersion = historyDataVersionByCascadeId[cascadeId] ?? 0
        let commitOutcome = commitStepsWithSemantics(
            cascadeId: cascadeId,
            incoming: promoted,
            semantics: .earlierPage(approvedRange: approvedRange),
            readSource: .earlierPageExplicit,
            expectedHistoryGeneration: capturedDataVersion,
            persistToDisk: true
        )
        guard !commitOutcome.didRejectLossyCommit else { return false }

        let effective = stepsByCascadeId[cascadeId] ?? commitOutcome.steps
        if !isVerificationMode && effective.count > 40 {
            await waitForProjection(of: cascadeId)
        } else {
            harvestEmbedResources(from: effective)
        }
        let newOldest = effective.first?.stepIndex ?? oldestLoaded
        historyPagingEngine.markPrefetchedRangeConsumed(
            scope: currentPagingScopeKey(for: cascadeId),
            newOldestLoadedStepIndex: newOldest
        )
        return true
    }

    /// Unified single entry for all 3 earlier-history triggers (`POST_ENTRY_IDLE`, `SCROLL_PROGRESS`,
    /// and `EXPLICIT_TOP_OR_RETRY`).
    ///
    /// - Coalesces overlapping in-flight requests and subtracts already-cached/in-flight intervals via
    ///   `ReadRequestCoordinator.executeStepRange`.
    /// - Promotes in-flight speculative prefetches (`P2`/`P3`) to `P1` when an explicit demand arrives.
    /// - Writes speculative prefetches (`applyToVisibleTimeline == false`) into `prefetchedHistoryStepsByCascadeId`
    ///   without mutating `stepsByCascadeId` or dumping unrequested rows into a scrolling list.
    /// - Rejects stale responses on conversation switch, host switch, or data version rollback.
    /// When entering a conversation that only holds a small preloaded tail slice (e.g., 20 steps)
    /// OR a bounded tail consisting solely of process/tool steps (`oldestLoaded > 0` with no readable
    /// body text yet), performs a bounded backward backfill (at most 3 pages / 400 steps, deduped per
    /// history generation) so the user immediately sees their prompt and prior messages instead of a
    /// lone collapsed `Worked for …` row.
    internal func scheduleInitialWindowBackfillIfNeeded(
        cascadeId: String,
        loadedSteps: [CascadeStep],
        summary: CascadeSummary?
    ) {
        guard !cascadeId.isEmpty,
              activeCascadeId == cascadeId,
              !isVerificationMode,
              isDeviceNetworkReachable,
              !isNetworkingSuspended,
              !resolveEffectiveCloudRuntime(for: cascadeId, summary: summary),
              let oldestLoaded = loadedSteps.first?.stepIndex,
              oldestLoaded > 0 else {
            return
        }
        if StepWindowMetrics.needsProcessOnlyInitialBackfill(loadedSteps) {
            let scope = currentPagingScopeKey(for: cascadeId)
            let dedupKey = "\(scope.conversationKey)|v:\(scope.dataVersion)|gen:\(scope.connectionGeneration)"
            guard !processOnlyInitialBackfillAttemptedKeys.contains(dedupKey) else { return }
            processOnlyInitialBackfillAttemptedKeys.insert(dedupKey)
            if processOnlyInitialBackfillAttemptedKeys.count > 64 {
                processOnlyInitialBackfillAttemptedKeys.removeAll(keepingCapacity: true)
                processOnlyInitialBackfillRestartedKeys.removeAll(keepingCapacity: true)
                processOnlyInitialBackfillAttemptedKeys.insert(dedupKey)
            }
            processOnlyInitialBackfillTask?.cancel()
            processOnlyInitialBackfillTask = Task { @MainActor [weak self] in
                guard let self else { return }
                defer {
                    if !Task.isCancelled {
                        self.processOnlyInitialBackfillTask = nil
                    }
                }
                var boundary = oldestLoaded
                var remaining = 400
                for _ in 0..<3 {
                    guard !Task.isCancelled,
                          self.activeCascadeId == cascadeId,
                          self.isAppInForegroundForPaging,
                          !self.isNetworkingSuspended,
                          self.isDeviceNetworkReachable,
                          self.currentPagingScopeKey(for: cascadeId) == scope,
                          self.earlierHistoryLoadFailureByCascadeId[cascadeId] == nil,
                          boundary > 0,
                          remaining >= 5 else {
                        break
                    }
                    let currentSteps = self.stepsByCascadeId[cascadeId] ?? []
                    guard StepWindowMetrics.needsProcessOnlyInitialBackfill(currentSteps) else { break }
                    let effectiveBoundary = currentSteps.first?.stepIndex ?? boundary
                    guard effectiveBoundary > 0 else { break }
                    guard let pageTask = self.requestEarlierHistoryPage(
                        cascadeId: cascadeId,
                        triggerSource: .explicitTopOrRetry,
                        beforeStepIndex: effectiveBoundary,
                        applyToVisibleTimeline: true,
                        remainingSearchSteps: remaining
                    ) else {
                        break
                    }
                    await pageTask.value
                    let updatedSteps = self.stepsByCascadeId[cascadeId] ?? []
                    if (updatedSteps.first?.stepIndex ?? effectiveBoundary) >= effectiveBoundary,
                       self.earlierHistoryLoadFailureByCascadeId[cascadeId] == nil {
                        // The page was cancelled or dropped, not answered. After the user left (another chat, background)
                        // the next open tries again. With the chat still open every live update asks for this backfill,
                        // so it runs one more time only: "Earlier messages" is there to go on by hand.
                        let didLeaveChat = Task.isCancelled
                            || self.activeCascadeId != cascadeId
                            || !self.isAppInForegroundForPaging
                            || self.isNetworkingSuspended
                        if didLeaveChat {
                            self.processOnlyInitialBackfillRestartedKeys.remove(dedupKey)
                            self.processOnlyInitialBackfillAttemptedKeys.remove(dedupKey)
                        } else if self.processOnlyInitialBackfillRestartedKeys.insert(dedupKey).inserted {
                            self.processOnlyInitialBackfillAttemptedKeys.remove(dedupKey)
                        }
                    }
                    guard !Task.isCancelled, self.activeCascadeId == cascadeId else { break }
                    guard StepWindowMetrics.needsProcessOnlyInitialBackfill(updatedSteps) else { break }
                    guard let nextBoundary = StepWindowMetrics.processOnlyPrefix(
                        updatedSteps,
                        before: effectiveBoundary,
                        remaining: remaining
                    ), nextBoundary < effectiveBoundary else {
                        break
                    }
                    remaining -= (effectiveBoundary - nextBoundary)
                    boundary = nextBoundary
                }
            }
            return
        }
        let targetWindow = recommendedInitialWindowSize(
            targetId: summary?.originInstanceUuid,
            cascadeId: cascadeId
        )
        guard targetWindow > 0, loadedSteps.count < targetWindow else { return }
        let deficit = min(oldestLoaded, targetWindow - loadedSteps.count)
        guard deficit > 0 else { return }
        _ = requestEarlierHistoryPage(
            cascadeId: cascadeId,
            triggerSource: .postEntryIdle,
            pageSize: deficit,
            applyToVisibleTimeline: true
        )
    }

    @discardableResult
    public func requestEarlierHistoryPage(
        cascadeId: String,
        triggerSource: ChatHistoryTriggerSource,
        beforeStepIndex explicitBeforeStepIndex: Int? = nil,
        pageSize explicitPageSize: Int? = nil,
        applyToVisibleTimeline explicitApplyToTimeline: Bool? = nil,
        remainingSearchSteps: Int = ChatHistoryPagingConstants.processSpanSearchBudgetSteps
    ) -> Task<Void, Never>? {
        guard !cascadeId.isEmpty else { return nil }
        let isExplicit = (triggerSource == .explicitTopOrRetry)
        let applyToVisibleTimeline = explicitApplyToTimeline ?? isExplicit
        if isExplicit {
            conversationPreloadTask?.cancel()
            conversationPreloadTask = nil
        }

        if isExplicit && earlierHistoryLoadFailureByCascadeId[cascadeId] != nil {
            earlierHistoryLoadFailureByCascadeId.removeValue(forKey: cascadeId)
            historyPagingEngine.clearFailureBoundary(scope: currentPagingScopeKey(for: cascadeId))
        }

        let existingSteps = stepsByCascadeId[cascadeId] ?? []
        let oldestLoadedIndex = existingSteps.first?.stepIndex ?? 0
        let contiguousCacheFloor = cachedContiguousFloorBefore(cascadeId: cascadeId, beforeStepIndex: oldestLoadedIndex)
        let targetBeforeIndex = explicitBeforeStepIndex ?? (applyToVisibleTimeline ? oldestLoadedIndex : contiguousCacheFloor)

        let summary = routingSummary(for: cascadeId)
        let isCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: summary)

        let scope = currentPagingScopeKey(for: cascadeId)
        let journal = refreshJournal
        let attempt = String(UUID().uuidString.prefix(8))
        let historyEvent: @Sendable (String) -> Void = { detail in
            if isExplicit { journal.record("history \(attempt) \(detail)") }
        }
        if isExplicit {
            let tag = DrawerRefreshJournal.tag(cascadeId).dropFirst(2)
            historyEvent("start c#\(tag) host=\(DrawerRefreshJournal.tag(scope.hostId)) active=\(DrawerRefreshJournal.tag(activeHost.instanceId)) gen=\(scope.connectionGeneration) before=\(targetBeforeIndex) total=\(summary?.stepCount ?? 0)")
        }

        // If explicit demand can already be satisfied from contiguous local range cache, reveal immediately!
        if isExplicit && applyToVisibleTimeline && contiguousCacheFloor < oldestLoadedIndex {
            let revealTask = Task { @MainActor [weak self] in
                guard let self else { return }
                let pageSize = min(remainingSearchSteps, oldestLoadedIndex - contiguousCacheFloor)
                let revealed = await self.revealCachedEarlierHistoryPage(cascadeId: cascadeId, maxSteps: pageSize)
                historyEvent("cache revealed=\(revealed)")
            }
            earlierHistoryPageTask = revealTask
            return revealTask
        }

        // If a silent speculative prefetch for this boundary is ALREADY in flight when explicit
        // top demand arrives, promote it in-place with ZERO duplicate RPC!
        if isExplicit,
           let box = activeSpeculativeHistoryPrefetchBox,
           box.cascadeId == cascadeId,
           let inFlightSpecTask = speculativeHistoryPrefetchTask,
           (box.requestedInterval.endExclusive == targetBeforeIndex
            || (targetBeforeIndex > box.requestedInterval.startInclusive && targetBeforeIndex <= box.requestedInterval.endExclusive)) {
            _ = promoteInFlightHistoryPrefetch(
                cascadeId: cascadeId,
                beforeStepIndex: targetBeforeIndex,
                revealOnCompletion: applyToVisibleTimeline
            )
            return inFlightSpecTask
        }

        guard targetBeforeIndex > 0,
              !isCloud,
              !isNetworkingSuspended,
              isDeviceNetworkReachable else {
            historyEvent("skip cloud=\(isCloud) suspended=\(isNetworkingSuspended) network=\(isDeviceNetworkReachable)")
            if isExplicit && targetBeforeIndex > 0 && !isCloud && (!isDeviceNetworkReachable || isNetworkingSuspended) {
                setHistoryPaginationTopState(
                    HistoryPaginationTopState(
                        phase: .offlineCachedOnly,
                        isAtTopBoundary: true
                    ),
                    for: cascadeId
                )
                earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                    beforeStepIndex: targetBeforeIndex,
                    message: "Offline. Reconnect to load earlier messages."
                )
            }
            return nil
        }

        let engine = kmpEngine
        let fallbackRpcClient = engine == nil ? rpcClient : nil
        guard engine != nil || fallbackRpcClient != nil else {
            historyEvent("skip=no-client")
            if isExplicit {
                earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                    beforeStepIndex: targetBeforeIndex,
                    message: "Host is offline."
                )
                setHistoryPaginationTopState(
                    HistoryPaginationTopState(
                        phase: .retryableError,
                        isAtTopBoundary: true,
                        failedBeforeStepIndex: targetBeforeIndex,
                        errorMessage: "Host is offline."
                    ),
                    for: cascadeId
                )
            }
            return nil
        }
        let runtime = DeadlineSyncRuntimeRegistry.state(for: self)
        var adaptivePageSize = max(1, explicitPageSize ?? recommendedHistoryPageSize(targetId: summary?.originInstanceUuid, cascadeId: cascadeId))
        let pageBudget = currentNetworkBudget(targetId: summary?.originInstanceUuid)
        let cachedBucket = prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
        let contiguousCachedBridge = StepWindowMetrics.contiguousCachedBridgeCount(
            existingSteps,
            cachedByIndex: cachedBucket,
            before: targetBeforeIndex
        )
        let hasContiguousEdgeAnchor = (oldestLoadedIndex == targetBeforeIndex) || contiguousCachedBridge > 0
        let effectiveWindowSize = existingSteps.count + contiguousCachedBridge
        if hasContiguousEdgeAnchor,
           pageBudget.tier == .excellentWiFi || pageBudget.tier == .normalWiFi,
           pageBudget.allowBackgroundPreload, !isLowPowerModeEnabled, !isThermalThrottled, !isMemoryUnderPressure {
            let hidden = StepWindowMetrics.hiddenOlderEdge(
                existingSteps,
                cachedByIndex: cachedBucket,
                before: targetBeforeIndex
            )
            if hidden >= 15 {
                let count = kmpEngine?.historyExpansion(windowSize: effectiveWindowSize, hiddenAtEdge: hidden)
                    ?? StepWindowMetrics.historyExpansion(windowSize: effectiveWindowSize, hiddenAtEdge: hidden)
                if count > adaptivePageSize {
                    let expandedPageSize = max(1, adaptiveNetworkTracker.effectiveStepWindow(
                        requestedSteps: count, budget: pageBudget, isPreload: !isExplicit, cascadeId: cascadeId
                    ))
                    adaptivePageSize = max(adaptivePageSize, expandedPageSize)
                }
            }
        } else if isExplicit, hasContiguousEdgeAnchor,
                  (pageBudget.tier == .weak || pageBudget.tier == .veryWeak) {
            let weakCap = (pageBudget.tier == .weak) ? 30 : 20
            let hidden = StepWindowMetrics.hiddenOlderEdge(
                existingSteps,
                cachedByIndex: cachedBucket,
                before: targetBeforeIndex
            )
            if hidden >= 15 {
                let rawCount = kmpEngine?.historyExpansion(windowSize: effectiveWindowSize, hiddenAtEdge: hidden)
                    ?? StepWindowMetrics.historyExpansion(windowSize: effectiveWindowSize, hiddenAtEdge: hidden)
                let capped = min(rawCount, weakCap)
                if capped > adaptivePageSize {
                    let expandedPageSize = max(1, adaptiveNetworkTracker.effectiveStepWindow(
                        requestedSteps: capped, budget: pageBudget, isPreload: false, cascadeId: cascadeId
                    ))
                    adaptivePageSize = max(adaptivePageSize, expandedPageSize)
                }
            }
        }
        adaptivePageSize = min(adaptivePageSize, remainingSearchSteps)
        let pageKey = DeadlineSyncRuntimeBox.PageKey(scope: scope, before: targetBeforeIndex, count: adaptivePageSize, visible: applyToVisibleTimeline)
        // Coalesce compatible in-flight explicit paging requests for the same `(cascadeId, targetBeforeIndex)`
        // instead of cancelling and re-sending; once finished/failed, an explicit user retry starts
        // a fresh `OperationDeadlineBudget`.
        if isExplicit,
           loadingEarlierHistoryCascadeId == cascadeId,
           earlierHistoryPageTask?.isCancelled == false,
           runtime.inFlightHistoryPageKey == pageKey {
            historyEvent("join task=\(earlierHistoryExplicitTaskToken)")
            return earlierHistoryPageTask
        }

        // Speculative trigger respects already-running explicit load or same-cascade speculative prefetch.
        if !isExplicit {
            if loadingEarlierHistoryCascadeId == cascadeId || speculativeHistoryPrefetchTask != nil {
                return speculativeHistoryPrefetchTask
            }
        }
        let rangeStart = max(0, targetBeforeIndex - adaptivePageSize)
        guard targetBeforeIndex > rangeStart else { return nil }
        let requestedInterval = StepInterval(startInclusive: rangeStart, endExclusive: targetBeforeIndex)

        let budget = currentNetworkBudget(targetId: summary?.originInstanceUuid)
        let networkTier = budget.tier
        // Strictly authoritative total from summary metadata — NEVER fabricate from `coveredStepExtent`,
        // which would falsely report a small bounded total on a sparse slice and unlock legacy fallback.
        let knownCount = max(0, summary?.stepCount ?? 0)
        let originUuid = resolveLiveRelayTargetUuid(
            rawUuid: summary?.originInstanceUuid,
            hintHostName: summary?.originHostName
        )
        let requestContext = EarlierHistoryRequestContext(
            accountKey: scope.accountKey,
            hostId: scope.hostId,
            cascadeId: cascadeId,
            historyGeneration: scope.dataVersion,
            requestedRange: requestedInterval,
            startContentRevision: stepContentRevisionByCascadeId[cascadeId] ?? 0,
            isAuthoritativeSnapshot: false,
            triggerSource: triggerSource
        )
        let readCoordinator = historyReadCoordinator
        let pagingEngine = historyPagingEngine
        let isTargetHealthy = isSummaryHostOnline(summary)
        let hostKey = originUuid ?? activeHost.instanceId
        let readScopeKey = StepRangeScopeKey(
            accountContextHash: scope.accountKey,
            channel: scope.channel,
            targetHostId: scope.hostId,
            resourceId: cascadeId,
            method: "GetCascadeTrajectorySteps",
            fieldsSignature: "v=\(scope.dataVersion)",
            connectionGeneration: scope.connectionGeneration
        )
        let requestPriority: ReadRequestPriority = {
            switch triggerSource {
            case .explicitTopOrRetry: return .p1ActiveChat
            case .scrollProgress: return .p3Preload
            case .postEntryIdle: return .p4Background
            }
        }()

        let taskToken: UInt64
        let speculativeBox: InFlightHistoryPrefetchBox?
        if isExplicit {
            earlierHistoryExplicitTaskToken &+= 1
            taskToken = earlierHistoryExplicitTaskToken
            loadingEarlierHistoryCascadeId = cascadeId
            runtime.inFlightHistoryPageKey = pageKey
            speculativeBox = nil
            historyEvent("task=\(taskToken) range=[\(rangeStart),\(targetBeforeIndex)) circuit=\(engine?.hostCircuitStateLabel(hostId: hostKey) ?? "unknown")")
        } else {
            speculativeHistoryPrefetchTaskToken &+= 1
            taskToken = speculativeHistoryPrefetchTaskToken
            let box = InFlightHistoryPrefetchBox(
                token: taskToken,
                cascadeId: cascadeId,
                requestedInterval: requestedInterval
            )
            activeSpeculativeHistoryPrefetchBox = box
            speculativeBox = box
        }
        pagingEngine.markRemoteRequestStarted(
            scope: scope,
            range: requestedInterval,
            triggerSource: triggerSource,
            oldestLoadedStepIndex: oldestLoadedIndex
        )
        setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
        let startedMs = pagingEngine.nowMonotonicMs()
        let capturedHostGen = hostSwitchGeneration
        let capturedDataVersion = scope.dataVersion

        // Ends this request's loading state when it finishes without a page or an error. The KMP engine cancels
        // history loads on chat exit and on background, and returning to the same chat resets nothing.
        let releaseCancelledRequest: @MainActor (AntigravitySessionStore) -> Void = { store in
            // A newer request for this chat may already be loading the same range: leave its state alone.
            let isSuperseded = isExplicit
                ? store.earlierHistoryExplicitTaskToken != taskToken && store.loadingEarlierHistoryCascadeId == cascadeId
                : store.speculativeHistoryPrefetchTaskToken != taskToken
            guard !isSuperseded else { return }
            pagingEngine.markRemoteRequestCancelled(scope: scope, range: requestedInterval, networkTier: networkTier)
            store.setHistoryPaginationTopState(
                pagingEngine.topStateFor(scope: store.currentPagingScopeKey(for: cascadeId)),
                for: cascadeId
            )
        }

        let task = Task { @MainActor [weak self] in
            defer {
                if let self {
                    let wasPromoted = speculativeBox?.promotedToReveal == true
                    if isExplicit && self.earlierHistoryExplicitTaskToken == taskToken {
                        if self.loadingEarlierHistoryCascadeId == cascadeId {
                            self.loadingEarlierHistoryCascadeId = nil
                        }
                        self.earlierHistoryPageTask = nil
                    }
                    if !isExplicit && self.speculativeHistoryPrefetchTaskToken == taskToken {
                        self.speculativeHistoryPrefetchTask = nil
                        self.speculativeHistoryPrefetchCascadeId = nil
                        if self.activeSpeculativeHistoryPrefetchBox?.token == taskToken {
                            self.activeSpeculativeHistoryPrefetchBox = nil
                        }
                        if wasPromoted {
                            if self.loadingEarlierHistoryCascadeId == cascadeId {
                                self.loadingEarlierHistoryCascadeId = nil
                            }
                            self.earlierHistoryPageTask = nil
                        }
                    }
                    if isExplicit && self.earlierHistoryExplicitTaskToken == taskToken {
                        let box = DeadlineSyncRuntimeRegistry.state(for: self)
                        if box.inFlightHistoryPageKey == pageKey { box.inFlightHistoryPageKey = nil }
                        box.historyPageUxHintCascadeIds.remove(cascadeId)
                    }
                }
            }
            guard let self else { return }
            let deadlineBudget = OperationDeadlineBudget(
                kind: .historyPageLoad,
                clockMs: self.deadlineBudgetClockMs
            )
            let uxHintTask: Task<Void, Never>? = (isExplicit && deadlineBudget.uxHintAfterMs != nil) ? Task { [weak self] in
                guard let hintMs = deadlineBudget.uxHintAfterMs else { return }
                try? await Task.sleep(nanoseconds: UInt64(max(0, hintMs)) * 1_000_000)
                guard !Task.isCancelled,
                      let self,
                      self.earlierHistoryExplicitTaskToken == taskToken,
                      self.hostSwitchGeneration == capturedHostGen else { return }
                if deadlineBudget.shouldShowUxHint() {
                    DeadlineSyncRuntimeRegistry.state(for: self).historyPageUxHintCascadeIds.insert(cascadeId)
                }
            } : nil
            defer { uxHintTask?.cancel() }
            do {
                let options = ReadExecutionOptions(
                    ttlMs: 30_000,
                    priority: requestPriority,
                    strength: .standard,
                    graceMs: (isExplicit ? LastConsumerGracePolicy.medium500ms : LastConsumerGracePolicy.short300ms).graceMs
                )
                let outcome = try await readCoordinator.executeStepRange(
                    scopeKey: readScopeKey,
                    requestedInterval: requestedInterval,
                    options: options,
                    stepIndexOf: { $0.stepIndex },
                    fetchDelta: { deltaInterval, _ in
                        historyEvent("dispatch=\(engine == nil ? "swift" : "kmp") [\(deltaInterval.startInclusive),\(deltaInterval.endExclusive))")
                        if let engine {
                            // Route speculative prefetches through cache-only `prefetchEarlierHistoryPageToCache`
                            // so KMP writes strictly to its range cache without mutating visible timeline state;
                            // route explicit user demand through `loadEarlierHistoryPage` (0-RTT cache hit or P1).
                            let engineSteps = try await self.executeBoundedHistoryPageFetch(
                                cascadeId: cascadeId,
                                beforeStepIndex: deltaInterval.endExclusive,
                                pageSize: deltaInterval.length,
                                isSpeculativePreload: !isExplicit,
                                hostKey: hostKey,
                                isTargetHealthy: isTargetHealthy,
                                allowShrinkRetry: false,
                                budget: deadlineBudget
                            ) { _, _, _ in
                                if applyToVisibleTimeline {
                                    return try await engine.loadEarlierHistoryPage(
                                        cascadeId: cascadeId,
                                        beforeStepIndex: deltaInterval.endExclusive,
                                        pageSize: deltaInterval.length,
                                        knownStepCount: knownCount,
                                        isCloud: false,
                                        instanceUuidOverride: originUuid
                                    )
                                } else {
                                    return try await engine.prefetchEarlierHistoryPageToCache(
                                        cascadeId: cascadeId,
                                        beforeStepIndex: deltaInterval.endExclusive,
                                        pageSize: deltaInterval.length,
                                        knownStepCount: knownCount,
                                        isCloud: false,
                                        instanceUuidOverride: originUuid,
                                        isPostEntryIdle: triggerSource == .postEntryIdle
                                    )
                                }
                            }
                            return engineSteps
                                .filter { $0.stepIndex >= deltaInterval.startInclusive && $0.stepIndex < deltaInterval.endExclusive }
                                .sorted { $0.stepIndex < $1.stepIndex }
                        } else if let fallbackRpcClient {
                            let raw = try await self.executeBoundedHistoryPageFetch(
                                cascadeId: cascadeId,
                                beforeStepIndex: deltaInterval.endExclusive,
                                pageSize: deltaInterval.length,
                                isSpeculativePreload: !isExplicit,
                                hostKey: hostKey,
                                isTargetHealthy: isTargetHealthy,
                                allowShrinkRetry: true,
                                budget: deadlineBudget
                            ) { startIdx, endIdx, stageTimeoutMs in
                                try await fallbackRpcClient.fetchBoundedHistoryPage(
                                    cascadeId: cascadeId,
                                    startIndex: startIdx,
                                    endIndexExclusive: endIdx,
                                    knownStepCount: knownCount,
                                    isCloud: false,
                                    instanceUuidOverride: originUuid,
                                    timeoutSeconds: Double(stageTimeoutMs) / 1000.0
                                )
                            }
                            return try AntigravityRPCClient.validateAndSliceBoundedHistoryPage(
                                raw,
                                requestedStart: deltaInterval.startInclusive,
                                requestedEndExclusive: deltaInterval.endExclusive
                            )
                        } else {
                            return []
                        }
                    }
                )

                guard !Task.isCancelled,
                      self.hostSwitchGeneration == capturedHostGen,
                      self.currentPagingScopeKey(for: cascadeId) == scope,
                      (self.historyDataVersionByCascadeId[cascadeId] ?? 0) == capturedDataVersion else {
                    historyEvent("dropped=cancelled-or-stale")
                    releaseCancelledRequest(self)
                    self.messageDeliveryDiagnostics.recordMerge(
                        cascadeId: cascadeId,
                        source: StepMergeSource.historyPage.rawValue,
                        revisionBefore: self.stepMergeRevisionByCascadeId[cascadeId] ?? 0,
                        revisionAfter: self.stepMergeRevisionByCascadeId[cascadeId] ?? 0,
                        confirmedBefore: self.confirmedServerSteps(for: cascadeId).count,
                        confirmedAfter: self.confirmedServerSteps(for: cascadeId).count,
                        pendingBefore: self.pendingOptimisticTurnsByCascadeId[cascadeId]?.count ?? 0,
                        pendingAfter: self.pendingOptimisticTurnsByCascadeId[cascadeId]?.count ?? 0,
                        tailPreserved: true,
                        staleRejected: true,
                        duplicateCandidates: 0
                    )
                    return
                }

                let wasPromoted = speculativeBox?.promotedToReveal == true
                let effectiveExplicit = isExplicit || wasPromoted
                let shouldRevealNow = applyToVisibleTimeline || wasPromoted

                if !outcome.inFlightIntervalsJoined.isEmpty {
                    pagingEngine.instrumentation.recordCoalescedInFlightHit()
                }
                let networkMs = max(1, pagingEngine.nowMonotonicMs() - startedMs)
                let fetchedPage = outcome.steps
                historyEvent("rows=\(fetchedPage.count) sent=\(outcome.dispatchedDeltas.count) joined=\(outcome.inFlightIntervalsJoined.count) cached=\(outcome.cachedIntervalsUsed.count) ms=\(networkMs)")
                if fetchedPage.isEmpty || isExplicit {
                    self.recordConnectionDiagnostic(
                        code: "history-page",
                        detail: "explicit=\(isExplicit) before=\(targetBeforeIndex) rows=\(fetchedPage.count) dispatched=\(outcome.dispatchedDeltas.count) joined=\(outcome.inFlightIntervalsJoined.count) cached=\(outcome.cachedIntervalsUsed.count)"
                    )
                }
                guard !fetchedPage.isEmpty else {
                    pagingEngine.markRemoteRequestFailed(
                        scope: scope,
                        range: requestedInterval,
                        triggerSource: effectiveExplicit ? .explicitTopOrRetry : triggerSource,
                        networkTier: networkTier,
                        message: "No earlier messages returned.",
                        recordFailureBoundary: effectiveExplicit
                    )
                    if effectiveExplicit {
                        self.earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                            beforeStepIndex: targetBeforeIndex,
                            message: "No earlier messages returned."
                        )
                    }
                    self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
                    return
                }
                let estimatedBytes = Int64(fetchedPage.count) * self.adaptiveNetworkTracker.currentEwmaBytesPerStep(cascadeId: cascadeId)
                // Strictly clip returned steps to the approved requested interval so stale
                // merged snapshots or over-broad bridge returns can NEVER mutate outside `requestedInterval`.
                let clippedPage = fetchedPage.filter {
                    $0.stepIndex >= requestedInterval.startInclusive && $0.stepIndex < requestedInterval.endExclusive
                }
                let bridgeIntervals = CascadeStep.coveredStepIntervals(in: clippedPage)
                self.recordConsistencyCheckpoint(
                    cascadeId: cascadeId,
                    layer: .bridge,
                    writeSemantics: StepWriteSemantics.earlierPage(approvedRange: requestedInterval).wireName,
                    readSource: requestContext.readSource,
                    coveredIntervals: bridgeIntervals,
                    missingGaps: StepHistoryMergePolicy.computeMissingGaps(coveredIntervals: bridgeIntervals),
                    reason: "earlier_page_received_op:\(requestContext.operationId.uuidString.prefix(8))"
                )
                guard !clippedPage.isEmpty else {
                    pagingEngine.markRemoteRequestFailed(
                        scope: scope,
                        range: requestedInterval,
                        triggerSource: effectiveExplicit ? .explicitTopOrRetry : triggerSource,
                        networkTier: networkTier,
                        message: "No earlier messages returned.",
                        recordFailureBoundary: effectiveExplicit
                    )
                    if effectiveExplicit {
                        self.earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                            beforeStepIndex: targetBeforeIndex,
                            message: "No earlier messages returned."
                        )
                    }
                    self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
                    return
                }

                if !shouldRevealNow {
                    // Write speculative remote page strictly to range cache — NEVER dump into visible scrolling list.
                    let confirmedSpecSteps = MessageEchoReconciler.extractConfirmedServerSteps(clippedPage)
                    var bucket = self.prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
                    for step in confirmedSpecSteps {
                        if let prev = bucket[step.stepIndex] {
                            bucket[step.stepIndex] = StepHistoryMergePolicy.selectRicherStep(
                                existing: prev,
                                incoming: step,
                                allowOverwriteSameOrLowerRichness: false
                            )
                        } else {
                            bucket[step.stepIndex] = step
                        }
                    }
                    self.prefetchedHistoryStepsByCascadeId[cascadeId] = bucket
                    if !confirmedSpecSteps.isEmpty {
                        let storeRef = self.projectionStore
                        let knownTotalHint = knownCount > 0 ? knownCount : nil
                        let stepsForDisk = confirmedSpecSteps
                        Task.detached(priority: .utility) {
                            await storeRef.saveProjectedSteps(
                                stepsForDisk,
                                for: cascadeId,
                                isPreload: true,
                                totalLengthHint: knownTotalHint
                            )
                        }
                    }
                    pagingEngine.markRemoteRequestSucceeded(
                        scope: scope,
                        range: requestedInterval,
                        triggerSource: triggerSource,
                        networkTier: networkTier,
                        networkMs: networkMs,
                        estimatedBytes: estimatedBytes,
                        revealedImmediately: false
                    )
                    self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
                    // When multi-page lead (`depth >= 2`) is active on idle entry, silently chain page 2
                    // into the range cache once this task's defer clears `speculativeHistoryPrefetchTask`.
                    if triggerSource == .postEntryIdle,
                       self.activeCascadeId == cascadeId,
                       !self.isCascadeStreaming {
                        let followEnv = self.currentPagingEnvironmentState(for: cascadeId)
                        let maxLead = followEnv.effectiveAdjacentPagePrefetchDepth
                        if maxLead >= 2 {
                            let followMetrics = self.evaluateStepWindowMetrics(
                                for: cascadeId,
                                hasUnloadedServerHistoryPrefix: true
                            )
                            let targetLeadSteps = followEnv.recommendedRemotePageSteps * maxLead
                            if followMetrics.hasRemoteGapBeforeContiguousCache,
                               followMetrics.bufferedCachedStepsAboveLoaded < targetLeadSteps {
                                let nextBefore = followMetrics.nextRemoteGapEndExclusive
                                let nextSize = followEnv.recommendedRemotePageSteps
                                Task { @MainActor [weak self] in
                                    await Task.yield()
                                    guard let self,
                                          self.activeCascadeId == cascadeId,
                                          !self.isCascadeStreaming,
                                          self.hostSwitchGeneration == capturedHostGen else { return }
                                    self.requestEarlierHistoryPage(
                                        cascadeId: cascadeId,
                                        triggerSource: .postEntryIdle,
                                        beforeStepIndex: nextBefore,
                                        pageSize: nextSize,
                                        applyToVisibleTimeline: false
                                    )
                                }
                            }
                        }
                    }
                    return
                }

                // Merge strictly inside approved interval against COMMIT-TIME LATEST confirmed steps
                // (NEVER a stale `confirmedBase` captured before the network await!).
                let mergeStartedMs = pagingEngine.nowMonotonicMs()
                let latestConfirmedBeforeCommit = self.confirmedServerSteps(for: cascadeId)
                let oldestConfirmedNow = latestConfirmedBeforeCommit.first?.stepIndex ?? oldestLoadedIndex
                let approvedUpperBound = max(requestedInterval.endExclusive, min(oldestConfirmedNow, targetBeforeIndex))
                let effectiveApprovedRange = StepInterval(
                    startInclusive: requestedInterval.startInclusive,
                    endExclusive: max(requestedInterval.endExclusive, approvedUpperBound)
                )

                var combinedApproved = MessageEchoReconciler.extractConfirmedServerSteps(clippedPage)
                if var prefetchedBucket = self.prefetchedHistoryStepsByCascadeId[cascadeId], !prefetchedBucket.isEmpty {
                    for idx in effectiveApprovedRange.startInclusive..<effectiveApprovedRange.endExclusive {
                        if let cached = prefetchedBucket.removeValue(forKey: idx) {
                            combinedApproved.append(cached)
                        }
                    }
                    if prefetchedBucket.isEmpty {
                        self.prefetchedHistoryStepsByCascadeId.removeValue(forKey: cascadeId)
                    } else {
                        self.prefetchedHistoryStepsByCascadeId[cascadeId] = prefetchedBucket
                    }
                }

                let previousRangeCacheCount = self.prefetchedHistoryStepsByCascadeId[cascadeId]?.count ?? 0
                let commitResult = self.commitStepsWithSemantics(
                    cascadeId: cascadeId,
                    incoming: combinedApproved,
                    semantics: .earlierPage(approvedRange: effectiveApprovedRange),
                    readSource: wasPromoted ? .earlierPageExplicit : requestContext.readSource,
                    expectedHistoryGeneration: capturedDataVersion,
                    persistToDisk: true
                )
                let decodeMergeMs = max(0, pagingEngine.nowMonotonicMs() - mergeStartedMs)

                if commitResult.didRejectLossyCommit {
                    self.messageDeliveryDiagnostics.recordAnomaly(
                        kind: .historyPageDroppedTail,
                        cascadeId: cascadeId,
                        detail: "load_full_history"
                    )
                    pagingEngine.markRemoteRequestFailed(
                        scope: scope,
                        range: requestedInterval,
                        triggerSource: effectiveExplicit ? .explicitTopOrRetry : triggerSource,
                        networkTier: networkTier,
                        message: "Could not safely merge earlier messages. Tap to retry.",
                        recordFailureBoundary: true
                    )
                    if effectiveExplicit {
                        self.earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                            beforeStepIndex: targetBeforeIndex,
                            message: "Could not safely merge earlier messages. Tap to retry."
                        )
                    }
                    self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
                    return
                }

                let effective = self.stepsByCascadeId[cascadeId] ?? commitResult.steps
                self.recordConnectionDiagnostic(
                    code: "history-merge",
                    detail: "before=\(targetBeforeIndex) first=\(effective.first?.stepIndex ?? -1)"
                )
                historyEvent("merge first=\(effective.first?.stepIndex ?? -1) tailPreserved=\(!commitResult.didRejectLossyCommit)")
                let newRangeCacheCount = self.prefetchedHistoryStepsByCascadeId[cascadeId]?.count ?? 0
                let storedNonAdjacentPage = newRangeCacheCount > previousRangeCacheCount
                    || commitResult.nonAdjacentCachedPages.keys.contains(where: {
                        $0 >= requestedInterval.startInclusive && $0 < requestedInterval.endExclusive
                    })
                let extendedVisibleFloor = (effective.first?.stepIndex ?? targetBeforeIndex) < targetBeforeIndex

                if !extendedVisibleFloor && !storedNonAdjacentPage {
                    pagingEngine.markRemoteRequestFailed(
                        scope: scope,
                        range: requestedInterval,
                        triggerSource: effectiveExplicit ? .explicitTopOrRetry : triggerSource,
                        networkTier: networkTier,
                        message: "No earlier messages returned.",
                        recordFailureBoundary: true
                    )
                    if effectiveExplicit {
                        self.earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                            beforeStepIndex: targetBeforeIndex,
                            message: "No earlier messages returned."
                        )
                    }
                    self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
                    return
                }

                if self.earlierHistoryLoadFailureByCascadeId[cascadeId] != nil {
                    self.earlierHistoryLoadFailureByCascadeId.removeValue(forKey: cascadeId)
                }

                if !self.isVerificationMode && effective.count > 40 {
                    await self.waitForProjection(of: cascadeId)
                } else {
                    self.harvestEmbedResources(from: effective)
                }

                pagingEngine.markRemoteRequestSucceeded(
                    scope: scope,
                    range: requestedInterval,
                    triggerSource: effectiveExplicit ? .explicitTopOrRetry : triggerSource,
                    networkTier: networkTier,
                    networkMs: networkMs,
                    decodeMergeMs: decodeMergeMs,
                    estimatedBytes: estimatedBytes,
                    revealedImmediately: extendedVisibleFloor
                )
                let postHasUnloaded = (effective.first?.stepIndex ?? 0) > 0
                let postMetrics = self.evaluateStepWindowMetrics(
                    for: cascadeId,
                    hasUnloadedServerHistoryPrefix: postHasUnloaded
                )
                let postDisplayCount = (self.displayItemsCacheByCascadeId[cascadeId]?.count) ?? effective.count
                let postLocalWindow = LocalDisplayWindowMetrics(
                    totalLocalDisplayItemCount: postDisplayCount,
                    hiddenLocalPrefixItemCount: 0,
                    estimatedHiddenPrefixHeightPts: 0
                )
                let postTopState: HistoryPaginationTopState = HistoryPaginationTopState.canEmitExhaustedEarliest(
                    steps: postMetrics,
                    localWindow: postLocalWindow,
                    failedBoundary: nil
                ) && postDisplayCount > 0
                    ? HistoryPaginationTopState(phase: .exhaustedEarliest, isAtTopBoundary: true)
                    : pagingEngine.topStateFor(scope: scope)
                self.setHistoryPaginationTopState(postTopState, for: cascadeId)
                // Conveyor-belt replenish: after an explicit page lands while the user is scrolled up
                // browsing history, silently buffer the next lead page ahead so further upward scroll hits 0ms cache.
                if extendedVisibleFloor,
                   postHasUnloaded,
                   !self.isAutoScrollPinnedToBottom,
                   self.activeCascadeId == cascadeId,
                   !self.isCascadeStreaming,
                   postMetrics.hasRemoteGapBeforeContiguousCache,
                   postMetrics.bufferedCachedStepsAboveLoaded == 0 {
                    let followEnv = self.currentPagingEnvironmentState(for: cascadeId)
                    if followEnv.effectiveAdjacentPagePrefetchDepth > 0 {
                        let nextBefore = postMetrics.nextRemoteGapEndExclusive
                        let nextSize = followEnv.recommendedRemotePageSteps
                        Task { @MainActor [weak self] in
                            await Task.yield()
                            guard let self,
                                  self.activeCascadeId == cascadeId,
                                  !self.isAutoScrollPinnedToBottom,
                                  !self.isCascadeStreaming,
                                  self.hostSwitchGeneration == capturedHostGen else { return }
                            self.requestEarlierHistoryPage(
                                cascadeId: cascadeId,
                                triggerSource: .scrollProgress,
                                beforeStepIndex: nextBefore,
                                pageSize: nextSize,
                                applyToVisibleTimeline: false
                            )
                        }
                    }
                }
            } catch is CancellationError {
                historyEvent("cancelled")
                releaseCancelledRequest(self)
                return
            } catch {
                // Deadline exhaustion or UX hint expiry NEVER flips the host offline; preserve cached steps.
                guard !Task.isCancelled,
                      self.hostSwitchGeneration == capturedHostGen,
                      self.currentPagingScopeKey(for: cascadeId) == scope,
                      (self.historyDataVersionByCascadeId[cascadeId] ?? 0) == capturedDataVersion else {
                    historyEvent("dropped=cancelled-or-stale")
                    releaseCancelledRequest(self)
                    return
                }
                let wasPromoted = speculativeBox?.promotedToReveal == true
                let effectiveExplicit = isExplicit || wasPromoted
                if !self.canAskForEarlierMessages(of: cascadeId) {
                    historyEvent("cancelled=offline")
                    releaseCancelledRequest(self)
                    self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
                    return
                }
                if effectiveExplicit {
                    self.recordConnectionDiagnostic(
                        code: "history-error",
                        detail: "before=\(targetBeforeIndex) type=\(String(describing: type(of: error)))"
                    )
                }
                let reason = OperationDeadlineBudget.isCircuitOpenError(error) ? "local-circuit" :
                    OperationDeadlineBudget.isTunnelUnavailableError(error) ? "tunnel-unavailable" :
                    error is ReadWaiterTimeoutError ? "waiter-timeout" : DrawerRefreshJournal.failure(error)
                historyEvent("failed=\(reason) ms=\(pagingEngine.nowMonotonicMs() - startedMs)")
                let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                pagingEngine.markRemoteRequestFailed(
                    scope: scope,
                    range: requestedInterval,
                    triggerSource: effectiveExplicit ? .explicitTopOrRetry : triggerSource,
                    networkTier: networkTier,
                    message: formatted,
                    recordFailureBoundary: effectiveExplicit
                )
                if effectiveExplicit {
                    self.earlierHistoryLoadFailureByCascadeId[cascadeId] = EarlierHistoryLoadFailure(
                        beforeStepIndex: targetBeforeIndex,
                        message: formatted
                    )
                }
                self.setHistoryPaginationTopState(pagingEngine.topStateFor(scope: scope), for: cascadeId)
            }
        }

        if isExplicit {
            earlierHistoryPageTask = task
        } else {
            speculativeHistoryPrefetchTask = task
            speculativeHistoryPrefetchCascadeId = cascadeId
        }
        return task
    }

    /// Loads one preceding history page (or falls back to full history when remaining prefix fits
    /// in one page / on Cloud) when the user scrolls near the top, taps retry, or enters a long
    /// tail-hydrated chat idle (`silentBackgroundPreload = true`).
    ///
    /// Routes through the unified `requestEarlierHistoryPage` coordinator with strictly isolated
    /// task ownership (`earlierHistoryPageTask` / `speculativeHistoryPrefetchTask`) — NEVER writes,
    /// cancels, or clears `stepPollingTask` or `stepSyncGeneration`.
    public func loadFullHistoryForCascade(
        _ cascadeId: String,
        silentBackgroundPreload: Bool = false
    ) {
        guard !cascadeId.isEmpty else { return }
        if silentBackgroundPreload && (stepPollingTask != nil || loadingEarlierHistoryCascadeId != nil) {
            return
        }
        _ = requestEarlierHistoryPage(
            cascadeId: cascadeId,
            triggerSource: silentBackgroundPreload ? .postEntryIdle : .explicitTopOrRetry,
            applyToVisibleTimeline: true
        )
    }

    /// Fetches only newly added tail steps via KMP `fetchBinaryStepDelta` when Swift already has
    /// contiguous disk/memory-cached steps (full `0..N` or hydrated tail slice `base..N`),
    /// eliminating cold-start and notification-tap full-history re-downloads.
    internal func tryFetchKmpIncrementalBinaryDelta(
        engine: any AntigravityKmpEnginePort,
        cascadeId: String,
        existingSteps: [CascadeStep],
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]? {
        guard CascadeStep.hasContiguousStepRange(in: existingSteps),
              let baseIndex = existingSteps.first?.stepIndex,
              let lastIndex = existingSteps.last?.stepIndex else {
            return nil
        }
        if knownStepCount > 0 && knownStepCount < lastIndex + 1 { return nil }
        let hostKey = instanceUuidOverride?.isEmpty == false ? instanceUuidOverride! : activeHost.instanceId
        guard !kmpDeltaOffsetIgnoredHosts.contains(hostKey) else { return nil }

        let earliestNonTerminalPos = CascadeStep.earliestNonTerminalStepIndex(in: existingSteps)
        let anchorPos = min(existingSteps.count - 1, earliestNonTerminalPos ?? (existingSteps.count - 1))
        let deltaOffset = existingSteps[anchorPos].stepIndex
        let maxIncrementalDeltaGap = (activeHost.channel == .cloudRelay) ? 24 : 250
        if knownStepCount > 0 && (knownStepCount - deltaOffset) > maxIncrementalDeltaGap {
            return nil
        }
        let deltaSteps: [CascadeStep]
        do {
            deltaSteps = try await engine.fetchBinaryStepDelta(
                cascadeId: cascadeId,
                startIndex: deltaOffset,
                knownStepCount: knownStepCount,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            return nil
        }
        guard let firstDelta = deltaSteps.first else { return nil }

        let anchorStep = existingSteps[anchorPos]
        let matchesAnchor = Self.isStepAnchorMatch(cached: anchorStep, remote: firstDelta)
        let looksLikeFullUnfiltered = deltaOffset > 0 && (
            (baseIndex == 0
                && deltaSteps.count >= existingSteps.count
                && Self.isStepAnchorMatch(cached: existingSteps[0], remote: firstDelta)
                && (!matchesAnchor || (knownStepCount > 0 && deltaOffset + deltaSteps.count > knownStepCount + 1)))
            || (baseIndex > 0
                && deltaSteps.count >= lastIndex + 1
                && !matchesAnchor)
        )

        if looksLikeFullUnfiltered {
            kmpDeltaOffsetIgnoredHosts.insert(hostKey)
            return deltaSteps.enumerated().map { idx, step in
                if step.stepIndex == idx { return step }
                var copy = step
                copy.stepIndex = idx
                return copy
            }
        }
        guard matchesAnchor else { return nil }
        if deltaSteps.count >= 2,
           anchorPos > 0,
           existingSteps[anchorPos - 1].createdAt.timeIntervalSince1970 > 1_000_000_000,
           deltaSteps[1].createdAt.timeIntervalSince1970 > 1_000_000_000,
           deltaSteps[1].createdAt.timeIntervalSince1970 + 60.0 < existingSteps[anchorPos - 1].createdAt.timeIntervalSince1970 {
            return nil
        }

        var merged = Array(existingSteps[0..<anchorPos])
        merged.reserveCapacity(anchorPos + deltaSteps.count)
        merged.append(contentsOf: deltaSteps)
        if merged.count > 40 {
            let snapshotToCanonicalize = merged
            return await Task.detached(priority: .userInitiated) {
                CascadeStep.canonicalizeSteps(snapshotToCanonicalize)
            }.value
        }
        return CascadeStep.canonicalizeSteps(merged)
    }

    internal static func isStepAnchorMatch(cached: CascadeStep, remote: CascadeStep) -> Bool {
        let typeMatches = cached.type == remote.type
            || (cached.isGenericToolStep && remote.isGenericToolStep)
            || (cached.type == .unspecified && cached.rawTypeName != nil && cached.rawTypeName == remote.rawTypeName)
        guard typeMatches else { return false }
        if cached.createdAt.timeIntervalSince1970 > 1.0 && remote.createdAt.timeIntervalSince1970 > 1.0 {
            return abs(cached.createdAt.timeIntervalSince(remote.createdAt)) <= 2.0
        }
        switch cached.type {
        case .userInput:
            return !(cached.userInput?.isEmpty ?? true) && cached.userInput == remote.userInput
        case .viewFile, .listDirectory, .viewContentChunk:
            return !(cached.viewFile?.fileUri.isEmpty ?? true) && cached.viewFile?.fileUri == remote.viewFile?.fileUri
        case .codeAction:
            return !(cached.codeAction?.targetFileUri.isEmpty ?? true) && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
        case .runCommand:
            return !(cached.runCommand?.commandLine.isEmpty ?? true) && cached.runCommand?.commandLine == remote.runCommand?.commandLine
        case .mcpToolCall:
            let cachedTool = (cached.mcpToolCall?.toolName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteTool = (remote.mcpToolCall?.toolName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let cachedServer = (cached.mcpToolCall?.serverName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteServer = (remote.mcpToolCall?.serverName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if !cachedTool.isEmpty || !remoteTool.isEmpty {
                return cachedTool == remoteTool && (cachedServer.isEmpty || remoteServer.isEmpty || cachedServer == remoteServer)
            }
            let cachedSummary = (cached.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteSummary = (remote.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !cachedSummary.isEmpty && cachedSummary == remoteSummary
        case .search:
            return !(cached.search?.query.isEmpty ?? true) && cached.search?.query == remote.search?.query
        case .taskBoundary:
            return !(cached.taskBoundary?.taskName.isEmpty ?? true) && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
        case .plannerResponse, .notifyUser:
            let cachedResp = cached.plannerResponse?.response ?? ""
            let remoteResp = remote.plannerResponse?.response ?? ""
            if !cachedResp.isEmpty {
                return remoteResp.hasPrefix(String(cachedResp.prefix(24)))
            }
            let cachedThinking = cached.plannerResponse?.thinking ?? ""
            let remoteThinking = remote.plannerResponse?.thinking ?? ""
            return !cachedThinking.isEmpty && remoteThinking.hasPrefix(String(cachedThinking.prefix(24)))
        default:
            let cachedSummary = (cached.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteSummary = (remote.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !cachedSummary.isEmpty && cachedSummary == remoteSummary
        }
    }

    // MARK: - Conversation Title Loading State & Smart Background Preloader

    internal static let maxCloudRelayPreloadStepCount: Int = 120

    /// Aligned 1:1 with Antigravity Web Remote Control: sidebar, search, and chat header titles
    /// never render a per-row `"Loading..."` spinner when a summary lacks a server title.
    /// Untitled server conversations immediately display `"Untitled conversation"` and upgrade
    /// silently whenever a summary push, foreground open, or background preload resolves a title.
    public func isSummaryTitleLoading(_ summary: CascadeSummary) -> Bool {
        false
    }

    /// Returns the user-facing display title for `summary`, replacing placeholder `"New Conversation"`
    /// on unloaded server conversations immediately with `"Untitled conversation"` (matching
    /// Antigravity Web), and naming what this phone created in the language of the app.
    public func displayTitle(for summary: CascadeSummary) -> String {
        let language = appearancePreferences.language
        if locallyCreatedEmptyCascadeIds.contains(summary.cascadeId)
            || (summary.cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(summary.cascadeId)) {
            return StoredTitle.shown(summary.title.isEmpty ? CascadeSummaryTitleResolver.placeholderTitle : summary.title, language)
        }
        if summary.needsTitleHydration {
            return CascadeSummaryTitleResolver.untitledFallback
        }
        return StoredTitle.shown(summary.title, language)
    }

    internal static func latestWaitingStepInLatestTurn(
        in steps: [CascadeStep],
        ignoringOptimisticStepIndices: Set<Int> = []
    ) -> CascadeStep? {
        let terminal = CascadeStep.latestTurnTerminalStatus(in: steps)
        guard terminal != .error && terminal != .cancelled else { return nil }
        return CascadeStep.activeMainWaitingSteps(
            in: steps,
            ignoringStepIndices: ignoringOptimisticStepIndices
        ).last
    }

    internal static func extractPendingInteractionTitle(from step: CascadeStep) -> String? {
        let req = step.effectiveRequestedInteraction
        if let cmd = req?.runCommand?.proposedCommandLine.trimmingCharacters(in: .whitespacesAndNewlines), !cmd.isEmpty {
            return cmd
        }
        if let q = req?.askQuestion?.question.trimmingCharacters(in: .whitespacesAndNewlines), !q.isEmpty {
            return q
        }
        if let perm = req?.permission {
            if let desc = perm.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines), !desc.isEmpty {
                return desc
            }
            return "\(perm.action)(\(perm.target))"
        }
        if let uri = req?.filePermission?.absolutePathUri.trimmingCharacters(in: .whitespacesAndNewlines), !uri.isEmpty {
            return uri
        }
        if let mcp = req?.mcpToolName?.trimmingCharacters(in: .whitespacesAndNewlines), !mcp.isEmpty {
            return mcp
        }
        if let raw = req?.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty {
            return raw
        }
        if let cmd = step.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines), !cmd.isEmpty {
            return cmd
        }
        return nil
    }

    /// Applies hydrated title/stepCount/waiting-approval metadata from locally cached or remotely fetched steps.
    internal func applyHydratedMetadataIfNeeded(
        cascadeId: String,
        steps: [CascadeStep],
        persist: Bool
    ) {
        guard let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        var changed = false
        let nextStepCount = max(summaries[sumIdx].stepCount, CascadeStep.coveredStepExtent(in: steps))
        if nextStepCount != summaries[sumIdx].stepCount {
            summaries[sumIdx].stepCount = nextStepCount
            summaries[sumIdx].currentStepIndex = max(1, nextStepCount)
            summaries[sumIdx].totalSteps = max(summaries[sumIdx].totalSteps, nextStepCount)
            changed = true
        }
        if summaries[sumIdx].needsTitleHydration,
           (steps.first?.stepIndex ?? 0) == 0,
           let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: steps) {
            summaries[sumIdx].title = derivedTitle
            summaries[sumIdx].hasResolvedTitle = true
            hydratingCascadeIds.remove(cascadeId)
            settledEmptyTitleCascadeIds.remove(cascadeId)
            changed = true
        }
        if let derivedPreview = CascadeSummaryTitleResolver.deriveLastMessagePreview(from: steps),
           derivedPreview != summaries[sumIdx].lastMessagePreview {
            summaries[sumIdx].lastMessagePreview = derivedPreview
            changed = true
        }
        if let waitingStep = Self.latestWaitingStepInLatestTurn(
            in: steps,
            ignoringOptimisticStepIndices: unconfirmedOptimisticStepIndices(for: cascadeId)
        ) {
            stepConfirmedWaitingCascadeIds.insert(cascadeId)
            if summaries[sumIdx].status != .waiting && summaries[sumIdx].status != .blocked {
                summaries[sumIdx].status = .waiting
                changed = true
            }
            if activeRoute != .cascadeChat(cascadeId) && !summaries[sumIdx].isUnread {
                summaries[sumIdx].isUnread = true
                changed = true
            }
            if let pendingTitle = Self.extractPendingInteractionTitle(from: waitingStep),
               summaries[sumIdx].pendingInteractionTitle != pendingTitle {
                summaries[sumIdx].pendingInteractionTitle = pendingTitle
                changed = true
            }
        } else if !steps.isEmpty {
            stepConfirmedWaitingCascadeIds.remove(cascadeId)
            let terminal = CascadeStep.latestTurnTerminalStatus(in: steps)
            if (summaries[sumIdx].status == .waiting || summaries[sumIdx].status == .blocked),
               (terminal == .done || terminal == .error || terminal == .cancelled),
               let settled = terminal {
                summaries[sumIdx].status = settled
                summaries[sumIdx].pendingInteractionTitle = nil
                changed = true
            }
        }
        if changed {
            summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: summaries[sumIdx].status,
                stepCount: summaries[sumIdx].stepCount,
                isUnread: summaries[sumIdx].isUnread
            )
            if persist && !isVerificationMode {
                scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
            }
        }
    }

    internal func scheduleDebouncedHostProjectionPersist(for summary: CascadeSummary) {
        guard !isVerificationMode else { return }
        let key = Self.projectionHostKey(
            isCloud: summary.isCloud,
            instanceId: summary.originInstanceUuid,
            hostname: summary.originHostName,
            fallbackHostId: activeHost.instanceId,
            fallbackHostName: activeHost.hostname
        )
        scheduleDebouncedHostProjectionPersist(forHostKey: key)
    }

    internal func scheduleDebouncedHostProjectionPersist(forHostKey key: String) {
        guard !isVerificationMode, !key.isEmpty else { return }
        pendingPersistHostKeys.insert(key)
        preloadPersistDebounceTask?.cancel()
        preloadPersistDebounceTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard let self, !Task.isCancelled else { return }
            let keys = self.pendingPersistHostKeys
            self.pendingPersistHostKeys.removeAll()
            guard !keys.isEmpty else { return }
            await self.persistHostProjections(refreshedHostKeys: keys)
        }
    }

    /// Cancels any active background conversation preload worker without clearing cached disk data.
    public func cancelConversationPreload() {
        conversationPreloadTask?.cancel()
        conversationPreloadTask = nil
        deferredPreloadScheduleTask?.cancel()
        deferredPreloadScheduleTask = nil
        deferredPreloadPriorityCascadeIds.removeAll()
        conversationPreloadQueue.removeAll()
        hydratingCascadeIds.removeAll()
        for meta in inFlightPreloadMetaByCascadeId.values {
            meta.isTakenOver = true
        }
        inFlightPreloadMetaByCascadeId.removeAll()
        for task in inFlightPreloadTasksByCascadeId.values {
            task.cancel()
        }
        inFlightPreloadTasksByCascadeId.removeAll()
    }

    /// Prioritizes preloading a conversation as soon as its row scrolls into view in the sidebar or project list.
    public func requestPreloadForVisibleConversation(_ cascadeId: String) {
        requestPreloadForVisibleConversations([cascadeId])
    }

    /// Batches visible conversation preload requests (e.g. from scroll-idle coalescing) into a single
    /// O(N) scheduling pass instead of repeating full summary scans per visible row.
    public func requestPreloadForVisibleConversations(_ cascadeIds: [String]) {
        guard !cascadeIds.isEmpty else { return }
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard hasPairedBackend || isLiveBackendConnected else { return }

        var candidateIds: [String] = []
        candidateIds.reserveCapacity(cascadeIds.count)
        var dedup = Set<String>()
        for cascadeId in cascadeIds {
            guard !cascadeId.isEmpty,
                  !locallyCreatedEmptyCascadeIds.contains(cascadeId),
                  !(cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId)),
                  dedup.insert(cascadeId).inserted else {
                continue
            }
            candidateIds.append(cascadeId)
        }
        guard !candidateIds.isEmpty else { return }

        let targetSet = Set(candidateIds)
        var summaryById: [String: CascadeSummary] = [:]
        summaryById.reserveCapacity(candidateIds.count)
        for s in summaries where targetSet.contains(s.cascadeId) {
            summaryById[s.cascadeId] = s
            if summaryById.count == targetSet.count { break }
        }
        guard !summaryById.isEmpty else { return }

        let isCloudRelay = (activeHost.channel == .cloudRelay)
        let budget = currentNetworkBudget()
        let canWarmRelayLocalSteps = !isLowPowerModeEnabled && !isNetworkExpensiveOrConstrained
        let activeHostUuid = activeHost.instanceId
        let cloudIndex = makeSummaryCloudLookupIndex()
        var localOnlineMemo: [String: Bool] = [:]

        func isLocalOnlineCached(instanceId: String?, hostname: String?) -> Bool {
            let key = "\(instanceId ?? "")|\(hostname ?? "")"
            if let cached = localOnlineMemo[key] { return cached }
            let online = isLocalHostOnline(instanceId: instanceId, hostname: hostname)
            localOnlineMemo[key] = online
            return online
        }

        var eligibleIds: [String] = []
        eligibleIds.reserveCapacity(candidateIds.count)
        for cascadeId in candidateIds {
            guard let summary = summaryById[cascadeId] else { continue }
            if isCloudRelay {
                guard !cloudIndex.isSummaryCloudRuntime(summary) else { continue }
                guard isLocalOnlineCached(
                    instanceId: summary.originInstanceUuid,
                    hostname: summary.originHostName
                ) else { continue }
                if !budget.allowBackgroundPreload {
                    guard summary.stepCount <= Self.maxCloudRelayPreloadStepCount else { continue }
                }
                let isActiveHostLocal = summary.originInstanceUuid == nil || summary.originInstanceUuid == activeHostUuid
                if !canWarmRelayLocalSteps && (!summary.needsTitleHydration || !isActiveHostLocal) {
                    continue
                }
            }
            let existingSteps = stepsByCascadeId[cascadeId] ?? []
            let hasUpToDateCachedSteps = !existingSteps.isEmpty
                && (summary.stepCount <= 0 || CascadeStep.coveredStepExtent(in: existingSteps) >= summary.stepCount)
            if (!summary.needsTitleHydration || settledEmptyTitleCascadeIds.contains(cascadeId)) && hasUpToDateCachedSteps {
                continue
            }
            eligibleIds.append(cascadeId)
        }
        guard !eligibleIds.isEmpty else { return }
        scheduleConversationPreload(priorityCascadeIds: eligibleIds)
    }

    internal func scheduleDeferredConversationPreload(
        until targetDate: Date,
        priorityCascadeIds: [String],
        expectedGeneration: UInt64
    ) {
        if !priorityCascadeIds.isEmpty {
            var merged: [String] = []
            var seen = Set<String>()
            for cid in priorityCascadeIds + deferredPreloadPriorityCascadeIds {
                guard !cid.isEmpty, seen.insert(cid).inserted else { continue }
                merged.append(cid)
                if merged.count >= 16 { break }
            }
            deferredPreloadPriorityCascadeIds = merged
        }
        let delaySeconds = max(0.01, targetDate.timeIntervalSinceNow + 0.05)
        let delayNs = UInt64(min(delaySeconds, 60.0) * 1_000_000_000.0)
        deferredPreloadScheduleTask?.cancel()
        deferredPreloadScheduleTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: delayNs)
            guard let self, !Task.isCancelled else { return }
            guard self.hostSwitchGeneration == expectedGeneration, !self.isNetworkingSuspended else { return }
            self.deferredPreloadScheduleTask = nil
            let pendingIds = self.deferredPreloadPriorityCascadeIds
            self.deferredPreloadPriorityCascadeIds.removeAll()
            self.scheduleConversationPreload(priorityCascadeIds: pendingIds)
        }
    }

    /// Schedules bounded-concurrency background preloading of top recent conversations' steps and
    /// unhydrated conversation titles so opening recent chats is instant and local histories remain
    /// readable offline without head-of-line blocking Cloud Relay on giant trajectories.
    public func scheduleConversationPreload(priorityCascadeIds: [String] = []) {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard isLiveBackendConnected || (hasPairedBackend && activeHost.isOnline) else { return }
        guard kmpEngine != nil || rpcClient != nil else { return }

        let now = Date()
        let budget = currentNetworkBudget(now: now.timeIntervalSince1970)
        guard budget.allowBackgroundPreload else { return }

        let quietUntil = max(coldStartSettlingUntil, recoveryPreloadQuietUntil)
        if now < quietUntil {
            guard !isLowPowerModeEnabled, !isThermalThrottled, !isMemoryUnderPressure else { return }
            scheduleDeferredConversationPreload(
                until: quietUntil,
                priorityCascadeIds: priorityCascadeIds,
                expectedGeneration: hostSwitchGeneration
            )
            return
        }

        guard isDeviceResourceIdleForPreload(now: now) else { return }

        var effectivePriorityCascadeIds = priorityCascadeIds
        if !deferredPreloadPriorityCascadeIds.isEmpty {
            var merged: [String] = []
            var seen = Set<String>()
            for cid in priorityCascadeIds + deferredPreloadPriorityCascadeIds where !cid.isEmpty {
                if seen.insert(cid).inserted {
                    merged.append(cid)
                }
            }
            deferredPreloadPriorityCascadeIds.removeAll()
            effectivePriorityCascadeIds = merged
        }
        deferredPreloadScheduleTask?.cancel()
        deferredPreloadScheduleTask = nil
        let priorityCascadeIds = effectivePriorityCascadeIds

        let isCloudRelay = (activeHost.channel == .cloudRelay)
        let activeHostUuid = activeHost.instanceId
        let maxBackgroundHydrateCount = isCloudRelay ? min(4, budget.maxPreloadCandidates) : 32
        let maxRecentStepPreloadCount = isCloudRelay ? budget.maxPreloadCandidates : max(budget.maxPreloadCandidates, 8)
        let collapsedIds = appearancePreferences.collapsedProjectIds
        let cloudIndex = makeSummaryCloudLookupIndex()
        let cloudHostOnline: Bool = isCloudRelay
            ? ((isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired)
            : (isLiveBackendConnected && activeHost.isOnline)
        var localOnlineMemo: [String: Bool] = [:]

        func isSummaryHostOnlineCached(_ s: CascadeSummary, isCloud: Bool) -> Bool {
            guard hasPairedBackend else { return true }
            if isCloud { return cloudHostOnline }
            let key = "\(s.originInstanceUuid ?? "")|\(s.originHostName ?? "")"
            if let cached = localOnlineMemo[key] { return cached }
            let online = isLocalHostOnline(instanceId: s.originInstanceUuid, hostname: s.originHostName)
            localOnlineMemo[key] = online
            return online
        }

        func isRelayPreloadEligible(_ s: CascadeSummary, isCloud: Bool) -> Bool {
            guard !s.isArchived else { return false }
            guard isCloudRelay else { return true }
            // Never open speculative background Cloud streams (`StreamAgentStateUpdates`): Cloud
            // conversations hydrate directly via 1-hop `aicode.clients6.google.com/GetConversation`
            // even when all paired Desktop Macs are offline.
            guard !isCloud, isSummaryHostOnlineCached(s, isCloud: false) else { return false }
            // Large conversations are no longer blanket-skipped by stepCount > 120; they preload
            // a strictly bounded recent tail governed by `budget.perPreloadMaxBytes` & 1-min cap.
            if budget.allowBackgroundPreload {
                return true
            }
            guard s.needsTitleHydration else { return false }
            return s.originInstanceUuid == nil || s.originInstanceUuid == activeHostUuid
        }

        func isP1HighPriority(_ s: CascadeSummary) -> Bool {
            s.status == .waiting
                || s.status == .blocked
                || (s.isUnread && (s.status == .done || s.status == .unspecified || s.status == .error))
        }

        func isP2Running(_ s: CascadeSummary) -> Bool {
            s.status == .inProgress || s.status == .pending
        }

        // Fast-path: if a background preload worker is already active and the caller is simply
        // bumping visible priority IDs on scroll idle, prepend only the eligible priority IDs
        // in O(K) without re-scanning and sorting the full `summaries` array.
        if conversationPreloadTask != nil && !priorityCascadeIds.isEmpty {
            let prioritySet = Set(priorityCascadeIds)
            var prioritySummaryById: [String: CascadeSummary] = [:]
            if isCloudRelay {
                prioritySummaryById.reserveCapacity(prioritySet.count)
                for s in summaries where prioritySet.contains(s.cascadeId) {
                    prioritySummaryById[s.cascadeId] = s
                    if prioritySummaryById.count == prioritySet.count { break }
                }
            }
            var acceptedPriority: [String] = []
            var seenPriority = Set<String>()
            for cid in priorityCascadeIds {
                guard !cid.isEmpty,
                      !locallyCreatedEmptyCascadeIds.contains(cid),
                      !unreadablePreloadCascadeIds.contains(cid),
                      !(cid.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cid)),
                      seenPriority.insert(cid).inserted else {
                    continue
                }
                if isCloudRelay {
                    guard let summary = prioritySummaryById[cid] else { continue }
                    let isCloud = cloudIndex.isSummaryCloudRuntime(summary)
                    guard isRelayPreloadEligible(summary, isCloud: isCloud) else { continue }
                }
                acceptedPriority.append(cid)
            }
            guard !acceptedPriority.isEmpty else { return }
            let acceptedSet = Set(acceptedPriority)
            conversationPreloadQueue.removeAll { acceptedSet.contains($0) }
            conversationPreloadQueue.insert(contentsOf: acceptedPriority, at: 0)
            return
        }

        var candidates: [String] = []
        var seen = Set<String>()

        var prioritySummaryById: [String: CascadeSummary] = [:]
        if isCloudRelay && !priorityCascadeIds.isEmpty {
            let prioritySet = Set(priorityCascadeIds)
            prioritySummaryById.reserveCapacity(prioritySet.count)
            for s in summaries where prioritySet.contains(s.cascadeId) {
                prioritySummaryById[s.cascadeId] = s
                if prioritySummaryById.count == prioritySet.count { break }
            }
        }

        func appendCandidate(_ cid: String, alreadyVerified: Bool = false) {
            guard !cid.isEmpty,
                  !locallyCreatedEmptyCascadeIds.contains(cid),
                  !unreadablePreloadCascadeIds.contains(cid),
                  !(cid.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cid)),
                  seen.insert(cid).inserted else {
                return
            }
            if isCloudRelay && !alreadyVerified {
                guard let summary = prioritySummaryById[cid] else { return }
                let isCloud = cloudIndex.isSummaryCloudRuntime(summary)
                guard isRelayPreloadEligible(summary, isCloud: isCloud) else {
                    return
                }
            }
            candidates.append(cid)
        }

        for cid in priorityCascadeIds {
            appendCandidate(cid)
        }

        // Single pass over `summaries` to classify P1 (Waiting / Completed+Unread / Failed+Unread),
        // P2 (Running), P3 (visible / unresolved titles), and P4 (recent read).
        var p1HighPriority: [CascadeSummary] = []
        var p2Running: [CascadeSummary] = []
        var unresolvedExpandedIds: [String] = []
        var unresolvedCollapsedIds: [String] = []
        var recentExpanded: [CascadeSummary] = []
        var recentCollapsed: [CascadeSummary] = []

        for s in summaries {
            guard !s.isArchived else { continue }
            let isCloud = cloudIndex.isSummaryCloudRuntime(s)
            guard isSummaryHostOnlineCached(s, isCloud: isCloud) else { continue }
            let isCollapsed = collapsedIds.contains(s.projectSlug)

            if isRelayPreloadEligible(s, isCloud: isCloud) {
                if isP1HighPriority(s) {
                    p1HighPriority.append(s)
                } else if isP2Running(s) && s.cascadeId != activeCascadeId {
                    p2Running.append(s)
                }
            }

            if s.needsTitleHydration && !settledEmptyTitleCascadeIds.contains(s.cascadeId) {
                if !isCollapsed {
                    if unresolvedExpandedIds.count < maxBackgroundHydrateCount
                        && isRelayPreloadEligible(s, isCloud: isCloud) {
                        unresolvedExpandedIds.append(s.cascadeId)
                    }
                } else if !isCloudRelay && unresolvedCollapsedIds.count < maxBackgroundHydrateCount {
                    unresolvedCollapsedIds.append(s.cascadeId)
                }
            }

            if maxRecentStepPreloadCount > 0
                && (stepsByCascadeId[s.cascadeId] ?? []).isEmpty
                && isRelayPreloadEligible(s, isCloud: isCloud) {
                if !isCollapsed {
                    recentExpanded.append(s)
                } else if isCloudRelay {
                    recentCollapsed.append(s)
                }
            }
        }

        // P1: WAITING / PENDING_APPROVAL, COMPLETED + UNREAD, FAILED + UNREAD
        p1HighPriority.sort { $0.updatedAt > $1.updatedAt }
        for s in p1HighPriority.prefix(maxRecentStepPreloadCount) {
            appendCandidate(s.cascadeId, alreadyVerified: true)
        }

        // P2: RUNNING (bounded summary-coalesced refresh, rate-limited by tier interval)
        p2Running.sort { $0.updatedAt > $1.updatedAt }
        for s in p2Running.prefix(maxRecentStepPreloadCount) {
            appendCandidate(s.cascadeId, alreadyVerified: true)
        }

        // P3: Unresolved titles in expanded projects
        for cid in unresolvedExpandedIds {
            appendCandidate(cid, alreadyVerified: true)
        }

        // P4: Recent read conversations when network & device are idle
        if maxRecentStepPreloadCount > 0 {
            recentExpanded.sort { $0.updatedAt > $1.updatedAt }
            for s in recentExpanded.prefix(maxRecentStepPreloadCount) {
                appendCandidate(s.cascadeId, alreadyVerified: true)
            }
            if isCloudRelay && recentExpanded.count < maxRecentStepPreloadCount {
                let remaining = maxRecentStepPreloadCount - recentExpanded.count
                recentCollapsed.sort { $0.updatedAt > $1.updatedAt }
                for s in recentCollapsed.prefix(remaining) {
                    appendCandidate(s.cascadeId, alreadyVerified: true)
                }
            }
        }

        if !isCloudRelay {
            for cid in unresolvedCollapsedIds {
                appendCandidate(cid, alreadyVerified: true)
            }
        }

        guard !candidates.isEmpty else { return }

        // Place explicit priority IDs at the very front of the queue
        let priorityAccepted = priorityCascadeIds.filter { seen.contains($0) }
        if !priorityAccepted.isEmpty {
            let prioritySet = Set(priorityAccepted)
            conversationPreloadQueue.removeAll { prioritySet.contains($0) }
            conversationPreloadQueue.insert(contentsOf: priorityAccepted, at: 0)
        }
        var queuedSet = Set(conversationPreloadQueue)
        for cid in candidates where queuedSet.insert(cid).inserted {
            conversationPreloadQueue.append(cid)
        }
        // Cap total background preload queue size so repeated sidebar refreshes never accumulate
        // dozens of unrelated sessions that contend with active Cloud Relay chat history loads.
        let maxPreloadQueueSize = isCloudRelay ? max(1, budget.maxPreloadCandidates) : max(budget.maxPreloadCandidates, 8)
        if conversationPreloadQueue.count > maxPreloadQueueSize {
            conversationPreloadQueue = Array(conversationPreloadQueue.prefix(maxPreloadQueueSize))
        }

        guard conversationPreloadTask == nil else { return }
        let maxConcurrency = (activeHost.channel == .cloudRelay)
            ? max(0, min(1, budget.relayPreloadConcurrency))
            : ((isLowPowerModeEnabled || isThermalThrottled || isMemoryUnderPressure || isNetworkExpensiveOrConstrained) ? 1 : 2)
        guard maxConcurrency > 0 else { return }
        let generation = hostSwitchGeneration

        conversationPreloadTask = Task { [weak self] in
            defer {
                if let self, self.hostSwitchGeneration == generation {
                    self.conversationPreloadTask = nil
                }
            }
            await withTaskGroup(of: Void.self) { group in
                for _ in 0..<maxConcurrency {
                    group.addTask { [weak self] in
                        while !Task.isCancelled {
                            // Yield immediately whenever foreground conversation loading, history paging, or UI interaction is active.
                            var isForegroundBusy = await MainActor.run {
                                guard let self else { return false }
                                return self.activeForegroundStepSyncCount > 0 || self.isUiBusyForPreload || self.loadingEarlierHistoryCascadeId != nil || self.earlierHistoryPageTask != nil
                            }
                            while isForegroundBusy && !Task.isCancelled {
                                try? await Task.sleep(nanoseconds: 120_000_000)
                                isForegroundBusy = await MainActor.run {
                                    guard let self else { return false }
                                    return self.activeForegroundStepSyncCount > 0 || self.isUiBusyForPreload || self.loadingEarlierHistoryCascadeId != nil || self.earlierHistoryPageTask != nil
                                }
                            }
                            if Task.isCancelled { break }

                            let nextId: String? = await MainActor.run {
                                guard let self,
                                      self.hostSwitchGeneration == generation,
                                      self.isDeviceResourceIdleForPreload(),
                                      !self.conversationPreloadQueue.isEmpty else {
                                    return nil
                                }
                                return self.conversationPreloadQueue.removeFirst()
                            }
                            guard let nextId else { break }
                            await self?.preloadSingleConversation(nextId, expectedGeneration: generation)
                        }
                    }
                }
                await group.waitForAll()
            }
        }
    }

    /// Returns true when viewing a settled, idle, large local conversation over Cloud Relay while
    /// the summary push stream is healthy. `StreamAgentStateUpdates` has no `stepOffset` on the wire
    /// and dumps the full `0..N` trajectory (10-20+ MB on long chats) on open, so defer opening it
    /// until the user sends or `JetboxSubscribeToSummaries` pushes new activity.
    internal func shouldDeferIdleLargeRelayLiveStream(
        cascadeId: String,
        summary: CascadeSummary?,
        isCloud: Bool
    ) -> Bool {
        guard !isCloud,
              activeHost.channel == .cloudRelay,
              isSummaryStreamHealthy,
              let summary else {
            return false
        }
        let existingSteps = stepsByCascadeId[cascadeId] ?? []
        guard !existingSteps.isEmpty else { return false }
        let coveredExtent = CascadeStep.coveredStepExtent(in: existingSteps.filter { !$0.isOptimisticLocal })
        let knownCount = max(summary.stepCount, coveredExtent)
        guard knownCount >= 200, summary.stepCount <= coveredExtent else {
            return false
        }
        let summaryIsActive = summary.status == .inProgress
            || summary.status == .pending
            || summary.status == .waiting
            || summary.status == .blocked
        if summaryIsActive { return false }
        if let until = optimisticActiveUntilByCascadeId[cascadeId], until > Date() {
            return false
        }
        if isAwaitingUserTurn(for: cascadeId) { return false }
        if existingSteps.contains(where: {
            $0.isQueuedInOutbox
                || $0.status == .inProgress
                || $0.status == .pending
                || $0.status == .waiting
                || $0.status == .blocked
        }) { return false }
        if !(pendingSubagentWaitingStepsByCascadeId[cascadeId] ?? []).isEmpty { return false }
        return true
    }

    internal func preloadSingleConversation(_ cascadeId: String, expectedGeneration: UInt64) async {
        guard hostSwitchGeneration == expectedGeneration,
              isDeviceResourceIdleForPreload(),
              !unreadablePreloadCascadeIds.contains(cascadeId) else {
            return
        }
        guard let summary = summaries.first(where: { $0.cascadeId == cascadeId }), !summary.isArchived else { return }
        guard isSummaryHostOnline(summary) else { return }

        let now = Date()
        let budget = currentNetworkBudget(now: now.timeIntervalSince1970)
        guard budget.allowBackgroundPreload else { return }

        let isCompletedOrFailedUnread = summary.isUnread && (summary.status == .done || summary.status == .unspecified || summary.status == .error)
        let isRunningBackground = summary.status == .inProgress || summary.status == .pending
        let isWaitingApproval = summary.status == .waiting || summary.status == .blocked
        let completedVersionKey = "\(summary.stepCount)|\(Int64(summary.updatedAt.timeIntervalSince1970 * 1000))|\(summary.status.rawValue)"

        if isCompletedOrFailedUnread {
            if completedPreloadedVersionByCascadeId[cascadeId] == completedVersionKey {
                return
            }
        } else if isRunningBackground {
            if let lastRunning = runningPreloadLastFetchedAtByCascadeId[cascadeId],
               now.timeIntervalSince(lastRunning) < budget.runningMinRefreshIntervalSeconds {
                return
            }
            runningPreloadLastFetchedAtByCascadeId[cascadeId] = now
        } else if let prevAttempt = preloadAttemptedAtByCascadeId[cascadeId],
                  now.timeIntervalSince(prevAttempt) < 30.0 {
            return
        }
        preloadAttemptedAtByCascadeId[cascadeId] = now

        let desiredSteps: Int
        if isCompletedOrFailedUnread || isWaitingApproval {
            desiredSteps = budget.completedUnreadPreloadSteps
        } else if isRunningBackground {
            desiredSteps = budget.runningPreloadSteps
        } else {
            desiredSteps = min(budget.completedUnreadPreloadSteps, 20)
        }
        let scaledWindow = adaptiveNetworkTracker.effectiveStepWindow(
            requestedSteps: desiredSteps,
            budget: budget,
            isPreload: true
        )
        guard scaledWindow > 0,
              adaptiveNetworkTracker.canAffordPreload(stepCount: scaledWindow, budget: budget, now: now.timeIntervalSince1970) else {
            return
        }

        // 1. Check in-memory & disk cache first (zero network RPCs when already cached)
        let storeRef = projectionStore
        let existingInMem = stepsByCascadeId[cascadeId] ?? []
        if !existingInMem.isEmpty {
            applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: existingInMem, persist: true)
            let updatedNeed = summaries.first(where: { $0.cascadeId == cascadeId })?.needsTitleHydration ?? false
            if !updatedNeed && (summary.stepCount <= 0 || CascadeStep.coveredStepExtent(in: existingInMem) >= summary.stepCount) {
                return
            }
        } else {
            let diskCached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
            guard !Task.isCancelled, hostSwitchGeneration == expectedGeneration else { return }
            if !diskCached.isEmpty {
                if confirmedServerStepsByCascadeId[cascadeId] == nil {
                    confirmedServerStepsByCascadeId[cascadeId] = diskCached.filter { !$0.isQueuedInOutbox }
                }
                if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                    stepsByCascadeId[cascadeId] = diskCached
                    harvestEmbedResources(from: diskCached)
                }
                applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: diskCached, persist: true)
                let updatedNeed = summaries.first(where: { $0.cascadeId == cascadeId })?.needsTitleHydration ?? false
                if !updatedNeed && (summary.stepCount <= 0 || CascadeStep.coveredStepExtent(in: diskCached) >= summary.stepCount) {
                    return
                }
            }
        }

        // Yield back to the front of the queue if a foreground chat open started while reading disk cache.
        if activeForegroundStepSyncCount > 0 && activeStepSyncCascadeId != cascadeId {
            preloadAttemptedAtByCascadeId.removeValue(forKey: cascadeId)
            conversationPreloadQueue.removeAll { $0 == cascadeId }
            conversationPreloadQueue.insert(cascadeId, at: 0)
            return
        }

        // Pause background silent preloads during weak-network / high-EWMA-RTT VPN congestion
        // so 100% of tunnel bandwidth stays reserved for active chat and message sends.
        // Consult KMP transport telemetry first when KMP owns live traffic (avoiding stale Swift RTT).
        if let engine = kmpEngine {
            if await engine.isWeakNetworkLink() {
                return
            }
        } else if let client = rpcClient, await client.isWeakNetworkLink() {
            return
        }

        // 2. Fetch remotely with non-intrusive preload path (never touches activeCascadeId / isLoadingSteps)
        let latestSummary = summaries.first(where: { $0.cascadeId == cascadeId }) ?? summary
        let shouldMarkHydrating = latestSummary.needsTitleHydration
        if shouldMarkHydrating {
            hydratingCascadeIds.insert(cascadeId)
        }
        defer {
            hydratingCascadeIds.remove(cascadeId)
        }

        let summaryIsCloud: Bool = {
            if latestSummary.isCloud || AntigravityCloudDetector.isCloudWorkspaceURI(latestSummary.workspaceUri, cascadeId: cascadeId) {
                return true
            }
            if let matchedProj = projects.first(where: { $0.id == latestSummary.projectSlug || $0.name == latestSummary.projectSlug }),
               matchedProj.runtime == .cloud {
                return true
            }
            return false
        }()

        let engineRef = kmpEngine
        let clientRef = rpcClient
        let knownStepCount = latestSummary.stepCount
        let originUuid = latestSummary.originInstanceUuid
        let baselineSteps = confirmedServerSteps(for: cascadeId)

        let fetchTask = Task<[CascadeStep], Never> { [weak self] in
            do {
                if let engineRef {
                    return try await engineRef.preloadSteps(
                        cascadeId: cascadeId,
                        knownStepCount: knownStepCount,
                        isCloud: summaryIsCloud,
                        instanceUuidOverride: originUuid,
                        requireRemoteRefresh: shouldMarkHydrating || isRunningBackground || isCompletedOrFailedUnread
                    )
                } else if let clientRef {
                    if !summaryIsCloud && knownStepCount > scaledWindow {
                        let startIdx = max(0, knownStepCount - scaledWindow)
                        return try await clientRef.fetchBoundedHistoryPage(
                            cascadeId: cascadeId,
                            startIndex: startIdx,
                            endIndexExclusive: knownStepCount,
                            knownStepCount: knownStepCount,
                            isCloud: false,
                            instanceUuidOverride: originUuid
                        )
                    }
                    return try await clientRef.fetchAllTrajectorySteps(
                        cascadeId: cascadeId,
                        knownStepCount: knownStepCount,
                        isCloud: summaryIsCloud,
                        instanceUuidOverride: originUuid,
                        existingSteps: shouldMarkHydrating ? [] : baselineSteps,
                        isBackgroundPreload: true,
                        preferTailOnly: true
                    )
                }
            } catch {
                let isUnreadableOnHost: Bool = {
                    if ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                        return true
                    }
                    if case let AntigravityRPCError.httpError(code, _) = error, code == 500 {
                        return true
                    }
                    let desc = error.localizedDescription.lowercased()
                    return desc.contains("http 500") || desc.contains("http 404") || desc.contains("not_found")
                }()
                if isUnreadableOnHost {
                    await MainActor.run {
                        guard let self, self.hostSwitchGeneration == expectedGeneration else { return }
                        self.unreadablePreloadCascadeIds.insert(cascadeId)
                    }
                }
                return []
            }
            return []
        }
        let preloadMeta = InFlightPreloadMeta(
            hostId: originUuid ?? activeHost.instanceId,
            hostSwitchGeneration: expectedGeneration,
            knownStepCount: knownStepCount,
            startedAtMonotonicMs: OperationDeadlineBudget.defaultMonotonicClockMs()
        )
        inFlightPreloadMetaByCascadeId[cascadeId] = preloadMeta
        inFlightPreloadTasksByCascadeId[cascadeId] = fetchTask
        let remoteSteps = await fetchTask.value
        let wasPreempted = (inFlightPreloadTasksByCascadeId[cascadeId] != fetchTask) || preloadMeta.isTakenOver
        if inFlightPreloadTasksByCascadeId[cascadeId] == fetchTask {
            inFlightPreloadTasksByCascadeId.removeValue(forKey: cascadeId)
            inFlightPreloadMetaByCascadeId.removeValue(forKey: cascadeId)
        }
        if Task.isCancelled || wasPreempted || hostSwitchGeneration != expectedGeneration || isNetworkingSuspended {
            preloadAttemptedAtByCascadeId.removeValue(forKey: cascadeId)
            if isRunningBackground {
                runningPreloadLastFetchedAtByCascadeId.removeValue(forKey: cascadeId)
            }
            return
        }

        if !remoteSteps.isEmpty {
            let estimatedBytes: Int64 = remoteSteps.reduce(0) { acc, step in
                let resp = step.plannerResponse?.response.utf8.count ?? 0
                let thought = step.plannerResponse?.thinking?.utf8.count ?? 0
                let user = step.userInput?.utf8.count ?? 0
                let cmd = (step.runCommand?.outputPreview?.utf8.count ?? 0) + (step.runCommand?.commandLine.utf8.count ?? 0)
                return acc + Int64(resp + thought + user + cmd + 512)
            }
            adaptiveNetworkTracker.recordPreloadBytes(estimatedBytes)
            if isCompletedOrFailedUnread {
                completedPreloadedVersionByCascadeId[cascadeId] = completedVersionKey
            }
            let confirmedBase = confirmedServerSteps(for: cascadeId)
            let serverOnlyPreload = MessageEchoReconciler.extractConfirmedServerSteps(remoteSteps)
            let preloadSource: StepMergeSource = (serverOnlyPreload.first?.stepIndex ?? 0) == 0 ? .fullSnapshot : .tailPage
            let confirmedRemote = MessageEchoReconciler.mergeServerSteps(
                existingConfirmed: confirmedBase,
                incomingSteps: serverOnlyPreload,
                source: preloadSource,
                isSnapshotComplete: preloadSource == .fullSnapshot
            ).steps
            confirmedServerStepsByCascadeId[cascadeId] = confirmedRemote
            let mergedRemote = mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: cascadeId,
                remoteSteps: confirmedRemote,
                source: preloadSource,
                isSnapshotComplete: preloadSource == .fullSnapshot
            )
            locallyCreatedEmptyCascadeIds.remove(cascadeId)
            if (stepsByCascadeId[cascadeId] ?? []) != mergedRemote {
                stepsByCascadeId[cascadeId] = mergedRemote
                harvestEmbedResources(from: mergedRemote)
                markStepsPersistedToDisk(mergedRemote, for: cascadeId)
                enqueueSerializedStepsPersist(
                    mergedRemote,
                    for: cascadeId,
                    contentRevision: stepContentRevisionByCascadeId[cascadeId]
                )
            }
            applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: mergedRemote, persist: true)
            if let updatedSummary = summaries.first(where: { $0.cascadeId == cascadeId }) {
                if !isAwaitingUserTurn(for: cascadeId) {
                    syncedStepsMarkerByCascadeId[cascadeId] = (
                        stepCount: max(updatedSummary.stepCount, CascadeStep.coveredStepExtent(in: mergedRemote)),
                        updatedAt: updatedSummary.updatedAt
                    )
                    stepCacheValidatedAtByCascadeId[cascadeId] = Date()
                }
                if updatedSummary.needsTitleHydration {
                    settledEmptyTitleCascadeIds.insert(cascadeId)
                }
            }
        } else if shouldMarkHydrating {
            settledEmptyTitleCascadeIds.insert(cascadeId)
        }
    }

    /// Hydrates a bounded tail slice of steps for `cascadeId` on demand for Apple Watch without
    /// mutating iPhone's `activeCascadeId` or foreground loading indicators.
    /// Returns why it could not load, or `nil` once the latest messages are in memory.
    @discardableResult
    public func hydrateStepsForWatchDetail(cascadeId: String) async -> WatchDetailFailure? {
        guard !cascadeId.isEmpty,
              let summary = summaries.first(where: { $0.cascadeId == cascadeId }),
              !summary.isArchived else {
            return .temporary
        }
        let expectedGeneration = hostSwitchGeneration
        let existingInMem = stepsByCascadeId[cascadeId] ?? []
        // A message just sent from here sits past the end without anything before it being loaded.
        let confirmedInMem = confirmedServerSteps(for: cascadeId)
        if !confirmedInMem.isEmpty
            && (summary.stepCount <= 0 || CascadeStep.coveredStepExtent(in: confirmedInMem) >= summary.stepCount) {
            return nil
        }

        if existingInMem.isEmpty {
            let diskCached = await projectionStore.loadProjectedSteps(cascadeId: cascadeId)
            guard !Task.isCancelled, hostSwitchGeneration == expectedGeneration else { return .temporary }
            if !diskCached.isEmpty {
                if confirmedServerStepsByCascadeId[cascadeId] == nil {
                    confirmedServerStepsByCascadeId[cascadeId] = diskCached.filter { !$0.isQueuedInOutbox }
                }
                if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                    stepsByCascadeId[cascadeId] = diskCached
                    harvestEmbedResources(from: diskCached)
                }
                let confirmedOnDisk = MessageEchoReconciler.extractConfirmedServerSteps(diskCached)
                if summary.stepCount <= 0 || CascadeStep.coveredStepExtent(in: confirmedOnDisk) >= summary.stepCount {
                    return nil
                }
            }
        }

        guard !isVerificationMode else { return nil }
        if let blocked = await prepareWatchRead(of: summary) { return blocked }
        guard !Task.isCancelled, hostSwitchGeneration == expectedGeneration else { return .temporary }

        let summaryIsCloud = summary.isCloud
            || AntigravityCloudDetector.isCloudWorkspaceURI(summary.workspaceUri, cascadeId: cascadeId)
        let knownStepCount = summary.stepCount
        let originUuid = summary.originInstanceUuid
        let baselineSteps = confirmedServerSteps(for: cascadeId)
        let tailWindow = 20

        let remoteSteps: [CascadeStep]
        do {
            if let engineRef = kmpEngine {
                remoteSteps = try await engineRef.refreshLatestSteps(
                    cascadeId: cascadeId,
                    knownStepCount: knownStepCount,
                    isCloud: summaryIsCloud,
                    instanceUuidOverride: originUuid
                )
            } else if let clientRef = rpcClient {
                if !summaryIsCloud && knownStepCount > tailWindow {
                    let startIdx = max(0, knownStepCount - tailWindow)
                    remoteSteps = try await clientRef.fetchBoundedHistoryPage(
                        cascadeId: cascadeId,
                        startIndex: startIdx,
                        endIndexExclusive: knownStepCount,
                        knownStepCount: knownStepCount,
                        isCloud: false,
                        instanceUuidOverride: originUuid
                    )
                } else {
                    remoteSteps = try await clientRef.fetchAllTrajectorySteps(
                        cascadeId: cascadeId,
                        knownStepCount: knownStepCount,
                        isCloud: summaryIsCloud,
                        instanceUuidOverride: originUuid,
                        existingSteps: baselineSteps,
                        isBackgroundPreload: false,
                        preferTailOnly: true
                    )
                }
            } else {
                remoteSteps = []
            }
        } catch {
            recordConnectionDiagnostic(code: "watch-detail", detail: "error=\(DrawerRefreshJournal.failure(error))")
            return WatchDetailFailure(error)
        }

        guard !Task.isCancelled, hostSwitchGeneration == expectedGeneration else { return .temporary }
        guard !remoteSteps.isEmpty else { return knownStepCount > 0 ? .temporary : nil }
        let serverOnly = MessageEchoReconciler.extractConfirmedServerSteps(remoteSteps)
        let source: StepMergeSource = (serverOnly.first?.stepIndex ?? 0) == 0 ? .fullSnapshot : .tailPage
        let confirmedRemote = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed: confirmedServerSteps(for: cascadeId),
            incomingSteps: serverOnly,
            source: source,
            isSnapshotComplete: source == .fullSnapshot
        ).steps
        confirmedServerStepsByCascadeId[cascadeId] = confirmedRemote
        let mergedRemote = mergeRemoteStepsPreservingOptimisticTurn(
            cascadeId: cascadeId,
            remoteSteps: confirmedRemote,
            source: source,
            isSnapshotComplete: source == .fullSnapshot
        )
        locallyCreatedEmptyCascadeIds.remove(cascadeId)
        if (stepsByCascadeId[cascadeId] ?? []) != mergedRemote {
            stepsByCascadeId[cascadeId] = mergedRemote
            harvestEmbedResources(from: mergedRemote)
            markStepsPersistedToDisk(mergedRemote, for: cascadeId)
            enqueueSerializedStepsPersist(
                mergedRemote,
                for: cascadeId,
                contentRevision: stepContentRevisionByCascadeId[cascadeId]
            )
        }
        applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: mergedRemote, persist: true)
        return nil
    }
}
