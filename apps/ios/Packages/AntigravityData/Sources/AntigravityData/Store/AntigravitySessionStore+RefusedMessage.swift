import Foundation

/// What you typed is never lost: a message that could not be sent stands in the list with Retry, and its words, names,
/// and files are back in the composer. Both are the same message, so sending either one takes the other away.
/// The shared Kotlin store follows the same rules.
extension AntigravitySessionStore {
    /// Whether the composer on screen holds the refused message as it was.
    internal func isInComposer(_ refused: FailedSendSnapshot) -> Bool {
        guard !refused.isDeliveryOutcomeUnknown, isComposerOpen(for: refused.cascadeId) else { return false }
        let (expectedDraft, expectedAbove) = restoredFrom(refused)
        let expectedText = expectedDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
        return (typedInComposer == refused.composerText || typedInComposer == expectedText)
            && composerAttachments.filter(\.isAboveTextAttachment) == expectedAbove
    }

    internal func putBackInComposer(_ refused: FailedSendSnapshot) {
        guard !refused.isDeliveryOutcomeUnknown else { return }
        let (restored, above) = restoredFrom(refused)
        guard isComposerOpen(for: refused.cascadeId) else {
            // Only the open conversation has files in its composer. Words without their files would be another message.
            if above.isEmpty, savedDraftObject(forCascadeId: refused.cascadeId).isBlank {
                saveDraftObject(restored, forCascadeId: refused.cascadeId)
            }
            return
        }
        guard composerDraft.isBlank, composerAttachments.isEmpty, !isEditingQueuedMessage else { return }
        composerDraft = restored
        composerAttachments = above
    }

    internal func putBackStoppedSendInComposer(
        message: String,
        attachments: [ComposerAttachmentChip],
        draftParts: [ComposerDraftPart],
        for cascadeId: String
    ) {
        let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || !attachments.isEmpty || !draftParts.isEmpty else { return }
        let restored: ComposerDraft
        let above: [ComposerAttachmentChip]
        if !draftParts.isEmpty {
            restored = ComposerDraft(parts: draftParts)
            above = attachments.filter(\.isAboveTextAttachment)
        } else {
            let result = ComposerDraft.empty.restoring(
                message: trimmed,
                attachments: attachments,
                known: knownCommands
            )
            restored = result.draft
            above = result.aboveTextAttachments
        }
        guard isComposerOpen(for: cascadeId) else {
            if above.isEmpty, savedDraftObject(forCascadeId: cascadeId).isBlank {
                saveDraftObject(restored, forCascadeId: cascadeId)
            }
            return
        }
        guard composerDraft.isBlank, composerAttachments.isEmpty, !isEditingQueuedMessage else { return }
        composerDraft = restored
        composerAttachments = above
    }

    private func restoredFrom(_ refused: FailedSendSnapshot) -> (draft: ComposerDraft, aboveTextAttachments: [ComposerAttachmentChip]) {
        let aboveOnly = refused.attachments.filter(\.isAboveTextAttachment)
        if !refused.draftParts.isEmpty {
            return (ComposerDraft(parts: refused.draftParts), aboveOnly)
        }
        let known = knownCommands.including(MissingSkill.name(in: refused.errorMessage))
        return ComposerDraft.empty.restoring(
            message: refused.composerText,
            attachments: refused.attachments,
            known: known
        )
    }

    /// Takes the failed message out of the list, because it is about to be sent again.
    internal func withdrawFailedSend(_ failed: FailedSendSnapshot, for cascadeId: String) {
        lastFailedSendByCascadeId.removeValue(forKey: cascadeId)
        kmpTrackedFailedSendCascadeIds.remove(cascadeId)
        retryingOutboxByCascadeId.removeValue(forKey: cascadeId)
        let storeRef = projectionStore
        Task { await storeRef.removeFailedSend(cascadeId: cascadeId) }
        removeFailedBubble(for: cascadeId, failed)
    }

    private func isComposerOpen(for cascadeId: String) -> Bool {
        pendingDraftConversation == nil && isOpenConversation(cascadeId)
    }

    private var typedInComposer: String {
        composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
