package dev.antigravity.android

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.QueuedMessageEditOutcome
import dev.antigravity.shared.model.QueuedMessageSlot
import dev.antigravity.shared.model.UnsentQueuedTombstone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android module unit tests covering UE v3 Simple KMP queue in-place editing,
 * ephemeral "Unsent · Re-edit" tombstone lifecycle, and deny-and-send approval recovery.
 */
class UeV3QueueAndApprovalUnitTest {

    @Test
    fun inPlaceQueuedEditPausesDrainPreservesOrderAndEmptySaveUnsends() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-dark-mode-cloud"
            coordinator.chatStore.setActiveCascade(cid)
            val summary = coordinator.syncState.value.summaries.first { it.cascadeId == cid }
            coordinator.conversationSyncStore.upsertSummary(summary.copy(status = CortexStepStatus.DONE))

            val first = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "First follow-up")!!
            val second = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Second follow-up")!!
            val third = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Third follow-up")!!

            // Start editing middle slot -> pauses queue drain while editingQueuedMessageId != null
            assertEquals(second, coordinator.beginEditingQueuedMessage(second.id))
            assertTrue(coordinator.isEditingQueuedMessage(cid))
            assertNull(coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid))

            // Save edited text in place -> preserves exact slot & order
            val updatedOutcome = coordinator.commitEditingQueuedMessage("Second follow-up revised")
            assertTrue(updatedOutcome is QueuedMessageEditOutcome.Updated)
            assertFalse(coordinator.isEditingQueuedMessage(cid))
            assertEquals(
                listOf(first.id, second.id, third.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )
            assertEquals(
                "Second follow-up revised",
                coordinator.orchestrationStore.queuedMessagesFor(cid)[1].text,
            )

            // Empty save converts edited slot into ephemeral unsent tombstone at the same slot
            assertNotNull(coordinator.beginEditingQueuedMessage(second.id))
            val unsentOutcome = coordinator.commitEditingQueuedMessage("   ")
            assertTrue(unsentOutcome is QueuedMessageEditOutcome.Unsent)
            val tombstone = (unsentOutcome as QueuedMessageEditOutcome.Unsent).tombstone
            assertEquals("Second follow-up revised", tombstone.text)

            val slots = coordinator.queuedSlotsFor(cid)
            assertEquals(3, slots.size)
            assertEquals(first.id, (slots[0] as QueuedMessageSlot.Queued).item.id)
            assertEquals(tombstone.id, (slots[1] as QueuedMessageSlot.Unsent).tombstone.id)
            assertEquals(third.id, (slots[2] as QueuedMessageSlot.Queued).item.id)

            // Re-edit appends under existing draft without overwriting it
            coordinator.chatStore.setDraftInputText("Draft in progress")
            assertEquals(tombstone, coordinator.reEditUnsentQueuedMessage(tombstone.id, cid))
            assertEquals(
                "Draft in progress\nSecond follow-up revised",
                coordinator.chatState.value.draftInputText,
            )
            assertTrue(coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty())
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun unsentTombstonesClearWhenTurnEndsAndDenyPendingApprovalSendsReplacementMessage() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-rate-limiter"
            coordinator.chatStore.setActiveCascade(cid)

            val queued = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Temporary queued note")!!
            val tombstone = coordinator.unsendQueuedMessage(queued.id)
            assertNotNull(tombstone)
            assertEquals(1, coordinator.orchestrationStore.unsentTombstonesFor(cid).size)

            // Ending the turn clears ephemeral tombstones
            coordinator.clearUnsentQueuedTombstones(cid)
            assertTrue(coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty())

            // Merge helper keeps clean newline joining
            assertEquals("Hello", UnsentQueuedTombstone.mergeIntoDraft("", "Hello"))
            assertEquals("Line A\nHello", UnsentQueuedTombstone.mergeIntoDraft("Line A", "Hello"))

            // Typing in composer while approval waits denies approval and dispatches the instruction
            val waitingBefore = coordinator.waitingStepForConversation(cid)
            assertNotNull(waitingBefore)
            val sendOutcome = coordinator.denyPendingApprovalAndSendMessage(
                cascadeId = cid,
                message = "Skip load test and run unit tests instead.",
            )
            assertNotNull(sendOutcome)
            val resolvedStep = coordinator.chatState.value.stepsByCascadeId[cid]
                .orEmpty()
                .first { it.stepIndex == waitingBefore!!.stepIndex }
            assertEquals(CortexStepStatus.CANCELLED, resolvedStep.status)
            assertTrue(
                coordinator.chatState.value.stepsByCascadeId[cid]
                    .orEmpty()
                    .any {
                        it.type == CortexStepType.USER_INPUT &&
                            it.userInput?.contains("Skip load test and run unit tests instead.") == true
                    },
            )
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun unsentTombstoneAutoDismissesAfterGraceWindow() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-rate-limiter"
            coordinator.chatStore.setActiveCascade(cid)
            coordinator.unsentTombstoneAutoDismissDelayMs = 40L

            val keep = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Keep active")!!
            val unsent = coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Ephemeral unsend")!!
            val tombstone = coordinator.unsendQueuedMessage(unsent.id)
            assertNotNull(tombstone)
            assertEquals(1, coordinator.orchestrationStore.unsentTombstonesFor(cid).size)

            withContext(Dispatchers.Default) {
                withTimeout(2_000L) {
                    while (coordinator.orchestrationStore.unsentTombstonesFor(cid).isNotEmpty()) {
                        delay(15L)
                    }
                }
            }

            assertTrue(coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty())
            assertEquals(listOf(keep.id), coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id })
        } finally {
            coordinator.close()
        }
    }
}
