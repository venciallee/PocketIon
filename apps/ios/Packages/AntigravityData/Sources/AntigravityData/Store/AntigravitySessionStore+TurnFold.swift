import Foundation

/// Folding finished turns of the open conversation into one line of work plus the answer (`v2-ds-chat-type`).
///
/// `displayItems` stays the plain projection every policy reads (completeness, paging, active-turn helpers).
/// `timelineDisplayItems` is what the chat timeline draws: the same items through `TurnFoldPolicy.fold`, made off the main
/// actor together with the projection and kept until the items or the fold state change.
extension AntigravitySessionStore {
    /// Display items of the open conversation with finished turns folded. O(1) unless something changed.
    public var timelineDisplayItems: [CascadeDisplayItem] {
        let items = displayItems
        guard !items.isEmpty else { return items }
        let cid = activeCascadeId
        trackOpenTurn(of: cid)
        if turnFoldTracker.isTurnRunning {
            // Ends in the same update that ends the turn on screen, so there is one change to follow, not two.
            if !isTrailingTurnOpen { turnFoldTracker.turnDidEnd(isReaderInTurn: isReaderInLastTurn(of: cid)) }
        } else if isCascadeStreamingForDisplay {
            turnFoldTracker.turnDidRun(shown: shownTimelineSource(for: cid))
        }
        if foldedTimelineByCascadeId[cid]?.timeline.isMade(from: items) != true {
            // Short conversations and the first tail of a long one: a handful of items, folded in place once.
            let input = turnFoldInputForNextItems(of: cid)
            publishFoldedTimeline(
                FoldedTimeline(source: items, input: input),
                for: cid,
                generation: turnFoldTracker.generation
            )
        }
        guard let folded = foldedTimelineByCascadeId[cid] else { return items }
        let generation = turnFoldTracker.generation
        guard folded.generation != generation else { return folded.timeline.items }
        let current = folded.timeline.refolded(for: turnFoldTracker.input)
        foldedTimelineByCascadeId[cid] = (current, generation)
        return current.items
    }

    /// Changes when a turn folds without new items (it ended, or the conversation was opened again).
    public var timelineFoldGeneration: UInt64 { turnFoldTracker.generation }

    /// `true` while the last turn of the open conversation is not over: it streams, waits for an approval or an answer,
    /// or its computer went offline in the middle of it.
    internal var isTrailingTurnOpen: Bool {
        if isCascadeStreamingForDisplay || pendingWaitingStep != nil { return true }
        guard activeTurnTerminalOutcome == .completed else { return false }
        switch activeSummary?.status {
        case .inProgress, .pending, .waiting, .blocked:
            return !(stepsByCascadeId[activeCascadeId] ?? []).isEmpty
        default:
            return false
        }
    }

    /// The reader opened `cascadeId`: nothing is held any more.
    internal func openTurnFold(for cascadeId: String) {
        turnFoldTracker.open(
            cascadeId: cascadeId,
            isTurnRunning: isTrailingTurnOpen,
            shown: foldedTimelineByCascadeId[cascadeId]?.timeline
        )
    }

    /// Fold input for a projection of `cascadeId` that starts now.
    internal func turnFoldInputForNextItems(of cascadeId: String) -> TurnFoldInput {
        guard cascadeId == activeCascadeId, !cascadeId.isEmpty else {
            return restingTurnFoldInput(for: cascadeId)
        }
        trackOpenTurn(of: cascadeId)
        let shown = shownTimelineSource(for: cascadeId)
        if !turnFoldTracker.isTurnRunning, isTrailingTurnOpen {
            turnFoldTracker.turnDidRun(shown: shown)
        }
        return turnFoldTracker.inputForNextItems(shown: shown, isReaderInTurn: isReaderInLastTurn(of: cascadeId))
    }

    /// Keeps `next`, folded while the tracker was at `generation`. The getter folds it again when that is out of date.
    internal func publishFoldedTimeline(_ next: FoldedTimeline, for cascadeId: String, generation: UInt64) {
        replaceFoldedTimeline(with: next, for: cascadeId, generation: generation, heldTurnKeys: next.input.heldTurnKeys)
    }

    /// Keeps the folded timeline in step with messages added at the end (an optimistic send), without folding again.
    internal func appendToFoldedTimeline(
        for cascadeId: String,
        from previous: [CascadeDisplayItem],
        to items: [CascadeDisplayItem]
    ) {
        guard let folded = foldedTimelineByCascadeId[cascadeId],
              let next = folded.timeline.appendingTail(of: items, from: previous) else {
            return
        }
        replaceFoldedTimeline(
            with: next,
            for: cascadeId,
            generation: folded.generation,
            heldTurnKeys: turnFoldInputForNextItems(of: cascadeId).heldTurnKeys
        )
    }

    // MARK: - Private

    private func replaceFoldedTimeline(
        with next: FoldedTimeline,
        for cascadeId: String,
        generation: UInt64,
        heldTurnKeys: Set<String>
    ) {
        let shown = shownTimelineSource(for: cascadeId)
        foldedTimelineByCascadeId[cascadeId] = (next, generation)
        guard cascadeId == activeCascadeId, cascadeId == turnFoldTracker.cascadeId else { return }
        turnFoldTracker.didReplace(shown: shown, with: next.source, heldTurnKeys: heldTurnKeys)
    }

    /// Points the tracker at `cascadeId` when the open conversation changed without `selectCascade`.
    private func trackOpenTurn(of cascadeId: String) {
        let tracked = turnFoldTracker.cascadeId
        guard tracked != cascadeId else { return }
        guard isInPlaceCascadeMigration(from: tracked, to: cascadeId) else {
            openTurnFold(for: cascadeId)
            return
        }
        // A new conversation got its real id: the reader is still in it.
        turnFoldTracker.migrate(to: cascadeId)
        if let folded = foldedTimelineByCascadeId.removeValue(forKey: tracked), foldedTimelineByCascadeId[cascadeId] == nil {
            foldedTimelineByCascadeId[cascadeId] = folded
        }
    }

    /// Plain items behind the timeline that is on screen. Outlives `displayItemsCacheByCascadeId`, which new steps clear.
    private func shownTimelineSource(for cascadeId: String) -> [CascadeDisplayItem] {
        foldedTimelineByCascadeId[cascadeId]?.timeline.source ?? []
    }

    /// For a conversation nobody has open: every turn is over, except one that still runs.
    private func restingTurnFoldInput(for cascadeId: String) -> TurnFoldInput {
        let isRunning: Bool
        switch summaries.first(where: { $0.cascadeId == cascadeId })?.status {
        case .inProgress, .pending, .waiting, .blocked:
            isRunning = true
        default:
            isRunning = CascadeStep.hasActiveTrailingStep(in: stepsByCascadeId[cascadeId] ?? [])
        }
        return TurnFoldInput(isTrailingTurnActive: isRunning)
    }

    /// "If you had a part of the work open, or had scrolled up."
    private func isReaderInLastTurn(of cascadeId: String) -> Bool {
        if !isAutoScrollPinnedToBottom { return true }
        guard !(expandedEvidenceGroupIds.isEmpty && expandedStepPlanGroupIds.isEmpty && expandedTerminalStepIds.isEmpty) else {
            return false
        }
        let question = TurnFoldTracker.questionStepIndex(ofLastTurnIn: shownTimelineSource(for: cascadeId)) ?? -1
        // The id of an opened row holds the conversation and ends with a step index: `<id>-group-12`, `tools-<id>-14`,
        // `work-<id>-14`, `<id>-14`.
        func isInLastTurn(_ openedId: String) -> Bool {
            guard openedId.contains(cascadeId),
                  let dash = openedId.lastIndex(of: "-"),
                  let index = Int(openedId[openedId.index(after: dash)...]) else {
                return false
            }
            return index > question
        }
        return expandedEvidenceGroupIds.contains(where: isInLastTurn)
            || expandedStepPlanGroupIds.contains(where: isInLastTurn)
            || expandedTerminalStepIds.contains(where: isInLastTurn)
    }
}
