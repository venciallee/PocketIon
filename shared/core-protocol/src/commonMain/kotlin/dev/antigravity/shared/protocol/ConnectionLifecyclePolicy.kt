package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.UeWords
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Lifecycle state of the backend connectivity state machine.
 */
public sealed interface ConnectionLifecyclePhase {
    public data object Disconnected : ConnectionLifecyclePhase
    public data object Suspended : ConnectionLifecyclePhase
    public data object NoNetwork : ConnectionLifecyclePhase
    public data object Connecting : ConnectionLifecyclePhase
    public data object OnlineIdle : ConnectionLifecyclePhase
    public data object OnlineStreaming : ConnectionLifecyclePhase
    public data class OfflineBackoff(
        public val attempt: Int,
        public val nextRetrySeconds: Double,
    ) : ConnectionLifecyclePhase

    public val isOfflineBackoff: Boolean
        get() = this is OfflineBackoff
}

/**
 * Centralized, power-aware scheduling policy for mobile heartbeat, step streaming,
 * offline detection debounce, and exponential reconnect backoff.
 */
public object ConnectionPowerPolicy {
    /**
     * Internal Shared KMP rollback flag for self-learning smart heartbeat intervals.
     *
     * When `false`, ONLY the self-learning interval reverts to fixed baseline intervals;
     * passive heartbeat deferral, unified 4-evidence state management, generation isolation,
     * in-flight probe coalescing, and bounded history protection remain active.
     * Intentionally internal (no user-facing Settings toggle, no remote config service).
     */
    @kotlin.concurrent.Volatile
    public var enableAdaptiveHeartbeat: Boolean = true

    public val offlineBackoffScheduleSeconds: List<Double> = listOf(2.0, 4.0, 8.0, 16.0, 32.0, 60.0)
    public const val MAX_OFFLINE_BACKOFF_SECONDS: Double = 60.0
    public const val MAX_LOW_POWER_OFFLINE_BACKOFF_SECONDS: Double = 120.0
    public const val MIN_STREAM_REOPEN_SPACING_SECONDS: Double = 3.0
    public const val NETWORK_UNSATISFIED_DEBOUNCE_MS: Long = 3_000L
    public const val NETWORK_HANDOFF_SETTLE_MS: Long = 1_500L
    public const val SHORT_BACKGROUND_GRACE_MS: Long = 12_000L
    public const val SOFT_OFFLINE_RECHECK_DELAY_MS: Long = 2_500L
    public const val STREAM_SHORT_POLL_DEGRADATION_THRESHOLD: Int = 3
    public const val STREAM_SHORT_POLL_DEGRADED_RETRY_MS: Long = 60_000L
    public const val STREAM_ACTIVE_SILENCE_WATCHDOG_MS: Long = 45_000L
    public const val STREAM_IDLE_SILENCE_PROBE_MS: Long = 90_000L
    public const val STREAM_FIRST_FRAME_TIMEOUT_MS: Long = 20_000L
    public const val STREAM_FAST_RECOVERY_SUCCESS_THRESHOLD: Int = 2
    public const val STREAM_FAST_RECOVERY_MAX_RTT_MS: Long = 2_000L
    public const val METADATA_SHEDDING_FAILURE_THRESHOLD: Int = 2
    public const val METADATA_SHEDDING_COOLDOWN_MS: Long = 15_000L
    public const val POST_RESET_PREWARM_WAIT_CAP_MS: Long = 1_200L
    public const val EWMA_RTT_ALPHA: Double = 0.25
    public const val EWMA_WEAK_NETWORK_RTT_MS: Long = 2_500L
    public const val ADAPTIVE_UNARY_TIMEOUT_MIN_MS: Long = 8_000L
    public const val ADAPTIVE_UNARY_TIMEOUT_MAX_MS: Long = 20_000L
    public const val RETRY_AFTER_MIN_MS: Long = 1_000L
    public const val RETRY_AFTER_MAX_MS: Long = 30_000L
    public const val WORKSPACE_INFOS_MICRO_CACHE_TTL_MS: Long = 20_000L
    public const val LOW_VOLATILITY_METADATA_MICRO_CACHE_TTL_MS: Long = 60_000L

    /**
     * Internal rollback flag controlling speculative background preloads (P3/P4/P5).
     * Disabling this flag stops all speculative background work while keeping all
     * interactive P0/P1/P2 user operations intact. Not exposed as a user Settings toggle.
     */
    @kotlin.concurrent.Volatile
    public var enableSpeculativePreload: Boolean = true

    public fun onlineHeartbeatIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
        isExpensiveNetwork: Boolean,
        isStreamHealthy: Boolean,
    ): Double {
        val base = when (channel) {
            RemoteConnectionChannel.CLOUD_RELAY ->
                if (isStreamHealthy) {
                    if (isExpensiveNetwork) 45.0 else 30.0
                } else {
                    if (isExpensiveNetwork) 20.0 else 15.0
                }
            RemoteConnectionChannel.DIRECT_HOST ->
                if (isStreamHealthy) 15.0 else 8.0
        }
        return if (isLowPowerMode) base * 2.0 else base
    }

    public fun relayTopologyHeartbeatIntervalSeconds(
        isLowPowerMode: Boolean,
        isExpensiveNetwork: Boolean,
    ): Double = relayTopologyHeartbeatIntervalSeconds(
        isLowPowerMode = isLowPowerMode,
        isExpensiveNetwork = isExpensiveNetwork,
        isHostPickerOpen = true,
    )

    public fun relayTopologyHeartbeatIntervalSeconds(
        isLowPowerMode: Boolean,
        isExpensiveNetwork: Boolean,
        isHostPickerOpen: Boolean,
    ): Double {
        val base = if (isHostPickerOpen) {
            if (isExpensiveNetwork) 25.0 else 15.0
        } else {
            if (isExpensiveNetwork) 45.0 else 30.0
        }
        val adjusted = if (isLowPowerMode) base * 2.0 else base
        return if (isHostPickerOpen) adjusted else min(adjusted, 60.0)
    }

    public fun onlineFullSyncIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
    ): Double {
        val base = if (channel == RemoteConnectionChannel.CLOUD_RELAY) 60.0 else 30.0
        return if (isLowPowerMode) base * 2.0 else base
    }

    /**
     * Faster reconciliation interval used ONLY while at least one reachable task is actively
     * running or awaiting approval (covers Direct OnePlatform Cloud, which has no push summary
     * stream, and multi-host Relay accounts beyond the 2-stream cap). Reverts to
     * [onlineFullSyncIntervalSeconds] immediately once all active tasks finish.
     */
    public fun activeLiveSyncIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
    ): Double {
        val base = if (channel == RemoteConnectionChannel.CLOUD_RELAY) 10.0 else 5.0
        return if (isLowPowerMode) base * 2.0 else base
    }

    public fun activeStreamingStepPollIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
    ): Double = when (channel) {
        RemoteConnectionChannel.CLOUD_RELAY -> if (isLowPowerMode) 1.5 else 1.0
        RemoteConnectionChannel.DIRECT_HOST -> if (isLowPowerMode) 1.0 else 0.5
    }

    public fun idleChatFallbackStepPollIntervalSeconds(
        isStreamHealthy: Boolean,
        isLowPowerMode: Boolean,
    ): Double? {
        if (isStreamHealthy) return null
        return if (isLowPowerMode) 30.0 else 15.0
    }

    public fun offlineBackoffBaseDelaySeconds(
        attempt: Int,
        isLowPowerMode: Boolean,
    ): Double {
        val clamped = attempt.coerceIn(0, offlineBackoffScheduleSeconds.lastIndex)
        val base = offlineBackoffScheduleSeconds[clamped]
        return if (isLowPowerMode) {
            min(base * 2.0, MAX_LOW_POWER_OFFLINE_BACKOFF_SECONDS)
        } else {
            min(base, MAX_OFFLINE_BACKOFF_SECONDS)
        }
    }

    public fun offlineBackoffDelaySeconds(
        attempt: Int,
        isLowPowerMode: Boolean,
        applyJitter: Boolean = true,
        jitterFactor: Double? = null,
    ): Double {
        val base = offlineBackoffBaseDelaySeconds(attempt, isLowPowerMode)
        if (!applyJitter) return base
        val factor = jitterFactor ?: Random.nextDouble(0.85, 1.15)
        val cap = if (isLowPowerMode) MAX_LOW_POWER_OFFLINE_BACKOFF_SECONDS else MAX_OFFLINE_BACKOFF_SECONDS
        return max(1.0, min(base * factor, cap))
    }

    public fun offlineFailureThreshold(
        channel: RemoteConnectionChannel,
        error: Throwable,
    ): Int {
        if (error is AntigravityRpcError) {
            return when (error) {
                is AntigravityRpcError.Unauthorized,
                is AntigravityRpcError.InvalidEndpoint -> 1
                is AntigravityRpcError.HttpError -> {
                    if (error.statusCode == 503 && error.body.contains("no reachable", ignoreCase = true)) {
                        1
                    } else if (channel == RemoteConnectionChannel.CLOUD_RELAY || error.statusCode == 504) {
                        2
                    } else {
                        1
                    }
                }
                is AntigravityRpcError.DecodingError,
                is AntigravityRpcError.InteractionRejected -> Int.MAX_VALUE
            }
        }
        return if (channel == RemoteConnectionChannel.CLOUD_RELAY) 2 else 1
    }

    /**
     * Classifies a raw connection/RPC error string into a concise, human-readable offline reason
     * suitable for compact host-switcher menus and offline status cards (EN / ZH).
     */
    public fun formatConciseOfflineReason(
        isDeviceNetworkReachable: Boolean,
        requiresCloudSignIn: Boolean,
        errorText: String?,
        isChinese: Boolean = false,
    ): String {
        if (!isDeviceNetworkReachable) {
            return UeWords.noInternet(if (isChinese) AppLanguage.ZH_HANS else AppLanguage.ENGLISH)
        }
        if (requiresCloudSignIn) {
            return if (isChinese) "Google 登录已过期，需重新登录" else "Google sign-in expired"
        }
        val lower = errorText?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) {
            return if (isChinese) "你的电脑未连接" else "Your computer isn’t connected"
        }
        return when {
            lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") || lower.contains("sign in") || lower.contains("sign-in") ->
                if (isChinese) "登录已过期，请重新登录" else "Sign-in expired · Sign in again"
            lower.contains("not registered") || lower.contains("tunnel") || lower.contains("unregistered") || lower.contains("offline or disconnected") || lower.contains("no online antigravity desktop") || lower.contains("no reachable") ->
                if (isChinese) "电脑已离线，或未开启 Remote Control" else "Computer offline or Remote Control off"
            lower.contains("timed out") || lower.contains("timeout") || lower.contains("504") ->
                if (isChinese) "连接超时，正在等待网络恢复" else "Connection timed out"
            lower.contains("502") || lower.contains("503") ->
                if (isChinese) "中继服务暂时不可用" else "Relay temporarily unavailable"
            lower.contains("offline") ->
                if (isChinese) "你的电脑已离线" else "Your computer is offline"
            else ->
                if (isChinese) "连接已断开，正在自动重试" else "Connection interrupted"
        }
    }

    /**
     * Formats remaining backoff seconds into a compact retry countdown label (EN / ZH).
     */
    public fun formatRetryCountdownLabel(
        remainingSeconds: Int,
        isChinese: Boolean = false,
    ): String {
        val clamped = remainingSeconds.coerceAtLeast(0)
        return if (clamped <= 0) {
            if (isChinese) "即将自动重连…" else "Retrying now…"
        } else {
            if (isChinese) "${clamped} 秒后自动重连" else "Auto-retrying in ${clamped}s"
        }
    }

    /**
     * Updates an EWMA RTT estimate (milliseconds) from a fresh core RPC latency sample.
     */
    public fun updateEwmaRttMs(previousEwmaMs: Double?, sampleRttMs: Long): Double {
        val clamped = sampleRttMs.coerceIn(10L, 30_000L).toDouble()
        return if (previousEwmaMs == null || previousEwmaMs <= 0.0) {
            clamped
        } else {
            (EWMA_RTT_ALPHA * clamped) + ((1.0 - EWMA_RTT_ALPHA) * previousEwmaMs)
        }
    }

    /**
     * Computes an adaptive unary RPC timeout from observed EWMA RTT (`clamp(ewma * 4, 8s, 20s)`).
     */
    public fun adaptiveUnaryTimeoutMs(
        ewmaRttMs: Double?,
        defaultTimeoutMs: Long = 12_000L,
    ): Long {
        if (ewmaRttMs == null || ewmaRttMs <= 0.0) return defaultTimeoutMs
        return (ewmaRttMs * 4.0).toLong().coerceIn(ADAPTIVE_UNARY_TIMEOUT_MIN_MS, ADAPTIVE_UNARY_TIMEOUT_MAX_MS)
    }

    /**
     * Parses an HTTP `Retry-After` header (delta-seconds or RFC 7231 IMF-fixdate)
     * into a clamped delay in `[1_000L, 30_000L]` ms.
     */
    public fun parseRetryAfterDelayMs(
        rawHeaderValue: String?,
        nowEpochMs: Long = currentTimeMillis(),
    ): Long? {
        val trimmed = rawHeaderValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toDoubleOrNull()?.let { seconds ->
            if (seconds <= 0.0) return null
            return (seconds * 1_000.0).toLong().coerceIn(RETRY_AFTER_MIN_MS, RETRY_AFTER_MAX_MS)
        }
        val targetEpochMs = parseHttpDateEpochMs(trimmed) ?: return null
        val deltaMs = targetEpochMs - nowEpochMs
        if (deltaMs <= 0L) return null
        return deltaMs.coerceIn(RETRY_AFTER_MIN_MS, RETRY_AFTER_MAX_MS)
    }

    private val httpMonthMap: Map<String, Int> = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4,
        "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8,
        "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private fun parseHttpDateEpochMs(raw: String): Long? {
        val cleaned = raw.substringAfter(",", raw).trim()
        val parts = cleaned.split(Regex("\\s+"))
        if (parts.size < 4) return null
        val day = parts[0].toIntOrNull() ?: return null
        val month = httpMonthMap[parts[1].lowercase()] ?: return null
        val year = parts[2].toIntOrNull() ?: return null
        val timeParts = parts[3].split(":")
        if (timeParts.size != 3) return null
        val hour = timeParts[0].toIntOrNull() ?: return null
        val minute = timeParts[1].toIntOrNull() ?: return null
        val second = timeParts[2].toIntOrNull() ?: return null
        if (year < 1970 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return null
        }
        val days = daysSinceUnixEpoch(year, month, day)
        val totalSeconds = days * 86_400L + hour * 3_600L + minute * 60L + second
        return totalSeconds * 1_000L
    }

    private fun daysSinceUnixEpoch(year: Int, month: Int, day: Int): Long {
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val m = month.toLong()
        val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }

    /**
     * Internal rollback flag for unified read request coalescing, short-TTL monotonic reuse,
     * and bounded step-range subtraction. Intentionally not exposed as a user-facing UI toggle.
     */
    @kotlin.concurrent.Volatile
    public var enableReadRequestCoalescing: Boolean = true
}
