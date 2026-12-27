package dev.antigravity.android.ui.automations

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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

/** An empty list says "No automations yet" only when every computer was read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationsEmptyStateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var retries = 0

    private fun show(hasLoaded: Boolean, isComplete: Boolean, offlineHosts: List<String> = emptyList(), offersRetry: Boolean = false) =
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                AutomationsEmptyState(
                    hasLoaded = hasLoaded,
                    isComplete = isComplete,
                    offlineHosts = offlineHosts,
                    offersRetry = offersRetry,
                    onRetry = { retries += 1 },
                    hostAccessory = {},
                    onCreateWithPrompt = {},
                )
            }
        }

    @Test
    fun `every computer was read and has none`() {
        show(hasLoaded = true, isComplete = true)
        composeRule.onNodeWithTag("automations-empty-title").assertTextEquals("No automations yet")
        composeRule.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun `an offline computer is named instead of being counted as empty`() {
        show(hasLoaded = true, isComplete = false, offlineHosts = listOf("studio-mac", "beta-mac"))
        composeRule.onNodeWithTag("automations-empty-title").assertTextEquals("No automations to show")
        composeRule.onNodeWithText("Can’t read automations on studio-mac, beta-mac while offline.").assertIsDisplayed()
    }

    @Test
    fun `a list that never loaded can be asked for again`() {
        show(hasLoaded = false, isComplete = false, offersRetry = true)
        composeRule.onNodeWithTag("automations-empty-title").assertTextEquals("Automations haven’t loaded yet")
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }
}
