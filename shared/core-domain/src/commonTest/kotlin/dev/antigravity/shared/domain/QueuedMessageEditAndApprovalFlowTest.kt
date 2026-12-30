package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueuedMessageEditAndApprovalFlowTest {

    @Test
    fun inPlaceEditPreservesExactSlotOrderAndPausesDrainUntilCommitOrCancel() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-dark-mode-cloud"
            coordinator.chatStore.setActiveCascade(cid)
            val existingSummary = coordinator.syncState.value.summaries.first { it.cascadeId == cid }
            coordinator.conversationSyncStore.upsertSummary(existingSummary.copy(status = CortexStepStatus.DONE))

            val q1 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "First queued follow-up"))
            val q2 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Second queued follow-up"))
            val q3 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Third queued follow-up"))

            // Begin editing the middle item in place
            val started = coordinator.beginEditingQueuedMessage(q2.id)
            assertEquals(q2, started)
            assertEquals(q2.id, coordinator.orchestrationStore.state.value.editingQueuedMessageId)
            assertTrue(coordinator.isEditingQueuedMessage(cid))

            // While editingQueuedMessageId != null, queue drain is strictly paused
            assertNull(coordinator.orchestrationStore.dequeueNextFollowUp(cid))
            assertNull(coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid))
            assertEquals(
                listOf(q1.id, q2.id, q3.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )

            // Cancel edit leaves original text & order intact and unpauses
            coordinator.cancelEditingQueuedMessage()
            assertNull(coordinator.orchestrationStore.state.value.editingQueuedMessageId)
            assertFalse(coordinator.isEditingQueuedMessage(cid))
            assertEquals("Second queued follow-up", coordinator.orchestrationStore.queuedMessagesFor(cid)[1].text)

            // Edit again and commit updated text -> exact slot & order preserved
            assertNotNull(coordinator.beginEditingQueuedMessage(q2.id))
            val outcome = coordinator.commitEditingQueuedMessage("Second queued follow-up (revised)")
            val updated = assertIs<QueuedMessageEditOutcome.Updated>(outcome)
            assertEquals(q2.id, updated.item.id)
            assertEquals("Second queued follow-up (revised)", updated.item.text)
            assertNull(coordinator.orchestrationStore.state.value.editingQueuedMessageId)
            assertEquals(
                listOf(q1.id, q2.id, q3.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )
            assertEquals(
                listOf("First queued follow-up", "Second queued follow-up (revised)", "Third queued follow-up"),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.text },
            )

            // Queue drain resumes once editing ends
            val flushed = coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid)
            assertNotNull(flushed)
            assertEquals(
                listOf(q2.id, q3.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
            )
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun emptyEditCommitUnsendsIntoEphemeralTombstoneAndPreservesSlotOrder() {
        val store = OrchestrationAndSideChannelStore()
        val cid = "cas-queue-slot-test"

        val q1 = assertNotNull(store.enqueueFollowUp(text = "Rerun at 1000 rps", cascadeId = cid))
        val q2 = assertNotNull(store.enqueueFollowUp(text = "Save the p99 chart", cascadeId = cid))
        val q3 = assertNotNull(store.enqueueFollowUp(text = "Compare against baseline", cascadeId = cid))

        assertNotNull(store.beginEditingQueuedMessage(q2.id))
        val outcome = store.commitEditingQueuedMessage("   ")
        val unsent = assertIs<QueuedMessageEditOutcome.Unsent>(outcome)
        assertNull(store.state.value.editingQueuedMessageId)
        assertEquals("Save the p99 chart", unsent.tombstone.text)
        assertEquals(1, unsent.tombstone.slotIndex)

        // Slot list keeps the tombstone in Q2's exact slot between Q1 and Q3
        val slotsAfterMiddleUnsend = store.queuedSlotsFor(cid)
        assertEquals(3, slotsAfterMiddleUnsend.size)
        assertEquals(q1.id, assertIs<QueuedMessageSlot.Queued>(slotsAfterMiddleUnsend[0]).item.id)
        assertEquals(unsent.tombstone.id, assertIs<QueuedMessageSlot.Unsent>(slotsAfterMiddleUnsend[1]).tombstone.id)
        assertEquals(q3.id, assertIs<QueuedMessageSlot.Queued>(slotsAfterMiddleUnsend[2]).item.id)

        // Direct unsend of Q1 keeps original visual order [T1, T2, Q3]
        val unsentFirst = assertNotNull(store.unsendQueuedMessage(q1.id))
        val slotsAfterFirstUnsend = store.queuedSlotsFor(cid)
        assertEquals(3, slotsAfterFirstUnsend.size)
        assertEquals(unsentFirst.id, assertIs<QueuedMessageSlot.Unsent>(slotsAfterFirstUnsend[0]).tombstone.id)
        assertEquals(unsent.tombstone.id, assertIs<QueuedMessageSlot.Unsent>(slotsAfterFirstUnsend[1]).tombstone.id)
        assertEquals(q3.id, assertIs<QueuedMessageSlot.Queued>(slotsAfterFirstUnsend[2]).item.id)

        // Unsend of Q3 keeps [T1, T2, T3]
        val unsentThird = assertNotNull(store.unsendQueuedMessage(q3.id))
        val allTombstones = store.queuedSlotsFor(cid)
        assertEquals(
            listOf(unsentFirst.id, unsent.tombstone.id, unsentThird.id),
            allTombstones.map { assertIs<QueuedMessageSlot.Unsent>(it).tombstone.id },
        )
    }

    @Test
    fun reEditRestoresUnderExistingDraftAndTurnEndClearsEphemeralTombstones() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-rate-limiter"
            coordinator.chatStore.setActiveCascade(cid)
            val mentionAttachment = ComposerAttachmentChip(
                id = "chip-ratelimit-go",
                kind = ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "ratelimit.go",
                targetUri = "file:///workspace/ratelimit.go",
            )
            val photoAttachment = ComposerAttachmentChip(
                id = "chip-photo",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo.png",
                targetUri = "attachment://photo/chip-photo/photo.png",
            )
            val q1 = assertNotNull(
                coordinator.enqueueFollowUpMessage(
                    cascadeId = cid,
                    text = "Check p99 latency under burst",
                    attachments = listOf(mentionAttachment, photoAttachment),
                ),
            )
            val q2 = assertNotNull(
                coordinator.enqueueFollowUpMessage(
                    cascadeId = cid,
                    text = "Export CSV summary",
                ),
            )

            val tombstone1 = assertNotNull(coordinator.unsendQueuedMessage(q1.id))
            val tombstone2 = assertNotNull(coordinator.unsendQueuedMessage(q2.id))
            assertEquals(2, coordinator.orchestrationStore.unsentTombstonesFor(cid).size)

            // Re-edit appends underneath an existing composer draft instead of overwriting it:
            // inline file mentions come back in the draft, phone media stays in the above-text strip.
            coordinator.chatStore.setDraftInputText("Existing draft note")
            val restored = coordinator.reEditUnsentQueuedMessage(tombstoneId = tombstone1.id, cascadeId = cid)
            assertEquals(tombstone1, restored)
            assertEquals(
                "Existing draft note\nCheck p99 latency under burst @ratelimit.go",
                coordinator.chatState.value.draftInputText,
            )
            assertTrue(coordinator.chatState.value.draft.hasNames)
            assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.any { it.id == photoAttachment.id })
            assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.none { it.id == mentionAttachment.id })
            assertEquals(1, coordinator.orchestrationStore.unsentTombstonesFor(cid).size)
            assertEquals(tombstone2.id, coordinator.orchestrationStore.unsentTombstonesFor(cid).first().id)

            // Cancelling / ending the turn clears remaining ephemeral unsent tombstones
            coordinator.cancelActiveTurn(cascadeId = cid)
            assertTrue(coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty())

            // Merge helper edge cases
            assertEquals("Restored", UnsentQueuedTombstone.mergeIntoDraft("", "Restored"))
            assertEquals("Line 1\nRestored", UnsentQueuedTombstone.mergeIntoDraft("Line 1\n", "Restored"))
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun denyPendingApprovalAndSendMessageRejectsApprovalAndDispatchesInstruction() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-rate-limiter"
            coordinator.chatStore.setActiveCascade(cid)
            val pendingBefore = coordinator.waitingStepForConversation(cid)
            assertNotNull(pendingBefore)
            assertTrue(pendingBefore.isWaitingForUser)

            val outcome = coordinator.denyPendingApprovalAndSendMessage(
                cascadeId = cid,
                message = "Run the load test at 500 rps instead of 2000 rps.",
            )
            assertNotNull(outcome)

            // Pending approval was rejected (CANCELLED) and no longer waiting
            val updatedWaitingStep = coordinator.chatState.value.stepsByCascadeId[cid]
                .orEmpty()
                .first { it.stepIndex == pendingBefore.stepIndex }
            assertEquals(CortexStepStatus.CANCELLED, updatedWaitingStep.status)
            assertFalse(updatedWaitingStep.isWaitingForUser)

            // Replacement user instruction was appended to the conversation
            val userSteps = coordinator.chatState.value.stepsByCascadeId[cid]
                .orEmpty()
                .filter { it.type == CortexStepType.USER_INPUT }
            assertTrue(
                userSteps.any { it.userInput?.contains("500 rps instead of 2000 rps") == true },
            )
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun steerAllQueuedMessagesDispatchesInOrderAndPausesWhileEditing() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-dark-mode-cloud"
            coordinator.chatStore.setActiveCascade(cid)
            val q1 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "First steer item"))
            val q2 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Second steer item"))
            val q3 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Will be unsent"))
            assertNotNull(coordinator.unsendQueuedMessage(q3.id))

            // Editing pauses steerAllQueuedMessages
            assertNotNull(coordinator.beginEditingQueuedMessage(q1.id))
            assertTrue(coordinator.steerAllQueuedMessages(cascadeId = cid).isEmpty())
            assertEquals(2, coordinator.orchestrationStore.queuedMessagesFor(cid).size)

            // Cancel edit -> steerAllQueuedMessages drains both in order and clears tombstones
            coordinator.cancelEditingQueuedMessage()
            val outcomes = coordinator.steerAllQueuedMessages(cascadeId = cid)
            assertEquals(2, outcomes.size)
            assertTrue(coordinator.orchestrationStore.queuedMessagesFor(cid).isEmpty())
            assertTrue(coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty())

            val sentTexts = coordinator.chatState.value.stepsByCascadeId[cid]
                .orEmpty()
                .filter { it.type == CortexStepType.USER_INPUT }
                .mapNotNull { it.userInput }
            val idx1 = sentTexts.indexOfLast { it == "First steer item" }
            val idx2 = sentTexts.indexOfLast { it == "Second steer item" }
            assertTrue(idx1 >= 0 && idx2 > idx1, "Expected FIFO steer order, got $sentTexts")
            assertEquals(q1.text, sentTexts[idx1])
            assertEquals(q2.text, sentTexts[idx2])
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun testQueuedFollowUpsQueuedTogetherNeverShareAnId() {
        val store = OrchestrationAndSideChannelStore()
        // Many of these land in the same millisecond, where a random 3-digit suffix alone
        // collides often; more than 900 also needs the fallback suffix to terminate.
        val items = (1..1200).map { n ->
            assertNotNull(store.enqueueFollowUp(text = "Follow-up $n", cascadeId = "cas-ids"))
        }
        assertEquals(items.size, items.map { it.id }.toSet().size)
        assertEquals(items.map { it.id }, store.queuedMessagesFor("cas-ids").map { it.id })
    }

    @Test
    fun unsentTombstoneAutoDismissesAfterGraceWindowWhileLeavingActiveQueueIntact() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val cid = "cas-rate-limiter"
            coordinator.chatStore.setActiveCascade(cid)
            coordinator.unsentTombstoneAutoDismissDelayMs = 40L

            val q1 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Keep queued"))
            val q2 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Direct unsend"))
            val q3 = assertNotNull(coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "Empty edit unsend"))

            val t2 = assertNotNull(coordinator.unsendQueuedMessage(q2.id))
            assertNotNull(coordinator.beginEditingQueuedMessage(q3.id))
            val t3Outcome = assertIs<QueuedMessageEditOutcome.Unsent>(coordinator.commitEditingQueuedMessage("   "))

            assertEquals(
                listOf(t2.id, t3Outcome.tombstone.id),
                coordinator.orchestrationStore.unsentTombstonesFor(cid).map { it.id },
            )

            withContext(Dispatchers.Default) {
                withTimeout(2_000L) {
                    while (coordinator.orchestrationStore.unsentTombstonesFor(cid).isNotEmpty()) {
                        delay(15L)
                    }
                }
            }

            assertTrue(
                coordinator.orchestrationStore.unsentTombstonesFor(cid).isEmpty(),
                "Unsent tombstones must auto-dismiss after the grace window",
            )
            assertEquals(
                listOf(q1.id),
                coordinator.orchestrationStore.queuedMessagesFor(cid).map { it.id },
                "Auto-dismissing tombstones must never affect active queued messages",
            )
        } finally {
            coordinator.close()
        }
    }
}
