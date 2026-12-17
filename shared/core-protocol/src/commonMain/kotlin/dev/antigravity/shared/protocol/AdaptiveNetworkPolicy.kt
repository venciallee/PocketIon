package dev.antigravity.shared.protocol

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Five-tier adaptive network quality classification used to size initial chat windows,
 * on-demand history pages, and background smart-preload byte budgets.
 */
public enum class NetworkQualityTier {
    EXCELLENT_WIFI,
    NORMAL_WIFI,
    CELLULAR_5G,
    WEAK,
    VERY_WEAK,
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
) {
    public val allowBackgroundPreload: Boolean
        get() = maxPreloadCandidates > 0 && perPreloadMaxBytes > 0L && perMinutePreloadMaxBytes > 0L

    public companion object {
        public fun forTier(tier: NetworkQualityTier): NetworkQualityBudget = when (tier) {
            NetworkQualityTier.EXCELLENT_WIFI -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 50,
                historyPageSteps = 50,
                completedUnreadPreloadSteps = 30,
                runningPreloadSteps = 20,
                maxPreloadCandidates = 8,
                relayPreloadConcurrency = 1,
                runningMinRefreshIntervalMs = 15_000L,
                adjacentPagePrefetchDepth = 1,
                perPreloadMaxBytes = 1_048_576L,      // 1 MB
                perMinutePreloadMaxBytes = 8_388_608L, // 8 MB / min
            )
            NetworkQualityTier.NORMAL_WIFI -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 40,
                historyPageSteps = 30,
                completedUnreadPreloadSteps = 20,
                runningPreloadSteps = 15,
                maxPreloadCandidates = 5,
                relayPreloadConcurrency = 1,
                runningMinRefreshIntervalMs = 30_000L,
                adjacentPagePrefetchDepth = 1,
                perPreloadMaxBytes = 524_288L,         // 512 KB
                perMinutePreloadMaxBytes = 3_145_728L, // 3 MB / min
            )
            NetworkQualityTier.CELLULAR_5G -> NetworkQualityBudget(
                tier = tier,
                initialWindowSteps = 30,
                historyPageSteps = 20,
                completedUnreadPreloadSteps = 12,
                runningPreloadSteps = 8,
                maxPreloadCandidates = 2,
                relayPreloadConcurrency = 1,
                runningMinRefreshIntervalMs = 60_000L,
                adjacentPagePrefetchDepth = 0,
                perPreloadMaxBytes = 262_144L,         // 256 KB
                perMinutePreloadMaxBytes = 1_048_576L, // 1 MB / min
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
            )
        }
    }
}

/**
 * Tracks isolated lightweight control-plane RTT, sliding-window client timeout rate,
 * EWMA payload bytes-per-step, and rolling 60s preload byte consumption.
 *
 * Control-plane RTT is kept strictly isolated from heavy trajectory reads so downloading
 * a media-rich step never falsely downgrades link quality.
 */
public class AdaptiveNetworkQualityTracker(
    private val clockMs: () -> Long = { currentTimeMillis() },
) {
    private data class PreloadByteSample(val timestampMs: Long, val bytes: Long)

    private var controlEwmaRttMs: Double = 0.0
    private var ewmaThroughputBytesPerSec: Double = 0.0
    private var ewmaBytesPerStep: Double = DEFAULT_BYTES_PER_STEP.toDouble()
    private val recentOutcomeTimedOut = ArrayDeque<Boolean>(OUTCOME_WINDOW_SIZE)
    private val preloadByteHistory = ArrayDeque<PreloadByteSample>()
    private var lastTunnelDegradedAtMs: Long = 0L

    /** Records RTT of a lightweight control-plane RPC (e.g. ListInstances / GetWorkspaceInfos / Heartbeat). */
    public fun recordControlRttSample(rttMs: Long) {
        if (rttMs <= 0L) return
        val clamped = rttMs.coerceIn(1L, 30_000L).toDouble()
        controlEwmaRttMs = if (controlEwmaRttMs <= 0.0) {
            clamped
        } else {
            CONTROL_RTT_ALPHA * clamped + (1.0 - CONTROL_RTT_ALPHA) * controlEwmaRttMs
        }
        recordRequestOutcome(timedOut = false)
    }

    /**
     * Records throughput (bytes/sec) from a bulk trajectory/attachment transfer WITHOUT
     * feeding download duration into lightweight [controlEwmaRttMs].
     */
    public fun recordBulkTransferSample(bytes: Long, elapsedMs: Long) {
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
    public fun recordRequestOutcome(timedOut: Boolean) {
        if (recentOutcomeTimedOut.size >= OUTCOME_WINDOW_SIZE) {
            recentOutcomeTimedOut.removeFirst()
        }
        recentOutcomeTimedOut.addLast(timedOut)
    }

    /** Marks a recent Relay tunnel-unavailable blip (e.g. HTTP 400 TUNNEL_UNAVAILABLE / 503). */
    public fun recordTunnelDegraded(nowMs: Long = clockMs()) {
        lastTunnelDegradedAtMs = nowMs
    }

    /** Updates EWMA payload size per step from actual step-page or stream responses. */
    public fun recordPayloadBytesPerStep(payloadBytes: Long, stepCount: Int) {
        if (payloadBytes <= 0L || stepCount <= 0) return
        val sample = (payloadBytes.toDouble() / stepCount.toDouble()).coerceIn(256.0, 512_000.0)
        ewmaBytesPerStep = BYTES_PER_STEP_ALPHA * sample + (1.0 - BYTES_PER_STEP_ALPHA) * ewmaBytesPerStep
    }

    /** Records bytes consumed by a background preload transfer for the rolling 1-minute budget. */
    public fun recordPreloadBytes(bytes: Long, nowMs: Long = clockMs()) {
        if (bytes <= 0L) return
        pruneExpiredPreloadBytes(nowMs)
        preloadByteHistory.addLast(PreloadByteSample(nowMs, bytes))
    }

    public fun preloadBytesInLastMinute(nowMs: Long = clockMs()): Long {
        pruneExpiredPreloadBytes(nowMs)
        var total = 0L
        for (sample in preloadByteHistory) {
            total += sample.bytes
        }
        return total
    }

    public fun currentControlEwmaRttMs(): Long = controlEwmaRttMs.roundToLong()

    public fun currentThroughputBytesPerSec(): Long = ewmaThroughputBytesPerSec.roundToLong()

    public fun currentEwmaBytesPerStep(): Long = ewmaBytesPerStep.roundToLong().coerceAtLeast(256L)

    public fun currentTimeoutRate(): Double {
        if (recentOutcomeTimedOut.isEmpty()) return 0.0
        val timeouts = recentOutcomeTimedOut.count { it }
        return timeouts.toDouble() / recentOutcomeTimedOut.size.toDouble()
    }

    public fun isTunnelRecentlyDegraded(nowMs: Long = clockMs()): Boolean =
        lastTunnelDegradedAtMs > 0L && (nowMs - lastTunnelDegradedAtMs) in 0L..TUNNEL_DEGRADED_WINDOW_MS

    public fun classify(
        isReachable: Boolean,
        isExpensiveOrCellular: Boolean,
        isConstrainedLowData: Boolean,
        isTunnelDegraded: Boolean = false,
        nowMs: Long = clockMs(),
    ): NetworkQualityBudget {
        if (!isReachable) {
            return NetworkQualityBudget.forTier(NetworkQualityTier.VERY_WEAK)
        }
        val timeoutRate = currentTimeoutRate()
        val rttMs = currentControlEwmaRttMs()
        val tunnelBad = isTunnelDegraded || isTunnelRecentlyDegraded(nowMs)

        val tier = when {
            timeoutRate >= 0.40 || rttMs >= 2_500L || tunnelBad -> NetworkQualityTier.VERY_WEAK
            isConstrainedLowData || timeoutRate >= 0.20 || rttMs >= 1_200L -> NetworkQualityTier.WEAK
            isExpensiveOrCellular -> NetworkQualityTier.CELLULAR_5G
            rttMs <= 350L && timeoutRate < 0.05 -> NetworkQualityTier.EXCELLENT_WIFI
            else -> NetworkQualityTier.NORMAL_WIFI
        }
        return NetworkQualityBudget.forTier(tier)
    }

    /**
     * Dynamically scales a requested step window down when media/log-heavy chats produce large
     * [currentEwmaBytesPerStep] so single responses stay within byte budget.
     */
    public fun effectiveStepWindow(
        requestedSteps: Int,
        budget: NetworkQualityBudget,
        isPreload: Boolean,
    ): Int {
        if (requestedSteps <= 0) return 0
        val bytesPerStep = currentEwmaBytesPerStep()
        val maxBytes = if (isPreload) {
            if (!budget.allowBackgroundPreload) return 0
            budget.perPreloadMaxBytes
        } else {
            // Interactive foreground reads allow slightly more headroom than background preload,
            // while still bounding giant media-heavy turns on slow/cellular links.
            when (budget.tier) {
                NetworkQualityTier.EXCELLENT_WIFI -> 2_097_152L // 2 MB
                NetworkQualityTier.NORMAL_WIFI -> 1_048_576L    // 1 MB
                NetworkQualityTier.CELLULAR_5G -> 524_288L      // 512 KB
                NetworkQualityTier.WEAK -> 262_144L             // 256 KB
                NetworkQualityTier.VERY_WEAK -> 131_072L        // 128 KB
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
    ): Boolean {
        if (!budget.allowBackgroundPreload || stepCount <= 0) return false
        val estimatedBytes = stepCount.toLong() * currentEwmaBytesPerStep()
        if (estimatedBytes > budget.perPreloadMaxBytes) return false
        return preloadBytesInLastMinute(nowMs) + estimatedBytes <= budget.perMinutePreloadMaxBytes
    }

    public fun reset() {
        controlEwmaRttMs = 0.0
        ewmaThroughputBytesPerSec = 0.0
        ewmaBytesPerStep = DEFAULT_BYTES_PER_STEP.toDouble()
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
        private const val THROUGHPUT_ALPHA: Double = 0.25
        private const val BYTES_PER_STEP_ALPHA: Double = 0.25
        private const val OUTCOME_WINDOW_SIZE: Int = 20
        private const val TUNNEL_DEGRADED_WINDOW_MS: Long = 25_000L
        private const val MIN_INTERACTIVE_STEP_FLOOR: Int = 5
        private const val MIN_PRELOAD_STEP_FLOOR: Int = 5
    }
}
