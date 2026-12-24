package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext

/** The parts of an HTTP answer that say something about the network. [bytes] is null when unknown. */
internal data class ReadAnswer(val status: Int, val bytes: Long?)

/** Statuses that mean the path is overloaded or silent, as opposed to an answer about the request itself. */
private val OVERLOAD_STATUSES = setOf(429, 503, 504)

/** Reports how one network attempt ended. A null [answer] means that none arrived in time. */
internal suspend fun UnifiedTaskNetworkScheduler.reportRead(
    permit: SchedulerPermit,
    hostKey: String,
    method: String,
    serviceMs: Long,
    answer: ReadAnswer?,
) {
    val outcome = when {
        answer == null || answer.status in OVERLOAD_STATUSES -> ReadOutcome.Failed
        answer.status in 200..299 -> ReadOutcome.Answered(method, serviceMs.coerceAtLeast(0L), answer.bytes)
        else -> return
    }
    recordReadOutcome(permit, outcome, hostKey)
}

/** Runs one network attempt and reports how it ended, whoever set the time limit. */
internal suspend fun <T> UnifiedTaskNetworkScheduler.measureRead(
    permit: SchedulerPermit,
    hostKey: String,
    method: String,
    clockMs: () -> Long,
    answerOf: (T) -> ReadAnswer?,
    attempt: suspend () -> T,
): T {
    val sentAtMs = clockMs()
    val result = try {
        attempt()
    } catch (e: TimeoutCancellationException) {
        withContext(NonCancellable) { recordReadOutcome(permit, ReadOutcome.Failed, hostKey) }
        throw e
    } catch (e: CancellationException) {
        // The app changed its mind. That says nothing about the network.
        throw e
    } catch (e: Throwable) {
        recordReadOutcome(permit, ReadOutcome.Failed, hostKey)
        throw e
    }
    reportRead(permit, hostKey, method, serviceMs = clockMs() - sentAtMs, answer = answerOf(result))
    return result
}
