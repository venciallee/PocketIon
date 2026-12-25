import Foundation

/// Only a read descriptor. Never retain a decision or replay the write.
struct PendingApprovalCheck {
    let id = UUID()
    let step: CascadeStep
    let owner: String?
    let cloud: Bool
    let trajectory: String?
}

/// Why the last check the user asked for did not settle an unconfirmed approval.
public enum ApprovalCheckFailure: Sendable, Equatable {
    case hostUnreachable
    case signInRequired
    case timedOut
    /// The host answered, but not yet with the outcome of this request.
    case noResult
    case other

    init(_ error: Error) {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            self = .hostUnreachable
            return
        }
        switch error {
        case AntigravityRPCError.unauthorized: self = .signInRequired
        case AntigravityRPCError.httpError(let code, _):
            switch code {
            case 401, 403: self = .signInRequired
            case 408, 504: self = .timedOut
            case 502, 503: self = .hostUnreachable
            default: self = .other
            }
        default: self = .other
        }
    }
}

/// What the "Check status" control of one conversation shows.
public struct ApprovalCheckProgress: Sendable, Equatable {
    public var isChecking = false
    public var failure: ApprovalCheckFailure?
}

/// Short hold after a 200 approval acknowledgement so in-flight stream frames or step pages
/// serialized on Desktop *before* the approval landed cannot resurrect the same WAITING card.
struct AcknowledgedApprovalHold {
    let gate: CascadeStep
    let resolvedStatus: CortexStepStatus
    let stepCountBaseline: Int
    let acknowledgedAt: Date
}

extension CascadeStep {
    func samePendingApprovalAction(as other: CascadeStep) -> Bool {
        guard effectiveApprovalTargetCascadeId == other.effectiveApprovalTargetCascadeId,
              (sourceStepIndex ?? stepIndex) == (other.sourceStepIndex ?? other.stepIndex),
              other.isWaitingForUser else {
            return false
        }
        if let lhsTid = sourceTrajectoryId, !lhsTid.isEmpty,
           let rhsTid = other.sourceTrajectoryId, !rhsTid.isEmpty,
           lhsTid != rhsTid {
            return false
        }
        guard let expected = effectiveRequestedInteraction,
              let actual = other.effectiveRequestedInteraction,
              expected.kind == actual.kind else {
            return false
        }
        let expectedCmd = expected.runCommand?.proposedCommandLine ?? runCommand?.commandLine
        let actualCmd = actual.runCommand?.proposedCommandLine ?? other.runCommand?.commandLine
        if expectedCmd != nil || actualCmd != nil {
            let trimmedExpected = expectedCmd?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let trimmedActual = actualCmd?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return !trimmedExpected.isEmpty
                && trimmedExpected == trimmedActual
                && (expected.runCommand?.cwd ?? runCommand?.cwd) == (actual.runCommand?.cwd ?? other.runCommand?.cwd)
        }
        return expected == actual
    }
}

extension AntigravitySessionStore {
    func rememberAcknowledgedApproval(
        cascadeId: String,
        gate: CascadeStep,
        resolvedStatus: CortexStepStatus,
        stepCountBaseline: Int? = nil
    ) {
        guard !cascadeId.isEmpty else { return }
        let baseline = stepCountBaseline
            ?? summaries.first(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            })?.stepCount
            ?? (gate.stepIndex + 1)
        let entry = AcknowledgedApprovalHold(
            gate: gate,
            resolvedStatus: resolvedStatus,
            stepCountBaseline: baseline,
            acknowledgedAt: acknowledgedApprovalClock()
        )
        var kept = (acknowledgedApprovalsByCascadeId[cascadeId] ?? []).filter {
            !($0.gate.stepIndex == gate.stepIndex
                && $0.gate.effectiveApprovalTargetCascadeId == gate.effectiveApprovalTargetCascadeId)
        }
        kept.append(entry)
        if kept.count > 16 {
            kept = Array(kept.suffix(16))
        }
        acknowledgedApprovalsByCascadeId[cascadeId] = kept
    }

    /// Suppresses stale pre-approval `WAITING`/`BLOCKED` summary updates on Home during the short
    /// post-acknowledgement window while immediately retiring if stepCount advances or a distinct
    /// newer waiting gate arrives.
    func holdAcknowledgedSummaryApproval(cascadeId: String, summary: CascadeSummary) -> (summary: CascadeSummary, held: Bool) {
        guard !cascadeId.isEmpty else { return (summary, false) }
        let matchedKey: String? = {
            if acknowledgedApprovalsByCascadeId[cascadeId] != nil { return cascadeId }
            return acknowledgedApprovalsByCascadeId.keys.first(where: {
                AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
            })
        }()
        guard let key = matchedKey,
              let entries = acknowledgedApprovalsByCascadeId[key],
              !entries.isEmpty else {
            return (summary, false)
        }
        let now = acknowledgedApprovalClock()
        let active = entries.filter {
            let age = now.timeIntervalSince($0.acknowledgedAt)
            return age >= 0 && age <= acknowledgedApprovalHoldSeconds
        }
        if active.count != entries.count {
            if active.isEmpty {
                acknowledgedApprovalsByCascadeId.removeValue(forKey: key)
            } else {
                acknowledgedApprovalsByCascadeId[key] = active
            }
        }
        guard let latest = active.last else { return (summary, false) }
        let ackKeys = Set(active.map { $0.gate.waitingInteractionKey })
        let hasDistinctNewerWaiting = summary.stepCount > latest.stepCountBaseline
            || summary.pendingWaitingSteps.contains { ws in
                ws.isWaitingForUser && !ackKeys.contains(ws.waitingInteractionKey)
            }
        if hasDistinctNewerWaiting
            || summary.status == .done
            || summary.status == .error
            || summary.status == .cancelled {
            return (summary, false)
        }
        guard summary.status == .waiting || summary.status == .blocked else {
            return (summary, false)
        }
        var copy = summary
        let targetStatus: CortexStepStatus = (latest.resolvedStatus == .cancelled) ? .cancelled : .inProgress
        copy.status = targetStatus
        copy.pendingWaitingSteps = summary.pendingWaitingSteps.filter { !ackKeys.contains($0.waitingInteractionKey) }
        copy.blockedSubagentCount = copy.pendingWaitingSteps.filter(\.isSubagentWaitingStep).count
        copy.pendingInteractionTitle = nil
        return (copy, true)
    }

    func holdAcknowledgedApprovals(cascadeId: String, steps: [CascadeStep]) -> [CascadeStep] {
        guard !cascadeId.isEmpty,
              let entries = acknowledgedApprovalsByCascadeId[cascadeId],
              !entries.isEmpty else {
            return steps
        }
        let now = acknowledgedApprovalClock()
        let active = entries.filter {
            let age = now.timeIntervalSince($0.acknowledgedAt)
            return age >= 0 && age <= acknowledgedApprovalHoldSeconds
        }
        if active.count != entries.count {
            if active.isEmpty {
                acknowledgedApprovalsByCascadeId.removeValue(forKey: cascadeId)
            } else {
                acknowledgedApprovalsByCascadeId[cascadeId] = active
            }
        }
        guard !active.isEmpty else { return steps }
        return steps.map { step in
            guard let held = active.first(where: {
                $0.gate.stepIndex == step.stepIndex && $0.gate.samePendingApprovalAction(as: step)
            }) else {
                return step
            }
            var copy = step
            copy.status = held.resolvedStatus
            return copy
        }
    }
    static func isUncertainApproval(_ error: Error) -> Bool {
        if OutboxWaitPolicy.isNotSent(error) { return false }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return true }
        switch error {
        case AntigravityRPCError.httpError(let code, _): return [408, 502, 503, 504].contains(code)
        case AntigravityRPCError.unauthorized, AntigravityRPCError.interactionRejected,
             AntigravityRPCError.interactionRejectedDetail, AntigravityRPCError.invalidEndpoint: return false
        default: return true
        }
    }

    public func approvalNeedsCheck(_ cid: String) -> Bool {
        pendingApprovalChecks[cid] != nil
    }

    func beginApprovalCheck(_ cid: String, step: CascadeStep, summary: CascadeSummary?) {
        guard pendingApprovalChecks[cid] == nil else { return }
        let check = PendingApprovalCheck(
            step: step, owner: summary?.originInstanceUuid,
            cloud: resolveEffectiveCloudRuntime(for: cid, summary: summary),
            trajectory: step.isSubagentWaitingStep ? step.sourceTrajectoryId : (step.sourceTrajectoryId ?? summary?.trajectoryId)
        )
        pendingApprovalChecks[cid] = check
        syncHealthRevision &+= 1
        recordConnectionDiagnostic(code: "approval-unknown", detail: "host=\(DrawerRefreshJournal.tag(check.owner ?? "")) step=\(step.stepIndex)")
        approvalCheckProgressByCascadeId.removeValue(forKey: cid)
        scheduleApprovalCheck(cid, check, after: Self.approvalCheckDelays)
    }

    /// Asks the hosts again what became of the decisions they did not acknowledge. `nil` asks every host.
    func recheckPendingApprovals(on hostIds: Set<String>? = nil) {
        for (cid, check) in pendingApprovalChecks where hostIds?.contains(approvalCheckHostId(check)) ?? true {
            scheduleApprovalCheck(cid, check, after: [0] + Self.approvalCheckDelays)
        }
    }

    private func approvalCheckHostId(_ check: PendingApprovalCheck) -> String {
        check.owner ?? (check.cloud ? "cloud" : activeHost.instanceId)
    }

    /// A few bounded reads, further and further apart, so a weak network settles by itself without a retry storm.
    private static let approvalCheckDelays: [Double] = [1.5, 4.5, 10, 20]

    private func scheduleApprovalCheck(_ cid: String, _ check: PendingApprovalCheck, after delays: [Double]) {
        let round = UUID()
        approvalCheckRounds[check.id] = round
        Task { [weak self] in
            defer {
                if let self, self.approvalCheckRounds[check.id] == round { self.approvalCheckRounds.removeValue(forKey: check.id) }
            }
            for delay in delays {
                if delay > 0 { try? await Task.sleep(for: .seconds(delay)) }
                // A read that started before the host dropped may still be running. Its failure must not end this round.
                while !Task.isCancelled, self?.checkingApprovalIDs.contains(check.id) == true {
                    try? await Task.sleep(for: .milliseconds(200))
                }
                // A host that dropped is asked again as soon as it answers. See `applyKmpDisplayStatus`.
                guard !Task.isCancelled, let self, self.approvalCheckRounds[check.id] == round,
                      !self.isNetworkingSuspended, self.isDeviceNetworkReachable,
                      self.pendingApprovalChecks[cid]?.id == check.id,
                      self.kmpDisplayStatusByHost[self.approvalCheckHostId(check)] != .reconnecting else { return }
                if await self.runApprovalCheck(cid).failure == .signInRequired { return }
            }
        }
    }

    public func approvalCheckProgress(_ cid: String) -> ApprovalCheckProgress {
        approvalCheckProgressByCascadeId[cid] ?? ApprovalCheckProgress()
    }

    /// The user's own "Check status". When it does not settle the approval, it says why.
    public func requestApprovalCheck(_ cid: String) async {
        guard let check = pendingApprovalChecks[cid] else { return }
        let isHostLost = !isDeviceNetworkReachable || kmpDisplayStatusByHost[approvalCheckHostId(check)] == .reconnecting
        let failure = isHostLost ? .hostUnreachable : await runApprovalCheck(cid).failure
        guard let failure, pendingApprovalChecks[cid]?.id == check.id else { return }
        approvalCheckProgressByCascadeId[cid] = ApprovalCheckProgress(failure: failure)
    }

    func readApprovalStep(_ cid: String, step: CascadeStep, owner: String?, cloud: Bool) async throws -> CascadeStep? {
        try await readApprovalStep(cid, source: step.effectiveApprovalTargetCascadeId,
            index: step.sourceStepIndex ?? step.stepIndex, owner: owner, cloud: cloud)
    }

    func readApprovalStep(
        _ cid: String, source: String, index: Int, owner: String?, cloud: Bool
    ) async throws -> CascadeStep? {
        guard (0..<Int(Int32.max)).contains(index), !source.isEmpty else { return nil }
        if let engine = kmpEngine {
            return try await engine.checkApprovalStep(cascadeId: cid, sourceCascadeId: source,
                index: index, origin: owner, isCloud: cloud)
        } else if let client = rpcClient {
            let pinned = await client.pinnedInstance(for: source)
            guard cloud || client.channel != .cloudRelay ||
                (owner != nil && (pinned ?? owner) == owner) else { return nil }
            return try await client.fetchBoundedHistoryPage(
                cascadeId: source, startIndex: index, endIndexExclusive: index + 1,
                isCloud: cloud, instanceUuidOverride: owner, timeoutSeconds: 5
            ).first { $0.stepIndex == index }
        } else { return nil }
    }

    /// Puts `current`, which the host waits for now, in place of the copies of its step on this device. A refused
    /// decision asks the user to look again, and that only helps when the screen then shows the current request.
    func showCurrentRequest(_ current: CascadeStep, cascadeId cid: String) {
        guard current.isWaitingForUser else { return }
        let reference = ApprovalRequestReference(step: current)
        rememberUnreadRequest(reference, cascadeId: cid)
        func refreshed(_ copies: [CascadeStep]) -> [CascadeStep] {
            copies.map { copy in
                guard reference.waitsAtSameStep(as: copy) else { return copy }
                var step = current
                step.stepIndex = copy.stepIndex
                step.subagentRole = copy.subagentRole
                step.subagentTypeName = copy.subagentTypeName
                return step
            }
        }
        if let steps = stepsByCascadeId[cid] { stepsByCascadeId[cid] = refreshed(steps) }
        if let steps = confirmedServerStepsByCascadeId[cid] { confirmedServerStepsByCascadeId[cid] = refreshed(steps) }
        if let steps = pendingSubagentWaitingStepsByCascadeId[cid] {
            pendingSubagentWaitingStepsByCascadeId[cid] = refreshed(steps)
        }
        if let index = summaries.firstIndex(where: { $0.cascadeId == cid }) {
            summaries[index].pendingWaitingSteps = refreshed(summaries[index].pendingWaitingSteps)
        }
        syncHealthRevision &+= 1
    }

    /// A request that replaced another one on the screen, under the finger that decided about the old one.
    struct UnreadRequest {
        let cascadeId: String
        let request: ApprovalRequestReference
        let since: Date

        func isUnread(at now: Date) -> Bool {
            (0..<AntigravitySessionStore.unreadRequestHold).contains(now.timeIntervalSince(since))
        }
    }

    /// How long, in seconds, an Allow is held off a request that replaced another one, so a double tap can't
    /// reach it.
    nonisolated static let unreadRequestHold: TimeInterval = 1

    /// The agent stops at a waiting step, so it is near the end. This runs on the main thread for every streamed
    /// frame, and looking at every step of a long conversation there would make scrolling stutter.
    private static let stepsThatMayWait = 100

    /// Remembers when a sync puts another request in the open chat under the finger that decides about the old one.
    func noteReplacedRequest(before: [CascadeStep]?, after: [CascadeStep]?) {
        guard let before, let after, !Self.sameStepArrayBuffer(before, after) else { return }
        let shown = before.suffix(Self.stepsThatMayWait).filter(\.isWaitingForUser)
        guard !shown.isEmpty else { return }
        for step in after.suffix(Self.stepsThatMayWait) where step.isWaitingForUser {
            let isReplacement = shown.contains { old in
                old.stepIndex == step.stepIndex && old != step
                    && ApprovalRequestReference(step: old).isContradicted(by: step)
            }
            if isReplacement {
                rememberUnreadRequest(ApprovalRequestReference(step: step), cascadeId: activeCascadeId)
            }
        }
    }

    private func rememberUnreadRequest(_ request: ApprovalRequestReference, cascadeId: String) {
        let now = Date()
        unreadRequests = unreadRequests.filter { $0.isUnread(at: now) }
            + [UnreadRequest(cascadeId: cascadeId, request: request, since: now)]
    }

    /// Whether `decision` would allow a request that nobody can have read yet.
    func allowsUnreadRequest(_ decision: InteractionDecision, step: CascadeStep, cascadeId: String) -> Bool {
        switch decision {
        case .reject, .answerQuestion: false
        default: hasJustReplacedAnother(step, cascadeId: cascadeId)
        }
    }

    private func hasJustReplacedAnother(_ step: CascadeStep, cascadeId: String) -> Bool {
        let now = Date()
        return unreadRequests.contains {
            $0.cascadeId == cascadeId && $0.isUnread(at: now) && $0.request.waitsAtSameStep(as: step)
        }
    }

    /// The host settled `step` or waits for something else there, so what is shown has to be read again.
    func refreshRefusedRequest(_ step: CascadeStep, cascadeId cid: String, summary: CascadeSummary?, after error: Error) {
        guard case AntigravityRPCError.httpError(409, _) = error else { return }
        Task { [weak self] in
            guard let self else { return }
            do {
                let live = try await readApprovalStep(
                    cid, step: step, owner: summary?.originInstanceUuid,
                    cloud: resolveEffectiveCloudRuntime(for: cid, summary: summary)
                )
                guard let live else { return }
                showCurrentRequest(ApprovalRequestReference(step: step).listed(by: cid, live), cascadeId: cid)
            } catch {
                recordConnectionDiagnostic(
                    code: "approval-check",
                    detail: "step=\(step.stepIndex) error=\(DrawerRefreshJournal.failure(error))"
                )
            }
        }
    }

    /// `allowWhileSuspended` is for Watch requests, which prepare their own background transport.
    /// Returns the error when the result could not be read.
    @discardableResult
    public func checkPendingApproval(_ cid: String, allowWhileSuspended: Bool = false) async -> (any Error)? {
        guard case .failed(let error) = await runApprovalCheck(cid, allowWhileSuspended: allowWhileSuspended) else { return nil }
        return error
    }

    private enum ApprovalCheckOutcome {
        case settled
        /// Nothing was asked: no approval is open, the same check already runs, or there is no network.
        case notAsked
        /// The host answered, but not yet with the outcome of this request.
        case noResult
        case failed(any Error)

        var failure: ApprovalCheckFailure? {
            switch self {
            case .settled, .notAsked: nil
            case .noResult: .noResult
            case .failed(let error): ApprovalCheckFailure(error)
            }
        }
    }

    private func runApprovalCheck(_ cid: String, allowWhileSuspended: Bool = false) async -> ApprovalCheckOutcome {
        guard allowWhileSuspended || !isNetworkingSuspended, isDeviceNetworkReachable, let check = pendingApprovalChecks[cid],
              checkingApprovalIDs.insert(check.id).inserted else { return .notAsked }
        let lastFailure = approvalCheckProgressByCascadeId[cid]?.failure
        approvalCheckProgressByCascadeId[cid] = ApprovalCheckProgress(isChecking: true)
        let outcome = await askForApprovalOutcome(cid, check: check)
        checkingApprovalIDs.remove(check.id)
        // An automatic round stays quiet, unless a reason from the user's own check is on screen: that one is kept up to date.
        let isStillOpen = pendingApprovalChecks[cid]?.id == check.id
        let shownFailure = isStillOpen && lastFailure != nil ? outcome.failure ?? lastFailure : nil
        approvalCheckProgressByCascadeId[cid] = shownFailure.map { ApprovalCheckProgress(failure: $0) }
        return outcome
    }

    private func askForApprovalOutcome(_ cid: String, check: PendingApprovalCheck) async -> ApprovalCheckOutcome {
        let step = check.step
        let source = step.effectiveApprovalTargetCascadeId
        let index = step.sourceStepIndex ?? step.stepIndex
        guard (0..<Int(Int32.max)).contains(index), !source.isEmpty else { return .noResult }
        let live: CascadeStep?
        do {
            live = try await readApprovalStep(cid, step: step, owner: check.owner, cloud: check.cloud)
        } catch {
            recordConnectionDiagnostic(code: "approval-check", detail: "step=\(index) error=\(DrawerRefreshJournal.failure(error))")
            return .failed(error)
        }
        guard let live, live.cascadeId == source, live.stepIndex == index,
              live.isWaitingForUser || [.done, .cancelled, .error].contains(live.status),
              check.trajectory == nil || live.sourceTrajectoryId == nil || check.trajectory == live.sourceTrajectoryId,
              pendingApprovalChecks[cid]?.id == check.id else { return .noResult }
        let sum = summaries.firstIndex { $0.cascadeId == cid }
        if let sum {
            guard summaries[sum].originInstanceUuid == check.owner else { return .noResult }
            if !step.isSubagentWaitingStep, let tid = check.trajectory,
               let current = summaries[sum].trajectoryId, tid != current { return .noResult }
        }
        // Never replace the conversation with a one-step page or turn DONE into approval success.
        let hostId = check.owner ?? (check.cloud ? "cloud" : activeHost.instanceId)
        if !step.isSubagentWaitingStep {
            approvalSyncCoordinator.onStepPageReceived(
                hostId: hostId, cascadeId: cid, steps: [live],
                coveredStartIndex: index, coveredEndExclusive: index + 1,
                generation: hostSyncHealthTracker.currentGeneration(hostId: hostId),
                accountId: activeAuthUser.isEmpty ? "default" : activeAuthUser,
                trajectoryRevision: check.trajectory
            )
        }
        let key = step.waitingInteractionKey
        var replacement = live
        if step.isSubagentWaitingStep {
            replacement = step
            replacement.status = live.status
            replacement.requestedInteraction = live.requestedInteraction
            replacement.runCommand = live.runCommand
        }
        if let pos = stepsByCascadeId[cid]?.firstIndex(where: {
            $0.waitingInteractionKey == key && $0.isWaitingForUser && $0.effectiveRequestedInteraction == step.effectiveRequestedInteraction
        }) {
            stepsByCascadeId[cid]?[pos] = replacement
            if let pos = confirmedServerStepsByCascadeId[cid]?.firstIndex(where: { $0.waitingInteractionKey == key && $0.isWaitingForUser }) {
                confirmedServerStepsByCascadeId[cid]?[pos] = replacement
            }
        }
        func reconcile(_ steps: [CascadeStep]) -> [CascadeStep] {
            steps.compactMap { item in
                guard item.waitingInteractionKey == key, item.effectiveRequestedInteraction == step.effectiveRequestedInteraction else { return item }
                return live.isWaitingForUser ? replacement : nil
            }
        }
        if let children = pendingSubagentWaitingStepsByCascadeId[cid] {
            pendingSubagentWaitingStepsByCascadeId[cid] = reconcile(children)
        }
        if let sum {
            let remaining = reconcile(summaries[sum].pendingWaitingSteps)
            summaries[sum].pendingWaitingSteps = remaining
            summaries[sum].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
            if !live.isWaitingForUser && remaining.isEmpty && waitingStep(forCascadeId: cid) == nil {
                if [.waiting, .blocked].contains(summaries[sum].status) {
                    summaries[sum].status = .inProgress
                }
                summaries[sum].pendingInteractionTitle = nil
                stepConfirmedWaitingCascadeIds.remove(cid)
            }
        }
        pendingApprovalChecks.removeValue(forKey: cid)
        approvalCheckRounds.removeValue(forKey: check.id)
        syncHealthRevision &+= 1
        recordConnectionDiagnostic(code: "approval-check", detail: "step=\(index) waiting=\(live.isWaitingForUser)")
        return .settled
    }
}
