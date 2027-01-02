import Foundation

/// What one projection of a conversation is made from, taken when it was asked for.
internal struct ChatProjectionRequest: Sendable {
    let steps: [CascadeStep]
    let harvestsEmbeds: Bool
    let appliesStepsToStore: Bool
    let contentRevision: UInt64
    let identityKey: String
    let foldInput: TurnFoldInput
    let foldGeneration: UInt64

    /// This request in place of `older`, which nobody needs any more. Files that one had to read are still read.
    func replacing(_ older: ChatProjectionRequest?) -> ChatProjectionRequest {
        guard let older, older.harvestsEmbeds, !harvestsEmbeds else { return self }
        return ChatProjectionRequest(
            steps: steps,
            harvestsEmbeds: true,
            appliesStepsToStore: appliesStepsToStore,
            contentRevision: contentRevision,
            identityKey: identityKey,
            foldInput: foldInput,
            foldGeneration: foldGeneration
        )
    }
}

/// Projections of long conversations: one runs at a time per conversation, and only the newest request waits for it.
/// A running one is never stopped by new text. An answer that grows faster than a projection takes would show nothing
/// until it pauses.
extension AntigravitySessionStore {
    /// Asks for canonicalization, `buildDisplayItems`, and embed harvesting off the main thread via
    /// `SessionProjectionEngine`. The result is shown when it still fits the conversation (`finishProjection`).
    internal func scheduleOffMainChatProjection(
        cascadeId: String,
        steps: [CascadeStep],
        includeEmbedHarvest: Bool = true,
        applyStepsToStore: Bool = true,
        expectedContentRevision: UInt64? = nil,
        expectedIdentityKey: String? = nil
    ) {
        guard !cascadeId.isEmpty else { return }
        let request = ChatProjectionRequest(
            steps: steps,
            harvestsEmbeds: includeEmbedHarvest,
            appliesStepsToStore: applyStepsToStore,
            contentRevision: expectedContentRevision ?? contentRevision(of: cascadeId),
            identityKey: expectedIdentityKey ?? currentProjectionIdentityKey(for: cascadeId),
            foldInput: turnFoldInputForNextItems(of: cascadeId),
            foldGeneration: turnFoldTracker.generation
        )
        waitingProjectionByCascadeId[cascadeId] = request.replacing(waitingProjectionByCascadeId[cascadeId])
        if activeDisplayProjectionTasks[cascadeId] == nil {
            startWaitingProjection(of: cascadeId)
        }
    }

    /// Drops the running projection and the waiting one: the conversation is gone, or short enough to be built in place.
    internal func cancelChatProjection(of cascadeId: String) {
        activeDisplayProjectionTasks.removeValue(forKey: cascadeId)?.cancel()
        waitingProjectionByCascadeId.removeValue(forKey: cascadeId)
        projectionEpochByCascadeId[cascadeId] = (projectionEpochByCascadeId[cascadeId] ?? 0) &+ 1
    }

    /// Returns once a projection of the steps as they are now is done. Text that comes meanwhile doesn't prolong it.
    internal func waitForProjection(of cascadeId: String) async {
        let wanted = contentRevision(of: cascadeId)
        while let task = activeDisplayProjectionTasks[cascadeId],
              (projectedContentRevisionByCascadeId[cascadeId] ?? 0) < wanted {
            await task.value
        }
    }

    // MARK: - Private

    private func contentRevision(of cascadeId: String) -> UInt64 {
        stepContentRevisionByCascadeId[cascadeId] ?? 0
    }

    private func startWaitingProjection(of cascadeId: String) {
        let epoch = (projectionEpochByCascadeId[cascadeId] ?? 0) &+ 1
        projectionEpochByCascadeId[cascadeId] = epoch
        let engine = projectionEngine
        let delayHook = projectionDelayHookForTesting
        activeDisplayProjectionTasks[cascadeId] = Task(priority: .userInitiated) { [weak self] in
            // Taken here and not before: requests made in one go start one projection, with the newest steps.
            guard !Task.isCancelled,
                  let request = self?.waitingProjectionByCascadeId.removeValue(forKey: cascadeId) else { return }
            if let delayHook {
                await delayHook(cascadeId)
            }
            let projection = await engine.buildChatProjection(
                cascadeId: cascadeId,
                steps: request.steps,
                epoch: epoch,
                includeEmbedHarvest: request.harvestsEmbeds,
                foldInput: request.foldInput
            )
            await self?.finishProjection(projection, of: request, for: cascadeId, epoch: epoch)
        }
    }

    /// Shows `projection` when the conversation is still the one it was made from, or only has more text by now. Then the
    /// newest waiting request has its turn.
    private func finishProjection(
        _ projection: ChatDisplayItemsProjection?,
        of request: ChatProjectionRequest,
        for cascadeId: String,
        epoch: UInt64
    ) async {
        var comparedSteps = request.steps
        var comparedRevision = request.contentRevision
        var fits = projection != nil
        // Steps may change again while they are compared off the main thread.
        while fits, projectionEpochByCascadeId[cascadeId] == epoch, comparedRevision != contentRevision(of: cascadeId) {
            let latest = stepsByCascadeId[cascadeId] ?? []
            comparedRevision = contentRevision(of: cascadeId)
            fits = await projectionEngine.isOnlyTextAdded(to: comparedSteps, in: latest)
            comparedSteps = latest
        }
        // From here on nothing waits, so what was checked stays true.
        guard projectionEpochByCascadeId[cascadeId] == epoch else { return }
        activeDisplayProjectionTasks.removeValue(forKey: cascadeId)
        projectedContentRevisionByCascadeId[cascadeId] = request.contentRevision
        if fits, let projection,
           currentProjectionIdentityKey(for: cascadeId) == request.identityKey,
           request.contentRevision >= (shownContentRevisionByCascadeId[cascadeId] ?? 0) {
            show(projection, of: request, for: cascadeId, isNewest: comparedRevision == request.contentRevision)
        }
        continueProjection(after: request, of: cascadeId)
    }

    private func continueProjection(after request: ChatProjectionRequest, of cascadeId: String) {
        guard waitingProjectionByCascadeId[cascadeId] == nil else {
            startWaitingProjection(of: cascadeId)
            return
        }
        // The steps changed and nobody asked for them: what is shown must not stay behind.
        guard contentRevision(of: cascadeId) != request.contentRevision,
              currentProjectionIdentityKey(for: cascadeId) == request.identityKey,
              let latest = stepsByCascadeId[cascadeId], !latest.isEmpty else { return }
        scheduleOffMainChatProjection(
            cascadeId: cascadeId,
            steps: latest,
            includeEmbedHarvest: request.harvestsEmbeds,
            applyStepsToStore: false,
            expectedIdentityKey: request.identityKey
        )
    }

    /// `isNewest` is `false` when the conversation has more text by now: steps in the store are never replaced then.
    private func show(
        _ projection: ChatDisplayItemsProjection,
        of request: ChatProjectionRequest,
        for cascadeId: String,
        isNewest: Bool
    ) {
        displayItemsCacheByCascadeId[cascadeId] = projection.displayItems
        tailFallbackProjectionCascadeIds.remove(cascadeId)
        shownContentRevisionByCascadeId[cascadeId] = request.contentRevision
        publishFoldedTimeline(projection.foldedTimeline, for: cascadeId, generation: request.foldGeneration)
        lastProjectionIdentityByCascadeId[cascadeId] = request.identityKey
        if request.appliesStepsToStore, isNewest {
            applyProjectedSteps(projection.canonicalSteps, to: cascadeId)
        }
        for embed in projection.harvestedEmbeds
        where resolvedEmbedCache[embed.normalizedPath]?.textContent != embed.textContent {
            storeResolvedEmbedInCache(embed)
        }
        displayItemsRevisionByCascadeId[cascadeId] = (displayItemsRevisionByCascadeId[cascadeId] ?? 0) &+ 1
        recordConsistencyCheckpoint(
            cascadeId: cascadeId,
            layer: .displayItems,
            writeSemantics: lastWriteSemanticsByCascadeId[cascadeId] ?? "PROJECTION",
            readSource: lastReadSourceByCascadeId[cascadeId],
            coveredIntervals: CascadeStep.coveredStepIntervals(in: projection.canonicalSteps),
            missingGaps: [],
            reason: "projection_published_rev:\(request.contentRevision)"
        )
    }

    private func applyProjectedSteps(_ steps: [CascadeStep], to cascadeId: String) {
        let oldWaiting = (stepsByCascadeId[cascadeId] ?? []).filter(\.isWaitingForUser).map(\.stepIndex)
        isApplyingPrecomputedSteps = true
        stepsByCascadeId[cascadeId] = steps
        isApplyingPrecomputedSteps = false
        if let onWatchCompanionStateDidChange {
            let newWaiting = steps.filter(\.isWaitingForUser).map(\.stepIndex)
            onWatchCompanionStateDidChange(oldWaiting != newWaiting)
        }
    }
}

extension CascadeStep {
    /// `true` when this is `earlier` with more text in its answer or its thinking, or the very same step.
    internal func onlyAddsText(to earlier: CascadeStep) -> Bool {
        if self == earlier { return true }
        guard let answer = plannerResponse, let earlierAnswer = earlier.plannerResponse,
              answer.response.hasPrefix(earlierAnswer.response),
              (answer.thinking ?? "").hasPrefix(earlierAnswer.thinking ?? "") else { return false }
        var grown = earlier
        grown.plannerResponse = answer
        return self == grown
    }
}
