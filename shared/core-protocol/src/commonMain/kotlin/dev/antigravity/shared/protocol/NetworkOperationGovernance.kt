package dev.antigravity.shared.protocol

import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.random.Random

/** Side-effect & retry-safety classification for every RPC/domain operation. */
public enum class OperationIdempotencyClass(public val label: String) {
    READ_ONLY("read-only"),
    IDEMPOTENT_WRITE("idempotent-write"),
    NON_IDEMPOTENT_WRITE("non-idempotent-write"),
    STREAM_SUBSCRIBE("stream-subscribe"),
}

/** Caller attribution for `GetWorkspaceInfos` so diagnostics separate probe/sync sources. */
public enum class WorkspaceProbeSource(public val label: String) {
    HEARTBEAT("heartbeat"),
    OFFLINE_RECHECK("offline-recheck"),
    WORKSPACE_SYNC("workspace-sync"),
    MANUAL_REFRESH("manual-refresh"),
    DIAGNOSTIC_PROBE("diagnostic-probe"),
    IDLE_STREAM_WATCHDOG("idle-stream-watchdog"),
    LOW_LEVEL_RETRY("low-level-retry"),
    UNKNOWN("other"),
}

/** Categorized outcome of a connection pool reset evaluation. */
public enum class PoolResetEvaluationOutcome(public val label: String) {
    ALLOWED_REPLACED("replaced"),
    ALLOWED_EVICTED("evicted"),
    SUPPRESSED_NON_TRANSPORT("suppressed-non-transport"),
    SUPPRESSED_RATE_LIMITED("suppressed-rate-limit"),
    SUPPRESSED_COALESCED("suppressed-coalesced"),
}

/**
 * End-to-end operation context propagated across KMP domain -> protocol -> HTTP attempts.
 *
 * Guarantees that queueing, pre-warm, network RTT, auth recovery, shrink-page recovery,
 * protocol fallback, and backoff share a single monotonic deadline and logical operation identity.
 */
public data class NetworkOperationContext(
    public val logicalOpId: String,
    public val parentOpId: String? = null,
    public val attemptId: Int = 1,
    public val intent: SchedulerTaskIntent = SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC,
    public val accountScope: String = "default",
    public val originalTargetHostId: String? = null,
    public val actualTargetHostId: String? = null,
    public val connectionGeneration: Long = 0L,
    public val cascadeId: String? = null,
    public val idempotencyClass: OperationIdempotencyClass = OperationIdempotencyClass.READ_ONLY,
    public val monotonicDeadlineMs: Long = 0L,
    public val maxAttempts: Int = 1,
    public val byteBudget: Long? = null,
    public val probeSource: WorkspaceProbeSource = WorkspaceProbeSource.UNKNOWN,
) : AbstractCoroutineContextElement(Key) {

    public companion object Key : CoroutineContext.Key<NetworkOperationContext>

    public fun remainingDeadlineMs(nowMs: Long = currentTimeMillis()): Long? {
        if (monotonicDeadlineMs <= 0L) return null
        return (monotonicDeadlineMs - nowMs).coerceAtLeast(0L)
    }

    public fun isDeadlineExpired(nowMs: Long = currentTimeMillis()): Boolean =
        monotonicDeadlineMs > 0L && nowMs >= monotonicDeadlineMs

    public fun clampTimeoutMs(requestedTimeoutMs: Long, nowMs: Long = currentTimeMillis()): Long {
        val rem = remainingDeadlineMs(nowMs) ?: return requestedTimeoutMs
        return minOf(requestedTimeoutMs, rem).coerceAtLeast(1L)
    }

    public fun withNextAttempt(actualTarget: String? = actualTargetHostId): NetworkOperationContext =
        copy(attemptId = attemptId + 1, actualTargetHostId = actualTarget)
}

/** Reads the active [NetworkOperationContext] from the current coroutine, if any. */
public suspend fun currentNetworkOperationContext(): NetworkOperationContext? =
    coroutineContext[NetworkOperationContext]

/** Runs [block] under [context], preserving an outer context's stricter deadline when nested. */
public suspend fun <T> withNetworkOperationContext(
    context: NetworkOperationContext,
    block: suspend () -> T,
): T {
    val outer = coroutineContext[NetworkOperationContext]
    val effective = if (outer != null) {
        val stricterDeadline = when {
            outer.monotonicDeadlineMs > 0L && context.monotonicDeadlineMs > 0L ->
                minOf(outer.monotonicDeadlineMs, context.monotonicDeadlineMs)
            outer.monotonicDeadlineMs > 0L -> outer.monotonicDeadlineMs
            else -> context.monotonicDeadlineMs
        }
        context.copy(
            logicalOpId = outer.logicalOpId,
            parentOpId = outer.parentOpId ?: outer.logicalOpId,
            monotonicDeadlineMs = stricterDeadline,
            connectionGeneration = if (context.connectionGeneration > 0L) context.connectionGeneration else outer.connectionGeneration,
            accountScope = if (context.accountScope != "default") context.accountScope else outer.accountScope,
        )
    } else {
        context
    }
    return withContext(effective) { block() }
}

/**
 * Centralized initial budgets, retry ceilings, jitter, and pool-reset eligibility rules
 * for PocketIon's retry-storm governance (P0-A through P0-E).
 */
public object OperationBudgetPolicy {
    public const val LIGHTWEIGHT_PROBE_DEADLINE_MS: Long = 5_000L
    public const val LIGHTWEIGHT_PROBE_MAX_ATTEMPTS: Int = 2
    public const val MANUAL_RECONNECT_DEADLINE_MS: Long = 8_000L
    public const val MANUAL_RECONNECT_COALESCE_MS: Long = 1_000L
    public const val CHAT_FIRST_SCREEN_DEADLINE_MS: Long = 10_000L
    public const val HISTORY_PAGE_DEADLINE_MS: Long = 10_000L
    public const val AUX_METADATA_MAX_ATTEMPTS: Int = 1

    /** Per-physical-pool minimum spacing between automatic pool resets (60s). */
    public const val AUTO_POOL_RESET_MIN_INTERVAL_MS: Long = 60_000L

    /** Summary stream progressive backoff ladder (1.5s -> 5s -> 10s -> 20s -> 40s -> 60s). */
    public val SUMMARY_STREAM_BACKOFF_SCHEDULE_MS: LongArray = longArrayOf(
        1_500L,
        5_000L,
        10_000L,
        20_000L,
        40_000L,
        60_000L,
    )

    /** Duration a summary stream must remain healthy after first frame before clearing error history. */
    public const val SUMMARY_STREAM_STABILITY_WINDOW_MS: Long = 15_000L

    /** Deterministic/injectable ±[jitterRatio] jitter helper (default ±15%). */
    public fun jitteredDelayMs(
        baseMs: Long,
        jitterRatio: Double = 0.15,
        minDelayMs: Long = 20L,
        randomUnit: () -> Double = { Random.nextDouble() },
    ): Long {
        if (baseMs <= 0L) return 0L
        val clampedRatio = jitterRatio.coerceIn(0.0, 0.5)
        if (clampedRatio == 0.0) return baseMs
        val unit = randomUnit().coerceIn(0.0, 1.0)
        val factor = (1.0 - clampedRatio) + (2.0 * clampedRatio * unit)
        return max(minDelayMs, (baseMs.toDouble() * factor).roundToLong())
    }

    /**
     * Determines whether an error represents a genuine underlying transport/socket failure
     * (eligible to request a connection pool reset) vs. an application/HTTP/target-offline/timeout
     * error that MUST NOT tear down or reset shared connection pools.
     */
    public fun isProvenTransportSocketFailure(error: Throwable?): Boolean {
        if (error == null) return false
        if (error is kotlinx.coroutines.CancellationException) return false
        if (error is AntigravityRpcError.Unauthorized) return false
        if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) return false
        if (error is AntigravityRpcError.HttpError) {
            // Ordinary HTTP status responses (4xx, 500, 502, 503, 504), local 503 short-circuits,
            // target offline responses, and first-frame TTFB timeouts prove the HTTP layer itself
            // or upstream proxy responded — they do NOT prove a dead local TCP/HTTP2 socket.
            return false
        }
        val msg = (error.message ?: error::class.simpleName ?: "").lowercase()
        if (msg.contains("cancelled") || msg.contains("canceled") || msg.contains("timeout") || msg.contains("timed out")) {
            return false
        }
        return msg.contains("connection reset") ||
            msg.contains("broken pipe") ||
            msg.contains("eof") ||
            msg.contains("socket closed") ||
            msg.contains("stream was reset") ||
            msg.contains("ssl") ||
            msg.contains("tls") ||
            msg.contains("handshake") ||
            msg.contains("connection refused") ||
            msg.contains("network is unreachable") ||
            msg.contains("no route to host") ||
            msg.contains("cannot connect") ||
            msg.contains("connection lost") ||
            msg.contains("unable to resolve host") ||
            msg.contains("dns") ||
            msg.contains("ioexception")
    }

    /**
     * Explicit allow-list of reasons that represent intentional lifecycle/network resets
     * (allowed to bypass the non-transport filter, though still subject to coalescing).
     */
    public fun isExplicitLifecyclePoolResetReason(reason: String): Boolean {
        val r = reason.lowercase()
        return r == "user_reconnect" ||
            r == "reconnect" ||
            r == "network_handoff" ||
            r == "foreground" ||
            r == "live-activity-action" ||
            r.startsWith("explicit_")
    }
}
