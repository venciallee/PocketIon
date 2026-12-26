package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Files and Folder of Add Context say while a folder is read, when it is empty, and when it can't be read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AddContextFolderStatesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro")

    @After
    fun close() = host.close()

    private fun open(row: String) {
        composeRule.setContent {
            AntigravityTheme {
                AddContextSheetScreen(
                    coordinator = host.coordinator,
                    onDismiss = {},
                    showHomeBackdrop = false,
                    isCloudSessionOverride = false,
                    workspaceUriOverride = ROOT,
                )
            }
        }
        composeRule.onNodeWithTag(row).performClick()
    }

    private fun exists(tag: String) = composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    private fun waitForRing(label: String) = composeRule.waitUntil("no ring: $label", WAIT_MS) {
        composeRule.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun holdAnswers() = CompletableDeferred<Unit>().also { host.gate = it }

    @Test
    fun `a ring, then what it waits for, then an empty folder`() {
        host.answers["ReadDir"] = NOTHING
        val answer = holdAnswers()
        open("ctx-menu-files")
        waitForRing("Loading files")
        assertFalse(exists(EMPTY))
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.onNodeWithTag("loading-says").assertIsDisplayed()
        composeRule.onNodeWithText("Connecting to MacBook Pro").assertIsDisplayed()

        answer.complete(Unit)
        waitFor(EMPTY)
        composeRule.onNodeWithText("This folder is empty").assertIsDisplayed()
    }

    @Test
    fun `a folder that is just being opened is never called empty, and can be added itself`() {
        host.answers["ReadDir"] = DOCS_AND_README
        open("ctx-menu-folder")
        waitFor("btn-ctx-open-dir-file:docs/")

        host.answers["ReadDir"] = NOTHING
        val answer = holdAnswers()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("btn-ctx-open-dir-file:docs/").performClick()
        repeat(4) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertFalse("called empty in frame $frame", exists(EMPTY))
        }
        composeRule.mainClock.autoAdvance = true
        waitForRing("Loading the folder")

        answer.complete(Unit)
        waitFor(EMPTY)
        composeRule.onNodeWithText("No subfolders here").assertIsDisplayed()
        composeRule.onNodeWithText("Select this folder").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-ctx-select-current-folder").performClick()
        composeRule.onNodeWithText("Selected current folder").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-add-context-apply").performClick()
        composeRule.waitForIdle()
        val added = host.coordinator.workspaceStore.state.value.attachedComposerChips
        assertTrue("added: $added", added.any { it.targetUri?.trimEnd('/') == "$ROOT/docs" })
    }

    @Test
    fun `a search without matches says so and can be cleared`() {
        host.answers["ReadDir"] = DOCS_AND_README
        open("ctx-menu-files")
        waitFor(README)

        composeRule.onNodeWithTag("input-context-search").performTextInput("zzz")
        waitFor(EMPTY)
        composeRule.onNodeWithText("No matches for “zzz”").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-state-clear-search").performClick()
        waitFor(README)
        assertFalse(exists(EMPTY))
    }

    @Test
    fun `a folder that could not be read is not called empty, and Retry reads it`() {
        host.failsWith = HttpStatusCode.GatewayTimeout
        open("ctx-menu-files")
        waitFor("ctx-workspace-error-banner")
        assertFalse(exists(EMPTY))

        host.answers["ReadDir"] = DOCS_AND_README
        host.failsWith = null
        composeRule.onNodeWithTag("btn-ctx-workspace-retry").performClick()
        waitFor(README)
        assertFalse(exists("ctx-workspace-error-banner"))
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val ROOT = "file:///Users/dev/sample-repo"
        const val EMPTY = "ctx-workspace-empty-state"
        const val README = "context-candidate-file:README.md"
        const val NOTHING = """{"entries":[]}"""
        const val DOCS_AND_README =
            """{"entries":[{"uri":"$ROOT/docs","fileType":"FILE_TYPE_DIRECTORY"},{"uri":"$ROOT/README.md","fileType":"FILE_TYPE_FILE"}]}"""
    }
}
