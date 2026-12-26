package dev.antigravity.android.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.review.openSampleConversation
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import io.ktor.http.HttpStatusCode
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
    private var signIns = 0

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

    private fun showOffline(isNoInternet: Boolean = false, failure: SheetListFailure? = null, isTryingAgain: Boolean = false) =
        composeRule.setContent {
            AntigravityTheme {
                CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                    ChatOfflineCard("MacBook Pro", isNoInternet, failure, isTryingAgain, onRetry = { taps += 1 })
                }
            }
        }

    @Test
    fun `an offline computer is named, with Retry`() {
        showOffline(failure = SheetListFailure(SheetListFailure.Kind.NO_ANSWER))
        composeRule.onNodeWithTag("chat-offline-card").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        composeRule.onNodeWithTag(RETRY).performClick()
        assertEquals(1, taps)
    }

    @Test
    fun `without internet nobody blames the computer`() {
        showOffline(isNoInternet = true)
        composeRule.onNodeWithText("No internet connection").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an offline card that is tried again stays and takes no second tap`() {
        showOffline(isTryingAgain = true)
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        composeRule.onNodeWithTag(RETRY).assertIsNotEnabled().performClick()
        assertEquals(0, taps)
    }

    @Test
    fun `an expired Google sign-in is not called offline, and its button opens the sign-in`() {
        showOffline(failure = GOOGLE)
        composeRule.onNodeWithText("Couldn’t load the conversation").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Google").performClick()
        assertEquals(1, signIns)
        assertEquals(0, taps)
    }

    @Test
    fun `a refused conversation says where to sign in`() {
        composeRule.setContent {
            AntigravityTheme {
                ChatLoadFailedCard(
                    problem = ChatLoadProblem(SheetListFailure(SheetListFailure.Kind.SIGN_IN), text = "HTTP 401"),
                    computerName = "MacBook Pro",
                    isTryingAgain = false,
                    onRetry = {},
                )
            }
        }
        composeRule.onNodeWithText("MacBook Pro refused access").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in again on MacBook Pro, then retry.").assertIsDisplayed()
    }

    // region The sheet with the Swarm and the background tasks

    private fun showActivity(isSwarm: Boolean, content: PageContent, failure: SheetListFailure? = null) = composeRule.setContent {
        AntigravityTheme {
            NothingInActivity(isSwarm, content, failure, "MacBook Pro", isTryingAgain = false, onRetry = { taps += 1 })
        }
    }

    @Test
    fun `a Swarm that could not be read is not called missing`() {
        showActivity(isSwarm = true, PageContent.FAILED, SheetListFailure(SheetListFailure.Kind.OTHER))
        composeRule.onNodeWithText("Couldn’t load the Swarm").assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()
        composeRule.onNodeWithTag("activity-empty-state").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-activity-retry").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun `without a Swarm it says how to start one`() {
        showActivity(isSwarm = true, PageContent.EMPTY)
        composeRule.onNodeWithTag("activity-empty-state").assertIsDisplayed()
        composeRule.onNodeWithText("No Swarm yet").assertIsDisplayed()
        composeRule.onNodeWithText("Type /swarm to start one.").assertIsDisplayed()
    }

    @Test
    fun `background tasks that are on their way are grey bars, not an empty list`() {
        showActivity(isSwarm = false, PageContent.BARS)
        composeRule.onNodeWithTag("activity-loading").assertIsDisplayed()
        composeRule.onNodeWithTag("activity-empty-state").assertDoesNotExist()
    }

    @Test
    fun `the sheet asks the computer, and says that it failed`() {
        val host = AutomationLiveHost(name = "MacBook Pro").apply { openSampleConversation() }
        try {
            host.failsWith = HttpStatusCode.InternalServerError
            composeRule.setContent {
                AntigravityTheme {
                    ConversationActivitySheet(host.coordinator, onDismiss = {}, initialTab = ConversationActivityTab.SWARM)
                }
            }
            composeRule.waitUntil("no activity-load-failed", 20_000L) {
                composeRule.onAllNodes(hasTestTag("activity-load-failed")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("activity-empty-state").assertDoesNotExist()
        } finally {
            host.close()
        }
    }

    // endregion

    private companion object {
        const val RETRY = "btn-chat-load-retry"
        val GOOGLE = SheetListFailure(SheetListFailure.Kind.SIGN_IN, isHostRefusal = false)
    }
}
