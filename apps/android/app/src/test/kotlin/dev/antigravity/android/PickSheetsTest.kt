package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.PickSheetSamples
import dev.antigravity.android.ui.PickSheetShowcase
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.BranchPages
import dev.antigravity.android.ui.home.BranchPickerSheet
import dev.antigravity.android.ui.home.GlobalSearchSheet
import dev.antigravity.android.ui.home.HomeBranchPickerSheet
import dev.antigravity.android.ui.home.HomeProjectPickerSheet
import dev.antigravity.android.ui.home.ProjectChoice
import dev.antigravity.android.ui.setUpPickSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.BranchSheet
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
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

/** Search, Branch, Project and Model (`v2-ds-sheets`, `v2-ds-branch`): what is theirs. [PocketIonSheetFrameTest] has the rest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PickSheetsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = true, content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun showScene(scene: AndroidShowcaseScene, fontScale: Float = 1f): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        scene.setUpPickSheet(coordinator)
        show(fontScale) { PickSheetShowcase(scene, coordinator) }
        return coordinator
    }

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun waitFor(tag: String) = composeRule.waitUntil("no $tag", 20_000) { count(tag) > 0 }

    /** Longer than grey rows are held, and the fade after them. */
    private fun waitForContent() {
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private fun SemanticsNode.withTexts(): List<SemanticsNode> =
        (if (SemanticsActions.GetTextLayoutResult in config) listOf(this) else emptyList()) + children.flatMap { it.withTexts() }

    private fun SemanticsNode.layout(): TextLayoutResult = buildList {
        composeRule.runOnUiThread { config[SemanticsActions.GetTextLayoutResult].action?.invoke(this) }
    }.single()

    private fun textsIn(tag: String): List<SemanticsNode> =
        composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.withTexts() }

    // region One frame

    private class Edges(val sheetTop: Float, val fieldTop: Float, val fieldLeft: Float, val boxLeft: Float, val textLeft: Float)

    @Test
    fun `Search, Branch and Project stand in the same place one after another`() {
        var scene by mutableStateOf<AndroidShowcaseScene?>(null)
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        AndroidShowcaseScene.PICK_HOME.setUpPickSheet(coordinator)
        show {
            key(scene) {
                when (val open = scene) {
                    null -> Unit
                    AndroidShowcaseScene.GLOBAL_SEARCH -> SampleSearchSheet(onDismiss = {})
                    else -> PickSheetShowcase(open, coordinator)
                }
            }
        }
        val edges = listOf(
            AndroidShowcaseScene.GLOBAL_SEARCH to "search-input",
            AndroidShowcaseScene.PICK_BRANCH to "branch-picker-search-input",
            AndroidShowcaseScene.PICK_PROJECT to "project-search-input",
        ).map { (next, field) ->
            composeRule.runOnIdle { scene = null }
            composeRule.waitForIdle()
            composeRule.runOnIdle { scene = next }
            composeRule.waitForIdle()
            val box = composeRule.onAllNodesWithTag("sheet-section-box", useUnmergedTree = true).fetchSemanticsNodes().first()
            Edges(
                sheetTop = bounds("sheet-handle").top.value,
                fieldTop = bounds(field).top.value,
                fieldLeft = bounds(field).left.value,
                boxLeft = box.positionInRoot.x / composeRule.density.density,
                textLeft = box.withTexts().minOf { it.positionInRoot.x } / composeRule.density.density,
            )
        }
        val search = edges.first()
        listOf("Branch", "Project").zip(edges.drop(1)).forEach { (name, sheet) ->
            assertEquals("$name: top edge", search.sheetTop, sheet.sheetTop, 0.6f)
            assertEquals("$name: top of the field", search.fieldTop, sheet.fieldTop, 0.6f)
            assertEquals("$name: start of the field", search.fieldLeft, sheet.fieldLeft, 0.6f)
            assertEquals("$name: start of the box", search.boxLeft, sheet.boxLeft, 0.6f)
            assertEquals("$name: start of the text", search.textLeft, sheet.textLeft, 0.6f)
        }
    }

    @Test
    fun `every scene opens its sheet over Home`() {
        var scene by mutableStateOf(AndroidShowcaseScene.PICK_HOME)
        composeRule.setContent {
            key(scene) {
                AntigravityAppRoot(
                    coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
                    initialShowcaseScene = scene,
                )
            }
        }
        mapOf(
            AndroidShowcaseScene.PICK_HOME to "home-project-picker",
            AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES to "global-search-sheet",
            AndroidShowcaseScene.PICK_SEARCH_NOTHING to "global-search-sheet",
            AndroidShowcaseScene.PICK_BRANCH to "home-branch-option-main",
            AndroidShowcaseScene.PICK_BRANCH_LOADING to "branch-picker-skeleton",
            AndroidShowcaseScene.PICK_BRANCH_FAILED to "branch-picker-error-row",
            AndroidShowcaseScene.PICK_BRANCH_OFFLINE to "home-branch-option-main",
            AndroidShowcaseScene.PICK_PROJECT to "home-project-sheet",
            AndroidShowcaseScene.PICK_MODEL to "model-picker-sheet",
            AndroidShowcaseScene.PICK_MODEL_LOCKED to "third-party-subscription-sheet",
        ).forEach { (next, tag) ->
            composeRule.runOnIdle { scene = next }
            waitForContent()
            assertEquals("$next shows $tag", 1, count(tag))
        }
    }

    @Test
    fun `nothing in a row is cut at 200 percent`() {
        var scene by mutableStateOf(AndroidShowcaseScene.GLOBAL_SEARCH)
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        AndroidShowcaseScene.PICK_HOME.setUpPickSheet(coordinator)
        show(fontScale = 2f) {
            key(scene) {
                if (scene == AndroidShowcaseScene.GLOBAL_SEARCH) SampleSearchSheet(onDismiss = {}) else PickSheetShowcase(scene, coordinator)
            }
        }
        val cut = listOf(
            AndroidShowcaseScene.GLOBAL_SEARCH,
            AndroidShowcaseScene.PICK_BRANCH,
            AndroidShowcaseScene.PICK_PROJECT,
            AndroidShowcaseScene.PICK_MODEL,
        ).flatMap { next ->
            composeRule.runOnIdle { scene = next }
            composeRule.waitForIdle()
            val texts = textsIn("sheet-section-box")
            assertTrue("$next has no text", texts.isNotEmpty())
            texts.filter { it.layout().isCut() }.map { "$next: ${it.config.getOrNull(SemanticsProperties.Text)}" }
        }
        assertEquals(emptyList<String>(), cut)
    }

    @Test
    fun `at 200 percent every effort has a line of its own`() {
        showScene(AndroidShowcaseScene.PICK_MODEL, fontScale = 2f)
        composeRule.pullSheetToFull()
        composeRule.scrollSheetTo("effort-chip-high")
        val low = bounds("effort-chip-low")
        val medium = bounds("effort-chip-medium")
        assertEquals(low.left.value, medium.left.value, 0.6f)
        assertTrue("Medium is at ${medium.top}, Low ends at ${low.bottom}", medium.top >= low.bottom)
        assertTrue("Low is ${low.bottom - low.top} high", low.bottom - low.top >= 47.5.dp)
    }

    @Test
    fun `at 200 percent the time stands under the name`() {
        showScene(AndroidShowcaseScene.PICK_BRANCH, fontScale = 2f)
        val row = hasAnyAncestor(hasTestTag("home-branch-option-feat/tenant-quota-limits"))
        val name = composeRule.onNode(row and hasText("feat/tenant-quota-limits"), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val time = composeRule.onNode(row and hasText("12m"), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("the time is at ${time.top}, the name ends at ${name.bottom}", time.top >= name.bottom - 1.dp)
    }

    // endregion

    // region No sheet over a sheet

    @Test
    fun `New project and its folders are pages of the Project sheet`() {
        showScene(AndroidShowcaseScene.PICK_PROJECT)
        assertEquals(2, composeRule.windowCount())

        composeRule.onNodeWithTag("btn-new-project").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsDisplayed()
        assertEquals("the form is another window", 2, composeRule.windowCount())

        composeRule.onNodeWithTag("btn-browse-folder").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote-folder-picker-dialog").assertIsDisplayed()
        assertEquals("the folders are another window", 2, composeRule.windowCount())

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(0, count("remote-folder-picker-dialog"))
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-new-project").assertIsDisplayed()
        assertEquals(2, composeRule.windowCount())
    }

    @Test
    fun `a locked model and Usage are pages of the Model sheet`() {
        showScene(AndroidShowcaseScene.PICK_MODEL)
        val row = "model-row-disabled-${PickSheetSamples.LOCKED_MODEL}"
        composeRule.pullSheetToFull()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag(row))
        composeRule.onNodeWithTag(row).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("third-party-subscription-sheet").assertIsDisplayed()
        assertEquals("the explanation is another window", 2, composeRule.windowCount())

        composeRule.onNodeWithTag("btn-sheet-back").performClick()
        composeRule.waitForIdle()
        assertEquals(0, count("third-party-subscription-sheet"))

        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("btn-view-usage"))
        composeRule.onNodeWithTag("btn-view-usage").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-usage-page").assertIsDisplayed()
        assertEquals("Usage is another window", 2, composeRule.windowCount())

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(0, count("model-usage-page"))
        assertEquals(1, count("model-picker-sheet"))
    }

    @Test
    fun `a model applies at once and the sheet stays`() {
        val coordinator = showScene(AndroidShowcaseScene.PICK_MODEL)
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        composeRule.pullSheetToFull()
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("model-row-quill-4-flash"))
        composeRule.onNodeWithTag("model-row-quill-4-flash").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.settingsStore.state.value.selectedModel?.containsModelId("quill-4-flash") == true)
        assertEquals(1, count("model-picker-sheet"))
    }

    // endregion

    // region Search

    private fun conversation(number: Int) = CascadeSummary(
        cascadeId = "cas-$number",
        title = "Conversation $number",
        projectSlug = "ledger-svc",
        workspaceUri = PickSheetSamples.project.workspaceUri,
        status = CortexStepStatus.DONE,
        stepCount = 1,
        updatedAtEpochMs = number * 1_000L,
    )

    @Test
    fun `Search keeps its rows while someone types and never shows grey ones`() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        coordinator.isVerificationMode = false
        val conversations = (1..5).map(::conversation)
        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                AntigravityTheme(darkTheme = true) {
                    GlobalSearchSheet(
                        coordinator = coordinator,
                        summaries = conversations,
                        projects = PickSheetSamples.projects,
                        onSelectConversation = {},
                        onSelectProject = {},
                        onDismiss = {},
                    )
                }
            }
            repeat(40) {
                composeRule.mainClock.advanceTimeByFrame()
                assertEquals("grey rows in frame $it", 0, count("sheet-skeleton"))
            }
            assertEquals(1, count("search-result-cas-1"))

            composeRule.onNodeWithTag("search-input").performTextInput("Conversation 2")
            composeRule.mainClock.advanceTimeBy(60)
            assertEquals("the last rows are gone before the next ones are there", 1, count("search-result-cas-1"))
            assertEquals(0, count("sheet-skeleton"))

            composeRule.mainClock.autoAdvance = true
            composeRule.waitUntil("the rows still fit the last query", 10_000) { count("search-result-cas-1") == 0 }
            assertEquals(1, count("search-result-cas-2"))
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun `nothing found says what Search looks at, and Clear search brings the rows back`() {
        showScene(AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES)
        composeRule.onNodeWithText("No matches for “payroll”").assertIsDisplayed()
        composeRule.onNodeWithText("Search looks at titles and project names.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-clear-search").performClick()
        waitForContent()
        composeRule.onNodeWithText("Recent").assertIsDisplayed()
        assertEquals(0, count("btn-clear-search"))
    }

    @Test
    fun `without conversations there is nothing to clear`() {
        showScene(AndroidShowcaseScene.PICK_SEARCH_NOTHING)
        composeRule.onNodeWithText("No conversations yet").assertIsDisplayed()
        assertEquals(0, count("btn-clear-search"))
    }

    @Test
    fun `a conversation without a project says No project, like everywhere else`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        show {
            GlobalSearchSheet(
                coordinator = coordinator,
                summaries = listOf(conversation(1).copy(projectSlug = "Recents", workspaceUri = "")),
                projects = PickSheetSamples.projects,
                onSelectConversation = {},
                onSelectProject = {},
                onDismiss = {},
            )
        }
        composeRule.onNodeWithTag("search-result-cas-1").assertTextContains("No project", substring = true)
        composeRule.onNodeWithText("Recents", substring = true).assertDoesNotExist()
    }

    // endregion

    // region Project

    @Test
    fun `Project shows its rows in the first frames, with a path only for two of one name`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        AndroidShowcaseScene.PICK_PROJECT.setUpPickSheet(coordinator)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AntigravityTheme(darkTheme = true) { PickSheetShowcase(AndroidShowcaseScene.PICK_PROJECT, coordinator) } }
        repeat(40) {
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("grey rows in frame $it", 0, count("sheet-skeleton"))
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-project-option-ledger-svc").assertIsSelected()
        composeRule.onNodeWithTag("home-project-option-no-project").assert(isSelected().not())
        composeRule.onNodeWithTag("home-project-option-payments-gateway").assertTextContains("~/code/payments-gateway")
        composeRule.onNodeWithTag("home-project-option-archive-payments-gateway").assertTextContains("~/archive/payments-gateway")
        composeRule.onNodeWithText("~/code/ledger-svc").assertDoesNotExist()
    }

    @Test
    fun `without projects nobody counts them, and the first ones still come in`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        var projects by mutableStateOf(emptyList<ProjectWorkspace>())
        show {
            HomeProjectPickerSheet(
                coordinator = coordinator,
                projects = projects,
                choice = ProjectChoice.Unknown,
                noRepositories = null,
                onSelectNoProject = {},
                onSelectProject = {},
                onDismiss = {},
            )
        }
        waitForContent()
        composeRule.onNodeWithText("Search projects", useUnmergedTree = true).assertExists()

        composeRule.runOnIdle { projects = PickSheetSamples.projects.take(2) }
        waitForContent()
        composeRule.onNodeWithTag("home-project-option-web-console").assertIsDisplayed()
        composeRule.onNodeWithText("Search 2 projects", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a search in Project hides No project`() {
        showScene(AndroidShowcaseScene.PICK_PROJECT)
        composeRule.onNodeWithTag("project-search-input").performTextInput("docs")
        waitForContent()
        assertEquals(0, count("home-project-option-no-project"))
        composeRule.onNodeWithTag("home-project-option-docs-site").assertIsDisplayed()
        composeRule.onNodeWithTag("project-search-input").performTextInput(" nothing like it")
        waitForContent()
        composeRule.onNodeWithTag("btn-clear-search").performClick()
        waitForContent()
        composeRule.onNodeWithTag("home-project-option-no-project").assertIsDisplayed()
    }

    // endregion

    // region Branch

    private val liveProject = PickSheetSamples.project.copy(originInstanceUuid = AutomationLiveHost.HOST_UUID)

    private fun AutomationLiveHost.seed(branches: RepoBranchesSnapshot?) {
        coordinator.workspaceStore.seedFixture(
            projects = listOf(liveProject),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = liveProject.id,
        )
        if (branches != null) coordinator.workspaceStore.seedRepoBranchesForFixture(branches, AutomationLiveHost.HOST_UUID)
    }

    private fun AutomationLiveHost.answerWithBranches() {
        answers["GetRepoInfos"] = """{"repos":[{"repoUri":"${liveProject.workspaceUri}","branches":[""" +
            """{"name":"main","isCurrentBranch":true},{"name":"feat/webhook-signatures"}]}]}"""
    }

    private fun showLiveBranches(host: AutomationLiveHost) = show { LiveBranches(host) }

    @Composable
    private fun LiveBranches(host: AutomationLiveHost) = HomeBranchPickerSheet(
        coordinator = host.coordinator,
        project = liveProject,
        initialSelectedBranch = "main",
        initialCreateNewWorktree = false,
        onSelect = { _, _ -> },
        onDismiss = {},
    )

    @Test
    fun `Branch shows grey rows under the real title until the computer has answered`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        val answer = CompletableDeferred<Unit>()
        try {
            host.seed(branches = null)
            host.answerWithBranches()
            host.gate = answer
            showLiveBranches(host)
            assertEquals(1, count("branch-picker-skeleton"))
            composeRule.onNodeWithContentDescription("ledger-svc, Loading branches").assertIsDisplayed()
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").assertIsDisplayed()

            answer.complete(Unit)
            waitFor("home-branch-option-feat/webhook-signatures")
            waitForContent()
            assertEquals(0, count("branch-picker-skeleton"))
        } finally {
            answer.complete(Unit)
            host.close()
        }
    }

    @Test
    fun `stored branches show at once`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        val answer = CompletableDeferred<Unit>()
        try {
            host.seed(PickSheetSamples.branches())
            host.gate = answer
            composeRule.mainClock.autoAdvance = false
            showLiveBranches(host)
            repeat(40) {
                composeRule.mainClock.advanceTimeByFrame()
                assertEquals("grey rows in frame $it", 0, count("branch-picker-skeleton"))
            }
            assertEquals(1, count("home-branch-option-main"))
        } finally {
            composeRule.mainClock.autoAdvance = true
            answer.complete(Unit)
            host.close()
        }
    }

    @Test
    fun `pulling Branch asks the computer again, and the rows stay when it doesn't answer`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        try {
            host.seed(PickSheetSamples.branches(count = 3))
            host.failingMethods["GetRepoInfos"] = HttpStatusCode.GatewayTimeout
            showLiveBranches(host)
            waitForContent()
            val before = host.calls.count { it == "GetRepoInfos" }
            composeRule.onNodeWithTag("sheet-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.2f, endY = height * 0.2f + 400.dp.toPx(), durationMillis = 300)
            }
            composeRule.waitUntil(10_000) { host.calls.count { it == "GetRepoInfos" } > before }
            composeRule.waitUntil(10_000) { host.coordinator.workspaceStore.state.value.repoBranchFailureByKey.isNotEmpty() }
            waitForContent()
            composeRule.onNodeWithTag("home-branch-option-main").assertIsDisplayed()
            assertEquals(0, count("branch-picker-error-row"))
            // At the top, where the list was pulled, and only there.
            composeRule.onNodeWithTag("branch-picker-refresh-failed").assertIsDisplayed()
            composeRule.onNodeWithText("Couldn’t refresh · MacBook Pro", substring = true).assertIsDisplayed()
            assertEquals(0, count("branch-picker-last-row"))

            host.failingMethods.remove("GetRepoInfos")
            host.answerWithBranches()
            composeRule.onNodeWithTag("branch-picker-refresh-retry").performClick()
            composeRule.waitUntil("the line stays", 20_000) { count("branch-picker-refresh-failed") == 0 }
            composeRule.onNodeWithTag("home-branch-option-feat/webhook-signatures").assertIsDisplayed()
        } finally {
            host.close()
        }
    }

    @Test
    fun `branches behind an expired Google sign-in lead to it and blame no computer`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        var signIns = 0
        try {
            host.seed(branches = null)
            host.failingMethods["GetRepoInfos"] = HttpStatusCode.Unauthorized
            show { CompositionLocalProvider(LocalGoogleSignIn provides { signIns += 1 }) { LiveBranches(host) } }
            waitFor("branch-picker-error-row")
            waitForContent()
            composeRule.onNodeWithText("Couldn’t load branches").assertIsDisplayed()
            composeRule.onNodeWithText("Your Google sign-in has expired", substring = true).assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithText("MacBook Pro", substring = true).fetchSemanticsNodes().size)
            composeRule.onNodeWithText("Sign in to Google").assertIsDisplayed()
            composeRule.onNodeWithTag("branch-picker-retry-button").performClick()
            assertEquals(1, signIns)
        } finally {
            host.close()
        }
    }

    @Test
    fun `Retry without a network finds the computer once, also when the phone gets one in the middle of it`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        val answer = CompletableDeferred<Unit>()
        try {
            host.seed(branches = null)
            host.answerWithBranches()
            host.failsWith = HttpStatusCode.GatewayTimeout
            host.coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            showLiveBranches(host)
            waitFor("branch-picker-error-row")
            waitForContent()

            host.failsWith = null
            host.gate = answer
            host.calls.clear()
            composeRule.onNodeWithTag("branch-picker-retry-button").performClick()
            // The tap only changes state, and the sheet looks for the computer when it is composed again. A phone composes
            // by itself after a tap. In a test it takes this, because `waitUntil` alone never tells Compose that state changed.
            composeRule.waitForIdle()
            composeRule.waitUntil("nobody looks for the computer", 10_000) { host.calls.isNotEmpty() }
            host.coordinator.connectionStore.onNetworkStatusChanged(
                NetworkReachabilityStatus.Satisfied(interfaceFingerprint = "wifi", isExpensive = false, isConstrained = false),
            )
            waitForContent()
            assertEquals("asked for branches before the computer was found", 0, host.calls.count { it == "GetRepoInfos" })

            answer.complete(Unit)
            waitFor("home-branch-option-feat/webhook-signatures")
        } finally {
            answer.complete(Unit)
            host.close()
        }
    }

    @Test
    fun `New worktree that was turned on while the branches loaded can be turned off when they are there`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        val answer = CompletableDeferred<Unit>()
        fun isStoredOn() =
            host.coordinator.workspaceStore.state.value.homeBranchSelectionByProjectId[liveProject.id]?.createNewWorktree
        try {
            host.seed(branches = null)
            host.answerWithBranches()
            host.gate = answer
            showLiveBranches(host)
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
            composeRule.waitForIdle()
            assertEquals(true, isStoredOn())

            answer.complete(Unit)
            waitFor("home-branch-option-feat/webhook-signatures")
            waitForContent()
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
            composeRule.waitForIdle()
            assertEquals(false, isStoredOn())
        } finally {
            answer.complete(Unit)
            host.close()
        }
    }

    @Test
    fun `New worktree works when the branches could not be loaded`() {
        val host = AutomationLiveHost(name = "MacBook Pro")
        try {
            host.seed(branches = null)
            host.failsWith = HttpStatusCode.GatewayTimeout
            show { AgentsHomeScreen(coordinator = host.coordinator, onOpenSidebar = {}, onOpenConversation = {}) }
            composeRule.onNodeWithTag("home-branch-picker").performClick()
            waitFor("branch-picker-error-row")
            waitForContent()
            composeRule.onNodeWithTag("branch-picker-retry-button").assertIsDisplayed()

            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-branch-new-worktree-toggle").assertIsOn()
            composeRule.closeSheetWithBack("home-branch-picker-sheet")
            composeRule.onNodeWithTag("home-branch-picker").assertTextContains("main · new worktree")
        } finally {
            host.close()
        }
    }

    @Test
    fun `closing Branch without a tap on one changes nothing`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        AndroidShowcaseScene.PICK_BRANCH.setUpPickSheet(coordinator)
        var isOpen by mutableStateOf(true)
        var chosen: String? = null
        show {
            if (isOpen) {
                HomeBranchPickerSheet(
                    coordinator = coordinator,
                    project = PickSheetSamples.project,
                    initialSelectedBranch = "main",
                    initialCreateNewWorktree = false,
                    onSelect = { branch, _ -> chosen = branch },
                    onDismiss = { isOpen = false },
                )
            }
        }
        composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.closeSheetWithBack("home-branch-picker-sheet")
        assertNull(chosen)
        assertNull(coordinator.workspaceStore.state.value.homeBranchSelectionByProjectId[PickSheetSamples.project.id])
    }

    @Test
    fun `a name of 60 letters is whole in two lines`() {
        showScene(AndroidShowcaseScene.PICK_BRANCH)
        val name = composeRule.onNode(
            hasAnyAncestor(hasTestTag("home-branch-option-${PickSheetSamples.LONG_BRANCH}")) and hasText(PickSheetSamples.LONG_BRANCH),
            useUnmergedTree = true,
        ).fetchSemanticsNode().layout()
        assertEquals(60, PickSheetSamples.LONG_BRANCH.length)
        assertFalse("the name is cut", name.isCut())
        assertEquals(2, name.lineCount)
    }

    @Test
    fun `a fast scroll gets every page of 214 branches once`() {
        val pages = BranchPages()
        val steps = mutableListOf<Int>()
        val branches = PickSheetSamples.branches()
        show {
            LaunchedEffect(Unit) { snapshotFlow { pages.shown }.collect { steps += it } }
            BranchPickerSheet(
                project = PickSheetSamples.project,
                sheet = BranchSheet.of(
                    project = PickSheetSamples.project,
                    snapshot = branches,
                    needsNoComputer = false,
                    query = "",
                    shown = pages.shown,
                    firstLoadEnded = true,
                    isRetrying = false,
                    isAskingForQuery = false,
                    isOffline = false,
                    failure = null,
                    computer = PickSheetSamples.COMPUTER,
                    language = AppLanguage.ENGLISH,
                ),
                typed = "",
                onType = {},
                pages = pages,
                selectedBranch = "main",
                createNewWorktree = false,
                onNewWorktree = {},
                onSelect = {},
                onRetry = {},
                onDismiss = {},
                fetchedAtEpochMs = branches.fetchedAtEpochMs,
            )
        }
        composeRule.pullSheetToFull("branch-picker-list")
        var swipes = 0
        while (composeRule.onAllNodesWithTag("home-branch-option-chore/cleanup-214").fetchSemanticsNodes().isEmpty() && swipes < 80) {
            composeRule.onNodeWithTag("branch-picker-list").performTouchInput { swipeUp(durationMillis = 60) }
            composeRule.waitForIdle()
            swipes += 1
        }
        repeat(2) {
            composeRule.onNodeWithTag("branch-picker-list").performTouchInput { swipeUp() }
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("All 214 branches").assertIsDisplayed()
        assertEquals(listOf(50, 100, 150, 200, 214), steps)
    }

    @Test
    fun `a branch of another worktree is only the start of a new one, and the whole box is one switch`() {
        showScene(AndroidShowcaseScene.PICK_BRANCH)
        composeRule.onNodeWithTag("home-branch-option-main").assertIsSelected()
        composeRule.onNodeWithTag("home-branch-option-feat/rate-limiter-per-tenant")
            .assertIsNotEnabled()
            .assertTextContains("In another worktree", substring = true)
        assertEquals("one switch for a screen reader", 1, composeRule.onAllNodes(isToggleable()).fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("home-branch-new-worktree-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-branch-option-feat/rate-limiter-per-tenant").performClick()
        composeRule.waitForIdle()
        assertEquals("a tap on a branch closes the sheet", 0, count("home-branch-picker-sheet"))
    }

    @Test
    fun `without the computer the stored branches stay, and the last row says why`() {
        showScene(AndroidShowcaseScene.PICK_BRANCH_OFFLINE)
        composeRule.onNodeWithTag("home-branch-option-main").assertIsDisplayed()
        composeRule.pullSheetToFull("branch-picker-list")
        composeRule.onNodeWithTag("branch-picker-search-input").performTextInput("webhook")
        waitForContent()
        composeRule.onNodeWithTag("branch-picker-last-row").assertIsDisplayed()
        composeRule.onAllNodes(hasText("MacBook Pro", substring = true), useUnmergedTree = true).onFirst().assertIsDisplayed()
    }

    @Test
    fun `a time is read as words`() {
        showScene(AndroidShowcaseScene.PICK_BRANCH)
        composeRule.onNodeWithContentDescription("12 minutes ago", substring = true, useUnmergedTree = true).assertExists()
    }

    // endregion
}
