package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonPopupSpec
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.automations.AutomationEditScreen
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.ApprovalCommandDetailBottomSheet
import dev.antigravity.android.ui.chat.ChatLocationSheet
import dev.antigravity.android.ui.chat.ConversationActivitySheet
import dev.antigravity.android.ui.chat.DesktopCompatUpdateGuideSheet
import dev.antigravity.android.ui.chat.PermissionsPresetOverlayScreen
import dev.antigravity.android.ui.chat.ReplyQuoteSheet
import dev.antigravity.android.ui.chat.SideQuestionBottomSheet
import dev.antigravity.android.ui.chat.sampleCommand
import dev.antigravity.android.ui.chat.sampleLocation
import dev.antigravity.android.ui.chat.seedSampleSwarm
import dev.antigravity.android.ui.chat.seedSampleTasks
import dev.antigravity.android.ui.feedback.FeedbackIssueSheet
import dev.antigravity.android.ui.feedback.samplePhone
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.ConversationContextSheetScreen
import dev.antigravity.android.ui.home.DisplayOptionsSheet
import dev.antigravity.android.ui.pairing.LicenseSheet
import dev.antigravity.android.ui.pairing.RatePocketIonSheet
import dev.antigravity.android.ui.pairing.UpdateAvailableSheet
import dev.antigravity.android.ui.projects.CreateProjectScreen
import dev.antigravity.android.ui.review.ArtifactsSheet
import dev.antigravity.android.ui.review.GoToFileSheet
import dev.antigravity.android.ui.review.SingleFileDiffSheet
import dev.antigravity.android.ui.review.sampleDiffs
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppUpdateCheckResult
import dev.antigravity.shared.model.AppUpdateStatus
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.PocketIonLicenseCatalog
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopCompatibilityRange
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal class SheetUnderTest(
    val name: String,
    val kind: SheetKind,
    /** A sheet that had a name for its list before keeps it. */
    val listTag: String = "sheet-list",
    /** More rows than half the screen has room for. A shorter list is as high as its rows and has nowhere to go. */
    val isLong: Boolean = kind == SheetKind.List,
    /** Has boxes to measure. Without there is only the frame. */
    val hasBoxes: Boolean = true,
    /** Its text starts behind line numbers. */
    val isCode: Boolean = false,
    /** What is tapped first, on the page the sheet belongs to or in the sheet. */
    val opens: String? = null,
    /** A page inside a sheet, which is full for it. */
    val isPage: Boolean = false,
    /** Its action is the one filled button, Create for example. */
    val hasFilledAction: Boolean = false,
    val content: @Composable (onDismiss: () -> Unit) -> Unit,
) {
    override fun toString(): String = name
}

/** Every sheet that is built from PocketIonModalSheet. Add yours, and it is measured like the others. */
internal val sheetsUnderTest: List<SheetUnderTest> = listOf(
    SheetUnderTest("artifacts", SheetKind.List) { ArtifactsSheet(coordinator = rememberDemo(), onDismiss = it) },
    SheetUnderTest("background-tasks", SheetKind.List, isLong = false) {
        ConversationActivitySheet(coordinator = rememberDemo(AntigravityCoreCoordinator::seedSampleTasks), onDismiss = it)
    },
    SheetUnderTest("search", SheetKind.List) { SampleSearchSheet(onDismiss = it, hasMany = true) },
    SheetUnderTest("branch", SheetKind.List, listTag = "branch-picker-list") { SamplePickSheet(AndroidShowcaseScene.PICK_BRANCH) },
    SheetUnderTest("project", SheetKind.List) { SamplePickSheet(AndroidShowcaseScene.PICK_PROJECT) },
    SheetUnderTest("model", SheetKind.List) { SamplePickSheet(AndroidShowcaseScene.PICK_MODEL) },
    SheetUnderTest("one-task", SheetKind.List, opens = "activity-task-row-bg-race", isPage = true) {
        ConversationActivitySheet(coordinator = rememberDemo(AntigravityCoreCoordinator::seedSampleTasks), onDismiss = it)
    },
    SheetUnderTest("one-agent", SheetKind.List, opens = "swarm-member-Lead", isPage = true) {
        ConversationActivitySheet(
            coordinator = rememberDemo(AntigravityCoreCoordinator::seedSampleSwarm),
            onDismiss = it,
            initialTab = ConversationActivityTab.SWARM,
        )
    },
    SheetUnderTest("go-to-file", SheetKind.List, isLong = false) {
        GoToFileSheet(diffs = sampleDiffs, onSelect = {}, onDismiss = it)
    },
    SheetUnderTest("where-it-runs", SheetKind.Short) {
        ChatLocationSheet(coordinator = rememberDemo(), location = sampleLocation(), onReconnect = {}, onDismiss = it)
    },
    SheetUnderTest("add-context", SheetKind.Short) {
        AddContextSheetScreen(coordinator = rememberDemo(), onDismiss = it)
    },
    SheetUnderTest("permissions", SheetKind.Short) {
        PermissionsPresetOverlayScreen(coordinator = rememberDemo(), onDismiss = it)
    },
    SheetUnderTest("display-options", SheetKind.Short) { DisplayOptionsSheet(coordinator = rememberDemo(), onDismiss = it) },
    SheetUnderTest("conversation", SheetKind.Short) { ConversationContextSheetScreen(coordinator = rememberDemo(), onDismiss = it) },
    SheetUnderTest("needs-you", SheetKind.List, opens = "home-needs-approval-overflow") { HomeWith(CortexStepStatus.WAITING) },
    SheetUnderTest("unread", SheetKind.List, opens = "home-unread-overflow") { HomeWith(CortexStepStatus.DONE) },
    SheetUnderTest("running", SheetKind.List, opens = "home-running-overflow") { HomeWith(CortexStepStatus.IN_PROGRESS) },
    SheetUnderTest("side-question", SheetKind.List, isLong = false, hasBoxes = false) {
        SideQuestionBottomSheet(coordinator = rememberDemo(), onDismiss = it)
    },
    SheetUnderTest("reply-quote", SheetKind.List, isLong = false, hasBoxes = false) {
        ReplyQuoteSheet(
            replyText = "Each tenant owns an isolated token bucket.",
            onQuote = {},
            onDismiss = it,
        )
    },
    SheetUnderTest("app-update", SheetKind.List, isLong = false) {
        UpdateAvailableSheet(sampleUpdate, AppDistributionChannel.ANDROID_GITHUB_APK, onDismiss = it)
    },
    SheetUnderTest("licence", SheetKind.List) { LicenseSheet(PocketIonLicenseCatalog.allNotices.first(), onDismiss = it) },
    SheetUnderTest("how-to-update", SheetKind.Short) { SampleUpdateGuide(onDismiss = it) },
    SheetUnderTest("rate", SheetKind.Short, hasBoxes = false) { RatePocketIonSheet(onDismiss = it) },
    SheetUnderTest("one-file", SheetKind.Form, isCode = true) {
        val file = sampleDiffs.first().filePath
        SingleFileDiffSheet(rememberDemo { showSampleDiffs() }, filePath = file, onDismiss = it, onOpenFullReview = null)
    },
    SheetUnderTest("edit-automation", SheetKind.Form, hasBoxes = false) {
        AutomationEditScreen(coordinator = rememberDemo(), onDismiss = it)
    },
    SheetUnderTest("command", SheetKind.Form) { ApprovalCommandDetailBottomSheet(preview = sampleCommand, onDismiss = it) },
    SheetUnderTest("new-project", SheetKind.Form) { CreateProjectScreen(coordinator = rememberDemo(), onDismiss = it) },
    SheetUnderTest("feedback", SheetKind.Form) { FeedbackIssueSheet(environment = samplePhone, onDismiss = it) },
    SheetUnderTest("sample-list", SheetKind.List) { SampleBranchesSheet(onDismiss = it) },
    SheetUnderTest("sample-short", SheetKind.Short) { SamplePermissionsSheet(onDismiss = it, onBack = {}) },
    SheetUnderTest("sample-runs", SheetKind.List, isLong = false) { SampleRunsSheet(onDismiss = it) },
    SheetUnderTest("sample-form", SheetKind.Form, hasFilledAction = true) { SampleFormSheet(onDismiss = it) },
)

@Composable
private fun rememberDemo(prepare: AntigravityCoreCoordinator.() -> Unit = {}): AntigravityCoreCoordinator =
    remember { AntigravityCoreCoordinator.createEsddVerificationCoordinator().apply(prepare) }

private fun AntigravityCoreCoordinator.showSampleDiffs() = reviewStore.seedFixture(
    artifacts = emptyList(),
    planChanges = emptyList(),
    planComments = emptyList(),
    diffs = sampleDiffs,
)

private val sampleUpdate = AppUpdateCheckResult(
    status = AppUpdateStatus.UPDATE_AVAILABLE,
    currentVersion = "0.9.0",
    latestVersion = "0.10.0",
    releaseHighlights = listOf("Background tasks have a page of their own.", "Artifacts open faster."),
)

@Composable
private fun SampleUpdateGuide(onDismiss: () -> Unit) = DesktopCompatUpdateGuideSheet(
    assessment = DesktopCompatibilityAssessment(
        action = DesktopCompatibilityAction.RequireDesktopUpgrade(serverVersion = "2.30.0", minRequiredVersion = "2.34.0"),
        serverVersion = "2.30.0",
        range = DesktopCompatibilityRange(minSupportedDesktopVersion = "2.34.0"),
        dismissKey = null,
    ),
    hostName = "MacBook Pro",
    appVersion = "0.9.0",
    lang = AppLanguage.ENGLISH,
    onRetryCheck = {},
    onDismiss = onDismiss,
)

/** Home with more conversations than it has room for. The rest is in a sheet. */
@Composable
private fun HomeWith(status: CortexStepStatus) = AgentsHomeScreen(
    coordinator = rememberDemo { showConversations(status) },
    onOpenSidebar = {},
    onOpenConversation = {},
)

private fun AntigravityCoreCoordinator.showConversations(status: CortexStepStatus) = conversationSyncStore.seedFixtureData(
    workspaces = emptyList(),
    projects = emptyList(),
    summaries = (1..12).map { number ->
        CascadeSummary(
            cascadeId = "cas-$number",
            title = "Conversation $number",
            projectSlug = "ledger-svc",
            workspaceUri = "file:///Users/dev/code/ledger-svc",
            status = status,
            stepCount = 1,
            isUnread = status == CortexStepStatus.DONE,
            updatedAtEpochMs = number * 1_000L,
        )
    },
)

/** Where things are in every sheet, whatever it is about. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PocketIonSheetFrameTest(private val name: String) {

    @get:Rule
    val composeRule = createComposeRule()

    private val sheet = sheetsUnderTest.first { it.name == name }

    @After
    fun resetTheNumber() {
        PocketIonPopupSpec.edge = UeSpec.Distance.EDGE.dp
    }

    private fun open() {
        composeRule.setContent { AntigravityTheme(darkTheme = true) { sheet.content {} } }
        composeRule.waitForIdle()
        sheet.opens?.let {
            composeRule.onNodeWithTag(it).performClick()
            composeRule.waitForIdle()
        }
    }

    private fun top(): Dp = composeRule.onNodeWithTag("sheet-handle", useUnmergedTree = true).getUnclippedBoundsInRoot().top

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$name: $what should be $expected", expected.value, actual.value, 0.6f)

    private fun assertBoxesAt(edge: Dp) {
        val boxes = composeRule.onAllNodesWithTag("sheet-section-box", useUnmergedTree = true)
        val count = boxes.fetchSemanticsNodes().size
        assertTrue("$name has no box", count > 0)
        repeat(count) { index ->
            val box = boxes[index].getUnclippedBoundsInRoot()
            assertDp(edge, box.left, "start of box $index")
            assertDp(ScreenWidth - edge, box.right, "end of box $index")
        }
    }

    @Test
    fun `boxes are 16 from the sheet`() {
        assumeTrue(sheet.hasBoxes)
        open()
        assertBoxesAt(16.dp)
    }

    @Test
    fun `text in a box starts at 32, or at 88 after an icon`() {
        assumeTrue(sheet.hasBoxes && !sheet.isCode)
        open()
        val density = composeRule.density.density
        val boxes = composeRule.onAllNodesWithTag("sheet-section-box", useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("$name has no box", boxes.isNotEmpty())
        boxes.forEachIndexed { index, box ->
            // A row that is read as one has no text of its own.
            val start = (box.texts().minOfOrNull { it.positionInRoot.x } ?: return@forEachIndexed) / density
            assertTrue("$name: the text of box $index starts at $start", listOf(32f, 88f).any { abs(start - it) < 0.6f })
        }
    }

    private fun SemanticsNode.texts(): List<SemanticsNode> {
        val isText = SemanticsProperties.Text in config || SemanticsProperties.EditableText in config
        return (if (isText) listOf(this) else emptyList()) + children.flatMap { it.texts() }
    }

    @Test
    fun `one number moves the boxes of every sheet`() {
        assumeTrue(sheet.hasBoxes)
        PocketIonPopupSpec.edge = 24.dp
        open()
        assertBoxesAt(24.dp)
    }

    @Test
    fun `buttons in the header are 48, and the filled one of a form 40 with the touch of 48`() {
        open()
        listOf("btn-sheet-back", "btn-activity-back", "btn-sheet-action", "btn-refresh-models", "btn-sheet-search-clear").forEach { tag ->
            val buttons = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true)
            repeat(buttons.fetchSemanticsNodes().size) { index ->
                val button = buttons[index].getUnclippedBoundsInRoot()
                val isFilled = tag == "btn-sheet-action" && sheet.hasFilledAction
                assertDp(if (isFilled) 40.dp else 48.dp, button.bottom - button.top, "height of $tag")
                buttons[index].assertTouchHeightIsEqualTo(48.dp)
                assertTrue("$name: $tag is narrower than 48", button.right - button.left >= 47.5.dp)
            }
        }
    }

    @Test
    fun `a list opens at half and is full once it is scrolled`() {
        assumeTrue(sheet.kind == SheetKind.List && !sheet.isPage)
        open()
        val opened = top()
        assertTrue("$name opens at $opened, higher than half", opened >= ScreenHeight / 2 - 1.dp)
        assumeTrue(sheet.isLong)
        composeRule.onNodeWithTag(sheet.listTag).performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertTrue("$name is at ${top()} after a scroll", top() <= FullTop)
    }

    @Test
    fun `only a form has no handle`() {
        open()
        val handles = composeRule.onAllNodesWithTag("sheet-handle", useUnmergedTree = true).fetchSemanticsNodes().size
        assertEquals(name, if (sheet.kind == SheetKind.Form) 0 else 1, handles)
    }

    companion object {
        val ScreenWidth = 412.dp
        val ScreenHeight = 915.dp

        /** Under the status bar, whatever its height is here. */
        val FullTop = 56.dp

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun sheets(): List<Array<Any>> = sheetsUnderTest.map { arrayOf(it.name) }
    }
}
