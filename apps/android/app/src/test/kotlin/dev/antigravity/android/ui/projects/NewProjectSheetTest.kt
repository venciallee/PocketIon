package dev.antigravity.android.ui.projects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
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
import org.robolectric.annotation.GraphicsMode

/** New project and its folder picker, with a computer that doesn't answer or refuses. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class NewProjectSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro")
    private var isOpen by mutableStateOf(true)
    private var chosen: String? = null

    @After
    fun close() = host.close()

    private fun open(content: @Composable () -> Unit) {
        composeRule.setContent { AntigravityTheme(darkTheme = true) { if (isOpen) content() } }
        composeRule.waitForIdle()
    }

    private fun openPicker() = open {
        PocketIonModalSheet(
            kind = SheetKind.Form,
            header = SheetHeader.Title("New project"),
            onDismiss = {},
            page = {
                RemoteFolderPickerPage(
                    coordinator = host.coordinator,
                    hostId = AutomationLiveHost.HOST_UUID,
                    hostName = "MacBook Pro",
                    initialPath = FOLDER,
                    onSelectFolder = { chosen = it },
                    onBack = {},
                )
            },
        ) {}
    }

    private fun exists(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", WAIT_MS) { exists(tag) }

    private fun waitForText(text: String) = composeRule.waitUntil("nobody says: $text", WAIT_MS) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun projects() = host.coordinator.workspaceStore.state.value.projects.map { it.name }

    @Test
    fun `when the first folder doesn't come its path can be typed, and Retry brings it`() {
        host.failingMethods["ReadDir"] = HttpStatusCode.GatewayTimeout
        openPicker()
        waitFor("folder-picker-error-state")

        composeRule.onNodeWithTag("btn-manual-path-toggle").performClick()
        composeRule.onNodeWithTag("input-folder-picker-manual-path").assertTextContains(FOLDER)
        composeRule.onNodeWithTag("btn-manual-path-toggle").performClick()
        composeRule.waitForIdle()

        host.failingMethods.clear()
        host.answers["ReadDir"] = """{"entries":[{"uri":"file://$FOLDER/ledger-svc","fileType":2}]}"""
        composeRule.onNodeWithTag("btn-retry-folder-picker").performClick()
        waitFor("folder-row-ledger-svc")
        composeRule.onNodeWithTag("folder-row-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-confirm-select-folder").performClick()
        composeRule.waitForIdle()
        assertEquals(FOLDER, chosen)
    }

    @Test
    fun `a folder that takes long has grey rows after 300 ms, and until then the rows before it`() {
        host.answers["ReadDir"] = """{"entries":[{"uri":"file://$FOLDER/ledger-svc","fileType":2}]}"""
        openPicker()
        waitFor("folder-row-ledger-svc")
        val answer = CompletableDeferred<Unit>()
        host.gate = answer
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("folder-row-ledger-svc").performClick()
        repeat(15) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertFalse("grey rows in frame $frame", exists("sheet-skeleton"))
            assertTrue("no rows in frame $frame", exists("folder-row-ledger-svc"))
        }
        composeRule.mainClock.advanceTimeBy(200)
        assertTrue("still nothing after 450 ms", exists("sheet-skeleton"))

        composeRule.mainClock.autoAdvance = true
        host.answers["ReadDir"] = """{"entries":[{"uri":"file://$FOLDER/ledger-svc/docs","fileType":2}]}"""
        answer.complete(Unit)
        composeRule.waitUntil("the grey rows stay", WAIT_MS) { !exists("sheet-skeleton") }
        composeRule.onNodeWithTag("folder-row-docs").assertIsDisplayed()
        assertFalse("a row of the folder before", exists("folder-row-ledger-svc"))
    }

    @Test
    fun `an Antigravity that can't list folders says so, and the typed path is taken as it is`() {
        host.failingMethods["ReadDir"] = HttpStatusCode.NotImplemented
        openPicker()
        waitForText(UeWords.cantBrowseFolders(AppLanguage.ENGLISH))

        composeRule.onNodeWithTag("input-folder-picker-manual-path").assertTextContains(FOLDER)
        composeRule.onNodeWithTag("btn-confirm-select-folder").performClick()
        composeRule.waitForIdle()
        assertEquals(FOLDER, chosen)
    }

    @Test
    fun `a project is created although its sheet is closed`() {
        create()
        host.gate?.complete(Unit)
        composeRule.waitUntil("the computer has no project", WAIT_MS) {
            host.coordinator.workspaceStore.state.value.projects.any { it.name == NAME && it.localProjectId != null }
        }
        assertNull(host.coordinator.currentActionFeedback.value)
    }

    @Test
    fun `a project the computer refuses is taken back, and that is told`() {
        host.failingMethods["CreateProject"] = HttpStatusCode.InternalServerError
        create()
        host.gate?.complete(Unit)
        composeRule.waitUntil("nobody is told", WAIT_MS) {
            host.coordinator.currentActionFeedback.value?.kind == ActionFeedbackKind.NOTICE
        }
        assertFalse("it stays in the list", NAME in projects())
    }

    /** The answer waits for the gate, so the sheet is gone before it comes. */
    private fun create() {
        open { CreateProjectScreen(coordinator = host.coordinator, onDismiss = { isOpen = false }) }
        composeRule.onNodeWithTag("runtime-local").performClick()
        composeRule.onNodeWithTag("input-project-name").performTextInput(NAME)
        composeRule.waitForIdle()
        host.gate = CompletableDeferred()
        composeRule.onNodeWithTag("btn-create-project-submit").performClick()
        composeRule.waitForIdle()
        assertEquals("the sheet waits for the computer", false, exists("sheet-new-project"))
        assertTrue("it isn't shown at once", NAME in projects())
    }

    private companion object {
        const val FOLDER = "/Users/dev/code"
        const val NAME = "payments"
        const val WAIT_MS = 20_000L
    }
}
