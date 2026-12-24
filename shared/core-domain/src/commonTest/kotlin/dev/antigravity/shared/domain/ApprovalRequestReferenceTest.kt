package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RunCommandPayload
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A live card compares the id it showed with the id of the request that waits now. */
class ApprovalRequestReferenceTest {

    private fun commandId(
        command: String = "npm test",
        folder: String = "",
        cascadeId: String = "cas-a",
        stepIndex: Int = 12,
    ): String = ApprovalRequestReference.of(
        CascadeStep(
            cascadeId = cascadeId,
            stepIndex = stepIndex,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(commandId = "c", commandLine = command, cwd = folder),
        ),
    ).encoded

    private fun assertSameRequest(first: String, second: String) {
        assertTrue(ApprovalRequestReference.nameSameRequest(first, second))
        assertTrue(ApprovalRequestReference.nameSameRequest(second, first))
    }

    private fun assertOtherRequest(first: String, second: String) {
        assertFalse(ApprovalRequestReference.nameSameRequest(first, second))
        assertFalse(ApprovalRequestReference.nameSameRequest(second, first))
    }

    @Test
    fun anIdWithFewerDetailsNamesTheSameRequest() {
        val fromSummary = commandId(folder = "")
        val fromFullStep = commandId(folder = "/Users/dev/ledger-svc")

        assertNotEquals(fromSummary, fromFullStep)
        assertSameRequest(fromSummary, fromFullStep)
    }

    @Test
    fun anotherCommandAtTheSameStepIsAnotherRequest() {
        assertOtherRequest(commandId(command = "npm test"), commandId(command = "rm -r build"))
    }

    @Test
    fun theSameCommandInAnotherFolderIsAnotherRequest() {
        assertOtherRequest(commandId(folder = "/Users/dev/ledger-svc"), commandId(folder = "/Users/dev/billing-svc"))
    }

    @Test
    fun theSameCommandAtAnotherStepOrInAnotherConversationIsAnotherRequest() {
        assertOtherRequest(commandId(stepIndex = 12), commandId(stepIndex = 15))
        assertOtherRequest(commandId(cascadeId = "cas-a"), commandId(cascadeId = "cas-b"))
    }

    @Test
    fun anUnreadableIdNamesOnlyItself() {
        assertSameRequest("request-a", "request-a")
        assertOtherRequest("request-a", "request-b")
        assertOtherRequest("request-a", commandId())
    }
}
