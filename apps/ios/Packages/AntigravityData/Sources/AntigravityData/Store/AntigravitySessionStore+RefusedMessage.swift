import Foundation

/// What you typed is never lost: a message that could not be sent stands in the list with Retry, and its words and
/// files are back in the composer. Both are the same message, so sending either one takes the other away.
/// The shared Kotlin store follows the same rules.
extension AntigravitySessionStore {
    /// Whether the composer on screen holds the refused message as it was.
    internal func isInComposer(_ refused: FailedSendSnapshot) -> Bool {
        !refused.isDeliveryOutcomeUnknown
            && isComposerOpen(for: refused.cascadeId)
            && !hasWorkflowInComposer
            && typedInComposer == refused.composerText
            && composerAttachments == refused.attachments
    }

    internal func putBackInComposer(_ refused: FailedSendSnapshot) {
        guard !refused.isDeliveryOutcomeUnknown else { return }
        let known = knownCommands.including(MissingSkill.name(in: refused.errorMessage))
        let box = ComposerBoxText(picked: [], text: "").restoring(refused.composerText, known: known)
        // A chip is followed by a blank, also when nothing comes after it.
        let draft = box.text.isEmpty ? box.draft : refused.composerText
        guard isComposerOpen(for: refused.cascadeId) else {
            // Only the open conversation has files in its composer. Words without their files would be another message.
            if refused.attachments.isEmpty, savedDraft(forCascadeId: refused.cascadeId).isEmpty {
                setPickedCommands(box.picked, forCascadeId: refused.cascadeId)
                saveDraft(draft, forCascadeId: refused.cascadeId)
            }
            return
        }
        guard typedInComposer.isEmpty, composerAttachments.isEmpty, !hasWorkflowInComposer, !isEditingQueuedMessage else { return }
        setPickedCommands(box.picked, onHome: false)
        composerDraftText = draft
        composerAttachments = refused.attachments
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

    private var hasWorkflowInComposer: Bool {
        !(composerWorkflowCommand ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}
