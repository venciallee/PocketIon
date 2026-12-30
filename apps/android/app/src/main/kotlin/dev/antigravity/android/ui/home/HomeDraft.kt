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
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.antigravity.shared.domain.CascadeChatDomainStore
import dev.antigravity.shared.model.ComposerDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What is typed on Home. The page keeps each letter and inline name for itself and stores the draft after a pause,
 * as a conversation does: whoever follows the store would work for every letter otherwise.
 */
@Stable
internal class HomeDraft(private val store: CascadeChatDomainStore, private val scope: CoroutineScope) {
    var draft by mutableStateOf(stored())
        private set
    var selection by mutableStateOf(TextRange(draft.toInlineTextSnapshot().text.length))
    var hasTouched by mutableStateOf(false)

    val text: String get() = draft.plainText

    /** What this page knows to be in the store. Anything else there was written by somebody else, a share for example. */
    private var known = draft
    private var pause: Job? = null

    private fun stored(): ComposerDraft = store.state.value.homeDraft

    /** A letter or inline edit. An empty box is stored at once, so that nothing that was deleted comes back. */
    fun type(nextDraft: ComposerDraft, nextSelection: TextRange) {
        val namesChanged = nextDraft.names != draft.names
        draft = nextDraft
        selection = nextSelection
        pause?.cancel()
        if (nextDraft.isEmpty || namesChanged) {
            save()
        } else {
            pause = scope.launch {
                delay(PAUSE_MS)
                save()
            }
        }
    }

    /** What isn't typed: a command/name that was picked, words that were spoken, or nothing after a message has gone. */
    fun put(nextDraft: ComposerDraft, nextSelection: TextRange? = null) {
        pause?.cancel()
        draft = nextDraft
        selection = nextSelection ?: TextRange(nextDraft.toInlineTextSnapshot().text.length)
        if (nextDraft.isEmpty) hasTouched = false
        known = nextDraft
        store.setHomeDraft(nextDraft)
    }

    fun putText(words: String) = put(ComposerDraft.plain(words))

    /** Also called when the page goes away, so that no letter is lost. */
    fun save() {
        pause?.cancel()
        if (draft == known || stored() != known) return
        known = draft
        store.setHomeDraft(draft)
    }

    suspend fun followStore() {
        store.state.map { it.homeDraft }.distinctUntilChanged().collect {
            val now = stored()
            if (now == known) return@collect
            pause?.cancel()
            known = now
            draft = now
            selection = TextRange(now.toInlineTextSnapshot().text.length)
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
