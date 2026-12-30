package dev.antigravity.android

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CHAT_TOP_STATUS_SLOT_KEY
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.StepPlanItem
import dev.antigravity.shared.model.StepPlanPayload
import dev.antigravity.shared.model.StepPlanStatus
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.protocol.DesktopCompatibilityRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One line for a finished turn's work, and nothing that moves under the reader's eyes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatTurnFoldUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val cid = "cas-turn-fold"
    private val startedAt = System.currentTimeMillis() - 400_000L

    private fun step(index: Int, type: CortexStepType, status: CortexStepStatus = CortexStepStatus.DONE) =
        CascadeStep(cascadeId = cid, stepIndex = index, type = type, status = status, createdAtEpochMs = startedAt)

    private fun user(index: Int, text: String) = step(index, CortexStepType.USER_INPUT).copy(userInput = text)
    private fun say(index: Int, text: String) =
        step(index, CortexStepType.PLANNER_RESPONSE).copy(plannerResponse = PlannerResponsePayload(response = text))
    private fun command(index: Int, line: String, exitCode: Int = 0) = step(index, CortexStepType.RUN_COMMAND).copy(
        runCommand = RunCommandPayload(commandId = "c$index", commandLine = line, cwd = "~", durationMs = 20_000, exitCode = exitCode),
    )

    /** Fills more than a screen. */
    private val earlier = (0 until 12).flatMap { listOf(user(it * 2, "Question $it"), say(it * 2 + 1, "Reply $it.")) }
    private val work = listOf(
        user(24, "Fix the race"),
        say(25, "Looking at the lock order."),
        command(26, "make"),
        command(27, "make lint", exitCode = 1),
        say(28, "Tests pass. Pushing the branch."),
        command(29, "git push"),
    )
    private val answer = say(30, "Fixed, and the branch is up.")

    private fun AntigravityCoreCoordinator.show(steps: List<CascadeStep>, isRunning: Boolean, tasks: Int = 0) {
        conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cid,
            steps = steps,
            runStatus = if (isRunning) "CASCADE_RUN_STATUS_RUNNING" else "CASCADE_RUN_STATUS_IDLE",
        )
        chatStore.applyLiveSteps(cid, steps)
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid,
                title = "Fix limiter race",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = if (isRunning) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                stepCount = steps.size,
                backgroundTaskCount = tasks,
            ),
        )
    }

    private fun open(steps: List<CascadeStep>, isRunning: Boolean, tasks: Int = 0): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.isVerificationMode = false
        coordinator.connectionState.value.activeHost?.let { host ->
            val compatibleHost = host.copy(version = DesktopCompatibilityRange.CURRENT.minSupportedDesktopVersion)
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = compatibleHost,
                knownHosts = listOf(compatibleHost),
                statusText = coordinator.connectionState.value.statusText,
            )
        }
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.show(steps, isRunning, tasks)
        composeRule.setContent {
            AntigravityTheme {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        settle()
        return coordinator
    }

    private fun settle() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.waitForIdle()
    }

    private fun lines() = composeRule.onAllNodes(
        SemanticsMatcher("is a work line") {
            SemanticsProperties.TestTag in it.config &&
                it.config[SemanticsProperties.TestTag].startsWith("row-worked-for-")
        },
        useUnmergedTree = true,
    )

    private fun top(text: String): Dp =
        composeRule.onNodeWithText(text, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot().top

    private fun left(text: String): Dp =
        composeRule.onNodeWithText(text, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot().left

    private fun assertNear(expected: Dp, actual: Dp) =
        assertTrue("expected $expected, was $actual", (expected - actual).value in -1f..1f)

    @Test
    fun aFinishedTurnFoldsIntoOneLineAndTheAnswerDoesNotMove() {
        val coordinator = open(earlier + work + answer, isRunning = true)
        composeRule.onNodeWithText("Tests pass.", substring = true, useUnmergedTree = true).assertIsDisplayed()
        val before = top("Fixed, and the branch")

        composeRule.runOnIdle { coordinator.show(earlier + work + answer, isRunning = false) }
        settle()

        composeRule.onNodeWithText("Tests pass.", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("· 3 commands", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("failed", substring = true, useUnmergedTree = true).assertDoesNotExist()
        assertNear(before, top("Fixed, and the branch"))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun theAnswerDoesNotMoveWhileATaskGoesOn() {
        val coordinator = open(earlier + work + answer, isRunning = true, tasks = 1)
        composeRule.onNodeWithTag("row-background-tasks", useUnmergedTree = true).assertIsDisplayed()
        val before = top("Fixed, and the branch")

        composeRule.runOnIdle { coordinator.show(earlier + work + answer, isRunning = false, tasks = 1) }
        settle()

        composeRule.onNodeWithText("Tests pass.", substring = true, useUnmergedTree = true).assertDoesNotExist()
        assertNear(before, top("Fixed, and the branch"))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun theLineStaysAndItsWorkOpensUnderIt() {
        val coordinator = open(earlier + work + answer, isRunning = false)
        val before = lines()[0].getUnclippedBoundsInRoot().top

        lines()[0].performClick()
        settle()

        assertNear(before, lines()[0].getUnclippedBoundsInRoot().top)
        assertTrue(top("Looking at the lock order.") > before)
        composeRule.onNodeWithText("Looking at the lock order.", useUnmergedTree = true).assertIsDisplayed()
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun aShortConversationSitsOnTheInputBoxAndGrowsUpwards() {
        val coordinator = open(work + answer, isRunning = false)
        assertEquals(1, lines().fetchSemanticsNodes().size)
        lines()[0].assertHeightIsAtLeast(48.dp)
        val line = lines()[0].getUnclippedBoundsInRoot().top
        val answerBefore = top("Fixed, and the branch")
        val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertTrue("the line is at $line of ${screen.bottom}", line > screen.bottom / 2)

        lines()[0].performClick()
        settle()

        // Whole notes, the stretch of two commands as one row, and what failed. All of it is on the screen.
        composeRule.onNodeWithText("Looking at the lock order.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Tests pass. Pushing the branch.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1 failed", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("make lint", substring = true, useUnmergedTree = true).assertDoesNotExist()
        assertNear(answerBefore, top("Fixed, and the branch"))

        composeRule.onNodeWithText("Ran 2 commands", substring = true, useUnmergedTree = true).performClick()
        settle()
        composeRule.onNodeWithText("make lint", substring = true, useUnmergedTree = true).assertIsDisplayed()

        lines()[0].performClick()
        settle()
        assertNear(line, lines()[0].getUnclippedBoundsInRoot().top)
        assertNear(answerBefore, top("Fixed, and the branch"))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun theStatusOfAShortConversationSitsDirectlyAboveTheOldestMessage() {
        val coordinator = open(work + answer, isRunning = false)
        val list = composeRule.onNodeWithTag("chat-steps-list").getUnclippedBoundsInRoot()
        val slot = composeRule.onNodeWithTag(CHAT_TOP_STATUS_SLOT_KEY).getUnclippedBoundsInRoot()
        val oldestTop = top("Fix the race")
        assertTrue("top slot (${slot.top}) should sit below the top bar", slot.top >= list.top + TopBarPolicy.contentTop().dp)
        assertTrue("the messages are not at the input box", oldestTop > list.bottom / 2)
        assertTrue(
            "top slot (${slot.bottom}) should sit directly above oldest message ($oldestTop)",
            oldestTop >= slot.bottom - 1.dp && oldestTop - slot.bottom <= 40.dp,
        )
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun theToDoListIsUnderTheStepsWhileTheTurnRunsAndAfterIt() {
        val plan = StepPlanPayload(
            steps = listOf(
                StepPlanItem("Find the race", StepPlanStatus.DONE),
                StepPlanItem("Add a test", StepPlanStatus.IN_PROGRESS),
            ),
        )
        val steps = listOf(
            user(24, "Fix the race"),
            command(26, "make"),
            step(27, CortexStepType.EPHEMERAL_MESSAGE).copy(stepPlan = plan),
        )
        val coordinator = open(steps, isRunning = true)
        // The running line may name the current item; the finished one is only in the list.
        composeRule.onNodeWithText("Find the race", useUnmergedTree = true).assertDoesNotExist()

        lines()[0].performClick()
        settle()
        composeRule.onNodeWithText("Find the race", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("the list is above the line", top("Find the race") > lines()[0].getUnclippedBoundsInRoot().top)
        val inset = left("Find the race")

        composeRule.runOnIdle { coordinator.show(steps + answer, isRunning = false) }
        settle()
        if (composeRule.onAllNodesWithText("Find the race", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
            lines()[0].performClick()
            settle()
        }
        composeRule.onNodeWithText("Find the race", useUnmergedTree = true).assertIsDisplayed()
        assertNear(inset, left("Find the race"))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun aToDoListWithoutStepsOpensFromTheLiveLineToo() {
        val plan = StepPlanPayload(steps = listOf(StepPlanItem("Find the race", StepPlanStatus.PENDING)))
        val coordinator = open(
            listOf(user(24, "Fix the race"), step(25, CortexStepType.EPHEMERAL_MESSAGE).copy(stepPlan = plan)),
            isRunning = true,
        )
        assertEquals(1, lines().fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Find the race", useUnmergedTree = true).assertDoesNotExist()
        lines()[0].performClick()
        settle()
        composeRule.onNodeWithText("Find the race", useUnmergedTree = true).assertIsDisplayed()
        lines()[0].performClick()
        settle()
        composeRule.onNodeWithText("Find the race", useUnmergedTree = true).assertDoesNotExist()
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun aReaderWhoScrolledUpKeepsWhatTheySee() {
        val coordinator = open(earlier + work + answer, isRunning = true)
        composeRule.onNodeWithTag("chat-steps-list").performTouchInput {
            swipeDown(startY = height * 0.35f, endY = height * 0.50f, durationMillis = 400)
        }
        settle()
        val before = top("Looking at the lock order.")

        composeRule.runOnIdle { coordinator.show(earlier + work + answer, isRunning = false) }
        settle()

        composeRule.onNode(hasText("Tests pass.", substring = true), useUnmergedTree = true).assertExists()
        assertNear(before, top("Looking at the lock order."))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun aTaskThatOutlivesTheTurnIsTheLastLine() {
        val coordinator = open(work + answer, isRunning = false, tasks = 1)
        composeRule.onNodeWithTag("row-background-tasks", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1 task running", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(top("1 task running") > top("Fixed, and the branch"))
        composeRule.onNodeWithTag("row-live-running-turn", useUnmergedTree = true).assertDoesNotExist()
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }
}
