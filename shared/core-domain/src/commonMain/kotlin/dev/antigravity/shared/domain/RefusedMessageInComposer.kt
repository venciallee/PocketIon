package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.MissingSkill

/**
 * What you typed is never lost: a message that could not be sent stands in the list with Retry, and its words, names
 * and files are back in the composer. Both are the same message, so sending either one takes the other away.
 */
internal class RefusedMessageInComposer(
    private val chatStore: CascadeChatDomainStore,
    private val workspaceStore: WorkspaceAndAutomationStore,
    private val knownCommands: () -> KnownCommands,
    private val isEditingQueuedMessage: (cascadeId: String) -> Boolean,
) {
    /** The message as it was refused, when exactly its words and files are what would be sent now. */
    fun matching(cascadeId: String, text: String, attachments: List<ComposerAttachmentChip>): FailedSendRequest? =
        refused(cascadeId)?.takeIf { failed ->
            val (expectedDraft, expectedAbove) = restoredFrom(failed)
            val expectedText = expectedDraft.plainText.trim()
            val normalizedText = text.trim()
            (normalizedText == failed.composerText || normalizedText == expectedText) &&
                expectedAbove == attachments.filter { c -> c.isAboveTextAttachment }
        }

    /** Whether the composer of [cascadeId] holds the refused message as it was. */
    fun isUnchanged(cascadeId: String): Boolean {
        return matching(cascadeId, chatStore.draftText(cascadeId), attachments(cascadeId)) != null
    }

    fun putBack(cascadeId: String) {
        val refused = refused(cascadeId) ?: return
        val isOpen = chatStore.isDraftOpen(cascadeId)
        val (restored, above) = restoredFrom(refused)
        // Only the open conversation has files in its composer. Words without their files would be another message.
        if (!isOpen && above.isNotEmpty()) return
        if (!isEmpty(cascadeId, isOpen)) return
        chatStore.setDraft(cascadeId, restored)
        if (isOpen) workspaceStore.setComposerChips(above)
    }

    fun putBackStoppedDraft(
        cascadeId: String,
        message: String,
        attachments: List<ComposerAttachmentChip>,
        draftParts: List<dev.antigravity.shared.model.ComposerDraftPart>,
    ) {
        if (message.isBlank() && attachments.isEmpty() && draftParts.isEmpty()) return
        val isOpen = chatStore.isDraftOpen(cascadeId)
        val above = attachments.filter { it.isAboveTextAttachment }
        val restored = if (draftParts.isNotEmpty()) {
            ComposerDraft.of(draftParts)
        } else {
            ComposerDraft.EMPTY.restoring(
                message = message,
                attachments = attachments,
                known = knownCommands(),
            )
        }
        if (!isOpen && above.isNotEmpty()) return
        if (!isEmpty(cascadeId, isOpen)) return
        chatStore.setDraft(cascadeId, restored)
        if (isOpen) workspaceStore.setComposerChips(above)
    }

    private fun restoredFrom(refused: FailedSendRequest): Pair<ComposerDraft, List<ComposerAttachmentChip>> {
        val aboveOnly = refused.attachments.filter { it.isAboveTextAttachment }
        if (refused.draftParts.isNotEmpty()) {
            return ComposerDraft.of(refused.draftParts) to aboveOnly
        }
        val known = knownCommands().including(MissingSkill.nameIn(refused.errorMessage))
        return ComposerDraft.EMPTY.restoring(
            message = refused.composerText,
            attachments = refused.attachments,
            known = known,
        )
    }

    fun take(cascadeId: String) {
        chatStore.setDraft(cascadeId, ComposerDraft.EMPTY)
        if (chatStore.isDraftOpen(cascadeId)) workspaceStore.clearComposerChips()
    }

    private fun refused(cascadeId: String): FailedSendRequest? =
        chatStore.state.value.lastFailedSendByCascadeId[cascadeId]?.takeUnless { it.isDeliveryOutcomeUnknown }

    private fun attachments(cascadeId: String): List<ComposerAttachmentChip> =
        if (chatStore.isDraftOpen(cascadeId)) workspaceStore.state.value.attachedComposerChips else emptyList()

    private fun isEmpty(cascadeId: String, isOpen: Boolean): Boolean =
        chatStore.draftOf(cascadeId).isBlank &&
            attachments(cascadeId).isEmpty() &&
            !isEditingQueuedMessage(cascadeId)
}
