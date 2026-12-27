package dev.antigravity.android.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.antigravity.shared.domain.CascadeChatDomainStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What is typed on Home. The page keeps each letter for itself and stores the text after a pause, as a conversation does:
 * whoever follows the store would work for every letter otherwise.
 */
@Stable
internal class HomeDraft(private val store: CascadeChatDomainStore, private val scope: CoroutineScope) {
    var text by mutableStateOf(stored())
        private set

    /** What this page knows to be in the store. Anything else there was written by somebody else, a share for example. */
    private var known = text
    private var pause: Job? = null

    private fun stored(): String = store.state.value.homeDraftInputText

    /** A letter. An empty box is stored at once, so that nothing that was deleted comes back. */
    fun type(typed: String) {
        text = typed
        pause?.cancel()
        if (typed.isEmpty()) {
            save()
        } else {
            pause = scope.launch {
                delay(PAUSE_MS)
                save()
            }
        }
    }

    /** What isn't typed: a command that was picked, words that were spoken, or nothing after a message has gone. */
    fun put(words: String) {
        pause?.cancel()
        text = words
        known = words
        store.setHomeDraftInputText(words)
    }

    /** Also called when the page goes away, so that no letter is lost. */
    fun save() {
        pause?.cancel()
        if (text == known || stored() != known) return
        known = text
        store.setHomeDraftInputText(text)
    }

    suspend fun followStore() {
        store.state.map { it.homeDraftInputText }.distinctUntilChanged().collect {
            val now = stored()
            if (now == known) return@collect
            pause?.cancel()
            known = now
            text = now
        }
    }

    private companion object {
        const val PAUSE_MS = 180L
    }
}

@Composable
internal fun rememberHomeDraft(store: CascadeChatDomainStore): HomeDraft {
    val scope = rememberCoroutineScope()
    val draft = remember(store, scope) { HomeDraft(store, scope) }
    LaunchedEffect(draft) { draft.followStore() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { draft.save() }
    DisposableEffect(draft) { onDispose { draft.save() } }
    return draft
}
