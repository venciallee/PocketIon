package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A conversation page without messages says why, with one button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ChatNothingHereCardsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var taps = 0

    @Test
    fun `a computer that sent nothing to show is named and can be asked again`() {
        composeRule.setContent {
            AntigravityTheme { ChatNothingToShowCard(hasSteps = true, computerName = "MacBook Pro", onRetry = { taps += 1 }) }
        }
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("No visible messages in this conversation").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro has sent nothing to show yet.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun `messages nobody asked for yet are not called missing`() {
        composeRule.setContent {
            AntigravityTheme { ChatHistoryNotLoadedCard(stepCount = 12, computerName = "MacBook Pro", onLoad = { taps += 1 }) }
        }
        composeRule.onNodeWithTag("chat-unhydrated-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("It has 12 steps on MacBook Pro.").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-btn-load-unhydrated-history").performClick()
        assertEquals(1, taps)
    }
}
