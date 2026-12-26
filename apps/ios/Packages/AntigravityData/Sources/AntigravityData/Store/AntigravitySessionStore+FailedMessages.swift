import Foundation

/// When a failed message counts as settled. The shared Kotlin store follows the same rules.
extension AntigravitySessionStore {
    /// What goes out when only chips are in the box.
    internal static func attachmentsOnlyPrompt(_ attachments: [ComposerAttachmentChip]) -> String {
        "Inspect attached context: \(attachments.map(\.label).joined(separator: ", "))"
    }

    /// What the list says about a conversation whose last message wasn't sent.
    internal static func failedSendSubtitle(for error: String?) -> String {
        guard let error, MissingSkill.name(in: error) != nil else { return "Send failed · Tap to retry" }
        return error
    }

    /// Puts the words, the commands and the chips of the message that wasn't sent back into the box, and only then takes
    /// it out of the conversation. When it was the only message of a new conversation, the conversation goes and
    /// everything that was in its box is in the one on Home.
    public func editFailedSend(for cascadeId: String? = nil) {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : activeCascadeId)
        guard let failed = lastFailedSendByCascadeId[cid] else { return }
        // The box may hold a waiting message that is being changed. What was in it before comes back first.
        cancelEditingQueuedMessage()
        let isOnlyChips = failed.message == Self.attachmentsOnlyPrompt(failed.attachments)
        let known = knownCommands.including(MissingSkill.name(in: failed.errorMessage))
        func restore(_ message: String, intoDraft draft: String, onHome: Bool) -> String {
            let now = boxText(of: draft, onHome: onHome)
            let hasCommand = composerWorkflowCommand != nil || !now.picked.isEmpty
            let box = now.restoring(message, known: known, hasCommand: hasCommand)
            setPickedCommands(box.picked, onHome: onHome)
            return box.draft
        }

        let draft = restore(isOnlyChips ? "" : failed.message, intoDraft: composerDraftText, onHome: false)
        composerDraftText = draft
        composerAttachments = failed.attachments.reduce(composerAttachments) { chips, restored in
            chips.contains { Self.isSameThing($0, restored) } ? chips : chips + [restored]
        }
        dismissFailedSend(for: cid)

        guard activeCascadeId.isEmpty else { return }
        homeDraftText = restore(draft, intoDraft: homeDraftText, onHome: true)
        removeDraft(forCascadeId: cid)
        composerDraftText = ""
    }

    private static func isSameThing(_ one: ComposerAttachmentChip, _ other: ComposerAttachmentChip) -> Bool {
        one.id == other.id || (!one.targetUri.isEmpty && one.targetUri == other.targetUri && one.label == other.label)
    }

    /// True while a message is on its way. A message that was not delivered stays visible, but nobody is going to
    /// answer it, so it must not keep the conversation loading.
    internal func isAwaitingUserTurn(for cascadeId: String) -> Bool {
        (pendingOptimisticTurnsByCascadeId[cascadeId] ?? []).contains { !$0.isUndelivered }
    }

    /// Ends the wait for a message that was not delivered. Left as "sending", its bubble would give way to the next
    /// steps of the host, and the conversation would keep loading.
    internal func markUndelivered(clientMessageId: String, in cascadeId: String, as state: SendDeliveryState) {
        guard let turns = pendingOptimisticTurnsByCascadeId[cascadeId],
              turns.contains(where: { $0.clientMessageId == clientMessageId && $0.deliveryState != state }) else { return }
        pendingOptimisticTurnsByCascadeId[cascadeId] = turns.map { turn in
            guard turn.clientMessageId == clientMessageId else { return turn }
            var undelivered = turn
            undelivered.deliveryState = state
            return undelivered
        }
    }

    /// Only these `steps` prove anything: progress on the host may have nothing to do with the failed message.
    internal func isFailedMessageOnHost(_ failed: FailedSendSnapshot, in cascadeId: String, steps: [CascadeStep]) -> Bool {
        isClientMessageConfirmed(failed.clientMessageId, for: cascadeId)
            || isFailedMessage(failed, in: cascadeId, amongHostSteps: steps)
    }

    internal func isFailedMessage(_ failed: FailedSendSnapshot, in cascadeId: String, amongHostSteps steps: [CascadeStep]) -> Bool {
        let ownId = (failed.clientMessageId ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let others = Set(
            (confirmedMessageMappingsByCascadeId[cascadeId] ?? [:])
                .filter { $0.key != ownId }
                .map(\.value.serverStepIndex)
        )
        let candidates = ownId.isEmpty ? steps : steps.filter { step in
            let id = step.clientMessageId ?? ""
            return !others.contains(step.stepIndex) && (id.isEmpty || id == ownId)
        }
        return Self.isFailedSendResolvedByServerSteps(failed: failed, confirmedServerSteps: candidates)
    }

    /// Runs `merge` and tells whether the host turns out to have the failed message. Its bubble is then dropped,
    /// because the message from the host takes its place.
    internal func mergeSettlingFailedSend(
        in cascadeId: String,
        merge: () -> [CascadeStep]
    ) -> (steps: [CascadeStep], isSettled: Bool) {
        let merged = merge()
        guard let failed = lastFailedSendByCascadeId[cascadeId],
              isFailedMessageOnHost(failed, in: cascadeId, steps: confirmedServerSteps(for: cascadeId)) else {
            return (merged, false)
        }
        let pendingBefore = pendingOptimisticTurnsByCascadeId[cascadeId]?.count ?? 0
        prunePendingOptimisticTurn(forCascadeId: cascadeId, matching: failed)
        let hadBubble = (pendingOptimisticTurnsByCascadeId[cascadeId]?.count ?? 0) != pendingBefore
        return (hadBubble ? merge() : merged, true)
    }

    /// The bubble that keeps a failed message visible. Saved without the local mark, it would pass for a message
    /// from the host after the next restart.
    internal static func failedMessageBubble(for failed: FailedSendSnapshot, in cascadeId: String, stepIndex: Int) -> CascadeStep {
        let id = failed.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: .userInput,
            status: .done,
            createdAt: failed.failedAt,
            userInput: failed.message,
            attachedMentions: failed.attachments.map(\.label),
            isQueuedInOutbox: false,
            deliveryStrategy: failed.deliveryStrategy,
            clientMessageId: id.isEmpty ? nil : id,
            localDisplayId: id.isEmpty ? nil : id,
            isOptimisticLocal: true
        )
    }

    /// The check before a retry found the message on the host, so nothing was sent and there is no answer to wait for.
    internal func settleMessageFoundOnHost(clientMessageId: String, in cascadeId: String) {
        optimisticActiveUntilByCascadeId.removeValue(forKey: cascadeId)
        retryingOutboxByCascadeId.removeValue(forKey: cascadeId)
        let pending = (pendingOptimisticTurnsByCascadeId[cascadeId] ?? []).filter { $0.clientMessageId != clientMessageId }
        pendingOptimisticTurnsByCascadeId[cascadeId] = pending.isEmpty ? nil : pending
        if let steps = stepsByCascadeId[cascadeId] {
            let remaining = steps.filter { !($0.isOptimisticLocal && $0.clientMessageId == clientMessageId) }
            if remaining.count != steps.count {
                stepsByCascadeId[cascadeId] = remaining
                let storeRef = projectionStore
                Task { await storeRef.saveProjectedSteps(remaining, for: cascadeId) }
            }
        }
        if activeCascadeId == cascadeId { stepLoadErrorText = nil }
        guard let index = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        summaries[index].status = .done
        summaries[index].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
            status: .unspecified,
            stepCount: summaries[index].stepCount,
            isUnread: summaries[index].isUnread
        )
        scheduleDebouncedHostProjectionPersist(for: summaries[index])
    }

    /// True when `steps` reach from `stepIndex` to their end without a gap, so a message that is not in them is missing.
    internal static func coversEverything(since stepIndex: Int, in steps: [CascadeStep]) -> Bool {
        CascadeStep.coveredStepIntervals(in: steps).max { $0.endIndexExclusive < $1.endIndexExclusive }
            .map { $0.startIndex <= stepIndex } ?? false
    }
}
