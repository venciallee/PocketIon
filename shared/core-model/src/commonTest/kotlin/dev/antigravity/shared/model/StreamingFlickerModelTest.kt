package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamingFlickerModelTest {

    @Test
    fun midTurnFailedRunCommandIsNotTerminalTurnError() {
        val cid = "cas-midturn-failed-cmd"
        val steps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Run the build",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.ERROR,
                runCommand = RunCommandPayload(
                    commandId = "cmd-1",
                    commandLine = "swift test",
                    cwd = "/Users/dev/sample-repo",
                    exitCode = 1,
                ),
            ),
        )

        assertNull(CascadeStep.latestTurnTerminalStatus(steps))
        assertTrue(CascadeStep.endsOnCompletedMidTurnEvidenceStep(steps))
    }

    @Test
    fun genuineErrorMessageStepRemainsTerminalTurnError() {
        val cid = "cas-genuine-error"
        val steps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Run the build",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.ERROR_MESSAGE,
                status = CortexStepStatus.ERROR,
                errorMessage = ErrorMessagePayload(message = "Model request failed"),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.CHECKPOINT,
                status = CortexStepStatus.DONE,
            ),
        )

        assertEquals(CortexStepStatus.ERROR, CascadeStep.latestTurnTerminalStatus(steps))
        assertFalse(CascadeStep.endsOnCompletedMidTurnEvidenceStep(steps))
    }

    @Test
    fun endsOnCompletedMidTurnEvidenceStepDistinguishesToolStepFromTerminalOrWaiting() {
        val cid = "cas-evidence-check"
        val userStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Inspect files",
        )
        val doneTool = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.VIEW_FILE,
            status = CortexStepStatus.DONE,
        )
        val checkpoint = CascadeStep(
            cascadeId = cid,
            stepIndex = 2,
            type = CortexStepType.CHECKPOINT,
            status = CortexStepStatus.DONE,
        )
        assertTrue(CascadeStep.endsOnCompletedMidTurnEvidenceStep(listOf(userStep, doneTool, checkpoint)))

        val doneReply = CascadeStep(
            cascadeId = cid,
            stepIndex = 3,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "All set."),
        )
        assertFalse(CascadeStep.endsOnCompletedMidTurnEvidenceStep(listOf(userStep, doneTool, doneReply)))

        val waitingTool = CascadeStep(
            cascadeId = cid,
            stepIndex = 3,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
        )
        assertFalse(CascadeStep.endsOnCompletedMidTurnEvidenceStep(listOf(userStep, doneTool, waitingTool)))

        val cancelledTool = CascadeStep(
            cascadeId = cid,
            stepIndex = 3,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.CANCELLED,
        )
        assertFalse(CascadeStep.endsOnCompletedMidTurnEvidenceStep(listOf(userStep, cancelledTool)))
    }
}
