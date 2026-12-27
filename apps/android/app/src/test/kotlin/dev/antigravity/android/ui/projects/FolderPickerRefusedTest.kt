package dev.antigravity.android.ui.projects

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private var signIns = 0

    @After
    fun close() = host.close()

    private fun open() = composeRule.setContent {
        AntigravityTheme {
            CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) {
                PocketIonModalSheet(
                    kind = SheetKind.Form,
                    header = SheetHeader.Title("New project"),
                    onDismiss = {},
                    page = {
                        RemoteFolderPickerPage(
                            coordinator = host.coordinator,
                            hostId = AutomationLiveHost.HOST_UUID,
                            hostName = "MacBook Pro",
                            initialPath = "/Users/dev/sample-repo",
                            onSelectFolder = {},
                            onBack = {},
                        )
                    },
                ) {}
            }
        }
    }

    private fun exists(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    @Test
    fun `through the relay it asks for the Google sign-in`() {
        host.failsWith = HttpStatusCode.Unauthorized
        open()
        waitFor(FAILED)
        composeRule.onNodeWithText("Couldn’t load folders").assertIsDisplayed()
        composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again, then retry.").assertIsDisplayed()
        assertFalse(exists(EMPTY))
        composeRule.onNodeWithText("Sign in to Google").assertIsDisplayed().performClick()
        assertEquals(1, signIns)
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
    fun `the answer for a folder that was left says nothing about the one that is open`() = runBlocking {
        host.answers["ReadDir"] = DOCS
        val browser = RemoteFolderBrowser(host.coordinator, AutomationLiveHost.HOST_UUID, "MacBook Pro", AppLanguage.ENGLISH)
        val first = CompletableDeferred<Unit>()
        host.gate = first
        val left = launch { browser.load("/Users/dev/left") }
        waitForReads(1)
        val second = CompletableDeferred<Unit>()
        host.gate = second
        val open = launch { browser.load("/Users/dev/open") }
        waitForReads(2)

        host.gate = null
        host.failsWith = HttpStatusCode.GatewayTimeout
        first.complete(Unit)
        left.join()
        assertNull(browser.failure)
        assertTrue("the open folder is still on its way", browser.isLoading)

        host.failsWith = null
        second.complete(Unit)
        open.join()
        assertEquals("/Users/dev/open", browser.path)
        assertEquals(listOf("docs"), browser.folders.map { it.name })
        assertFalse(browser.isLoading)
    }

    private suspend fun waitForReads(count: Int) = withTimeout(WAIT_MS) {
        while (host.calls.count { it == "ReadDir" } < count) delay(POLL_MS)
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val POLL_MS = 10L
        const val FAILED = "folder-picker-error-state"
        const val EMPTY = "folder-picker-empty-state"
        const val DOCS = """{"entries":[{"uri":"file:///Users/dev/sample-repo/docs","fileType":"FILE_TYPE_DIRECTORY"}]}"""
    }
}
