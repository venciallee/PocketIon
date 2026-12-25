package dev.antigravity.shared.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Publishes what is shown of every computer. Wakes up once when a wait ends, never while all is well. */
internal class HostStatusPresenter(
    private val scope: CoroutineScope,
    /** Null in the background: nothing is asked there, and once on the way back. */
    private val inputs: Flow<Map<String, HostStatusInput>?>,
    private val clockMs: () -> Long,
    /** The capsule no longer follows its computer after this, so it must not go unnoticed. */
    private val onStopped: (Throwable) -> Unit,
) {
    private val _shown = MutableStateFlow<Map<String, HostStatusShown>>(emptyMap())
    val shown: StateFlow<Map<String, HostStatusShown>> = _shown.asStateFlow()

    /** Ends with [scope], but waits beside it, so it never keeps the work of [scope] from completing. */
    fun start(): Job {
        val job = scope.launch(Job()) {
            try {
                present()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Without an entry the screens show the state as it is known.
                _shown.value = emptyMap()
                onStopped(e)
            }
        }
        scope.coroutineContext[Job]?.invokeOnCompletion { job.cancel() }
        return job
    }

    private suspend fun present() {
        var board = HostStatusBoard()
        inputs.distinctUntilChanged().collectLatest { current ->
            if (current == null) {
                // Nobody watched meanwhile, so that time counts for nothing.
                board = board.withoutWaits()
                return@collectLatest
            }
            var now = clockMs()
            while (true) {
                board = board.next(current, now)
                _shown.value = board.shown
                val wakeAt = board.wakeAtMs ?: break
                delay(wakeAt - now)
                // A delay may end a moment early. Asking before the wait is over would start it again.
                now = maxOf(clockMs(), wakeAt)
            }
        }
    }
}
