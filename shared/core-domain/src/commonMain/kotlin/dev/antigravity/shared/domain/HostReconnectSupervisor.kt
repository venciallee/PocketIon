package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.OperationBudgetPolicy
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDeadlineKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The one owner that ends "reconnecting" for a host whose tunnel dropped. It asks the host a few times within
 * one deadline. An answer is recorded in [tracker] by the probe itself; silence is recorded as offline.
 * While the phone has no network or the app is in the background nothing is asked and nothing is concluded.
 */
internal class HostReconnectSupervisor(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val tracker: HostSyncHealthTracker,
    private val canProbe: Flow<Boolean>,
    private val clockMs: () -> Long,
    private val probe: suspend (hostId: String, budget: OperationDeadlineBudget) -> Unit,
) {
    private val jobs = MutableStateFlow<Map<String, Job>>(emptyMap())

    fun start(hostId: String) {
        val job = scope.launch(dispatcher, start = CoroutineStart.LAZY) {
            try {
                checkUntilSettled(hostId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Without a running check nothing would ever end "reconnecting".
                tracker.confirmOffline(hostId)
            }
        }
        jobs.getAndUpdate { it + (hostId to job) }[hostId]?.cancel()
        job.invokeOnCompletion { jobs.update { if (it[hostId] === job) it - hostId else it } }
        job.start()
    }

    /** Ends every running check, for example on sign-out. The hosts count as offline until they answer again. */
    fun stopAll() {
        jobs.getAndUpdate { emptyMap() }.forEach { (hostId, job) ->
            job.cancel()
            tracker.confirmOffline(hostId)
        }
    }

    private suspend fun checkUntilSettled(hostId: String) {
        while (true) {
            canProbe.first { it }
            // A round ends the moment nothing can be asked any more, even if the app is then frozen for minutes.
            // The next round starts with a full budget, so time spent asleep never counts against the host.
            val isSettled = merge(flow { emit(askWithinBudget(hostId)) }, canProbe.filter { !it }).first()
            if (isSettled) return
        }
    }

    /** Returns false when the silence proves nothing because the phone could not ask. */
    private suspend fun askWithinBudget(hostId: String): Boolean {
        val budget = newBudget(TOTAL_BUDGET_MS)
        for (delayMs in PROBE_DELAYS_MS) {
            if (budget.isExhausted()) break
            delay(minOf(OperationBudgetPolicy.jitteredDelayMs(delayMs), budget.remainingMs()))
            if (!tracker.snapshot(hostId).reconnecting) return true
            try {
                probe(hostId, newBudget(minOf(PROBE_BUDGET_MS, budget.remainingMs())))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // The probe reports its own error, sign-in included. Here it only means "no answer yet".
            }
            if (!tracker.snapshot(hostId).reconnecting) return true
        }
        if (!canProbe.first()) return false
        tracker.confirmOffline(hostId)
        return true
    }

    private fun newBudget(totalMs: Long) = OperationDeadlineBudget(
        kind = OperationDeadlineKind.FOREGROUND_LIGHTWEIGHT_VERIFY,
        totalBudgetMs = totalMs,
        singleStageCapMs = PROBE_BUDGET_MS,
        clockMs = clockMs,
    )

    internal companion object {
        /** A relay reconnect usually takes two to three seconds, so the first two probes catch most of them. */
        val PROBE_DELAYS_MS: List<Long> = listOf(1_000L, 2_000L, 4_000L, 8_000L)
        const val PROBE_BUDGET_MS: Long = 8_000L
        const val TOTAL_BUDGET_MS: Long = 30_000L
    }
}
