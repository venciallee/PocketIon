package dev.antigravity.android.ui.projects

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import io.ktor.http.HttpStatusCode
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A folder that may not be read is never shown as an empty one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FolderPickerRefusedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro")

    @After
    fun close() = host.close()

    @Test
    fun `through the relay it asks for the Google sign-in`() {
        host.failsWith = HttpStatusCode.Unauthorized
        composeRule.setContent {
            AntigravityTheme {
                RemoteFolderPickerDialog(
                    coordinator = host.coordinator,
                    targetHostId = AutomationLiveHost.HOST_UUID,
                    targetHostName = "MacBook Pro",
                    initialPath = "/Users/dev/sample-repo",
                    onSelectFolder = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitUntil("no folder-picker-error-state", 20_000L) {
            composeRule.onAllNodes(hasTestTag("folder-picker-error-state")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("MacBook Pro refused access").assertIsDisplayed()
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        composeRule.onNodeWithTag("folder-picker-empty-state").assertDoesNotExist()
    }
}
