package dev.antigravity.android.ui.automations

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.activity.ComponentActivity
import dev.antigravity.android.ui.AntigravityAppRoot
import io.ktor.http.HttpStatusCode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An expired sign-in while an automation is being written: the sign-in page opens, and the form is as it was after it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationSignInRoundTripTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun waitFor(tag: String) = composeRule.waitUntil(WAIT_MS) {
        composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilGone(tag: String) = composeRule.waitUntil(WAIT_MS) {
        composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()
    }

    private fun openNewAutomation() {
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        waitFor("drawer-automations")
        composeRule.onNodeWithTag("drawer-automations").performClick()
        waitFor("btn-new-automation")
        composeRule.onNodeWithTag("btn-new-automation").performClick()
        waitFor("input-new-automation-prompt")
    }

    private fun back() {
        // To the window in front: the form is a sheet, and the activity never hears of it.
        Espresso.pressBack()
        composeRule.waitForIdle()
    }

    @Test
    fun `the form is still filled in after the sign-in page, and empty the next time`() {
        val relay = AutomationLiveHost()
        try {
            composeRule.setContent { AntigravityAppRoot(coordinator = relay.coordinator) }
            waitFor("btn-sidebar")
            openNewAutomation()
            composeRule.onNodeWithTag("input-new-automation-prompt").performTextInput(PROMPT)

            relay.failsWith = HttpStatusCode.Unauthorized
            composeRule.onNodeWithTag("btn-submit-new-automation").performClick()
            composeRule.waitUntil(WAIT_MS) {
                val signIn = composeRule.onAllNodes(hasTestTag("cloud-relay-signin-screen")).fetchSemanticsNodes()
                val banner = composeRule.onAllNodes(hasTestTag("banner-automation-save-error")).fetchSemanticsNodes()
                signIn.isNotEmpty() || banner.isNotEmpty()
            }
            if (composeRule.onAllNodes(hasTestTag("cloud-relay-signin-screen")).fetchSemanticsNodes().isEmpty()) {
                composeRule.onNode(hasText("Sign in")).performClick()
            }
            waitFor("cloud-relay-signin-screen")
            waitUntilGone("input-new-automation-prompt")

            back()
            waitFor("input-new-automation-prompt")
            composeRule.onNodeWithText(PROMPT).assertIsDisplayed()

            waitUntilGone("cloud-relay-signin-screen")
            back()
            waitFor("btn-new-automation")
            waitUntilGone("input-new-automation-prompt")
            composeRule.onNodeWithTag("btn-new-automation").performClick()
            waitFor("input-new-automation-prompt")
            composeRule.onNodeWithText(PROMPT).assertDoesNotExist()
        } finally {
            relay.close()
        }
    }

    private companion object {
        const val PROMPT = "Check the build every morning"
        const val WAIT_MS = 20_000L
    }
}
