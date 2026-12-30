package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PluginCatalogItem
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the pages of UE v5 do and where they start and end: 16 from the screen, 16 more inside a box. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AndroidUeV5BehaviorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun open(
        verify: EsddVerifySceneCase? = null,
        showcase: AndroidShowcaseScene? = null,
        coordinator: AntigravityCoreCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator(),
        darkTheme: Boolean? = null,
        fontScale: Float = 1f,
    ): AntigravityCoreCoordinator {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = verify,
                    initialShowcaseScene = showcase,
                    darkThemeOverride = darkTheme,
                )
            }
        }
        composeRule.waitForIdle()
        return coordinator
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$what should be at $expected", expected.value, actual.value, 0.6f)

    private fun textBounds(text: String): DpRect = composeRule.onNodeWithText(text, substring = true).getUnclippedBoundsInRoot()

    private fun hasTagStart(start: String) = SemanticsMatcher("tag starts with $start") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(start) == true
    }

    private fun assertPageMargins(tag: String) {
        val box = bounds(tag)
        assertDp(PageMargin, box.left, "$tag left")
        assertDp(ScreenWidth - PageMargin, box.right, "$tag right")
    }

    // region Margins

    @Test
    fun `settings put their cards on the page margin`() {
        open(verify = EsddVerifySceneCase.SETTINGS)
        assertPageMargins("row-settings-hosts")
        assertPageMargins("row-settings-about")
    }

    @Test
    fun `sections stand as far apart as the data says`() {
        open(verify = EsddVerifySceneCase.SETTINGS)
        assertDp(BoxToBox, bounds("row-settings-permissions").top - bounds("row-settings-notifications").bottom, "Preferences to Agent")
        assertDp(BoxToBox, bounds("row-settings-hosts").top - bounds("row-settings-midturn").bottom, "Agent to System")
        assertDp(BoxToBox, bounds("row-settings-feedback").top - bounds("row-settings-versions").bottom, "System to Help & about")
    }

    @Test
    fun `the parts of a settings subpage stand as far apart as sections`() {
        open(verify = EsddVerifySceneCase.SETTINGS)
        composeRule.onNodeWithTag("row-settings-notifications").performClick()
        composeRule.waitForIdle()
        assertDp(BoxToBox, textBounds("Live Updates").top - textBounds("Quiet on manual stop").bottom, "alerts to Live progress")
    }

    @Test
    fun `the runs of an automation stand off its instructions like a section`() {
        open(verify = EsddVerifySceneCase.AUTOMATION_DETAIL)
        assertDp(UeSpec.Distance.SECTION.dp, textBounds("Runs · ").top - bounds("automation-prompt-card").bottom, "instructions to runs")
    }

    @Test
    fun `the groups of Search stand as far apart as sections`() {
        open(showcase = AndroidShowcaseScene.GLOBAL_SEARCH)
        composeRule.onNodeWithTag("search-input").performTextInput("o")
        composeRule.waitForIdle()
        val lastProject = composeRule.onAllNodes(hasTagStart("search-project-"), useUnmergedTree = true).fetchSemanticsNodes()
            .maxOf { it.boundsInRoot.bottom }
        // The title is the word alone, without a count.
        composeRule.onNodeWithText("Conversations", useUnmergedTree = true).assertIsDisplayed()
        val firstConversation = composeRule.onAllNodes(hasTagStart("search-result-"), useUnmergedTree = true).fetchSemanticsNodes()
            .minOf { it.boundsInRoot.top }
        val gap = with(composeRule.density) { (firstConversation - lastProject).toDp() }
        assertDp(BoxToBox, gap, "projects to conversations")
    }

    @Test
    fun `a row is at least as tall as the data says and grows with large text`() {
        open(verify = EsddVerifySceneCase.SETTINGS, fontScale = 2f)
        val oneLine = bounds("row-settings-permissions")
        assertTrue("one line: ${oneLine.bottom - oneLine.top}", oneLine.bottom - oneLine.top >= UeSpec.Row.ONE.dp)
        val twoLines = bounds("row-settings-versions")
        assertTrue("two lines: ${twoLines.bottom - twoLines.top}", twoLines.bottom - twoLines.top > UeSpec.Row.TWO.dp)
    }

    @Test
    fun `automations put rows and the prompt field on the page margin`() {
        open(verify = EsddVerifySceneCase.AUTOMATIONS)
        assertPageMargins("automation-card-auto-nightly-audit")
        assertPageMargins("input-automation-prompt")
        assertDp(PageMargin, bounds("filter-auto-all").left, "first filter")
    }

    @Test
    fun `the sidebar has one line for icons and ends its footer on the row's edge`() {
        open(verify = EsddVerifySceneCase.SIDEBAR_DRAWER)
        val drawer = bounds("sidebar-drawer")
        val footer = bounds("drawer-settings")
        val host = bounds("drawer-host")
        assertDp(footer.right - 28.dp, host.right, "computer name")
        assertTrue(host.right < drawer.right)
        composeRule.onNodeWithTag("drawer-customizations").assertTextContains("Plugins")
    }

    @Test
    fun `everything on the chat page starts at 16`() {
        open(verify = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        assertPageMargins("chat-composer-shell")
    }

    // endregion

    // region New Automation

    @Test
    fun `a new automation needs instructions only and takes its name from them`() {
        val coordinator = open(showcase = AndroidShowcaseScene.AUTOMATION_NEW)
        composeRule.onNodeWithTag("btn-submit-new-automation").assertIsNotEnabled()

        composeRule.onNodeWithTag("input-new-automation-prompt").performTextInput("Check licences\nand open a PR")
        composeRule.onNodeWithTag("btn-submit-new-automation").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        val created = coordinator.workspaceStore.state.value.automations.first { it.title == "Check licences" }
        assertEquals("Check licences\nand open a PR", created.prompt)
        assertEquals("Every day · 9:00 AM", created.repeatsLabel)
        composeRule.onNodeWithTag("automation-form-sheet").assertDoesNotExist()
    }

    @Test
    fun `the form has the colours of its board and one fill for all option rows`() {
        open(showcase = AndroidShowcaseScene.AUTOMATION_NEW, darkTheme = true)
        // The form is a sheet, so it is in the window on top, not in the page's.
        val form = composeRule.runOnIdle { WindowInspector.getGlobalWindowViews().last() }
        val screen = Bitmap.createBitmap(form.width, form.height, Bitmap.Config.ARGB_8888)
        composeRule.runOnIdle { form.draw(Canvas(screen)) }
        val scale = screen.width / ScreenWidth.value
        fun colorAt(x: Dp, tag: String): Color {
            val row = bounds(tag)
            return Color(screen.getPixel((x.value * scale).toInt(), ((row.top + row.bottom).value / 2 * scale).toInt()))
        }
        // Left of the rows is the sheet itself, in the colour of every sheet; 3 dp inside the page margin is a row's own fill.
        assertEquals(Color(0xFF141517), colorAt(PageMargin / 2, "input-new-automation-name"))
        assertEquals(Color(0xFF141517), colorAt(PageMargin + 3.dp, "picker-automation-repeat"))
        assertEquals(Color(0xFF222326), colorAt(PageMargin + 3.dp, "picker-automation-model"))
        assertEquals(Color(0xFF222326), colorAt(PageMargin + 3.dp, "input-new-automation-name"))
    }

    @Test
    fun `an automation that runs weekly opens and saves as weekly`() {
        val coordinator = open(verify = EsddVerifySceneCase.AUTOMATIONS)
        val weekly = coordinator.workspaceStore.state.value.automations.first { it.id == "auto-weekly-flaky" }
        composeRule.onNodeWithTag("automation-card-${weekly.id}").performClick()
        composeRule.onNodeWithTag("btn-edit-automation").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("picker-automation-repeat", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("weekday-automation-1").performScrollTo().assertIsSelected()

        composeRule.onNodeWithTag("btn-save-automation").performClick()
        composeRule.waitForIdle()
        val saved = coordinator.workspaceStore.state.value.automations.first { it.id == weekly.id }
        assertEquals("Every week · 9:00 AM", saved.repeatsLabel)
    }

    // endregion

    // region Automations

    @Test
    fun `a filter leaves one group and a second look at All brings the rest back`() {
        open(verify = EsddVerifySceneCase.AUTOMATIONS)
        composeRule.onNodeWithTag("filter-auto-all").assertIsSelected()
        composeRule.onNodeWithTag("filter-auto-paused").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter-auto-paused").assertIsSelected()
        composeRule.onNodeWithTag("automation-card-auto-bundle-size").assertExists()
        composeRule.onNodeWithTag("automation-card-auto-nightly-audit").assertDoesNotExist()

        composeRule.onNodeWithTag("filter-auto-all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("automation-card-auto-nightly-audit").assertExists()
    }

    // endregion

    // region Add Context

    @Test
    fun `Browser says it is added when Add Context opens again`() {
        open(verify = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-browser").assert(hasStateDescription("Added").not())
        composeRule.onNodeWithTag("ctx-menu-browser").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-text-input").assertTextContains("/browser", substring = true)
        // A command alone is a message.
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()

        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ctx-menu-browser").assert(hasStateDescription("Added"))
    }

    // endregion

    // region Search

    private val searchTop: Dp get() = bounds("sheet-handle").top

    private fun coordinatorWithChats(count: Int): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = (1..count).map { number ->
                CascadeSummary(
                    cascadeId = "cas-$number",
                    title = "Conversation $number",
                    projectSlug = "ledger-svc",
                    workspaceUri = "file:///Users/dev/code/ledger-svc",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                    updatedAtEpochMs = number * 1_000L,
                )
            },
        )
        return coordinator
    }

    @Test
    fun `a short recent list makes a short search sheet and typing takes the full height`() {
        open(showcase = AndroidShowcaseScene.GLOBAL_SEARCH, coordinator = coordinatorWithChats(2))
        assertTrue("two rows open at $searchTop", searchTop > ScreenHeight / 2)

        composeRule.onNodeWithTag("search-input").performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.waitForIdle()
        val fullTop = searchTop
        val fieldTop = bounds("search-input").top
        assertTrue("with the field in use it is at $fullTop", fullTop <= PocketIonSheetFrameTest.FullTop)

        // One result, no result: the field does not move
        composeRule.onNodeWithTag("search-input").performTextInput("Conversation 2")
        composeRule.waitForIdle()
        assertDp(fullTop, searchTop, "sheet with one result")
        assertDp(fieldTop, bounds("search-input").top, "field with one result")
        composeRule.onNodeWithTag("search-input").performTextInput(" nothing like it")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No matches for “Conversation 2 nothing like it”").assertIsDisplayed()
        assertDp(fullTop, searchTop, "sheet without results")
        assertDp(fieldTop, bounds("search-input").top, "field without results")
    }

    @Test
    fun `a list longer than the screen opens at half and is full once it is scrolled`() {
        open(showcase = AndroidShowcaseScene.GLOBAL_SEARCH, coordinator = coordinatorWithChats(30))
        assertTrue("it opens at $searchTop", searchTop >= ScreenHeight / 2 - 1.dp)
        composeRule.pullSheetToFull()
        assertTrue("it is at $searchTop after a scroll", searchTop <= PocketIonSheetFrameTest.FullTop)
    }

    @Test
    fun `tapping above a short search sheet closes it`() {
        open(showcase = AndroidShowcaseScene.GLOBAL_SEARCH, coordinator = coordinatorWithChats(1))
        val above = searchTop - 40.dp
        composeRule.onNode(isRoot() and hasAnyDescendant(hasTestTag("search-input")), useUnmergedTree = true).performTouchInput {
            click(Offset(width / 2f, above.toPx()))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-input").assertDoesNotExist()
    }

    // endregion

    // region Menus

    @Test
    fun `the row menu has three groups`() {
        open(verify = EsddVerifySceneCase.SIDEBAR_DRAWER)
        composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").onFirst().performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation-menu-divider-1").assertExists()
        composeRule.onNodeWithTag("conversation-menu-divider-2").assertExists()
        composeRule.onNodeWithTag("conversation-menu-divider-3").assertDoesNotExist()
        assertTrue(bounds("chat-menu-delete").top > bounds("conversation-menu-divider-2").top)
    }

    private fun assertRowMenu(rowTag: String, hasStop: Boolean) {
        composeRule.onNodeWithTag(rowTag).performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-row-context-menu").assertExists()
        val stop = composeRule.onNodeWithTag("chat-menu-stop")
        if (hasStop) stop.assertExists() else stop.assertDoesNotExist()
        listOf("pin", "unread", "rename", "copy-id", "archive", "delete").forEach { item ->
            composeRule.onNodeWithTag("chat-menu-$item").assertExists()
        }
        composeRule.onNodeWithTag("btn-chat-overview").assertDoesNotExist()
        composeRule.onNodeWithTag("chat-menu-fork").assertDoesNotExist()
    }

    private fun homeRows(count: Int, status: CortexStepStatus, isUnread: Boolean = false): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        showHomeRows(coordinator, count, status, isUnread)
        return coordinator
    }

    private fun showHomeRows(
        coordinator: AntigravityCoreCoordinator,
        count: Int,
        status: CortexStepStatus,
        isUnread: Boolean = false,
    ) {
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = (1..count).map { number ->
                CascadeSummary(
                    cascadeId = "cas-$number",
                    title = "Conversation $number",
                    projectSlug = "ledger-svc",
                    workspaceUri = "file:///Users/dev/code/ledger-svc",
                    status = status,
                    stepCount = 1,
                    isUnread = isUnread,
                    updatedAtEpochMs = number * 1_000L,
                )
            },
        )
        composeRule.waitForIdle()
    }

    @Test
    fun `holding a waiting row on Home opens the list menu`() {
        open(verify = EsddVerifySceneCase.AGENTS_HOME)
        assertRowMenu("home-needs-approval-banner", hasStop = false)
    }

    @Test
    fun `holding a running row on Home opens the list menu with Stop`() {
        open(verify = EsddVerifySceneCase.AGENTS_HOME, coordinator = homeRows(1, CortexStepStatus.IN_PROGRESS))
        assertRowMenu("home-running-item-cas-1", hasStop = true)
    }

    @Test
    fun `holding an unread row on Home marks it read, and Delete asks first`() {
        val coordinator = open(
            verify = EsddVerifySceneCase.AGENTS_HOME,
            coordinator = homeRows(2, CortexStepStatus.DONE, isUnread = true),
        )
        fun summary(id: String) = coordinator.conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == id }

        assertRowMenu("home-unread-item-cas-1", hasStop = false)
        composeRule.onNodeWithTag("chat-menu-unread").performClick()
        composeRule.waitForIdle()
        assertEquals(false, summary("cas-1")?.isUnread)
        composeRule.onNodeWithTag("home-unread-item-cas-1").assertDoesNotExist()
        // It stands above the composer, over the row that is held next.
        composeRule.onNodeWithTag("action-feedback-snackbar").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-unread-item-cas-2").performTouchInput { longClick() }
        composeRule.onNodeWithTag("chat-menu-delete").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-home-delete-conversation").assertIsDisplayed()
        assertNotNull(summary("cas-2"))
        composeRule.onNodeWithTag("delete-dialog-confirm").performClick()
        composeRule.waitForIdle()
        assertNull(summary("cas-2"))
    }

    /** A run that ends or a conversation that is read takes its row away. What was asked about it stays. */
    @Test
    fun `Delete and Rename outlive the row they were opened from`() {
        val coordinator = open(
            verify = EsddVerifySceneCase.AGENTS_HOME,
            coordinator = homeRows(2, CortexStepStatus.IN_PROGRESS),
        )
        val row = "home-running-item-cas-1"
        composeRule.onNodeWithTag(row).performTouchInput { longClick() }
        composeRule.onNodeWithTag("chat-menu-delete").performClick()
        showHomeRows(coordinator, 2, CortexStepStatus.DONE)
        composeRule.onNodeWithTag(row).assertDoesNotExist()
        composeRule.onNodeWithTag("dialog-home-delete-conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("delete-dialog-confirm").performClick()
        composeRule.waitForIdle()
        val left = coordinator.conversationSyncStore.state.value.summaries.map { it.cascadeId }
        assertFalse("cas-1" in left)

        showHomeRows(coordinator, 2, CortexStepStatus.IN_PROGRESS)
        composeRule.onNodeWithTag("home-running-item-cas-2").performTouchInput { longClick() }
        composeRule.onNodeWithTag("chat-menu-rename").performClick()
        showHomeRows(coordinator, 2, CortexStepStatus.DONE)
        composeRule.onNodeWithTag("home-running-item-cas-2").assertDoesNotExist()
        composeRule.onNodeWithTag("rename-dialog-input").performTextReplacement("Renamed")
        composeRule.onNodeWithTag("rename-dialog-save").performClick()
        composeRule.waitForIdle()
        val renamed = coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == "cas-2" }
        assertEquals("Renamed", coordinator.displayTitleForSummary(renamed))
    }

    @Test
    fun `the sheet that lists more has the same menu, once`() {
        open(
            verify = EsddVerifySceneCase.AGENTS_HOME,
            coordinator = homeRows(12, CortexStepStatus.DONE, isUnread = true),
        )
        composeRule.onNodeWithTag("home-unread-overflow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-unread-sheet").assertIsDisplayed()
        // The same conversation is also on the page behind the sheet: only one menu opens
        assertRowMenu("sheet-unread-cas-12", hasStop = false)
        composeRule.onNodeWithTag("chat-menu-rename").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-home-rename-conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("rename-dialog-input").assertTextContains("Conversation 12")
    }

    @Test
    fun `a name that is being typed outlives the row and the sheet it was asked in`() {
        val coordinator = open(
            verify = EsddVerifySceneCase.AGENTS_HOME,
            coordinator = homeRows(12, CortexStepStatus.IN_PROGRESS),
        )
        composeRule.onNodeWithTag("home-running-overflow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-running-cas-12").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-menu-rename").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rename-dialog-input").performTextReplacement("Outbox")

        showHomeRows(coordinator, 12, CortexStepStatus.DONE)
        composeRule.onNodeWithTag("sheet-running-cas-12").assertDoesNotExist()
        composeRule.onNodeWithTag("home-running-sheet").assertExists()
        composeRule.onNodeWithTag("rename-dialog-input").assertTextContains("Outbox")

        composeRule.onNodeWithTag("rename-dialog-save").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-running-sheet").assertDoesNotExist()
        val renamed = coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == "cas-12" }
        assertEquals("Outbox", coordinator.displayTitleForSummary(renamed))
    }

    @Test
    fun `a toast waits until the sheet over it is closed, and its Undo works`() {
        val coordinator = open(
            verify = EsddVerifySceneCase.AGENTS_HOME,
            coordinator = homeRows(12, CortexStepStatus.DONE, isUnread = true),
        )
        fun isArchived() = coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == "cas-12" }.isArchived
        composeRule.onNodeWithTag("home-unread-overflow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-unread-cas-12").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-menu-archive").performClick()
        composeRule.waitForIdle()
        assertTrue(isArchived())
        // In the sheet the row itself changes; the toast under it would be gone before anybody sees it.
        composeRule.onNodeWithTag("sheet-unread-cas-12").assertDoesNotExist()
        composeRule.onNodeWithTag("home-unread-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertDoesNotExist()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-unread-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
        composeRule.onNodeWithTag("action-feedback-snackbar-action").performClick()
        composeRule.waitForIdle()
        assertFalse("Undo didn't bring it back", isArchived())
    }

    @Test
    fun `a notice waits until the sheet over it is closed`() {
        val coordinator = homeRows(12, CortexStepStatus.DONE, isUnread = true)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = EsddVerificationFixtures.macHost,
            knownHosts = listOf(EsddVerificationFixtures.macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        // Notices are for real use only.
        coordinator.isVerificationMode = false
        open(coordinator = coordinator)
        composeRule.onNodeWithTag("home-unread-overflow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-unread-sheet").assertIsDisplayed()

        composeRule.runOnIdle { coordinator.presentCapabilityNotice("The branch could not be reverted.") }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertDoesNotExist()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-unread-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
    }

    // endregion

    // region Where it runs

    @Test
    fun `where it runs copies the folder and says so`() {
        open(verify = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        composeRule.onNodeWithTag("btn-chat-header-host-info").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-host-info-popover").assertIsDisplayed()
        composeRule.onNodeWithText("LOCAL", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("btn-host-popover-copy-path").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-host-popover-copy-path").assertTextContains("Path copied")
    }

    // endregion

    // region Plugins

    private fun openLivePlugins(plugins: List<PluginCatalogItem>): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            AntigravityTheme {
                ProjectRulesAndSkillsScreen(
                    coordinator = coordinator,
                    projectName = "",
                    isGlobalCustomizations = true,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        // After the page has asked its (missing) host, which would replace what is seeded
        coordinator.settingsStore.seedVerificationCustomizations(
            catalog = CustomizationsCatalog(plugins = plugins, loadedTokensLabel = "", supportsPluginToggle = true),
            hostName = "Dev MacBook",
            scopeKey = "global",
        )
        composeRule.waitForIdle()
        return coordinator
    }

    @Test
    fun `turning a plugin on asks first and Cancel leaves it off`() {
        val coordinator = openLivePlugins(
            listOf(
                PluginCatalogItem(
                    id = "github-tools",
                    name = "GitHub",
                    summary = "Pull requests and issues",
                    isInstalled = true,
                    isEnabled = false,
                    scope = "Global",
                    directoryName = "github-tools",
                ),
            ),
        )
        composeRule.onNodeWithTag("switch-plugin-github-tools").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-enable-plugin").assertIsDisplayed()
        composeRule.onNodeWithText("Enable GitHub?").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-enable-plugin").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-enable-plugin").assertDoesNotExist()
        assertFalse(coordinator.settingsStore.state.value.customizations.plugins.single().isEnabled)
    }

    @Test
    fun `the sidebar opens Plugins on the page margin`() {
        val coordinator = open(verify = EsddVerifySceneCase.SIDEBAR_DRAWER)
        composeRule.onNodeWithTag("drawer-customizations").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Plugins").assertIsDisplayed()
        val plugins = coordinator.settingsStore.state.value.customizations.plugins
        assertFalse(plugins.isEmpty())
        val first = plugins.first()
        composeRule.onNodeWithTag("plugin-row-${first.id}").performScrollTo()
        assertPageMargins("plugin-row-${first.id}")
    }

    // endregion

    private companion object {
        val ScreenWidth = 412.dp
        val ScreenHeight = 915.dp
        /** From the box of one section to the next one: the gap, the title's line and what is under a title. */
        val BoxToBox = UeSpec.Distance.SECTION.dp + 20.dp + UeSpec.Distance.UNDER_TITLE.dp
        val PageMargin = 16.dp
    }
}
