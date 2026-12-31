import Foundation
import XCTest
@testable import AntigravityData

@MainActor
final class P0ApprovalSyncReliabilityTests: XCTestCase {

    // MARK: - Synthetic Fixture Helpers

    private func makeSummary(
        cascadeId: String,
        hostId: String = "host-alpha",
        hostName: String = "Dev Mac A",
        status: CortexStepStatus = .inProgress,
        stepCount: Int = 110,
        updatedAt: Date = Date(),
        pendingTitle: String? = nil,
        pendingWaitingSteps: [CascadeStep] = [],
        isUnread: Bool = false
    ) -> CascadeSummary {
        CascadeSummary(
            cascadeId: cascadeId,
            title: "Sample Task \(cascadeId)",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            branchName: "main",
            status: status,
            stepCount: stepCount,
            currentStepIndex: max(1, stepCount),
            totalSteps: max(1, stepCount),
            updatedAt: updatedAt,
            statusSubtitle: status == .inProgress ? "Running · Step \(stepCount)" : "\(stepCount) steps",
            isUnread: isUnread,
            pendingInteractionTitle: pendingTitle,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true,
            pendingWaitingSteps: pendingWaitingSteps
        )
    }

    private func makeWaitingStep(
        cascadeId: String,
        stepIndex: Int,
        commandLine: String = "swift test",
        isSubagent: Bool = false,
        subagentCascadeId: String? = nil
    ) -> CascadeStep {
        let req = RequestedInteraction(
            kind: .runCommand,
            runCommand: RunCommandInteractionSpec(
                proposedCommandLine: commandLine,
                cwd: "~/sample-svc"
            ),
            rawMemberKey: "runCommand"
        )
        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-\(stepIndex)",
                commandLine: commandLine,
                proposedCommandLine: commandLine,
                cwd: "~/sample-svc"
            ),
            requestedInteraction: req,
            sourceStepIndex: isSubagent ? stepIndex : nil,
            sourceCascadeId: isSubagent ? (subagentCascadeId ?? "\(cascadeId)-sub-1") : nil,
            subagentRole: isSubagent ? "Test Runner" : nil
        )
    }

    private func makeDoneStep(
        cascadeId: String,
        stepIndex: Int,
        type: CortexStepType = .plannerResponse,
        text: String = "Completed step"
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: type,
            status: .done,
            userInput: type == .userInput ? text : nil,
            plannerResponse: type == .plannerResponse ? PlannerResponsePayload(response: text) : nil
        )
    }

    // MARK: - Section 13.1: Original Incident Reproduction

    /// Reproduces the exact P0 production incident:
    /// - Host A: Desktop stepCount = 122, phone cached stepCount = 110, Summary = RUNNING, Step 121 = WAITING
    /// - Host A previously hit TUNNEL_UNAVAILABLE, list reports Online, cached old Running data
    /// - Host B has healthy heartbeat & healthy push stream
    /// - App returns from background while user stays on Home (activeCascadeId empty, never opens chat)
    /// Verifies all 6 acceptance criteria:
    /// 1. Host B online never masks Host A sync failure/staleness
    /// 2. Host A recovery triggers automatic bounded catch-up
    /// 3. User does not open the conversation
    /// 4. Step 121 WAITING is automatically discovered
    /// 5. Home shows pending approval card & matching needsYouCount
    /// 6. No full history offset=0 fetch occurs
    func testOriginalIncidentRepro_HostBHealthyDoesNotMaskHostA_ForegroundCatchUpDiscoversStep121WithoutOpeningChat() async {
        var now = Date(timeIntervalSince1970: 1_700_000_000)
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.activeCascadeId = ""
        store.selectedHostScope = .localHost(id: "host-a", name: "Dev Mac A")
        store.activeHost = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "Dev Mac A",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/host-a")!,
            isOnline: true
        )

        // Seed initial stale local state on Host A (steps 0..109 -> localExtent = 110, summary RUNNING)
        let cid = "cas-incident-122"
        store.stepsByCascadeId[cid] = [makeDoneStep(cascadeId: cid, stepIndex: 109)]
        store.summaries = [
            makeSummary(cascadeId: cid, hostId: "host-a", hostName: "Dev Mac A", status: .inProgress, stepCount: 110, updatedAt: now.addingTimeInterval(-469)),
            makeSummary(cascadeId: "cas-host-b", hostId: "host-b", hostName: "Dev Mac B", status: .done, stepCount: 12, updatedAt: now)
        ]
        // Seed local step extent into coordinator
        store.approvalSyncCoordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [makeDoneStep(cascadeId: cid, stepIndex: 109)],
            coveredStartIndex: 100,
            coveredEndExclusive: 110,
            totalStepCount: 110,
            now: now.addingTimeInterval(-469)
        )

        // Host A had TUNNEL_UNAVAILABLE; list later reported online; Host B heartbeat & stream are healthy
        store.hostSyncHealthTracker.recordSyncFailure(hostId: "host-a", reason: "tunnel-unavailable", isTunnelUnavailable: true)
        store.hostSyncHealthTracker.recordHostListOnlineHint(hostId: "host-a")
        store.hostSyncHealthTracker.recordHeartbeatProbeSuccess(hostId: "host-b", now: now)
        store.hostSyncHealthTracker.recordStreamFrame(hostId: "host-b", hasBusinessPayload: true, now: now)

        // Expectation 1: Host B healthy MUST NOT mark Host A fresh!
        let hostAHealthBefore = store.hostSyncHealthTracker.evaluateStaleness(
            hostId: "host-a",
            hasRunningConversations: true,
            now: now
        )
        let hostBHealth = store.hostSyncHealthTracker.snapshot(hostId: "host-b")
        XCTAssertEqual(hostBHealth.syncState, .fresh)
        XCTAssertNotEqual(hostAHealthBefore.syncState, .fresh, "Host B online must never mask Host A sync staleness")
        XCTAssertTrue(hostAHealthBefore.syncState == .stale || hostAHealthBefore.syncState == .degraded || hostAHealthBefore.syncState == .unavailable)

        // App goes to background & returns to foreground; Desktop summary reports RUNNING with stepCount = 122
        store.approvalSyncCoordinator.markHostCatchUpDebt(hostId: "host-a", reason: "app-background", now: now)
        now = now.addingTimeInterval(5)
        let runningSummaryAt122 = makeSummary(
            cascadeId: cid,
            hostId: "host-a",
            hostName: "Dev Mac A",
            status: .inProgress, // Desktop emits RUNNING even while Step 121 is WAITING!
            stepCount: 122,
            updatedAt: now
        )
        store.summaries = [runningSummaryAt122, store.summaries[1]]
        store.approvalSyncCoordinator.onSummaryBatchReceived(
            hostId: "host-a",
            summaries: [runningSummaryAt122],
            source: .summaryRpc,
            now: now
        )

        // Track fetched ranges to prove NO full offset=0 history fetch occurs
        actor FetchRecorder {
            var ranges: [(cid: String, start: Int, end: Int, hostId: String)] = []
            func record(cid: String, start: Int, end: Int, hostId: String) {
                ranges.append((cid, start, end, hostId))
            }
            func all() -> [(cid: String, start: Int, end: Int, hostId: String)] { ranges }
        }
        let recorder = FetchRecorder()
        let step121Waiting = makeWaitingStep(cascadeId: cid, stepIndex: 121, commandLine: "pytest -q")

        // Expectation 2 & 3: Foreground catch-up runs WITHOUT opening the chat (activeCascadeId == "")
        let verified = await store.runBoundedRunningApprovalCatchUp(
            reason: .foregroundRecovery,
            targetHostId: "host-a",
            stepFetcherOverride: { fetchCid, startIdx, endIdx, hostId in
                await recorder.record(cid: fetchCid, start: startIdx, end: endIdx, hostId: hostId)
                return [step121Waiting]
            }
        )
        XCTAssertEqual(verified, 1)

        // Expectation 6: Bounded delta range [108, 122) — NEVER offset = 0!
        let calls = await recorder.all()
        XCTAssertEqual(calls.count, 1)
        XCTAssertEqual(calls[0].cid, cid)
        XCTAssertEqual(calls[0].hostId, "host-a")
        XCTAssertGreaterThan(calls[0].start, 0, "Must never trigger full offset=0 fetch")
        XCTAssertLessThanOrEqual(calls[0].end - calls[0].start, ApprovalSyncCoordinator.defaultMaxBoundedCatchUpSteps)

        // Expectation 4 & 5: Step 121 WAITING discovered, Home cards AND needsYouCount match, not in Running!
        let waitingCards = store.waitingApprovalSummaries(for: .localHost(id: "host-a", name: "Dev Mac A"))
        let runningCards = store.runningHomeSummaries(for: .localHost(id: "host-a", name: "Dev Mac A"))
        XCTAssertEqual(waitingCards.map(\.cascadeId), [cid])
        XCTAssertEqual(store.needsYouCount(for: .localHost(id: "host-a", name: "Dev Mac A")), 1)
        XCTAssertTrue(runningCards.isEmpty, "Waiting conversation must not also appear in Running list")
        XCTAssertEqual(store.activeCascadeId, "", "User never opened the conversation")
    }

    func testFailedBackgroundStepReadsDoNotMarkALiveHostDelayed() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.activeCascadeId = ""
        store.summaries = (1...3).map { makeSummary(cascadeId: "cas-failed-read-\($0)", hostId: "host-a", stepCount: 20 + $0) }
        let tracker = store.hostSyncHealthTracker
        tracker.recordStreamFrame(hostId: "host-a", hasBusinessPayload: true)

        let verified = await store.runBoundedRunningApprovalCatchUp(
            reason: .foregroundRecovery,
            targetHostId: "host-a",
            stepFetcherOverride: { _, _, _, _ in throw URLError(.timedOut) }
        )
        XCTAssertEqual(verified, 0)
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").consecutiveSyncFailures, 1, "Reads that fail in one pass are one failed attempt")
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").syncState, .fresh)

        // A second failure in a row, or a dropped stream, is still reported.
        tracker.recordSyncFailure(hostId: "host-a", reason: "rpc-error")
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").syncState, .stale)
        tracker.recordStreamFrame(hostId: "host-a", hasBusinessPayload: true)
        tracker.recordStreamDisconnected(hostId: "host-a")
        tracker.recordSyncFailure(hostId: "host-a", reason: "rpc-error")
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").syncState, .degraded)
    }

    // MARK: - T01, T02, T03, T04, T05, T06: Running Approval Discovery & Recovery

    func testT01_T02_T03_RunningWithUnchangedStepCountMutatingToWaitingIsDiscovered() async {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        let cid = "cas-t03-same-count"

        // Verified at t=0 with stepCount=50, step 49 was IN_PROGRESS (no waiting yet)
        let s50 = makeSummary(cascadeId: cid, hostId: "host-a", status: .inProgress, stepCount: 50, updatedAt: base)
        coordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [s50], now: base)
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [makeDoneStep(cascadeId: cid, stepIndex: 49)],
            coveredStartIndex: 40,
            coveredEndExclusive: 50,
            totalStepCount: 50,
            now: base
        )

        // Advance 35s without stepCount changing (T03: same stepCount, step 49 mutated to WAITING on Desktop)
        let t35 = base.addingTimeInterval(35)
        let plan = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [s50],
            reason: .runningStaleCheck,
            now: t35
        )
        XCTAssertEqual(plan.count, 1, "Running conversation unverified >30s must be scheduled even when stepCount is unchanged")
        XCTAssertEqual(plan[0].cascadeId, cid)
        XCTAssertGreaterThan(plan[0].fetchStartIndex, 0)
        XCTAssertLessThanOrEqual(plan[0].fetchCount, ApprovalSyncCoordinator.defaultMaxBoundedCatchUpSteps)

        // Bounded tail check discovers step 49 is now WAITING
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [makeWaitingStep(cascadeId: cid, stepIndex: 49, commandLine: "npm test")],
            coveredStartIndex: plan[0].fetchStartIndex,
            coveredEndExclusive: 50,
            totalStepCount: 50,
            now: t35
        )
        XCTAssertTrue(coordinator.hasPendingApproval(cascadeId: cid, hostId: "host-a"))
    }

    func testT05_T06_T07_T08_T25_HostSyncHealthSeparatesTransportFromBusinessSync() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let tracker = HostSyncHealthTracker(clock: { base })

        // T07: List reports online, tunnel unavailable -> NOT fresh!
        tracker.recordSyncFailure(hostId: "host-a", reason: "tunnel-unavailable", isTunnelUnavailable: true)
        tracker.recordHostListOnlineHint(hostId: "host-a")
        XCTAssertNotEqual(tracker.snapshot(hostId: "host-a").syncState, .fresh)

        // Heartbeat probe success MUST NOT reset lastSummaryVerifiedAt or lastApprovalVerifiedAt
        tracker.recordHeartbeatProbeSuccess(hostId: "host-a", now: base)
        XCTAssertNil(tracker.snapshot(hostId: "host-a").lastSummaryVerifiedAt)
        XCTAssertNil(tracker.snapshot(hostId: "host-a").lastApprovalVerifiedAt)

        // Cache hit MUST NOT count as server verification
        tracker.recordSummaryVerified(hostId: "host-a", fromCache: true, now: base)
        tracker.recordApprovalVerified(hostId: "host-a", fromCache: true, now: base)
        XCTAssertNil(tracker.snapshot(hostId: "host-a").lastSummaryVerifiedAt)
        XCTAssertNil(tracker.snapshot(hostId: "host-a").lastApprovalVerifiedAt)

        // Stream connected without frame MUST NOT mark fresh
        tracker.recordStreamConnected(hostId: "host-a")
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").syncState, .syncing)

        // T06: Stream healthy at t=0, silent for 60s with running conversation -> STALE/DEGRADED
        tracker.recordStreamFrame(hostId: "host-a", hasBusinessPayload: true, now: base)
        tracker.recordApprovalVerified(hostId: "host-a", fromCache: false, pendingCatchUpCount: 0, staleConversationCount: 0, now: base)
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").syncState, .fresh)
        let afterSilence = tracker.evaluateStaleness(
            hostId: "host-a",
            hasRunningConversations: true,
            now: base.addingTimeInterval(60)
        )
        XCTAssertTrue(afterSilence.syncState == .stale || afterSilence.syncState == .degraded)

        // T08: Host B healthy stream NEVER fixes Host A
        tracker.recordStreamFrame(hostId: "host-b", hasBusinessPayload: true, now: base.addingTimeInterval(60))
        XCTAssertEqual(tracker.snapshot(hostId: "host-b").syncState, .fresh)
        XCTAssertNotEqual(tracker.snapshot(hostId: "host-a").syncState, .fresh)

        // T25: Auth invalidation (401/403) -> UNAVAILABLE + authInvalidated == true (never misreports "no approvals")
        tracker.recordSyncFailure(hostId: "host-a", reason: "auth-invalid", isAuthInvalidated: true)
        XCTAssertTrue(tracker.snapshot(hostId: "host-a").authInvalidated)
        XCTAssertEqual(tracker.snapshot(hostId: "host-a").syncState, .unavailable)
    }

    // MARK: - T09 & T20: Rapid Multi-Device Switch & Host Re-Registration Generation Guard

    func testT09_T20_RapidHostSwitchAndGenerationGuardPreventCrossDeviceContamination() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let tracker = HostSyncHealthTracker(clock: { base })
        let coordinator = ApprovalSyncCoordinator(clock: { base })

        let genA1 = tracker.advanceGeneration(hostId: "host-a")
        let genB1 = tracker.advanceGeneration(hostId: "host-b")
        let genA2 = tracker.advanceGeneration(hostId: "host-a") // Re-registered / switched back

        // Late response from old genA1 MUST NOT update genA2 health
        let staleContext = TargetContext(hostId: "host-a", generation: genA1, requestPurpose: .summarySync)
        XCTAssertFalse(staleContext.matchesTarget(currentHostId: "host-a", currentGeneration: genA2))
        tracker.recordTargetRpcSuccess(context: staleContext, now: base)
        XCTAssertNil(tracker.snapshot(hostId: "host-a").lastTargetRpcSuccessAt, "Stale generation RPC must be ignored")

        // Approval discovered on host-a @ genA2 cannot be submitted against host-b or stale genA1
        let ws = makeWaitingStep(cascadeId: "cas-a", stepIndex: 10, commandLine: "ls -la")
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: "cas-a",
            steps: [ws],
            coveredStartIndex: 0,
            coveredEndExclusive: 11,
            totalStepCount: 11,
            generation: genA2,
            now: base
        )
        let rec = try! XCTUnwrap(coordinator.activePendingApprovals(hostId: "host-a").first)

        // Host B has zero approvals
        XCTAssertTrue(coordinator.activePendingApprovals(hostId: "host-b").isEmpty)
        XCTAssertEqual(genB1, 1)

        // Submitting host-a approval while active host is host-b is BLOCKED
        let crossHost = coordinator.beginSubmission(
            identity: rec.identity,
            activeHostId: "host-b",
            currentGeneration: genB1
        )
        if case .hostMismatch = crossHost {
            // Expected
        } else {
            XCTFail("Expected hostMismatch, got \(crossHost)")
        }

        // Submitting with stale generation genA1 is BLOCKED
        let staleGen = coordinator.beginSubmission(
            identity: rec.identity,
            activeHostId: "host-a",
            currentGeneration: genA1
        )
        if case .hostMismatch = staleGen {
            // Expected
        } else {
            XCTFail("Expected hostMismatch for stale generation, got \(staleGen)")
        }
    }

    // MARK: - T10, T11, T12, T24: Anti-Overwrite Protection (Running Summary, Historical Page, Stale Cache, Off-Tail)

    func testT10_T11_T12_T24_RunningSummaryPartialPageAndOffTailNeverOverwriteKnownApproval() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cid = "cas-anti-overwrite"
        let waitingStep50 = makeWaitingStep(cascadeId: cid, stepIndex: 50, commandLine: "make build")

        // Discover WAITING at step 50
        store.approvalSyncCoordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [waitingStep50],
            coveredStartIndex: 45,
            coveredEndExclusive: 51,
            totalStepCount: 51,
            now: base
        )
        store.stepConfirmedWaitingCascadeIds.insert(cid)
        let existingWaiting = makeSummary(
            cascadeId: cid,
            hostId: "host-a",
            status: .waiting,
            stepCount: 51,
            updatedAt: base,
            pendingTitle: "make build",
            pendingWaitingSteps: [waitingStep50]
        )

        // T10: Late RUNNING summary arrives with empty pendingWaitingSteps & nil title -> MUST NOT overwrite!
        let incomingRunning = makeSummary(
            cascadeId: cid,
            hostId: "host-a",
            status: .inProgress,
            stepCount: 51,
            updatedAt: base.addingTimeInterval(2),
            pendingTitle: nil,
            pendingWaitingSteps: []
        )
        var merged = incomingRunning
        store.applyApprovalPreservingSummaryMerge(
            existing: existingWaiting,
            merged: &merged,
            incoming: incomingRunning,
            stepCountAdvanced: false,
            timestampAdvanced: true
        )
        merged = store.approvalSyncCoordinator.projectSummaryWithTrackedApprovals(merged, hostId: "host-a")
        XCTAssertEqual(merged.status, .waiting, "RUNNING summary must NEVER overwrite confirmed WAITING")
        XCTAssertEqual(merged.pendingInteractionTitle, "make build")
        XCTAssertEqual(merged.pendingWaitingSteps.count, 1)

        // T11: Historical page [0..20) arrives with no WAITING steps -> MUST NOT clear step 50!
        let historicalSteps = (0..<20).map { makeDoneStep(cascadeId: cid, stepIndex: $0) }
        store.approvalSyncCoordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: historicalSteps,
            coveredStartIndex: 0,
            coveredEndExclusive: 20,
            totalStepCount: 51,
            isSnapshotComplete: false,
            now: base.addingTimeInterval(3)
        )
        XCTAssertTrue(store.approvalSyncCoordinator.hasPendingApproval(cascadeId: cid, hostId: "host-a"))

        // Also test Swift step-array merge with partial prefix [0..20) preserves tail step 50!
        let mergedSteps = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: [waitingStep50],
            incoming: historicalSteps,
            totalLengthHint: 51,
            isSnapshotComplete: false
        )
        XCTAssertTrue(mergedSteps.contains(where: { $0.stepIndex == 50 && $0.isWaitingForUser }))

        // T24: Tail page [80..100) arrives that does NOT cover known approval at step 50 -> retains & schedules targeted verify!
        let tailSteps = (80..<100).map { makeDoneStep(cascadeId: cid, stepIndex: $0, type: .viewFile) }
        store.approvalSyncCoordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: tailSteps,
            coveredStartIndex: 80,
            coveredEndExclusive: 100,
            totalStepCount: 100,
            isSnapshotComplete: false,
            now: base.addingTimeInterval(4)
        )
        let retained = store.approvalSyncCoordinator.activePendingApprovals(hostId: "host-a", cascadeId: cid)
        XCTAssertEqual(retained.count, 1)
        XCTAssertTrue(retained[0].isStaleUnverified, "Off-tail approval must be retained as staleUnverified")
        let targetedPlan = store.approvalSyncCoordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [makeSummary(cascadeId: cid, hostId: "host-a", status: .inProgress, stepCount: 100)],
            now: base.addingTimeInterval(5)
        )
        XCTAssertEqual(targetedPlan.first?.reason, .offTailApprovalVerify)
        XCTAssertEqual(targetedPlan.first?.targetApprovalStepIndex, 50)
        XCTAssertEqual(targetedPlan.first?.fetchStartIndex, 48)

        // T12: Stale/empty cache sync does NOT clear approval
        store.approvalSyncCoordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [], now: base.addingTimeInterval(6))
        XCTAssertTrue(store.approvalSyncCoordinator.hasPendingApproval(cascadeId: cid, hostId: "host-a"))
    }

    // MARK: - T13, T14, T15, T16, T21, T22: Multi-Session, Multi-Approval, Subagent, Desktop-Resolved, 100x Dedupe, Home Count Parity

    func testT13_T14_T15_T16_T21_T22_MultiApprovalsSubagentsDedupeAndHomeCountParity() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.selectedHostScope = .localHost(id: "host-a", name: "Dev Mac A")
        store.activeHost = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "Dev Mac A",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/host-a")!,
            isOnline: true
        )

        // T13: Multiple Running sessions simultaneously waiting
        // T14: Same session has 2 waiting steps (main step 10 + subagent step 4)
        // T15: Subagent waiting step aggregated on parent
        let main1 = makeWaitingStep(cascadeId: "cas-1", stepIndex: 10, commandLine: "git status")
        let sub1 = makeWaitingStep(cascadeId: "cas-1", stepIndex: 4, commandLine: "cargo test", isSubagent: true, subagentCascadeId: "cas-1-sub")
        let main2 = makeWaitingStep(cascadeId: "cas-2", stepIndex: 7, commandLine: "go test ./...")

        let sum1 = makeSummary(cascadeId: "cas-1", hostId: "host-a", status: .inProgress, stepCount: 11, pendingWaitingSteps: [main1, sub1])
        let sum2 = makeSummary(cascadeId: "cas-2", hostId: "host-a", status: .inProgress, stepCount: 8, pendingWaitingSteps: [main2])

        // T21: Deliver identical approval event 100 times -> still exactly 1 record per unique interactionKey!
        for i in 0..<100 {
            store.approvalSyncCoordinator.onSummaryBatchReceived(
                hostId: "host-a",
                summaries: [sum1, sum2],
                now: base.addingTimeInterval(Double(i))
            )
        }
        XCTAssertEqual(store.approvalSyncCoordinator.activePendingApprovals(hostId: "host-a", cascadeId: "cas-1").count, 2)
        XCTAssertEqual(store.approvalSyncCoordinator.activePendingApprovals(hostId: "host-a", cascadeId: "cas-2").count, 1)
        XCTAssertGreaterThanOrEqual(store.approvalSyncCoordinator.suppressedDuplicates, 297)

        // T22: Home cards count == needsYouCount even when summary.status is .inProgress!
        store.summaries = [sum1, sum2]
        let homeCards = store.waitingApprovalSummaries(for: .localHost(id: "host-a", name: "Dev Mac A"))
        let homeCount = store.needsYouCount(for: .localHost(id: "host-a", name: "Dev Mac A"))
        XCTAssertEqual(homeCards.count, 2)
        XCTAssertEqual(homeCount, homeCards.count, "Home badge count and Home approval cards must always match")

        // T16: Desktop resolves cas-2 step 7 -> automatically removed when step 7 transitions to DONE
        store.approvalSyncCoordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: "cas-2",
            steps: [makeDoneStep(cascadeId: "cas-2", stepIndex: 7)],
            coveredStartIndex: 0,
            coveredEndExclusive: 8,
            totalStepCount: 8,
            isSnapshotComplete: true,
            now: base.addingTimeInterval(120)
        )
        XCTAssertFalse(store.approvalSyncCoordinator.hasPendingApproval(cascadeId: "cas-2", hostId: "host-a"))
        // Also verify 409 "This approval was already resolved on Desktop." is recognized as expired/resolved
        XCTAssertTrue(
            ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(
                AntigravityRPCError.httpError(statusCode: 409, body: "This approval was already resolved on Desktop.")
            )
        )
    }

    // MARK: - T17: Approval 504 Unknown Outcome & Duplicate/Command-Change Safety

    func testT17_Approval504TransitionsToReconcilingAndPreventsDuplicateOrMutatedSubmit() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        let cid = "cas-504"
        let ws = makeWaitingStep(cascadeId: cid, stepIndex: 12, commandLine: "echo safe")
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [ws],
            coveredStartIndex: 10,
            coveredEndExclusive: 13,
            totalStepCount: 13,
            now: base
        )
        let rec = try! XCTUnwrap(coordinator.activePendingApprovals(hostId: "host-a").first)

        // Mutated command preview MUST be rejected
        let changed = coordinator.beginSubmission(
            identity: rec.identity,
            activeHostId: "host-a",
            currentGeneration: 0,
            expectedCommandPreview: "echo different"
        )
        if case .commandChanged = changed {} else { XCTFail("Expected commandChanged") }

        // Valid submit transitions to .submitting; rapid double tap returns .alreadySubmitting
        let first = coordinator.beginSubmission(
            identity: rec.identity,
            activeHostId: "host-a",
            currentGeneration: 0,
            expectedCommandPreview: "echo safe"
        )
        if case .proceed = first {} else { XCTFail("Expected proceed") }
        let second = coordinator.beginSubmission(
            identity: rec.identity,
            activeHostId: "host-a",
            currentGeneration: 0,
            expectedCommandPreview: "echo safe"
        )
        XCTAssertEqual(second, .alreadySubmitting, "Duplicate tap must never fire a second request")

        // HTTP 504 -> RESULT_UNKNOWN -> RECONCILING + priority 0 reconciliation scheduled
        coordinator.markSubmissionResultUnknown(identity: rec.identity, reason: "http-504", now: base.addingTimeInterval(1))
        let after504 = try! XCTUnwrap(coordinator.activePendingApprovals(hostId: "host-a").first)
        XCTAssertEqual(after504.state, .reconciling)

        let plan = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [makeSummary(cascadeId: cid, hostId: "host-a", status: .inProgress, stepCount: 13)],
            now: base.addingTimeInterval(2)
        )
        XCTAssertEqual(plan.first?.reason, .reconcileUnknownSubmission)
        XCTAssertEqual(plan.first?.priority, 0)

        // Reconciling confirms Desktop already executed step 12 -> resolved!
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [makeDoneStep(cascadeId: cid, stepIndex: 12)],
            coveredStartIndex: 10,
            coveredEndExclusive: 14,
            totalStepCount: 14,
            now: base.addingTimeInterval(3)
        )
        XCTAssertTrue(coordinator.activePendingApprovals(hostId: "host-a").isEmpty)
    }

    func testFreshFrameOnlyCoversSameRunningTailOnSameHost() throws {
        let host = RemoteHostInstance(instanceId: "host-a", hostname: "demo-mac", channel: .cloudRelay,
            endpointURL: try XCTUnwrap(URL(string: "https://example.org")), isOnline: true)
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        let cid = "demo-active"
        store.activeCascadeId = cid
        var summary = makeSummary(cascadeId: cid, hostId: "host-a", status: .inProgress, stepCount: 40)
        store.applyKmpLiveChatUpdate(KmpLiveChatUpdate(cascadeId: cid,
            steps: [makeDoneStep(cascadeId: cid, stepIndex: 39)], totalLength: 40))
        let at = try XCTUnwrap(store.lastRunningFrame?.at)
        XCTAssertTrue(store.hasFreshRunningTail(cid, summary: summary, now: at.addingTimeInterval(5)))
        XCTAssertFalse(store.hasFreshRunningTail(cid, summary: summary, now: at.addingTimeInterval(8)))
        summary.stepCount = 41
        XCTAssertFalse(store.hasFreshRunningTail(cid, summary: summary, now: at))
        summary.stepCount = 40
        summary.status = .waiting
        XCTAssertFalse(store.hasFreshRunningTail(cid, summary: summary, now: at))
        summary.status = .inProgress
        store.hostSwitchGeneration += 1
        XCTAssertFalse(store.hasFreshRunningTail(cid, summary: summary, now: at))
    }

    func testHostDebtDoesNotRequeueFreshSiblingTail() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        var summary = makeSummary(cascadeId: "fresh", hostId: "host-a", status: .inProgress, stepCount: 40, updatedAt: base)
        coordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [summary])
        coordinator.recordCatchUpOutcome(hostId: "host-a", cascadeId: "failed", succeeded: false)
        coordinator.onStepPageReceived(hostId: "host-a", cascadeId: "fresh",
            steps: [makeDoneStep(cascadeId: "fresh", stepIndex: 39)], coveredStartIndex: 39,
            coveredEndExclusive: 40, totalStepCount: 40, now: base)
        func plan() -> [String] {
            coordinator.planBoundedCatchUp(hostId: "host-a", activeCascadeId: nil, summaries: [summary],
                reason: .runningStepDelta, now: base.addingTimeInterval(1)).map(\.cascadeId)
        }
        XCTAssertEqual(plan(), [])
        summary.stepCount += 1
        XCTAssertEqual(plan(), ["fresh"])
    }

    func testActiveChatSkipsFreshApprovalReadButRecovers() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        let cid = "cas-active"
        let summary = makeSummary(cascadeId: cid, hostId: "host-a", status: .inProgress, stepCount: 40, updatedAt: base)
        coordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [summary], now: base)
        coordinator.onStepPageReceived(hostId: "host-a", cascadeId: cid,
            steps: [makeDoneStep(cascadeId: cid, stepIndex: 39)], coveredStartIndex: 39,
            coveredEndExclusive: 40, totalStepCount: 40, now: base)
        func count(_ seconds: Double, _ reason: CatchUpReason) -> Int {
            coordinator.planBoundedCatchUp(hostId: "host-a", activeCascadeId: cid,
                summaries: [summary], reason: reason, now: base.addingTimeInterval(seconds)).count
        }
        XCTAssertEqual(count(5, .runningStaleCheck), 0)
        XCTAssertEqual(count(6, .streamReconnect), 1)
        XCTAssertEqual(count(16, .runningStaleCheck), 1)
    }

    // MARK: - T19 & T23: Long 3701-Step Bounded Window & Failure Backoff (No Retry Storm)

    func testT19_T23_LongConversation3701StepsStaysBoundedAndBackoffPreventsRetryStorm() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        let cid = "cas-3701"
        let summary3701 = makeSummary(cascadeId: cid, hostId: "host-a", status: .inProgress, stepCount: 3701, updatedAt: base)
        coordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [summary3701], now: base)

        // Local extent = 300, server = 3701 -> MUST fetch bounded tail [3677, 3701), NEVER offset = 0!
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [makeDoneStep(cascadeId: cid, stepIndex: 299)],
            coveredStartIndex: 280,
            coveredEndExclusive: 300,
            totalStepCount: 3701,
            now: base
        )
        let plan = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [summary3701],
            reason: .foregroundRecovery,
            now: base.addingTimeInterval(1)
        )
        XCTAssertEqual(plan.count, 1)
        XCTAssertEqual(plan[0].fetchStartIndex, 3701 - ApprovalSyncCoordinator.defaultMaxBoundedCatchUpSteps)
        XCTAssertEqual(plan[0].fetchCount, ApprovalSyncCoordinator.defaultMaxBoundedCatchUpSteps)

        // T23: Consecutive failures apply adaptive backoff (15s, 30s, 60s + jitter) & retain debt
        coordinator.recordCatchUpOutcome(hostId: "host-a", cascadeId: cid, succeeded: false, failureReason: "http-504", now: base.addingTimeInterval(2))
        XCTAssertTrue(coordinator.hasCatchUpDebt(hostId: "host-a"))
        // 5s later (inside 15s backoff window) -> NOT re-scheduled (no retry storm!)
        let blockedByBackoff = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [summary3701],
            reason: .runningStaleCheck,
            now: base.addingTimeInterval(7)
        )
        XCTAssertTrue(blockedByBackoff.isEmpty, "Backoff must suppress immediate retry storm")

        // 20s later (past 15s + jitter) -> automatically retries!
        let afterBackoff = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [summary3701],
            reason: .runningStaleCheck,
            now: base.addingTimeInterval(22)
        )
        XCTAssertEqual(afterBackoff.count, 1)
    }

    // MARK: - Section 11: Privacy-Safe Diagnostics & Automatic Anomaly Detection

    func testSection11_DiagnosticsFormatIsAnonymizedAndDetectsAnomalies() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let tracker = HostSyncHealthTracker(clock: { base })
        let coordinator = ApprovalSyncCoordinator(clock: { base })

        let sampleCmd = "sample-cli --workspace /Users/dev/demo-project --check"
        let ws = makeWaitingStep(cascadeId: "cas-sample-raw-id", stepIndex: 121, commandLine: sampleCmd)
        coordinator.onStepPageReceived(
            hostId: "host-a-real-uuid",
            cascadeId: "cas-sample-raw-id",
            steps: [ws],
            coveredStartIndex: 110,
            coveredEndExclusive: 122,
            totalStepCount: 122,
            now: base
        )
        coordinator.recordHomeRenderedApprovals(hostId: "host-a-real-uuid", renderedCascadeIds: [], now: base)
        tracker.recordHeartbeatProbeSuccess(hostId: "host-a-real-uuid", now: base)
        let staleHealth = tracker.evaluateStaleness(
            hostId: "host-a-real-uuid",
            hasRunningConversations: true,
            pendingCatchUpCount: 1,
            staleConversationCount: 1,
            now: base.addingTimeInterval(120)
        )

        let anomalies = coordinator.detectAnomalies(
            selectedHostId: "host-a-real-uuid",
            activeHostId: "host-a-real-uuid",
            resolvedHostId: "host-b-different",
            streamHostId: "host-b-different",
            hostHealth: staleHealth,
            now: base.addingTimeInterval(120)
        )
        XCTAssertTrue(anomalies.contains(.targetMismatch))
        XCTAssertTrue(anomalies.contains(.syncStale))
        XCTAssertTrue(anomalies.contains(.approvalRenderMissing))

        let report = coordinator.formatDiagnosticsLines(
            hostHealthTracker: tracker,
            selectedHostId: "host-a-real-uuid",
            activeHostId: "host-a-real-uuid",
            resolvedHostId: "host-b-different",
            streamHostId: "host-b-different",
            now: base.addingTimeInterval(120)
        ).joined(separator: "\n")

        XCTAssertTrue(report.contains("Host Sync Health:"))
        XCTAssertTrue(report.contains("Approval Sync:"))
        XCTAssertTrue(report.contains("Conversation Sync"))
        XCTAssertTrue(report.contains("Approval Lifecycle"))
        XCTAssertTrue(report.contains("TARGET_MISMATCH"))
        XCTAssertFalse(report.contains("demo-project"), "Diagnostics must NEVER leak commands or arguments")
        XCTAssertFalse(report.contains("sample-cli"), "Diagnostics must NEVER leak commands or arguments")
        XCTAssertFalse(report.contains("host-a-real-uuid"), "Diagnostics must anonymize raw host IDs")
        XCTAssertFalse(report.contains("cas-sample-raw-id"), "Diagnostics must anonymize raw cascade IDs")
    }

    func testCloudRunningSummariesNeverPolluteLocalHostCatchUpOrDelayedState() async {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        let cloudZero = CascadeSummary(
            cascadeId: "cas-cloud-0",
            title: "Cloud Zero",
            projectSlug: "cloud",
            workspaceUri: "",
            branchName: "main",
            status: .inProgress,
            stepCount: 0,
            updatedAt: base,
            statusSubtitle: "Working...",
            isCloud: true,
            originInstanceUuid: nil,
            originHostName: "Antigravity Cloud"
        )
        let cloudActive = CascadeSummary(
            cascadeId: "cas-cloud-active",
            title: "Cloud Active",
            projectSlug: "cloud",
            workspaceUri: "",
            branchName: "main",
            status: .inProgress,
            stepCount: 651,
            updatedAt: base,
            statusSubtitle: "Working...",
            isCloud: true,
            originInstanceUuid: nil,
            originHostName: "Antigravity Cloud"
        )
        let localRunning = makeSummary(
            cascadeId: "cas-local-run",
            hostId: "host-a",
            status: .inProgress,
            stepCount: 42,
            updatedAt: base
        )

        coordinator.onSummaryBatchReceived(hostId: "cloud", summaries: [cloudZero, cloudActive], now: base)
        coordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [localRunning], now: base)

        let plan = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [cloudZero, cloudActive, localRunning],
            reason: .runningStepDelta,
            now: base
        )
        XCTAssertEqual(plan.map(\.cascadeId), ["cas-local-run"])

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.activeCascadeId = ""
        store.summaries = [cloudZero, cloudActive, localRunning]
        store.hostSyncHealthTracker.recordStreamFrame(hostId: "host-a", hasBusinessPayload: true)

        let doneStep = makeDoneStep(cascadeId: "cas-local-run", stepIndex: 41)
        let verified = await store.runBoundedRunningApprovalCatchUp(
            reason: .runningStepDelta,
            targetHostId: "host-a",
            stepFetcherOverride: { cid, _, _, _ in
                XCTAssertEqual(cid, "cas-local-run")
                return [doneStep]
            }
        )
        XCTAssertEqual(verified, 1)
        let health = store.hostSyncHealthTracker.snapshot(hostId: "host-a")
        XCTAssertEqual(health.pendingCatchUpCount, 0)
        XCTAssertEqual(health.syncState, .fresh)
    }

    func testFreshlyVerifiedWaitingSummaryRespectsCooldownAndTerminalSummaryClearsDebt() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let coordinator = ApprovalSyncCoordinator(clock: { base })
        let cid = "cas-waiting-cooldown"
        let waitingStep = makeWaitingStep(cascadeId: cid, stepIndex: 370, commandLine: "swift test")
        let waitingSummary = makeSummary(
            cascadeId: cid,
            hostId: "host-a",
            status: .waiting,
            stepCount: 371,
            updatedAt: base
        )

        // Unverified WAITING summary must schedule immediately.
        let initialPlan = coordinator.planBoundedCatchUp(
            hostId: "host-a",
            activeCascadeId: nil,
            summaries: [waitingSummary],
            reason: .runningStaleCheck,
            now: base
        )
        XCTAssertEqual(initialPlan.map(\.cascadeId), [cid])

        // Once live steps confirm step 370, repeated checks within 30s must not loop.
        coordinator.onStepPageReceived(
            hostId: "host-a",
            cascadeId: cid,
            steps: [waitingStep],
            coveredStartIndex: 369,
            coveredEndExclusive: 371,
            totalStepCount: 371,
            now: base
        )
        coordinator.onSummaryBatchReceived(hostId: "host-a", summaries: [waitingSummary], now: base.addingTimeInterval(1))
        XCTAssertTrue(
            coordinator.planBoundedCatchUp(
                hostId: "host-a",
                activeCascadeId: nil,
                summaries: [waitingSummary],
                reason: .runningStaleCheck,
                now: base.addingTimeInterval(12)
            ).isEmpty
        )
        XCTAssertTrue(
            coordinator.planBoundedCatchUp(
                hostId: "host-a",
                activeCascadeId: cid,
                summaries: [waitingSummary],
                reason: .runningStaleCheck,
                now: base.addingTimeInterval(5)
            ).isEmpty
        )
        XCTAssertEqual(
            coordinator.planBoundedCatchUp(
                hostId: "host-a",
                activeCascadeId: nil,
                summaries: [waitingSummary],
                reason: .runningStaleCheck,
                now: base.addingTimeInterval(35)
            ).map(\.cascadeId),
            [cid]
        )

        // Terminal DONE summary clears queued/failed debt.
        let doneCid = "cas-done-debt"
        let running = makeSummary(cascadeId: doneCid, hostId: "host-b", status: .inProgress, stepCount: 20, updatedAt: base)
        coordinator.onSummaryBatchReceived(hostId: "host-b", summaries: [running], now: base)
        coordinator.recordCatchUpOutcome(hostId: "host-b", cascadeId: doneCid, succeeded: false, failureReason: "client-timeout", now: base.addingTimeInterval(1))
        XCTAssertTrue(coordinator.hasCatchUpDebt(hostId: "host-b"))

        var done = running
        done.status = .done
        done.stepCount = 21
        coordinator.onSummaryBatchReceived(hostId: "host-b", summaries: [done], now: base.addingTimeInterval(2))
        XCTAssertFalse(coordinator.hasCatchUpDebt(hostId: "host-b"))
    }
}
