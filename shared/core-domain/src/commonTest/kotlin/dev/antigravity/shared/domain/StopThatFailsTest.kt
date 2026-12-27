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
