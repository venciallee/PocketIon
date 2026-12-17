package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Thrown when a queued Relay read exhausts its [OperationDeadlineBudget] while waiting for a permit.
 */
public class RelayQueueDeadlineExceededException(
    public val method: String,
    public val waitedMs: Long,
    public val remainingBudgetMs: Long,
) : Exception("Client timeout: Relay read queue deadline exceeded after ${waitedMs}ms [$method]")

/** Immutable snapshot of [RelayReadPriorityGate] utilization for diagnostics and tests. */
public data class RelayReadGateSnapshot(
    public val activeForeground: Int,
    public val activeBackground: Int,
    public val queuedCount: Int,
    public val totalAcquired: Long,
    public val totalQueueTimeouts: Long,
    public val lastQueueWaitMs: Long,
)

/**
 * Priority-aware, deadline-bounded, reserve-protected concurrency gate for Cloud Relay unary reads.
 *
 * Replaces raw FIFO `Semaphore(2)` so:
 * - [SchedulerPriority.P0_INTERACTIVE_CRITICAL] (send, stop, approval, auth) bypasses read queueing.
 * - [SchedulerPriority.P1_ACTIVE_CHAT] (active chat first-open, live catch-up, explicit history paging)
 *   gets reserved capacity (`maxTotalPermits - maxBackgroundPermits`, default 1 dedicated slot) so two
 *   stalled low-priority background reads can NEVER starve chat opening, while still capping concurrent
 *   foreground step reads (`maxForegroundPermits = 2`).
 * - Waiting strictly obeys `(priority.rank, fifoSeq)` ordering and exits cleanly when
 *   [OperationDeadlineBudget] expires or the caller coroutine cancels, with zero permit leaks.
 * - Permits are acquired tightly around individual HTTP attempts and NEVER held across retry backoff sleeps.
 */
public class RelayReadPriorityGate(
    private val maxTotalPermits: Int = 3,
    private val maxBackgroundPermits: Int = 2,
    private val maxForegroundPermits: Int = 2,
    private val clockMs: () -> Long = OperationDeadlineBudget::defaultMonotonicClockMs,
) {
    private class Waiter(
        val seq: Long,
        val priority: SchedulerPriority,
        val isForeground: Boolean,
        val gate: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    private val mutex = Mutex()
    private var nextSeq: Long = 1L
    private var activeForeground: Int = 0
    private var activeBackground: Int = 0
    private var totalAcquired: Long = 0L
    private var totalQueueTimeouts: Long = 0L
    private var lastQueueWaitMs: Long = 0L
    private val waiters = mutableListOf<Waiter>()

    private fun canAcquireLocked(isForeground: Boolean): Boolean {
        val total = activeForeground + activeBackground
        if (total >= maxTotalPermits) return false
        return if (isForeground) {
            activeForeground < maxForegroundPermits
        } else {
            activeBackground < maxBackgroundPermits
        }
    }

    private fun releaseAndWakeLocked(isForeground: Boolean) {
        if (isForeground) {
            activeForeground = (activeForeground - 1).coerceAtLeast(0)
        } else {
            activeBackground = (activeBackground - 1).coerceAtLeast(0)
        }
        // Wake highest-priority eligible waiter(s) while capacity allows.
        val iterator = waiters.iterator()
        val granted = mutableListOf<Waiter>()
        while (iterator.hasNext()) {
            val candidate = iterator.next()
            if (canAcquireLocked(candidate.isForeground)) {
                iterator.remove()
                if (candidate.isForeground) activeForeground += 1 else activeBackground += 1
                totalAcquired += 1L
                granted.add(candidate)
            }
        }
        for (w in granted) {
            if (!w.gate.complete(Unit)) {
                // Waiter was already cancelled/timed out in a race; hand permit back recursively.
                releaseAndWakeLocked(w.isForeground)
            }
        }
    }

    public suspend fun snapshot(): RelayReadGateSnapshot = mutex.withLock {
        RelayReadGateSnapshot(
            activeForeground = activeForeground,
            activeBackground = activeBackground,
            queuedCount = waiters.size,
            totalAcquired = totalAcquired,
            totalQueueTimeouts = totalQueueTimeouts,
            lastQueueWaitMs = lastQueueWaitMs,
        )
    }

    public suspend fun <T> withPermit(
        method: String,
        priority: SchedulerPriority,
        deadlineBudget: OperationDeadlineBudget? = null,
        maxQueueWaitMs: Long? = null,
        onQueued: (() -> Unit)? = null,
        onAcquired: ((queueWaitMs: Long) -> Unit)? = null,
        block: suspend () -> T,
    ): T {
        if (priority == SchedulerPriority.P0_INTERACTIVE_CRITICAL) {
            onAcquired?.invoke(0L)
            return block()
        }

        val isForeground = priority == SchedulerPriority.P1_ACTIVE_CHAT
        val startMs = clockMs()

        // Fail fast before queueing if the operation deadline budget is already exhausted.
        if (deadlineBudget != null && deadlineBudget.isExhausted(startMs)) {
            mutex.withLock { totalQueueTimeouts += 1L }
            throw RelayQueueDeadlineExceededException(
                method = method,
                waitedMs = 0L,
                remainingBudgetMs = 0L,
            )
        }

        var waiter: Waiter? = null
        val acquiredImmediately = mutex.withLock {
            if (canAcquireLocked(isForeground)) {
                if (isForeground) activeForeground += 1 else activeBackground += 1
                totalAcquired += 1L
                lastQueueWaitMs = 0L
                true
            } else {
                val entry = Waiter(
                    seq = nextSeq++,
                    priority = priority,
                    isForeground = isForeground,
                )
                waiters.add(entry)
                waiters.sortWith(compareBy<Waiter> { it.priority.rank }.thenBy { it.seq })
                waiter = entry
                false
            }
        }

        if (!acquiredImmediately) {
            val queued = requireNotNull(waiter)
            onQueued?.invoke()
            val budgetRem = deadlineBudget?.remainingMs(clockMs())
            val effectiveWaitCapMs = when {
                budgetRem != null && maxQueueWaitMs != null -> minOf(budgetRem, maxQueueWaitMs)
                budgetRem != null -> budgetRem
                maxQueueWaitMs != null -> maxQueueWaitMs
                else -> null
            }
            var gotPermit = false
            try {
                if (effectiveWaitCapMs != null) {
                    if (effectiveWaitCapMs <= 0L) {
                        gotPermit = false
                    } else {
                        gotPermit = withTimeoutOrNull(effectiveWaitCapMs) {
                            queued.gate.await()
                            true
                        } == true
                    }
                } else {
                    queued.gate.await()
                    gotPermit = true
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    mutex.withLock {
                        val removed = waiters.remove(queued)
                        if (!removed && queued.gate.isCompleted) {
                            // Permit was handed to us right as cancellation arrived.
                            releaseAndWakeLocked(isForeground)
                        }
                    }
                }
                throw e
            }

            if (!gotPermit) {
                val waited = (clockMs() - startMs).coerceAtLeast(0L)
                var racedGrant = false
                withContext(NonCancellable) {
                    mutex.withLock {
                        val removed = waiters.remove(queued)
                        if (!removed && queued.gate.isCompleted) {
                            racedGrant = true
                            releaseAndWakeLocked(isForeground)
                        }
                        totalQueueTimeouts += 1L
                        lastQueueWaitMs = waited
                    }
                }
                deadlineBudget?.recordQueueWait(waited)
                throw RelayQueueDeadlineExceededException(
                    method = method,
                    waitedMs = waited,
                    remainingBudgetMs = deadlineBudget?.remainingMs(clockMs()) ?: 0L,
                )
            }
        }

        val waitedMs = (clockMs() - startMs).coerceAtLeast(0L)
        if (!acquiredImmediately) {
            mutex.withLock { lastQueueWaitMs = waitedMs }
            deadlineBudget?.recordQueueWait(waitedMs)
        }
        onAcquired?.invoke(waitedMs)

        return try {
            block()
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    releaseAndWakeLocked(isForeground)
                }
            }
        }
    }
}
