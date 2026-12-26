package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What can be undone never asks first: it is done, and the toast takes it back, also when the list was read again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class UndoToastUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

    /** The list as the computer has it, once it knows what was done to [conversation]. */
    private fun showList(change: (CascadeSummary) -> CascadeSummary = { it }) {
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                change(
                    CascadeSummary(
                        cascadeId = CONVERSATION,
                        title = "Conversation 1",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/code/ledger-svc",
                        status = CortexStepStatus.DONE,
                        stepCount = 1,
                        isUnread = true,
                        updatedAtEpochMs = 1_000L,
                    ),
                ),
            ),
        )
        composeRule.waitForIdle()
    }

    private fun open(language: AppLanguage = AppLanguage.ENGLISH) {
        showList()
        coordinator.settingsStore.setAppLanguage(language)
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME)
        }
        composeRule.waitForIdle()
    }

    private fun conversation() =
        coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == CONVERSATION }

    private fun choose(menuItem: String) {
        composeRule.onNodeWithTag("home-unread-item-$CONVERSATION").performTouchInput { longClick() }
        composeRule.onNodeWithTag(menuItem).performClick()
        composeRule.waitForIdle()
    }

    private fun assertToast(text: String, action: String) {
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
        composeRule.onNodeWithText(text).assertIsDisplayed()
        composeRule.onNodeWithTag("action-feedback-snackbar-action").assertTextEquals(action)
    }

    private fun undo() {
        composeRule.onNodeWithTag("action-feedback-snackbar-action").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `Pin is done at once and Undo takes it back after the list was read again`() {
        open()
        choose("chat-menu-pin")
        assertToast("Pinned to the top", action = "Undo")
        assertEquals(true, conversation().isPinned)
        showList { it.copy(isPinned = true) }
        assertEquals(true, conversation().isPinned)
        undo()
        assertEquals(false, conversation().isPinned)
    }

    @Test
    fun `Archive is done at once and Undo takes it back after the list was read again`() {
        open()
        choose("chat-menu-archive")
        assertToast("Archived", action = "Undo")
        assertEquals(true, conversation().isArchived)
        showList { it.copy(isArchived = true) }
        assertEquals(true, conversation().isArchived)
        undo()
        assertEquals(false, conversation().isArchived)
    }

    @Test
    fun `Mark as read is done at once and Undo takes it back after the list was read again`() {
        open()
        choose("chat-menu-unread")
        assertToast("Marked as read", action = "Undo")
        composeRule.onNodeWithTag("home-unread-item-$CONVERSATION").assertDoesNotExist()
        showList { it.copy(isUnread = false) }
        composeRule.onNodeWithTag("home-unread-item-$CONVERSATION").assertDoesNotExist()
        undo()
        composeRule.onNodeWithTag("home-unread-item-$CONVERSATION").assertIsDisplayed()
        assertEquals(true, conversation().isUnread)
    }

    @Test
    fun `the three say it in Chinese`() {
        open(AppLanguage.ZH_HANS)
        choose("chat-menu-pin")
        assertToast("已置顶", action = "撤销")
        undo()
        composeRule.onNodeWithText("已取消置顶").assertIsDisplayed()
        // It stands above the composer, over the row that is held next.
        composeRule.onNodeWithTag("action-feedback-snackbar").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        choose("chat-menu-unread")
        assertToast("已标为已读", action = "撤销")
        undo()
        choose("chat-menu-archive")
        assertToast("已归档", action = "撤销")
    }

    private companion object {
        const val CONVERSATION = "cas-1"
    }
}
