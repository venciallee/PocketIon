package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.ConversationMenuDropdown
import dev.antigravity.shared.model.ConversationMenuConversationState
import dev.antigravity.shared.model.ConversationMenuModel
import dev.antigravity.shared.model.ConversationMenuSurface
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A live update while the menu is open must not lose a tap, move a row, or reverse a toggle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ConversationMenuDropdownStabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var expanded by mutableStateOf(true)
    private var state by mutableStateOf(ConversationMenuConversationState(cascadeId = "cid-1"))
    private val calls = mutableListOf<String>()

    private fun showMenu(surface: ConversationMenuSurface, state: ConversationMenuConversationState) {
        this.state = state
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Box {
                    ConversationMenuDropdown(
                        expanded = expanded,
                        groups = ConversationMenuModel.build(surface = surface, conversation = this@ConversationMenuDropdownStabilityTest.state),
                        isChinese = false,
                        onDismissRequest = { expanded = false },
                        onStop = { calls += "stop" },
                        onPinToggle = { calls += "pin" },
                        onRename = { calls += "rename" },
                        onCopyId = { calls += "copy" },
                        onArchiveToggle = { calls += "archive" },
                        onDelete = { calls += "delete" },
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** Finger goes down, the host pushes an update, finger comes up. */
    private fun tapAcrossUpdate(tag: String, update: () -> Unit) {
        composeRule.onNodeWithTag(tag).performTouchInput { down(center) }
        composeRule.runOnIdle(update)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-more-menu").performTouchInput { up() }
        composeRule.waitForIdle()
    }

    @Test
    fun chatTapSurvivesForkRowDisappearingMidPress() {
        showMenu(ConversationMenuSurface.CHAT, ConversationMenuConversationState(cascadeId = "cid-1", hasForkableStep = true))
        tapAcrossUpdate("chat-menu-copy-id") { state = state.copy(hasForkableStep = false, additions = 12) }
        assertEquals(listOf("copy"), calls)
    }

    @Test
    fun homeTapSurvivesStopRowDisappearingMidPress() {
        showMenu(ConversationMenuSurface.LIST, ConversationMenuConversationState(cascadeId = "cid-1", isRunning = true))
        tapAcrossUpdate("chat-menu-rename") { state = state.copy(isRunning = false) }
        assertEquals(listOf("rename"), calls)
    }

    @Test
    fun toggleAlreadyAppliedByTheHostIsNotReversed() {
        showMenu(ConversationMenuSurface.CHAT, ConversationMenuConversationState(cascadeId = "cid-1"))
        composeRule.runOnIdle { state = state.copy(isPinned = true) }
        composeRule.onNodeWithTag("chat-menu-pin").performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun stopAfterTheTurnEndedDoesNotCancelTheFinishedTurn() {
        showMenu(ConversationMenuSurface.LIST, ConversationMenuConversationState(cascadeId = "cid-1", isRunning = true))
        composeRule.runOnIdle { state = state.copy(isRunning = false) }
        composeRule.onNodeWithTag("chat-menu-stop").performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun reopeningShowsTheLatestState() {
        showMenu(ConversationMenuSurface.CHAT, ConversationMenuConversationState(cascadeId = "cid-1"))
        composeRule.runOnIdle { state = state.copy(isPinned = true) }
        composeRule.onNodeWithText("Pin").assertIsDisplayed()
        composeRule.runOnIdle { expanded = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { expanded = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unpin").assertIsDisplayed()
    }
}
