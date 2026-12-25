package dev.antigravity.android

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RunCommandPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The reader's place in a chat, through the real screens: chat, changed files, back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatReadingPlaceUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val openings = mutableIntStateOf(0)

    @Test
    fun `coming back from all changes shows the same messages at the same height`() {
        openLongChat()
        scrollUp()
        val before = questionsOnScreen()
        assertFalse("The chat must be scrolled away from its end: $before", LAST_QUESTION in before)

        openAllChangesAndGoBack()

        assertEquals(before, questionsOnScreen())
    }

    @Test
    fun `a chat at its end is still at its end after all changes`() {
        openLongChat()
        val before = questionsOnScreen()
        assertTrue("The chat must open at its end: $before", LAST_QUESTION in before)

        openAllChangesAndGoBack()

        assertEquals(before, questionsOnScreen())
    }

    @Test
    fun `opening the chat from home again starts at its end`() {
        openLongChat()
        val atEnd = questionsOnScreen()
        scrollUp()
        openAllChangesAndGoBack()
        assertFalse(LAST_QUESTION in questionsOnScreen())

        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.waitForIdle()
        openChat()

        assertEquals(atEnd, questionsOnScreen())
    }

    @Test
    fun `work that stayed open for the reader is still open after all changes`() {
        val coordinator = openLongChat(longConversation() + runningWork(), isRunning = true)
        scrollUp(times = 1)
        composeRule.runOnIdle {
            coordinator.show(longConversation() + runningWork() + answerStep(NEXT_STEP + WORK_STEPS, "All done."), isRunning = false)
        }
        composeRule.waitForIdle()
        val before = textsOnScreen(NOTE_PREFIX)
        assertTrue("The work must stay open for a reader who scrolled up", before.isNotEmpty())

        openAllChangesAndGoBack()

        assertEquals(before, textsOnScreen(NOTE_PREFIX))
    }

    private fun openLongChat(
        steps: List<CascadeStep> = longConversation(),
        isRunning: Boolean = false,
    ): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        coordinator.show(steps, isRunning)
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                deepLinkCascadeId = CASCADE_ID,
                deepLinkNavigationNonce = openings.intValue,
            )
        }
        openChat()
        return coordinator
    }

    private fun AntigravityCoreCoordinator.show(steps: List<CascadeStep>, isRunning: Boolean) {
        conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = CASCADE_ID,
            steps = steps,
            runStatus = if (isRunning) "CASCADE_RUN_STATUS_RUNNING" else "CASCADE_RUN_STATUS_IDLE",
        )
        chatStore.applyLiveSteps(CASCADE_ID, steps)
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = CASCADE_ID,
                title = "Fix the clock",
                workspaceUri = "file:///Users/dev/demo",
                status = if (isRunning) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                stepCount = steps.size,
            ),
        )
    }

    private fun openChat() {
        composeRule.runOnIdle { openings.intValue += 1 }
        composeRule.waitUntil(timeoutMillis = 10_000L) { textsOnScreen(ANY_TEXT).isNotEmpty() }
        composeRule.waitForIdle()
    }

    private fun scrollUp(times: Int = 3) {
        repeat(times) {
            composeRule.onNodeWithTag("chat-steps-list").performTouchInput { swipeDown(durationMillis = 600L) }
            composeRule.waitForIdle()
        }
    }

    private fun openAllChangesAndGoBack() {
        listOf("btn-chat-more", "btn-chat-overview", "btn-overview-open-diff-review").forEach { tag ->
            composeRule.onNodeWithTag(tag).performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithTag("chat-steps-list").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-back-diff-review").performClick()
        composeRule.waitForIdle()
    }

    private fun questionsOnScreen(): Map<String, Float> = textsOnScreen(QUESTION_PREFIX)

    /** Each text in the list on screen that has [prefix] in it, with the height it is at. */
    private fun textsOnScreen(prefix: String): Map<String, Float> = composeRule
        .onAllNodes(
            hasText(prefix, substring = true) and hasAnyAncestor(hasTestTag("chat-steps-list")),
            useUnmergedTree = true,
        )
        .fetchSemanticsNodes()
        .filter { it.boundsInRoot.height > 0f }
        .associate { it.config[SemanticsProperties.Text].joinToString { text -> text.text } to it.boundsInRoot.top }

    private fun longConversation(): List<CascadeStep> = (0 until TURNS).flatMap(::turnSteps) + changedFileStep()

    private fun turnSteps(turn: Int): List<CascadeStep> {
        val firstStep = turn * STEPS_PER_TURN
        return listOf(
            questionStep(firstStep, "$QUESTION_PREFIX$turn"),
            answerStep(firstStep + 1, "Answer $turn. " + "The file is changed and the check passes. ".repeat(4 + turn % 3)),
        )
    }

    /** A question and the notes the agent writes while it works on it, two screens of them. */
    private fun runningWork(): List<CascadeStep> =
        listOf(questionStep(NEXT_STEP, "Please check it again")) + (1 until WORK_STEPS).map { index ->
            if (index % 2 == 0) {
                commandStep(NEXT_STEP + index)
            } else {
                answerStep(NEXT_STEP + index, "$NOTE_PREFIX$index. " + "I am looking at the next file now. ".repeat(4))
            }
        }

    private fun questionStep(index: Int, text: String) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = index,
        type = CortexStepType.USER_INPUT,
        status = CortexStepStatus.DONE,
        userInput = text,
    )

    private fun answerStep(index: Int, text: String) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(thinking = "", response = text),
    )

    private fun commandStep(index: Int) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = index,
        type = CortexStepType.RUN_COMMAND,
        status = CortexStepStatus.DONE,
        runCommand = RunCommandPayload(commandId = "c$index", commandLine = "make check-$index", cwd = "/Users/dev/demo", exitCode = 0),
    )

    private fun changedFileStep() = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = TURNS * STEPS_PER_TURN,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.DONE,
        codeAction = CodeActionPayload(
            targetFileUri = "file:///Users/dev/demo/Clock.kt",
            description = "Change the clock",
            additions = 1,
            deletions = 1,
            diffPreviewLines = listOf("@@ -1,1 +1,1 @@", "-val a = 1", "+val a = 2"),
        ),
    )

    private companion object {
        const val CASCADE_ID = "reading-place-chat"
        const val QUESTION_PREFIX = "Question number "
        const val TURNS = 14
        const val STEPS_PER_TURN = 2
        const val NEXT_STEP = TURNS * STEPS_PER_TURN + 1
        const val NOTE_PREFIX = "Note number "
        const val ANY_TEXT = ""
        const val WORK_STEPS = 24
        const val LAST_QUESTION = "$QUESTION_PREFIX${TURNS - 1}"
    }
}
