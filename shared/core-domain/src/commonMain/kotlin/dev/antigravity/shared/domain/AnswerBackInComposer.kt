package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft

/**
 * Puts an answer to a request back into the composer of [cascadeId] when it didn't arrive: the words go under what was
 * typed there since, and their names stay inline in order. A message that is refused comes back by itself, an answer isn't one.
 *
 * @param draftOnScreen what the box holds right now, the saved draft may be older.
 */
public fun AntigravityCoreCoordinator.putAnswerBackInComposer(
    cascadeId: String,
    words: String,
    attachments: List<ComposerAttachmentChip> = emptyList(),
    draftOnScreen: ComposerDraft? = null,
    draftTextOnScreen: String? = null,
) {
    val isOpen = chatStore.isDraftOpen(cascadeId)
    val current = when {
        isOpen && draftOnScreen != null -> draftOnScreen
        isOpen && draftTextOnScreen != null -> {
            val stored = chatStore.draftOf(cascadeId)
            if (stored.plainText == draftTextOnScreen) stored else ComposerDraft.plain(draftTextOnScreen)
        }
        else -> chatStore.draftOf(cascadeId)
    }
    val (restored, aboveAttachments) = current.restoring(
        message = words,
        attachments = attachments,
        known = knownCommands(),
    )
    chatStore.setDraft(cascadeId, restored)
    // Only the open conversation has above-text files in its composer.
    if (isOpen) aboveAttachments.forEach(workspaceStore::addComposerChip)
}
