package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerBoxText

/**
 * Puts an answer to a request back into the composer of [cascadeId] when it didn't arrive: the words go under what was
 * typed there since, and their commands are chips again. A message that is refused comes back by itself, an answer isn't one.
 *
 * @param draftOnScreen what the box holds right now, the saved draft may be older.
 */
public fun AntigravityCoreCoordinator.putAnswerBackInComposer(
    cascadeId: String,
    words: String,
    attachments: List<ComposerAttachmentChip> = emptyList(),
    draftOnScreen: String? = null,
) {
    val chat = chatStore.state.value
    val isOpen = chatStore.isDraftOpen(cascadeId)
    val draft = draftOnScreen.takeIf { isOpen } ?: chatStore.draftText(cascadeId)
    val now = ComposerBoxText.of(draft, chat.pickedCommands(cascadeId))
    val hasCommand = now.picked.isNotEmpty() || (isOpen && !chat.composerWorkflowCommand.isNullOrBlank())
    val box = now.restoring(words, knownCommands(), hasCommand)
    chatStore.setPickedCommands(cascadeId, box.picked)
    chatStore.setDraftText(cascadeId, box.draft())
    // Only the open conversation has files in its composer.
    if (isOpen) attachments.forEach(workspaceStore::addComposerChip)
}
