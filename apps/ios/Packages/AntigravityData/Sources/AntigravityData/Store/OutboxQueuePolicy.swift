import Foundation

/// Which queued messages may go next. Matches KMP `OutboxLook`.
///
/// Messages that were already queued when another one failed wait until the user retries or deletes that one, so
/// the order stays as written. A message written after the failure goes out normally: the user saw the failure.
internal enum OutboxQueuePolicy {
    static func isHeld(_ entry: OutboxEntry, by failed: PersistedFailedSendRecord?) -> Bool {
        guard let failed else { return false }
        return !isSameMessage(entry, as: failed) && entry.createdAt <= failed.failedAt
    }

    static func isSameMessage(_ entry: OutboxEntry, as failed: PersistedFailedSendRecord) -> Bool {
        let id = trimmed(entry.clientMessageId)
        let failedId = trimmed(failed.clientMessageId)
        if !id.isEmpty, !failedId.isEmpty { return id == failedId }
        return (entry.stepIndex ?? 0) == failed.stepIndex && trimmed(entry.messageText) == trimmed(failed.message)
    }

    /// A message may consist of attachments only.
    static func hasContentToSend(_ entry: OutboxEntry) -> Bool {
        entry.kind == .userMessage && (!trimmed(entry.messageText).isEmpty || !entry.attachments.isEmpty)
    }

    /// The first message of every conversation that is free to go. Later ones wait for it.
    static func movable(
        in queue: [OutboxEntry],
        failedSends: [String: PersistedFailedSendRecord],
        migratedDraftIds: [String: String]
    ) -> [OutboxEntry] {
        var seen: Set<String> = []
        return queue.filter { entry in
            let conversation = migratedDraftIds[entry.cascadeId] ?? entry.cascadeId
            guard entry.kind == .userMessage, seen.insert(conversation).inserted else { return false }
            return !isHeld(entry, by: failedSends[conversation])
        }
    }

    /// Finds the bubble of one message. Two messages may have the same text, so text is only the last resort.
    static func bubbleIndex(
        in steps: [CascadeStep],
        clientMessageId: String?,
        stepIndex: Int?,
        message: String
    ) -> Int? {
        let id = trimmed(clientMessageId)
        let bubbles = steps.indices.filter { index in
            let stepId = trimmed(steps[index].clientMessageId)
            return steps[index].type == .userInput && (id.isEmpty || stepId.isEmpty || stepId == id)
        }
        if !id.isEmpty, let match = bubbles.last(where: { steps[$0].clientMessageId == id }) { return match }
        // The host may have a message of its own at this position.
        if let stepIndex, let match = bubbles.last(where: {
            steps[$0].stepIndex == stepIndex && (message.isEmpty || (steps[$0].userInput ?? "").contains(message))
        }) { return match }
        return bubbles.last { steps[$0].userInput == message }
    }

    private static func trimmed(_ text: String?) -> String {
        (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
