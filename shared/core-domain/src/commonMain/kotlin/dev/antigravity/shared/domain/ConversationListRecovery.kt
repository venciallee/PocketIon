package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.HostSignsOfLife
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pulls a computer's conversation list again after it failed, as soon as that computer is known to
 * answer. A silent computer is left alone: the slow periodic refresh and the user still reach it.
 *
 * Each failure gets a few attempts, further and further apart, so a list that keeps failing does not
 * occupy a slow link for good.
 */
internal class ConversationListRecovery(
    private val scope: CoroutineScope,
    /** When the last attempt that did not bring the list was started, by host key. */
    private val failedListStartedAtMs: Flow<Map<String, Long>>,
    private val signsOfLife: (hostKey: String) -> Flow<HostSignsOfLife>,
    private val isRefreshAllowed: (hostKey: String) -> Flow<Boolean>,
    private val refresh: suspend (hostKey: String) -> Unit,
    /** Lists are no longer pulled again on their own after this, so it must not go unnoticed. */
    private val onStopped: (Throwable) -> Unit,
) {
    /** Ends with [scope], but waits beside it, so it never keeps the work of [scope] from completing. */
    fun start(): Job {
        val job = scope.launch(Job()) {
            try {
                watchFailedLists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onStopped(e)
            }
        }
        scope.coroutineContext[Job]?.invokeOnCompletion { job.cancel() }
        return job
    }

    private suspend fun watchFailedLists() = coroutineScope {
        val watchers = mutableMapOf<String, Job>()
        var watched = emptySet<String>()
        failedListStartedAtMs.map { it.keys }.distinctUntilChanged().collect { failed ->
            // The attempt that brought a list ends its own watcher. Cancelling it here would cut it short.
            for (hostKey in failed - watched) {
                watchers[hostKey]?.cancel()
                watchers[hostKey] = launch { watch(hostKey) }
            }
            watched = failed
        }
    }

    /** Runs until the list arrives. A new connection is worth a fresh round of attempts. */
    private suspend fun watch(hostKey: String) {
        while (true) {
            val connection = signsOfLife(hostKey).first().connectionGeneration
            if (!attemptRound(hostKey)) return
            signsOfLife(hostKey).first { it.connectionGeneration != connection }
        }
    }

    /** Returns false once the list has arrived. */
    private suspend fun attemptRound(hostKey: String): Boolean {
        for (pauseMs in PAUSES_MS) {
            if (!awaitTurn(hostKey, pauseMs)) return false
            try {
                refresh(hostKey)
            } catch (e: CancellationException) {
                throw e
            } catch (_: AntigravityRpcError.Unauthorized) {
                // Asking again would not help. Signing in brings a new connection, and with it a new round.
                return true
            } catch (_: Exception) {
                // The refresh has recorded and shown its own failure. The next attempt follows.
            }
        }
        return true
    }

    /** Suspends until another attempt makes sense. Returns false when the list has arrived meanwhile. */
    private suspend fun awaitTurn(hostKey: String, pauseMs: Long): Boolean {
        val failedAt = failedListStartedAtMs.map { it[hostKey] }.distinctUntilChanged()
        while (true) {
            val attemptAtMs = failedAt.first() ?: return false
            val connectionAtFailure = signsOfLife(hostKey).first().connectionGeneration
            withTimeoutOrNull(pauseMs) {
                signsOfLife(hostKey).first { it.connectionGeneration != connectionAtFailure }
            }
            val isTurn = combine(failedAt, signsOfLife(hostKey), isRefreshAllowed(hostKey)) { latest, signs, isAllowed ->
                val isWorthAsking = signs.lastAnswerAtMs >= attemptAtMs ||
                    signs.connectionGeneration != connectionAtFailure
                when {
                    latest != attemptAtMs -> false
                    isAllowed && isWorthAsking -> true
                    else -> null
                }
            }.first { it != null }
            if (isTurn == true) return true
            // Either the list arrived, or another refresh has just failed too and the pause starts over.
        }
    }

    private companion object {
        val PAUSES_MS = listOf(3_000L, 6_000L, 12_000L, 24_000L, 30_000L, 30_000L)
    }
}
