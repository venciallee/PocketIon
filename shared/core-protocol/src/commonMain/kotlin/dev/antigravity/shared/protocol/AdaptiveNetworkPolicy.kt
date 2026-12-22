package dev.antigravity.shared.protocol

import kotlin.math.roundToLong

/**
 * Three-state knowledge of a conversation's total step length.
 *
 * Explicitly separates:
 * - [UNKNOWN]: summary missing or unhydrated (must NOT bypass bounded tail protection)
 * - [EXPLICITLY_EMPTY]: confirmed 0-step brand-new or settled empty conversation
 * - [KNOWN_POSITIVE]: positive total known from summary or local cache lower bound (`cachedMaxIndex + 1`)
 */
public enum class StepCountKnowledge {
    UNKNOWN,
    EXPLICITLY_EMPTY,
    KNOWN_POSITIVE,
}

/**
 * Six-tier adaptive network quality classification used to size initial chat windows,
 * on-demand history pages, ordinary read concurrency, and background smart-preload byte budgets.
 *
 * [TEMPORARILY_UNREACHABLE] represents a per-target circuit-open/unreachable host and enforces
 * cache-only local reads (`ordinaryReadConcurrency == 0`, zero preloads) until a half-open
 * verification probe succeeds.
 */
public enum class NetworkQualityTier(public val rank: Int) {
    EXCELLENT_WIFI(0),
    NORMAL_WIFI(1),
    CELLULAR_5G(2),
    WEAK(3),
    VERY_WEAK(4),
    TEMPORARILY_UNREACHABLE(5);

    /** Returns the next healthier tier (at most 1 step better) for gradual recovery. */
    public fun stepUpOneTier(): NetworkQualityTier = when (this) {
        EXCELLENT_WIFI -> EXCELLENT_WIFI
        NORMAL_WIFI -> EXCELLENT_WIFI
        CELLULAR_5G -> NORMAL_WIFI
        WEAK -> CELLULAR_5G
        VERY_WEAK -> WEAK
        TEMPORARILY_UNREACHABLE -> VERY_WEAK
    }

    /** Returns the next degraded tier (1 step worse). */
    public fun stepDownOneTier(): NetworkQualityTier = when (this) {
        EXCELLENT_WIFI -> NORMAL_WIFI
        NORMAL_WIFI -> CELLULAR_5G
        CELLULAR_5G -> WEAK
        WEAK -> VERY_WEAK
        VERY_WEAK -> VERY_WEAK
        TEMPORARILY_UNREACHABLE -> TEMPORARILY_UNREACHABLE
    }

    public companion object {
        public fun worseOf(a: NetworkQualityTier, b: NetworkQualityTier): NetworkQualityTier =
            if (a.rank >= b.rank) a else b
    }
}

/**
 * Concrete step-window, concurrency, refresh-interval, and byte-budget parameters
 * for a given [NetworkQualityTier].
 */
public data class NetworkQualityBudget(
    public val tier: NetworkQualityTier,
    public val initialWindowSteps: Int,
    public val historyPageSteps: Int,
    public val completedUnreadPreloadSteps: Int,
    public val runningPreloadSteps: Int,
    public val maxPreloadCandidates: Int,
    public val relayPreloadConcurrency: Int,
    public val runningMinRefreshIntervalMs: Long,
    public val adjacentPagePrefetchDepth: Int,
    public val perPreloadMaxBytes: Long,
    public val perMinutePreloadMaxBytes: Long,
    public val ordinaryReadConcurrency: Int = defaultOrdinaryReadConcurrency(tier),
    public val perDesktopBulkConcurrency: Int = 1,
) {
    public val allowBackgroundPreload: Boolean
        get() = maxPreloadCandidates > 0 &&
            relayPreloadConcurrency > 0 &&
            perPreloadMaxBytes > 0L &&
            perMinutePreloadMaxBytes > 0L

    /** `true` when the target host is temporarily unreachable / circuit-open and restricted to local cache only. */
    public val isCacheOnly: Boolean
        get() = tier == NetworkQualityTier.TEMPORARILY_UNREACHABLE || ordinaryReadConcurrency <= 0

    /**
     * Returns a copy of this budget with all speculative background preload quotas disabled
     * while preserving interactive read windows and concurrency.
     */
    public fun withoutSpeculativePreload(): NetworkQualityBudget = copy(
        completedUnreadPreloadSteps = 0,
        runningPreloadSteps = 0,
        maxPreloadCandidates = 0,
        relayPreloadConcurrency = 0,
        runningMinRefreshIntervalMs = Long.MAX_VALUE,
        adjacentPagePrefetchDepth = 0,
        perPreloadMaxBytes = 0L,
        perMinutePreloadMaxBytes = 0L,
    )

    public companion object {
        public fun defaultOrdinaryReadConcurrency(tier: NetworkQualityTier): Int = when (tier) {
            NetworkQualityTier.EXCELLENT_WIFI -> 3
            NetworkQualityTier.NORMAL_WIFI -> 2
            NetworkQualityTier.CELLULAR_5G -> 2
            NetworkQualityTier.WEAK -> 1
            NetworkQualityTier.VERY_WEAK -> 1
            NetworkQualityTier.TEMPORARILY_UNREACHABLE -> 0
        }

        public fun forTier(tier: NetworkQualityTier): NetworkQualityBudget = when (tier) {
            NetworkQualityTier.EXCELLENT_WIFI -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 100,
                historyPageSteps = 120,
                completedUnreadPreloadSteps = 30,
                runningPreloadSteps = 20,
                maxPreloadCandidates = 8,
                relayPreloadConcurrency = 1,
                runningMinRefreshIntervalMs = 15_000L,
                adjacentPagePrefetchDepth = 2,
                perPreloadMaxBytes = 1_048_576L,      // 1 MiB
                perMinutePreloadMaxBytes = 8_388_608L, // 8 MiB / min
                ordinaryReadConcurrency = 3,
                perDesktopBulkConcurrency = 1,
            )
            NetworkQualityTier.NORMAL_WIFI -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 80,
                historyPageSteps = 90,
                completedUnreadPreloadSteps = 20,
                runningPreloadSteps = 15,
                maxPreloadCandidates = 5,
                relayPreloadConcurrency = 1,
                runningMinRefreshIntervalMs = 30_000L,
                adjacentPagePrefetchDepth = 1,
                perPreloadMaxBytes = 524_288L,         // 512 KiB
                perMinutePreloadMaxBytes = 3_145_728L, // 3 MiB / min
                ordinaryReadConcurrency = 2,
                perDesktopBulkConcurrency = 1,
            )
            NetworkQualityTier.CELLULAR_5G -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 60,
                historyPageSteps = 60,
                completedUnreadPreloadSteps = 12,
                runningPreloadSteps = 8,
                maxPreloadCandidates = 2,
                relayPreloadConcurrency = 1,
                runningMinRefreshIntervalMs = 60_000L,
                adjacentPagePrefetchDepth = 1,
                perPreloadMaxBytes = 262_144L,         // 256 KiB
                perMinutePreloadMaxBytes = 1_048_576L, // 1 MiB / min
                ordinaryReadConcurrency = 2,
                perDesktopBulkConcurrency = 1,
            )
            NetworkQualityTier.WEAK -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 15,
                historyPageSteps = 10,
                completedUnreadPreloadSteps = 0,
                runningPreloadSteps = 0,
                maxPreloadCandidates = 0,
                relayPreloadConcurrency = 0,
                runningMinRefreshIntervalMs = Long.MAX_VALUE,
                adjacentPagePrefetchDepth = 0,
                perPreloadMaxBytes = 0L,
                perMinutePreloadMaxBytes = 0L,
                ordinaryReadConcurrency = 1,
                perDesktopBulkConcurrency = 1,
            )
            NetworkQualityTier.VERY_WEAK -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 8,
                historyPageSteps = 5,
                completedUnreadPreloadSteps = 0,
                runningPreloadSteps = 0,
                maxPreloadCandidates = 0,
                relayPreloadConcurrency = 0,
                runningMinRefreshIntervalMs = Long.MAX_VALUE,
                adjacentPagePrefetchDepth = 0,
                perPreloadMaxBytes = 0L,
                perMinutePreloadMaxBytes = 0L,
                ordinaryReadConcurrency = 1,
                perDesktopBulkConcurrency = 1,
            )
            NetworkQualityTier.TEMPORARILY_UNREACHABLE -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 0,
                historyPageSteps = 0,
                completedUnreadPreloadSteps = 0,
                runningPreloadSteps = 0,
                maxPreloadCandidates = 0,
                relayPreloadConcurrency = 0,
                runningMinRefreshIntervalMs = Long.MAX_VALUE,
                adjacentPagePrefetchDepth = 0,
                perPreloadMaxBytes = 0L,
                perMinutePreloadMaxBytes = 0L,
                ordinaryReadConcurrency = 0,
                perDesktopBulkConcurrency = 0,
            )
        }
    }
}

/** Severity level emitted by [AdaptiveCongestionController]. */
public enum class CongestionLevel {
    NONE,
    MILD,
    MODERATE,
    SEVERE,
}

/**
 * Multi-signal congestion inputs combining transport health, scheduler queuing,
 * client decode backlog, and UI frame drops.
 */
public data class CongestionSignals(
    public val isReachable: Boolean = true,
    public val isExpensiveOrCellular: Boolean = false,
    public val isConstrainedLowData: Boolean = false,
    public val isLowPowerMode: Boolean = false,
    public val isTunnelDegraded: Boolean = false,
    public val queueWaitMs: Long = 0L,
    public val inFlightBytes: Long = 0L,
    public val controlRttMs: Long = 0L,
    public val ttfbMs: Long = 0L,
    public val throughputBytesPerSec: Long = 0L,
    public val timeoutRate: Double = 0.0,
    public val decodeBacklog: Int = 0,
    public val frameDropCount: Int = 0,
    public val enableSpeculativePreload: Boolean = ConnectionPowerPolicy.enableSpeculativePreload,
)

/** Actionable congestion output governing preloads, step window, and concurrency. */
public data class CongestionDecision(
    public val rawTargetTier: NetworkQualityTier,
    public val effectiveTier: NetworkQualityTier,
    public val congestionLevel: CongestionLevel,
    public val speculativePreloadPaused: Boolean,
    public val effectiveBudget: NetworkQualityBudget,
    public val ordinaryReadConcurrencyCap: Int,
    public val recoveryStepsRemaining: Int,
)

/**
 * Tracks isolated lightweight control-plane RTT, TTFB, throughput, sliding-window client timeout
 * rate, global + per-session EWMA payload bytes-per-step, and rolling 60s preload byte consumption.
 *
 * Control-plane RTT is kept strictly isolated from heavy trajectory reads so downloading
 * a media-rich step never falsely downgrades link quality.
 */
public class AdaptiveNetworkQualityTracker(
    private val clockMs: () -> Long = { currentTimeMillis() },
) {
    // Classification and budgeting call other protected accessors on the same thread.
    private val lock = TrackerLock()

    private data class PreloadByteSample(val timestampMs: Long, val bytes: Long)

    private class TargetQualityState {
        var controlEwmaRttMs: Double = 0.0
        var controlRttSampleCount: Int = 0
        val recentOutcomeTimedOut: ArrayDeque<Boolean> = ArrayDeque(OUTCOME_WINDOW_SIZE)
        var lastTunnelDegradedAtMs: Long = 0L
        var isTemporarilyUnreachable: Boolean = false
    }

    private var controlEwmaRttMs: Double = 0.0
    private var controlRttSampleCount: Int = 0
    private var ewmaTtfbMs: Double = 0.0
    private var ewmaThroughputBytesPerSec: Double = 0.0
    private var ewmaBytesPerStep: Double = DEFAULT_BYTES_PER_STEP.toDouble()
    private val ewmaBytesPerStepBySession = LinkedHashMap<String, Double>()
    private val targetStates = LinkedHashMap<String, TargetQualityState>()
    private val recentOutcomeTimedOut = ArrayDeque<Boolean>(OUTCOME_WINDOW_SIZE)
    private val preloadByteHistory = ArrayDeque<PreloadByteSample>()
    private var lastTunnelDegradedAtMs: Long = 0L

    private fun normalizeTargetId(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() }

    private fun getOrCreateTargetState(cleanTargetId: String): TargetQualityState {
        val existing = targetStates[cleanTargetId]
        if (existing != null) return existing
        if (targetStates.size >= MAX_TRACKED_TARGETS) {
            val eldest = targetStates.keys.firstOrNull()
            if (eldest != null) targetStates.remove(eldest)
        }
        return TargetQualityState().also { targetStates[cleanTargetId] = it }
    }

    /** Records RTT of a lightweight control-plane RPC (e.g. ListInstances / GetWorkspaceInfos / Heartbeat). */
    public fun recordControlRttSample(rttMs: Long, targetId: String? = null): Unit = lock.withLock {
        if (rttMs <= 0L) return
        val clamped = rttMs.coerceIn(1L, 30_000L).toDouble()
        controlEwmaRttMs = if (controlEwmaRttMs <= 0.0) {
            clamped
        } else {
            CONTROL_RTT_ALPHA * clamped + (1.0 - CONTROL_RTT_ALPHA) * controlEwmaRttMs
        }
        controlRttSampleCount += 1
        appendOutcome(recentOutcomeTimedOut, timedOut = false)
        normalizeTargetId(targetId)?.let { key ->
            val target = getOrCreateTargetState(key)
            target.controlEwmaRttMs = if (target.controlEwmaRttMs <= 0.0) {
                clamped
            } else {
                CONTROL_RTT_ALPHA * clamped + (1.0 - CONTROL_RTT_ALPHA) * target.controlEwmaRttMs
            }
            target.controlRttSampleCount += 1
            target.isTemporarilyUnreachable = false
            appendOutcome(target.recentOutcomeTimedOut, timedOut = false)
        }
    }

    /** Records time-to-first-byte (TTFB) for response/stream latency tracking. */
    public fun recordTtfbSample(ttfbMs: Long): Unit = lock.withLock {
        if (ttfbMs <= 0L) return
        val clamped = ttfbMs.coerceIn(1L, 30_000L).toDouble()
        ewmaTtfbMs = if (ewmaTtfbMs <= 0.0) {
            clamped
        } else {
            TTFB_ALPHA * clamped + (1.0 - TTFB_ALPHA) * ewmaTtfbMs
        }
    }

    /**
     * Records throughput (bytes/sec) from a bulk trajectory/attachment transfer WITHOUT
     * feeding download duration into lightweight [controlEwmaRttMs].
     */
    public fun recordBulkTransferSample(bytes: Long, elapsedMs: Long): Unit = lock.withLock {
        if (bytes <= 0L || elapsedMs <= 0L) return
        val bytesPerSec = ((bytes.toDouble() * 1_000.0) / elapsedMs.toDouble())
            .coerceIn(1_024.0, 200_000_000.0)
        ewmaThroughputBytesPerSec = if (ewmaThroughputBytesPerSec <= 0.0) {
            bytesPerSec
        } else {
            THROUGHPUT_ALPHA * bytesPerSec + (1.0 - THROUGHPUT_ALPHA) * ewmaThroughputBytesPerSec
        }
        recordRequestOutcome(timedOut = false)
    }

    /** Records whether a request suffered a client/gateway timeout or completed without timeout. */
    public fun recordRequestOutcome(timedOut: Boolean, targetId: String? = null): Unit = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        if (cleanTarget != null) {
            val target = getOrCreateTargetState(cleanTarget)
            appendOutcome(target.recentOutcomeTimedOut, timedOut = timedOut)
        } else {
            appendOutcome(recentOutcomeTimedOut, timedOut = timedOut)
        }
    }

    /** Marks a recent Relay tunnel-unavailable blip (e.g. HTTP 400 TUNNEL_UNAVAILABLE / 503). */
    public fun recordTunnelDegraded(nowMs: Long = clockMs(), targetId: String? = null): Unit = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        if (cleanTarget != null) {
            getOrCreateTargetState(cleanTarget).lastTunnelDegradedAtMs = nowMs
        } else {
            lastTunnelDegradedAtMs = nowMs
        }
    }

    /** Marks or clears a per-target `TEMPORARILY_UNREACHABLE` (cache-only) state until half-open probe succeeds. */
    public fun setTargetTemporarilyUnreachable(targetId: String, unreachable: Boolean): Unit = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId) ?: return
        getOrCreateTargetState(cleanTarget).isTemporarilyUnreachable = unreachable
    }

    public fun isTargetTemporarilyUnreachable(targetId: String?): Boolean = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId) ?: return false
        return targetStates[cleanTarget]?.isTemporarilyUnreachable == true
    }

    private fun appendOutcome(queue: ArrayDeque<Boolean>, timedOut: Boolean) {
        if (queue.size >= OUTCOME_WINDOW_SIZE) {
            queue.removeFirst()
        }
        queue.addLast(timedOut)
    }

    /**
     * Updates global EWMA payload size per step and, when [cascadeId] is supplied, the
     * per-session EWMA so media/log-heavy chats shrink their own step window without penalizing
     * lightweight text chats.
     */
    public fun recordPayloadBytesPerStep(
        payloadBytes: Long,
        stepCount: Int,
        cascadeId: String? = null,
    ): Unit = lock.withLock {
        if (payloadBytes <= 0L || stepCount <= 0) return
        val sample = (payloadBytes.toDouble() / stepCount.toDouble()).coerceIn(256.0, 512_000.0)
        ewmaBytesPerStep = BYTES_PER_STEP_ALPHA * sample + (1.0 - BYTES_PER_STEP_ALPHA) * ewmaBytesPerStep
        val sessionKey = cascadeId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val prev = ewmaBytesPerStepBySession.remove(sessionKey)
        val updated = if (prev == null) {
            sample
        } else {
            BYTES_PER_STEP_ALPHA * sample + (1.0 - BYTES_PER_STEP_ALPHA) * prev
        }
        ewmaBytesPerStepBySession[sessionKey] = updated
        if (ewmaBytesPerStepBySession.size > MAX_TRACKED_SESSIONS) {
            val eldestKey = ewmaBytesPerStepBySession.keys.firstOrNull()
            if (eldestKey != null) {
                ewmaBytesPerStepBySession.remove(eldestKey)
            }
        }
    }

    /** Records bytes consumed by a background preload transfer for the rolling 1-minute budget. */
    public fun recordPreloadBytes(bytes: Long, nowMs: Long = clockMs()): Unit = lock.withLock {
        if (bytes <= 0L) return
        pruneExpiredPreloadBytes(nowMs)
        preloadByteHistory.addLast(PreloadByteSample(nowMs, bytes))
    }

    public fun preloadBytesInLastMinute(nowMs: Long = clockMs()): Long = lock.withLock {
        pruneExpiredPreloadBytes(nowMs)
        var total = 0L
        for (sample in preloadByteHistory) {
            total += sample.bytes
        }
        return total
    }

    public fun currentControlEwmaRttMs(targetId: String? = null): Long = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        val target = cleanTarget?.let { targetStates[it] }
        return if (target != null && target.controlRttSampleCount > 0) {
            target.controlEwmaRttMs.roundToLong()
        } else {
            controlEwmaRttMs.roundToLong()
        }
    }

    public fun controlRttSampleCount(targetId: String? = null): Int = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        val target = cleanTarget?.let { targetStates[it] }
        return if (target != null && target.controlRttSampleCount > 0) {
            target.controlRttSampleCount
        } else {
            controlRttSampleCount
        }
    }

    public fun currentTtfbEwmaMs(): Long = lock.withLock { ewmaTtfbMs.roundToLong() }

    public fun currentThroughputBytesPerSec(): Long = lock.withLock { ewmaThroughputBytesPerSec.roundToLong() }

    public fun currentEwmaBytesPerStep(cascadeId: String? = null): Long = lock.withLock {
        val sessionKey = cascadeId?.trim()?.takeIf { it.isNotEmpty() }
        val raw = if (sessionKey != null) {
            ewmaBytesPerStepBySession[sessionKey] ?: ewmaBytesPerStep
        } else {
            ewmaBytesPerStep
        }
        return raw.roundToLong().coerceAtLeast(256L)
    }

    public fun currentTimeoutRate(targetId: String? = null): Double = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        val targetQueue = cleanTarget?.let { targetStates[it]?.recentOutcomeTimedOut }
        val queue = if (targetQueue != null && targetQueue.isNotEmpty()) targetQueue else recentOutcomeTimedOut
        if (queue.isEmpty()) return 0.0
        val timeouts = queue.count { it }
        return timeouts.toDouble() / queue.size.toDouble()
    }

    public fun currentTimeoutCount(targetId: String? = null): Int = lock.withLock {
        recentTimeoutCount(targetId)
    }

    private fun recentTimeoutCount(targetId: String? = null): Int {
        val cleanTarget = normalizeTargetId(targetId)
        val targetQueue = cleanTarget?.let { targetStates[it]?.recentOutcomeTimedOut }
        val queue = if (targetQueue != null && targetQueue.isNotEmpty()) targetQueue else recentOutcomeTimedOut
        return queue.count { it }
    }

    public fun isTunnelRecentlyDegraded(nowMs: Long = clockMs(), targetId: String? = null): Boolean = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        if (cleanTarget != null) {
            val targetTs = targetStates[cleanTarget]?.lastTunnelDegradedAtMs ?: 0L
            if (targetTs > 0L && (nowMs - targetTs) in 0L..TUNNEL_DEGRADED_WINDOW_MS) {
                return true
            }
        }
        return lastTunnelDegradedAtMs > 0L && (nowMs - lastTunnelDegradedAtMs) in 0L..TUNNEL_DEGRADED_WINDOW_MS
    }

    public fun classify(
        isReachable: Boolean,
        isExpensiveOrCellular: Boolean,
        isConstrainedLowData: Boolean,
        isTunnelDegraded: Boolean = false,
        nowMs: Long = clockMs(),
        isLowPowerMode: Boolean = false,
        enableSpeculativePreload: Boolean = ConnectionPowerPolicy.enableSpeculativePreload,
        isCloudRelay: Boolean = false,
    ): NetworkQualityBudget = classifyForTarget(
        targetId = null,
        isReachable = isReachable,
        isExpensiveOrCellular = isExpensiveOrCellular,
        isConstrainedLowData = isConstrainedLowData,
        isTunnelDegraded = isTunnelDegraded,
        isCircuitOpen = false,
        nowMs = nowMs,
        isLowPowerMode = isLowPowerMode,
        enableSpeculativePreload = enableSpeculativePreload,
        isCloudRelay = isCloudRelay,
    )

    /**
     * Per-target network quality classification with conservative cold start:
     * - If [isCircuitOpen] or [targetId] is marked `TEMPORARILY_UNREACHABLE`, returns a cache-only
     *   [NetworkQualityTier.TEMPORARILY_UNREACHABLE] budget (`ordinaryReadConcurrency == 0`) until a
     *   half-open probe succeeds.
     * - With 0 RTT samples (`rttMs == 0L`), NEVER treats `0ms` as `EXCELLENT_WIFI`; starts
     *   conservatively at [NetworkQualityTier.NORMAL_WIFI] (or `CELLULAR_5G` / `WEAK` if metered/constrained).
     * - When [isCloudRelay] is `true`, uses relay-calibrated RTT/timeout thresholds so healthy
     *   multi-hop Cloud Relay links (typical p50 450–850ms) are not misclassified as `WEAK`.
     */
    public fun classifyForTarget(
        targetId: String?,
        isReachable: Boolean,
        isExpensiveOrCellular: Boolean,
        isConstrainedLowData: Boolean,
        isTunnelDegraded: Boolean = false,
        isCircuitOpen: Boolean = false,
        nowMs: Long = clockMs(),
        isLowPowerMode: Boolean = false,
        enableSpeculativePreload: Boolean = ConnectionPowerPolicy.enableSpeculativePreload,
        isCloudRelay: Boolean = false,
    ): NetworkQualityBudget = lock.withLock {
        val cleanTarget = normalizeTargetId(targetId)
        val targetState = cleanTarget?.let { targetStates[it] }
        if (isCircuitOpen || targetState?.isTemporarilyUnreachable == true) {
            return NetworkQualityBudget.forTier(NetworkQualityTier.TEMPORARILY_UNREACHABLE)
        }
        if (!isReachable) {
            return NetworkQualityBudget.forTier(NetworkQualityTier.VERY_WEAK)
        }
        val timeoutRate = currentTimeoutRate(cleanTarget)
        val timeoutCount = recentTimeoutCount(cleanTarget)
        val sampleCount = controlRttSampleCount(cleanTarget)
        val rttMs = currentControlEwmaRttMs(cleanTarget)
        val tunnelBad = isTunnelDegraded || isTunnelRecentlyDegraded(nowMs, cleanTarget)

        val veryWeakTimeoutRate = if (isCloudRelay) 0.45 else 0.40
        val veryWeakRttMs = if (isCloudRelay) 4_500L else 2_500L
        val weakTimeoutRate = if (isCloudRelay) 0.25 else 0.20
        val weakRttMs = if (isCloudRelay) 2_500L else 1_200L
        val excellentRttMaxMs = if (isCloudRelay) 900L else 350L
        val excellentTimeoutRateMax = if (isCloudRelay) 0.08 else 0.05

        val tier = when {
            (timeoutRate >= veryWeakTimeoutRate && timeoutCount >= 2) || rttMs >= veryWeakRttMs || tunnelBad -> NetworkQualityTier.VERY_WEAK
            isConstrainedLowData || timeoutRate >= weakTimeoutRate || rttMs >= weakRttMs -> NetworkQualityTier.WEAK
            isExpensiveOrCellular -> NetworkQualityTier.CELLULAR_5G
            sampleCount > 0 && rttMs in 1L..excellentRttMaxMs && timeoutRate < excellentTimeoutRateMax -> NetworkQualityTier.EXCELLENT_WIFI
            else -> NetworkQualityTier.NORMAL_WIFI
        }
        val base = NetworkQualityBudget.forTier(tier)
        return if (isLowPowerMode || !enableSpeculativePreload) {
            base.withoutSpeculativePreload()
        } else {
            base
        }
    }

    /**
     * Dynamically scales a requested step window down when media/log-heavy chats produce large
     * [currentEwmaBytesPerStep] (using per-session bytes/step when [cascadeId] is provided)
     * so single responses stay within byte budget.
     */
    public fun effectiveStepWindow(
        requestedSteps: Int,
        budget: NetworkQualityBudget,
        isPreload: Boolean,
        cascadeId: String? = null,
    ): Int = lock.withLock {
        if (requestedSteps <= 0) return 0
        val bytesPerStep = currentEwmaBytesPerStep(cascadeId)
        val maxBytes = if (isPreload) {
            if (!budget.allowBackgroundPreload) return 0
            budget.perPreloadMaxBytes
        } else {
            when (budget.tier) {
                NetworkQualityTier.EXCELLENT_WIFI -> 2_097_152L // 2 MiB
                NetworkQualityTier.NORMAL_WIFI -> 1_048_576L    // 1 MiB
                NetworkQualityTier.CELLULAR_5G -> 524_288L      // 512 KiB
                NetworkQualityTier.WEAK -> 262_144L             // 256 KiB
                NetworkQualityTier.VERY_WEAK -> 131_072L        // 128 KiB
                NetworkQualityTier.TEMPORARILY_UNREACHABLE -> 0L
            }
        }
        if (maxBytes <= 0L) return 0
        val maxAffordableSteps = (maxBytes / bytesPerStep).toInt()
        val floor = if (isPreload) MIN_PRELOAD_STEP_FLOOR else MIN_INTERACTIVE_STEP_FLOOR
        return requestedSteps.coerceAtMost(maxAffordableSteps.coerceAtLeast(floor)).coerceAtLeast(floor)
    }

    /** Returns `true` when both per-preload and rolling 1-minute byte budgets allow this preload. */
    public fun canAffordPreload(
        stepCount: Int,
        budget: NetworkQualityBudget,
        nowMs: Long = clockMs(),
        cascadeId: String? = null,
    ): Boolean = lock.withLock {
        if (!budget.allowBackgroundPreload || stepCount <= 0) return false
        val estimatedBytes = stepCount.toLong() * currentEwmaBytesPerStep(cascadeId)
        if (estimatedBytes > budget.perPreloadMaxBytes) return false
        return preloadBytesInLastMinute(nowMs) + estimatedBytes <= budget.perMinutePreloadMaxBytes
    }

    public fun reset(): Unit = lock.withLock {
        controlEwmaRttMs = 0.0
        controlRttSampleCount = 0
        ewmaTtfbMs = 0.0
        ewmaThroughputBytesPerSec = 0.0
        ewmaBytesPerStep = DEFAULT_BYTES_PER_STEP.toDouble()
        ewmaBytesPerStepBySession.clear()
        targetStates.clear()
        recentOutcomeTimedOut.clear()
        preloadByteHistory.clear()
        lastTunnelDegradedAtMs = 0L
    }

    private fun pruneExpiredPreloadBytes(nowMs: Long) {
        val cutoff = nowMs - 60_000L
        while (preloadByteHistory.isNotEmpty() && preloadByteHistory.first().timestampMs < cutoff) {
            preloadByteHistory.removeFirst()
        }
    }

    public companion object {
        public const val DEFAULT_BYTES_PER_STEP: Long = 2_048L
        private const val CONTROL_RTT_ALPHA: Double = 0.30
        private const val TTFB_ALPHA: Double = 0.30
        private const val THROUGHPUT_ALPHA: Double = 0.25
        private const val BYTES_PER_STEP_ALPHA: Double = 0.25
        private const val OUTCOME_WINDOW_SIZE: Int = 20
        private const val TUNNEL_DEGRADED_WINDOW_MS: Long = 25_000L
        private const val MIN_INTERACTIVE_STEP_FLOOR: Int = 5
        private const val MIN_PRELOAD_STEP_FLOOR: Int = 5
        private const val MAX_TRACKED_SESSIONS: Int = 64
        private const val MAX_TRACKED_TARGETS: Int = 32
    }
}

/**
 * Stateful congestion controller with fast-drop downgrade and gradual 1-tier-at-a-time recovery.
 *
 * Downgrade progression:
 * 1. Mild congestion -> immediately stop speculative preloads.
 * 2. Moderate congestion -> stop preloads + drop to WEAK (shrink window + concurrency = 1).
 * 3. Severe congestion -> stop preloads + drop to VERY_WEAK (min window 8/5 + concurrency = 1).
 *
 * Recovery progression:
 * Requires sustained healthy stability ([recoveryHoldDurationMs] and [minHealthySamplesForStepUp])
 * before stepping up **at most 1 tier at a time** (`VERY_WEAK -> WEAK -> CELLULAR_5G -> NORMAL_WIFI -> EXCELLENT_WIFI`).
 */
public class AdaptiveCongestionController(
    private val clockMs: () -> Long = { currentTimeMillis() },
    private val recoveryHoldDurationMs: Long = DEFAULT_RECOVERY_HOLD_MS,
    private val minHealthySamplesForStepUp: Int = DEFAULT_MIN_HEALTHY_SAMPLES,
    initialTier: NetworkQualityTier = NetworkQualityTier.NORMAL_WIFI,
) {
    private var currentTier: NetworkQualityTier = initialTier
    private var lastCongestionLevel: CongestionLevel = CongestionLevel.NONE
    private var stableSinceMs: Long? = null
    private var consecutiveHealthySamples: Int = 0
    private var hasObservedRttSample: Boolean = false

    public fun currentEffectiveTier(): NetworkQualityTier = currentTier

    public fun currentCongestionLevel(): CongestionLevel = lastCongestionLevel

    public fun evaluate(
        signals: CongestionSignals,
        nowMs: Long = clockMs(),
    ): CongestionDecision {
        if (signals.controlRttMs > 0L) {
            hasObservedRttSample = true
        }
        val rawTier = classifyRawTier(signals)
        val congestionLevel = classifyCongestionLevel(signals)
        val congestionFloorTier = when (congestionLevel) {
            CongestionLevel.NONE -> rawTier
            CongestionLevel.MILD -> rawTier
            CongestionLevel.MODERATE -> NetworkQualityTier.worseOf(rawTier, NetworkQualityTier.WEAK)
            CongestionLevel.SEVERE -> NetworkQualityTier.VERY_WEAK
        }

        val unmeasuredExplicitInitial = !hasObservedRttSample &&
            signals.controlRttMs <= 0L &&
            congestionLevel == CongestionLevel.NONE &&
            rawTier == NetworkQualityTier.NORMAL_WIFI &&
            currentTier == NetworkQualityTier.EXCELLENT_WIFI

        if (congestionFloorTier.rank > currentTier.rank && !unmeasuredExplicitInitial) {
            // Fast downgrade: immediately drop to the congested/degraded tier with zero delay.
            currentTier = congestionFloorTier
            stableSinceMs = null
            consecutiveHealthySamples = 0
        } else if (congestionFloorTier.rank < currentTier.rank) {
            // Gradual 1-tier-at-a-time recovery: only advance after sustained healthy stability.
            if (congestionLevel == CongestionLevel.NONE) {
                val anchor = stableSinceMs
                if (anchor == null) {
                    stableSinceMs = nowMs
                    consecutiveHealthySamples = 1
                } else {
                    consecutiveHealthySamples += 1
                    val elapsed = (nowMs - anchor).coerceAtLeast(0L)
                    if (elapsed >= recoveryHoldDurationMs && consecutiveHealthySamples >= minHealthySamplesForStepUp) {
                        currentTier = currentTier.stepUpOneTier()
                        stableSinceMs = if (currentTier.rank > congestionFloorTier.rank) nowMs else null
                        consecutiveHealthySamples = 0
                    }
                }
            } else {
                // Any residual congestion resets stability timer.
                stableSinceMs = null
                consecutiveHealthySamples = 0
            }
        } else {
            // Stable at target tier.
            if (congestionLevel != CongestionLevel.NONE) {
                stableSinceMs = null
                consecutiveHealthySamples = 0
            }
        }

        lastCongestionLevel = congestionLevel

        val baseBudget = NetworkQualityBudget.forTier(currentTier)
        val speculativePaused = !signals.enableSpeculativePreload ||
            signals.isConstrainedLowData ||
            signals.isLowPowerMode ||
            congestionLevel != CongestionLevel.NONE ||
            !baseBudget.allowBackgroundPreload

        val effectiveBudget = when {
            speculativePaused && congestionLevel == CongestionLevel.MILD -> {
                baseBudget.withoutSpeculativePreload().copy(
                    ordinaryReadConcurrency = baseBudget.ordinaryReadConcurrency.coerceAtMost(2),
                )
            }
            speculativePaused -> baseBudget.withoutSpeculativePreload()
            else -> baseBudget
        }

        return CongestionDecision(
            rawTargetTier = rawTier,
            effectiveTier = currentTier,
            congestionLevel = congestionLevel,
            speculativePreloadPaused = speculativePaused,
            effectiveBudget = effectiveBudget,
            ordinaryReadConcurrencyCap = effectiveBudget.ordinaryReadConcurrency,
            recoveryStepsRemaining = (currentTier.rank - rawTier.rank).coerceAtLeast(0),
        )
    }

    public fun reset(tier: NetworkQualityTier = NetworkQualityTier.NORMAL_WIFI) {
        currentTier = tier
        lastCongestionLevel = CongestionLevel.NONE
        stableSinceMs = null
        consecutiveHealthySamples = 0
        hasObservedRttSample = false
    }

    private fun classifyRawTier(s: CongestionSignals): NetworkQualityTier = when {
        !s.isReachable || s.isTunnelDegraded || s.timeoutRate >= 0.40 || s.controlRttMs >= 2_500L ->
            NetworkQualityTier.VERY_WEAK
        s.isConstrainedLowData || s.timeoutRate >= 0.20 || s.controlRttMs >= 1_200L ->
            NetworkQualityTier.WEAK
        s.isExpensiveOrCellular ->
            NetworkQualityTier.CELLULAR_5G
        s.controlRttMs in 1L..350L && s.timeoutRate < 0.05 ->
            NetworkQualityTier.EXCELLENT_WIFI
        else ->
            NetworkQualityTier.NORMAL_WIFI
    }

    private fun classifyCongestionLevel(s: CongestionSignals): CongestionLevel = when {
        !s.isReachable ||
            s.isTunnelDegraded ||
            s.timeoutRate >= 0.40 ||
            s.controlRttMs >= 2_500L ||
            s.queueWaitMs >= SEVERE_QUEUE_WAIT_MS ||
            s.ttfbMs >= SEVERE_TTFB_MS ||
            s.decodeBacklog >= SEVERE_DECODE_BACKLOG ||
            s.frameDropCount >= SEVERE_FRAME_DROPS ->
            CongestionLevel.SEVERE
        s.timeoutRate >= 0.20 ||
            s.controlRttMs >= 1_200L ||
            s.queueWaitMs >= MODERATE_QUEUE_WAIT_MS ||
            s.ttfbMs >= MODERATE_TTFB_MS ||
            (s.throughputBytesPerSec in 1L..MODERATE_LOW_THROUGHPUT_BPS) ||
            s.inFlightBytes >= MODERATE_IN_FLIGHT_BYTES ||
            s.decodeBacklog >= MODERATE_DECODE_BACKLOG ||
            s.frameDropCount >= MODERATE_FRAME_DROPS ->
            CongestionLevel.MODERATE
        s.queueWaitMs >= MILD_QUEUE_WAIT_MS ||
            s.ttfbMs >= MILD_TTFB_MS ||
            s.inFlightBytes >= MILD_IN_FLIGHT_BYTES ||
            s.decodeBacklog >= MILD_DECODE_BACKLOG ||
            s.frameDropCount >= MILD_FRAME_DROPS ->
            CongestionLevel.MILD
        else ->
            CongestionLevel.NONE
    }

    public companion object {
        public const val DEFAULT_RECOVERY_HOLD_MS: Long = 15_000L
        public const val DEFAULT_MIN_HEALTHY_SAMPLES: Int = 2

        public const val MILD_QUEUE_WAIT_MS: Long = 250L
        public const val MODERATE_QUEUE_WAIT_MS: Long = 600L
        public const val SEVERE_QUEUE_WAIT_MS: Long = 1_500L

        public const val MILD_TTFB_MS: Long = 1_000L
        public const val MODERATE_TTFB_MS: Long = 1_800L
        public const val SEVERE_TTFB_MS: Long = 3_500L

        public const val MODERATE_LOW_THROUGHPUT_BPS: Long = 131_072L // 128 KiB/s
        public const val MILD_IN_FLIGHT_BYTES: Long = 1_572_864L      // 1.5 MiB
        public const val MODERATE_IN_FLIGHT_BYTES: Long = 3_145_728L // 3 MiB

        public const val MILD_DECODE_BACKLOG: Int = 16
        public const val MODERATE_DECODE_BACKLOG: Int = 32
        public const val SEVERE_DECODE_BACKLOG: Int = 64

        public const val MILD_FRAME_DROPS: Int = 3
        public const val MODERATE_FRAME_DROPS: Int = 6
        public const val SEVERE_FRAME_DROPS: Int = 12
    }
}
