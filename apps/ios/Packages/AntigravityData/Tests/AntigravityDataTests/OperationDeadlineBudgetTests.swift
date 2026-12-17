import Foundation
import Testing
@testable import AntigravityData

private final class VirtualMonotonicClock: @unchecked Sendable {
    private let lock = NSLock()
    private var currentMs: Int64

    init(initialMs: Int64 = 10_000) {
        self.currentMs = initialMs
    }

    func nowMs() -> Int64 {
        lock.withLock { currentMs }
    }

    func advance(by deltaMs: Int64) {
        lock.withLock { currentMs += max(0, deltaMs) }
    }
}

private final class AttemptRecorder: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [(start: Int, end: Int, timeoutMs: Int64)] = []

    func record(start: Int, end: Int, timeoutMs: Int64) {
        lock.withLock {
            entries.append((start, end, timeoutMs))
        }
    }

    var snapshot: [(start: Int, end: Int, timeoutMs: Int64)] {
        lock.withLock { entries }
    }
}

@Suite("OperationDeadlineBudget & Active-First Sync")
struct OperationDeadlineBudgetTests {

    @MainActor
    private static func makeStore(instanceId: String = "host-active-fast") -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: instanceId,
            hostname: "demo-fast-mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceId)")!,
            isOnline: true,
            latencyMs: 35
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            createInitialRPCClient: false
        )
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        return store
    }

    @Test("Preset budgets, monotonic remaining, shrink-retry gating matrix, and UX/offline separation")
    func presetBudgetsAndShrinkRetryGatingMatrix() {
        let clock = VirtualMonotonicClock(initialMs: 10_000)

        let verifyBudget = OperationDeadlineBudget(kind: .foregroundLightweightVerify, clockMs: clock.nowMs)
        #expect(verifyBudget.totalBudgetMs == 4_000)
        #expect(verifyBudget.deadlineAtMs == 14_000)

        let reconnectBudget = OperationDeadlineBudget(kind: .userManualReconnect, clockMs: clock.nowMs)
        #expect(reconnectBudget.totalBudgetMs == 6_500)

        let waitHintBudget = OperationDeadlineBudget(kind: .waitLatestDataHint, clockMs: clock.nowMs)
        #expect(waitHintBudget.uxHintAfterMs == 2_000)
        #expect(!waitHintBudget.shouldShowUxHint())
        clock.advance(by: 2_000)
        #expect(waitHintBudget.shouldShowUxHint())
        let hintDisposition = waitHintBudget.evaluateOutcomeDisposition()
        #expect(hintDisposition.showUxHint)
        #expect(!hintDisposition.budgetExhausted)
        #expect(!hintDisposition.shouldMarkHostOffline)

        let pageBudget = OperationDeadlineBudget(kind: .historyPageLoad, clockMs: clock.nowMs)
        #expect(pageBudget.totalBudgetMs == 9_000)
        #expect(pageBudget.singleStageCapMs == 6_000)
        #expect(pageBudget.uxHintAfterMs == 3_500)
        #expect(pageBudget.nextStageTimeoutMs() == 6_000)

        clock.advance(by: 6_000)
        #expect(pageBudget.remainingMs() == 3_000)
        #expect(pageBudget.nextStageTimeoutMs() == 3_000)
        #expect(pageBudget.shouldShowUxHint())
        #expect(!pageBudget.isExhausted())

        #expect(
            pageBudget.evaluateShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 40,
                isTargetHealthy: true,
                isTunnelUnavailable: false,
                isCircuitOpen: false,
                isSpeculativePreload: true,
                consecutiveLightTimeouts: 0
            ).skipReason == .speculativePreload
        )
        #expect(
            pageBudget.evaluateShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 40,
                isTargetHealthy: true,
                isTunnelUnavailable: true,
                isCircuitOpen: false,
                isSpeculativePreload: false,
                consecutiveLightTimeouts: 0
            ).skipReason == .tunnelUnavailable
        )
        #expect(
            pageBudget.evaluateShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 40,
                isTargetHealthy: true,
                isTunnelUnavailable: false,
                isCircuitOpen: true,
                isSpeculativePreload: false,
                consecutiveLightTimeouts: 0
            ).skipReason == .circuitOpen
        )
        #expect(
            pageBudget.evaluateShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 40,
                isTargetHealthy: false,
                isTunnelUnavailable: false,
                isCircuitOpen: false,
                isSpeculativePreload: false,
                consecutiveLightTimeouts: 0
            ).skipReason == .targetUnhealthy
        )
        #expect(
            pageBudget.evaluateShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 40,
                isTargetHealthy: true,
                isTunnelUnavailable: false,
                isCircuitOpen: false,
                isSpeculativePreload: false,
                consecutiveLightTimeouts: 2
            ).skipReason == .consecutiveLightTimeouts
        )
        #expect(
            pageBudget.evaluateShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 80,
                isTargetHealthy: true,
                isTunnelUnavailable: false,
                isCircuitOpen: false,
                isSpeculativePreload: false,
                consecutiveLightTimeouts: 0
            ).skipReason == .windowNotMeaningfullyShrunk
        )

        #expect(
            pageBudget.shouldAllowShrinkRetry(
                requestedStepCount: 80,
                shrunkStepCount: 40,
                isTargetHealthy: true,
                isTunnelUnavailable: false,
                isCircuitOpen: false,
                isSpeculativePreload: false,
                consecutiveLightTimeouts: 0
            )
        )
        let first = pageBudget.consumeShrinkRetry(
            requestedStepCount: 80,
            shrunkStepCount: 40,
            isTargetHealthy: true,
            isTunnelUnavailable: false,
            isCircuitOpen: false,
            isSpeculativePreload: false,
            consecutiveLightTimeouts: 0
        )
        #expect(first.allowed)
        #expect(first.nextStageTimeoutMs == 3_000)

        let second = pageBudget.evaluateShrinkRetry(
            requestedStepCount: 40,
            shrunkStepCount: 20,
            isTargetHealthy: true,
            isTunnelUnavailable: false,
            isCircuitOpen: false,
            isSpeculativePreload: false,
            consecutiveLightTimeouts: 0
        )
        #expect(!second.allowed)
        #expect(second.skipReason == .maxShrinkRetriesReached)

        let lowBudget = OperationDeadlineBudget(kind: .historyPageLoad, clockMs: clock.nowMs)
        clock.advance(by: 7_600)
        let lowDecision = lowBudget.consumeShrinkRetry(
            requestedStepCount: 80,
            shrunkStepCount: 40,
            isTargetHealthy: true,
            isTunnelUnavailable: false,
            isCircuitOpen: false,
            isSpeculativePreload: false,
            consecutiveLightTimeouts: 0
        )
        #expect(!lowDecision.allowed)
        #expect(lowDecision.skipReason == .insufficientRemainingBudget)

        clock.advance(by: 2_000)
        #expect(lowBudget.isExhausted())
        #expect(lowBudget.nextStageTimeoutMs() == 0)
        let disp = lowBudget.evaluateOutcomeDisposition()
        #expect(disp.budgetExhausted)
        #expect(disp.shouldDelegateRecoveryToScheduler)
        #expect(!disp.shouldMarkHostOffline)
    }

    @Test("Two 12s serial paging waits under virtual clock cap at 9s and never re-grant 12s or mark host offline")
    @MainActor
    func twoTwelveSecondPagingWaitsCappedAtNineSeconds() async {
        let store = Self.makeStore()
        let clock = VirtualMonotonicClock(initialMs: 100_000)
        store.deadlineBudgetClockMs = clock.nowMs

        let cid = "cascade-ios-deadline-300"
        let cachedTail = (250..<300).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Cached Tail #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.activeCascadeId = cid

        let recorder = AttemptRecorder()
        let startMs = clock.nowMs()
        var caughtError: Error? = nil
        do {
            _ = try await store.executeBoundedHistoryPageFetch(
                cascadeId: cid,
                beforeStepIndex: 250,
                pageSize: 80,
                isSpeculativePreload: false,
                hostKey: store.activeHost.instanceId,
                isTargetHealthy: true,
                isCircuitOpen: false
            ) { startIdx, endIdx, stageTimeoutMs in
                recorder.record(start: startIdx, end: endIdx, timeoutMs: stageTimeoutMs)
                // Simulates a 12s hung server clamped by the stage timeout (`min(12_000, stageTimeoutMs)`).
                let simulatedWait = min(Int64(12_000), stageTimeoutMs)
                clock.advance(by: simulatedWait)
                throw AntigravityRPCError.httpError(statusCode: 504, body: "History page timed out")
            }
        } catch {
            caughtError = error
        }
        let elapsedMs = clock.nowMs() - startMs

        #expect(caughtError != nil)
        #expect(elapsedMs == 9_000, "Total elapsed must be capped at 9s instead of 24s")
        let attempts = recorder.snapshot
        #expect(attempts.count == 2)
        #expect(attempts[0].start == 170 && attempts[0].end == 250 && attempts[0].timeoutMs == 6_000)
        #expect(attempts[1].start == 210 && attempts[1].end == 250 && attempts[1].timeoutMs == 3_000)

        let telemetry = store.lastHistoryPageDeadlineTelemetry
        #expect(telemetry?.exhausted == true)
        #expect(telemetry?.remainingBudgetMs == 0)
        #expect(telemetry?.shrinkRetryAllowed == true)
        #expect(telemetry?.shrinkRetriesUsed == 1)
        #expect(telemetry?.uxHintTriggered == true)
        #expect(telemetry?.didMarkHostOffline == false)

        // Cached steps & online host status MUST stay untouched.
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 250)
        #expect(store.stepsByCascadeId[cid]?.count == 50)
        #expect(store.isLiveBackendConnected)
        #expect(store.activeHost.isOnline)
    }

    @Test("Shrink retry skipped immediately on TUNNEL_UNAVAILABLE, CIRCUIT_OPEN, and speculative preload")
    @MainActor
    func shrinkRetrySkippedOnTunnelCircuitAndSpeculative() async {
        let store = Self.makeStore()
        let clock = VirtualMonotonicClock(initialMs: 200_000)
        store.deadlineBudgetClockMs = clock.nowMs
        let cid = "cascade-ios-skip-300"

        // 1. TUNNEL_UNAVAILABLE
        let tunnelRec = AttemptRecorder()
        do {
            _ = try await store.executeBoundedHistoryPageFetch(
                cascadeId: cid,
                beforeStepIndex: 250,
                pageSize: 80
            ) { startIdx, endIdx, timeoutMs in
                tunnelRec.record(start: startIdx, end: endIdx, timeoutMs: timeoutMs)
                throw AntigravityRPCError.httpError(statusCode: 400, body: "TUNNEL_UNAVAILABLE: tunnel not found")
            }
        } catch {}
        #expect(tunnelRec.snapshot.count == 1)
        #expect(store.lastHistoryPageDeadlineTelemetry?.shrinkRetryAllowed == false)
        #expect(store.lastHistoryPageDeadlineTelemetry?.shrinkRetrySkippedReason == ShrinkRetrySkipReason.tunnelUnavailable)

        // 2. CIRCUIT_OPEN
        let circuitRec = AttemptRecorder()
        do {
            _ = try await store.executeBoundedHistoryPageFetch(
                cascadeId: cid,
                beforeStepIndex: 250,
                pageSize: 80,
                isCircuitOpen: true
            ) { startIdx, endIdx, timeoutMs in
                circuitRec.record(start: startIdx, end: endIdx, timeoutMs: timeoutMs)
                throw AntigravityRPCError.httpError(statusCode: 503, body: "CIRCUIT_OPEN")
            }
        } catch {}
        #expect(circuitRec.snapshot.count == 1)
        #expect(store.lastHistoryPageDeadlineTelemetry?.shrinkRetryAllowed == false)
        #expect(store.lastHistoryPageDeadlineTelemetry?.shrinkRetrySkippedReason == ShrinkRetrySkipReason.circuitOpen)

        // 3. Speculative preload
        let specRec = AttemptRecorder()
        do {
            _ = try await store.executeBoundedHistoryPageFetch(
                cascadeId: cid,
                beforeStepIndex: 250,
                pageSize: 80,
                isSpeculativePreload: true
            ) { startIdx, endIdx, timeoutMs in
                specRec.record(start: startIdx, end: endIdx, timeoutMs: timeoutMs)
                throw AntigravityRPCError.httpError(statusCode: 504, body: "timed out")
            }
        } catch {}
        #expect(specRec.snapshot.count == 1)
        #expect(store.lastHistoryPageDeadlineTelemetry?.shrinkRetryAllowed == false)
        #expect(store.lastHistoryPageDeadlineTelemetry?.shrinkRetrySkippedReason == ShrinkRetrySkipReason.speculativePreload)
    }

    @Test("Multi-host slow peer (15s) does not block healthy active host publication, cached reading, editing, or exit")
    @MainActor
    func multiHostActiveFirstPublishesWithoutWaitingForSlowPeer() async {
        let activeHostId = "host-active-fast"
        let slowPeerId = "host-slow-peer"
        let store = Self.makeStore(instanceId: activeHostId)

        // Seed cached conversation to verify local-first reading & draft editing stay unblocked.
        let cachedCid = "cascade-local-cached-1"
        store.stepsByCascadeId[cachedCid] = [
            CascadeStep(cascadeId: cachedCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello"),
            CascadeStep(cascadeId: cachedCid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Cached reply"))
        ]
        store.activeCascadeId = cachedCid

        let startedAt = DispatchTime.now().uptimeNanoseconds
        let publishedActive = await store.publishMultiHostSummariesActiveFirst(
            activeHostId: activeHostId,
            hosts: [
                (hostId: slowPeerId, hostName: "demo-slow-mac"),
                (hostId: activeHostId, hostName: "demo-fast-mac")
            ]
        ) { hostId in
            if hostId == slowPeerId {
                try await Task.sleep(nanoseconds: 15_000_000_000)
                return [
                    CascadeSummary(
                        cascadeId: "slow-peer-chat",
                        title: "Slow Peer Chat",
                        projectSlug: "demo",
                        workspaceUri: "file:///Users/dev/slow",
                        branchName: "main",
                        status: .done,
                        stepCount: 4,
                        currentStepIndex: 4,
                        totalSteps: 4,
                        updatedAt: Date(),
                        relativeTimeLabel: "now",
                        statusSubtitle: "Done",
                        originInstanceUuid: slowPeerId,
                        originHostName: "demo-slow-mac",
                        hasResolvedTitle: true
                    )
                ]
            }
            try await Task.sleep(nanoseconds: 25_000_000)
            return [
                CascadeSummary(
                    cascadeId: "active-fast-chat",
                    title: "Active Fast Chat",
                    projectSlug: "demo",
                    workspaceUri: "file:///Users/dev/fast",
                    branchName: "main",
                    status: .done,
                    stepCount: 8,
                    currentStepIndex: 8,
                    totalSteps: 8,
                    updatedAt: Date(),
                    relativeTimeLabel: "now",
                    statusSubtitle: "Done",
                    originInstanceUuid: activeHostId,
                    originHostName: "demo-fast-mac",
                    hasResolvedTitle: true
                )
            ]
        }
        let elapsedMs = Int64((DispatchTime.now().uptimeNanoseconds - startedAt) / 1_000_000)

        #expect(elapsedMs < 1_000, "Active host must publish immediately without waiting 15s for slow peer")
        #expect(publishedActive.map { $0.cascadeId } == ["active-fast-chat"])
        #expect(store.summaries.contains(where: { $0.cascadeId == "active-fast-chat" }))
        #expect(store.activePeerSummaryPublishTaskCount() == 1, "Slow peer must run asynchronously in background")

        // Local-first reading, composer editing, and clean exit remain completely unblocked.
        #expect(store.stepsByCascadeId[cachedCid]?.count == 2)
        store.composerDraftText = "Editing while slow peer is pending"
        #expect(store.composerDraftText == "Editing while slow peer is pending")

        // Soft 2s WAIT_LATEST_DATA_HINT never flips host offline.
        let clock = VirtualMonotonicClock(initialMs: 1_000)
        let waitBudget = OperationDeadlineBudget(kind: .waitLatestDataHint, clockMs: clock.nowMs)
        clock.advance(by: 2_100)
        let waitDisp = store.evaluateLatestDataWaitHint(for: cachedCid, budget: waitBudget)
        #expect(waitDisp.showUxHint)
        #expect(!waitDisp.shouldMarkHostOffline)
        #expect(store.isLatestDataWaitHintVisible(for: cachedCid))
        #expect(store.isLiveBackendConnected)
        #expect(store.activeHost.isOnline)

        // Foreground exit cancels pending slow peer cleanly.
        store.cancelForegroundPagingAndPeerSync(for: nil)
        #expect(store.activePeerSummaryPublishTaskCount() == 0)
        #expect(store.isLiveBackendConnected)
    }

    @Test("Explicit user retry allocates fresh budget while compatible in-flight work coalesces")
    @MainActor
    func explicitRetryFreshBudgetAndInFlightCoalescing() async {
        let store = Self.makeStore()
        let clock = VirtualMonotonicClock(initialMs: 500_000)
        store.deadlineBudgetClockMs = clock.nowMs
        let cid = "cascade-ios-fresh-retry"

        // 1. Exhausted attempt does not mark host offline.
        do {
            _ = try await store.executeBoundedHistoryPageFetch(
                cascadeId: cid,
                beforeStepIndex: 250,
                pageSize: 80
            ) { _, _, stageTimeoutMs in
                clock.advance(by: stageTimeoutMs)
                throw AntigravityRPCError.httpError(statusCode: 504, body: "timed out")
            }
        } catch {}
        let firstTelemetry = store.lastHistoryPageDeadlineTelemetry
        #expect(firstTelemetry?.exhausted == true)
        #expect(store.isLiveBackendConnected)

        // 2. Explicit retry allocates a fresh OperationDeadlineBudget with full 9_000ms budget and succeeds.
        clock.advance(by: 500)
        let recovered = try? await store.executeBoundedHistoryPageFetch(
            cascadeId: cid,
            beforeStepIndex: 250,
            pageSize: 80
        ) { startIdx, endIdx, stageTimeoutMs in
            #expect(stageTimeoutMs == 6_000, "Fresh explicit retry must receive a full 6s first-stage cap")
            clock.advance(by: 200)
            return (startIdx..<endIdx).map { idx in
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(response: "Recovered #\(idx)")
                )
            }
        }
        #expect(recovered?.count == 80)
        let secondTelemetry = store.lastHistoryPageDeadlineTelemetry
        #expect(secondTelemetry?.exhausted == false)
        #expect((secondTelemetry?.startedAtMs ?? 0) > (firstTelemetry?.startedAtMs ?? 0))
    }
}
