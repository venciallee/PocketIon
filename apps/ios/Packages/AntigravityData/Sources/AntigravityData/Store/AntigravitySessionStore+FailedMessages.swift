import Foundation

/// When a failed message counts as settled. The shared Kotlin store follows the same rules.
extension AntigravitySessionStore {
    /// What the list says about a conversation whose last message wasn't sent.
    internal nonisolated static func failedSendSubtitle(for error: String?) -> String {
        guard let error, MissingSkill.name(in: error) != nil else { return "\(PocketIonWords.couldntSend(.english)) · Tap to retry" }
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
        let known = knownCommands.including(MissingSkill.name(in: failed.errorMessage))
        let items = failed.draftParts.isEmpty ? [] : ComposerDraft(parts: failed.draftParts).toUserInputItems()
        let restored = composerDraft.restoring(
            message: failed.composerText,
            userInputItems: items,
            attachments: failed.attachments,
            known: known
        )
        composerDraft = restored.draft
        composerAttachments = restored.aboveTextAttachments.reduce(composerAttachments) { chips, chip in
            chips.contains { Self.isSameThing($0, chip) } ? chips : chips + [chip]
        }
        dismissFailedSend(for: cid)

        guard activeCascadeId.isEmpty else { return }
        let restoredHome = homeDraft.restoring(
            message: restored.draft.plainText,
            userInputItems: restored.draft.toUserInputItems(),
            known: known
        )
        homeDraft = restoredHome.draft
        removeDraft(forCascadeId: cid)
        composerDraft = .empty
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

    /// All confirmed host steps already in memory (contiguous visible tail plus cached non-adjacent history pages).
    internal func allKnownConfirmedSteps(for cascadeId: String) -> [CascadeStep] {
        let visible = confirmedServerSteps(for: cascadeId)
        guard let extra = prefetchedHistoryStepsByCascadeId[cascadeId], !extra.isEmpty else {
            return visible
        }
        return visible + extra.values
    }

    /// Runs `merge` and tells whether the host turns out to have the failed message. Its bubble is then dropped,
    /// because the message from the host takes its place.
    internal func mergeSettlingFailedSend(
        in cascadeId: String,
        merge: () -> [CascadeStep]
    ) -> (steps: [CascadeStep], isSettled: Bool) {
        let merged = merge()
        guard let failed = lastFailedSendByCascadeId[cascadeId],
              isFailedMessageOnHost(failed, in: cascadeId, steps: allKnownConfirmedSteps(for: cascadeId)) else {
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

    /// First missing page in `[firstStepIndex, extent)` not yet covered by `steps`, capped to `pageSize` steps.
    internal static func firstUncoveredGap(
        since firstStepIndex: Int,
        in steps: [CascadeStep],
        upTo extent: Int,
        pageSize: Int = 40
    ) -> StepInterval? {
        let floor = max(0, firstStepIndex)
        guard extent > floor else { return nil }
        var next = floor
        for interval in CascadeStep.coveredStepIntervals(in: steps).sorted(by: { $0.startIndex < $1.startIndex }) {
            if interval.endIndexExclusive <= next { continue }
            if interval.startIndex > next {
                return StepInterval(startInclusive: next, endExclusive: min(interval.startIndex, next + pageSize))
            }
            next = interval.endIndexExclusive
            if next >= extent { return nil }
        }
        return next < extent
            ? StepInterval(startInclusive: next, endExclusive: min(extent, next + pageSize))
            : nil
    }

    /// Automatically checks the missing gap around `failed.earliestStepIndex` in pure-Swift mode when the host
    /// has moved past `earliestStepIndex` via tail-only sync so an actually-delivered message never stays stuck
    /// showing "Couldn't send" after the assistant already answered.
    internal func scheduleAutoReconcileUnconfirmedSendIfNeeded(
        for cascadeId: String,
        knownStepCount: Int = 0
    ) {
        guard kmpEngine == nil,
              !isVerificationMode,
              isDeviceNetworkReachable,
              !cascadeId.isEmpty,
              !Self.isOptimisticLocalDraftId(cascadeId),
              let clientRef = rpcClient,
              let failed = lastFailedSendByCascadeId[cascadeId],
              failed.isDeliveryOutcomeUnknown else { return }

        let knownSteps = allKnownConfirmedSteps(for: cascadeId)
        if isFailedMessageOnHost(failed, in: cascadeId, steps: knownSteps) {
            removeFailedBubble(for: cascadeId, failed)
            clearResolvedFailedSend(for: cascadeId)
            return
        }

        let summarySteps = summaries.first(where: { $0.cascadeId == cascadeId })?.stepCount ?? 0
        let extent = max(knownStepCount, max(summarySteps, CascadeStep.coveredStepExtent(in: knownSteps)))
        guard Self.firstUncoveredGap(since: failed.earliestStepIndex, in: knownSteps, upTo: extent) != nil else {
            return
        }

        let dedupKey = "\(cascadeId)|\(failed.clientMessageId ?? "")|\(failed.stepIndex)"
        let now = Date()
        if let prev = lastAutoDeliveryCheckByKey[dedupKey],
           prev.extent == extent,
           prev.coveredCount == knownSteps.count,
           now.timeIntervalSince(prev.at) < 15.0 {
            return
        }
        guard deliveryChecksInProgress.insert(cascadeId).inserted else { return }
        lastAutoDeliveryCheckByKey[dedupKey] = (at: now, extent: extent, coveredCount: knownSteps.count)

        let currentSum = summaries.first(where: { $0.cascadeId == cascadeId })
        let isCloud = currentSum.map { isSummaryCloudRuntime($0) } ?? false
        let originUuid = currentSum?.originInstanceUuid
        let storeRef = projectionStore

        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.deliveryChecksInProgress.remove(cascadeId) }
            var inspected = self.allKnownConfirmedSteps(for: cascadeId)
            for _ in 0..<4 {
                guard !Task.isCancelled,
                      let current = self.lastFailedSendByCascadeId[cascadeId],
                      current.clientMessageId == failed.clientMessageId,
                      current.stepIndex == failed.stepIndex,
                      current.message == failed.message else { return }
                let currentExtent = max(extent, CascadeStep.coveredStepExtent(in: inspected))
                guard let gap = Self.firstUncoveredGap(
                    since: failed.earliestStepIndex,
                    in: inspected,
                    upTo: currentExtent
                ) else { return }
                do {
                    let page = try await clientRef.fetchBoundedHistoryPage(
                        cascadeId: cascadeId,
                        startIndex: gap.startIndex,
                        endIndexExclusive: gap.endIndexExclusive,
                        knownStepCount: currentExtent,
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid,
                        timeoutSeconds: 10.0,
                        isSpeculativePreload: true
                    )
                    let confirmedPage = MessageEchoReconciler.extractConfirmedServerSteps(page)
                    guard !confirmedPage.isEmpty else { return }
                    var rangeCache = self.prefetchedHistoryStepsByCascadeId[cascadeId] ?? [:]
                    for step in confirmedPage {
                        rangeCache[step.stepIndex] = step
                    }
                    self.prefetchedHistoryStepsByCascadeId[cascadeId] = rangeCache
                    inspected = self.allKnownConfirmedSteps(for: cascadeId)
                    if self.isFailedMessage(failed, in: cascadeId, amongHostSteps: inspected) {
                        guard let latest = self.lastFailedSendByCascadeId[cascadeId],
                              latest.clientMessageId == failed.clientMessageId,
                              latest.stepIndex == failed.stepIndex,
                              latest.message == failed.message else { return }
                        self.removeFailedBubble(for: cascadeId, latest)
                        if let updated = self.stepsByCascadeId[cascadeId] {
                            Task { await storeRef.saveProjectedSteps(updated, for: cascadeId) }
                        }
                        self.clearResolvedFailedSend(for: cascadeId)
                        return
                    }
                } catch {
                    return
                }
            }
        }
    }
}
