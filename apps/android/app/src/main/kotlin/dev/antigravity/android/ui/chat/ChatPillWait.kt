package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.antigravity.shared.model.LoadingPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun rememberChatPillWait(cascadeId: String, kind: AndroidChatFloatingPillKind): ChatPillWait {
    val scope = rememberCoroutineScope()
    val wait = remember(cascadeId, scope) { ChatPillWait(scope) }
    val isWaiting = kind != AndroidChatFloatingPillKind.NONE
    LaunchedEffect(wait, isWaiting, wait.attempt) {
        if (isWaiting) wait.run() else wait.finish()
    }
    return wait
}

/** One wait and its clock. The clock is `delay`, so a test can turn it. When what is waited for changes, the wait goes on. */
@Stable
internal class ChatPillWait(private val scope: CoroutineScope) {
    var phase by mutableStateOf(LoadingPhase.NOTHING)
        private set
    var attempt by mutableIntStateOf(0)
        private set

    private var hold: Job? = null

    /** Runs until it is cancelled or the last phase is there. A pill that still shows doesn't go and come back. */
    suspend fun run() {
        var waitedMs = LoadingPhase.entries.getOrNull(phase.ordinal - 1)?.endsAtMs ?: 0L
        while (true) {
            val now = LoadingPhase.at(waitedMs)
            if (phase == LoadingPhase.NOTHING && now != LoadingPhase.NOTHING) {
                hold = scope.launch { delay(LoadingPhase.holdMs(shownMs = 0L)) }
            }
            phase = now
            val endsAtMs = now.endsAtMs ?: return
            delay(endsAtMs - waitedMs)
            waitedMs = endsAtMs
        }
    }

    suspend fun finish() {
        hold?.join()
        phase = LoadingPhase.NOTHING
    }

    /** Retry: the ring stays, and the words and the way out come back when this try, too, takes long. */
    fun startAgain() {
        phase = LoadingPhase.SHOWS
        attempt += 1
    }
}

internal val AndroidChatFloatingPillKind.testTag: String
    get() = if (this == AndroidChatFloatingPillKind.SYNCING_LATEST) "chat-syncing-latest-pill" else "chat-loading-steps"
