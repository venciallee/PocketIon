package dev.antigravity.shared.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.max
import kotlin.math.min

/**
 * Preset logical operation classes governed by [OperationDeadlineBudget].
 *
 * Initial experimental values are overrideable per-instance for deterministic virtual-clock tests.
 * UX soft hints, network deadlines, and connection recovery scheduling are intentionally decoupled:
 * exceeding a UX hint or exhausting an operation budget NEVER directly flips a host offline.
 */
public enum class OperationDeadlineKind(
    public val label: String,
    public val defaultTotalBudgetMs: Long,
    public val defaultSingleStageCapMs: Long,
    public val defaultUxHintAfterMs: Long?,
) {
    /** Fast foreground reachability verification (3–5s total). */
    FOREGROUND_LIGHTWEIGHT_VERIFY(
        label = "foreground-lightweight-verify",
        defaultTotalBudgetMs = 4_000L,
        defaultSingleStageCapMs = 4_000L,
        defaultUxHintAfterMs = null,
    ),

    /** Explicit user-initiated reconnect attempt (5–8s total). */
    USER_MANUAL_RECONNECT(
        label = "user-manual-reconnect",
        defaultTotalBudgetMs = 6_500L,
        defaultSingleStageCapMs = 6_500L,
        defaultUxHintAfterMs = 3_000L,
    ),

    /**
     * Bounded scroll-up history page load (single stage cap 5–8s, total 8–10s, UX retry hint 3–5s).
     * Never stacks two full 12s waits.
     */
    HISTORY_PAGE_LOAD(
        label = "history-page-load",
        defaultTotalBudgetMs = 9_000L,
        defaultSingleStageCapMs = 6_000L,
        defaultUxHintAfterMs = 3_500L,
    ),

    /**
     * Soft UX hint while waiting for latest remote delta over cached content (2s soft hint).
     * Never blocks cached reading, scrolling, or composer input, and never marks a host offline.
     */
    WAIT_LATEST_DATA_HINT(
        label = "wait-latest-data-hint",
        defaultTotalBudgetMs = 9_000L,
        defaultSingleStageCapMs = 6_000L,
        defaultUxHintAfterMs = 2_000L,
    ),

    /**
     * Uncached first-screen chat open (6–8s total deadline, 2s lightweight UX hint, 5.5s single-stage cap).
     * Shared across preload takeover wait, coalescing, route warm-up, queue wait, HTTP, retry, and decode.
     * Never grants a fresh full timeout per stage and never directly marks a host offline on expiry.
     */
    CHAT_FIRST_OPEN(
        label = "chat-first-open",
        defaultTotalBudgetMs = 7_500L,
        defaultSingleStageCapMs = 5_500L,
        defaultUxHintAfterMs = 2_000L,
    ),

    /**
     * Independent small background budget for post-first-screen non-critical wire repair.
     * Failure or expiry never clears or blocks already-rendered first-screen content.
     */
    BACKGROUND_WIRE_REPAIR(
        label = "background-wire-repair",
        defaultTotalBudgetMs = 3_000L,
        defaultSingleStageCapMs = 2_500L,
        defaultUxHintAfterMs = null,
    ),
}

/** Deterministic reason why a shrink retry was skipped. */
public enum class ShrinkRetrySkipReason(public val label: String) {
    MAX_SHRINK_RETRIES_REACHED("max-shrink-retries-reached"),
    SPECULATIVE_PRELOAD("speculative-preload"),
    TUNNEL_UNAVAILABLE("tunnel-unavailable"),
    CIRCUIT_OPEN("circuit-open"),
    TARGET_UNHEALTHY("target-unhealthy"),
    CONSECUTIVE_LIGHT_TIMEOUTS("consecutive-light-timeouts"),
    WINDOW_NOT_MEANINGFULLY_SHRUNK("window-not-shrunk"),
    INSUFFICIENT_REMAINING_BUDGET("insufficient-remaining-budget"),
}

/** Result of evaluating whether a single shrink retry is permitted under the remaining budget. */
public data class ShrinkRetryDecision(
    public val allowed: Boolean,
    public val skipReason: ShrinkRetrySkipReason? = null,
    public val requestedStepCount: Int,
    public val shrunkStepCount: Int,
    public val remainingBudgetMs: Long,
    public val nextStageTimeoutMs: Long,
)

/**
 * Decoupled disposition for UX hint timing, network deadline exhaustion, and recovery delegation.
 *
 * Invariant: [shouldMarkHostOffline] is ALWAYS `false`. Exceeding UX hint or operation deadline
 * budget NEVER directly flips a host offline; background recovery belongs strictly to the unified
 * connection scheduler / evidence arbiter.
 */
public data class DeadlineOutcomeDisposition(
    public val showUxHint: Boolean,
    public val budgetExhausted: Boolean,
    public val shouldDelegateRecoveryToScheduler: Boolean,
    public val shouldMarkHostOffline: Boolean = false,
)

/** Per-attempt timing breakdown recorded inside a single [OperationDeadlineBudget]. */
public data class OperationDeadlineAttemptTelemetry(
    public val attemptIndex: Int,
    public val queueMs: Long,
    public val attemptMs: Long,
    public val stageTimeoutMs: Long,
    public val remainingBudgetMs: Long,
    public val exhausted: Boolean,
    public val isShrinkRetry: Boolean = false,
    public val succeeded: Boolean = false,
    public val failureTag: String? = null,
)

/** Structured, anonymized per-operation deadline telemetry snapshot. */
public data class OperationDeadlineTelemetrySnapshot(
    public val kind: OperationDeadlineKind,
    public val startedAtMs: Long,
    public val deadlineAtMs: Long,
    public val totalBudgetMs: Long,
    public val singleStageCapMs: Long,
    public val uxHintAfterMs: Long?,
    public val elapsedMs: Long,
    public val queueMs: Long,
    public val attemptMs: Long,
    public val remainingBudgetMs: Long,
    public val exhausted: Boolean,
    public val uxHintTriggered: Boolean,
    public val shrinkRetriesUsed: Int,
    public val shrinkRetryAllowed: Boolean? = null,
    public val shrinkRetrySkippedReason: ShrinkRetrySkipReason? = null,
    public val didMarkHostOffline: Boolean = false,
    public val attempts: List<OperationDeadlineAttemptTelemetry> = emptyList(),
) {
    public fun formatCompact(): String = buildString {
        append("${kind.label} elapsed=${elapsedMs}ms/${totalBudgetMs}ms")
        append(" q=${queueMs}ms attempt=${attemptMs}ms rem=${remainingBudgetMs}ms")
        append(" exhausted=$exhausted")
        shrinkRetryAllowed?.let { allowed ->
            append(" shrink=$allowed")
            shrinkRetrySkippedReason?.let { reason -> append("(${reason.label})") }
        }
    }
}

/**
 * Unified monotonic deadline budget created ONCE per logical operation.
 *
 * Guarantees:
 * - Absolute monotonic deadline (`deadlineAtMs = startedAtMs + totalBudgetMs`) immune to wall-clock jumps.
 * - Sub-stages always receive `min(stageCapMs, remainingMs)` and NEVER re-grant a fresh full timeout.
 * - Shrink retry is strictly bounded to at most 1 attempt, requires meaningful window reduction,
 *   a healthy target (not tunnel-unavailable, not circuit-open, not consecutive lightweight timeouts),
 *   non-speculative intent, and `remainingMs >= minShrinkRetryBudgetMs` (default `1_500ms`).
 * - UX soft hints, network deadline exhaustion, and host-offline recovery remain strictly separated:
 *   exceeding a UX hint or exhausting the budget NEVER marks any host offline.
 */
public class OperationDeadlineBudget(
    public val kind: OperationDeadlineKind,
    public val totalBudgetMs: Long = kind.defaultTotalBudgetMs,
    public val singleStageCapMs: Long = kind.defaultSingleStageCapMs,
    public val uxHintAfterMs: Long? = kind.defaultUxHintAfterMs,
    public val minShrinkRetryBudgetMs: Long = MIN_SHRINK_RETRY_BUDGET_MS,
    public val maxShrinkRetries: Int = MAX_SHRINK_RETRIES,
    public val maxConsecutiveLightTimeouts: Int = DEFAULT_CONSECUTIVE_LIGHT_TIMEOUT_THRESHOLD,
    private val clockMs: () -> Long = OperationDeadlineBudget::defaultMonotonicClockMs,
    startedAtMsOverride: Long? = null,
) {
    public val startedAtMs: Long = startedAtMsOverride ?: clockMs()
    public val deadlineAtMs: Long = startedAtMs + max(0L, totalBudgetMs)

    private data class MutableTelemetryState(
        val queueMs: Long = 0L,
        val totalAttemptMs: Long = 0L,
        val shrinkRetriesUsed: Int = 0,
        val shrinkRetryAllowed: Boolean? = null,
        val shrinkRetrySkippedReason: ShrinkRetrySkipReason? = null,
        val uxHintTriggered: Boolean = false,
        val attempts: List<OperationDeadlineAttemptTelemetry> = emptyList(),
    )

    private val telemetryState = MutableStateFlow(MutableTelemetryState())

    /** Monotonic elapsed time since this logical operation began (clamped >= 0). */
    public fun elapsedMs(nowMs: Long = clockMs()): Long = max(0L, nowMs - startedAtMs)

    /** Remaining monotonic time until [deadlineAtMs] (clamped >= 0). */
    public fun remainingMs(nowMs: Long = clockMs()): Long = max(0L, deadlineAtMs - nowMs)

    /** Returns `true` once the absolute deadline has been reached or passed. */
    public fun isExhausted(nowMs: Long = clockMs()): Boolean = remainingMs(nowMs) <= 0L

    /**
     * Computes the bounded timeout for the next network stage: `min(stageCapMs, remainingMs)`.
     * Returns `0L` when the operation budget is exhausted.
     */
    public fun nextStageTimeoutMs(
        stageCapMs: Long = singleStageCapMs,
        nowMs: Long = clockMs(),
    ): Long {
        val rem = remainingMs(nowMs)
        if (rem <= 0L) return 0L
        return min(max(0L, stageCapMs), rem)
    }

    /**
     * Returns `true` when the soft UX hint threshold has elapsed.
     * Reaching this threshold NEVER cancels cached rendering, NEVER blocks composer input,
     * and NEVER marks a host offline.
     */
    public fun shouldShowUxHint(nowMs: Long = clockMs()): Boolean {
        val hintThreshold = uxHintAfterMs ?: return false
        val triggered = elapsedMs(nowMs) >= hintThreshold
        if (triggered) {
            telemetryState.update { cur ->
                if (cur.uxHintTriggered) cur else cur.copy(uxHintTriggered = true)
            }
        }
        return triggered
    }

    /**
     * Separates UX hint timing, network deadline exhaustion, and next recovery scheduling.
     * Always enforces `shouldMarkHostOffline = false`.
     */
    public fun evaluateOutcomeDisposition(nowMs: Long = clockMs()): DeadlineOutcomeDisposition {
        val exhausted = isExhausted(nowMs)
        val hint = shouldShowUxHint(nowMs)
        return DeadlineOutcomeDisposition(
            showUxHint = hint,
            budgetExhausted = exhausted,
            shouldDelegateRecoveryToScheduler = exhausted,
            shouldMarkHostOffline = false,
        )
    }

    /**
     * Pure evaluation of whether a shrink retry may run under the current operation budget.
     * Does NOT increment the used shrink-retry counter; call [consumeShrinkRetry] when dispatching.
     */
    public fun evaluateShrinkRetry(
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Boolean,
        isTunnelUnavailable: Boolean,
        isCircuitOpen: Boolean,
        isSpeculativePreload: Boolean,
        consecutiveLightTimeouts: Int,
        nowMs: Long = clockMs(),
    ): ShrinkRetryDecision {
        val rem = remainingMs(nowMs)
        val used = telemetryState.value.shrinkRetriesUsed
        val skipReason: ShrinkRetrySkipReason? = when {
            used >= maxShrinkRetries -> ShrinkRetrySkipReason.MAX_SHRINK_RETRIES_REACHED
            isSpeculativePreload -> ShrinkRetrySkipReason.SPECULATIVE_PRELOAD
            isTunnelUnavailable -> ShrinkRetrySkipReason.TUNNEL_UNAVAILABLE
            isCircuitOpen -> ShrinkRetrySkipReason.CIRCUIT_OPEN
            !isTargetHealthy -> ShrinkRetrySkipReason.TARGET_UNHEALTHY
            consecutiveLightTimeouts >= maxConsecutiveLightTimeouts -> ShrinkRetrySkipReason.CONSECUTIVE_LIGHT_TIMEOUTS
            shrunkStepCount <= 0 || shrunkStepCount >= requestedStepCount -> ShrinkRetrySkipReason.WINDOW_NOT_MEANINGFULLY_SHRUNK
            rem < minShrinkRetryBudgetMs -> ShrinkRetrySkipReason.INSUFFICIENT_REMAINING_BUDGET
            else -> null
        }
        val allowed = skipReason == null
        return ShrinkRetryDecision(
            allowed = allowed,
            skipReason = skipReason,
            requestedStepCount = requestedStepCount,
            shrunkStepCount = shrunkStepCount,
            remainingBudgetMs = rem,
            nextStageTimeoutMs = if (allowed) nextStageTimeoutMs(singleStageCapMs, nowMs) else 0L,
        )
    }

    /** Convenience boolean predicate matching the safe shrink-retry contract. */
    public fun shouldAllowShrinkRetry(
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Boolean,
        isTunnelUnavailable: Boolean,
        isCircuitOpen: Boolean,
        isSpeculativePreload: Boolean,
        consecutiveLightTimeouts: Int,
        nowMs: Long = clockMs(),
    ): Boolean = evaluateShrinkRetry(
        requestedStepCount = requestedStepCount,
        shrunkStepCount = shrunkStepCount,
        isTargetHealthy = isTargetHealthy,
        isTunnelUnavailable = isTunnelUnavailable,
        isCircuitOpen = isCircuitOpen,
        isSpeculativePreload = isSpeculativePreload,
        consecutiveLightTimeouts = consecutiveLightTimeouts,
        nowMs = nowMs,
    ).allowed

    /**
     * Atomically evaluates shrink-retry eligibility, records telemetry (`shrinkRetryAllowed` and
     * `shrinkRetrySkippedReason`), and consumes the single shrink-retry slot if allowed.
     */
    public fun consumeShrinkRetry(
        requestedStepCount: Int,
        shrunkStepCount: Int,
        isTargetHealthy: Boolean,
        isTunnelUnavailable: Boolean,
        isCircuitOpen: Boolean,
        isSpeculativePreload: Boolean,
        consecutiveLightTimeouts: Int,
        nowMs: Long = clockMs(),
    ): ShrinkRetryDecision {
        var result: ShrinkRetryDecision? = null
        telemetryState.update { cur ->
            val rem = remainingMs(nowMs)
            val skipReason: ShrinkRetrySkipReason? = when {
                cur.shrinkRetriesUsed >= maxShrinkRetries -> ShrinkRetrySkipReason.MAX_SHRINK_RETRIES_REACHED
                isSpeculativePreload -> ShrinkRetrySkipReason.SPECULATIVE_PRELOAD
                isTunnelUnavailable -> ShrinkRetrySkipReason.TUNNEL_UNAVAILABLE
                isCircuitOpen -> ShrinkRetrySkipReason.CIRCUIT_OPEN
                !isTargetHealthy -> ShrinkRetrySkipReason.TARGET_UNHEALTHY
                consecutiveLightTimeouts >= maxConsecutiveLightTimeouts -> ShrinkRetrySkipReason.CONSECUTIVE_LIGHT_TIMEOUTS
                shrunkStepCount <= 0 || shrunkStepCount >= requestedStepCount -> ShrinkRetrySkipReason.WINDOW_NOT_MEANINGFULLY_SHRUNK
                rem < minShrinkRetryBudgetMs -> ShrinkRetrySkipReason.INSUFFICIENT_REMAINING_BUDGET
                else -> null
            }
            val allowed = skipReason == null
            val decision = ShrinkRetryDecision(
                allowed = allowed,
                skipReason = skipReason,
                requestedStepCount = requestedStepCount,
                shrunkStepCount = shrunkStepCount,
                remainingBudgetMs = rem,
                nextStageTimeoutMs = if (allowed) nextStageTimeoutMs(singleStageCapMs, nowMs) else 0L,
            )
            result = decision
            cur.copy(
                shrinkRetriesUsed = if (allowed) cur.shrinkRetriesUsed + 1 else cur.shrinkRetriesUsed,
                shrinkRetryAllowed = allowed,
                shrinkRetrySkippedReason = skipReason,
            )
        }
        return requireNotNull(result)
    }

    /** Records queue waiting time accrued before an RPC attempt started. */
    public fun recordQueueWait(queueMs: Long) {
        val clamped = max(0L, queueMs)
        telemetryState.update { cur -> cur.copy(queueMs = cur.queueMs + clamped) }
    }

    /** Records structured per-attempt telemetry against the monotonic deadline budget. */
    public fun recordAttempt(
        attemptMs: Long,
        stageTimeoutMs: Long,
        queueMs: Long = 0L,
        isShrinkRetry: Boolean = false,
        succeeded: Boolean = false,
        failureTag: String? = null,
        nowMs: Long = clockMs(),
    ) {
        val safeAttemptMs = max(0L, attemptMs)
        val safeQueueMs = max(0L, queueMs)
        val rem = remainingMs(nowMs)
        val exhausted = rem <= 0L
        val hintTriggered = uxHintAfterMs != null && elapsedMs(nowMs) >= uxHintAfterMs
        telemetryState.update { cur ->
            val nextAttempt = OperationDeadlineAttemptTelemetry(
                attemptIndex = cur.attempts.size + 1,
                queueMs = safeQueueMs,
                attemptMs = safeAttemptMs,
                stageTimeoutMs = max(0L, stageTimeoutMs),
                remainingBudgetMs = rem,
                exhausted = exhausted,
                isShrinkRetry = isShrinkRetry,
                succeeded = succeeded,
                failureTag = failureTag,
            )
            cur.copy(
                queueMs = cur.queueMs + safeQueueMs,
                totalAttemptMs = cur.totalAttemptMs + safeAttemptMs,
                uxHintTriggered = cur.uxHintTriggered || hintTriggered,
                attempts = cur.attempts + nextAttempt,
            )
        }
    }

    /** Returns an immutable, anonymized telemetry snapshot for diagnostics and assertions. */
    public fun telemetrySnapshot(nowMs: Long = clockMs()): OperationDeadlineTelemetrySnapshot {
        val cur = telemetryState.value
        val elapsed = elapsedMs(nowMs)
        val rem = remainingMs(nowMs)
        val exhausted = rem <= 0L
        val hintTriggered = cur.uxHintTriggered || (uxHintAfterMs != null && elapsed >= uxHintAfterMs)
        return OperationDeadlineTelemetrySnapshot(
            kind = kind,
            startedAtMs = startedAtMs,
            deadlineAtMs = deadlineAtMs,
            totalBudgetMs = totalBudgetMs,
            singleStageCapMs = singleStageCapMs,
            uxHintAfterMs = uxHintAfterMs,
            elapsedMs = elapsed,
            queueMs = cur.queueMs,
            attemptMs = cur.totalAttemptMs,
            remainingBudgetMs = rem,
            exhausted = exhausted,
            uxHintTriggered = hintTriggered,
            shrinkRetriesUsed = cur.shrinkRetriesUsed,
            shrinkRetryAllowed = cur.shrinkRetryAllowed,
            shrinkRetrySkippedReason = cur.shrinkRetrySkippedReason,
            didMarkHostOffline = false,
            attempts = cur.attempts,
        )
    }

    public companion object {
        /** Minimum remaining monotonic budget required before a shrink retry may start. */
        public const val MIN_SHRINK_RETRY_BUDGET_MS: Long = 1_500L

        /** Strict cap: at most one shrink retry per logical operation. */
        public const val MAX_SHRINK_RETRIES: Int = 1

        /** Consecutive lightweight timeout threshold that disqualifies shrink retry. */
        public const val DEFAULT_CONSECUTIVE_LIGHT_TIMEOUT_THRESHOLD: Int = 2

        /** Process-local monotonic clock (immune to NTP/wall-clock shifts). */
        public fun defaultMonotonicClockMs(): Long = ProcessMonotonicClock.nowMs()

        /** Returns `true` when [error] signals a dead/unregistered Relay tunnel (`TUNNEL_UNAVAILABLE`). */
        public fun isTunnelUnavailableError(error: Throwable): Boolean {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) {
                return true
            }
            val msg = error.message.orEmpty().lowercase()
            return msg.contains("tunnel_unavailable") ||
                msg.contains("tunnel not found") ||
                msg.contains("tunnel session closed") ||
                msg.contains("instance_not_registered") ||
                (error is AntigravityRpcError.HttpError && error.statusCode == 503 &&
                    (msg.contains("host is offline") || msg.contains("no reachable")))
        }

        /** Returns `true` when [error] signals an open host/path circuit breaker (`CIRCUIT_OPEN`). */
        public fun isCircuitOpenError(error: Throwable): Boolean {
            val msg = error.message.orEmpty().lowercase()
            return msg.contains("circuit_open") ||
                msg.contains("circuit open") ||
                msg.contains("circuit-open") ||
                msg.contains("circuit breaker")
        }

        /** Returns `true` when [error] is a timeout eligible for shrink-retry evaluation. */
        public fun isTimeoutLikeError(error: Throwable): Boolean {
            if (isTunnelUnavailableError(error) || isCircuitOpenError(error)) {
                return false
            }
            if (error is AntigravityRpcError.HttpError && (error.statusCode == 504 || error.statusCode == 408)) {
                return true
            }
            val msg = error.message.orEmpty().lowercase()
            return msg.contains("timed out") || msg.contains("timeout")
        }
    }
}
