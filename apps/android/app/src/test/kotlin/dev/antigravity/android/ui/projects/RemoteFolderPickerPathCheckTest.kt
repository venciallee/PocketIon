package dev.antigravity.android.ui.projects

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val GO = "btn-folder-picker-go"
private const val USE_THIS_FOLDER = "btn-confirm-select-folder"
private const val PATH_FIELD = "input-folder-picker-manual-path"
private const val WAIT_MS = 10_000L

/** Two buttons have a typed path checked on the computer. Only the one that was tapped works, and the other one waits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class RemoteFolderPickerPathCheckTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost().apply {
        answers["StatUri"] = """{"fileType":"FILE_TYPE_DIRECTORY"}"""
    }
    private val answer = CompletableDeferred<Unit>()
    private val chosen = mutableListOf<String>()

    @After
    fun closeHost() = host.close()

    private fun has(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** Leaves the picker with a typed path, and a computer that takes its time to answer. */
    private fun typeAPath() {
        composeRule.setContent {
            AntigravityTheme {
                PocketIonModalSheet(
                    kind = SheetKind.Form,
                    header = SheetHeader.Title("New project"),
                    onDismiss = {},
                    page = {
                        RemoteFolderPickerPage(
                            coordinator = host.coordinator,
                            hostId = AutomationLiveHost.HOST_UUID,
                            hostName = "demo-mac-studio",
                            initialPath = "/demo",
                            onSelectFolder = { chosen += it },
                            onBack = {},
                        )
                    },
                ) {}
            }
        }
        composeRule.waitUntil(WAIT_MS) { has("row-parent-folder") }
        composeRule.onNodeWithTag("btn-manual-path-toggle").performClick()
        composeRule.onNodeWithTag(PATH_FIELD).performTextReplacement("/demo/project")
        host.gate = answer
    }

    private fun assertOnlyThisOneWorks(working: String, waiting: String) {
        composeRule.waitUntil(WAIT_MS) { "StatUri" in host.calls }
        composeRule.onNodeWithTag(working).assertIsNotEnabled().assert(hasStateDescription("Working"))
        composeRule.onNodeWithTag(waiting).assertIsNotEnabled().assert(!hasStateDescription("Working"))
    }

    @Test
    fun `Go works alone and opens the folder`() {
        typeAPath()
        composeRule.onNodeWithTag(GO).performClick()
        assertOnlyThisOneWorks(working = GO, waiting = USE_THIS_FOLDER)
        composeRule.onNodeWithTag(USE_THIS_FOLDER).performClick()

        answer.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !has(PATH_FIELD) }
        assertEquals(emptyList<String>(), chosen)
    }

    @Test
    fun `Use this folder works alone and takes the folder once`() {
        typeAPath()
        composeRule.onNodeWithTag(USE_THIS_FOLDER).performClick()
        assertOnlyThisOneWorks(working = USE_THIS_FOLDER, waiting = GO)
        composeRule.onNodeWithTag(USE_THIS_FOLDER).performClick()
        composeRule.onNodeWithTag(PATH_FIELD).performImeAction()

        answer.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { chosen.isNotEmpty() }
        composeRule.waitForIdle()
        assertEquals(listOf("/demo/project"), chosen)
        composeRule.onNodeWithTag(PATH_FIELD).assertExists()
    }
}
