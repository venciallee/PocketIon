package dev.antigravity.android.ui.projects

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A folder that was not read is never shown as an empty one, and the card says why it was not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FolderPickerRefusedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro")

    @After
    fun close() = host.close()

    private fun open() = composeRule.setContent {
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

    private fun exists(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    @Test
    fun `through the relay it asks for the Google sign-in`() {
        host.failsWith = HttpStatusCode.Unauthorized
        open()
        waitFor(FAILED)
        composeRule.onNodeWithText("Couldn’t open this folder").assertIsDisplayed()
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        assertFalse(exists(EMPTY))
    }

    @Test
    fun `a computer that answered with an error is not called silent, and Retry opens the folder`() {
        host.failsWith = HttpStatusCode.InternalServerError
        open()
        waitFor(FAILED)
        composeRule.onNodeWithText("MacBook Pro answered with an error.").assertIsDisplayed()

        host.failsWith = null
        host.answers["ReadDir"] = DOCS
        composeRule.onNodeWithTag("btn-retry-folder-picker").performClick()
        waitFor("folder-row-docs")
        assertFalse(exists(FAILED))
    }

    @Test
    fun `an offline computer is named, and nobody calls its folder empty`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        open()
        waitFor(FAILED)
        composeRule.onNodeWithText("MacBook Pro is offline").assertIsDisplayed()
        assertFalse(exists(EMPTY))
    }

    @Test
    fun `the answer for a folder that was left says nothing about the one that is open`() {
        val first = CompletableDeferred<Unit>()
        host.gate = first
        open()
        composeRule.waitUntil("nothing was asked", WAIT_MS) { "ReadDir" in host.calls }

        val second = CompletableDeferred<Unit>()
        host.gate = second
        composeRule.onNodeWithTag("breadcrumb-0").performClick()
        composeRule.waitUntil("the other folder was not asked for", WAIT_MS) { host.calls.count { it == "ReadDir" } == 2 }

        host.gate = null
        host.failsWith = HttpStatusCode.GatewayTimeout
        first.complete(Unit)
        composeRule.waitUntil("the first read did not end", WAIT_MS) {
            host.coordinator.connectionState.value.recentDiagnosticEvents.any { it.code == "FolderPicker.readFailed" }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        assertFalse(exists(FAILED))

        host.failsWith = null
        host.answers["ReadDir"] = DOCS
        second.complete(Unit)
        waitFor("folder-row-docs")
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val FAILED = "folder-picker-error-state"
        const val EMPTY = "folder-picker-empty-state"
        const val DOCS = """{"entries":[{"uri":"file:///Users/dev/sample-repo/docs","fileType":"FILE_TYPE_DIRECTORY"}]}"""
    }
}
