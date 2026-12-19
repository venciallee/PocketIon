import Foundation
import XCTest
@testable import AntigravityData

private final class VirtualClockBox: @unchecked Sendable {
    private let lock = NSLock()
    private var nowMs: Int64

    init(initialMs: Int64) {
        self.nowMs = initialMs
    }

    func currentMs() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return nowMs
    }

    func currentSeconds() -> TimeInterval {
        TimeInterval(currentMs()) / 1_000.0
    }

    func advance(byMs delta: Int64) {
        lock.lock()
        defer { lock.unlock() }
        nowMs += delta
    }
}

private actor SignalGate {
    private var isOpen = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func signal() {
        isOpen = true
        let pending = waiters
        waiters.removeAll()
        for cont in pending {
            cont.resume()
        }
    }

    func wait() async {
        if isOpen { return }
        await withCheckedContinuation { cont in
            if isOpen {
                cont.resume()
            } else {
                waiters.append(cont)
            }
        }
    }
}

final class UnifiedSchedulerAndBackpressureTests: XCTestCase {

    func testFiveTierBudgetMatrixPerSessionShrinkLowDataLowPowerAndGradualRecovery() {
        let clock = VirtualClockBox(initialMs: 100_000)
        let tracker = AdaptiveNetworkQualityTracker(clock: { clock.currentSeconds() })

        // Verify all 5 tiers match spec exactly.
        let excellent = NetworkQualityBudget.forTier(.excellentWiFi)
        XCTAssertEqual(excellent.initialWindowSteps, 100)
        XCTAssertEqual(excellent.historyPageSteps, 120)
        XCTAssertEqual(excellent.completedUnreadPreloadSteps, 30)
        XCTAssertEqual(excellent.runningPreloadSteps, 20)
        XCTAssertEqual(excellent.maxPreloadCandidates, 8)
        XCTAssertEqual(excellent.relayPreloadConcurrency, 1)
        XCTAssertEqual(excellent.runningMinRefreshIntervalSeconds, 15.0)
        XCTAssertEqual(excellent.perPreloadMaxBytes, 1_048_576)
        XCTAssertEqual(excellent.perMinutePreloadMaxBytes, 8_388_608)
        XCTAssertEqual(excellent.ordinaryReadConcurrency, 3)
        XCTAssertEqual(excellent.perDesktopBulkConcurrency, 1)

        let normal = NetworkQualityBudget.forTier(.normalWiFi)
        XCTAssertEqual(normal.initialWindowSteps, 80)
        XCTAssertEqual(normal.historyPageSteps, 90)
        XCTAssertEqual(normal.completedUnreadPreloadSteps, 20)
        XCTAssertEqual(normal.runningPreloadSteps, 15)
        XCTAssertEqual(normal.maxPreloadCandidates, 5)
        XCTAssertEqual(normal.relayPreloadConcurrency, 1)
        XCTAssertEqual(normal.runningMinRefreshIntervalSeconds, 30.0)
        XCTAssertEqual(normal.perPreloadMaxBytes, 524_288)
        XCTAssertEqual(normal.perMinutePreloadMaxBytes, 3_145_728)
        XCTAssertEqual(normal.ordinaryReadConcurrency, 2)

        let cellular = NetworkQualityBudget.forTier(.cellular5G)
        XCTAssertEqual(cellular.initialWindowSteps, 60)
        XCTAssertEqual(cellular.historyPageSteps, 60)
        XCTAssertEqual(cellular.completedUnreadPreloadSteps, 12)
        XCTAssertEqual(cellular.runningPreloadSteps, 8)
        XCTAssertEqual(cellular.maxPreloadCandidates, 2)
        XCTAssertEqual(cellular.relayPreloadConcurrency, 1)
        XCTAssertEqual(cellular.runningMinRefreshIntervalSeconds, 60.0)
        XCTAssertEqual(cellular.perPreloadMaxBytes, 262_144)
        XCTAssertEqual(cellular.perMinutePreloadMaxBytes, 1_048_576)
        XCTAssertEqual(cellular.ordinaryReadConcurrency, 2)

        let weak = NetworkQualityBudget.forTier(.weak)
        XCTAssertEqual(weak.initialWindowSteps, 15)
        XCTAssertEqual(weak.historyPageSteps, 10)
        XCTAssertEqual(weak.completedUnreadPreloadSteps, 0)
        XCTAssertEqual(weak.runningPreloadSteps, 0)
        XCTAssertEqual(weak.maxPreloadCandidates, 0)
        XCTAssertEqual(weak.relayPreloadConcurrency, 0)
        XCTAssertEqual(weak.runningMinRefreshIntervalSeconds, .infinity)
        XCTAssertEqual(weak.perPreloadMaxBytes, 0)
        XCTAssertEqual(weak.perMinutePreloadMaxBytes, 0)
        XCTAssertEqual(weak.ordinaryReadConcurrency, 1)
        XCTAssertFalse(weak.allowBackgroundPreload)

        let veryWeak = NetworkQualityBudget.forTier(.veryWeak)
        XCTAssertEqual(veryWeak.initialWindowSteps, 8)
        XCTAssertEqual(veryWeak.historyPageSteps, 5)
        XCTAssertEqual(veryWeak.completedUnreadPreloadSteps, 0)
        XCTAssertEqual(veryWeak.runningPreloadSteps, 0)
        XCTAssertEqual(veryWeak.maxPreloadCandidates, 0)
        XCTAssertEqual(veryWeak.relayPreloadConcurrency, 0)
        XCTAssertEqual(veryWeak.runningMinRefreshIntervalSeconds, .infinity)
        XCTAssertEqual(veryWeak.perPreloadMaxBytes, 0)
        XCTAssertEqual(veryWeak.perMinutePreloadMaxBytes, 0)
        XCTAssertEqual(veryWeak.ordinaryReadConcurrency, 1)
        XCTAssertFalse(veryWeak.allowBackgroundPreload)

        // Low-Data and Low-Power both stop speculative preloads.
        tracker.recordControlRttSample(rttMs: 80)
        let lowData = tracker.classify(
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: true,
            now: clock.currentSeconds()
        )
        XCTAssertFalse(lowData.allowBackgroundPreload)
        let lowPower = tracker.classify(
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: clock.currentSeconds(),
            isLowPowerMode: true
        )
        XCTAssertEqual(lowPower.tier, .excellentWiFi)
        XCTAssertFalse(lowPower.allowBackgroundPreload)
        XCTAssertEqual(lowPower.initialWindowSteps, 100)

        // Per-session bytes/step dynamic window shrink.
        for _ in 0..<8 {
            tracker.recordPayloadBytesPerStep(payloadBytes: 800_000, stepCount: 5, cascadeId: "cas-heavy-media")
            tracker.recordPayloadBytesPerStep(payloadBytes: 4_000, stepCount: 5, cascadeId: "cas-light-text")
        }
        let heavyWindow = tracker.effectiveStepWindow(requestedSteps: 50, budget: excellent, isPreload: false, cascadeId: "cas-heavy-media")
        let lightWindow = tracker.effectiveStepWindow(requestedSteps: 50, budget: excellent, isPreload: false, cascadeId: "cas-light-text")
        XCTAssertTrue(heavyWindow >= 5 && heavyWindow <= 20)
        XCTAssertEqual(lightWindow, 50)

        // Congestion fast-drop + gradual 1-tier step-up recovery.
        let controller = AdaptiveCongestionController(
            clockMs: { clock.currentMs() },
            recoveryHoldDurationMs: 15_000,
            minHealthySamplesForStepUp: 2,
            initialTier: .excellentWiFi
        )
        let mild = controller.evaluate(signals: CongestionSignals(queueWaitMs: 300, controlRttMs: 90, frameDropCount: 4))
        XCTAssertEqual(mild.congestionLevel, .mild)
        XCTAssertTrue(mild.speculativePreloadPaused)

        let severe = controller.evaluate(signals: CongestionSignals(queueWaitMs: 1_600, controlRttMs: 2_800, decodeBacklog: 70))
        XCTAssertEqual(severe.congestionLevel, .severe)
        XCTAssertEqual(severe.effectiveTier, .veryWeak)
        XCTAssertEqual(severe.ordinaryReadConcurrencyCap, 1)

        let healthy = CongestionSignals(controlRttMs: 70, throughputBytesPerSec: 5_000_000)
        clock.advance(byMs: 1_000)
        XCTAssertEqual(controller.evaluate(signals: healthy).effectiveTier, .veryWeak)
        clock.advance(byMs: 10_000)
        XCTAssertEqual(controller.evaluate(signals: healthy).effectiveTier, .veryWeak)
        clock.advance(byMs: 5_000)
        XCTAssertEqual(controller.evaluate(signals: healthy).effectiveTier, .weak)
        clock.advance(byMs: 1_000)
        XCTAssertEqual(controller.evaluate(signals: healthy).effectiveTier, .weak)
        clock.advance(byMs: 15_000)
        XCTAssertEqual(controller.evaluate(signals: healthy).effectiveTier, .cellular5G)
        clock.advance(byMs: 1_000)
        _ = controller.evaluate(signals: healthy)
        clock.advance(byMs: 15_000)
        XCTAssertEqual(controller.evaluate(signals: healthy).effectiveTier, .normalWiFi)
        clock.advance(byMs: 1_000)
        _ = controller.evaluate(signals: healthy)
        clock.advance(byMs: 15_000)
        let recovered = controller.evaluate(signals: healthy)
        XCTAssertEqual(recovered.effectiveTier, .excellentWiFi)
        XCTAssertFalse(recovered.speculativePreloadPaused)
    }

    func testBackgroundBulkDownloadDoesNotBlockP0SendOrP1UserPageAndPerDesktopIsolation() async throws {
        let clock = VirtualClockBox(initialMs: 50_000)
        let scheduler = UnifiedTaskNetworkScheduler(
            clockMs: { clock.currentMs() },
            initialTier: .excellentWiFi
        )

        let bulk1Started = SignalGate()
        let releaseBulk1 = SignalGate()
        let bulk1Desc = ScheduledTaskDescriptor(
            intent: .runningIncrementalPreload,
            rpcMethod: "StreamAgentStateUpdates",
            hostKey: "desktop:mac-a",
            cascadeId: "cas-demo-1",
            consumer: "background-preloader",
            estimatedBytes: 512_000,
            generation: 1
        )
        XCTAssertEqual(bulk1Desc.priority, .p3RunningPreload)
        XCTAssertEqual(bulk1Desc.resourceClass, .bulkResponse)

        let bulk1Task = Task {
            try await scheduler.execute(descriptor: bulk1Desc) { permit in
                await bulk1Started.signal()
                await releaseBulk1.wait()
                return permit
            }
        }
        await bulk1Started.wait()

        // 2nd bulk on same Desktop queues behind bulk1.
        let bulk2Desc = ScheduledTaskDescriptor(
            intent: .runningIncrementalPreload,
            rpcMethod: "StreamAgentStateUpdates",
            hostKey: "desktop:mac-a",
            cascadeId: "cas-demo-2",
            consumer: "background-preloader",
            estimatedBytes: 256_000,
            generation: 1
        )
        let bulk2Task = Task {
            try await scheduler.execute(descriptor: bulk2Desc) { permit in permit }
        }
        // Wait until bulk2 is queued.
        while await scheduler.diagnosticsSnapshot().queuedCount == 0 {
            await Task.yield()
        }

        // P0 send and P1 user page run immediately with 0ms wait.
        let sendPermit = try await scheduler.execute(
            descriptor: ScheduledTaskDescriptor(
                intent: .sendMessage,
                rpcMethod: "SendUserCascadeMessage",
                hostKey: "desktop:mac-a",
                cascadeId: "cas-demo-1",
                idempotencyKey: "msg-demo-1"
            )
        ) { $0 }
        let pagePermit = try await scheduler.execute(
            descriptor: ScheduledTaskDescriptor(
                intent: .userPageHistory,
                rpcMethod: "StreamAgentStateUpdates",
                hostKey: "desktop:mac-a",
                cascadeId: "cas-demo-1"
            )
        ) { $0 }
        XCTAssertEqual(sendPermit.queueWaitMs, 0)
        XCTAssertEqual(pagePermit.queueWaitMs, 0)
        XCTAssertEqual(pagePermit.effectivePriority, .p1ActiveChat)

        clock.advance(byMs: 350)
        await releaseBulk1.signal()
        _ = try await bulk1Task.value
        let bulk2Permit = try await bulk2Task.value
        XCTAssertEqual(bulk2Permit.queueWaitMs, 350)

        // Per-Desktop isolation: degrade mac-a while mac-b and cloud:direct remain healthy.
        let decA = await scheduler.updateHostCongestionSignals(
            hostKey: "desktop:mac-a",
            signals: CongestionSignals(isTunnelDegraded: true, controlRttMs: 3_000)
        )
        let decB = await scheduler.updateHostCongestionSignals(
            hostKey: "desktop:mac-b",
            signals: CongestionSignals(controlRttMs: 90)
        )
        let decCloud = await scheduler.updateHostCongestionSignals(
            hostKey: "cloud:direct",
            signals: CongestionSignals(controlRttMs: 110)
        )
        XCTAssertEqual(decA.effectiveTier, .veryWeak)
        XCTAssertTrue(decA.speculativePreloadPaused)
        XCTAssertEqual(decB.effectiveTier, .excellentWiFi)
        XCTAssertFalse(decB.speculativePreloadPaused)
        XCTAssertEqual(decCloud.effectiveTier, .excellentWiFi)

        // Rollback flag disables speculative preloads while interactive P0 succeeds.
        let prevFlag = ConnectionPowerPolicy.enableSpeculativePreload
        defer { ConnectionPowerPolicy.enableSpeculativePreload = prevFlag }
        ConnectionPowerPolicy.enableSpeculativePreload = false
        do {
            _ = try await scheduler.execute(descriptor: bulk2Desc) { $0 }
            XCTFail("Expected speculative preload rejection when enableSpeculativePreload is false")
        } catch let err as SchedulerRejectedError {
            XCTAssertEqual(err.reason, .speculativeDisabled)
        }
        let sendWithFlagOff = try await scheduler.execute(
            descriptor: ScheduledTaskDescriptor(
                intent: .sendMessage,
                rpcMethod: "SendUserCascadeMessage",
                hostKey: "desktop:mac-b",
                cascadeId: "cas-demo-b"
            )
        ) { $0 }
        XCTAssertEqual(sendWithFlagOff.effectivePriority, .p0InteractiveCritical)
    }

    func testStreamBackpressureBoundedQueueFullTextIntactCriticalEventsAndStaleDrop() async {
        let clock = VirtualClockBox(initialMs: 10_000)
        let controller = StreamBackpressureController(
            clockMs: { clock.currentMs() },
            config: StreamBackpressureConfig(
                uiCommitWindowMs: 32,
                summaryCommitWindowMs: 200,
                diskWriteWindowMs: 1_000,
                maxPendingStepSlots: 24,
                backpressureHighWatermark: 16,
                backpressureLowWatermark: 8
            )
        )

        let cascadeId = "cas-demo-stream"
        await controller.advanceGeneration(cascadeId: cascadeId, newGeneration: 1)

        var deliveredTextByStep: [Int: String] = [:]
        var deliveredCriticals: [DeliveredCriticalEvent] = []

        func consume(_ batch: StreamCommitBatch?) {
            guard let batch else { return }
            for d in batch.uiDeltas {
                deliveredTextByStep[d.stepIndex, default: ""].append(d.combinedText)
            }
            deliveredCriticals.append(contentsOf: batch.criticalEvents)
        }

        // First readable content emits immediately (0ms).
        let first = await controller.ingest(
            StreamRawEvent(
                cascadeId: cascadeId,
                generation: 1,
                sequence: 1,
                channel: .activeUIDelta,
                stepIndex: 10,
                textDelta: "Hello "
            )
        )
        XCTAssertTrue(first.accepted)
        XCTAssertEqual(first.emittedBatch?.criticalEvents.first?.kind, .firstReadableContent)
        consume(first.emittedBatch)

        var expectedStep10 = "Hello "
        for i in 2...25 {
            clock.advance(byMs: 1)
            let tok = "tok\(i) "
            expectedStep10.append(tok)
            let res = await controller.ingest(
                StreamRawEvent(
                    cascadeId: cascadeId,
                    generation: 1,
                    sequence: Int64(i),
                    channel: .activeUIDelta,
                    stepIndex: 10,
                    textDelta: tok
                )
            )
            consume(res.emittedBatch)
        }

        // Trigger high-watermark burst across distinct steps.
        var sawBackpressure = false
        for stepIdx in 11...28 {
            let res = await controller.ingest(
                StreamRawEvent(
                    cascadeId: cascadeId,
                    generation: 1,
                    sequence: Int64(100 + stepIdx),
                    channel: .activeUIDelta,
                    stepIndex: stepIdx,
                    textDelta: "s\(stepIdx)"
                )
            )
            if res.isBackpressureActive { sawBackpressure = true }
            consume(res.emittedBatch)
        }
        XCTAssertTrue(sawBackpressure)

        // Waiting approval flushes pending text immediately + delivers approval.
        let approvalRes = await controller.ingest(
            StreamRawEvent(
                cascadeId: cascadeId,
                generation: 1,
                sequence: 200,
                channel: .criticalEvent,
                stepIndex: 28,
                criticalKind: .waitingApproval,
                detailTag: "cmd-approval-1"
            )
        )
        XCTAssertEqual(approvalRes.emittedBatch?.isImmediateCriticalFlush, true)
        consume(approvalRes.emittedBatch)

        // Disconnect + Reconnect advances generation 1 -> 2.
        consume(
            await controller.ingest(
                StreamRawEvent(
                    cascadeId: cascadeId,
                    generation: 1,
                    sequence: 201,
                    channel: .criticalEvent,
                    criticalKind: .disconnect
                )
            ).emittedBatch
        )
        await controller.advanceGeneration(cascadeId: cascadeId, newGeneration: 2)
        consume(
            await controller.ingest(
                StreamRawEvent(
                    cascadeId: cascadeId,
                    generation: 2,
                    sequence: 202,
                    channel: .criticalEvent,
                    criticalKind: .reconnect
                )
            ).emittedBatch
        )

        // Stale generation-1 delta & terminal error MUST be dropped.
        let staleDelta = await controller.ingest(
            StreamRawEvent(
                cascadeId: cascadeId,
                generation: 1,
                sequence: 203,
                channel: .activeUIDelta,
                stepIndex: 10,
                textDelta: "STALE_CORRUPTION"
            )
        )
        let staleErr = await controller.ingest(
            StreamRawEvent(
                cascadeId: cascadeId,
                generation: 1,
                sequence: 204,
                channel: .criticalEvent,
                criticalKind: .terminalFailed
            )
        )
        XCTAssertFalse(staleDelta.accepted)
        XCTAssertTrue(staleDelta.droppedAsStale)
        XCTAssertFalse(staleErr.accepted)
        XCTAssertTrue(staleErr.droppedAsStale)

        // Generation 2 completes cleanly.
        expectedStep10.append("FINAL_OK")
        consume(
            await controller.ingest(
                StreamRawEvent(
                    cascadeId: cascadeId,
                    generation: 2,
                    sequence: 205,
                    channel: .activeUIDelta,
                    stepIndex: 10,
                    textDelta: "FINAL_OK"
                )
            ).emittedBatch
        )
        consume(
            await controller.ingest(
                StreamRawEvent(
                    cascadeId: cascadeId,
                    generation: 2,
                    sequence: 206,
                    channel: .criticalEvent,
                    criticalKind: .terminalDone
                )
            ).emittedBatch
        )

        XCTAssertEqual(deliveredTextByStep[10], expectedStep10)
        let kinds = deliveredCriticals.map(\.kind)
        XCTAssertTrue(kinds.contains(.waitingApproval))
        XCTAssertTrue(kinds.contains(.disconnect))
        XCTAssertTrue(kinds.contains(.reconnect))
        XCTAssertTrue(kinds.contains(.terminalDone))
        XCTAssertFalse(kinds.contains(.terminalFailed))

        let diag = await controller.diagnosticsSnapshot()
        XCTAssertGreaterThanOrEqual(diag.staleUpdatesDropped, 2)
        XCTAssertGreaterThan(diag.uiBacklogPeak, 0)
        XCTAssertLessThanOrEqual(diag.uiBacklogPeak, controller.config.maxPendingStepSlots)

        // Verify 200ms non-active summary & 1000ms disk write coalescing windows.
        let s1 = await controller.ingest(
            StreamRawEvent(
                cascadeId: "cas-bg-summary",
                generation: 1,
                sequence: 1,
                channel: .nonActiveSummary,
                summaryRevision: 10
            )
        )
        XCTAssertNil(s1.emittedBatch)
        let d1 = await controller.ingest(
            StreamRawEvent(
                cascadeId: "cas-bg-disk",
                generation: 1,
                sequence: 1,
                channel: .ordinaryDiskWrite,
                payloadBytes: 4_096
            )
        )
        XCTAssertNil(d1.emittedBatch)

        clock.advance(byMs: 199)
        let summaryBefore = await controller.drainDue()
        XCTAssertTrue(summaryBefore.summaryCommits.isEmpty)
        clock.advance(byMs: 1)
        let summaryDrain = await controller.drainDue()
        XCTAssertEqual(summaryDrain.summaryCommits.count, 1)
        XCTAssertTrue(summaryDrain.diskWrites.isEmpty)

        clock.advance(byMs: 799)
        let diskBefore = await controller.drainDue()
        XCTAssertTrue(diskBefore.diskWrites.isEmpty)
        clock.advance(byMs: 1)
        let diskDrain = await controller.drainDue()
        XCTAssertEqual(diskDrain.diskWrites.count, 1)
        XCTAssertEqual(diskDrain.diskWrites.first?.totalPayloadBytes, 4_096)
    }

    func testBackoffReleasesPermitAgePromotionAndExpiredSpeculativeDrop() async throws {
        let clock = VirtualClockBox(initialMs: 200_000)
        let scheduler = UnifiedTaskNetworkScheduler(
            clockMs: { clock.currentMs() },
            config: SchedulerBudgetConfig(agePromotionIntervalMs: 1_500),
            initialTier: .excellentWiFi
        )
        _ = await scheduler.updateHostCongestionSignals(
            hostKey: "desktop:mac-a",
            signals: CongestionSignals(isTunnelDegraded: true, controlRttMs: 3_000)
        )

        // 1. Backoff sleep must NEVER hold an ordinary read permit.
        let permitsBox = VirtualClockBox(initialMs: -1)
        struct TransientError: Error {}
        let result = try await scheduler.executeWithBackoff(
            descriptor: ScheduledTaskDescriptor(
                intent: .essentialSummarySync,
                rpcMethod: "GetAllCascadeTrajectories",
                hostKey: "desktop:mac-a"
            ),
            maxAttempts: 2,
            backoffDelayMs: { _ in 500 },
            sleepFn: { ms in
                let active = await scheduler.diagnosticsSnapshot().activeByClass[.ordinaryRead] ?? -1
                permitsBox.advance(byMs: Int64(active + 1)) // -1 + (0 + 1) == 0 when active == 0
                clock.advance(byMs: ms)
            }
        ) { attempt, _ in
            if attempt == 1 { throw TransientError() }
            return "recovered"
        }
        XCTAssertEqual(result, "recovered")
        XCTAssertEqual(permitsBox.currentMs(), 0, "Read permit MUST be released before sleeping in backoff")

        // 2. Real age-promotion on Swift: occupy mac-a's 1 ordinary read slot, enqueue P4, advance +5s, enqueue P2 -> P4 runs first!
        let holdStart = SignalGate()
        let holdRelease = SignalGate()
        let holdTask = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .openChatFirstScreen,
                    rpcMethod: "StreamAgentStateUpdates",
                    hostKey: "desktop:mac-a"
                )
            ) { _ in
                await holdStart.signal()
                await holdRelease.wait()
            }
        }
        await holdStart.wait()

        actor OrderRecorder {
            var items: [String] = []
            func append(_ s: String) { items.append(s) }
            func snapshot() -> [String] { items }
        }
        let order = OrderRecorder()

        let p4Task = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .listOrProjectMetadata,
                    rpcMethod: "GetWorkspaceInfos",
                    hostKey: "desktop:mac-a"
                )
            ) { permit in
                await order.append("p4")
                return permit
            }
        }
        while await scheduler.diagnosticsSnapshot().queuedCount < 1 {
            await Task.yield()
        }

        clock.advance(byMs: 5_000) // ages P4 by 3 ranks (P4 -> P1)
        let p2Task = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .essentialSummarySync,
                    rpcMethod: "GetAllCascadeTrajectories",
                    hostKey: "desktop:mac-a"
                )
            ) { permit in
                await order.append("p2")
                return permit
            }
        }
        while await scheduler.diagnosticsSnapshot().queuedCount < 2 {
            await Task.yield()
        }

        await holdRelease.signal()
        _ = try await holdTask.value
        let p4Permit = try await p4Task.value
        _ = try await p2Task.value
        let recordedOrder = await order.snapshot()
        XCTAssertTrue(p4Permit.wasAgePromoted, "Starved essential P4 task must be age-promoted")
        XCTAssertEqual(recordedOrder, ["p4", "p2"], "Age-promoted P4 task must run ahead of fresher P2")

        // 3. Real expired speculative preload drop on Swift.
        let bulkHoldStart = SignalGate()
        let bulkHoldRelease = SignalGate()
        let bulkHoldTask = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .runningIncrementalPreload,
                    rpcMethod: "StreamAgentStateUpdates",
                    hostKey: "desktop:mac-b",
                    cascadeId: "cas-b-1"
                )
            ) { _ in
                await bulkHoldStart.signal()
                await bulkHoldRelease.wait()
            }
        }
        await bulkHoldStart.wait()

        let expiredDeadline = clock.currentMs() + 500
        let expiredTask = Task<SchedulerRejectReason?, Never> {
            do {
                _ = try await scheduler.execute(
                    descriptor: ScheduledTaskDescriptor(
                        intent: .runningIncrementalPreload,
                        rpcMethod: "StreamAgentStateUpdates",
                        hostKey: "desktop:mac-b",
                        cascadeId: "cas-b-expired",
                        deadlineMs: expiredDeadline
                    )
                ) { $0 }
                return nil
            } catch let err as SchedulerRejectedError {
                return err.reason
            } catch {
                return nil
            }
        }
        while await scheduler.diagnosticsSnapshot().queuedCount < 1 {
            await Task.yield()
        }

        clock.advance(byMs: 600)
        await bulkHoldRelease.signal()
        _ = try await bulkHoldTask.value
        let expiredReason = await expiredTask.value
        XCTAssertEqual(expiredReason, .deadlineExpired)
        let diagAfterExpiry = await scheduler.diagnosticsSnapshot()
        XCTAssertGreaterThanOrEqual(diagAfterExpiry.expiredSpeculativeDropped, 1)

        // 4. Preload hit/wasted tracking.
        await scheduler.recordPreloadCompleted(cascadeId: "cas-hit", estimatedBytes: 40_000)
        await scheduler.recordPreloadCompleted(cascadeId: "cas-miss", estimatedBytes: 60_000)
        let hit = await scheduler.recordPreloadConsumedByUser(cascadeId: "cas-hit")
        XCTAssertTrue(hit)
        await scheduler.recordPreloadEvictedOrCancelled(cascadeId: "cas-miss")
        let diag = await scheduler.diagnosticsSnapshot()
        XCTAssertEqual(diag.preloadHitCount, 1)
        XCTAssertEqual(diag.preloadTotalCount, 2)
        XCTAssertEqual(diag.wastedPreloadBytes, 60_000)
    }

    func testDeleteClearsBackpressureQueueWaitRecoversGlobalDecodeClearsHostAndQueuedSpeculativeSheds() async throws {
        let clock = VirtualClockBox(initialMs: 300_000)

        // Fix 1: DELETE on pressured cascade clears backpressure & backlog count.
        final class TransitionBox: @unchecked Sendable {
            private let lock = NSLock()
            private var items: [(Int, Bool)] = []
            func append(_ v: (Int, Bool)) { lock.lock(); defer { lock.unlock() }; items.append(v) }
            func last() -> (Int, Bool)? { lock.lock(); defer { lock.unlock() }; return items.last }
        }
        let transitions = TransitionBox()
        let bpController = StreamBackpressureController(
            clockMs: { clock.currentMs() },
            config: StreamBackpressureConfig(
                maxPendingStepSlots: 32,
                backpressureHighWatermark: 16,
                backpressureLowWatermark: 8
            ),
            onBackpressureChanged: { backlog, pressured in
                transitions.append((backlog, pressured))
            }
        )
        await bpController.advanceGeneration(cascadeId: "cas-del", newGeneration: 1)
        _ = await bpController.ingest(
            StreamRawEvent(cascadeId: "cas-del", generation: 1, sequence: 1, channel: .activeUIDelta, stepIndex: 0, textDelta: "init")
        )
        for s in 1...17 {
            _ = await bpController.ingest(
                StreamRawEvent(cascadeId: "cas-del", generation: 1, sequence: Int64(s + 1), channel: .activeUIDelta, stepIndex: s, textDelta: "x")
            )
        }
        let beforeDelete = await bpController.diagnosticsSnapshot()
        XCTAssertTrue(beforeDelete.isBackpressureActive)

        let delRes = await bpController.ingest(
            StreamRawEvent(cascadeId: "cas-del", generation: 1, sequence: 100, channel: .criticalEvent, criticalKind: .delete)
        )
        XCTAssertTrue(delRes.accepted)
        XCTAssertFalse(delRes.isBackpressureActive)
        XCTAssertEqual(delRes.currentUiBacklog, 0)
        XCTAssertEqual(transitions.last()?.0, 0)
        XCTAssertEqual(transitions.last()?.1, false)

        // Fix 2: Stale host.lastQueueWaitMs spike must NOT trap host in SEVERE congestion forever.
        let scheduler = UnifiedTaskNetworkScheduler(
            clockMs: { clock.currentMs() },
            config: SchedulerBudgetConfig(
                decodePauseWatermark: 16,
                decodeResumeWatermark: 8,
                congestionRecoveryHoldMs: 15_000,
                congestionMinHealthySamples: 2
            ),
            initialTier: .excellentWiFi
        )
        let b1Start = SignalGate()
        let b1Release = SignalGate()
        let b1 = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .runningIncrementalPreload,
                    rpcMethod: "StreamAgentStateUpdates",
                    hostKey: "desktop:mac-a",
                    cascadeId: "cas-1"
                )
            ) { _ in
                await b1Start.signal()
                await b1Release.wait()
            }
        }
        await b1Start.wait()
        let b2 = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .runningIncrementalPreload,
                    rpcMethod: "StreamAgentStateUpdates",
                    hostKey: "desktop:mac-a",
                    cascadeId: "cas-2"
                )
            ) { $0 }
        }
        while await scheduler.diagnosticsSnapshot().queuedCount < 1 {
            await Task.yield()
        }
        clock.advance(byMs: 2_000)
        await b1Release.signal()
        _ = try await b1.value
        let b2Permit = try await b2.value
        XCTAssertEqual(b2Permit.queueWaitMs, 2_000)

        let spikeDec = await scheduler.updateHostCongestionSignals(
            hostKey: "desktop:mac-a",
            signals: CongestionSignals(controlRttMs: 80)
        )
        XCTAssertEqual(spikeDec.congestionLevel, .severe)
        XCTAssertEqual(spikeDec.effectiveTier, .veryWeak)

        clock.advance(byMs: 1_000)
        let healthyStart = await scheduler.updateHostCongestionSignals(
            hostKey: "desktop:mac-a",
            signals: CongestionSignals(controlRttMs: 80)
        )
        XCTAssertEqual(healthyStart.congestionLevel, .none)
        clock.advance(byMs: 15_000)
        let steppedUp = await scheduler.updateHostCongestionSignals(
            hostKey: "desktop:mac-a",
            signals: CongestionSignals(controlRttMs: 80)
        )
        XCTAssertEqual(steppedUp.effectiveTier, .weak)

        // Fix 3: Global decode backlog clear unblocks per-host decodeBacklog(20, "desktop:mac-b").
        await scheduler.updateDecodeBacklog(pendingDecodeCount: 20, hostKey: "desktop:mac-b")
        let resumedBulkGate = SignalGate()
        let pausedTask = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .runningIncrementalPreload,
                    rpcMethod: "StreamAgentStateUpdates",
                    hostKey: "desktop:mac-b",
                    cascadeId: "cas-b-bp"
                )
            ) { _ in
                await resumedBulkGate.signal()
            }
        }
        while await scheduler.diagnosticsSnapshot().queuedCount < 1 {
            await Task.yield()
        }
        await scheduler.updateDecodeBacklog(pendingDecodeCount: 0, hostKey: nil)
        await resumedBulkGate.wait()
        _ = try await pausedTask.value

        // Fix 4: Queued speculative task without deadline sheds when enableSpeculativePreload flips false.
        let prevFlag = ConnectionPowerPolicy.enableSpeculativePreload
        defer { ConnectionPowerPolicy.enableSpeculativePreload = prevFlag }
        ConnectionPowerPolicy.enableSpeculativePreload = true
        let holdStart = SignalGate()
        let holdRelease = SignalGate()
        let holdTask = Task {
            try await scheduler.execute(
                descriptor: ScheduledTaskDescriptor(
                    intent: .runningIncrementalPreload,
                    rpcMethod: "StreamAgentStateUpdates",
                    hostKey: "desktop:mac-b",
                    cascadeId: "cas-b-hold"
                )
            ) { _ in
                await holdStart.signal()
                await holdRelease.wait()
            }
        }
        await holdStart.wait()

        let queuedSpecTask = Task<SchedulerRejectReason?, Never> {
            do {
                _ = try await scheduler.execute(
                    descriptor: ScheduledTaskDescriptor(
                        intent: .runningIncrementalPreload,
                        rpcMethod: "StreamAgentStateUpdates",
                        hostKey: "desktop:mac-b",
                        cascadeId: "cas-b-queued",
                        deadlineMs: nil
                    )
                ) { $0 }
                return nil
            } catch let err as SchedulerRejectedError {
                return err.reason
            } catch {
                return nil
            }
        }
        while await scheduler.diagnosticsSnapshot().queuedCount < 1 {
            await Task.yield()
        }

        ConnectionPowerPolicy.enableSpeculativePreload = false
        await holdRelease.signal()
        _ = try await holdTask.value
        let specReason = await queuedSpecTask.value
        XCTAssertEqual(specReason, .speculativeDisabled)
        let finalDiag = await scheduler.diagnosticsSnapshot()
        XCTAssertGreaterThanOrEqual(finalDiag.speculativeDisabledDrops, 1)
    }
}
