package dev.antigravity.android

import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.home.AgentsSidebarDrawerContent
import dev.antigravity.android.ui.home.DrawerFold
import dev.antigravity.android.ui.home.DrawerListMotion
import dev.antigravity.android.ui.home.rememberDrawerListMotion
import dev.antigravity.android.ui.home.sidebarDrawerWidth
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EsddVerifySceneCase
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

/** Pinned in the sidebar is five rows, and nothing important hides behind "9 more". Twin of the sidebar tests in `tests/ios-ui`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi")
class AndroidSidebarPinnedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val screenWidth = 390.dp
    private val drawerWidth = sidebarDrawerWidth(screenWidth)

    @Test
    fun fiveAndSixPinnedShowAllOfThem() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 5)
        show(coordinator)
        assertRowsShown(SidebarPinnedFixture.pinnedIds(5))
        assertGone("sidebar-pinned-more")

        SidebarPinnedFixture.seed(coordinator, pinnedCount = 6, nowMs = EsddVerificationFixtures.BASE_NOW_EPOCH_MS)
        composeRule.waitForIdle()
        assertRowsShown(SidebarPinnedFixture.pinnedIds(6))
        assertGone("sidebar-pinned-more")
    }

    @Test
    fun fourteenPinnedShowFiveAndSayWhatIsBehindTheRest() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))

        val ids = SidebarPinnedFixture.pinnedIds(14)
        assertRowsShown(ids.take(5))
        ids.drop(5).forEach { assertGone("conversation-row-$it") }
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertTextEquals(" · 14")

        composeRule.onNodeWithTag("sidebar-pinned-more")
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertContentDescriptionEquals("9 more pinned conversations, 1 needs you, 2 unread")
        assertSignal("sidebar-pinned-more-waiting", "1")
        assertSignal("sidebar-pinned-more-done", "2")
        assertGone("sidebar-pinned-more-running")
        assertGone("sidebar-pinned-more-failed")

        composeRule.onNodeWithTag("sidebar-pinned-more").performClick()
        composeRule.waitForIdle()
        assertGone("sidebar-pinned-more")
        assertGone("sidebar-pinned-more-waiting")
        ids.forEach { scrollTo("conversation-row-$it") }
    }

    @Test
    fun theRestIsClosedAgainAfterFolding() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))
        composeRule.onNodeWithTag("sidebar-pinned-more").performClick()
        composeRule.waitForIdle()
        assertGone("sidebar-pinned-more")

        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        // A folded title shows what all fourteen hide.
        assertSignal("sidebar-pinned-collapsed-waiting", "2")
        assertSignal("sidebar-pinned-collapsed-running", "1")
        assertSignal("sidebar-pinned-collapsed-done", "2")

        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-pinned-more").assertIsDisplayed()
        assertGone("conversation-row-invoice-rounding")
    }

    @Test
    fun theRestIsClosedAgainAfterTheSidebarCloses() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 14)
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-pinned-more").performClick()
        composeRule.waitForIdle()
        assertGone("sidebar-pinned-more")

        // Beside the drawer: the middle of the scrim lies under it.
        composeRule.onNodeWithTag("sidebar-scrim").performTouchInput { click(Offset(width - 1f, height / 2f)) }
        composeRule.waitForIdle()
        assertGone("sidebar-drawer")
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-pinned-more").assertIsDisplayed()
    }

    @Test
    fun namesStartWhereTheWordsAboveThemStart() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))

        val title = left(text("Pinned"))
        assertEquals(28f, title.value, HALF)
        assertEquals("a pinned name", title.value, left(text("Search index rebuild")).value, HALF)
        assertEquals("9 more", title.value, left(composeRule.onNodeWithText("9 more", useUnmergedTree = true)).value, HALF)

        val project = left(text("ledger-svc", inside = "project-header-ledger-svc"))
        assertEquals(64f, project.value, HALF)
        scrollTo("conversation-row-upgrade-go")
        assertEquals("a name in a project", project.value, left(text("Upgrade to Go 1.25")).value, HALF)

        scrollTo("conversation-row-sql-question")
        assertEquals("Recents", title.value, left(text("Recents", inside = "project-header-Recents")).value, HALF)
        assertEquals("a name in Recents", title.value, left(text("Shell setup on a new computer")).value, HALF)
    }

    @Test
    fun everythingOnTheRightEndsOnOneLine() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))
        val line = (drawerWidth - 28.dp).value
        assertEquals("time", line, right(text("2h")).value, HALF)
        assertEquals("time", line, right(text("4d")).value, HALF)
        assertEquals("ring", line, right(marked("token-bucket", "Running")).value, HALF)
        assertEquals("needs you", line, right(marked("ledger-export", "Needs approval")).value, HALF)

        // Of a glyph the drawn line counts, not its box or its button.
        assertEquals("open title", line, inkEnd("btn-toggle-pinned", CHEVRON_DOWN_END, 18), GLYPH)
        val more = composeRule.onNodeWithTag("sidebar-pinned-more").getUnclippedBoundsInRoot()
        assertEquals("9 more", line, (more.right - 24.dp).value - 18f + CHEVRON_DOWN_END / GRID * 18f, GLYPH)
        assertEquals("new project", line, inkEnd("btn-create-project", 22f, 22), GLYPH)
        assertEquals("+ of a project", line, inkEnd("project-add-ledger-svc", 20f, 20), GLYPH)

        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        assertEquals("closed title", line, inkEnd("btn-toggle-pinned", CHEVRON_RIGHT_END, 18), GLYPH)
    }

    @Test
    fun aFailedConversationIsCoralInItsRowAndInTheFoldedTitle() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 5))
        scrollTo("conversation-row-statement-import")
        marked("statement-import", "Failed").assertIsDisplayed()

        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        composeRule.waitForIdle()
        assertSignal("project-collapsed-failed-ledger-svc", "1")
        assertSignal("project-collapsed-running-ledger-svc", "1")
        assertSignal("project-collapsed-done-ledger-svc", "1")
    }

    @Test
    fun aLongNameOfAFoldedProjectKeepsAwayFromItsSignals() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 5)
        SidebarPinnedFixture.renameProject(coordinator, "ledger-svc", "settlement-and-ledger-services")
        coordinator.workspaceStore.toggleProjectExpanded("ledger-svc", persist = false)
        show(coordinator)
        text("settlement-and-ledger-services", inside = "project-header-ledger-svc").assertIsDisplayed()
        val count = composeRule.onNodeWithTag("project-collapsed-count-ledger-svc", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val first = composeRule.onNodeWithTag("project-collapsed-failed-ledger-svc", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("${count.right} ends before ${first.left}", count.right <= first.left - 7.5.dp)
    }

    @Test
    fun rowsAreAsHighAsTheStandardSays() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))
        assertEquals(48f, height("conversation-row-search-index").value, HALF)
        assertEquals(48f, height("sidebar-pinned-more").value, HALF)
        val more = composeRule.onNodeWithTag("sidebar-pinned-more").getUnclippedBoundsInRoot()
        val projects = composeRule.onNodeWithTag("sidebar-section-projects").getUnclippedBoundsInRoot()
        assertEquals(20f, (projects.top - more.bottom).value, HALF)
    }

    @Test
    fun projectsAreOnTheFirstScreenWithThirtyPinned() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 14)
        show(coordinator)
        composeRule.onNodeWithTag("sidebar-section-projects").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()

        SidebarPinnedFixture.seed(coordinator, pinnedCount = 30, nowMs = EsddVerificationFixtures.BASE_NOW_EPOCH_MS)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("25 more", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-section-projects").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
    }

    @Test
    fun pinnedProjectsComeAfterTheConversationsWithoutAPin() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 14)
        coordinator.toggleProjectPinned("ledger-svc")
        show(coordinator)

        val more = composeRule.onNodeWithTag("sidebar-pinned-more").getUnclippedBoundsInRoot()
        val project = composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("the project comes after the more row", project.top >= more.bottom)
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertTextEquals(" · 15")
        assertGone("project-pinned-badge-ledger-svc")
    }

    @Test
    fun theStickyTitleLiesExactlyOnTheOneItTakesOver() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))
        composeRule.onNodeWithTag("sidebar-pinned-more").performClick()
        composeRule.waitForIdle()
        val parts = listOf<(String) -> SemanticsNodeInteraction>(
            { text("Pinned", inside = it) },
            { text(" · 14", inside = it) },
        )
        val inline = parts.map { it("sidebar-section-pinned").getUnclippedBoundsInRoot() } +
            composeRule.onNodeWithTag("btn-toggle-pinned").getUnclippedBoundsInRoot()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("conversation-row-load-test"))
        composeRule.waitForIdle()
        val sticky = parts.map { it("sticky-section-pinned").getUnclippedBoundsInRoot() } +
            composeRule.onNodeWithTag("sticky-btn-toggle-pinned").getUnclippedBoundsInRoot()

        inline.zip(sticky).forEach { (before, after) ->
            assertEquals(before.left.value, after.left.value, HALF)
            assertEquals(before.right.value, after.right.value, HALF)
            assertEquals(before.top.value, after.top.value, HALF)
        }
    }

    @Test
    fun timesFollowTheStandard() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14))
        text("Yesterday").assertIsDisplayed()
        text("4d").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-pinned-more").performClick()
        composeRule.waitForIdle()
        scrollTo("conversation-row-onboarding-copy")
        // Forty days before the clock of the fixture, not "5w". Which of the two days it is depends on the time zone.
        composeRule.onNode(
            (hasText("Oct 1") or hasText("Oct 2")) and hasAnyAncestor(hasTestTag("conversation-row-onboarding-copy")),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun largeTextGrowsTheRowsAndCutsNoSignal() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14), fontScale = 2f)
        val row = composeRule.onNodeWithTag("conversation-row-settings-page").getUnclippedBoundsInRoot()
        val name = text("Move the settings to one page").getUnclippedBoundsInRoot()
        val oneLine = text("Pinned").getUnclippedBoundsInRoot()
        assertTrue("the row grows with its two lines", row.bottom - row.top > 48.dp)
        assertTrue("the name has two lines", name.bottom - name.top > (oneLine.bottom - oneLine.top) * 1.5f)
        assertTrue("the name stays inside its row", name.top >= row.top && name.bottom <= row.bottom)

        scrollTo("sidebar-pinned-more")
        val more = composeRule.onNodeWithTag("sidebar-pinned-more").getUnclippedBoundsInRoot()
        val signal = composeRule.onNodeWithTag("sidebar-pinned-more-done", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val label = composeRule.onNodeWithText("9 more", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("signals stay inside the row", signal.top >= more.top && signal.bottom <= more.bottom && signal.right < more.right)
        assertTrue("signals stay on the right", label.right <= signal.left)

        assertWhole("Settings")
        assertWhole("New conversation")
    }

    @Test
    fun largeTextPutsTheTimeUnderTheNameSoThatNoWordIsLost() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14), fontScale = 2f)
        assertWhole("Move the settings to one page")
        val name = text("Move the settings to one page").getUnclippedBoundsInRoot()
        val time = text("Yesterday").getUnclippedBoundsInRoot()
        assertTrue("the time is under the name", time.top >= name.bottom - 1.dp)
        assertEquals(name.left.value, time.left.value, HALF)
        // What has a mark keeps it on the right.
        assertEquals((drawerWidth - 28.dp).value, right(marked("ledger-export", "Needs approval")).value, HALF)
    }

    @Test
    fun largeTextGivesTheSignalsOfAFoldedProjectTheirOwnLine() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 0)
        SidebarPinnedFixture.renameProject(coordinator, "ledger-svc", "ledger-services")
        coordinator.workspaceStore.toggleProjectExpanded("ledger-svc", persist = false)
        show(coordinator, fontScale = 2f)
        assertWhole("ledger-services", inside = "project-header-ledger-svc")
        val name = text("ledger-services", inside = "project-header-ledger-svc").getUnclippedBoundsInRoot()
        val count = composeRule.onNodeWithTag("project-collapsed-count-ledger-svc", useUnmergedTree = true)
            .assertTextEquals("5")
            .getUnclippedBoundsInRoot()
        val last = composeRule.onNodeWithTag("project-collapsed-done-ledger-svc", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("the number is under the name", count.top >= name.bottom - 1.dp)
        assertEquals("both on one line", (count.top + count.bottom).value / 2, (last.top + last.bottom).value / 2, 4f)
        val addButton = composeRule.onNodeWithTag("project-add-ledger-svc").getUnclippedBoundsInRoot()
        assertTrue("the signals end next to +", last.right <= addButton.left + 6.5.dp)
        // The second line keeps away from the next row.
        val row = composeRule.onNodeWithTag("project-header-ledger-svc", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("${last.bottom} is above ${row.bottom}", last.bottom <= row.bottom - 5.5.dp)
    }

    @Test
    fun chineseSaysTheSame() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 14), language = AppLanguage.ZH_HANS)
        text("已置顶").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertTextEquals(" · 14")
        composeRule.onNodeWithText("还有 9 条", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-pinned-more")
            .assertContentDescriptionEquals("还有 9 条已置顶对话，1 条等你处理，2 条未读")
    }

    @Test
    fun aLostComputerShowsNoMarkForWhatRanOrWaited() {
        val lost = EsddVerificationFixtures.macHost.copy(isOnline = false)
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        coordinator.connectionStore.seedVerificationConnection(activeHost = lost, knownHosts = listOf(lost), isCloudOnline = false)
        coordinator.selectHostScope(AgentsHostFilterScope.AllHosts)
        SidebarPinnedFixture.seed(coordinator, pinnedCount = 14, nowMs = System.currentTimeMillis())
        show(coordinator)

        assertRowsShown(SidebarPinnedFixture.pinnedIds(5))
        marked("token-bucket", "Not live, 1 minute ago").assertIsDisplayed()
        marked("ledger-export", "Not live, 2 minutes ago").assertIsDisplayed()
        assertGone("sidebar-pinned-more-waiting")
        assertSignal("sidebar-pinned-more-done", "2")
        composeRule.onNodeWithTag("sidebar-pinned-more")
            .assertContentDescriptionEquals("9 more pinned conversations, 2 unread")

        // Here the rows move: this coordinator isn't the still one for pictures.
        composeRule.onNodeWithTag("sidebar-pinned-more").performClick()
        composeRule.waitForIdle()
        assertGone("sidebar-pinned-more")
        SidebarPinnedFixture.pinnedIds(14).forEach { scrollTo("conversation-row-$it") }
    }

    @Test
    fun nothingPinnedTakesNoSpace() {
        show(SidebarPinnedFixture.coordinator(pinnedCount = 0))
        assertGone("sidebar-section-pinned")
        assertGone("sidebar-pinned-more")
        val list = composeRule.onNodeWithTag("sidebar-drawer-list").getUnclippedBoundsInRoot()
        val projects = composeRule.onNodeWithTag("sidebar-section-projects").getUnclippedBoundsInRoot()
        assertTrue("Projects comes first", projects.top - list.top < 20.dp)
    }

    @Test
    fun onlyAFoldMovesTheRows() {
        val two = listOf("a", "b")
        val three = listOf("a", "b", "c")
        val fold = DrawerFold("closed", two)
        fold.update("closed", three)
        assertFalse("a reload stands still", fold.isMoving)
        fold.update("open", three + "d")
        assertTrue(fold.isMoving && fold.opens)
        fold.update("closed", two)
        assertTrue(fold.isMoving && !fold.opens)
        fold.update("closed", three)
        assertFalse(fold.isMoving)
    }

    @Test
    fun reducedMotionOnlyFades() {
        val motions = mutableListOf<DrawerListMotion>()
        val folds = mutableStateOf("closed")
        composeRule.setContent {
            val rows = if (folds.value == "closed") listOf(1) else listOf(1, 2)
            motions += rememberDrawerListMotion(folds.value, rows, reducedMotion = true)
            motions += rememberDrawerListMotion(folds.value, rows, reducedMotion = false)
        }
        composeRule.runOnIdle { folds.value = "open" }
        composeRule.waitForIdle()
        val (reduced, full) = motions.takeLast(2)
        assertNull(reduced.move)
        assertEquals(UeSpec.Motion.Base.FADE, (reduced.fadeIn as TweenSpec).durationMillis)
        assertNotNull(full.move)
    }

    @Test
    fun foldingAComputerHidesProjectsAndSumsSignalsAcrossThem() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 0)
        coordinator.workspaceStore.updateDisplayOptions { it.copy(groupBy = dev.antigravity.shared.model.DisplayGroupBy.HOST) }
        show(coordinator)

        // Single computer still shows its computer row when grouped by computer.
        composeRule.onNodeWithTag("sidebar-projects-section-local").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        // Project rows have no trailing disclosure chevron.
        assertGone("project-toggle-ledger-svc")

        // Tap computer row -> folds computer, hides its projects, shows project count & summed signals.
        composeRule.onNodeWithTag("sidebar-projects-section-local").performClick()
        composeRule.waitForIdle()
        assertGone("project-header-ledger-svc")
        composeRule.onNodeWithTag("computer-collapsed-count-local", useUnmergedTree = true).assertIsDisplayed()
        assertSignal("sidebar-computer-collapsed-failed-local", "1")
        assertSignal("sidebar-computer-collapsed-running-local", "1")
        assertSignal("sidebar-computer-collapsed-done-local", "1")

        // Tap again -> unfolds computer and restores projects.
        composeRule.onNodeWithTag("sidebar-projects-section-local").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
    }

    @Test
    fun cloudProjectGroupedByProjectShowsFolderAndInlineCloudWithoutChevron() {
        val coordinator = SidebarPinnedFixture.coordinator(pinnedCount = 0)
        val cloudProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:docs-site",
            name = "docs-site",
            pathDisplay = "cloud:///docs-site",
            workspaceUri = "cloud:///docs-site",
            hostName = "Cloud",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
        )
        val wsState = coordinator.workspaceStore.state.value
        coordinator.workspaceStore.seedFixture(
            projects = wsState.projects + cloudProject,
            automations = wsState.automations,
            availableRepos = wsState.availableRepos,
            contextCandidates = wsState.contextCandidates,
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cloud-conv-1",
                title = "Search for the handbook",
                workspaceUri = cloudProject.workspaceUri,
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 4,
                isCloud = true,
            ),
        )
        coordinator.workspaceStore.updateDisplayOptions { it.copy(groupBy = dev.antigravity.shared.model.DisplayGroupBy.PROJECT) }
        show(coordinator)

        scrollTo("project-header-cloud:docs-site")
        composeRule.onNodeWithTag("project-cloud-mark-cloud:docs-site", useUnmergedTree = true).assertIsDisplayed()
        assertGone("project-toggle-cloud:docs-site")
    }

    private fun show(coordinator: AntigravityCoreCoordinator, language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f) {
        // As the app does: made-up data stands still at its own time.
        val clock: () -> Long = if (coordinator.isVerificationMode) {
            { EsddVerificationFixtures.BASE_NOW_EPOCH_MS }
        } else {
            System::currentTimeMillis
        }
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                ProvidePageNow(clock = clock) {
                    AntigravityTheme(language = language) {
                        Box(Modifier.width(drawerWidth).fillMaxHeight()) {
                            AgentsSidebarDrawerContent(
                                coordinator = coordinator,
                                onNewConversation = {},
                                onOpenAutomations = {},
                                onOpenCustomizations = {},
                                onOpenDisplayOptions = {},
                                onOpenNewProject = {},
                                onOpenConversation = {},
                                onLongPressConversation = {},
                                onOpenSettings = {},
                                activeHighlightCascadeId = "",
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun text(value: String, inside: String? = null): SemanticsNodeInteraction = composeRule.onNode(
        if (inside == null) hasText(value) else hasText(value) and hasAnyAncestor(hasTestTag(inside)),
        useUnmergedTree = true,
    )

    private fun marked(id: String, description: String): SemanticsNodeInteraction = composeRule.onNode(
        hasContentDescription(description) and hasAnyAncestor(hasTestTag("conversation-row-$id")),
        useUnmergedTree = true,
    )

    private fun assertSignal(tag: String, number: String) {
        composeRule.onNode(hasText(number) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).assertIsDisplayed()
    }

    private fun assertRowsShown(ids: List<String>) = ids.forEach { composeRule.onNodeWithTag("conversation-row-$it").assertIsDisplayed() }

    private fun assertGone(tag: String) =
        assertEquals("$tag is not there", 0, composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size)

    private fun scrollTo(tag: String) {
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag(tag))
        composeRule.onNodeWithTag(tag).assertExists()
    }

    /** The text shows all of its words. */
    private fun assertWhole(value: String, inside: String? = null) {
        val layouts = mutableListOf<TextLayoutResult>()
        text(value, inside).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val isCut = layout.didOverflowHeight || (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
        assertFalse("$value isn't cut", isCut)
    }

    /** Where the drawn line of a button's glyph ends. [end] is on the grid of 24 it is drawn on, [size] how big it is shown. */
    private fun inkEnd(tag: String, end: Float, size: Int): Float {
        val button = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        return (button.left + button.right).value / 2 + (end - GRID / 2) / GRID * size
    }

    private fun left(node: SemanticsNodeInteraction): Dp = node.getUnclippedBoundsInRoot().left

    private fun right(node: SemanticsNodeInteraction): Dp = node.getUnclippedBoundsInRoot().right

    private fun height(tag: String): Dp = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { it.bottom - it.top }

    private companion object {
        const val HALF = 0.5f

        /** Glyphs are drawn on whole dp of their own grid, so they can't do better. */
        const val GLYPH = 0.75f
        const val GRID = 24f

        /** `LineGlyphs.ChevronDown` and `ChevronRight`: their last point and half of the stroke of 2.2. */
        const val CHEVRON_DOWN_END = 19.1f
        const val CHEVRON_RIGHT_END = 16.1f
    }
}
