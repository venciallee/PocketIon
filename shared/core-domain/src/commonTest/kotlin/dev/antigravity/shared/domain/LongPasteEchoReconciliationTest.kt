package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AttachmentMatchSignature
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.MessageIdentity
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.StepMergeSource
import dev.antigravity.shared.model.UserInputItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LongPasteEchoReconciliationTest {

    private fun buildLongLog(): String =
        (1..25).joinToString("\n") { "2026-12-22T10:00:${it.toString().padStart(2, '0')}Z synthetic worker event $it" }

    @Test
    fun cardPlusWordsReconcilesToSingleMessageForItemsHostAndJoinedTextHost() {
        val longLog = buildLongLog()
        val typedWords = "Find the root cause"
        val chip = ComposerAttachmentChip.pastedText(id = "p-1", text = longLog)
        val assembled = LongText.assemblePrompt(
            typedText = typedWords,
            pastedTexts = listOf(longLog),
        )
        val nonPastedMedia = listOf(chip).mapNotNull { StepMediaAttachment.fromComposerChip(it) }
        assertTrue(nonPastedMedia.isEmpty())

        val optimisticStep = CascadeStep(
            cascadeId = "cas-echo-1",
            stepIndex = 2,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = assembled.fullPromptText,
            userInputItems = assembled.orderedTextItems,
            attachedMedia = nonPastedMedia,
            clientMessageId = "client-long-1",
            isOptimisticLocal = true,
        )
        val pending = PendingMessageRecord(
            identity = MessageIdentity(
                clientMessageId = "client-long-1",
                cascadeId = "cas-echo-1",
                createdAtMs = 1_000L,
                sendSequence = 1L,
                localDisplayId = "local-long-1",
            ),
            baselineMaxStepIndex = 1,
            preExistingUserStepIndices = emptySet(),
            normalizedPrompt = MessageEchoReconciler.normalizePrompt(assembled.fullPromptText),
            attachmentSignature = AttachmentMatchSignature.fromStep(optimisticStep),
            isBrandNewSession = false,
            deliveryState = SendDeliveryState.SENDING,
            step = optimisticStep,
            expiresAtEpochMs = 60_000L,
        )

        // 1. Host returns structured userInputItems
        val serverStepWithItems = CascadeStep(
            cascadeId = "cas-echo-1",
            stepIndex = 2,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = assembled.fullPromptText,
            userInputItems = listOf(
                UserInputItem.text("$longLog\n\n"),
                UserInputItem.text(typedWords),
            ),
        )
        val reconciledWithItems = MessageEchoReconciler.reconcile(
            cascadeId = "cas-echo-1",
            confirmedServerSteps = listOf(serverStepWithItems),
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 2_000L,
        )
        assertEquals(1, reconciledWithItems.presentationSteps.size)
        assertTrue(reconciledWithItems.remainingPending.isEmpty())
        assertTrue("client-long-1" in reconciledWithItems.newlyConfirmedClientMessageIds)

        // 2. Older host returns joined text only (no userInputItems)
        val serverStepJoinedOnly = CascadeStep(
            cascadeId = "cas-echo-1",
            stepIndex = 2,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "$longLog\n$typedWords",
            userInputItems = emptyList(),
        )
        val reconciledJoinedOnly = MessageEchoReconciler.reconcile(
            cascadeId = "cas-echo-1",
            confirmedServerSteps = listOf(serverStepJoinedOnly),
            pendingMessages = listOf(pending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 2_000L,
        )
        assertEquals(1, reconciledJoinedOnly.presentationSteps.size)
        assertTrue(reconciledJoinedOnly.remainingPending.isEmpty())
        assertTrue("client-long-1" in reconciledJoinedOnly.newlyConfirmedClientMessageIds)
    }

    @Test
    fun queuedAndOfflineRestartOutboxCardMessageReconcilesWithoutDuplicates() {
        val longLog = buildLongLog()
        val assembled = LongText.assemblePrompt(typedText = "", pastedTexts = listOf(longLog))
        assertFalse(assembled.fullPromptText.contains("Inspect attached context"))

        val queuedOptimistic = CascadeStep(
            cascadeId = "cas-queue-1",
            stepIndex = 4,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.PENDING,
            userInput = assembled.fullPromptText,
            userInputItems = assembled.orderedTextItems,
            isQueuedInOutbox = true,
            clientMessageId = "client-queued-card",
            isOptimisticLocal = true,
        )
        val queuedPending = PendingMessageRecord(
            identity = MessageIdentity(
                clientMessageId = "client-queued-card",
                cascadeId = "cas-queue-1",
                createdAtMs = 5_000L,
                sendSequence = 2L,
                localDisplayId = "local-queued-card",
            ),
            baselineMaxStepIndex = 3,
            preExistingUserStepIndices = emptySet(),
            normalizedPrompt = MessageEchoReconciler.normalizePrompt(assembled.fullPromptText),
            attachmentSignature = AttachmentMatchSignature.fromStep(queuedOptimistic),
            isBrandNewSession = false,
            deliveryState = SendDeliveryState.PENDING,
            step = queuedOptimistic,
            expiresAtEpochMs = 120_000L,
        )

        // After offline restart and outbox replay, host echoes the single card message
        val confirmedFromHost = CascadeStep(
            cascadeId = "cas-queue-1",
            stepIndex = 4,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = longLog,
            userInputItems = listOf(UserInputItem.text(longLog)),
        )
        val reconciled = MessageEchoReconciler.reconcile(
            cascadeId = "cas-queue-1",
            confirmedServerSteps = listOf(confirmedFromHost),
            pendingMessages = listOf(queuedPending),
            confirmedMappings = emptyMap(),
            source = StepMergeSource.STREAM_DELTA,
            nowMs = 15_000L,
        )
        assertEquals(1, reconciled.presentationSteps.size)
        assertTrue(reconciled.remainingPending.isEmpty())
        assertTrue("client-queued-card" in reconciled.newlyConfirmedClientMessageIds)
    }
}
