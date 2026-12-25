package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Replays the send queue whenever its next message is due. At most one loop runs, and a [request] that arrives while
 * it sleeps or finishes is never lost.
 */
internal class OutboxReplayLoop(
    private val scope: CoroutineScope,
    private val failedSends: Flow<Map<String, FailedSendRequest>>,
    private val backoffDelaysMs: () -> List<Long>,
    private val isPaused: () -> Boolean,
    private val look: suspend () -> OutboxLook,
    private val replayDue: suspend () -> Unit,
    private val onReplayFailed: (Throwable) -> Unit,
) {
    private data class State(val requests: Int = 0, val job: Job? = null)

    private val state = MutableStateFlow(State())

    fun request() {
        val candidate = scope.launch(start = CoroutineStart.LAZY) {
            repeat(MAX_RUNS) {
                try {
                    run()
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    onReplayFailed(e)
                }
                delay(RESTART_AFTER_ERROR_MS)
            }
        }
        val next = state.updateAndGet { current ->
            val isRunning = current.job?.let { !it.isCancelled && !it.isCompleted } == true
            State(current.requests + 1, if (isRunning) current.job else candidate)
        }
        if (next.job === candidate) candidate.start() else candidate.cancel()
    }

    fun cancel() {
        state.value.job?.cancel()
    }

    private suspend fun run() {
        val me = currentCoroutineContext().job
        var lastMovableIds = emptySet<String>()
        var idleMs = 0L
        while (true) {
            val seen = state.value.requests
            val now = if (isPaused()) null else look()
            val movableIds = now?.movable.orEmpty().map { it.id }.toSet()
            if (movableIds != lastMovableIds) idleMs = 0L
            lastMovableIds = movableIds
            // Every message leaves the queue after its longest wait, so a queue that stands still for longer is stuck.
            val isStuck = idleMs > OutboxRetryPolicy.STALE_OUTBOX_TTL_MS + STUCK_MARGIN_MS
            if (now == null || isStuck || (movableIds.isEmpty() && now.heldCount == 0)) {
                if (finishUnlessRequested(seen, me)) return
                idleMs = 0L
                continue
            }
            if (movableIds.isEmpty()) {
                awaitChange(seen, now)
                continue
            }
            val waitMs = waitMs(now.movable, idleMs)
            if (withTimeoutOrNull(waitMs) { awaitChange(seen, now) } != null) continue
            idleMs += waitMs
            replayOnce()
        }
    }

    private suspend fun awaitChange(seenRequests: Int, seen: OutboxLook) {
        merge(
            state.filter { it.requests != seenRequests },
            failedSends.filter { it != seen.failedSends },
        ).first()
    }

    private fun waitMs(movable: List<DurableOutboxEntry>, idleMs: Long): Long {
        val delays = backoffDelaysMs()
        val untilDueMs = movable.minOf { it.nextRetryAtEpochMs } - currentTimeMillis()
        val floorMs = minOf(delays.firstOrNull() ?: MIN_WAIT_MS, MIN_WAIT_MS).coerceAtLeast(1L)
        return if (untilDueMs > 0L) maxOf(untilDueMs, floorMs) else OutboxRetryPolicy.waitDelayMs(idleMs, delays)
    }

    private suspend fun replayOnce() {
        try {
            replayDue()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            onReplayFailed(e)
        }
    }

    /** Returns false when a request came in after the last look, which then needs another one. */
    private fun finishUnlessRequested(seenRequests: Int, me: Job): Boolean {
        state.update { if (it.job === me && it.requests == seenRequests) it.copy(job = null) else it }
        return state.value.job !== me
    }

    private companion object {
        const val MIN_WAIT_MS = 250L
        const val STUCK_MARGIN_MS = 60_000L
        const val RESTART_AFTER_ERROR_MS = 5_000L

        /** When the queue stays unreadable for this many runs, the next [request] tries again. */
        const val MAX_RUNS = 5
    }
}
