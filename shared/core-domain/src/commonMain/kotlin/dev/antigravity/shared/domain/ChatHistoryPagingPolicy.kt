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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.Throws
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource

internal object DomainMonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    fun nowMs(): Long = origin.elapsedNow().inWholeMilliseconds
}

/**
 * Shared paging, local-window reveal, and ETA-driven remote-prefetch constants.
 * Mirrored identically by iOS and Android native scroll controllers.
 */
public object ChatHistoryPagingConstants {
    /** One-shot post-entry idle settle delay before buffering one earlier page into cache. */
    public const val IDLE_PREFETCH_DELAY_MS: Long = 1_200L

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
                isDirectCloud -> 700L
                else -> 550L
            }
            NetworkQualityTier.NORMAL_WIFI -> when {
                isDirectLan -> 450L
                isDirectCloud -> 1_150L
                else -> 950L
            }
            NetworkQualityTier.CELLULAR_5G -> when {
                isDirectLan -> 700L
                isDirectCloud -> 1_600L
                else -> 1_400L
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
            isVerificationMode ||
            networkTier == NetworkQualityTier.CELLULAR_5G ||
            networkTier == NetworkQualityTier.WEAK ||
            networkTier == NetworkQualityTier.VERY_WEAK ||
            networkTier == NetworkQualityTier.TEMPORARILY_UNREACHABLE
        ) {
            0
        } else {
            adjacentPagePrefetchDepth.coerceIn(0, 1)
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
        val remoteHysteresisEngaged: Boolean = false,
        val localHysteresisEngaged: Boolean = false,
        val awaitUserProgressBeforeNextPrefetch: Boolean = false,
        val lastArmedGapEndExclusive: Int? = null,
        val lastObservedDistanceToRemoteGapPts: Double? = null,
        val lastKnownOldestLoadedStepIndex: Int? = null,
        val inFlightRemoteRanges: Set<ModelStepInterval> = emptySet(),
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
                hasConsumedIdlePrefetch = if (versionChanged) false else existing.hasConsumedIdlePrefetch,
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
            remoteHysteresisEngaged = state.remoteHysteresisEngaged,
            localHysteresisEngaged = state.localHysteresisEngaged,
            awaitUserProgressBeforeNextPrefetch = state.awaitUserProgressBeforeNextPrefetch,
            lastArmedGapEndExclusive = state.lastArmedGapEndExclusive,
            lastObservedDistanceToRemoteGapPts = state.lastObservedDistanceToRemoteGapPts,
            inFlightRemoteRanges = state.inFlightRemoteRanges.toList(),
            failedBoundary = state.failedBoundary,
        )
    }

    public fun onRemoteRequestStarted(scope: ChatPagingScopeKey, range: ModelStepInterval, triggerSource: ChatHistoryTriggerSource) {
        mutateSession(scope) { session ->
            val withInFlight = session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges + range,
                hasConsumedIdlePrefetch = session.hasConsumedIdlePrefetch ||
                    triggerSource == ChatHistoryTriggerSource.POST_ENTRY_IDLE,
            )
            if (triggerSource != ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY) {
                withInFlight.copy(
                    lastArmedGapEndExclusive = range.endIndexExclusive,
                    awaitUserProgressBeforeNextPrefetch = true,
                    remoteHysteresisEngaged = true,
                )
            } else if (withInFlight.failedBoundary?.beforeStepIndex == range.endIndexExclusive) {
                // Explicit demand clears any failure lock at this boundary immediately.
                withInFlight.copy(failedBoundary = null)
            } else {
                withInFlight
            }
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
            session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges - range,
                failedBoundary = if (session.failedBoundary?.beforeStepIndex == range.endIndexExclusive) {
                    null
                } else {
                    session.failedBoundary
                },
                awaitUserProgressBeforeNextPrefetch = true,
                remoteHysteresisEngaged = true,
            )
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
            session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges - range,
                failedBoundary = ChatPagingFailureBoundary(
                    beforeStepIndex = range.endIndexExclusive,
                    errorMessage = errorMessage,
                    connectionGeneration = scope.connectionGeneration,
                    dataVersion = scope.dataVersion,
                    failedAtMonotonicMs = nowMonotonicMs,
                ),
                awaitUserProgressBeforeNextPrefetch = true,
            )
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
            session.copy(
                inFlightRemoteRanges = session.inFlightRemoteRanges - range,
                remoteHysteresisEngaged = false,
            )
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
        @Suppress("UNUSED_VARIABLE")
        val unusedNow = nowMonotonicMs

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
            val finalSession = updatedBase.copy(localHysteresisEngaged = nextLocalHysteresis)

            // 2. Evaluate REMOTE prefetch / explicit load plan.
            val remotePlan = evaluateRemotePlan(
                scope = scope,
                session = finalSession,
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

            // 3. Compute top feedback state for stable native UI rendering.
            val topFeedback = evaluateTopFeedback(
                session = finalSession,
                scope = scope,
                steps = steps,
                localWindow = localWindow,
                env = env,
                remotePlan = remotePlan,
            )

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
            if (session.hasConsumedIdlePrefetch) return none("idle_prefetch_already_consumed")
            if (localWindow.hiddenLocalPrefixItemCount > 0) return none("idle_prefetch_skipped_local_hidden_prefix")
            if (env.isCascadeStreaming) return none("idle_prefetch_skipped_streaming")
            if (env.isCloudSession) return none("idle_prefetch_skipped_cloud")
            if (steps.bufferedAheadSteps > 0) return none("idle_prefetch_already_buffered")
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
        // No auto-replenish after page arrival without user forward progress.
        if (session.awaitUserProgressBeforeNextPrefetch) return none("awaiting_user_forward_progress")
        if (session.lastArmedGapEndExclusive == gapEnd && session.remoteHysteresisEngaged) {
            return none("hysteresis_already_armed_for_gap")
        }

        val withinDistanceThreshold = distanceToRemoteGap <= remoteThresholdPts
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

    private fun evaluateTopFeedback(
        session: SessionState,
        scope: ChatPagingScopeKey,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        remotePlan: RemotePrefetchPlan,
    ): ChatHistoryTopFeedbackState {
        // Never show remote feedback while local hidden prefix still has items to expand immediately.
        if (localWindow.hiddenLocalPrefixItemCount > 0) {
            return ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.NONE)
        }
        val gapEnd = steps.nextRemoteGapEndExclusive
        if (!steps.hasUnloadedServerHistoryPrefix || gapEnd <= 0) {
            return ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.END_OF_HISTORY)
        }
        if (!env.isNetworkReachable) {
            return ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.OFFLINE_CACHED_ONLY)
        }
        val failed = session.failedBoundary
        if (failed != null &&
            failed.beforeStepIndex == gapEnd &&
            failed.connectionGeneration == scope.connectionGeneration &&
            failed.dataVersion == scope.dataVersion &&
            remotePlan.action != RemotePagingAction.EXPLICIT_LOAD
        ) {
            return ChatHistoryTopFeedbackState(
                kind = ChatHistoryTopFeedbackKind.RETRYABLE_ERROR,
                failedBeforeStepIndex = failed.beforeStepIndex,
                errorMessage = failed.errorMessage,
            )
        }
        if (session.inFlightRemoteRanges.isNotEmpty() ||
            remotePlan.action == RemotePagingAction.EXPLICIT_LOAD ||
            remotePlan.action == RemotePagingAction.PREFETCH_TO_CACHE
        ) {
            return ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.LOADING_REMOTE)
        }
        return ChatHistoryTopFeedbackState(ChatHistoryTopFeedbackKind.NONE)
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
    private val speculativeJobsByCascadeId = MutableStateFlow<Map<String, Set<Job>>>(emptyMap())
    private val internalScope = CoroutineScope(
        SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ -> },
    )

    public fun evaluateScrollUpdate(
        scope: ChatPagingScopeKey,
        viewport: ViewportScrollSignals,
        steps: StepWindowMetrics,
        localWindow: LocalDisplayWindowMetrics,
        env: ChatPagingEnvironmentState,
        triggerSource: ChatHistoryTriggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        nowMonotonicMs: Long = monotonicClockMs(),
    ): ChatHistoryPagingDecision = policy.evaluate(
        scope = scope,
        viewport = viewport,
        steps = steps,
        localWindow = localWindow,
        env = env,
        triggerSource = triggerSource,
        nowMonotonicMs = nowMonotonicMs,
    )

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
                snapshot?.hasConsumedIdlePrefetch == true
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

        // Step 2: Register speculative job for targeted cancellation (without touching explicit waiters).
        val callerJob = currentCoroutineContext()[Job]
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

        policy.onRemoteRequestStarted(initialScope, missingRange, request.triggerSource)
        if (isSpeculative) {
            transport.onPrefetchLoadingStateChanged(cascadeId, true)
        } else {
            transport.onExplicitLoadingStateChanged(cascadeId, true)
        }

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
                policy.onRemotePageFailed(
                    scope = initialScope,
                    range = missingRange,
                    tier = tier,
                    errorMessage = "No earlier messages returned",
                )
            }

            val wasCoalesced = readOutcome.dispatchedDeltas.isEmpty() && readOutcome.inFlightIntervalsJoined.isNotEmpty()
            val wasCacheHit = readOutcome.dispatchedDeltas.isEmpty() && readOutcome.inFlightIntervalsJoined.isEmpty()
            val source = when {
                wasCacheHit -> ChatHistoryPageSource.RANGE_CACHE_HIT
                wasCoalesced -> ChatHistoryPageSource.COALESCED_IN_FLIGHT
                else -> ChatHistoryPageSource.REMOTE_FETCHED
            }

            // Step 4: Separate cache-only write (speculative prefetch) from visible timeline reveal!
            // Always commit strictly the approved interval against commit-time latest confirmed steps.
            val approvedPageSteps: List<CascadeStep>
            val finalSteps = if (request.applyToVisibleTimeline && fetchedSteps.isNotEmpty()) {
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
                    triggerSource = request.triggerSource,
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
                appliedToVisibleTimeline = request.applyToVisibleTimeline && fetchedSteps.isNotEmpty(),
                elapsedMs = elapsedMs,
                pageSteps = approvedPageSteps,
                contentRevision = transport.currentContentRevision(cascadeId),
                historyGeneration = transport.currentHistoryGeneration(cascadeId),
                coveredIntervals = CascadeStep.coveredStepIntervals(rangeAfter),
                missingGaps = if (totalForGaps > 0) CascadeStep.missingStepIntervals(rangeAfter, totalForGaps) else emptyList(),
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
        } catch (err: Throwable) {
            policy.onRemotePageFailed(
                scope = initialScope,
                range = missingRange,
                tier = tier,
                errorMessage = err.message ?: "Failed to load earlier history",
            )
            throw err
        } finally {
            withContext(NonCancellable) {
                if (isSpeculative) {
                    transport.onPrefetchLoadingStateChanged(cascadeId, false)
                } else {
                    transport.onExplicitLoadingStateChanged(cascadeId, false)
                }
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
