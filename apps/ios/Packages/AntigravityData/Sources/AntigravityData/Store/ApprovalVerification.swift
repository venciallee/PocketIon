import Foundation

/// Only a read descriptor. Never retain a decision or replay the write.
struct PendingApprovalCheck {
    let id = UUID()
    let step: CascadeStep
    let owner: String?
    let cloud: Bool
    let trajectory: String?
}

extension AntigravitySessionStore {
    static func isUncertainApproval(_ error: Error) -> Bool {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return true }
        switch error {
        case AntigravityRPCError.httpError(let code, _): return [408, 502, 503, 504].contains(code)
        case AntigravityRPCError.unauthorized, AntigravityRPCError.interactionRejected,
             AntigravityRPCError.invalidEndpoint: return false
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
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled, self?.pendingApprovalChecks[cid]?.id == check.id else { return }
            await self?.checkPendingApproval(cid)
        }
    }

    func recheckPendingApprovals() {
        guard !pendingApprovalChecks.isEmpty else { return }
        let ids = Array(pendingApprovalChecks.keys)
        Task { [weak self] in
            for cid in ids {
                guard !Task.isCancelled, self?.isNetworkingSuspended == false else { return }
                await self?.checkPendingApproval(cid)
            }
        }
    }

    func readApprovalStep(_ cid: String, step: CascadeStep, owner: String?, cloud: Bool) async throws -> CascadeStep? {
        let source = step.effectiveApprovalTargetCascadeId
        let index = step.sourceStepIndex ?? step.stepIndex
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

    public func checkPendingApproval(_ cid: String) async {
        guard !isNetworkingSuspended, isDeviceNetworkReachable, let check = pendingApprovalChecks[cid],
              checkingApprovalIDs.insert(check.id).inserted else { return }
        defer { checkingApprovalIDs.remove(check.id) }
        let step = check.step
        let source = step.effectiveApprovalTargetCascadeId
        let index = step.sourceStepIndex ?? step.stepIndex
        guard (0..<Int(Int32.max)).contains(index), !source.isEmpty else { return }
        let live: CascadeStep?
        do {
            live = try await readApprovalStep(cid, step: step, owner: check.owner, cloud: check.cloud)
        } catch {
            recordConnectionDiagnostic(code: "approval-check", detail: "step=\(index) error=\(DrawerRefreshJournal.failure(error))")
            return
        }
        guard let live, live.cascadeId == source, live.stepIndex == index,
              live.isWaitingForUser || [.done, .cancelled, .error].contains(live.status),
              check.trajectory == nil || live.sourceTrajectoryId == nil || check.trajectory == live.sourceTrajectoryId,
              pendingApprovalChecks[cid]?.id == check.id else { return }
        let sum = summaries.firstIndex { $0.cascadeId == cid }
        if let sum {
            guard summaries[sum].originInstanceUuid == check.owner else { return }
            if !step.isSubagentWaitingStep, let tid = check.trajectory,
               let current = summaries[sum].trajectoryId, tid != current { return }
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
        syncHealthRevision &+= 1
        recordConnectionDiagnostic(code: "approval-check", detail: "step=\(index) waiting=\(live.isWaitingForUser)")
    }
}
