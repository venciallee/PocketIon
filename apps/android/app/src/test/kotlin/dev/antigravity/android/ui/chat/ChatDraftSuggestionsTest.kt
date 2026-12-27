package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is written in a conversation stays there, and with it the suggestions for a `/` at its beginning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatDraftSuggestionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

    private fun openConversation(cascadeId: String) {
        composeRule.runOnIdle { coordinator.chatStore.setActiveCascade(cascadeId) }
        composeRule.waitForIdle()
    }

    /** The conversation and its suggestions come in one step. The page once crashed on that. */
    @Test
    fun `back in a conversation whose draft begins with a slash its suggestions are there again`() {
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        }
        openConversation(WRITTEN_IN)
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("/new")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SUGGESTIONS).assertIsDisplayed()

        openConversation(ANOTHER)
        composeRule.onNodeWithTag(SUGGESTIONS).assertDoesNotExist()

        openConversation(WRITTEN_IN)
        composeRule.onNodeWithTag(SUGGESTIONS).assertIsDisplayed()
    }

    private companion object {
        const val WRITTEN_IN = "cas-rate-limiter"
        const val ANOTHER = "cas-flaky-settlement"
        const val SUGGESTIONS = "composer-slash-popup"
    }
}
