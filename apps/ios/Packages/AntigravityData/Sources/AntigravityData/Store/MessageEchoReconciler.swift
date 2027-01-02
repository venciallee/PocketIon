import Foundation

/// Local pending user turn owned by `PendingMessageStore` (strictly separated from `ServerStepStore`).
/// Keyed uniquely by `identity.clientMessageId` and ordered by `identity.sendSequence`.
public struct PendingMessageRecord: Sendable, Equatable {
    public var identity: MessageIdentity
    public var baselineMaxStepIndex: Int
    public var preExistingUserStepIndices: Set<Int>
    public var normalizedPrompt: String
    public var attachmentSignature: AttachmentMatchSignature
    public var isBrandNewSession: Bool
    public var deliveryState: SendDeliveryState
    public var step: CascadeStep
    public var expiresAt: Date
    public var baselineMinLoadedStepIndex: Int?
    public var baselineFromConfirmedSteps: Bool

    public var clientMessageId: String { identity.clientMessageId }
    public var sendSequence: Int64 { identity.sendSequence }
    public var localDisplayId: String { identity.localDisplayId }

    /// The send did not succeed, so only finding this very message on the host proves that it arrived.
    internal var isUndelivered: Bool { deliveryState == .failed || deliveryState == .unknownPendingReconciliation }

    public init(
        identity: MessageIdentity,
        baselineMaxStepIndex: Int,
        preExistingUserStepIndices: Set<Int> = [],
        normalizedPrompt: String,
        attachmentSignature: AttachmentMatchSignature,
        isBrandNewSession: Bool,
        deliveryState: SendDeliveryState = .sending,
        step: CascadeStep,
        expiresAt: Date,
        baselineMinLoadedStepIndex: Int? = nil,
        baselineFromConfirmedSteps: Bool = false
    ) {
        self.identity = identity
        self.baselineMaxStepIndex = baselineMaxStepIndex
        self.preExistingUserStepIndices = preExistingUserStepIndices
        self.normalizedPrompt = normalizedPrompt
        self.attachmentSignature = attachmentSignature
        self.isBrandNewSession = isBrandNewSession
        self.deliveryState = deliveryState
        self.step = step
        self.expiresAt = expiresAt
        self.baselineMinLoadedStepIndex = baselineMinLoadedStepIndex
        self.baselineFromConfirmedSteps = baselineFromConfirmedSteps
    }
}

/// Permanent client-to-server identity mapping established once a local turn is confirmed by the server.
public struct ConfirmedMessageMapping: Codable, Sendable, Equatable {
    public var clientMessageId: String
    public var accountScope: String
    public var hostId: String
    public var cascadeId: String
    public var serverStepIndex: Int
    public var serverMessageId: String?
    public var localDisplayId: String
    public var deliveryStrategy: MessageDeliveryStrategy
    public var localMedia: [StepMediaAttachment]
    public var localMentions: [String]
    public var normalizedPrompt: String
    public var confirmedAtMs: Int64

    public init(
        clientMessageId: String,
        accountScope: String = "",
        hostId: String = "",
        cascadeId: String,
        serverStepIndex: Int,
        serverMessageId: String? = nil,
        localDisplayId: String,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        localMedia: [StepMediaAttachment] = [],
        localMentions: [String] = [],
        normalizedPrompt: String = "",
        confirmedAtMs: Int64 = MessageDeliveryDiagnostics.currentEpochMs()
    ) {
        self.clientMessageId = clientMessageId
        self.accountScope = accountScope
        self.hostId = hostId
        self.cascadeId = cascadeId
        self.serverStepIndex = serverStepIndex
        self.serverMessageId = serverMessageId
        self.localDisplayId = localDisplayId
        self.deliveryStrategy = deliveryStrategy
        self.localMedia = localMedia
        self.localMentions = localMentions
        self.normalizedPrompt = normalizedPrompt
        self.confirmedAtMs = confirmedAtMs
    }
}

/// Result of one atomic reconciliation transaction.
public struct ReconcileResult: Sendable {
    public let confirmedServerSteps: [CascadeStep]
    public let presentationSteps: [CascadeStep]
    public let remainingPending: [PendingMessageRecord]
    public let confirmedMappings: [String: ConfirmedMessageMapping]
    public let newlyConfirmedClientMessageIds: Set<String>
    public let duplicateCandidateCount: Int
    public let tailPreserved: Bool
}

/// Single authoritative Swift reconciler mirroring KMP `MessageEchoReconciler`.
public enum MessageEchoReconciler {

    public static func normalizePrompt(_ text: String?) -> String {
        guard let text else { return "" }
        return text
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
            .joined(separator: " ")
            .lowercased()
    }

    public static func isSyntheticAttachmentPrompt(_ normalized: String) -> Bool {
        normalized.hasPrefix("inspect attached context:")
    }

    /// Strictly strips unconfirmed local placeholders so they never enter `ServerStepStore`.
    public static func extractConfirmedServerSteps(_ steps: [CascadeStep]) -> [CascadeStep] {
        guard !steps.isEmpty else { return [] }
        return CascadeStep.canonicalizeSteps(
            steps.filter { !$0.isOptimisticLocal && !$0.isQueuedInOutbox }
        )
    }

    /// Source-aware merge for `ServerStepStore`.
    public static func mergeServerSteps(
        existingConfirmed: [CascadeStep],
        incomingSteps: [CascadeStep],
        source: StepMergeSource,
        totalLengthHint: Int? = nil,
        isSnapshotComplete: Bool = true
    ) -> (steps: [CascadeStep], tailPreserved: Bool) {
        let cleanExisting = extractConfirmedServerSteps(existingConfirmed)
        let cleanIncoming = extractConfirmedServerSteps(incomingSteps)
        guard !cleanIncoming.isEmpty else {
            if source != .historyPage && source != .diskCache,
               let hint = totalLengthHint, hint >= 0 {
                return (cleanExisting.filter { $0.stepIndex < hint }, true)
            }
            return (cleanExisting, true)
        }
        guard !cleanExisting.isEmpty else {
            return (cleanIncoming, true)
        }

        let lastExistingIdx = cleanExisting.last!.stepIndex
        let firstIncomingIdx = cleanIncoming.first!.stepIndex
        let lastIncomingIdx = cleanIncoming.last!.stepIndex

        switch source {
        case .historyPage, .diskCache:
            var byIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: cleanExisting.count + cleanIncoming.count)
            for step in cleanIncoming {
                byIdx[step.stepIndex] = step
            }
            for step in cleanExisting {
                byIdx[step.stepIndex] = step
            }
            let merged = byIdx.values.sorted { $0.stepIndex < $1.stepIndex }
            let tailPreserved = (merged.last?.stepIndex ?? -1) >= lastExistingIdx
            return (merged, tailPreserved)

        case .fullSnapshot:
            if isSnapshotComplete && firstIncomingIdx == 0 {
                let tailPreserved = lastIncomingIdx >= lastExistingIdx
                    || (totalLengthHint != nil && totalLengthHint! <= lastIncomingIdx + 1)
                return (cleanIncoming, tailPreserved)
            }
            return mergeServerSteps(
                existingConfirmed: cleanExisting,
                incomingSteps: cleanIncoming,
                source: .tailPage,
                totalLengthHint: totalLengthHint,
                isSnapshotComplete: isSnapshotComplete
            )

        case .tailPage, .streamDelta, .reconnectCatchup, .sendEcho:
            let incomingExtent = CascadeStep.coveredStepExtent(in: cleanIncoming)
            let effectiveUpperBound: Int? = totalLengthHint.flatMap { $0 >= 0 ? max($0, incomingExtent) : nil }
            let isIncompletePartialPrefix = !isSnapshotComplete
                && effectiveUpperBound != nil
                && incomingExtent < effectiveUpperBound!
            let isAuthoritativeZeroBasedSnapshot = firstIncomingIdx == 0 && !isIncompletePartialPrefix
            if isAuthoritativeZeroBasedSnapshot {
                let tailPreserved = effectiveUpperBound != nil || lastIncomingIdx >= lastExistingIdx
                return (cleanIncoming, tailPreserved)
            }
            // Disjoint fresh tail slice leaping past a stale cached prefix (e.g. cached 0..<16,
            // fresh tail 272..<320): adopt the clean tail slice without introducing a middle hole.
            if firstIncomingIdx > lastExistingIdx + 1 && (
                source == .tailPage
                    || source == .reconnectCatchup
                    || (isSnapshotComplete && source == .fullSnapshot)
                    || (source == .streamDelta && CascadeStep.hasContiguousStepRange(in: cleanIncoming))
            ) {
                return (cleanIncoming, lastIncomingIdx >= lastExistingIdx)
            }
            var byIdx: [Int: CascadeStep] = Dictionary(minimumCapacity: cleanExisting.count + cleanIncoming.count)
            for step in cleanExisting {
                if let upper = effectiveUpperBound, step.stepIndex >= upper { continue }
                byIdx[step.stepIndex] = step
            }
            for step in cleanIncoming {
                byIdx[step.stepIndex] = step
            }
            let merged = byIdx.values.sorted { $0.stepIndex < $1.stepIndex }
            let tailPreserved = effectiveUpperBound != nil || (merged.last?.stepIndex ?? -1) >= lastExistingIdx
            return (merged, tailPreserved)
        }
    }

    /// Atomically reconciles confirmed server steps, pending turns, and identity mappings.
    public static func reconcile(
        cascadeId: String,
        confirmedServerSteps: [CascadeStep],
        pendingMessages: [PendingMessageRecord],
        confirmedMappings: [String: ConfirmedMessageMapping],
        source: StepMergeSource,
        accountScope: String = "",
        hostId: String = "",
        hasFailedSend: Bool = false,
        now: Date = Date(),
        diagnostics: MessageDeliveryDiagnostics? = nil
    ) -> ReconcileResult {
        let nowMs = Int64(now.timeIntervalSince1970 * 1000.0)
        let cleanServer = extractConfirmedServerSteps(confirmedServerSteps)
        guard !cascadeId.isEmpty else {
            return ReconcileResult(
                confirmedServerSteps: cleanServer,
                presentationSteps: cleanServer,
                remainingPending: [],
                confirmedMappings: confirmedMappings,
                newlyConfirmedClientMessageIds: [],
                duplicateCandidateCount: 0,
                tailPreserved: true
            )
        }

        var serverStepsByIndex: [Int: CascadeStep] = Dictionary(minimumCapacity: cleanServer.count)
        for step in cleanServer {
            serverStepsByIndex[step.stepIndex] = step
        }

        // 1. Validate existing confirmed mappings against current server trajectory.
        var updatedMappings: [String: ConfirmedMessageMapping] = [:]
        var claimedServerIndices = Set<Int>()
        var mappingByServerIndex: [Int: ConfirmedMessageMapping] = [:]

        for (clientId, mapping) in confirmedMappings {
            if !scopeMatches(mapping.accountScope, accountScope) || !scopeMatches(mapping.hostId, hostId) {
                updatedMappings[clientId] = mapping
                continue
            }
            if let serverStep = serverStepsByIndex[mapping.serverStepIndex] {
                let stillCompatible = serverStep.type == .userInput
                    && (serverStep.clientMessageId == nil || serverStep.clientMessageId == clientId)
                    && (mapping.normalizedPrompt.isEmpty
                        || isSyntheticAttachmentPrompt(mapping.normalizedPrompt)
                        || promptCompatible(normalizedOptimistic: mapping.normalizedPrompt, remoteInput: serverStep.userInput))
                if stillCompatible {
                    updatedMappings[clientId] = mapping
                    claimedServerIndices.insert(mapping.serverStepIndex)
                    mappingByServerIndex[mapping.serverStepIndex] = mapping
                }
            } else {
                updatedMappings[clientId] = mapping
            }
        }

        // 2. Filter active pending turns (dedup by clientMessageId, sorted by sendSequence).
        let isActivelyStreaming = hasActiveOrPendingSteps(cleanServer)
        var seenPendingIds = Set<String>()
        var validPending: [PendingMessageRecord] = []
        for turn in pendingMessages.sorted(by: { $0.sendSequence < $1.sendSequence }) {
            if !seenPendingIds.insert(turn.clientMessageId).inserted {
                diagnostics?.recordAnomaly(
                    kind: .duplicateClientMessageId,
                    cascadeId: cascadeId,
                    clientMessageId: turn.clientMessageId,
                    detail: "pending_list_dedup",
                    nowMs: nowMs
                )
                continue
            }
            let ageMs = nowMs - turn.identity.createdAtMs
            let keepWhileStreamingSteer = turn.step.deliveryStrategy.isSteer
                && isActivelyStreaming
                && turn.identity.createdAtMs > 0
                && ageMs >= 0 && ageMs <= 600_000
            let isHeld = turn.step.isQueuedInOutbox
                || hasFailedSend
                || turn.deliveryState == .unknownPendingReconciliation
                || turn.deliveryState == .failed
                || turn.deliveryState == .pending
                || keepWhileStreamingSteer
            if now <= turn.expiresAt || isHeld {
                validPending.append(turn)
            }
        }

        if validPending.isEmpty && mappingByServerIndex.isEmpty {
            return ReconcileResult(
                confirmedServerSteps: cleanServer,
                presentationSteps: cleanServer,
                remainingPending: [],
                confirmedMappings: updatedMappings,
                newlyConfirmedClientMessageIds: [],
                duplicateCandidateCount: 0,
                tailPreserved: true
            )
        }

        // 3. Evidence-ranked 1-to-1 matching in sendSequence order.
        let serverUserSteps = cleanServer.filter { $0.type == .userInput }
        var newlyConfirmedIds = Set<String>()
        var remainingPending: [PendingMessageRecord] = []
        var duplicateCandidates = 0

        // A delivered message claims its step first: a lost one may have the same text. `turnIndex` stays the send order.
        let bySendOrder = Array(validPending.enumerated())
        let deliveredFirst = bySendOrder.filter { !$0.element.isUndelivered } + bySendOrder.filter { $0.element.isUndelivered }
        for (turnIndex, turn) in deliveredFirst {
            if let existingMapping = updatedMappings[turn.clientMessageId] {
                if let mappedStep = serverStepsByIndex[existingMapping.serverStepIndex],
                   mappedStep.type == .userInput {
                    diagnostics?.recordAnomaly(
                        kind: .confirmedReenteredPending,
                        cascadeId: cascadeId,
                        clientMessageId: turn.clientMessageId,
                        detail: "already_mapped_step_\(existingMapping.serverStepIndex)",
                        nowMs: nowMs
                    )
                    newlyConfirmedIds.insert(turn.clientMessageId)
                    continue
                }
                if source == .historyPage || source == .diskCache {
                    continue
                }
            }

            if let match = findBestServerMatch(
                turn: turn,
                serverUserSteps: serverUserSteps,
                allServerSteps: cleanServer,
                claimedServerIndices: claimedServerIndices,
                source: source,
                remainingPendingCount: validPending.count - turnIndex
            ) {
                if let matchedStep = match.serverStep {
                    if claimedServerIndices.contains(matchedStep.stepIndex) {
                        diagnostics?.recordAnomaly(
                            kind: .singleStepMatchedMultipleLocal,
                            cascadeId: cascadeId,
                            clientMessageId: turn.clientMessageId,
                            detail: "step_\(matchedStep.stepIndex)",
                            nowMs: nowMs
                        )
                    } else {
                        claimedServerIndices.insert(matchedStep.stepIndex)
                        let mapping = ConfirmedMessageMapping(
                            clientMessageId: turn.clientMessageId,
                            accountScope: accountScope.isEmpty ? turn.identity.accountScope : accountScope,
                            hostId: hostId.isEmpty ? turn.identity.hostId : hostId,
                            cascadeId: cascadeId,
                            serverStepIndex: matchedStep.stepIndex,
                            serverMessageId: matchedStep.serverMessageId ?? turn.identity.serverMessageId,
                            localDisplayId: turn.localDisplayId,
                            deliveryStrategy: turn.step.deliveryStrategy,
                            localMedia: turn.step.attachedMedia,
                            localMentions: turn.step.attachedMentions,
                            normalizedPrompt: turn.normalizedPrompt,
                            confirmedAtMs: nowMs
                        )
                        updatedMappings[turn.clientMessageId] = mapping
                        mappingByServerIndex[matchedStep.stepIndex] = mapping
                        newlyConfirmedIds.insert(turn.clientMessageId)
                        diagnostics?.recordServerEcho(
                            cascadeId: cascadeId,
                            serverStepIndex: matchedStep.stepIndex,
                            source: source.rawValue,
                            nowMs: nowMs
                        )
                        diagnostics?.recordReconcile(
                            clientMessageId: turn.clientMessageId,
                            cascadeId: cascadeId,
                            serverStepIndex: matchedStep.stepIndex,
                            matched: true,
                            reason: match.reason,
                            baselineStepIndex: turn.baselineMaxStepIndex,
                            nowMs: nowMs
                        )
                    }
                } else {
                    newlyConfirmedIds.insert(turn.clientMessageId)
                    diagnostics?.recordReconcile(
                        clientMessageId: turn.clientMessageId,
                        cascadeId: cascadeId,
                        serverStepIndex: nil,
                        matched: true,
                        reason: match.reason,
                        baselineStepIndex: turn.baselineMaxStepIndex,
                        nowMs: nowMs
                    )
                }
            } else {
                remainingPending.append(turn)
                let hasSuspected = serverUserSteps.contains { remote in
                    !claimedServerIndices.contains(remote.stepIndex)
                        && !turn.preExistingUserStepIndices.contains(remote.stepIndex)
                        && isContentOrAttachmentCompatible(turn: turn, remote: remote)
                }
                if hasSuspected {
                    duplicateCandidates += 1
                    diagnostics?.recordDuplicateCandidate(
                        clientMessageId: turn.clientMessageId,
                        cascadeId: cascadeId,
                        pendingCount: remainingPending.count,
                        confirmedCount: cleanServer.count,
                        visibleCopies: 2,
                        reason: "ambiguous_unmatched",
                        nowMs: nowMs
                    )
                }
            }
        }

        // 4. Enrich confirmed server steps with identity, stable localDisplayId, deliveryStrategy, and local media.
        let enrichedServerSteps: [CascadeStep] = cleanServer.map { remote in
            if let mapping = mappingByServerIndex[remote.stepIndex] {
                var enriched = remote
                if !mapping.localMedia.isEmpty || !mapping.localMentions.isEmpty {
                    var localStub = remote
                    localStub.attachedMedia = mapping.localMedia
                    localStub.attachedMentions = mapping.localMentions
                    enriched = StepMediaAttachment.mergeUserStepAttachments(remote: remote, local: localStub)
                }
                if enriched.deliveryStrategy == .unspecified && mapping.deliveryStrategy != .unspecified {
                    enriched.deliveryStrategy = mapping.deliveryStrategy
                }
                enriched.clientMessageId = mapping.clientMessageId
                enriched.serverMessageId = enriched.serverMessageId ?? mapping.serverMessageId
                enriched.localDisplayId = mapping.localDisplayId
                enriched.isOptimisticLocal = false
                return enriched
            }
            if remote.isOptimisticLocal {
                var copy = remote
                copy.isOptimisticLocal = false
                return copy
            }
            return remote
        }

        // 5. Append strictly unconfirmed pending turns with stable localDisplayId and isOptimisticLocal = true.
        let confirmedClientIds = Set(enrichedServerSteps.compactMap(\.clientMessageId))
        let finalPending = remainingPending
            .filter { !confirmedClientIds.contains($0.clientMessageId) }
            .sorted { $0.sendSequence < $1.sendSequence }
        guard !finalPending.isEmpty else {
            return ReconcileResult(
                confirmedServerSteps: enrichedServerSteps,
                presentationSteps: enrichedServerSteps,
                remainingPending: [],
                confirmedMappings: updatedMappings,
                newlyConfirmedClientMessageIds: newlyConfirmedIds,
                duplicateCandidateCount: duplicateCandidates,
                tailPreserved: true
            )
        }

        var nextPendingIdx = (enrichedServerSteps.map(\.stepIndex).max() ?? -1) + 1
        var presentation = enrichedServerSteps
        presentation.reserveCapacity(enrichedServerSteps.count + finalPending.count)
        var updatedRemaining: [PendingMessageRecord] = []
        updatedRemaining.reserveCapacity(finalPending.count)
        for var turn in finalPending {
            let allocatedIdx = enrichedServerSteps.isEmpty
                ? max(nextPendingIdx, max(0, turn.baselineMaxStepIndex + 1))
                : nextPendingIdx
            var copy = turn.step
            copy.cascadeId = cascadeId
            copy.stepIndex = allocatedIdx
            copy.clientMessageId = turn.clientMessageId
            copy.localDisplayId = turn.localDisplayId
            copy.isOptimisticLocal = true
            nextPendingIdx = allocatedIdx + 1
            presentation.append(copy)
            turn.step = copy
            updatedRemaining.append(turn)
        }

        var seenDisplayIds = Set<String>()
        var dupVisible = 0
        for step in presentation {
            if !seenDisplayIds.insert("\(step.displayId)-\(step.type.rawValue)").inserted {
                dupVisible += 1
            }
        }
        if dupVisible > 0 {
            diagnostics?.recordAnomaly(
                kind: .duplicateUiNode,
                cascadeId: cascadeId,
                detail: "reconcile_postcheck_\(dupVisible)",
                nowMs: nowMs
            )
        }

        return ReconcileResult(
            confirmedServerSteps: enrichedServerSteps,
            presentationSteps: presentation,
            remainingPending: updatedRemaining,
            confirmedMappings: updatedMappings,
            newlyConfirmedClientMessageIds: newlyConfirmedIds,
            duplicateCandidateCount: duplicateCandidates,
            tailPreserved: true
        )
    }

    private struct MatchOutcome {
        let serverStep: CascadeStep?
        let reason: String
    }

    private static let minWallClockEpochMs: Int64 = 1_000_000_000_000
    private static let maxBaselineDriftClockSkewMs: Int64 = 60_000
    private static let minSubstringPromptMatchLength: Int = 6

    private static func findBestServerMatch(
        turn: PendingMessageRecord,
        serverUserSteps: [CascadeStep],
        allServerSteps: [CascadeStep],
        claimedServerIndices: Set<Int>,
        source: StepMergeSource,
        remainingPendingCount: Int
    ) -> MatchOutcome? {
        let unclaimedUsers = serverUserSteps.filter { remote in
            let id = remote.clientMessageId ?? ""
            return !claimedServerIndices.contains(remote.stepIndex)
                && (!turn.isUndelivered || id.isEmpty || id == turn.clientMessageId)
        }
        let isSteer = turn.step.deliveryStrategy.isSteer
        let isHistoricalOrCacheSource = (source == .historyPage || source == .diskCache)

        // P0: Exact clientMessageId echo.
        if let exactClient = unclaimedUsers.first(where: {
            if let cid = $0.clientMessageId, !cid.isEmpty { return cid == turn.clientMessageId }
            return false
        }) {
            return MatchOutcome(serverStep: exactClient, reason: "p0_client_message_id")
        }

        // P1: Exact serverMessageId echo.
        if let expectedServerId = turn.identity.serverMessageId, !expectedServerId.isEmpty,
           let exactServer = unclaimedUsers.first(where: { $0.serverMessageId == expectedServerId }) {
            return MatchOutcome(serverStep: exactServer, reason: "p1_server_message_id")
        }

        // P3A: Primary post-baseline window excluding pre-existing user steps.
        let postBaseline = unclaimedUsers.filter { remote in
            !turn.preExistingUserStepIndices.contains(remote.stepIndex)
                && (turn.baselineMaxStepIndex >= 0 ? remote.stepIndex > turn.baselineMaxStepIndex : true)
        }
        if !postBaseline.isEmpty {
            if let strong = postBaseline.first(where: { isStrongContentAndAttachmentMatch(turn: turn, remote: $0) }) {
                return MatchOutcome(serverStep: strong, reason: "p3_strong_content_attachment")
            }
            if let compat = postBaseline.first(where: {
                isContentOrAttachmentCompatible(turn: turn, remote: $0)
                    && !hasConflictingExplicitAttachments(turn: turn, remote: $0)
            }) {
                return MatchOutcome(serverStep: compat, reason: "p3_compatible_content_or_attachment")
            }
            if !isSteer && turn.isBrandNewSession && turn.baselineMaxStepIndex < 0,
               let firstNew = postBaseline.first(where: { !hasConflictingExplicitAttachments(turn: turn, remote: $0) }) {
                return MatchOutcome(serverStep: firstNew, reason: "p3_brand_new_session_first_user")
            }
        }

        // P3B: Baseline-drift recovery (only when baseline came from an unverified summary stepCount while
        // confirmedSteps was empty — never when baselineMaxStepIndex came from confirmed server steps, never
        // on historyPage/diskCache, never below loaded bounds/pre-existing turns, and never against old
        // historical turns from before this send).
        let canAttemptBaselineDriftRecovery = turn.baselineMaxStepIndex >= 0
            && !turn.baselineFromConfirmedSteps
            && !isHistoricalOrCacheSource
        if canAttemptBaselineDriftRecovery {
            let highestPreExistingUserIndex = turn.preExistingUserStepIndices.max() ?? -1
            let minLoadedStepIndex = turn.baselineMinLoadedStepIndex ?? -1
            let tailWindowCount = max(1, remainingPendingCount)
            let tailAllowedIndices = Set(serverUserSteps.suffix(tailWindowCount).map(\.stepIndex))
            let driftCandidates = unclaimedUsers.filter { remote in
                remote.stepIndex <= turn.baselineMaxStepIndex
                    && !turn.preExistingUserStepIndices.contains(remote.stepIndex)
                    && remote.stepIndex > highestPreExistingUserIndex
                    && remote.stepIndex >= minLoadedStepIndex
                    && tailAllowedIndices.contains(remote.stepIndex)
                    && !isStaleHistoricalStepForPendingTurn(turn: turn, remote: remote, allServerSteps: allServerSteps)
                    && isBaselineDriftContentCompatible(turn: turn, remote: remote)
                    && !hasConflictingExplicitAttachments(turn: turn, remote: remote)
            }
            if !driftCandidates.isEmpty {
                let best = driftCandidates.first(where: { isStrongContentAndAttachmentMatch(turn: turn, remote: $0) })
                    ?? driftCandidates.first!
                return MatchOutcome(serverStep: best, reason: "p3_baseline_drift_recovered")
            }
        }

        // P3C: Truncated tail slice strictly past baseline with renderable/error progress (non-steer only).
        if !isSteer && !turn.isUndelivered && !isHistoricalOrCacheSource,
           turn.baselineMaxStepIndex >= 0, let firstRemote = allServerSteps.first {
            let remoteStartsAfterBaseline = firstRemote.stepIndex > turn.baselineMaxStepIndex + 1
            if remoteStartsAfterBaseline
                && allServerSteps.contains(where: { $0.stepIndex > turn.baselineMaxStepIndex && ($0.hasRenderableChatContent || $0.isErrorMessageStep) }) {
                return MatchOutcome(serverStep: nil, reason: "p3_tail_window_passed_baseline")
            }
        }

        return nil
    }

    private static func isStaleHistoricalStepForPendingTurn(
        turn: PendingMessageRecord,
        remote: CascadeStep,
        allServerSteps: [CascadeStep]
    ) -> Bool {
        let sentAtMs = turn.identity.createdAtMs
        guard sentAtMs >= minWallClockEpochMs else { return false }
        let earliestPlausibleEchoMs = sentAtMs - maxBaselineDriftClockSkewMs
        let remoteMs = Int64(remote.createdAt.timeIntervalSince1970 * 1000.0)
        if remoteMs >= minWallClockEpochMs && remoteMs < earliestPlausibleEchoMs {
            return true
        }
        // When USER_INPUT itself lacks a timestamp, inspect subsequent steps in the same turn.
        for step in allServerSteps {
            if step.stepIndex <= remote.stepIndex { continue }
            if step.type == .userInput { break }
            let stepMs = Int64(step.createdAt.timeIntervalSince1970 * 1000.0)
            if stepMs >= minWallClockEpochMs && stepMs < earliestPlausibleEchoMs {
                return true
            }
        }
        return false
    }

    private static func isBaselineDriftContentCompatible(turn: PendingMessageRecord, remote: CascadeStep) -> Bool {
        let remoteNorm = normalizePrompt(remote.userInput)
        if !turn.normalizedPrompt.isEmpty && turn.normalizedPrompt.count < minSubstringPromptMatchLength {
            if remoteNorm == turn.normalizedPrompt { return true }
            return !remoteNorm.isEmpty && containsStandaloneToken(haystack: remoteNorm, needle: turn.normalizedPrompt)
        }
        return isContentOrAttachmentCompatible(turn: turn, remote: remote)
    }

    public static func promptCompatible(normalizedOptimistic: String, remoteInput: String?) -> Bool {
        let remoteNorm = normalizePrompt(remoteInput)
        if normalizedOptimistic.isEmpty && remoteNorm.isEmpty { return true }
        if remoteNorm.isEmpty && isSyntheticAttachmentPrompt(normalizedOptimistic) { return true }
        if normalizedOptimistic.isEmpty { return !remoteNorm.isEmpty }
        if remoteNorm.isEmpty { return false }
        if remoteNorm == normalizedOptimistic { return true }
        let shorter = normalizedOptimistic.count <= remoteNorm.count ? normalizedOptimistic : remoteNorm
        let longer = normalizedOptimistic.count <= remoteNorm.count ? remoteNorm : normalizedOptimistic
        if shorter.count >= minSubstringPromptMatchLength {
            return longer.contains(shorter)
        }
        return containsStandaloneToken(haystack: longer, needle: shorter)
    }

    private static func containsStandaloneToken(haystack: String, needle: String) -> Bool {
        guard !needle.isEmpty, needle.count <= haystack.count else { return false }
        var searchStart = haystack.startIndex
        while searchStart < haystack.endIndex,
              let range = haystack.range(of: needle, range: searchStart..<haystack.endIndex) {
            let leadingOk = range.lowerBound == haystack.startIndex
                || haystack[haystack.index(before: range.lowerBound)].isWhitespace
            let trailingOk = range.upperBound == haystack.endIndex
                || haystack[range.upperBound].isWhitespace
            if leadingOk && trailingOk { return true }
            searchStart = haystack.index(after: range.lowerBound)
        }
        return false
    }

    private static func isStrongContentAndAttachmentMatch(turn: PendingMessageRecord, remote: CascadeStep) -> Bool {
        guard promptCompatible(normalizedOptimistic: turn.normalizedPrompt, remoteInput: remote.userInput) else {
            return false
        }
        let remoteSig = AttachmentMatchSignature.fromStep(remote)
        if turn.attachmentSignature.isEmpty && remoteSig.isEmpty { return true }
        if turn.attachmentSignature.isEmpty != remoteSig.isEmpty { return false }
        return attachmentsOverlapOrMatchStructure(local: turn.attachmentSignature, remote: remoteSig)
    }

    private static func isContentOrAttachmentCompatible(turn: PendingMessageRecord, remote: CascadeStep) -> Bool {
        let remoteSig = AttachmentMatchSignature.fromStep(remote)
        let remoteNorm = normalizePrompt(remote.userInput)

        if isSyntheticAttachmentPrompt(turn.normalizedPrompt) {
            if remoteNorm.isEmpty && (!remoteSig.isEmpty || !turn.attachmentSignature.isEmpty) { return true }
            if attachmentsOverlapOrMatchStructure(local: turn.attachmentSignature, remote: remoteSig) { return true }
        }
        if promptCompatible(normalizedOptimistic: turn.normalizedPrompt, remoteInput: remote.userInput) {
            return true
        }
        if (turn.normalizedPrompt.isEmpty || remoteNorm.isEmpty)
            && !turn.attachmentSignature.isEmpty
            && attachmentsOverlapOrMatchStructure(local: turn.attachmentSignature, remote: remoteSig) {
            return true
        }
        return false
    }

    private static func attachmentsOverlapOrMatchStructure(
        local: AttachmentMatchSignature,
        remote: AttachmentMatchSignature
    ) -> Bool {
        if local.isEmpty && remote.isEmpty { return true }
        if local.isEmpty || remote.isEmpty { return false }
        let remoteIds = Set(remote.localAttachmentIds)
        if local.localAttachmentIds.contains(where: { remoteIds.contains($0) }) { return true }
        let remoteUris = Set(remote.normalizedUris)
        if local.normalizedUris.contains(where: { remoteUris.contains($0) }) { return true }
        let localSpecific = Set(local.normalizedLabels.filter { !isGenericLabel($0) })
        let remoteSpecific = Set(remote.normalizedLabels.filter { !isGenericLabel($0) })
        if !localSpecific.isDisjoint(with: remoteSpecific) { return true }
        if local.count == remote.count && local.count > 0 {
            let localCats = local.mimeTypes.map { $0.split(separator: "/").first.map(String.init) ?? "" }
            let remoteCats = remote.mimeTypes.map { $0.split(separator: "/").first.map(String.init) ?? "" }
            if localCats.isEmpty || remoteCats.isEmpty || localCats == remoteCats {
                return true
            }
        }
        return false
    }

    private static func hasConflictingExplicitAttachments(turn: PendingMessageRecord, remote: CascadeStep) -> Bool {
        let local = turn.attachmentSignature
        let remoteSig = AttachmentMatchSignature.fromStep(remote)
        if local.isEmpty || remoteSig.isEmpty { return false }
        let remoteIds = Set(remoteSig.localAttachmentIds)
        if local.localAttachmentIds.contains(where: { remoteIds.contains($0) }) { return false }
        let remoteUris = Set(remoteSig.normalizedUris)
        if local.normalizedUris.contains(where: { remoteUris.contains($0) }) { return false }
        let localSpecific = Set(local.normalizedLabels.filter { !isGenericLabel($0) })
        let remoteSpecific = Set(remoteSig.normalizedLabels.filter { !isGenericLabel($0) })
        if !localSpecific.isEmpty && !remoteSpecific.isEmpty && localSpecific.isDisjoint(with: remoteSpecific) {
            return true
        }
        return false
    }

    private static func isGenericLabel(_ label: String) -> Bool {
        let lower = label.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower.isEmpty
            || lower.hasPrefix("image-")
            || lower.hasPrefix("media-")
            || lower.hasPrefix("media_")
            || lower.hasPrefix("attachment-")
            || lower.hasPrefix("photo.")
            || lower.hasPrefix("photo-")
            || lower.hasPrefix("photo_")
            || lower.hasPrefix("uploaded_media")
    }

    private static func scopeMatches(_ stored: String, _ expected: String) -> Bool {
        if stored.isEmpty || expected.isEmpty { return true }
        return stored == expected
    }

    public static func hasActiveOrPendingSteps(_ steps: [CascadeStep]) -> Bool {
        CascadeStep.hasActiveTrailingStep(in: steps)
            || steps.contains {
                $0.status == .waiting || $0.status == .blocked || $0.isQueuedInOutbox
            }
    }
}
