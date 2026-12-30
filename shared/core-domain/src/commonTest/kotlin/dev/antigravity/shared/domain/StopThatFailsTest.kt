package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** Stop is there at once. When the computer doesn't take it, the turn goes on, and so it does on the phone. */
class StopThatFailsTest {
    @Test
    fun aStopTheComputerRefusesIsTakenBackAndSaid() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            coordinator.showARunningTurn()
            mac.refuses.value = "CancelCascadeInvocation"
            coordinator.stopConversation(CONVERSATION, DEMO_MAC)

            assertEquals(CortexStepStatus.IN_PROGRESS, coordinator.commandStatus())
            assertFalse(coordinator.isTurnManuallyCancelled(CONVERSATION))
            val said = assertNotNull(coordinator.currentActionFeedback.value).textEn
            assertTrue(said.startsWith("Couldn’t stop the conversation"), said)
        }
    }

    @Test
    fun aStopThatWorksSaysNothing() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = coordinatorFor(DemoMac())
            coordinator.showARunningTurn()
            coordinator.stopConversation(CONVERSATION, DEMO_MAC)

            assertEquals(CortexStepStatus.CANCELLED, coordinator.commandStatus())
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun aMessageWrittenOnTheComputerAfterStopBeginsAnotherTurn() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = coordinatorFor(DemoMac())
            coordinator.showARunningTurn()
            fun show(vararg types: CortexStepType) = coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(
                    CONVERSATION to types.mapIndexed { i, type -> CascadeStep(CONVERSATION, i, type, CortexStepStatus.WAITING) },
                ),
                questions = emptyList(),
            )
            show(CortexStepType.USER_INPUT, CortexStepType.RUN_COMMAND)
            coordinator.stopConversation(CONVERSATION, DEMO_MAC)
            show(CortexStepType.USER_INPUT, CortexStepType.RUN_COMMAND, CortexStepType.RUN_COMMAND)
            assertTrue(coordinator.isTurnManuallyCancelled(CONVERSATION), "the stopped turn still asks")

            show(CortexStepType.USER_INPUT, CortexStepType.RUN_COMMAND, CortexStepType.USER_INPUT, CortexStepType.RUN_COMMAND)
            assertFalse(coordinator.isTurnManuallyCancelled(CONVERSATION))
        }
    }

    @Test
    fun idleStepSyncPreservesCancelledSummaryWhenUserTurnHasNoReply() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = coordinatorFor(DemoMac())
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = CONVERSATION,
                    title = "Cancelled turn",
                    status = CortexStepStatus.CANCELLED,
                    workspaceUri = "file:///Users/dev/demo",
                    stepCount = 2,
                    originInstanceUuid = DEMO_MAC,
                    originHostName = "demo-mac",
                ),
            )
            val steps = listOf(
                CascadeStep(
                    cascadeId = CONVERSATION,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Review this change?",
                ),
                CascadeStep(
                    cascadeId = CONVERSATION,
                    stepIndex = 1,
                    type = CortexStepType.EPHEMERAL_MESSAGE,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
                ),
            )
            coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = CONVERSATION,
                steps = steps,
                totalLengthHint = 2,
                runStatus = "CASCADE_RUN_STATUS_IDLE",
            )
            assertEquals(
                CortexStepStatus.CANCELLED,
                coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == CONVERSATION }.status,
            )

            // Once a real assistant reply finishes, IDLE transitions cleanly to DONE.
            val answered = steps + CascadeStep(
                cascadeId = CONVERSATION,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Looks good to merge."),
            )
            coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = CONVERSATION,
                steps = answered,
                totalLengthHint = 3,
                runStatus = "CASCADE_RUN_STATUS_IDLE",
            )
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == CONVERSATION }.status,
            )
        }
    }

    private fun AntigravityCoreCoordinator.showARunningTurn() {
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = CONVERSATION,
                title = "Session cache",
                status = CortexStepStatus.IN_PROGRESS,
                workspaceUri = "file:///Users/dev/demo",
                stepCount = 1,
                originInstanceUuid = DEMO_MAC,
                originHostName = "demo-mac",
            ),
        )
        val command = CascadeStep(CONVERSATION, 0, CortexStepType.RUN_COMMAND, CortexStepStatus.IN_PROGRESS)
        chatStore.seedFixtureSteps(stepsByCascade = mapOf(CONVERSATION to listOf(command)), questions = emptyList())
    }

    private fun AntigravityCoreCoordinator.commandStatus(): CortexStepStatus? =
        chatStore.state.value.stepsByCascadeId[CONVERSATION]?.singleOrNull()?.status

    private companion object {
        const val CONVERSATION = "cas-stopped"
    }
}
