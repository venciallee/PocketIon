package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerBoxText
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.MissingSkill

/**
 * What you typed is never lost: a message that could not be sent stands in the list with Retry, and its words and
 * files are back in the composer. Both are the same message, so sending either one takes the other away.
 */
internal class RefusedMessageInComposer(
    private val chatStore: CascadeChatDomainStore,
    private val workspaceStore: WorkspaceAndAutomationStore,
    private val knownCommands: () -> KnownCommands,
    private val isEditingQueuedMessage: (cascadeId: String) -> Boolean,
) {
    /** The message as it was refused, when exactly its words and files are what would be sent now. */
    fun matching(cascadeId: String, text: String, attachments: List<ComposerAttachmentChip>): FailedSendRequest? =
        refused(cascadeId)?.takeIf { it.composerText == text.trim() && it.attachments == attachments }

    /** Whether the composer of [cascadeId] holds the refused message as it was. */
    fun isUnchanged(cascadeId: String): Boolean {
        if (chatStore.isDraftOpen(cascadeId) && !chatStore.state.value.composerWorkflowCommand.isNullOrBlank()) return false
        return matching(cascadeId, chatStore.draftText(cascadeId), attachments(cascadeId)) != null
    }

    fun putBack(cascadeId: String) {
        val refused = refused(cascadeId) ?: return
        val isOpen = chatStore.isDraftOpen(cascadeId)
        // Only the open conversation has files in its composer. Words without their files would be another message.
        if (!isOpen && refused.attachments.isNotEmpty()) return
        if (!isEmpty(cascadeId, isOpen)) return
        val known = knownCommands().including(MissingSkill.nameIn(refused.errorMessage))
        val box = ComposerBoxText(picked = emptyList(), text = "").restoring(refused.composerText, known)
        chatStore.setPickedCommands(cascadeId, box.picked)
        // A chip is followed by a blank, also when nothing comes after it.
        chatStore.setDraftText(cascadeId, if (box.text.isEmpty()) box.draft() else refused.composerText)
        if (isOpen) workspaceStore.setComposerChips(refused.attachments)
    }

    fun take(cascadeId: String) {
        chatStore.setDraftText(cascadeId, "")
        if (chatStore.isDraftOpen(cascadeId)) workspaceStore.clearComposerChips()
    }

    private fun refused(cascadeId: String): FailedSendRequest? =
        chatStore.state.value.lastFailedSendByCascadeId[cascadeId]?.takeUnless { it.isDeliveryOutcomeUnknown }

    private fun attachments(cascadeId: String): List<ComposerAttachmentChip> =
        if (chatStore.isDraftOpen(cascadeId)) workspaceStore.state.value.attachedComposerChips else emptyList()

    private fun isEmpty(cascadeId: String, isOpen: Boolean): Boolean =
        chatStore.draftText(cascadeId).isBlank() &&
            attachments(cascadeId).isEmpty() &&
            !isEditingQueuedMessage(cascadeId) &&
            !(isOpen && !chatStore.state.value.composerWorkflowCommand.isNullOrBlank())
}
