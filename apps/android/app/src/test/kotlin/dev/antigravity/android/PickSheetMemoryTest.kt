package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.PickSheetShowcase
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.home.BranchPages
import dev.antigravity.android.ui.projects.NewProjectForm
import dev.antigravity.android.ui.projects.RemoteFolderBrowser
import dev.antigravity.android.ui.projects.rememberNewProjectForm
import dev.antigravity.android.ui.setUpPickSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.UeSpec
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

/** What Search, Branch, Project and Model keep when the phone is turned, and what they forget. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PickSheetMemoryTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val restoration = StateRestorationTester(composeRule)

    private fun show(content: @Composable () -> Unit) {
        restoration.setContent { AntigravityTheme(darkTheme = true, content = content) }
        composeRule.waitForIdle()
    }

    private fun turnThePhone() {
        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
    }

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun showModels(chosen: String? = null): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        AndroidShowcaseScene.PICK_MODEL.setUpPickSheet(coordinator)
        if (chosen != null) coordinator.settingsStore.selectModelForConversation(cascadeId = null, modelId = chosen)
        show { PickSheetShowcase(AndroidShowcaseScene.PICK_MODEL, coordinator) }
        composeRule.pullSheetToFull()
        return coordinator
    }

    @Test
    fun `Search opens empty again, and turning the phone keeps what was typed`() {
        var isOpen by mutableStateOf(true)
        show { if (isOpen) SampleSearchSheet(onDismiss = {}) }
        composeRule.onNodeWithTag("search-input").performTextInput("payroll")
        turnThePhone()
        composeRule.onNodeWithText("No matches for “payroll”").assertIsDisplayed()

        composeRule.runOnIdle { isOpen = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { isOpen = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("payroll").assertDoesNotExist()
        composeRule.onNodeWithText("Recent").assertIsDisplayed()
    }

    @Test
    fun `Fewer models closes the group although the chosen model is in it`() {
        showModels(chosen = "quill-3-flash")
        composeRule.scrollSheetTo("model-row-quill-3-pro").assertIsDisplayed()
        composeRule.scrollSheetTo("btn-more-models").assertTextContains("Fewer models").performClick()
        composeRule.waitForIdle()
        composeRule.scrollSheetTo("btn-more-models").assertTextContains("More models")
        assertEquals(0, count("model-row-quill-3-pro"))

        composeRule.onNodeWithTag("btn-more-models").performClick()
        composeRule.waitForIdle()
        composeRule.scrollSheetTo("model-row-quill-3-pro").assertIsDisplayed()
    }

    @Test
    fun `turning the phone keeps the page of the Model sheet and its open group`() {
        showModels()
        composeRule.scrollSheetTo("btn-more-models").performClick()
        composeRule.waitForIdle()
        composeRule.scrollSheetTo("btn-view-usage").performClick()
        composeRule.waitForIdle()

        turnThePhone()
        composeRule.onNodeWithTag("model-usage-page").assertIsDisplayed()

        composeRule.onNodeWithTag("btn-usage-back").performClick()
        composeRule.waitForIdle()
        composeRule.pullSheetToFull()
        composeRule.scrollSheetTo("btn-more-models").assertTextContains("Fewer models")
    }

    @Test
    fun `turning the phone keeps the pages of a long branch list`() {
        lateinit var pages: BranchPages
        show { pages = rememberSaveable(saver = BranchPages.Saver) { BranchPages() } }
        composeRule.runOnIdle { pages.reached(lastVisible = 45, total = 214) }
        assertEquals(100, pages.shown)
        turnThePhone()
        assertEquals(100, pages.shown)
    }

    @Test
    fun `turning the phone keeps everything of a new project`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val repo = GitHubRepoItem("repo-ledger-svc", "acme/ledger-svc", "Private · Go", "trunk")
        lateinit var form: NewProjectForm
        show { form = rememberNewProjectForm(coordinator) }
        composeRule.runOnIdle {
            form.name = ""
            form.runOn(ProjectRuntimeTarget.CLOUD)
            form.toggle(ProjectSourceKind.DRIVE_FOLDER)
            form.repoQuery = "ledger"
            form.toggle(repo)
            form.driveLink = "https://drive.example.com/folders/1"
            form.folder = "/Users/alex/code/ledger-svc"
            form.browseFolders()
        }
        val before = form
        turnThePhone()
        assertTrue("the form is the old one", form !== before)
        assertEquals(before.place, form.place)
        assertEquals(before.host, form.host)
        assertEquals(ProjectSourceKind.DRIVE_FOLDER, form.source)
        assertEquals("ledger", form.repoQuery)
        assertEquals(repo, form.repo)
        assertEquals("https://drive.example.com/folders/1", form.driveLink)
        assertEquals("/Users/alex/code/ledger-svc", form.folder)
        assertEquals("ledger-svc", form.name)

        composeRule.runOnIdle { form.runOn(ProjectRuntimeTarget.MAC_BOOK_PRO) }
        assertTrue("the folders were open", form.isPickingFolder)
        composeRule.runOnIdle { form.take("/Users/alex/code/web-console") }
        assertEquals("a name that was filled in may still be replaced", "web-console", form.name)
        assertFalse(form.isPickingFolder)
    }

    private fun AutomationLiveHost.folders() = RemoteFolderBrowser(
        coordinator = coordinator,
        hostId = AutomationLiveHost.HOST_UUID,
        hostName = "MacBook Pro",
        language = AppLanguage.ENGLISH,
        haptics = HapticsSpy(),
    )

    private suspend fun waitUntil(isTrue: () -> Boolean) = withTimeout(10_000) { while (!isTrue()) delay(5) }

    private suspend fun CoroutineScope.joinAll() =
        withTimeout(10_000) { coroutineContext[Job]?.children?.forEach { it.join() } }

    @Test
    fun `a slow folder never replaces the one that was opened after it`() = runBlocking {
        val host = AutomationLiveHost(name = "MacBook Pro")
        val slow = CompletableDeferred<Unit>()
        val loads = CoroutineScope(Dispatchers.Default)
        try {
            host.answers["ReadDir"] =
                """{"entries":[{"uri":"file:///Users/alex/code/ledger-svc","fileType":"FILE_TYPE_DIRECTORY"}]}"""
            val browser = host.folders()
            host.gate = slow
            loads.launch { browser.load("/Users/alex/archive") }
            waitUntil { "ReadDir" in host.calls }

            host.gate = null
            loads.launch { browser.load("/Users/alex/code") }
            waitUntil { !browser.isLoading }
            delay(UeSpec.Wait.SHOW * 2)
            assertFalse("grey rows for a folder nobody waits for", browser.isSlow)

            // From here on the slow one would say that it failed.
            host.failingMethods["ReadDir"] = HttpStatusCode.GatewayTimeout
            slow.complete(Unit)
            loads.joinAll()

            assertEquals("/Users/alex/code", browser.path)
            assertNull(browser.failure)
            assertEquals(listOf("ledger-svc"), browser.folders.map { it.name })
        } finally {
            slow.complete(Unit)
            loads.cancel()
            host.close()
        }
    }

    @Test
    fun `the home folder never replaces a path that was typed while it was looked up`() = runBlocking {
        val host = AutomationLiveHost(name = "MacBook Pro")
        val slow = CompletableDeferred<Unit>()
        val loads = CoroutineScope(Dispatchers.Default)
        try {
            val browser = host.folders()
            host.gate = slow
            loads.launch { browser.start("") }
            waitUntil { "GetLocalUserInfo" in host.calls }

            host.gate = null
            loads.launch { browser.load("/Users/alex/code") }
            waitUntil { browser.path == "/Users/alex/code" }
            slow.complete(Unit)
            loads.joinAll()

            assertEquals("/Users/alex/code", browser.path)
            assertEquals(1, host.calls.count { it == "ReadDir" })
        } finally {
            slow.complete(Unit)
            loads.cancel()
            host.close()
        }
    }
}
