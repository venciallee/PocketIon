package dev.antigravity.android.ui.chat

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.antigravity.shared.model.CascadeStep

/** Where the reader was in a conversation, and what the list needs to look the same again. */
internal data class ChatReadingPlace(
    val cascadeId: String,
    val anchor: ChatCommitTimeAnchor,
    val listIndex: Int,
    val listOffsetPx: Int,
    val topItemId: String?,
    val hiddenPrefixCount: Int,
    val totalItemCount: Int,
    val windowDisplayIndex: Int,
    val seenSteps: List<CascadeStep>,
    val unreadCount: Int,
    /** Knows which finished turns stay unfolded because the reader was in them. */
    val turnFoldSession: ChatTurnFoldSession,
    /** Command outputs the reader opened or closed, by step. */
    val terminalExpansion: SnapshotStateMap<String, Boolean>,
)

/** What is on screen, as far as the reader's place in a conversation is concerned. */
internal sealed interface ChatPlaceScreen {
    data class Chat(val cascadeId: String) : ChatPlaceScreen

    /** A screen that goes back to the conversation it was opened from: changes, plan, settings, rules. */
    data object OnTopOfChat : ChatPlaceScreen

    data object Elsewhere : ChatPlaceScreen
}

/**
 * Remembers the reader's place while another screen is on top of the chat, because the chat leaves the
 * composition then. A conversation that is opened anew has no place here, so it starts at its newest message.
 */
class ChatReadingPlaceKeeper {
    private var screen: ChatPlaceScreen = ChatPlaceScreen.Elsewhere
    private var place: ChatReadingPlace? = null
    private var capture: (() -> ChatReadingPlace?)? = null

    /** The chat on screen offers to say where the reader is. Returns what to call when that chat goes away. */
    internal fun attach(capture: () -> ChatReadingPlace?): () -> Unit {
        this.capture = capture
        return { if (this.capture === capture) this.capture = null }
    }

    /** Call when the screen has changed and the previous one can still be asked. */
    internal fun onScreen(next: ChatPlaceScreen) {
        val previous = screen
        if (next == previous) return
        screen = next
        place = when (next) {
            ChatPlaceScreen.OnTopOfChat ->
                if (previous is ChatPlaceScreen.Chat) capture?.invoke() else place
            is ChatPlaceScreen.Chat ->
                place?.takeIf { previous == ChatPlaceScreen.OnTopOfChat && it.cascadeId == next.cascadeId }
            ChatPlaceScreen.Elsewhere -> null
        }
    }

    internal fun placeFor(cascadeId: String): ChatReadingPlace? = place?.takeIf { it.cascadeId == cascadeId }
}

internal fun LazyListState.visibleItemSnapshots(): List<ChatVisibleItemSnapshot> =
    layoutInfo.visibleItemsInfo.map { info ->
        ChatVisibleItemSnapshot(
            index = info.index,
            key = info.key as? String,
            offsetPx = info.offset,
            sizePx = info.size,
        )
    }

/** Puts the row of [anchor] back where it was. Without that row, one that was on screen with it goes to the top. */
internal suspend fun LazyListState.returnTo(anchor: ChatCommitTimeAnchor, renderedRowIds: List<String>) {
    val plan = evaluatePostCommitAnchorCorrection(
        anchor = anchor,
        postCommitVisibleItems = emptyList(),
        newRenderedRowIds = renderedRowIds,
        topChromeCount = if (renderedRowIds.isEmpty()) 0 else 1,
    )
    if (plan is ChatAnchorCorrectionPlan.AdjustToItem) {
        scrollToItem(plan.targetListIndex, plan.scrollOffsetPx)
        if (plan.scrollByPx != 0f) scrollBy(plan.scrollByPx)
    }
}
