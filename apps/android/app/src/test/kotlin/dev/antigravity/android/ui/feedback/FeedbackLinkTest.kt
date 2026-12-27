package dev.antigravity.android.ui.feedback

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import dev.antigravity.android.HapticsSpy
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A report that no app on the phone can open stays in the form, and the form says so. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FeedbackLinkTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var hasBrowser = false
    private val opened = mutableListOf<String>()
    private var sent = 0
    private var dismissed = 0
    private val haptics = HapticsSpy()

    private val phone = object : UriHandler {
        override fun openUri(uri: String) {
            require(hasBrowser) { "No activity found for $uri" }
            opened += uri
        }
    }

    @Test
    fun `without a browser the report stays, and Retry sends it`() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(LocalUriHandler provides phone, LocalAntigravityHaptics provides haptics) {
                    FeedbackIssueSheet(
                        environment = samplePhone,
                        initialTitle = TITLE,
                        onCompleted = { sent += 1 },
                        onDismiss = { dismissed += 1 },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Which of the two opens the browser depends on whether this build can sign in to GitHub by itself.
        val button = listOf("btn-feedback-open-browser", "btn-feedback-submit").first { tag ->
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(button).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("sheet-last-row"))
        composeRule.onNodeWithText("Couldn’t open GitHub").assertIsDisplayed()
        assertEquals("it looks as if it was sent", 0, sent + dismissed)
        composeRule.onNodeWithTag("btn-sheet-last-row-retry", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("not at every try", listOf("failed"), haptics.felt)
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("input-feedback-title"))
        composeRule.onNodeWithTag("input-feedback-title").assertTextContains(TITLE)

        hasBrowser = true
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("sheet-last-row"))
        composeRule.onNodeWithTag("btn-sheet-last-row-retry", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(1, opened.size)
        assertEquals("sent and closed", 1 to 1, sent to dismissed)
    }

    private companion object {
        const val TITLE = "The list stays empty"
    }
}
