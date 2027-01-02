package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.StepInterval as ModelStepInterval
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.LastConsumerGracePolicy
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.ReadExecutionOptions
import dev.antigravity.shared.protocol.ReadRequestCoordinator
import dev.antigravity.shared.protocol.ReadRequestPriority
import dev.antigravity.shared.protocol.ReadRequestStrength
import dev.antigravity.shared.protocol.ReadTtlPolicy
import dev.antigravity.shared.protocol.ReadWaiterTimeoutException
import dev.antigravity.shared.protocol.ScheduledTaskDescriptor
import dev.antigravity.shared.protocol.SchedulerRejectedException
import dev.antigravity.shared.protocol.SchedulerTaskIntent
import dev.antigravity.shared.protocol.StepInterval as ProtocolStepInterval
import dev.antigravity.shared.protocol.StepRangeScopeKey
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.Throws
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource

/** Web chat widens only across complete bands already known to contain no visible messages. */
public object ChatViewportHistory {
    public fun expansion(windowSize: Int, hiddenAtEdge: Int): Int {
        val batch = (windowSize / 2).coerceIn(15, 50)
        var count = batch
        while (count < batch * 8 && count <= minOf(windowSize, hiddenAtEdge)) count *= 2
        return count
    }

    public fun processOnlyPrefix(steps: List<CascadeStep>, before: Int, remaining: Int): Int? {
        val start = steps.firstOrNull()?.stepIndex ?: return null
        if (start <= 0 || start >= before || before - start > remaining - 5 || steps.size < before - start) return null
        for (offset in 0 until before - start) {
            val step = steps[offset]
            if (step.stepIndex != start + offset || step.isWaitingForUser || CascadeStep.hasReadableBodyStep(step)) return null
        }
        return start
    }

    public fun olderPageSize(steps: List<CascadeStep>, before: Int, fallback: Int): Int =
        olderPageSize(steps = steps, cachedRangeSteps = emptyList(), before = before, fallback = fallback)

    /**
     * Widens bounded page requests across a contiguous process-only leading edge, walking through
     * any contiguous prefetched range-cache prefix `[before, oldestLoaded)` before continuing into
     * loaded [steps]. Stops strictly at the first gap, waiting step, readable body step, or 200 cap.
     */
    public fun olderPageSize(
        steps: List<CascadeStep>,
        cachedRangeSteps: List<CascadeStep>,
        before: Int,
        fallback: Int,
    ): Int {
        if (before < 0) return fallback
        val oldestLoaded = steps.firstOrNull()?.stepIndex
        if (oldestLoaded == before) {
            var hidden = 0
            for (step in steps) {
                if (hidden == 200 || step.stepIndex != before + hidden ||
                    step.isWaitingForUser || CascadeStep.hasReadableBodyStep(step)
                ) break
                hidden++
            }
            return expansion(steps.size, hidden)
        }
        if (oldestLoaded == null || before >= oldestLoaded || cachedRangeSteps.isEmpty()) return fallback
        val cachedByIndex = HashMap<Int, CascadeStep>(cachedRangeSteps.size)
        for (step in cachedRangeSteps) {
            if (step.stepIndex in before until oldestLoaded) {
                cachedByIndex[step.stepIndex] = step
            }
        }
        var bridgeIdx = before
        while (bridgeIdx < oldestLoaded && cachedByIndex[bridgeIdx]?.stepIndex == bridgeIdx) {
            bridgeIdx++
        }
        if (bridgeIdx != oldestLoaded) return fallback
        val contiguousCachedCount = oldestLoaded - before
        var hidden = 0
        while (hidden < 200) {
            val expectedIndex = before + hidden
            val step = if (expectedIndex < oldestLoaded) {
                cachedByIndex[expectedIndex]
            } else {
                steps.getOrNull(expectedIndex - oldestLoaded)
            } ?: break
            if (step.stepIndex != expectedIndex || step.isWaitingForUser || CascadeStep.hasReadableBodyStep(step)) {
                break
            }
            hidden++
        }
        return expansion(steps.size + contiguousCachedCount, hidden)
    }

    /**
     * True when the initially loaded bounded tail starts after step 0 (`oldest > 0`) and contains
     * only tool/thinking/process steps with no readable user prompt or assistant prose yet.
     */
    public fun needsProcessOnlyInitialBackfill(steps: List<CascadeStep>): Boolean {
        val firstIndex = steps.firstOrNull()?.stepIndex ?: return false
        if (firstIndex <= 0) return false
        return steps.none { CascadeStep.hasReadableBodyStep(it) }
    }

    /**
     * True when the constant-height top status slot should show an explicit, tappable
     * "Earlier messages" capsule while idle (short/unscrollable lists or process-only tails
     * where the user cannot scroll upward away from bottom to trigger scroll-based paging).
     */
    public fun shouldOfferExplicitLoadEarlierPill(
        hasUnloadedServerHistoryPrefix: Boolean,
        hasReadableBody: Boolean,
        visibleDisplayItemCount: Int,
        isContentScrollable: Boolean,
    ): Boolean {
        if (!hasUnloadedServerHistoryPrefix) return false
        return !hasReadableBody || !isContentScrollable || visibleDisplayItemCount <= 2
    }
}

/**
 * Deterministic action emitted by [ChatOpenScreenFillPolicy] for filling an underfilled viewport
 * on conversation open (`v2-ds-top-of-list` — "A full screen").
 * Swift twin: `ChatOpenScreenFillAction`.
 */
public enum class ChatOpenScreenFillAction {
    /** Wait for initial layout/scrollability measurement, connection, or an in-flight load. */
    WAIT,

    /** Reveal hidden local display items already on the device (0 network, does not spend remote budget). */
    REVEAL_LOCAL,

    /** Reveal contiguous prefetched steps already buffered in memory (0 network, does not spend remote budget). */
    REVEAL_CACHED,

    /** Fetch one bounded earlier page from the computer (spends 1 of [ChatHistoryPagingConstants.MAX_OPEN_FILL_PAGES]). */
    FETCH_REMOTE_PAGE,

    /** Done for this conversation open; subsequent live updates must not restart open-fill. */
    SETTLE,
}

public data class ChatOpenScreenFillInput(
    public val hasRenderedItems: Boolean,
    public val hasSettledInitialScroll: Boolean,
    public val hasMeasuredScrollability: Boolean,
    public val isContentScrollable: Boolean,
    public val isPinnedToBottom: Boolean,
    public val isUserDragging: Boolean,
    public val hiddenLocalPrefixCount: Int,
    public val bufferedCachedSteps: Int,
    public val hasUnloadedServerHistoryPrefix: Boolean,
    public val oldestLoadedStepIndex: Int,
    public val isInitialStepsLoading: Boolean,
    public val isAwaitingHistoricalPrefix: Boolean,
    public val isConnecting: Boolean,
    public val isRemoteLoadInFlight: Boolean,
    public val isLocalExpandInFlight: Boolean,
    public val isPullRefreshing: Boolean,
    public val hasFailedBoundary: Boolean,
    public val canFetchFromServer: Boolean,
    public val isVerificationMode: Boolean,
)

public data class ChatOpenScreenFillState(
    public val remotePagesFetched: Int = 0,
    public val localRevealsUsed: Int = 0,
    public val isSettled: Boolean = false,
    public val activeRemotePageBeforeStepIndex: Int? = null,
    /**
     * Oldest loaded step index at the time open-fill settled because the viewport looked full or
     * had no earlier server prefix (e.g., stale local cache `[0, 120)`). Null when settled for a
     * terminal reason (user drag/unpin, failure, offline, or 3-page cap) that must never re-arm.
     */
    public val settledAtOldestStepIndex: Int? = null,
) {
    /** True while this conversation open has not yet settled its initial screen-fill pass. */
    public val isActive: Boolean get() = !isSettled

    /**
     * True when a previously full/origin-settled open-fill state can re-arm once because a
     * disjoint fresh tail replaced the stale cached prefix (`oldestLoadedStepIndex` jumped forward).
     */
    public fun canRearmForDisjointTail(
        oldestLoadedStepIndex: Int,
        hasUnloadedServerHistoryPrefix: Boolean,
        isPinnedToBottom: Boolean,
        canFetchFromServer: Boolean,
    ): Boolean {
        if (!isSettled || !hasUnloadedServerHistoryPrefix || !isPinnedToBottom || !canFetchFromServer) {
            return false
        }
        val prevFloor = settledAtOldestStepIndex ?: return false
        return oldestLoadedStepIndex > prevFloor &&
            remotePagesFetched < ChatHistoryPagingConstants.MAX_OPEN_FILL_PAGES
    }
}

public data class ChatOpenScreenFillDecision(
    public val action: ChatOpenScreenFillAction,
    public val nextState: ChatOpenScreenFillState,
)

/**
 * Pure, deterministic state machine implementing the UE "A full screen" rule:
 * - Judges strictly by viewport scrollability (`isContentScrollable`), never by raw step count.
 * - Reveals already-stored local/cached pages first before issuing network requests.
 * - Fetches at most [ChatHistoryPagingConstants.MAX_OPEN_FILL_PAGES] (3) remote pages per open.
 * - Stops immediately on scrollability, reaching step 0, failure, offline, user scroll/drag, or zero progress.
 * - Once settled, never restarts when live messages arrive while the conversation remains open,
 *   except once within the remaining page budget when a disjoint fresh tail replaces an older
 *   cached prefix (`oldestLoadedStepIndex` jumps forward) and leaves the viewport underfilled.
 *
 * Swift twin: `ChatOpenScreenFillPolicy`.
 */
public object ChatOpenScreenFillPolicy {
    public fun step(
        state: ChatOpenScreenFillState,
        input: ChatOpenScreenFillInput,
    ): ChatOpenScreenFillDecision {
        if (state.isSettled) {
            val canRearm = state.canRearmForDisjointTail(
                oldestLoadedStepIndex = input.oldestLoadedStepIndex,
                hasUnloadedServerHistoryPrefix = input.hasUnloadedServerHistoryPrefix,
                isPinnedToBottom = input.isPinnedToBottom,
                canFetchFromServer = input.canFetchFromServer,
            )
            if (!canRearm ||
                input.isVerificationMode ||
                input.isUserDragging ||
                !input.hasRenderedItems ||
                !input.hasSettledInitialScroll ||
                !input.hasMeasuredScrollability ||
                input.isContentScrollable ||
                input.isInitialStepsLoading ||
                input.isAwaitingHistoricalPrefix ||
                input.isPullRefreshing ||
                input.hasFailedBoundary
            ) {
                return ChatOpenScreenFillDecision(ChatOpenScreenFillAction.SETTLE, state)
            }
            val rearmed = state.copy(
                isSettled = false,
                activeRemotePageBeforeStepIndex = null,
                settledAtOldestStepIndex = null,
            )
            return step(rearmed, input)
        }
        if (input.isVerificationMode) {
            return settle(state)
        }
        if (input.isUserDragging || !input.isPinnedToBottom) {
            return settle(state)
        }
        if (!input.hasRenderedItems ||
            !input.hasSettledInitialScroll ||
            !input.hasMeasuredScrollability ||
            input.isInitialStepsLoading ||
            input.isAwaitingHistoricalPrefix ||
            input.isPullRefreshing
        ) {
            return ChatOpenScreenFillDecision(ChatOpenScreenFillAction.WAIT, state)
        }
        if (input.isContentScrollable) {
            return settle(state, settledAtOldestStepIndex = input.oldestLoadedStepIndex)
        }
        if (input.isLocalExpandInFlight || input.isRemoteLoadInFlight) {
            return ChatOpenScreenFillDecision(ChatOpenScreenFillAction.WAIT, state)
        }

        val workingState = if (state.activeRemotePageBeforeStepIndex != null) {
            if (input.hasFailedBoundary || input.oldestLoadedStepIndex >= state.activeRemotePageBeforeStepIndex) {
                return settle(state)
            }
            state.copy(activeRemotePageBeforeStepIndex = null)
        } else {
            state
        }

        if (input.hiddenLocalPrefixCount > 0 &&
            workingState.localRevealsUsed < ChatHistoryPagingConstants.MAX_OPEN_FILL_LOCAL_REVEALS
        ) {
            return ChatOpenScreenFillDecision(
                action = ChatOpenScreenFillAction.REVEAL_LOCAL,
                nextState = workingState.copy(localRevealsUsed = workingState.localRevealsUsed + 1),
            )
        }
        if (input.bufferedCachedSteps > 0 &&
            workingState.localRevealsUsed < ChatHistoryPagingConstants.MAX_OPEN_FILL_LOCAL_REVEALS
        ) {
            return ChatOpenScreenFillDecision(
                action = ChatOpenScreenFillAction.REVEAL_CACHED,
                nextState = workingState.copy(localRevealsUsed = workingState.localRevealsUsed + 1),
            )
        }

        if (!input.hasUnloadedServerHistoryPrefix || input.oldestLoadedStepIndex <= 0) {
            return settle(workingState, settledAtOldestStepIndex = input.oldestLoadedStepIndex)
        }
        if (input.isConnecting && !input.canFetchFromServer) {
            return ChatOpenScreenFillDecision(ChatOpenScreenFillAction.WAIT, workingState)
        }
        if (input.hasFailedBoundary || !input.canFetchFromServer) {
            return settle(workingState)
        }
        if (workingState.remotePagesFetched >= ChatHistoryPagingConstants.MAX_OPEN_FILL_PAGES) {
            return settle(workingState)
        }

        return ChatOpenScreenFillDecision(
            action = ChatOpenScreenFillAction.FETCH_REMOTE_PAGE,
            nextState = workingState.copy(
                remotePagesFetched = workingState.remotePagesFetched + 1,
                activeRemotePageBeforeStepIndex = input.oldestLoadedStepIndex,
                settledAtOldestStepIndex = null,
            ),
        )
    }

    private fun settle(
        state: ChatOpenScreenFillState,
        settledAtOldestStepIndex: Int? = null,
    ): ChatOpenScreenFillDecision =
        ChatOpenScreenFillDecision(
            action = ChatOpenScreenFillAction.SETTLE,
            nextState = state.copy(
                isSettled = true,
                activeRemotePageBeforeStepIndex = null,
                settledAtOldestStepIndex = settledAtOldestStepIndex,
            ),
        )
}

internal object DomainMonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    fun nowMs(): Long = origin.elapsedNow().inWholeMilliseconds
}

/**
 * Shared paging, local-window reveal, and ETA-driven remote-prefetch constants.
 * Mirrored identically by iOS and Android native scroll controllers.
 */
public object ChatHistoryPagingConstants {
    /** Post-entry idle settle delay before buffering earlier history into cache. */
    public const val IDLE_PREFETCH_DELAY_MS: Long = 300L

    /** Delay threshold before showing delayed top loading for a pending local history expand. */
    public const val LOCAL_EXPAND_LOADING_DELAY_MS: Long = 150L

    /** Layout distance epsilon (pt/dp) treating the user as resting at the top history boundary. */
    public const val TOP_BOUNDARY_EPSILON_PTS: Double = 4.0

    /** Bounded step budget for bridging a collapsed process-only prefix in a single user pull. */
    public const val PROCESS_SPAN_SEARCH_BUDGET_STEPS: Int = 600

    /**
     * Longest wait for one page, the queue included: the 9s request budget starts only once the request may run.
     * After it "Loading" becomes an error with a retry instead of staying on screen.
     */
    public const val PAGE_WAIT_DEADLINE_MS: Long = 15_000L

    /** Maximum bounded follow-up pages per explicit user demand when bridging process-only steps. */
    public const val MAX_PROCESS_SPAN_FOLLOW_UP_PAGES: Int = 3

    /**
     * Maximum bounded remote pages automatically fetched on conversation open to fill an underfilled
     * viewport until it scrolls (`v2-ds-top-of-list`: "for three pages at most, once each time it is opened").
     */
    public const val MAX_OPEN_FILL_PAGES: Int = 3

    /** Safety cap on local/cache reveal iterations during a single conversation open-fill pass. */
    public const val MAX_OPEN_FILL_LOCAL_REVEALS: Int = 6

    /** Local display-item reveal chunk (strictly display items, NEVER server step count). */
    public const val DEFAULT_LOCAL_PAGE_ITEMS: Int = 60

    /** Local expansion threshold multipliers relative to viewport height `H`. */
    public const val LOCAL_SLOW_THRESHOLD_MULTIPLIER: Double = 0.75
    public const val LOCAL_NORMAL_THRESHOLD_MULTIPLIER: Double = 1.50
    public const val LOCAL_FAST_THRESHOLD_MULTIPLIER: Double = 2.50
    public const val LOCAL_FAST_THRESHOLD_MIN_MULTIPLIER: Double = 2.00
    public const val LOCAL_FAST_THRESHOLD_MAX_MULTIPLIER: Double = 3.00

    /** Remote prefetch threshold clamp bounds relative to viewport height `H`: `[0.75 * H, 4.0 * H]`. */
    public const val REMOTE_THRESHOLD_MIN_MULTIPLIER: Double = 0.75
    public const val REMOTE_THRESHOLD_MAX_MULTIPLIER: Double = 4.00

    /** Hysteresis exit multiplier (`exitThreshold = enterThreshold * 1.35`) to prevent boundary chatter. */
    public const val HYSTERESIS_EXIT_FACTOR: Double = 1.35

    /** Upward scroll velocity bands (points/dp per second toward older history). */
    public const val VELOCITY_ZERO_EPSILON_PTS_PER_SEC: Double = 1.0
    public const val VELOCITY_SLOW_MAX_PTS_PER_SEC: Double = 350.0
    public const val VELOCITY_FAST_MIN_PTS_PER_SEC: Double = 1_400.0

    /** Downward scroll velocity (toward newer messages) that triggers fast-reversal speculative cancel. */
    public const val FAST_REVERSAL_VELOCITY_PTS_PER_SEC: Double = 900.0

    /** Prep-time component defaults & safety margin (milliseconds). */
    public const val DEFAULT_DECODE_MERGE_PREP_MS: Long = 60L
    public const val DEFAULT_LAYOUT_PREP_MS: Long = 40L
    public const val SAFETY_MARGIN_MS: Long = 180L
    public const val MIN_WARM_PREP_TIME_MS: Long = 150L
    public const val MAX_WARM_PREP_TIME_MS: Long = 12_000L

    public const val MAX_LATENCY_SAMPLES_PER_BUCKET: Int = 24
    public const val MAX_LATENCY_BUCKETS: Int = 64

    /** Conservative cold-start network RTT/page-fetch defaults (ms) per `(channel, tier)`. */
    public fun coldStartNetworkLatencyMs(channel: String, tier: NetworkQualityTier): Long {
        val lower = channel.trim().lowercase()
        val isDirectLan = lower.contains("lan") || lower.contains("direct-host") || lower == "direct"
        val isDirectCloud = lower.contains("direct-cloud") || lower == "cloud"
        return when (tier) {
            NetworkQualityTier.EXCELLENT_WIFI -> when {
                isDirectLan -> 220L
                isDirectCloud -> 1_200L
                else -> 1_200L
            }
            NetworkQualityTier.NORMAL_WIFI -> when {
                isDirectLan -> 450L
                isDirectCloud -> 1_800L
                else -> 1_800L
            }
            NetworkQualityTier.CELLULAR_5G -> when {
                isDirectLan -> 700L
                isDirectCloud -> 2_200L
                else -> 2_200L
            }
            NetworkQualityTier.WEAK -> 2_200L
            NetworkQualityTier.VERY_WEAK,
            NetworkQualityTier.TEMPORARILY_UNREACHABLE -> 3_500L
        }
    }
}

// MARK: - Strict 3-Unit Separation Inputs

/**
 * Unit 1: Server absolute Step indices (NEVER mixed with display-item counts or layout row indices).
 */
public data class StepWindowMetrics(
    /** First absolute server step index currently revealed in the visible timeline (`0` = start of history). */
    public val oldestLoadedStepIndex: Int,
    /**
     * Oldest absolute server step index contiguously reachable in local range cache walking backward
     * from [oldestLoadedStepIndex], stopping immediately at the first uncached gap.
     */
    public val oldestContiguousCachedStepIndex: Int,
    /** Authoritative total step count from server summary/stream (`0` when unknown; never fabricated). */
    public val knownTotalStepCount: Int = 0,
    /** Whether earlier server steps exist before [oldestContiguousCachedStepIndex]. */
    public val hasUnloadedServerHistoryPrefix: Boolean = oldestContiguousCachedStepIndex > 0,
    /**
     * True ONLY when the earliest history boundary (`stepIndex == 0`) has been authoritatively
     * confirmed (never assumed when total is unknown or prefix is unconfirmed).
     */
    public val hasConfirmedBeginningOfHistory: Boolean =
        oldestLoadedStepIndex == 0 && !hasUnloadedServerHistoryPrefix && knownTotalStepCount > 0,
    /** Disjoint missing step intervals in the conversation timeline; any non-empty gap forbids EXHAUSTED_EARLIEST. */
    public val missingGaps: List<ModelStepInterval> = emptyList(),
    /** Whether at least one confirmed step is currently loaded in the timeline. */
    public val loadedStepsNotEmpty: Boolean = knownTotalStepCount > 0 || oldestLoadedStepIndex > 0,
) {
    /** Exact exclusive upper bound of the first uncached remote gap before the visible timeline. */
    public val nextRemoteGapEndExclusive: Int
        get() = oldestContiguousCachedStepIndex.coerceIn(0, oldestLoadedStepIndex.coerceAtLeast(0))

    /** Number of confirmed steps already buffered contiguously in range cache ahead of [oldestLoadedStepIndex]. */
    public val bufferedAheadSteps: Int
        get() = (oldestLoadedStepIndex - nextRemoteGapEndExclusive).coerceAtLeast(0)
}

/**
 * Unit 2: Local display-item window (grouped/projected items, NEVER equated 1:1 with server steps).
 */
public data class LocalDisplayWindowMetrics(
    /** Total projected display items backed by contiguous cached steps. */
    public val totalLocalDisplayItemCount: Int,
    /** Number of display items currently hidden above the unfolded visible window. */
    public val hiddenLocalPrefixItemCount: Int,
    /**
     * Estimated scroll height (pt on iOS, dp on Android) of contiguous cached-but-hidden local
     * display items, stopping at the first uncached remote gap.
     */
    public val estimatedHiddenPrefixHeightPts: Double,
) {
    public val visibleDisplayItemCount: Int
        get() = (totalLocalDisplayItemCount - hiddenLocalPrefixItemCount).coerceAtLeast(0)
}

/**
 * Unit 3: Quantized native viewport & scroll geometry signals (pt on iOS, dp on Android).
 * Velocity MUST exclude programmatic scroll, bottom-snap, overscroll bounce, and pull-to-refresh.
 */
public data class ViewportScrollSignals(
    public val viewportHeightPts: Double,
    public val distanceToLocalTopPts: Double,
    /** Smoothed upward velocity toward older messages (`> 0` scrolling older, `< 0` scrolling newer). */
    public val upwardVelocityPtsPerSec: Double,
    public val isDragging: Boolean = false,
    public val isDecelerating: Boolean = false,
    public val isProgrammaticOrBottomSnap: Boolean = false,
    public val isPullToRefreshActive: Boolean = false,
    public val isOverscrollBouncing: Boolean = false,
    public val isPinnedToBottom: Boolean = false,
    public val hasSettledInitialScroll: Boolean = true,
    /** Explicit top-boundary arrival signal (true when user has reached the top edge). */
    public val isAtTopBoundary: Boolean =
        distanceToLocalTopPts <= ChatHistoryPagingConstants.TOP_BOUNDARY_EPSILON_PTS && !isPinnedToBottom,
)

/**
 * Isolation scope key preventing cross-account, cross-host, cross-conversation, or stale-generation
 * cache/in-flight reuse.
 */
public data class ChatPagingScopeKey(
    public val accountKey: String,
    public val channel: String,
    public val hostId: String,
    public val cascadeId: String,
    public val connectionGeneration: Long = 0L,
    public val dataVersion: Long = 0L,
) {
    internal val conversationKey: String
        get() = "$accountKey|$channel|$hostId|$cascadeId"
}

/**
 * Network, power, thermal, memory, circuit-breaker, and conversation-runtime guards.
 */
public data class ChatPagingEnvironmentState(
    public val networkTier: NetworkQualityTier,
    public val adjacentPagePrefetchDepth: Int,
    public val recommendedRemotePageSteps: Int,
    public val isNetworkReachable: Boolean = true,
    public val isLowPowerMode: Boolean = false,
    public val isThermalThrottled: Boolean = false,
    public val isMemoryUnderPressure: Boolean = false,
    public val isCircuitBreakerOpen: Boolean = false,
    public val enableSpeculativePreload: Boolean = true,
    public val isCascadeStreaming: Boolean = false,
    public val isCloudSession: Boolean = false,
    public val isVerificationMode: Boolean = false,
    public val isAppInForeground: Boolean = true,
    public val isInitialStepsLoading: Boolean = false,
    public val isAwaitingHistoricalPrefix: Boolean = false,
    public val isPullRefreshing: Boolean = false,
) {
    /**
     * Effective maximum speculative lead (in remote pages) ahead of the revealed boundary:
     * - `1` on healthy `EXCELLENT_WIFI` / `NORMAL_WIFI` in foreground with speculative preload enabled.
     * - `0` on `CELLULAR_5G`, `WEAK`, `VERY_WEAK`, offline, background, low power, thermal/memory pressure,
     *   open circuit breaker, verification mode, or when speculative preload is disabled.
     */
    public val effectiveAdjacentPagePrefetchDepth: Int
        get() = if (
            !isNetworkReachable ||
            !isAppInForeground ||
            !enableSpeculativePreload ||
            isLowPowerMode ||
            isThermalThrottled ||
            isMemoryUnderPressure ||
            isCircuitBreakerOpen ||
            isVerificationMode
        ) {
            0
        } else {
            when (networkTier) {
                NetworkQualityTier.EXCELLENT_WIFI -> adjacentPagePrefetchDepth.coerceIn(0, 2)
                NetworkQualityTier.NORMAL_WIFI,
                NetworkQualityTier.CELLULAR_5G -> adjacentPagePrefetchDepth.coerceIn(0, 1)
                NetworkQualityTier.WEAK,
                NetworkQualityTier.VERY_WEAK,
                NetworkQualityTier.TEMPORARILY_UNREACHABLE -> 0
            }
        }
}

// MARK: - Trigger Sources, Plans & Top Feedback

public enum class ChatHistoryTriggerSource {
    /** Post-entry ~1.2s one-shot silent cache prefetch. */
    POST_ENTRY_IDLE,
    /** Low-frequency quantized scroll update moving toward older messages. */
    SCROLL_PROGRESS,
    /** Explicit top reach, pull past top edge, or manual Load Earlier / Retry tap. */
    EXPLICIT_TOP_OR_RETRY,
}

public enum class RemotePagingAction {
    NONE,
    /** Speculative background fetch into range cache ONLY (never dumps directly into scrolling UI). */
    PREFETCH_TO_CACHE,
    /** High-priority explicit load (cache lookup -> adopt in-flight -> fetch missing delta). */
    EXPLICIT_LOAD,
    /** Cancel active speculative prefetch waiter (preserves any shared explicit P1 consumer). */
    CANCEL_SPECULATIVE,
}

public enum class ChatHistoryTopFeedbackKind {
    NONE,
    LOADING_REMOTE,
    RETRYABLE_ERROR,
    OFFLINE_CACHED_ONLY,
    END_OF_HISTORY,
}

public data class ChatHistoryTopFeedbackState(
    public val kind: ChatHistoryTopFeedbackKind,
    public val failedBeforeStepIndex: Int? = null,
    public val errorMessage: String? = null,
)

/**
 * Unified top-of-history pagination UI phase shared across KMP, iOS, and Android.
 *
 * Strictly isolated from initial chat open (`isLoadingInitialChat` / `isLoadingSteps`)
 * and latest-message sync (`isSyncingLatestSteps`).
 */
public enum class HistoryPaginationPhase {
    /** Silent/hidden (normal scrolled-away state, silent background prefetch, or fast <=150ms local expand). */
    IDLE,
    /** User is at top and local expand exceeded [ChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS]. */
    LOADING_LOCAL_DELAYED,
    /** User is at top waiting on an active or promoted remote history page request. */
    LOADING_REMOTE,
    /** Earlier history page failed; local in-place retry preserving existing messages. */
    RETRYABLE_ERROR,
    /** Device is offline while more history exists or earliest boundary is unconfirmed. */
    OFFLINE_CACHED_ONLY,
    /** Authoritatively confirmed earliest message (`stepIndex == 0`, no gaps, no failure). */
    EXHAUSTED_EARLIEST,
}

public data class HistoryPaginationTopState(
    public val phase: HistoryPaginationPhase = HistoryPaginationPhase.IDLE,
    public val isAtTopBoundary: Boolean = false,
    public val isSilentPrefetchInFlight: Boolean = false,
    public val isRemoteLoadInFlight: Boolean = false,
    public val wasPromotedFromSilentPrefetch: Boolean = false,
    public val isLocalExpandPending: Boolean = false,
    public val localExpandStartedAtMonotonicMs: Long? = null,
    public val activeRequestRange: ModelStepInterval? = null,
    public val failedBeforeStepIndex: Int? = null,
    public val errorMessage: String? = null,
) {
    public val shouldShowTopLoading: Boolean
        get() = phase == HistoryPaginationPhase.LOADING_LOCAL_DELAYED ||
            phase == HistoryPaginationPhase.LOADING_REMOTE

    public val shouldShowRetry: Boolean
        get() = phase == HistoryPaginationPhase.RETRYABLE_ERROR

    public val shouldShowOfflineNotice: Boolean
        get() = phase == HistoryPaginationPhase.OFFLINE_CACHED_ONLY

    public val shouldShowExhaustedEarliest: Boolean
        get() = phase == HistoryPaginationPhase.EXHAUSTED_EARLIEST

    public companion object {
        public val IDLE: HistoryPaginationTopState = HistoryPaginationTopState()

        /**
         * Strict invariant check for emitting [HistoryPaginationPhase.EXHAUSTED_EARLIEST].
         *
         * Returns `true` ONLY when ALL hold:
         * - `hiddenLocalPrefixItemCount <= 0`
         * - `oldestLoadedStepIndex == 0` AND `hasConfirmedBeginningOfHistory == true`
         * - `missingGaps.isEmpty()`
         * - `failedBoundary == null`
         * - `!hasUnloadedServerHistoryPrefix`
         * - `knownTotalStepCount > 0 || (hasConfirmedBeginningOfHistory && loadedStepsNotEmpty)`
         */
        public fun canEmitExhaustedEarliest(
            steps: StepWindowMetrics,
            localWindow: LocalDisplayWindowMetrics,
            failedBoundary: ChatPagingFailureBoundary?,
        ): Boolean =
            localWindow.hiddenLocalPrefixItemCount <= 0 &&
                steps.oldestLoadedStepIndex == 0 &&
                steps.hasConfirmedBeginningOfHistory &&
                steps.missingGaps.isEmpty() &&
                failedBoundary == null &&
                !steps.hasUnloadedServerHistoryPrefix &&
                (steps.knownTotalStepCount > 0 || (steps.hasConfirmedBeginningOfHistory && steps.loadedStepsNotEmpty))

        /**
         * Returns `true` ONLY when user is at the top boundary and local expansion has been pending
         * strictly longer than [ChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS] (`> 150ms`).
         */
        public fun shouldShowDelayedLocalLoading(
            startedAtMonotonicMs: Long,
            nowMonotonicMs: Long,
            isAtTopBoundary: Boolean,
        ): Boolean = isAtTopBoundary &&
            (nowMonotonicMs - startedAtMonotonicMs) > ChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS
    }
}

public data class HistoryPrefetchPromotionResult(
    public val promoted: Boolean,
    public val cascadeId: String,
    public val activeRange: ModelStepInterval? = null,
    public val topState: HistoryPaginationTopState = HistoryPaginationTopState.IDLE,
)

public data class LocalExpandPlan(
    public val shouldExpand: Boolean,
    public val targetRevealItems: Int,
    public val triggerThresholdPts: Double,
    public val reason: String,
)

public data class RemotePrefetchPlan(
    public val action: RemotePagingAction,
    public val targetRange: ModelStepInterval? = null,
    public val priority: ReadRequestPriority = ReadRequestPriority.P3_PRELOAD,
    public val triggerSource: ChatHistoryTriggerSource,
    public val remoteThresholdPts: Double,
    public val distanceToRemoteGapPts: Double,
    public val etaToLocalBoundaryMs: Long?,
    public val etaToRemoteGapMs: Long?,
    public val prepTimeEstimateMs: Long,
    public val reason: String,
)

public data class ChatHistoryPagingDecision(
    public val localPlan: LocalExpandPlan,
    public val remotePlan: RemotePrefetchPlan,
    public val topFeedback: ChatHistoryTopFeedbackState,
    public val cancelSpeculativePrefetch: Boolean = false,
    public val cancelReason: String? = null,
    public val topState: HistoryPaginationTopState = HistoryPaginationTopState.IDLE,
)

// MARK: - Per-(Channel, Host, Tier) P90 Latency Tracker

public data class PagingLatencyBucketKey(
    public val channel: String,
    public val hostId: String,
    public val tier: NetworkQualityTier,
)

public data class PagingLatencyBucketStats(
    public val successSampleCount: Int,
    public val p90PrepTimeMs: Long,
    public val estimatedPrepTimeWithMarginMs: Long,
    public val failureCount: Long,
    public val cancelCount: Long,
    public val consecutiveFailures: Int,
    public val lastFailureAtMonotonicMs: Long?,
)

/**
 * Monotonic per-`(channel, hostId, tier)` P90 prep-latency tracker.
 *
 * Keeps success latencies (`networkMs + decodeMergeMs + layoutPrepMs`) strictly isolated from
 * failure and cancellation statistics so aborted or timed-out prefetches never corrupt ETA math.
 */
public class ChatPagingLatencyTracker(
    private val monotonicClockMs: () -> Long = DomainMonotonicClock::nowMs,
) {
    private data class BucketState(
        val successPrepMs: List<Long> = emptyList(),
        val failureCount: Long = 0L,
        val cancelCount: Long = 0L,
        val consecutiveFailures: Int = 0,
        val lastFailureAtMonotonicMs: Long? = null,
    )

    private val buckets = MutableStateFlow<Map<PagingLatencyBucketKey, BucketState>>(emptyMap())

    private fun normalizeKey(channel: String, hostId: String, tier: NetworkQualityTier): PagingLatencyBucketKey =
        PagingLatencyBucketKey(
            channel = channel.trim().lowercase().ifEmpty { "default" },
            hostId = hostId.trim().ifEmpty { "default-host" },
            tier = tier,
        )

    private fun mutateBucket(
        key: PagingLatencyBucketKey,
        transform: (BucketState) -> BucketState,
    ) {
        buckets.update { prev ->
            val current = prev[key] ?: BucketState()
            val updated = transform(current)
            val next = LinkedHashMap<PagingLatencyBucketKey, BucketState>(prev.size + 1)
            for ((k, v) in prev) {
                if (k != key) next[k] = v
            }
            next[key] = updated
            while (next.size > ChatHistoryPagingConstants.MAX_LATENCY_BUCKETS) {
                val eldest = next.keys.firstOrNull { it != key } ?: break
                next.remove(eldest)
            }
            next
        }
    }

    /** Records a successful remote history page fetch + decode/merge + layout preparation duration. */
    public fun recordSuccess(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
        networkMs: Long,
        decodeMergeMs: Long = ChatHistoryPagingConstants.DEFAULT_DECODE_MERGE_PREP_MS,
        layoutPrepMs: Long = ChatHistoryPagingConstants.DEFAULT_LAYOUT_PREP_MS,
    ) {
        val total = (networkMs.coerceAtLeast(1L) +
            decodeMergeMs.coerceAtLeast(0L) +
            layoutPrepMs.coerceAtLeast(0L))
            .coerceIn(
                ChatHistoryPagingConstants.MIN_WARM_PREP_TIME_MS,
                ChatHistoryPagingConstants.MAX_WARM_PREP_TIME_MS,
            )
        mutateBucket(normalizeKey(channel, hostId, tier)) { cur ->
            val nextSamples = if (cur.successPrepMs.size >= ChatHistoryPagingConstants.MAX_LATENCY_SAMPLES_PER_BUCKET) {
                cur.successPrepMs.drop(1) + total
            } else {
                cur.successPrepMs + total
            }
            cur.copy(
                successPrepMs = nextSamples,
                consecutiveFailures = 0,
            )
        }
    }

    /** Records a failed page request WITHOUT polluting the P90 success latency window. */
    public fun recordFailure(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
        nowMonotonicMs: Long = monotonicClockMs(),
    ) {
        mutateBucket(normalizeKey(channel, hostId, tier)) { cur ->
            cur.copy(
                failureCount = cur.failureCount + 1L,
                consecutiveFailures = cur.consecutiveFailures + 1,
                lastFailureAtMonotonicMs = nowMonotonicMs,
            )
        }
    }

    /** Records a cancelled prefetch WITHOUT polluting the P90 success latency window or failure counters. */
    public fun recordCancel(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
    ) {
        mutateBucket(normalizeKey(channel, hostId, tier)) { cur ->
            cur.copy(cancelCount = cur.cancelCount + 1L)
        }
    }

    /**
     * Returns total estimated preparation time (`P90(network + decode/merge + layout) + safetyMargin`)
     * in milliseconds, falling back to conservative per-`(channel, tier)` cold defaults when no
     * successful samples exist yet.
     */
    public fun estimatePrepTimeMs(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
    ): Long {
        val key = normalizeKey(channel, hostId, tier)
        val bucket = buckets.value[key]
        val baseP90 = if (bucket == null || bucket.successPrepMs.isEmpty()) {
            ChatHistoryPagingConstants.coldStartNetworkLatencyMs(key.channel, tier) +
                ChatHistoryPagingConstants.DEFAULT_DECODE_MERGE_PREP_MS +
                ChatHistoryPagingConstants.DEFAULT_LAYOUT_PREP_MS
        } else {
            nearestRankP90(bucket.successPrepMs)
        }
        return (baseP90 + ChatHistoryPagingConstants.SAFETY_MARGIN_MS)
            .coerceAtLeast(ChatHistoryPagingConstants.MIN_WARM_PREP_TIME_MS)
    }

    public fun bucketStats(
        channel: String,
        hostId: String,
        tier: NetworkQualityTier,
    ): PagingLatencyBucketStats {
        val key = normalizeKey(channel, hostId, tier)
        val bucket = buckets.value[key]
        val coldBase = ChatHistoryPagingConstants.coldStartNetworkLatencyMs(key.channel, tier) +
            ChatHistoryPagingConstants.DEFAULT_DECODE_MERGE_PREP_MS +
            ChatHistoryPagingConstants.DEFAULT_LAYOUT_PREP_MS
        val p90 = if (bucket == null || bucket.successPrepMs.isEmpty()) {
            coldBase
        } else {
            nearestRankP90(bucket.successPrepMs)
        }
        return PagingLatencyBucketStats(
            successSampleCount = bucket?.successPrepMs?.size ?: 0,
            p90PrepTimeMs = p90,
            estimatedPrepTimeWithMarginMs = (p90 + ChatHistoryPagingConstants.SAFETY_MARGIN_MS)
                .coerceAtLeast(ChatHistoryPagingConstants.MIN_WARM_PREP_TIME_MS),
            failureCount = bucket?.failureCount ?: 0L,
            cancelCount = bucket?.cancelCount ?: 0L,
            consecutiveFailures = bucket?.consecutiveFailures ?: 0,
            lastFailureAtMonotonicMs = bucket?.lastFailureAtMonotonicMs,
        )
    }

    public fun reset() {
        buckets.value = emptyMap()
    }

    private fun nearestRankP90(samples: List<Long>): Long {
        val sorted = samples.sorted()
        val idx = (ceil(0.90 * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}

// MARK: - Deterministic Policy & Session State

/** Per-conversation failure boundary & anti-loop state tracked by [ChatHistoryPagingPolicy]. */
public data class ChatPagingFailureBoundary(
    public val beforeStepIndex: Int,
    public val errorMessage: String,
    public val connectionGeneration: Long,
    public val dataVersion: Long,
    public val failedAtMonotonicMs: Long,
)

public data class ChatPagingSessionSnapshot(
    public val scope: ChatPagingScopeKey,
    public val hasConsumedIdlePrefetch: Boolean = false,
    public val idlePrefetchCount: Int = 0,
    public val remoteHysteresisEngaged: Boolean = false,
    public val localHysteresisEngaged: Boolean = false,
    public val awaitUserProgressBeforeNextPrefetch: Boolean = false,
    public val lastArmedGapEndExclusive: Int? = null,
    public val lastObservedDistanceToRemoteGapPts: Double? = null,
    public val inFlightRemoteRanges: List<ModelStepInterval> = emptyList(),
    public val failedBoundary: ChatPagingFailureBoundary? = null,
)

/**
 * Pure, deterministic, monotonic-clock paging & prefetch policy state machine.
 *
 * Enforces:
 * - Strict 3-unit separation (server steps vs local display items vs screen layout heights).
 * - Velocity-aware local expansion decoupled from remote loading and network reachability.
 * - ETA-driven remote prefetch threshold `clamp(v * prepTime, 0.75 * H, 4 * H)` with hysteresis
 *   and zero-velocity safety (no division by zero; idle/explicit trigger only at zero velocity).
 * - Remote prefetch allowed while `hiddenLocalPrefixItemCount > 0` when approaching the actual
 *   first remote gap (`distanceToLocalTop + estimatedHiddenPrefixHeightPts`).
 * - Max lead strictly bounded by `effectiveAdjacentPagePrefetchDepth` (`1` on healthy Wi-Fi, `0`
 *   on cellular/weak/pressure/offline/circuit-broken).
 * - Stop-no-sweep: arriving pages or list growth NEVER auto-replenish another prefetch without
 *   fresh user forward progress or explicit demand.
 * - Failed boundary pause until explicit retry, version change, or connection recovery.
 */
public class ChatHistoryPagingPolicy(
    public val latencyTracker: ChatPagingLatencyTracker = ChatPagingLatencyTracker(),
    private val monotonicClockMs: () -> Long = DomainMonotonicClock::nowMs,
) {
    private data class SessionState(
        val scope: ChatPagingScopeKey,
        val hasConsumedIdlePrefetch: Boolean = false,
        val idlePrefetchCount: Int = 0,
        val remoteHysteresisEngaged: Boolean = false,
        val localHysteresisEngaged: Boolean = false,
        val awaitUserProgressBeforeNextPrefetch: Boolean = false,
        val lastArmedGapEndExclusive: Int? = null,
        val lastObservedDistanceToRemoteGapPts: Double? = null,
        val lastKnownOldestLoadedStepIndex: Int? = null,
        val inFlightRemoteRanges: Set<ModelStepInterval> = emptySet(),
        val inFlightSpeculativeRanges: Set<ModelStepInterval> = emptySet(),
        val inFlightExplicitRanges: Set<ModelStepInterval> = emptySet(),
        val promotedInFlightRanges: Set<ModelStepInterval> = emptySet(),
        val localExpandStartedAtMonotonicMs: Long? = null,
        val localExpandAtTopBoundary: Boolean = false,
        val lastTopState: HistoryPaginationTopState = HistoryPaginationTopState.IDLE,
        val failedBoundary: ChatPagingFailureBoundary? = null,
    )

    private data class PolicyStoreState(
        val sessionsByConversation: Map<String, SessionState> = emptyMap(),
        val activeConversationKey: String? = null,
    )

    private val storeState = MutableStateFlow(PolicyStoreState())

    private fun resolveSession(
        prevSessions: Map<String, SessionState>,
        scope: ChatPagingScopeKey,
    ): Pair<SessionState, Boolean> {
        val convKey = scope.conversationKey
        val existing = prevSessions[convKey] ?: return SessionState(scope = scope) to false
        val scopeChanged = existing.scope != scope
        if (!scopeChanged) return existing to false
        val generationChanged = existing.scope.connectionGeneration != scope.connectionGeneration
        val versionChanged = existing.scope.dataVersion != scope.dataVersion
        val updated = if (generationChanged || versionChanged) {
            // Recovery (generation advance) or rollback/regenerate/new-message (version change)
            // clears failed boundary and arms fresh prefetch eligibility.
            existing.copy(
                scope = scope,
                failedBoundary = null,
                remoteHysteresisEngaged = false,
                awaitUserProgressBeforeNextPrefetch = false,
                lastArmedGapEndExclusive = null,
                inFlightRemoteRanges = emptySet(),
                inFlightSpeculativeRanges = emptySet(),
                inFlightExplicitRanges = emptySet(),
                promotedInFlightRanges = emptySet(),
                localExpandStartedAtMonotonicMs = null,
                localExpandAtTopBoundary = false,
                lastTopState = HistoryPaginationTopState.IDLE,
                hasConsumedIdlePrefetch = if (versionChanged) false else existing.hasConsumedIdlePrefetch,
                idlePrefetchCount = if (versionChanged) 0 else existing.idlePrefetchCount,
            )
        } else {
            existing.copy(scope = scope)
        }
        return updated to true
    }

    private fun putSession(
        prevSessions: Map<String, SessionState>,
        convKey: String,
        updated: SessionState,
    ): Map<String, SessionState> {
        val next = LinkedHashMap<String, SessionState>(prevSessions.size + 1)
        for ((k, v) in prevSessions) {
            if (k != convKey) next[k] = v
        }
        next[convKey] = updated
        while (next.size > MAX_TRACKED_SESSIONS) {
            val eldest = next.keys.firstOrNull { it != convKey } ?: break
            next.remove(eldest)
        }
        return next
    }

    private fun mutateSession(
        scope: ChatPagingScopeKey,
        transform: (SessionState) -> SessionState,
    ) {
        val convKey = scope.conversationKey
        storeState.update { prev ->
            val (resolved, _) = resolveSession(prev.sessionsByConversation, scope)
            val updated = transform(resolved)
            prev.copy(sessionsByConversation = putSession(prev.sessionsByConversation, convKey, updated))
        }
    }

    public fun sessionSnapshot(scope: ChatPagingScopeKey): ChatPagingSessionSnapshot? {
        val state = storeState.value.sessionsByConversation[scope.conversationKey] ?: return null
        return ChatPagingSessionSnapshot(
            scope = state.scope,
            hasConsumedIdlePrefetch = state.hasConsumedIdlePrefetch,
            idlePrefetchCount = state.idlePrefetchCount,
            remoteHysteresisEngaged = state.remoteHysteresisEngaged,
            localHysteresisEngaged = state.localHysteresisEngaged,
            awaitUserProgressBeforeNextPrefetch = state.awaitUserProgressBeforeNextPrefetch,
            lastArmedGapEndExclusive = state.lastArmedGapEndExclusive,
            lastObservedDistanceToRemoteGapPts = state.lastObservedDistanceToRemoteGapPts,
            inFlightRemoteRanges = state.inFlightRemoteRanges.toList(),
            failedBoundary = state.failedBoundary,
        )
    }

    public fun topStateSnapshot(scope: ChatPagingScopeKey): HistoryPaginationTopState =
        storeState.value.sessionsByConversation[scope.conversationKey]?.lastTopState ?: HistoryPaginationTopState.IDLE

    private fun deriveIdleOrInFlightTopState(
        session: SessionState,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        val localStart = session.localExpandStartedAtMonotonicMs
        if (localStart != null) {
            val showDelayed = HistoryPaginationTopState.shouldShowDelayedLocalLoading(
                startedAtMonotonicMs = localStart,
                nowMonotonicMs = nowMonotonicMs,
                isAtTopBoundary = session.localExpandAtTopBoundary,
            )
            return HistoryPaginationTopState(
                phase = if (showDelayed) HistoryPaginationPhase.LOADING_LOCAL_DELAYED else HistoryPaginationPhase.IDLE,
                isAtTopBoundary = session.localExpandAtTopBoundary,
                isSilentPrefetchInFlight = session.inFlightSpeculativeRanges.isNotEmpty(),
                isRemoteLoadInFlight = session.inFlightExplicitRanges.isNotEmpty(),
                wasPromotedFromSilentPrefetch = session.promotedInFlightRanges.isNotEmpty(),
                isLocalExpandPending = true,
                localExpandStartedAtMonotonicMs = localStart,
                activeRequestRange = session.inFlightExplicitRanges.firstOrNull()
                    ?: session.inFlightSpeculativeRanges.firstOrNull(),
            )
        }
        if (session.inFlightExplicitRanges.isNotEmpty()) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.LOADING_REMOTE,
                isAtTopBoundary = true,
                isSilentPrefetchInFlight = false,
                isRemoteLoadInFlight = true,
                wasPromotedFromSilentPrefetch = session.promotedInFlightRanges.isNotEmpty(),
                activeRequestRange = session.inFlightExplicitRanges.firstOrNull(),
            )
        }
        if (session.inFlightSpeculativeRanges.isNotEmpty()) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.IDLE,
                isAtTopBoundary = false,
                isSilentPrefetchInFlight = true,
                isRemoteLoadInFlight = false,
                wasPromotedFromSilentPrefetch = false,
                activeRequestRange = session.inFlightSpeculativeRanges.firstOrNull(),
            )
        }
        return HistoryPaginationTopState.IDLE
    }

    public fun onLocalExpandStarted(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Boolean = true,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        lateinit var nextTop: HistoryPaginationTopState
        mutateSession(scope) { session ->
            val updated = session.copy(
                localExpandStartedAtMonotonicMs = nowMonotonicMs,
                localExpandAtTopBoundary = isAtTopBoundary,
            )
            nextTop = deriveIdleOrInFlightTopState(updated, nowMonotonicMs)
            updated.copy(lastTopState = nextTop)
        }
        return nextTop
    }

    public fun evaluateLocalExpandDelay(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Boolean = true,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        lateinit var nextTop: HistoryPaginationTopState
        mutateSession(scope) { session ->
            if (session.localExpandStartedAtMonotonicMs == null) {
                nextTop = session.lastTopState
                session
            } else {
                val updated = session.copy(localExpandAtTopBoundary = isAtTopBoundary)
                nextTop = deriveIdleOrInFlightTopState(updated, nowMonotonicMs)
                updated.copy(lastTopState = nextTop)
            }
        }
        return nextTop
    }

    public fun onLocalExpandCompleted(
        scope: ChatPagingScopeKey,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        lateinit var nextTop: HistoryPaginationTopState
        mutateSession(scope) { session ->
            val updated = session.copy(
                localExpandStartedAtMonotonicMs = null,
                localExpandAtTopBoundary = false,
            )
            nextTop = deriveIdleOrInFlightTopState(updated, nowMonotonicMs)
            updated.copy(lastTopState = nextTop)
        }
        return nextTop
    }

    public fun onInFlightPrefetchPromoted(
        scope: ChatPagingScopeKey,
        range: ModelStepInterval,
    ): HistoryPaginationTopState {
        lateinit var nextTop: HistoryPaginationTopState
        mutateSession(scope) { session ->
            val updated = session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges + range,
                inFlightSpeculativeRanges = session.inFlightSpeculativeRanges - range,
                inFlightExplicitRanges = session.inFlightExplicitRanges + range,
                promotedInFlightRanges = session.promotedInFlightRanges + range,
                failedBoundary = if (session.failedBoundary?.beforeStepIndex == range.endIndexExclusive) {
                    null
                } else {
                    session.failedBoundary
                },
            )
            nextTop = HistoryPaginationTopState(
                phase = HistoryPaginationPhase.LOADING_REMOTE,
                isAtTopBoundary = true,
                isSilentPrefetchInFlight = false,
                isRemoteLoadInFlight = true,
                wasPromotedFromSilentPrefetch = true,
                activeRequestRange = range,
            )
            updated.copy(lastTopState = nextTop)
        }
        return nextTop
    }

    public fun onRemoteRequestStarted(scope: ChatPagingScopeKey, range: ModelStepInterval, triggerSource: ChatHistoryTriggerSource) {
        mutateSession(scope) { session ->
            val isExplicit = triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY
            val promotedMatchingSpec = if (isExplicit) {
                session.inFlightSpeculativeRanges.filter {
                    it.endIndexExclusive >= range.endIndexExclusive && it.startIndex <= range.startIndex
                }.toSet()
            } else {
                emptySet()
            }
            val base = session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges + range,
                inFlightSpeculativeRanges = if (isExplicit) {
                    session.inFlightSpeculativeRanges - promotedMatchingSpec
                } else {
                    session.inFlightSpeculativeRanges + range
                },
                inFlightExplicitRanges = if (isExplicit) {
                    session.inFlightExplicitRanges + range
                } else {
                    session.inFlightExplicitRanges
                },
                promotedInFlightRanges = if (promotedMatchingSpec.isNotEmpty()) {
                    session.promotedInFlightRanges + range
                } else {
                    session.promotedInFlightRanges
                },
                hasConsumedIdlePrefetch = session.hasConsumedIdlePrefetch ||
                    triggerSource == ChatHistoryTriggerSource.POST_ENTRY_IDLE,
                idlePrefetchCount = if (triggerSource == ChatHistoryTriggerSource.POST_ENTRY_IDLE) {
                    session.idlePrefetchCount + 1
                } else {
                    session.idlePrefetchCount
                },
            )
            val adjusted = if (!isExplicit) {
                base.copy(
                    lastArmedGapEndExclusive = range.endIndexExclusive,
                    awaitUserProgressBeforeNextPrefetch = true,
                    remoteHysteresisEngaged = true,
                )
            } else if (base.failedBoundary?.beforeStepIndex == range.endIndexExclusive) {
                // Explicit demand clears any failure lock at this boundary immediately.
                base.copy(failedBoundary = null)
            } else {
                base
            }
            adjusted.copy(lastTopState = deriveIdleOrInFlightTopState(adjusted))
        }
    }

    public fun onRemotePageArrived(
        scope: ChatPagingScopeKey,
        range: ModelStepInterval,
        networkMs: Long,
        tier: NetworkQualityTier,
        decodeMergeMs: Long = ChatHistoryPagingConstants.DEFAULT_DECODE_MERGE_PREP_MS,
        layoutPrepMs: Long = ChatHistoryPagingConstants.DEFAULT_LAYOUT_PREP_MS,
    ) {
        mutateSession(scope) { session ->
            // CRITICAL: Arriving page MUST NOT auto-replenish another prefetch without fresh user progress!
            val updated = session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges - range,
                inFlightSpeculativeRanges = session.inFlightSpeculativeRanges - range,
                inFlightExplicitRanges = session.inFlightExplicitRanges - range,
                promotedInFlightRanges = session.promotedInFlightRanges - range,
                failedBoundary = if (session.failedBoundary?.beforeStepIndex == range.endIndexExclusive) {
                    null
                } else {
                    session.failedBoundary
                },
                awaitUserProgressBeforeNextPrefetch = true,
                remoteHysteresisEngaged = true,
            )
            updated.copy(lastTopState = deriveIdleOrInFlightTopState(updated))
        }
        latencyTracker.recordSuccess(
            channel = scope.channel,
            hostId = scope.hostId,
            tier = tier,
            networkMs = networkMs,
            decodeMergeMs = decodeMergeMs,
            layoutPrepMs = layoutPrepMs,
        )
    }

    public fun onRemotePageFailed(
        scope: ChatPagingScopeKey,
        range: ModelStepInterval,
        tier: NetworkQualityTier,
        errorMessage: String,
        nowMonotonicMs: Long = monotonicClockMs(),
    ) {
        mutateSession(scope) { session ->
            val wasUserWaiting = range in session.inFlightExplicitRanges || range in session.promotedInFlightRanges
            val boundary = ChatPagingFailureBoundary(
                beforeStepIndex = range.endIndexExclusive,
                errorMessage = errorMessage,
                connectionGeneration = scope.connectionGeneration,
                dataVersion = scope.dataVersion,
                failedAtMonotonicMs = nowMonotonicMs,
            )
            val updated = session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges - range,
                inFlightSpeculativeRanges = session.inFlightSpeculativeRanges - range,
                inFlightExplicitRanges = session.inFlightExplicitRanges - range,
                promotedInFlightRanges = session.promotedInFlightRanges - range,
                failedBoundary = boundary,
                awaitUserProgressBeforeNextPrefetch = true,
            )
            val nextTop = if (wasUserWaiting && updated.inFlightExplicitRanges.isEmpty()) {
                HistoryPaginationTopState(
                    phase = HistoryPaginationPhase.RETRYABLE_ERROR,
                    isAtTopBoundary = true,
                    failedBeforeStepIndex = boundary.beforeStepIndex,
                    errorMessage = boundary.errorMessage,
                )
            } else {
                deriveIdleOrInFlightTopState(updated, nowMonotonicMs)
            }
            updated.copy(lastTopState = nextTop)
        }
        latencyTracker.recordFailure(
            channel = scope.channel,
            hostId = scope.hostId,
            tier = tier,
            nowMonotonicMs = nowMonotonicMs,
        )
    }

    public fun onRemotePageCancelled(
        scope: ChatPagingScopeKey,
        range: ModelStepInterval,
        tier: NetworkQualityTier,
    ) {
        mutateSession(scope) { session ->
            val updated = session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges - range,
                inFlightSpeculativeRanges = session.inFlightSpeculativeRanges - range,
                inFlightExplicitRanges = session.inFlightExplicitRanges - range,
                promotedInFlightRanges = session.promotedInFlightRanges - range,
                remoteHysteresisEngaged = false,
            )
            updated.copy(lastTopState = deriveIdleOrInFlightTopState(updated))
        }
        latencyTracker.recordCancel(
            channel = scope.channel,
            hostId = scope.hostId,
            tier = tier,
        )
    }

    /** Clears a paused failure boundary on explicit network recovery or manual reset. */
    public fun clearFailureBoundary(cascadeId: String) {
        storeState.update { prev ->
            if (prev.sessionsByConversation.isEmpty()) return@update prev
            val updatedMap = LinkedHashMap<String, SessionState>(prev.sessionsByConversation.size)
            for ((k, session) in prev.sessionsByConversation) {
                updatedMap[k] = if (session.scope.cascadeId == cascadeId) {
                    session.copy(
                        failedBoundary = null,
                        remoteHysteresisEngaged = false,
                        awaitUserProgressBeforeNextPrefetch = false,
                    )
                } else {
                    session
                }
            }
            prev.copy(sessionsByConversation = updatedMap)
        }
    }

    /** Resets failure boundaries across all sessions on link/reconnect recovery. */
    public fun onNetworkRecovered() {
        storeState.update { prev ->
            if (prev.sessionsByConversation.isEmpty()) return@update prev
            val updatedMap = LinkedHashMap<String, SessionState>(prev.sessionsByConversation.size)
            for ((k, session) in prev.sessionsByConversation) {
                updatedMap[k] = session.copy(
                    failedBoundary = null,
                    remoteHysteresisEngaged = false,
                )
            }
            prev.copy(sessionsByConversation = updatedMap)
        }
    }

    /**
     * Evaluates a quantized scroll, post-entry idle, or explicit top/retry event deterministically
     * using lock-free atomic CAS session updates (safe across UI thread and background dispatchers).
     */
    public fun evaluate(
        scope: ChatPagingScopeKey,
        viewport: ViewportScrollSignals,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        triggerSource: ChatHistoryTriggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): ChatHistoryPagingDecision {
        val isUserAtTop = viewport.isAtTopBoundary ||
            triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY

        val safeH = viewport.viewportHeightPts.coerceAtLeast(1.0)
        val hasValidViewport = viewport.viewportHeightPts > 0.0
        val sanitizedUpwardVelocity = if (
            viewport.isProgrammaticOrBottomSnap ||
            viewport.isPullToRefreshActive ||
            viewport.isOverscrollBouncing
        ) {
            0.0
        } else {
            viewport.upwardVelocityPtsPerSec
        }
        val effectivePositiveVelocity = if (sanitizedUpwardVelocity > ChatHistoryPagingConstants.VELOCITY_ZERO_EPSILON_PTS_PER_SEC) {
            sanitizedUpwardVelocity
        } else {
            0.0
        }

        // Compute true distances in layout space (pt/dp).
        val distanceToLocalTop = max(0.0, viewport.distanceToLocalTopPts)
        val hiddenPrefixHeight = if (localWindow.hiddenLocalPrefixItemCount > 0) {
            max(0.0, localWindow.estimatedHiddenPrefixHeightPts)
        } else {
            0.0
        }
        val distanceToRemoteGap = distanceToLocalTop + hiddenPrefixHeight

        // Prep time estimate and clamped remote prefetch threshold: clamp(v * prepTime, 0.75 * H, 4 * H).
        val prepTimeMs = latencyTracker.estimatePrepTimeMs(
            channel = scope.channel,
            hostId = scope.hostId,
            tier = env.networkTier,
        )
        val prepTimeSec = prepTimeMs.toDouble() / 1_000.0
        val rawRemoteThreshold = if (effectivePositiveVelocity > 0.0) {
            effectivePositiveVelocity * prepTimeSec
        } else {
            ChatHistoryPagingConstants.REMOTE_THRESHOLD_MIN_MULTIPLIER * safeH
        }
        val remoteThresholdPts = rawRemoteThreshold.coerceIn(
            ChatHistoryPagingConstants.REMOTE_THRESHOLD_MIN_MULTIPLIER * safeH,
            ChatHistoryPagingConstants.REMOTE_THRESHOLD_MAX_MULTIPLIER * safeH,
        )

        // Zero-velocity safety: NEVER divide by zero; ETA is null when stationary.
        val etaToLocalBoundaryMs: Long? = if (effectivePositiveVelocity > 0.0) {
            ((distanceToLocalTop / effectivePositiveVelocity) * 1_000.0).toLong().coerceAtLeast(0L)
        } else {
            null
        }
        val etaToRemoteGapMs: Long? = if (effectivePositiveVelocity > 0.0) {
            ((distanceToRemoteGap / effectivePositiveVelocity) * 1_000.0).toLong().coerceAtLeast(0L)
        } else {
            null
        }

        val remoteExitThreshold = remoteThresholdPts * ChatHistoryPagingConstants.HYSTERESIS_EXIT_FACTOR
        val isFastDownwardReversal = sanitizedUpwardVelocity <= -ChatHistoryPagingConstants.FAST_REVERSAL_VELOCITY_PTS_PER_SEC
        val convKey = scope.conversationKey

        lateinit var decision: ChatHistoryPagingDecision
        storeState.update { prev ->
            val switchedConversation = prev.activeConversationKey != null && prev.activeConversationKey != convKey
            val (baseSession, scopeChanged) = resolveSession(prev.sessionsByConversation, scope)

            // Detect forward user progress toward older messages (advancing revealed step floor OR
            // scrolling significantly closer to the remote gap). Never unlocked by list growth alone.
            val prevOldestLoaded = baseSession.lastKnownOldestLoadedStepIndex
            val revealedOlderSteps = prevOldestLoaded != null && steps.oldestLoadedStepIndex < prevOldestLoaded
            val prevDistanceToGap = baseSession.lastObservedDistanceToRemoteGapPts
            val movedCloserByScroll = effectivePositiveVelocity > 0.0 &&
                prevDistanceToGap != null &&
                distanceToRemoteGap < prevDistanceToGap - 8.0

            val nextAwaitProgress = if (revealedOlderSteps || movedCloserByScroll) {
                false
            } else {
                baseSession.awaitUserProgressBeforeNextPrefetch
            }
            val nextRemoteHysteresis = if (baseSession.remoteHysteresisEngaged && distanceToRemoteGap >= remoteExitThreshold) {
                false
            } else {
                baseSession.remoteHysteresisEngaged
            }

            val updatedBase = baseSession.copy(
                lastKnownOldestLoadedStepIndex = steps.oldestLoadedStepIndex,
                awaitUserProgressBeforeNextPrefetch = nextAwaitProgress,
                lastObservedDistanceToRemoteGapPts = distanceToRemoteGap,
                remoteHysteresisEngaged = nextRemoteHysteresis,
            )

            val shouldCancelSpeculative = !env.isAppInForeground ||
                isFastDownwardReversal ||
                switchedConversation ||
                scopeChanged
            val cancelReason = when {
                !env.isAppInForeground -> "app_backgrounded"
                switchedConversation -> "conversation_switched"
                scopeChanged -> "scope_generation_or_version_changed"
                isFastDownwardReversal -> "fast_downward_reversal"
                else -> null
            }

            // 1. Evaluate PURE-LOCAL expansion plan (NEVER blocked by offline or remote loading!).
            val (localPlan, nextLocalHysteresis) = evaluateLocalExpansion(
                localHysteresisEngaged = updatedBase.localHysteresisEngaged,
                viewport = viewport,
                localWindow = localWindow,
                safeH = safeH,
                hasValidViewport = hasValidViewport,
                effectivePositiveVelocity = effectivePositiveVelocity,
                distanceToLocalTop = distanceToLocalTop,
                triggerSource = triggerSource,
            )
            val prePromoteSession = updatedBase.copy(localHysteresisEngaged = nextLocalHysteresis)
            val promotedSession = if (
                isUserAtTop &&
                localWindow.hiddenLocalPrefixItemCount <= 0 &&
                prePromoteSession.inFlightSpeculativeRanges.isNotEmpty()
            ) {
                prePromoteSession.copy(
                    inFlightExplicitRanges = prePromoteSession.inFlightExplicitRanges + prePromoteSession.inFlightSpeculativeRanges,
                    promotedInFlightRanges = prePromoteSession.promotedInFlightRanges + prePromoteSession.inFlightSpeculativeRanges,
                    inFlightSpeculativeRanges = emptySet(),
                )
            } else {
                prePromoteSession
            }

            // 2. Evaluate REMOTE prefetch / explicit load plan.
            val remotePlan = evaluateRemotePlan(
                scope = scope,
                session = promotedSession,
                viewport = viewport,
                steps = steps,
                localWindow = localWindow,
                env = env,
                triggerSource = triggerSource,
                hasValidViewport = hasValidViewport,
                effectivePositiveVelocity = effectivePositiveVelocity,
                distanceToRemoteGap = distanceToRemoteGap,
                remoteThresholdPts = remoteThresholdPts,
                etaToLocalBoundaryMs = etaToLocalBoundaryMs,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeMs = prepTimeMs,
                shouldCancelSpeculative = shouldCancelSpeculative,
                cancelReason = cancelReason,
            )

            // 3. Compute unified top pagination state & legacy top feedback projection.
            val topState = evaluateTopState(
                session = promotedSession,
                scope = scope,
                steps = steps,
                localWindow = localWindow,
                env = env,
                remotePlan = remotePlan,
                isUserAtTop = isUserAtTop,
                nowMonotonicMs = nowMonotonicMs,
            )
            val topFeedback = evaluateTopFeedback(topState)
            val finalSession = promotedSession.copy(lastTopState = topState)

            decision = ChatHistoryPagingDecision(
                localPlan = localPlan,
                remotePlan = remotePlan,
                topFeedback = topFeedback,
                cancelSpeculativePrefetch = shouldCancelSpeculative &&
                    triggerSource != ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                cancelReason = if (shouldCancelSpeculative && triggerSource != ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY) {
                    cancelReason
                } else {
                    null
                },
                topState = topState,
            )

            PolicyStoreState(
                sessionsByConversation = putSession(prev.sessionsByConversation, convKey, finalSession),
                activeConversationKey = convKey,
            )
        }
        return decision
    }

    private fun evaluateLocalExpansion(
        localHysteresisEngaged: Boolean,
        viewport: ViewportScrollSignals,
        localWindow: LocalDisplayWindowMetrics,
        safeH: Double,
        hasValidViewport: Boolean,
        effectivePositiveVelocity: Double,
        distanceToLocalTop: Double,
        triggerSource: ChatHistoryTriggerSource,
    ): Pair<LocalExpandPlan, Boolean> {
        if (localWindow.hiddenLocalPrefixItemCount <= 0) {
            return LocalExpandPlan(
                shouldExpand = false,
                targetRevealItems = 0,
                triggerThresholdPts = 0.0,
                reason = "no_hidden_local_prefix",
            ) to false
        }
        val revealCount = min(ChatHistoryPagingConstants.DEFAULT_LOCAL_PAGE_ITEMS, localWindow.hiddenLocalPrefixItemCount)
        if (triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY) {
            return LocalExpandPlan(
                shouldExpand = true,
                targetRevealItems = revealCount,
                triggerThresholdPts = ChatHistoryPagingConstants.LOCAL_SLOW_THRESHOLD_MULTIPLIER * safeH,
                reason = "explicit_top_expand_local",
            ) to localHysteresisEngaged
        }
        if (triggerSource == ChatHistoryTriggerSource.POST_ENTRY_IDLE ||
            !hasValidViewport ||
            !viewport.hasSettledInitialScroll ||
            viewport.isProgrammaticOrBottomSnap ||
            viewport.isPullToRefreshActive ||
            viewport.isOverscrollBouncing ||
            viewport.isPinnedToBottom
        ) {
            return LocalExpandPlan(
                shouldExpand = false,
                targetRevealItems = 0,
                triggerThresholdPts = ChatHistoryPagingConstants.LOCAL_SLOW_THRESHOLD_MULTIPLIER * safeH,
                reason = "local_scroll_guard_suppressed",
            ) to localHysteresisEngaged
        }
        val localThreshold = when {
            effectivePositiveVelocity >= ChatHistoryPagingConstants.VELOCITY_FAST_MIN_PTS_PER_SEC ->
                (ChatHistoryPagingConstants.LOCAL_FAST_THRESHOLD_MULTIPLIER * safeH).coerceIn(
                    ChatHistoryPagingConstants.LOCAL_FAST_THRESHOLD_MIN_MULTIPLIER * safeH,
                    ChatHistoryPagingConstants.LOCAL_FAST_THRESHOLD_MAX_MULTIPLIER * safeH,
                )
            effectivePositiveVelocity > ChatHistoryPagingConstants.VELOCITY_SLOW_MAX_PTS_PER_SEC ->
                ChatHistoryPagingConstants.LOCAL_NORMAL_THRESHOLD_MULTIPLIER * safeH
            else ->
                ChatHistoryPagingConstants.LOCAL_SLOW_THRESHOLD_MULTIPLIER * safeH
        }
        val localExitThreshold = localThreshold * ChatHistoryPagingConstants.HYSTERESIS_EXIT_FACTOR
        val nextHysteresis = if (localHysteresisEngaged && distanceToLocalTop >= localExitThreshold) {
            false
        } else {
            localHysteresisEngaged
        }

        val allowExpand = (effectivePositiveVelocity > 0.0 || viewport.isDragging) &&
            distanceToLocalTop <= localThreshold
        if (allowExpand) {
            return LocalExpandPlan(
                shouldExpand = true,
                targetRevealItems = revealCount,
                triggerThresholdPts = localThreshold,
                reason = "scroll_within_local_threshold",
            ) to true
        }
        return LocalExpandPlan(
            shouldExpand = false,
            targetRevealItems = 0,
            triggerThresholdPts = localThreshold,
            reason = "above_local_threshold",
        ) to nextHysteresis
    }

    private fun evaluateRemotePlan(
        scope: ChatPagingScopeKey,
        session: SessionState,
        viewport: ViewportScrollSignals,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        triggerSource: ChatHistoryTriggerSource,
        hasValidViewport: Boolean,
        effectivePositiveVelocity: Double,
        distanceToRemoteGap: Double,
        remoteThresholdPts: Double,
        etaToLocalBoundaryMs: Long?,
        etaToRemoteGapMs: Long?,
        prepTimeMs: Long,
        shouldCancelSpeculative: Boolean,
        cancelReason: String?,
    ): RemotePrefetchPlan {
        fun none(reason: String): RemotePrefetchPlan = RemotePrefetchPlan(
            action = RemotePagingAction.NONE,
            targetRange = null,
            priority = if (triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY) {
                ReadRequestPriority.P1_ACTIVE_CHAT
            } else {
                ReadRequestPriority.P3_PRELOAD
            },
            triggerSource = triggerSource,
            remoteThresholdPts = remoteThresholdPts,
            distanceToRemoteGapPts = distanceToRemoteGap,
            etaToLocalBoundaryMs = etaToLocalBoundaryMs,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = prepTimeMs,
            reason = reason,
        )

        val gapEnd = steps.nextRemoteGapEndExclusive
        val pageSteps = env.recommendedRemotePageSteps.coerceAtLeast(5)
        val hasMoreRemote = steps.hasUnloadedServerHistoryPrefix && gapEnd > 0

        if (!hasMoreRemote) {
            return none("end_of_history")
        }

        val targetStart = (gapEnd - pageSteps).coerceAtLeast(0)
        val targetRange = ModelStepInterval(startIndex = targetStart, endIndexExclusive = gapEnd)

        // Explicit top reach / manual retry: works online even when speculative prefetch depth == 0.
        if (triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY) {
            if (!env.isNetworkReachable) {
                return none("offline")
            }
            if (env.isPullRefreshing) {
                return none("pull_refreshing")
            }
            // If user still has hidden local items buffered, reveal local first unless already at the gap.
            if (localWindow.hiddenLocalPrefixItemCount > 0 && steps.bufferedAheadSteps > 0) {
                return none("local_buffer_available_for_explicit_reveal")
            }
            return RemotePrefetchPlan(
                action = RemotePagingAction.EXPLICIT_LOAD,
                targetRange = targetRange,
                priority = ReadRequestPriority.P1_ACTIVE_CHAT,
                triggerSource = triggerSource,
                remoteThresholdPts = remoteThresholdPts,
                distanceToRemoteGapPts = distanceToRemoteGap,
                etaToLocalBoundaryMs = etaToLocalBoundaryMs,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = prepTimeMs,
                reason = "explicit_top_or_manual_retry",
            )
        }

        // Speculative paths: cancel immediately on fast reversal, switch, or background.
        if (shouldCancelSpeculative) {
            return RemotePrefetchPlan(
                action = RemotePagingAction.CANCEL_SPECULATIVE,
                targetRange = null,
                priority = ReadRequestPriority.P3_PRELOAD,
                triggerSource = triggerSource,
                remoteThresholdPts = remoteThresholdPts,
                distanceToRemoteGapPts = distanceToRemoteGap,
                etaToLocalBoundaryMs = etaToLocalBoundaryMs,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = prepTimeMs,
                reason = cancelReason ?: "speculative_cancelled",
            )
        }

        // Speculative depth / network / power / pressure / circuit-breaker / kill-switch gate.
        val maxLeadPages = env.effectiveAdjacentPagePrefetchDepth
        if (maxLeadPages <= 0) {
            return none("speculative_budget_zero")
        }

        // Shared guards across idle and scroll speculative triggers.
        if (!viewport.hasSettledInitialScroll) return none("initial_scroll_unsettled")
        if (env.isInitialStepsLoading || env.isAwaitingHistoricalPrefix || env.isPullRefreshing) {
            return none("initial_or_refresh_loading")
        }
        if (viewport.isProgrammaticOrBottomSnap || viewport.isPullToRefreshActive || viewport.isOverscrollBouncing) {
            return none("non_user_scroll_gesture")
        }

        // Failed boundary pause: never auto-retry until explicit retry, version change, or recovery.
        val failed = session.failedBoundary
        if (failed != null &&
            failed.beforeStepIndex == gapEnd &&
            failed.connectionGeneration == scope.connectionGeneration &&
            failed.dataVersion == scope.dataVersion
        ) {
            return none("paused_at_failed_boundary")
        }

        // Already in-flight for this gap range.
        if (session.inFlightRemoteRanges.any { it.endIndexExclusive >= gapEnd && it.startIndex <= targetStart }) {
            return none("already_in_flight")
        }

        // Max lead check: never buffer more than `maxLeadPages` (1 page) ahead of revealed boundary.
        val maxBufferedSteps = pageSteps * maxLeadPages
        if (steps.bufferedAheadSteps >= maxBufferedSteps) {
            return none("max_lead_buffered_in_cache")
        }

        if (triggerSource == ChatHistoryTriggerSource.POST_ENTRY_IDLE) {
            if (session.idlePrefetchCount >= maxLeadPages) return none("idle_prefetch_already_consumed")
            if (localWindow.hiddenLocalPrefixItemCount > 0) return none("idle_prefetch_skipped_local_hidden_prefix")
            if (env.isCascadeStreaming) return none("idle_prefetch_skipped_streaming")
            if (env.isCloudSession) return none("idle_prefetch_skipped_cloud")
            if (steps.bufferedAheadSteps >= maxBufferedSteps) return none("idle_prefetch_already_buffered")
            return RemotePrefetchPlan(
                action = RemotePagingAction.PREFETCH_TO_CACHE,
                targetRange = targetRange,
                priority = ReadRequestPriority.P3_PRELOAD,
                triggerSource = triggerSource,
                remoteThresholdPts = remoteThresholdPts,
                distanceToRemoteGapPts = distanceToRemoteGap,
                etaToLocalBoundaryMs = etaToLocalBoundaryMs,
                etaToRemoteGapMs = etaToRemoteGapMs,
                prepTimeEstimateMs = prepTimeMs,
                reason = "post_entry_idle_one_shot",
            )
        }

        // SCROLL_PROGRESS speculative prefetch:
        if (!hasValidViewport) return none("invalid_viewport_height")
        if (viewport.isPinnedToBottom) return none("pinned_to_bottom")
        // Zero-velocity safety & stop-no-sweep: stationary viewport NEVER triggers scroll prefetch.
        if (effectivePositiveVelocity <= 0.0) return none("zero_or_downward_velocity")
        // No auto-replenish after page arrival without user forward progress once lead budget is saturated
        // or when single-page lead (`maxLeadPages <= 1`) is active.
        if (session.awaitUserProgressBeforeNextPrefetch && (maxLeadPages <= 1 || steps.bufferedAheadSteps >= maxBufferedSteps)) {
            return none("awaiting_user_forward_progress")
        }
        if (session.lastArmedGapEndExclusive == gapEnd && session.remoteHysteresisEngaged) {
            return none("hysteresis_already_armed_for_gap")
        }

        val withinDistanceThreshold = distanceToRemoteGap <= maxOf(600.0, remoteThresholdPts)
        val withinEtaWindow = etaToRemoteGapMs != null && etaToRemoteGapMs <= prepTimeMs
        if (!withinDistanceThreshold && !withinEtaWindow) {
            return none("outside_remote_prefetch_threshold")
        }

        return RemotePrefetchPlan(
            action = RemotePagingAction.PREFETCH_TO_CACHE,
            targetRange = targetRange,
            priority = ReadRequestPriority.P3_PRELOAD,
            triggerSource = triggerSource,
            remoteThresholdPts = remoteThresholdPts,
            distanceToRemoteGapPts = distanceToRemoteGap,
            etaToLocalBoundaryMs = etaToLocalBoundaryMs,
            etaToRemoteGapMs = etaToRemoteGapMs,
            prepTimeEstimateMs = prepTimeMs,
            reason = if (localWindow.hiddenLocalPrefixItemCount > 0) {
                "approaching_remote_gap_through_local_prefix"
            } else {
                "approaching_remote_gap"
            },
        )
    }

    private fun evaluateTopState(
        session: SessionState,
        scope: ChatPagingScopeKey,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        remotePlan: RemotePrefetchPlan,
        isUserAtTop: Boolean,
        nowMonotonicMs: Long,
    ): HistoryPaginationTopState {
        val silentInFlight = session.inFlightSpeculativeRanges.isNotEmpty() ||
            remotePlan.action == RemotePagingAction.PREFETCH_TO_CACHE
        val silentRange = session.inFlightSpeculativeRanges.firstOrNull() ?: remotePlan.targetRange

        // 1. Pending local history expansion: <= 150ms stays IDLE (zero flicker), > 150ms at top -> LOADING_LOCAL_DELAYED.
        val localExpandStart = session.localExpandStartedAtMonotonicMs
        if (localExpandStart != null) {
            val atTopForLocal = isUserAtTop || session.localExpandAtTopBoundary
            val showDelayed = HistoryPaginationTopState.shouldShowDelayedLocalLoading(
                startedAtMonotonicMs = localExpandStart,
                nowMonotonicMs = nowMonotonicMs,
                isAtTopBoundary = atTopForLocal,
            )
            return HistoryPaginationTopState(
                phase = if (showDelayed) HistoryPaginationPhase.LOADING_LOCAL_DELAYED else HistoryPaginationPhase.IDLE,
                isAtTopBoundary = atTopForLocal,
                isSilentPrefetchInFlight = silentInFlight,
                isRemoteLoadInFlight = session.inFlightExplicitRanges.isNotEmpty(),
                wasPromotedFromSilentPrefetch = session.promotedInFlightRanges.isNotEmpty(),
                isLocalExpandPending = true,
                localExpandStartedAtMonotonicMs = localExpandStart,
                activeRequestRange = session.inFlightExplicitRanges.firstOrNull() ?: silentRange,
            )
        }

        // 2. Never show remote feedback while local hidden prefix still has items to expand immediately.
        if (localWindow.hiddenLocalPrefixItemCount > 0) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.IDLE,
                isAtTopBoundary = isUserAtTop,
                isSilentPrefetchInFlight = silentInFlight,
                isRemoteLoadInFlight = false,
                activeRequestRange = if (silentInFlight) silentRange else null,
            )
        }

        // 3. Explicit or promoted remote load in flight (or explicit load plan armed at top).
        val hasExplicitOrPromotedInFlight = session.inFlightExplicitRanges.isNotEmpty() ||
            remotePlan.action == RemotePagingAction.EXPLICIT_LOAD
        if (hasExplicitOrPromotedInFlight) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.LOADING_REMOTE,
                isAtTopBoundary = isUserAtTop || session.inFlightExplicitRanges.isNotEmpty(),
                isSilentPrefetchInFlight = false,
                isRemoteLoadInFlight = true,
                wasPromotedFromSilentPrefetch = session.promotedInFlightRanges.isNotEmpty(),
                activeRequestRange = session.inFlightExplicitRanges.firstOrNull() ?: remotePlan.targetRange,
            )
        }

        val activeFailed = session.failedBoundary?.takeIf {
            it.connectionGeneration == scope.connectionGeneration &&
                it.dataVersion == scope.dataVersion
        }
        val isConfirmedExhausted = HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps = steps,
            localWindow = localWindow,
            failedBoundary = activeFailed,
        )

        // 4. Strictly confirmed earliest message (step 0, confirmed beginning, no gaps, no failure).
        if (isConfirmedExhausted) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.EXHAUSTED_EARLIEST,
                isAtTopBoundary = isUserAtTop,
            )
        }

        // 5. Device offline while more history exists or beginning is unconfirmed.
        if (!env.isNetworkReachable) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.OFFLINE_CACHED_ONLY,
                isAtTopBoundary = isUserAtTop,
            )
        }

        // 6. Paging failure at current boundary (never falsely shows EXHAUSTED_EARLIEST).
        val gapEnd = steps.nextRemoteGapEndExclusive
        if (activeFailed != null && (activeFailed.beforeStepIndex == gapEnd || gapEnd <= 0)) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.RETRYABLE_ERROR,
                isAtTopBoundary = isUserAtTop,
                failedBeforeStepIndex = activeFailed.beforeStepIndex,
                errorMessage = activeFailed.errorMessage,
            )
        }

        // 7. Background silent prefetch while user is NOT at top: strictly silent (`phase = IDLE`).
        if (silentInFlight) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.IDLE,
                isAtTopBoundary = false,
                isSilentPrefetchInFlight = true,
                isRemoteLoadInFlight = false,
                activeRequestRange = silentRange,
            )
        }

        return HistoryPaginationTopState(
            phase = HistoryPaginationPhase.IDLE,
            isAtTopBoundary = isUserAtTop,
        )
    }

    private fun evaluateTopFeedback(topState: HistoryPaginationTopState): ChatHistoryTopFeedbackState =
        when (topState.phase) {
            HistoryPaginationPhase.LOADING_REMOTE ->
                ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.LOADING_REMOTE)
            HistoryPaginationPhase.RETRYABLE_ERROR -> ChatHistoryTopFeedbackState(
                kind = ChatHistoryTopFeedbackKind.RETRYABLE_ERROR,
                failedBeforeStepIndex = topState.failedBeforeStepIndex,
                errorMessage = topState.errorMessage,
            )
            HistoryPaginationPhase.OFFLINE_CACHED_ONLY ->
                ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.OFFLINE_CACHED_ONLY)
            HistoryPaginationPhase.EXHAUSTED_EARLIEST ->
                ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.END_OF_HISTORY)
            HistoryPaginationPhase.IDLE,
            HistoryPaginationPhase.LOADING_LOCAL_DELAYED ->
                ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.NONE)
        }

    public fun reset() {
        storeState.value = PolicyStoreState()
        latencyTracker.reset()
    }

    private companion object {
        const val MAX_TRACKED_SESSIONS: Int = 64
    }
}

// MARK: - Unified Request / Outcome & Execution Engine

public data class ChatHistoryPageRequest(
    public val cascadeId: String,
    public val beforeStepIndex: Int,
    public val pageSize: Int = 0,
    public val knownStepCount: Int = 0,
    public val isCloud: Boolean = false,
    public val instanceUuidOverride: String? = null,
    public val triggerSource: ChatHistoryTriggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
    public val applyToVisibleTimeline: Boolean = triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
    public val expectedConnectionGeneration: Long? = null,
    public val expectedDataVersion: Long? = null,
    public val operationId: String? = null,
    public val startContentRevision: Long? = null,
    public val isAuthoritativeSnapshot: Boolean = false,
)

public enum class ChatHistoryPageSource {
    RANGE_CACHE_HIT,
    COALESCED_IN_FLIGHT,
    REMOTE_FETCHED,
    SKIPPED_STALE_SCOPE,
    SKIPPED_NO_MISSING_RANGE,
    SKIPPED_POLICY_BLOCKED,
}

public data class ChatHistoryPageOutcome(
    public val cascadeId: String,
    public val requestedRange: ModelStepInterval?,
    public val fetchedRange: ModelStepInterval?,
    public val steps: List<CascadeStep>,
    public val source: ChatHistoryPageSource,
    public val appliedToVisibleTimeline: Boolean,
    public val elapsedMs: Long,
    /** Strictly the steps inside the approved requested interval (never an unverified full snapshot). */
    public val pageSteps: List<CascadeStep> = emptyList(),
    public val contentRevision: Long = 0L,
    public val historyGeneration: Long = 0L,
    public val coveredIntervals: List<ModelStepInterval> = emptyList(),
    public val missingGaps: List<ModelStepInterval> = emptyList(),
    public val wasPromotedFromSilentPrefetch: Boolean = false,
)

/**
 * Pluggable transport/store bridge used by [ChatHistoryScrollPagingEngine], enabling deterministic
 * controllable-clock unit tests without mocking full Ktor pipelines as well as direct production
 * wiring into [AntigravityCoreCoordinator].
 */
public interface ChatHistoryPagingTransport {
    @Throws(Throwable::class)
    public suspend fun currentScope(cascadeId: String, instanceUuidOverride: String?, isCloud: Boolean): ChatPagingScopeKey
    @Throws(Throwable::class)
    public suspend fun currentNetworkTier(): NetworkQualityTier
    @Throws(Throwable::class)
    public suspend fun currentEnvironmentState(cascadeId: String, isCloud: Boolean): ChatPagingEnvironmentState
    @Throws(Throwable::class)
    public suspend fun currentRecommendedPageSize(cascadeId: String): Int
    @Throws(Throwable::class)
    public suspend fun currentEstimatedBytesPerStep(cascadeId: String): Long
    public fun cachedRangeSteps(cascadeId: String): List<CascadeStep>
    public fun visibleSteps(cascadeId: String): List<CascadeStep>
    public fun recordStepsInRangeCache(cascadeId: String, steps: List<CascadeStep>)
    public fun applyMergedStepsToVisibleTimeline(
        cascadeId: String,
        mergedSteps: List<CascadeStep>,
        knownTotalStepCount: Int,
    ): List<CascadeStep>
    public fun currentContentRevision(cascadeId: String): Long = 0L
    public fun currentHistoryGeneration(cascadeId: String): Long = 0L
    public fun onExplicitLoadingStateChanged(cascadeId: String, isLoading: Boolean) {}
    public fun onPrefetchLoadingStateChanged(cascadeId: String, isPrefetching: Boolean) {}
    public fun onHistoryPaginationTopStateChanged(cascadeId: String, topState: HistoryPaginationTopState) {}

    /**
     * Commits strictly an approved earlier-history interval against the latest commit-time confirmed
     * steps using `StepWriteSemantics.EARLIER_PAGE` (zero authority outside [approvedInterval]).
     */
    public fun applyApprovedEarlierPageToVisibleTimeline(
        cascadeId: String,
        pageSteps: List<CascadeStep>,
        approvedInterval: ModelStepInterval,
        expectedHistoryGeneration: Long?,
        knownTotalStepCount: Int,
        triggerSource: ChatHistoryTriggerSource,
    ): List<CascadeStep> {
        val scoped = pageSteps.filter { approvedInterval.contains(it.stepIndex) }
        if (scoped.isEmpty()) return visibleSteps(cascadeId)
        val merged = CascadeStep.mergeStepSlicesWithSemantics(
            existing = visibleSteps(cascadeId),
            incoming = scoped,
            writeSemantics = dev.antigravity.shared.model.StepWriteSemantics.EARLIER_PAGE,
            approvedInterval = approvedInterval,
        ).steps
        val contiguous = CascadeStep.contiguousTailSegment(merged)
        val effectiveTotal = maxOf(knownTotalStepCount, CascadeStep.coveredStepExtent(contiguous))
        return applyMergedStepsToVisibleTimeline(
            cascadeId = cascadeId,
            mergedSteps = contiguous,
            knownTotalStepCount = effectiveTotal,
        )
    }

    @Throws(Throwable::class)
    public suspend fun fetchBoundedRange(
        scope: ChatPagingScopeKey,
        interval: ModelStepInterval,
        knownStepCount: Int,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        priority: ReadRequestPriority,
        graceMs: Long,
    ): List<CascadeStep>
}

/**
 * Unified single-entry paging & prefetch coordinator.
 *
 * All 3 trigger sources (`POST_ENTRY_IDLE`, `SCROLL_PROGRESS`, `EXPLICIT_TOP_OR_RETRY`) flow through
 * [requestEarlierHistoryPage], sharing:
 * - One deterministic [ChatHistoryPagingPolicy] + [ChatPagingLatencyTracker]
 * - One [ReadRequestCoordinator] interval-subtraction & in-flight coalescing table (keyed by
 *   `(account, channel, host, cascadeId, connectionGeneration, dataVersion)`)
 * - One [UnifiedTaskNetworkScheduler] so P0 interactive work & P1 explicit paging strictly outrank
 *   P3 speculative prefetch
 * - Separate speculative waiter job tracking so [cancelSpeculativePrefetch] cancels unneeded
 *   speculative waiters on fast reversal / switch / background WITHOUT cancelling a shared in-flight
 *   RPC still awaited by an explicit P1 consumer!
 * - Cache-only write for speculative prefetches (`applyToVisibleTimeline = false`) with separate
 *   controlled reveal via [revealCachedEarlierPage].
 */
public class ChatHistoryScrollPagingEngine(
    public val policy: ChatHistoryPagingPolicy = ChatHistoryPagingPolicy(),
    private val monotonicClockMs: () -> Long = DomainMonotonicClock::nowMs,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val readCoordinator: ReadRequestCoordinator = ReadRequestCoordinator(
        monotonicClockMs = monotonicClockMs,
        dispatcher = dispatcher,
    ),
    private val taskScheduler: UnifiedTaskNetworkScheduler = UnifiedTaskNetworkScheduler(
        clockMs = monotonicClockMs,
    ),
) {
    private data class InFlightHistoryOperation(
        val operationId: Long,
        val cascadeId: String,
        val scope: ChatPagingScopeKey,
        val requestedRange: ModelStepInterval,
        val missingRange: ModelStepInterval,
        val isSpeculative: Boolean,
        val callerJob: Job?,
        val promotedToUserWaiting: Boolean = false,
        val revealOnCompletion: Boolean = false,
        val onExplicitLoadingChanged: (Boolean) -> Unit,
        val onPrefetchLoadingChanged: (Boolean) -> Unit,
        val onTopStateChanged: (HistoryPaginationTopState) -> Unit,
    ) {
        val isUserWaiting: Boolean
            get() = !isSpeculative || promotedToUserWaiting

        val isSilentSpeculative: Boolean
            get() = isSpeculative && !promotedToUserWaiting
    }

    private val speculativeJobsByCascadeId = MutableStateFlow<Map<String, Set<Job>>>(emptyMap())
    private val inFlightOperationsByCascadeId = MutableStateFlow<Map<String, List<InFlightHistoryOperation>>>(emptyMap())
    private val _topStateByCascadeId = MutableStateFlow<Map<String, HistoryPaginationTopState>>(emptyMap())
    public val topStateByCascadeId: StateFlow<Map<String, HistoryPaginationTopState>> = _topStateByCascadeId.asStateFlow()
    private val nextOperationSeq = MutableStateFlow(0L)
    private val internalScope = CoroutineScope(
        SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ -> },
    )

    public fun topStateFor(cascadeId: String): HistoryPaginationTopState =
        _topStateByCascadeId.value[cascadeId] ?: HistoryPaginationTopState.IDLE

    private fun publishTopState(
        cascadeId: String,
        topState: HistoryPaginationTopState,
        transportCallback: ((HistoryPaginationTopState) -> Unit)? = null,
    ) {
        if (cascadeId.isBlank()) return
        _topStateByCascadeId.update { prev ->
            val current = prev[cascadeId] ?: HistoryPaginationTopState.IDLE
            if (current == topState) {
                prev
            } else if (topState == HistoryPaginationTopState.IDLE) {
                prev - cascadeId
            } else {
                prev + (cascadeId to topState)
            }
        }
        transportCallback?.invoke(topState)
    }

    /**
     * Publishes the top state derived from the in-flight operations read inside the same atomic update.
     * Every change to the operations is followed by a call like this one, and each update re-reads the
     * operations when it retries, so the last state to land always matches the latest operations.
     */
    private fun publishTopStateFromLiveOperations(
        cascadeId: String,
        whenNoOperations: HistoryPaginationTopState,
        transportCallback: ((HistoryPaginationTopState) -> Unit)? = null,
    ) {
        if (cascadeId.isBlank()) return
        _topStateByCascadeId.update { prev ->
            val ops = inFlightOperationsByCascadeId.value[cascadeId].orEmpty()
            val topState = if (ops.isNotEmpty()) deriveTopStateFromOperations(ops) else whenNoOperations
            val current = prev[cascadeId] ?: HistoryPaginationTopState.IDLE
            if (current == topState) {
                prev
            } else if (topState == HistoryPaginationTopState.IDLE) {
                prev - cascadeId
            } else {
                prev + (cascadeId to topState)
            }
        }
        // Hand the platform the latest state rather than this call's own result, so a caller that
        // lost the race doesn't overwrite the newer state on screen.
        transportCallback?.invoke(_topStateByCascadeId.value[cascadeId] ?: HistoryPaginationTopState.IDLE)
    }

    private fun nextOperationId(): Long {
        while (true) {
            val cur = nextOperationSeq.value
            val next = cur + 1L
            if (nextOperationSeq.compareAndSet(cur, next)) return next
        }
    }

    public fun hasAnyInFlightHistoryOperations(): Boolean =
        inFlightOperationsByCascadeId.value.values.any { it.isNotEmpty() }

    private fun findInFlightOperation(cascadeId: String, operationId: Long): InFlightHistoryOperation? =
        inFlightOperationsByCascadeId.value[cascadeId]?.firstOrNull { it.operationId == operationId }

    private fun deriveTopStateFromOperations(ops: List<InFlightHistoryOperation>): HistoryPaginationTopState {
        val userWaiting = ops.firstOrNull { it.isUserWaiting }
        if (userWaiting != null) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.LOADING_REMOTE,
                isAtTopBoundary = true,
                isSilentPrefetchInFlight = false,
                isRemoteLoadInFlight = true,
                wasPromotedFromSilentPrefetch = ops.any { it.promotedToUserWaiting },
                activeRequestRange = userWaiting.missingRange,
            )
        }
        val silent = ops.firstOrNull { it.isSilentSpeculative }
        if (silent != null) {
            return HistoryPaginationTopState(
                phase = HistoryPaginationPhase.IDLE,
                isAtTopBoundary = false,
                isSilentPrefetchInFlight = true,
                isRemoteLoadInFlight = false,
                wasPromotedFromSilentPrefetch = false,
                activeRequestRange = silent.missingRange,
            )
        }
        return HistoryPaginationTopState.IDLE
    }

    /**
     * Promotes an already in-flight silent background prefetch for [cascadeId] to active
     * user-waiting visibility (`phase = LOADING_REMOTE`, `wasPromotedFromSilentPrefetch = true`)
     * WITHOUT issuing any duplicate RPC. When [revealOnCompletion] is `true`, the existing
     * in-flight request will immediately reveal into the visible timeline upon arrival.
     */
    public fun promoteInFlightPrefetchToUserWaiting(
        cascadeId: String,
        beforeStepIndex: Int? = null,
        revealOnCompletion: Boolean = true,
    ): HistoryPrefetchPromotionResult {
        if (cascadeId.isBlank()) {
            return HistoryPrefetchPromotionResult(promoted = false, cascadeId = cascadeId)
        }
        var promotedOps: List<InFlightHistoryOperation> = emptyList()
        var existingUserWaiting: InFlightHistoryOperation? = null
        var hadUserWaitingBefore = false
        var hadSilentBefore = false
        var hasSilentAfter = false
        inFlightOperationsByCascadeId.update { prev ->
            val currentList = prev[cascadeId].orEmpty()
            if (currentList.isEmpty()) return@update prev
            hadUserWaitingBefore = currentList.any { it.isUserWaiting }
            hadSilentBefore = currentList.any { it.isSilentSpeculative }
            val matched = mutableListOf<InFlightHistoryOperation>()
            val nextList = currentList.map { op ->
                val matchesBoundary = beforeStepIndex == null ||
                    op.missingRange.endIndexExclusive == beforeStepIndex ||
                    op.requestedRange.endIndexExclusive == beforeStepIndex ||
                    (beforeStepIndex in op.missingRange.startIndex..op.missingRange.endIndexExclusive)
                if (op.isSilentSpeculative && matchesBoundary) {
                    val upgraded = op.copy(
                        promotedToUserWaiting = true,
                        revealOnCompletion = op.revealOnCompletion || revealOnCompletion,
                    )
                    matched.add(upgraded)
                    upgraded
                } else {
                    op
                }
            }
            promotedOps = matched
            existingUserWaiting = nextList.firstOrNull { it.isUserWaiting }
            hasSilentAfter = nextList.any { it.isSilentSpeculative }
            if (matched.isEmpty()) prev else prev + (cascadeId to nextList)
        }

        if (promotedOps.isNotEmpty()) {
            val promotedJobs = promotedOps.mapNotNull { it.callerJob }.toSet()
            if (promotedJobs.isNotEmpty()) {
                speculativeJobsByCascadeId.update { prev ->
                    val cur = prev[cascadeId] ?: return@update prev
                    val next = cur - promotedJobs
                    if (next.isEmpty()) prev - cascadeId else prev + (cascadeId to next)
                }
            }
            var latestPolicyTop: HistoryPaginationTopState = HistoryPaginationTopState.IDLE
            for (op in promotedOps) {
                latestPolicyTop = policy.onInFlightPrefetchPromoted(op.scope, op.missingRange)
            }
            val primary = promotedOps.first()
            if (hadSilentBefore && !hasSilentAfter) {
                primary.onPrefetchLoadingChanged(false)
            }
            if (!hadUserWaitingBefore) {
                primary.onExplicitLoadingChanged(true)
            }
            publishTopState(cascadeId, latestPolicyTop, primary.onTopStateChanged)
            return HistoryPrefetchPromotionResult(
                promoted = true,
                cascadeId = cascadeId,
                activeRange = primary.missingRange,
                topState = latestPolicyTop,
            )
        }

        val activeExplicit = existingUserWaiting
        if (activeExplicit != null) {
            val activeTop = HistoryPaginationTopState(
                phase = HistoryPaginationPhase.LOADING_REMOTE,
                isAtTopBoundary = true,
                isSilentPrefetchInFlight = false,
                isRemoteLoadInFlight = true,
                wasPromotedFromSilentPrefetch = activeExplicit.promotedToUserWaiting,
                activeRequestRange = activeExplicit.missingRange,
            )
            publishTopState(cascadeId, activeTop, activeExplicit.onTopStateChanged)
            return HistoryPrefetchPromotionResult(
                promoted = false,
                cascadeId = cascadeId,
                activeRange = activeExplicit.missingRange,
                topState = activeTop,
            )
        }

        val current = topStateFor(cascadeId)
        return HistoryPrefetchPromotionResult(
            promoted = false,
            cascadeId = cascadeId,
            activeRange = current.activeRequestRange,
            topState = current,
        )
    }

    /** Records the start of a local history expansion (`<= 150ms` stays `IDLE`, `> 150ms` at top shows `LOADING_LOCAL_DELAYED`). */
    public fun beginLocalHistoryExpand(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Boolean = true,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        val next = policy.onLocalExpandStarted(scope, isAtTopBoundary, nowMonotonicMs)
        publishTopState(scope.cascadeId, next)
        return next
    }

    /** Polls/evaluates the 150ms delayed loading threshold for an in-progress local history expansion. */
    public fun pollLocalHistoryExpandDelay(
        scope: ChatPagingScopeKey,
        isAtTopBoundary: Boolean = true,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        val next = policy.evaluateLocalExpandDelay(scope, isAtTopBoundary, nowMonotonicMs)
        publishTopState(scope.cascadeId, next)
        return next
    }

    /** Marks a local history expansion complete, clearing any `LOADING_LOCAL_DELAYED` feedback immediately. */
    public fun completeLocalHistoryExpand(
        scope: ChatPagingScopeKey,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): HistoryPaginationTopState {
        val next = policy.onLocalExpandCompleted(scope, nowMonotonicMs)
        publishTopState(scope.cascadeId, next)
        return next
    }

    public fun evaluateScrollUpdate(
        scope: ChatPagingScopeKey,
        viewport: ViewportScrollSignals,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        triggerSource: ChatHistoryTriggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): ChatHistoryPagingDecision {
        val isUserAtTop = viewport.isAtTopBoundary || triggerSource == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY
        if (isUserAtTop && localWindow.hiddenLocalPrefixItemCount <= 0) {
            promoteInFlightPrefetchToUserWaiting(
                cascadeId = scope.cascadeId,
                beforeStepIndex = steps.nextRemoteGapEndExclusive.takeIf { it > 0 },
                revealOnCompletion = true,
            )
        }
        val decision = policy.evaluate(
            scope = scope,
            viewport = viewport,
            steps = steps,
            localWindow = localWindow,
            env = env,
            triggerSource = triggerSource,
            nowMonotonicMs = nowMonotonicMs,
        )
        publishTopState(scope.cascadeId, decision.topState)
        return decision
    }

    internal fun activeSpeculativeJobCount(cascadeId: String): Int =
        speculativeJobsByCascadeId.value[cascadeId]?.size ?: 0

    @Throws(Throwable::class)
    public suspend fun readCoordinatorStats(): dev.antigravity.shared.protocol.ReadCoordinatorStats =
        readCoordinator.statsSnapshot()

    /** Cancels active speculative prefetch waiters for [cascadeId] (e.g. on fast downward reversal,
     * conversation switch, or backgrounding). Any shared underlying RPC in [readCoordinator] that
     * still has an explicit P1 waiter continues uninterrupted!
     */
    public fun cancelSpeculativePrefetch(cascadeId: String, reason: String = "speculative_cancelled") {
        var removed: Set<Job> = emptySet()
        speculativeJobsByCascadeId.update { prev ->
            removed = prev[cascadeId].orEmpty()
            if (removed.isEmpty()) prev else prev - cascadeId
        }
        for (job in removed) {
            job.cancel(CancellationException("Cancelled speculative history prefetch ($reason)"))
        }
    }

    /** Cancels all active speculative prefetch waiters across all conversations (e.g. app suspend). */
    public fun cancelAllSpeculativePrefetches(reason: String = "app_backgrounded") {
        var allJobs: List<Job> = emptyList()
        speculativeJobsByCascadeId.update { prev ->
            allJobs = prev.values.flatten()
            if (prev.isEmpty()) prev else emptyMap()
        }
        for (job in allJobs) {
            job.cancel(CancellationException("Cancelled speculative history prefetch ($reason)"))
        }
    }

    @Throws(Throwable::class)
    public suspend fun invalidateResource(
        targetHostId: String,
        cascadeId: String,
        reason: dev.antigravity.shared.protocol.ReadInvalidationReason,
    ) {
        if (reason.cancelsInFlightImmediately) {
            cancelSpeculativePrefetch(cascadeId, reason = reason.name.lowercase())
        }
        readCoordinator.invalidateResource(targetHostId, cascadeId, reason)
    }

    @Throws(Throwable::class)
    public suspend fun invalidateAll(
        reason: dev.antigravity.shared.protocol.ReadInvalidationReason,
    ) {
        if (reason.cancelsInFlightImmediately) {
            cancelAllSpeculativePrefetches(reason = reason.name.lowercase())
        }
        readCoordinator.invalidateAll(reason)
    }

    @Throws(Throwable::class)
    public suspend fun close() {
        cancelAllSpeculativePrefetches(reason = "engine_closed")
        readCoordinator.close()
        internalScope.cancel()
    }

    /**
     * Reveals an already-cached earlier page `[max(0, beforeStepIndex - pageSize), beforeStepIndex)`
     * from range cache into the visible timeline without issuing any network RPC.
     */
    public fun revealCachedEarlierPage(
        transport: ChatHistoryPagingTransport,
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int = 0,
    ): List<CascadeStep> {
        if (cascadeId.isBlank() || beforeStepIndex <= 0) {
            return transport.visibleSteps(cascadeId)
        }
        val safePageSize = pageSize.coerceAtLeast(1)
        val rangeCache = transport.cachedRangeSteps(cascadeId)
        val contiguousFloor = CascadeStep.contiguousFloorBefore(rangeCache, beforeStepIndex)
        if (contiguousFloor >= beforeStepIndex) {
            return transport.visibleSteps(cascadeId)
        }
        val revealStart = max(contiguousFloor, (beforeStepIndex - safePageSize).coerceAtLeast(0))
        val approvedInterval = ModelStepInterval(revealStart, beforeStepIndex)
        val sliceToReveal = rangeCache.filter { approvedInterval.contains(it.stepIndex) }
        if (sliceToReveal.isEmpty()) {
            return transport.visibleSteps(cascadeId)
        }
        return transport.applyApprovedEarlierPageToVisibleTimeline(
            cascadeId = cascadeId,
            pageSteps = sliceToReveal,
            approvedInterval = approvedInterval,
            expectedHistoryGeneration = transport.currentHistoryGeneration(cascadeId),
            knownTotalStepCount = knownStepCount,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
    }

    /**
     * Single unified entry point for all 3 history paging triggers:
     * - `POST_ENTRY_IDLE`
     * - `SCROLL_PROGRESS`
     * - `EXPLICIT_TOP_OR_RETRY`
     */
    @Throws(Throwable::class)
    public suspend fun requestEarlierHistoryPage(
        request: ChatHistoryPageRequest,
        transport: ChatHistoryPagingTransport,
    ): ChatHistoryPageOutcome {
        val startedAtMs = monotonicClockMs()
        val cascadeId = request.cascadeId
        if (cascadeId.isBlank() || request.beforeStepIndex <= 0) {
            return ChatHistoryPageOutcome(
                cascadeId = cascadeId,
                requestedRange = null,
                fetchedRange = null,
                steps = transport.visibleSteps(cascadeId),
                source = ChatHistoryPageSource.SKIPPED_NO_MISSING_RANGE,
                appliedToVisibleTimeline = false,
                elapsedMs = 0L,
            )
        }

        val initialScope = transport.currentScope(
            cascadeId = cascadeId,
            instanceUuidOverride = request.instanceUuidOverride,
            isCloud = request.isCloud,
        )
        if (isScopeStale(request, initialScope)) {
            return ChatHistoryPageOutcome(
                cascadeId = cascadeId,
                requestedRange = null,
                fetchedRange = null,
                steps = transport.visibleSteps(cascadeId),
                source = ChatHistoryPageSource.SKIPPED_STALE_SCOPE,
                appliedToVisibleTimeline = false,
                elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
            )
        }

        val isSpeculative = request.triggerSource != ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY
        val env = transport.currentEnvironmentState(cascadeId, request.isCloud)
        if (isSpeculative) {
            if (env.effectiveAdjacentPagePrefetchDepth <= 0) {
                return ChatHistoryPageOutcome(
                    cascadeId = cascadeId,
                    requestedRange = null,
                    fetchedRange = null,
                    steps = transport.visibleSteps(cascadeId),
                    source = ChatHistoryPageSource.SKIPPED_POLICY_BLOCKED,
                    appliedToVisibleTimeline = false,
                    elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
                )
            }
            val snapshot = policy.sessionSnapshot(initialScope)
            if (request.triggerSource == ChatHistoryTriggerSource.POST_ENTRY_IDLE &&
                (snapshot?.idlePrefetchCount ?: 0) >= env.effectiveAdjacentPagePrefetchDepth
            ) {
                return ChatHistoryPageOutcome(
                    cascadeId = cascadeId,
                    requestedRange = null,
                    fetchedRange = null,
                    steps = transport.visibleSteps(cascadeId),
                    source = ChatHistoryPageSource.SKIPPED_POLICY_BLOCKED,
                    appliedToVisibleTimeline = false,
                    elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
                )
            }
            val failed = snapshot?.failedBoundary
            if (failed != null &&
                failed.beforeStepIndex == request.beforeStepIndex &&
                failed.connectionGeneration == initialScope.connectionGeneration &&
                failed.dataVersion == initialScope.dataVersion
            ) {
                return ChatHistoryPageOutcome(
                    cascadeId = cascadeId,
                    requestedRange = null,
                    fetchedRange = null,
                    steps = transport.visibleSteps(cascadeId),
                    source = ChatHistoryPageSource.SKIPPED_POLICY_BLOCKED,
                    appliedToVisibleTimeline = false,
                    elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
                )
            }
        } else if (!env.isNetworkReachable) {
            // Check 0-RTT cache even when offline before failing!
            val effectivePageSizeOffline = if (request.pageSize > 0) {
                request.pageSize.coerceAtLeast(5)
            } else {
                transport.currentRecommendedPageSize(cascadeId).coerceAtLeast(5)
            }
            val cacheSteps = transport.cachedRangeSteps(cascadeId)
            val missingOffline = CascadeStep.nextMissingRangeBefore(
                steps = cacheSteps,
                beforeStepIndex = request.beforeStepIndex,
                pageSize = effectivePageSizeOffline,
            )
            if (missingOffline != null) {
                val offlineState = HistoryPaginationTopState(
                    phase = HistoryPaginationPhase.OFFLINE_CACHED_ONLY,
                    isAtTopBoundary = true,
                )
                publishTopState(cascadeId, offlineState) { transport.onHistoryPaginationTopStateChanged(cascadeId, it) }
                throw AntigravityRpcError.HttpError(503, "Offline: earlier server history is unavailable")
            }
        }

        val effectivePageSize = if (request.pageSize > 0) {
            request.pageSize.coerceAtLeast(5)
        } else {
            transport.currentRecommendedPageSize(cascadeId).coerceAtLeast(5)
        }
        val windowStart = (request.beforeStepIndex - effectivePageSize).coerceAtLeast(0)
        val requestedRange = ModelStepInterval(windowStart, request.beforeStepIndex)

        // Step 1: Immediate 0-RTT Range Cache lookup.
        val rangeCacheBefore = transport.cachedRangeSteps(cascadeId)
        val missingRange = CascadeStep.nextMissingRangeBefore(
            steps = rangeCacheBefore,
            beforeStepIndex = request.beforeStepIndex,
            pageSize = effectivePageSize,
        )
        if (missingRange == null) {
            val cachedSlice = rangeCacheBefore.filter { requestedRange.contains(it.stepIndex) }
            val resultSteps = if (request.applyToVisibleTimeline && cachedSlice.isNotEmpty()) {
                transport.applyApprovedEarlierPageToVisibleTimeline(
                    cascadeId = cascadeId,
                    pageSteps = cachedSlice,
                    approvedInterval = requestedRange,
                    expectedHistoryGeneration = initialScope.dataVersion,
                    knownTotalStepCount = request.knownStepCount,
                    triggerSource = request.triggerSource,
                )
            } else {
                cachedSlice
            }
            val rangeNow = transport.cachedRangeSteps(cascadeId)
            val totalForGaps = maxOf(request.knownStepCount, CascadeStep.coveredStepExtent(rangeNow))
            return ChatHistoryPageOutcome(
                cascadeId = cascadeId,
                requestedRange = requestedRange,
                fetchedRange = null,
                steps = resultSteps,
                source = ChatHistoryPageSource.RANGE_CACHE_HIT,
                appliedToVisibleTimeline = request.applyToVisibleTimeline && cachedSlice.isNotEmpty(),
                elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
                pageSteps = cachedSlice,
                contentRevision = transport.currentContentRevision(cascadeId),
                historyGeneration = transport.currentHistoryGeneration(cascadeId),
                coveredIntervals = CascadeStep.coveredStepIntervals(rangeNow),
                missingGaps = if (totalForGaps > 0) CascadeStep.missingStepIntervals(rangeNow, totalForGaps) else emptyList(),
            )
        }

        // Step 2: Register operation. If this is an explicit request arriving while a silent prefetch
        // is already in flight for the same boundary, ReadRequestCoordinator coalesces onto the
        // existing RPC and promotes its priority to P1 without removing independent speculative
        // waiters from cancellation tracking.
        val callerJob = currentCoroutineContext()[Job]
        val promotedByExplicitStart = if (!isSpeculative) {
            inFlightOperationsByCascadeId.value[cascadeId].orEmpty().any { op ->
                op.isSilentSpeculative && (
                    op.missingRange.endIndexExclusive == request.beforeStepIndex ||
                        op.requestedRange.endIndexExclusive == request.beforeStepIndex ||
                        (request.beforeStepIndex in op.missingRange.startIndex..op.missingRange.endIndexExclusive)
                    )
            }
        } else {
            false
        }
        if (isSpeculative && callerJob != null) {
            speculativeJobsByCascadeId.update { prev ->
                val cur = prev[cascadeId].orEmpty()
                prev + (cascadeId to (cur + callerJob))
            }
        }

        val priority = if (isSpeculative) {
            ReadRequestPriority.P3_PRELOAD
        } else {
            ReadRequestPriority.P1_ACTIVE_CHAT
        }
        val graceMs = if (isSpeculative) {
            LastConsumerGracePolicy.IMMEDIATE_CANCEL.graceMs
        } else {
            LastConsumerGracePolicy.SHORT_300MS.graceMs
        }
        val tier = transport.currentNetworkTier()

        val operationId = nextOperationId()
        val operation = InFlightHistoryOperation(
            operationId = operationId,
            cascadeId = cascadeId,
            scope = initialScope,
            requestedRange = requestedRange,
            missingRange = missingRange,
            isSpeculative = isSpeculative,
            callerJob = callerJob,
            promotedToUserWaiting = false,
            revealOnCompletion = request.applyToVisibleTimeline,
            onExplicitLoadingChanged = { loading -> transport.onExplicitLoadingStateChanged(cascadeId, loading) },
            onPrefetchLoadingChanged = { prefetching -> transport.onPrefetchLoadingStateChanged(cascadeId, prefetching) },
            onTopStateChanged = { state -> transport.onHistoryPaginationTopStateChanged(cascadeId, state) },
        )

        var becameExplicitLoading = false
        var becameSilentPrefetching = false
        var initialOpsSnapshot: List<InFlightHistoryOperation> = emptyList()
        inFlightOperationsByCascadeId.update { prev ->
            val cur = prev[cascadeId].orEmpty()
            val hadExplicit = cur.any { it.isUserWaiting }
            val hadSilent = cur.any { it.isSilentSpeculative }
            val next = cur + operation
            becameExplicitLoading = !hadExplicit && next.any { it.isUserWaiting }
            becameSilentPrefetching = !hadSilent && next.any { it.isSilentSpeculative }
            initialOpsSnapshot = next
            prev + (cascadeId to next)
        }

        policy.onRemoteRequestStarted(initialScope, missingRange, request.triggerSource)
        if (becameSilentPrefetching) {
            transport.onPrefetchLoadingStateChanged(cascadeId, true)
        }
        if (becameExplicitLoading) {
            transport.onExplicitLoadingStateChanged(cascadeId, true)
        }
        val startTopState = deriveTopStateFromOperations(initialOpsSnapshot).let { base ->
            if (promotedByExplicitStart && base.phase == HistoryPaginationPhase.LOADING_REMOTE) {
                base.copy(wasPromotedFromSilentPrefetch = true)
            } else {
                base
            }
        }
        publishTopState(cascadeId, startTopState) { transport.onHistoryPaginationTopStateChanged(cascadeId, it) }

        var terminalErrorTopState: HistoryPaginationTopState? = null
        return try {
            val scopeKey = StepRangeScopeKey(
                accountContextHash = initialScope.accountKey,
                channel = initialScope.channel,
                targetHostId = initialScope.hostId,
                resourceId = initialScope.cascadeId,
                method = "FetchBoundedHistoryPage",
                responseFormat = "steps-range",
                fieldsSignature = "v=${initialScope.dataVersion}",
                protocolCapabilitySignature = "",
                connectionGeneration = initialScope.connectionGeneration,
            )
            val estBytes = missingRange.count.toLong() * transport.currentEstimatedBytesPerStep(cascadeId)

            val readOutcome = readCoordinator.executeStepRange(
                scopeKey = scopeKey,
                requestedInterval = ProtocolStepInterval(missingRange.startIndex, missingRange.endIndexExclusive),
                options = ReadExecutionOptions(
                    ttlMs = ReadTtlPolicy.COMPLETED_LATEST_MS,
                    priority = priority,
                    strength = ReadRequestStrength.STANDARD,
                    waiterDeadlineMs = ChatHistoryPagingConstants.PAGE_WAIT_DEADLINE_MS,
                    graceMs = graceMs,
                    estimatedResponseBytes = estBytes,
                ),
                stepIndexOf = { it.stepIndex },
                fetchDelta = { delta, effectivePriority ->
                    val intent = if (effectivePriority.rank <= ReadRequestPriority.P1_ACTIVE_CHAT.rank) {
                        SchedulerTaskIntent.USER_PAGE_HISTORY
                    } else {
                        SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD
                    }
                    val descriptor = ScheduledTaskDescriptor(
                        intent = intent,
                        rpcMethod = "FetchBoundedHistoryPage",
                        accountKey = initialScope.accountKey,
                        hostKey = initialScope.hostId,
                        cascadeId = cascadeId,
                        consumer = request.triggerSource.name.lowercase(),
                        estimatedBytes = delta.length.toLong() * transport.currentEstimatedBytesPerStep(cascadeId),
                        generation = initialScope.connectionGeneration,
                        isSpeculative = intent.isSpeculative,
                    )
                    taskScheduler.execute(descriptor) {
                        transport.fetchBoundedRange(
                            scope = initialScope,
                            interval = ModelStepInterval(delta.startInclusive, delta.endExclusive),
                            knownStepCount = request.knownStepCount,
                            isCloud = request.isCloud,
                            instanceUuidOverride = request.instanceUuidOverride,
                            priority = effectivePriority,
                            graceMs = graceMs,
                        )
                    }
                },
            )

            val opNow = findInFlightOperation(cascadeId, operationId)
            val wasPromoted = opNow?.promotedToUserWaiting == true || promotedByExplicitStart
            val shouldReveal = request.applyToVisibleTimeline || (opNow?.revealOnCompletion == true)

            // Step 3: Post-fetch stale scope / generation / version rejection!
            val currentScopeAfter = transport.currentScope(
                cascadeId = cascadeId,
                instanceUuidOverride = request.instanceUuidOverride,
                isCloud = request.isCloud,
            )
            if (currentScopeAfter != initialScope || isScopeStale(request, currentScopeAfter)) {
                policy.onRemotePageCancelled(initialScope, missingRange, tier)
                return ChatHistoryPageOutcome(
                    cascadeId = cascadeId,
                    requestedRange = requestedRange,
                    fetchedRange = missingRange,
                    steps = transport.visibleSteps(cascadeId),
                    source = ChatHistoryPageSource.SKIPPED_STALE_SCOPE,
                    appliedToVisibleTimeline = false,
                    elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
                    wasPromotedFromSilentPrefetch = wasPromoted,
                )
            }

            // Extract strictly the approved missing-range intersection even if transport returned extra steps.
            val fetchedSteps = readOutcome.steps.filter { missingRange.contains(it.stepIndex) }
            val elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(1L)
            if (fetchedSteps.isNotEmpty()) {
                transport.recordStepsInRangeCache(cascadeId, fetchedSteps)
                policy.onRemotePageArrived(
                    scope = initialScope,
                    range = missingRange,
                    networkMs = elapsedMs,
                    tier = tier,
                )
            } else {
                // Pause auto-retry at an empty boundary until explicit manual retry, version change,
                // or network recovery — preventing tight scroll-tick retry loops or offset=0 fallback.
                val emptyErr = "No earlier messages returned"
                policy.onRemotePageFailed(
                    scope = initialScope,
                    range = missingRange,
                    tier = tier,
                    errorMessage = emptyErr,
                )
                if (!isSpeculative || wasPromoted) {
                    terminalErrorTopState = HistoryPaginationTopState(
                        phase = HistoryPaginationPhase.RETRYABLE_ERROR,
                        isAtTopBoundary = true,
                        failedBeforeStepIndex = missingRange.endIndexExclusive,
                        errorMessage = emptyErr,
                    )
                }
            }

            val wasCoalesced = readOutcome.dispatchedDeltas.isEmpty() && readOutcome.inFlightIntervalsJoined.isNotEmpty()
            val wasCacheHit = readOutcome.dispatchedDeltas.isEmpty() && readOutcome.inFlightIntervalsJoined.isEmpty()
            val source = when {
                wasCacheHit -> ChatHistoryPageSource.RANGE_CACHE_HIT
                wasCoalesced -> ChatHistoryPageSource.COALESCED_IN_FLIGHT
                else -> ChatHistoryPageSource.REMOTE_FETCHED
            }

            // Step 4: Separate cache-only write (speculative prefetch) from visible timeline reveal!
            // Promoted silent prefetches reveal immediately upon arrival using StepWriteSemantics.EARLIER_PAGE.
            val approvedPageSteps: List<CascadeStep>
            val effectiveTrigger = if (wasPromoted) ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY else request.triggerSource
            val finalSteps = if (shouldReveal && fetchedSteps.isNotEmpty()) {
                val rangeCacheNow = transport.cachedRangeSteps(cascadeId)
                val cachedBridgePrefix = if (windowStart < missingRange.startIndex) {
                    rangeCacheNow.filter { it.stepIndex in windowStart until missingRange.startIndex }
                } else {
                    emptyList()
                }
                val existingVisible = transport.visibleSteps(cascadeId)
                val existingFirstIdx = existingVisible.firstOrNull()?.stepIndex ?: missingRange.endIndexExclusive
                val cachedBridgeSuffix = if (
                    existingFirstIdx > missingRange.endIndexExclusive &&
                    CascadeStep.isStepRangeCovered(rangeCacheNow, missingRange.endIndexExclusive, existingFirstIdx)
                ) {
                    rangeCacheNow.filter { it.stepIndex in missingRange.endIndexExclusive until existingFirstIdx }
                } else {
                    emptyList()
                }
                val combinedSlice = CascadeStep.canonicalizeSteps(cachedBridgePrefix + fetchedSteps + cachedBridgeSuffix)
                approvedPageSteps = combinedSlice
                val commitEndExclusive = maxOf(
                    missingRange.endIndexExclusive,
                    if (cachedBridgeSuffix.isNotEmpty()) existingFirstIdx else missingRange.endIndexExclusive,
                )
                val commitStart = minOf(windowStart, combinedSlice.first().stepIndex)
                transport.applyApprovedEarlierPageToVisibleTimeline(
                    cascadeId = cascadeId,
                    pageSteps = combinedSlice,
                    approvedInterval = ModelStepInterval(commitStart, commitEndExclusive),
                    expectedHistoryGeneration = currentScopeAfter.dataVersion,
                    knownTotalStepCount = request.knownStepCount,
                    triggerSource = effectiveTrigger,
                )
            } else {
                approvedPageSteps = fetchedSteps
                fetchedSteps
            }

            val rangeAfter = transport.cachedRangeSteps(cascadeId)
            val totalForGaps = maxOf(request.knownStepCount, CascadeStep.coveredStepExtent(rangeAfter))
            ChatHistoryPageOutcome(
                cascadeId = cascadeId,
                requestedRange = requestedRange,
                fetchedRange = missingRange,
                steps = finalSteps,
                source = source,
                appliedToVisibleTimeline = shouldReveal && fetchedSteps.isNotEmpty(),
                elapsedMs = elapsedMs,
                pageSteps = approvedPageSteps,
                contentRevision = transport.currentContentRevision(cascadeId),
                historyGeneration = transport.currentHistoryGeneration(cascadeId),
                coveredIntervals = CascadeStep.coveredStepIntervals(rangeAfter),
                missingGaps = if (totalForGaps > 0) CascadeStep.missingStepIntervals(rangeAfter, totalForGaps) else emptyList(),
                wasPromotedFromSilentPrefetch = wasPromoted,
            )
        } catch (ce: CancellationException) {
            policy.onRemotePageCancelled(initialScope, missingRange, tier)
            throw ce
        } catch (rej: SchedulerRejectedException) {
            policy.onRemotePageCancelled(initialScope, missingRange, tier)
            if (isSpeculative) {
                return ChatHistoryPageOutcome(
                    cascadeId = cascadeId,
                    requestedRange = requestedRange,
                    fetchedRange = missingRange,
                    steps = transport.visibleSteps(cascadeId),
                    source = ChatHistoryPageSource.SKIPPED_POLICY_BLOCKED,
                    appliedToVisibleTimeline = false,
                    elapsedMs = (monotonicClockMs() - startedAtMs).coerceAtLeast(0L),
                    contentRevision = transport.currentContentRevision(cascadeId),
                    historyGeneration = transport.currentHistoryGeneration(cascadeId),
                )
            }
            throw rej
        } catch (cause: Throwable) {
            val opNow = findInFlightOperation(cascadeId, operationId)
            val wasPromoted = opNow?.promotedToUserWaiting == true || promotedByExplicitStart
            val err = if (cause is ReadWaiterTimeoutException) {
                AntigravityRpcError.HttpError(504, "History page timed out after ${cause.deadlineMs}ms")
            } else {
                cause
            }
            if (cause is ReadWaiterTimeoutException && isSpeculative && !wasPromoted) {
                // A silent prefetch that never got its turn is no failure: scrolling there may ask again.
                policy.onRemotePageCancelled(initialScope, missingRange, tier)
                throw err
            }
            val errMsg = err.message ?: "Failed to load earlier history"
            policy.onRemotePageFailed(
                scope = initialScope,
                range = missingRange,
                tier = tier,
                errorMessage = errMsg,
            )
            if (!isSpeculative || wasPromoted) {
                val envAfter = runCatching { transport.currentEnvironmentState(cascadeId, request.isCloud) }.getOrNull()
                terminalErrorTopState = if (envAfter != null && !envAfter.isNetworkReachable) {
                    HistoryPaginationTopState(
                        phase = HistoryPaginationPhase.OFFLINE_CACHED_ONLY,
                        isAtTopBoundary = true,
                    )
                } else {
                    HistoryPaginationTopState(
                        phase = HistoryPaginationPhase.RETRYABLE_ERROR,
                        isAtTopBoundary = true,
                        failedBeforeStepIndex = missingRange.endIndexExclusive,
                        errorMessage = errMsg,
                    )
                }
            }
            throw err
        } finally {
            withContext(NonCancellable) {
                var stoppedExplicitLoading = false
                var stoppedSilentPrefetching = false
                inFlightOperationsByCascadeId.update { prev ->
                    val cur = prev[cascadeId].orEmpty()
                    val hadExplicit = cur.any { it.isUserWaiting }
                    val hadSilent = cur.any { it.isSilentSpeculative }
                    val next = cur.filterNot { it.operationId == operationId }
                    stoppedExplicitLoading = hadExplicit && next.none { it.isUserWaiting }
                    stoppedSilentPrefetching = hadSilent && next.none { it.isSilentSpeculative }
                    if (next.isEmpty()) prev - cascadeId else prev + (cascadeId to next)
                }
                if (stoppedSilentPrefetching) {
                    transport.onPrefetchLoadingStateChanged(cascadeId, false)
                }
                if (stoppedExplicitLoading) {
                    transport.onExplicitLoadingStateChanged(cascadeId, false)
                }
                // Derive from the operations as they are now, not from the list this call saw when it
                // removed itself. Two requests that finish together (a promoted silent prefetch and the
                // explicit request coalesced onto it) would otherwise race: the first to finish could
                // publish LOADING_REMOTE from a list that still held the second, after the second had
                // already published IDLE, and the top spinner would stay on.
                publishTopStateFromLiveOperations(
                    cascadeId,
                    whenNoOperations = terminalErrorTopState ?: HistoryPaginationTopState.IDLE,
                ) { transport.onHistoryPaginationTopStateChanged(cascadeId, it) }
                if (isSpeculative && callerJob != null) {
                    speculativeJobsByCascadeId.update { prev ->
                        val cur = prev[cascadeId] ?: return@update prev
                        val next = cur - callerJob
                        if (next.isEmpty()) prev - cascadeId else prev + (cascadeId to next)
                    }
                }
            }
        }
    }

    private fun isScopeStale(request: ChatHistoryPageRequest, liveScope: ChatPagingScopeKey): Boolean {
        val expectedGen = request.expectedConnectionGeneration
        if (expectedGen != null && expectedGen != liveScope.connectionGeneration) return true
        val expectedVer = request.expectedDataVersion
        if (expectedVer != null && expectedVer != liveScope.dataVersion) return true
        return false
    }
}
