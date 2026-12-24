package dev.antigravity.android

import androidx.compose.runtime.mutableStateMapOf
import dev.antigravity.android.ui.chat.ChatCommitTimeAnchor
import dev.antigravity.android.ui.chat.ChatPlaceScreen
import dev.antigravity.android.ui.chat.ChatReadingPlace
import dev.antigravity.android.ui.chat.ChatReadingPlaceKeeper
import dev.antigravity.android.ui.chat.ChatTurnFoldSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatReadingPlaceKeeperTest {

    private val keeper = ChatReadingPlaceKeeper()
    private val turnFoldSession = ChatTurnFoldSession()
    private val terminalExpansion = mutableStateMapOf<String, Boolean>()

    @Test
    fun `the place is there again when the screen on top closes`() {
        openChat("a", place("a"))

        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        assertEquals(place("a"), keeper.placeFor("a"))
        keeper.onScreen(ChatPlaceScreen.Chat("a"))
        assertEquals(place("a"), keeper.placeFor("a"))
    }

    @Test
    fun `one screen on top of another keeps the place of the chat below`() {
        val detach = openChat("a", place("a"))
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)
        detach()

        // Settings opens the rules: the same kind of screen, and no chat to ask any more.
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        assertEquals(place("a"), keeper.placeFor("a"))
    }

    @Test
    fun `a chat opened from home starts at its newest message`() {
        openChat("a", place("a"))
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)
        keeper.onScreen(ChatPlaceScreen.Chat("a"))

        keeper.onScreen(ChatPlaceScreen.Elsewhere)

        assertNull(keeper.placeFor("a"))
    }

    @Test
    fun `leaving for home from the screen on top forgets the place`() {
        openChat("a", place("a"))
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        keeper.onScreen(ChatPlaceScreen.Elsewhere)
        keeper.onScreen(ChatPlaceScreen.Chat("a"))

        assertNull(keeper.placeFor("a"))
    }

    @Test
    fun `another chat never gets the place`() {
        openChat("a", place("a"))
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        assertNull(keeper.placeFor("b"))
        keeper.onScreen(ChatPlaceScreen.Chat("b"))
        assertNull(keeper.placeFor("a"))
    }

    @Test
    fun `a chat that follows its newest message has no place to keep`() {
        openChat("a", place = null)

        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        assertNull(keeper.placeFor("a"))
    }

    @Test
    fun `the place is the one from the last time the chat was covered`() {
        openChat("a", place("a", offsetPx = -10))
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)
        openChat("a", place("a", offsetPx = -400))

        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        assertEquals(-400, keeper.placeFor("a")?.anchor?.viewportOffsetPx)
    }

    @Test
    fun `a chat that is going away does not detach the one that replaced it`() {
        val detachOld = openChat("a", place("a", offsetPx = -10))
        openChat("a", place("a", offsetPx = -400))

        detachOld()
        keeper.onScreen(ChatPlaceScreen.OnTopOfChat)

        assertEquals(-400, keeper.placeFor("a")?.anchor?.viewportOffsetPx)
    }

    private fun openChat(cascadeId: String, place: ChatReadingPlace?): () -> Unit {
        keeper.onScreen(ChatPlaceScreen.Chat(cascadeId))
        return keeper.attach { place }
    }

    private fun place(cascadeId: String, offsetPx: Int = -120) = ChatReadingPlace(
        cascadeId = cascadeId,
        anchor = ChatCommitTimeAnchor(
            rowKey = "row-7",
            viewportOffsetPx = offsetPx,
            fallbackRowKeys = listOf("row-8"),
            wasChromeAtIndexZero = false,
            capturedAtMonotonicMs = 0L,
        ),
        listIndex = 8,
        listOffsetPx = -offsetPx,
        topItemId = "row-1",
        hiddenPrefixCount = 3,
        totalItemCount = 40,
        windowDisplayIndex = 7,
        seenSteps = emptyList(),
        unreadCount = 0,
        turnFoldSession = turnFoldSession,
        terminalExpansion = terminalExpansion,
    )
}
