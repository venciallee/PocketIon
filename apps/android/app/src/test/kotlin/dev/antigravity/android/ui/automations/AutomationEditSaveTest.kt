package dev.antigravity.android.ui.automations

import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import dev.antigravity.android.HapticsSpy
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What Edit automation lets you save, and what it says when the save did not work. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AutomationEditSaveTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var signInRequests = 0
    private var closed = false
    private val haptics = HapticsSpy()

    private fun edit(coordinator: AntigravityCoreCoordinator, automationId: String) {
        composeRule.setContent {
            CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                AntigravityTheme {
                    AutomationEditScreen(
                        coordinator = coordinator,
                        automationId = automationId,
                        onDismiss = { closed = true },
                        onRequestSignIn = { signInRequests += 1 },
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** The verification fixtures with one automation changed. */
    private fun fixtures(id: String, change: (AutomationItem) -> AutomationItem): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.showAutomations(
            coordinator.workspaceStore.state.value.automations.map { if (it.id == id) change(it) else it },
        )
        return coordinator
    }

    private fun openProjectMenu() {
        composeRule.onNodeWithTag("picker-automation-project").performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    // region Project

    @Test
    fun `an automation with a project is not offered None`() {
        edit(AntigravityCoreCoordinator.createEsddVerificationCoordinator(), NIGHTLY)
        openProjectMenu()
        composeRule.onNodeWithTag("project-option-none").assertDoesNotExist()
        composeRule.onNodeWithTag("project-option-all").assertIsDisplayed()
    }

    @Test
    fun `an automation without a project keeps None`() {
        edit(fixtures(NIGHTLY) { it.copy(projectSlug = AutomationProjectSlug.NONE, projectId = null) }, NIGHTLY)
        openProjectMenu()
        composeRule.onNodeWithTag("project-option-none").assertContentDescriptionEquals("Selected")
    }

    @Test
    fun `a cloud automation is offered All projects only when it has it`() {
        edit(fixtures(NIGHTLY) { it.copy(originInstanceUuid = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID) }, NIGHTLY)
        openProjectMenu()
        composeRule.onNodeWithTag("project-option-none").assertDoesNotExist()
        composeRule.onNodeWithTag("project-option-all").assertDoesNotExist()
    }

    @Test
    fun `the project it had stays in the menu after another was picked`() {
        edit(fixtures(NIGHTLY) { it.copy(projectSlug = "old-repo") }, NIGHTLY)
        openProjectMenu()
        composeRule.onNodeWithTag("project-option-all").performClick()
        openProjectMenu()
        composeRule.onNodeWithTag("project-option-all").assertContentDescriptionEquals("Selected")
        composeRule.onNodeWithText("old-repo").performClick()
        composeRule.onNodeWithText("old-repo").assertIsDisplayed()
    }

    @Test
    fun `only projects of the computer it runs on are offered`() {
        val relay = AutomationLiveHost()
        try {
            val projects = listOf(
                project(name = "web-console", localId = "other-id", computer = "inst-other", computerName = "demo-mini"),
                project(name = "web-console", localId = "own-id", computer = HOST_UUID, computerName = "demo-mac-studio"),
                project(name = "elsewhere", localId = "x", computer = "inst-other", computerName = "demo-mini"),
            )
            val own = relay.coordinator.projectsIn(AgentsHostFilterScope.LocalHost(HOST_UUID, "demo-mac-studio"), projects)
            assertEquals(listOf("own-id"), own.map { it.localProjectId })
        } finally {
            relay.close()
        }
    }

    private fun project(name: String, localId: String, computer: String, computerName: String) = ProjectWorkspace(
        id = "$computer:$name",
        name = name,
        pathDisplay = "",
        workspaceUri = "",
        localProjectId = localId,
        originInstanceUuid = computer,
        hostName = computerName,
    )

    @Test
    fun `a new automation is offered both`() {
        composeRule.setContent {
            AntigravityTheme {
                AutomationNewScreen(
                    coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                    onDismiss = {},
                    onCreated = {},
                )
            }
        }
        openProjectMenu()
        composeRule.onNodeWithTag("project-option-none").assertIsDisplayed()
        composeRule.onNodeWithTag("project-option-all").assertIsDisplayed()
    }

    // endregion

    // region Model

    @Test
    fun `a model the phone does not know is kept on save`() {
        val relay = AutomationLiveHost()
        try {
            relay.coordinator.showAutomations(listOf(nightly().copy(modelArg = "house-model-7", modelLabel = "house-model-7")))
            edit(relay.coordinator, NIGHTLY)
            composeRule.onNodeWithTag("picker-automation-model").performScrollTo()
            composeRule.onNodeWithText("house-model-7").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-save-automation").performClick()
            composeRule.waitUntil(WAIT_MS) { closed }
            assertEquals("house-model-7", relay.coordinator.automation(NIGHTLY).modelArg)
        } finally {
            relay.close()
        }
    }

    @Test
    fun `a cloud automation has no model to pick`() {
        edit(fixtures(NIGHTLY) { it.copy(originInstanceUuid = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID) }, NIGHTLY)
        composeRule.onNodeWithTag("picker-automation-model").assertDoesNotExist()
        composeRule.onNodeWithTag("picker-automation-project").performScrollTo().assertIsDisplayed()
    }

    // endregion

    // region Large text

    @Test
    fun `with text twice as large the schedule is not cut`() {
        RuntimeEnvironment.setFontScale(2f)
        edit(fixtures(NIGHTLY) { it.copy(cronExpression = "CRON_TZ=UTC 0 9 * * 1") }, NIGHTLY)
        composeRule.onNodeWithTag("picker-automation-repeat").performScrollTo()
        listOf("Every week", "9:00 AM").forEach { words ->
            val drawn = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(words, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(drawn) }
            assertFalse("$words is cut", drawn.single().isLineEllipsized(0))
        }
    }

    // endregion

    // region Leaving the form

    @Test
    fun `a half written automation is still there after signing in`() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            AntigravityTheme {
                AutomationNewScreen(
                    coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                    onDismiss = {},
                    onCreated = {},
                )
            }
        }
        composeRule.onNodeWithTag("input-new-automation-prompt").performTextInput("Check the build")
        composeRule.onNodeWithTag("picker-automation-repeat").performClick()
        composeRule.onNodeWithText("Every week").performClick()
        composeRule.onNodeWithTag("weekday-automation-3").performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Check the build").assertExists()
        composeRule.onNodeWithTag("weekday-automation-3").assertIsSelected()
    }

    @Test
    fun `closing the form does not stop a save halfway`() {
        val relay = AutomationLiveHost()
        val isOpen = mutableStateOf(true)
        try {
            relay.coordinator.showAutomations(listOf(nightly().copy(section = AutomationSectionKind.PAUSED)))
            composeRule.setContent {
                val rootScope = rememberCoroutineScope()
                AntigravityTheme {
                    if (isOpen.value) {
                        AutomationEditScreen(
                            coordinator = relay.coordinator,
                            automationId = NIGHTLY,
                            onDismiss = { closed = true },
                            saveScope = rootScope,
                        )
                    }
                }
            }
            val gate = CompletableDeferred<Unit>()
            relay.gate = gate
            composeRule.onNodeWithTag("input-edit-automation-prompt").performTextInput("More words. ")
            composeRule.onNodeWithTag("btn-save-automation").performClick()
            composeRule.waitUntil(WAIT_MS) { relay.calls.contains("ManageSidecar") }
            isOpen.value = false
            composeRule.waitForIdle()
            gate.complete(Unit)

            composeRule.waitUntil(WAIT_MS) { relay.coordinator.automation(NIGHTLY).prompt.contains("More words.") }
            // The change itself, and keeping it paused.
            assertEquals(2, relay.calls.count { it == "ManageSidecar" })
            assertFalse("A form that is gone must not navigate", closed)
        } finally {
            relay.close()
        }
    }

    @Test
    fun `a pause made elsewhere while the form was open is kept`() {
        val coordinator = fixtures(NIGHTLY) { it }
        edit(coordinator, NIGHTLY)
        val paused = coordinator.workspaceStore.state.value.automations
            .map { if (it.id == NIGHTLY) it.copy(section = AutomationSectionKind.PAUSED) else it }
        coordinator.showAutomations(paused)
        composeRule.onNodeWithTag("btn-save-automation").performClick()
        composeRule.waitForIdle()
        assertTrue(closed)
        assertEquals(AutomationSectionKind.PAUSED, coordinator.automation(NIGHTLY).section)
    }

    // endregion

    // region Deleting

    @Test
    fun `the question before deleting stands over the form, and Delete deletes`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        edit(coordinator, NIGHTLY)
        composeRule.onNodeWithTag("btn-delete-automation").performScrollTo().performClick()
        composeRule.waitForIdle()

        val dialog = composeRule.onNodeWithTag("dialog-delete-automation").assertIsDisplayed().fetchSemanticsNode()
        // The form is a window of its own: under it the question would still count as displayed.
        val front = composeRule.runOnIdle { WindowInspector.getGlobalWindowViews().last() }
        assertSame("the form covers the question", front, (dialog.root as ViewRootForTest).view.rootView)

        composeRule.onNodeWithTag("btn-confirm-delete-automation").performClick()
        composeRule.waitUntil(WAIT_MS) { closed }
        assertTrue(coordinator.workspaceStore.state.value.automations.none { it.id == NIGHTLY })
    }

    // endregion

    // region Started by events

    @Test
    fun `an automation started by events can be deleted but not saved`() {
        assertStartedByEvents(AntigravityCoreCoordinator.createEsddVerificationCoordinator(), "auto-pr-triage")
    }

    @Test
    fun `a paused one that listens for events cannot be saved either`() {
        val paused = fixtures(NIGHTLY) { it.copy(section = AutomationSectionKind.PAUSED, isScheduleBuiltin = false) }
        assertStartedByEvents(paused, NIGHTLY)
    }

    private fun assertStartedByEvents(coordinator: AntigravityCoreCoordinator, id: String) {
        val before = coordinator.automation(id)
        edit(coordinator, id)
        composeRule.onNodeWithTag("btn-save-automation").assertIsNotEnabled().performClick()
        listOf("input-edit-automation-prompt", "input-edit-automation-name").forEach { field ->
            composeRule.onNodeWithTag(field).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        }
        composeRule.onNodeWithTag("picker-automation-repeat").assertDoesNotExist()
        composeRule.onNodeWithTag("picker-automation-model").assertDoesNotExist()
        composeRule.onNodeWithTag("picker-automation-project").performScrollTo().performClick()
        composeRule.onNodeWithTag("project-option-all").assertDoesNotExist()
        composeRule.onNodeWithText("Started by events, not by a schedule. Change it on the computer it runs on.")
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn-delete-automation").performScrollTo().assertIsEnabled()
        assertEquals(before, coordinator.automation(id))
        assertFalse(closed)
    }

    // endregion

    // region Failed saves

    @Test
    fun `an expired sign-in over the relay offers Sign in and keeps the form`() {
        val relay = AutomationLiveHost()
        try {
            relay.failsWith = HttpStatusCode.Unauthorized
            saveOn(relay)
            composeRule.onNodeWithText("Your Google sign-in has expired. Sign in again to save.").assertIsDisplayed()
            composeRule.onNode(hasText("Sign in") and hasAnyAncestor(hasTestTag("banner-automation-save-error")))
                .performClick()
            assertEquals(1, signInRequests)
            assertNotSaved(relay)
        } finally {
            relay.close()
        }
    }

    @Test
    fun `another failure over the relay has no Sign in`() {
        val relay = AutomationLiveHost()
        try {
            relay.failsWith = HttpStatusCode.InternalServerError
            saveOn(relay)
            composeRule.onNodeWithText("Couldn’t save the automation · ", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("Sign in").assertDoesNotExist()
            assertNotSaved(relay)
            assertEquals(listOf("failed"), haptics.felt)
        } finally {
            relay.close()
        }
    }

    @Test
    fun `without a connection the form says so instead of closing`() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.showAutomations(listOf(nightly()))
            coordinator.isVerificationMode = false
            edit(coordinator, NIGHTLY)
            composeRule.onNodeWithTag("btn-save-automation").performClick()
            composeRule.onNodeWithText("Not connected to your computer. Reconnect, then retry.").assertIsDisplayed()
            assertEquals("it was no try", emptyList<String>(), haptics.felt)
            assertFalse(closed)
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun `a save the computer took closes the form and shows in the list`() {
        val relay = AutomationLiveHost()
        try {
            edit(relay.coordinator, NIGHTLY)
            composeRule.onNodeWithTag("input-edit-automation-prompt").performTextInput("More words. ")
            composeRule.onNodeWithTag("btn-save-automation").performClick()
            composeRule.waitUntil(WAIT_MS) { closed }
            assertTrue(relay.coordinator.automation(NIGHTLY).prompt.contains("More words."))
            assertTrue("ManageSidecar" in relay.calls)
        } finally {
            relay.close()
        }
    }

    private fun saveOn(host: AutomationLiveHost) {
        edit(host.coordinator, NIGHTLY)
        composeRule.onNodeWithTag("input-edit-automation-prompt").performTextInput("More words. ")
        composeRule.onNodeWithTag("btn-save-automation").performClick()
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasTestTag("banner-automation-save-error")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertNotSaved(host: AutomationLiveHost) {
        assertFalse(closed)
        assertEquals(nightly().prompt, host.coordinator.automation(NIGHTLY).prompt)
        composeRule.onNodeWithTag("btn-save-automation").assertIsEnabled()
    }

    // endregion

    private companion object {
        const val HOST_UUID = AutomationLiveHost.HOST_UUID
        const val WAIT_MS = 15_000L
    }
}
