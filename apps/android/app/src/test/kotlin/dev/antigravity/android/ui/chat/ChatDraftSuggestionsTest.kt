package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.closeSheetWithBack
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PendingDraftConversation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A conversation that opens with a `/` at the beginning of its draft shows the suggestions for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatDraftSuggestionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

    /** The page changes from a new conversation to a written one, and the suggestions open in the same step. It once crashed on that. */
    @Test
    fun `a conversation and the suggestions for its draft come in one step`() {
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME)
        }
        composeRule.onNodeWithTag("home-composer-input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("verify auth")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        coordinator.chatStore.setPendingDraftConversation(
            draft = PendingDraftConversation(
                projectId = "ledger-svc",
                projectName = "ledger-svc",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                title = "Draft Chat",
            ),
            workflowCommand = null,
            draftText = "/mode",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.closeSheetWithBack("model-picker-sheet")
        composeRule.onNodeWithTag(SUGGESTIONS).assertDoesNotExist()

        coordinator.chatStore.setPendingDraftConversation(null)
        coordinator.chatStore.setActiveCascade("cas-rate-limiter")
        coordinator.chatStore.setDraftInputText("/new")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SUGGESTIONS).assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-new").assertIsDisplayed()
    }

    private companion object {
        const val SUGGESTIONS = "composer-slash-popup"
    }
}
