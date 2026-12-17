import Foundation
import XCTest
@testable import AntigravityData

final class ReadRequestCoordinatorTests: XCTestCase {

    // MARK: - Deterministic Virtual Monotonic Clock & Gate Helpers

    private final class VirtualMonotonicClock: @unchecked Sendable {
        private let lock = NSLock()
        private var currentMs: Int64 = 0
        private var nextSleeperId: UInt64 = 1
        private var sleepers: [(id: UInt64, wakeAtMs: Int64, continuation: CheckedContinuation<Void, Error>)] = []

        func nowMs() -> Int64 {
            lock.lock()
            defer { lock.unlock() }
            return currentMs
        }

        func sleep(ms: Int64) async throws {
            let clamped = max(0, ms)
            if clamped == 0 { return }
            let id: UInt64 = lock.withLock {
                let assigned = nextSleeperId
                nextSleeperId &+= 1
                return assigned
            }
            try await withTaskCancellationHandler {
                try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                    lock.lock()
                    if Task.isCancelled {
                        lock.unlock()
                        cont.resume(throwing: CancellationError())
                        return
                    }
                    let target = currentMs + clamped
                    sleepers.append((id: id, wakeAtMs: target, continuation: cont))
                    lock.unlock()
                }
            } onCancel: {
                let contToCancel: CheckedContinuation<Void, Error>? = lock.withLock {
                    if let idx = sleepers.firstIndex(where: { $0.id == id }) {
                        return sleepers.remove(at: idx).continuation
                    }
                    return nil
                }
                contToCancel?.resume(throwing: CancellationError())
            }
        }

        func advance(by deltaMs: Int64) async {
            let toWake: [CheckedContinuation<Void, Error>] = lock.withLock {
                currentMs += max(0, deltaMs)
                var woken: [CheckedContinuation<Void, Error>] = []
                var remaining: [(id: UInt64, wakeAtMs: Int64, continuation: CheckedContinuation<Void, Error>)] = []
                for s in sleepers {
                    if s.wakeAtMs <= currentMs {
                        woken.append(s.continuation)
                    } else {
                        remaining.append(s)
                    }
                }
                sleepers = remaining
                return woken
            }
            for cont in toWake {
                cont.resume()
            }
            // Yield so awakened detached timers can hop onto coordinator actor deterministically.
            for _ in 0..<8 {
                await Task.yield()
            }
        }
    }

    private actor AsyncGate<T: Sendable> {
        private var result: Result<T, Error>?
        private var waiters: [CheckedContinuation<T, Error>] = []

        func wait() async throws -> T {
            if let result {
                return try result.get()
            }
            return try await withTaskCancellationHandler {
                try await withCheckedThrowingContinuation { cont in
                    if let result {
                        cont.resume(with: result)
                    } else if Task.isCancelled {
                        cont.resume(throwing: CancellationError())
                    } else {
                        waiters.append(cont)
                    }
                }
            } onCancel: {
                Task { await self.cancelAllWaitersIfNeeded() }
            }
        }

        private func cancelAllWaitersIfNeeded() {
            guard result == nil else { return }
            let pending = waiters
            waiters.removeAll()
            for cont in pending {
                cont.resume(throwing: CancellationError())
            }
        }

        func resolve(_ value: T) {
            result = .success(value)
            let pending = waiters
            waiters.removeAll()
            for cont in pending {
                cont.resume(returning: value)
            }
        }

        func fail(_ error: Error) {
            result = .failure(error)
            let pending = waiters
            waiters.removeAll()
            for cont in pending {
                cont.resume(throwing: error)
            }
        }
    }

    private final class AtomicCounter: @unchecked Sendable {
        private let lock = NSLock()
        private var storage: Int = 0

        var value: Int {
            lock.withLock { storage }
        }

        @discardableResult
        func increment() -> Int {
            lock.withLock {
                storage += 1
                return storage
            }
        }
    }

    private final class AtomicList<T: Sendable>: @unchecked Sendable {
        private let lock = NSLock()
        private var storage: [T] = []

        func append(_ item: T) {
            lock.withLock { storage.append(item) }
        }

        func snapshot() -> [T] {
            lock.withLock { storage }
        }
    }

    private struct FakeStep: Sendable, Equatable {
        let stepIndex: Int
        let body: String
    }

    private struct SimulatedRpcFailure: Error, Sendable {}

    private func demoKey(
        method: String = "GetAllCascadeTrajectories",
        hostId: String = "demo-mac-1",
        accountId: String = "demo-acct-1",
        channel: String = "relay",
        resourceId: String = "cas-demo-1",
        params: CanonicalRequestParams = .empty(),
        responseFormat: String = "application/json",
        fieldsSignature: String = "fields=default",
        protocolCapabilitySignature: String = "v2.40|proto=true",
        connectionGeneration: Int64 = 1
    ) -> ReadRequestKey {
        ReadRequestKey(
            accountContextHash: ReadRequestKey.hashAccountContext(accountId: accountId, authUser: "0"),
            channel: channel,
            targetHostId: hostId,
            resourceId: resourceId,
            method: method,
            params: params,
            responseFormat: responseFormat,
            fieldsSignature: fieldsSignature,
            protocolCapabilitySignature: protocolCapabilitySignature,
            connectionGeneration: connectionGeneration
        )
    }

    private func waitUntil(_ condition: @escaping @Sendable () async -> Bool) async {
        for _ in 0..<200 {
            if await condition() { return }
            await Task.yield()
            try? await Task.sleep(nanoseconds: 1_000_000)
        }
    }

    // MARK: - Section 8.1a Virtual-Clock Coalescing Regression Matrix

    func testFirstInteractiveReadDispatchesWithZeroArtificialDebounce() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let dispatchedTimes = AtomicList<Int64>()

        let outcome = try await coordinator.executeWithOutcome(
            key: demoKey(method: "GetWorkspaceInfos"),
            options: ReadExecutionOptions(ttlMs: ReadTtlPolicy.workspacesMs, priority: .p0Interactive)
        ) { _ in
            dispatchedTimes.append(clock.nowMs())
            return "workspaces-ok"
        }

        XCTAssertEqual(dispatchedTimes.snapshot(), [0], "1st interactive read must dispatch immediately at 0ms")
        XCTAssertEqual(outcome.value, "workspaces-ok")
        XCTAssertEqual(outcome.hitKind, .dispatchedFresh)
        await coordinator.close()
    }

    func testFiveConcurrentReadersShareSingleUpstreamCallAndSingleDecode() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let key = demoKey(method: "GetAllCascadeTrajectories")
        let gate = AsyncGate<Void>()
        let upstreamCalls = AtomicCounter()
        let decodeCalls = AtomicCounter()

        let tasks: [Task<ReadExecutionOutcome<[String]>, Error>] = (0..<5).map { _ in
            Task {
                try await coordinator.executeWithOutcome(
                    key: key,
                    options: ReadExecutionOptions(ttlMs: ReadTtlPolicy.summariesMs)
                ) { _ in
                    upstreamCalls.increment()
                    try await gate.wait()
                    decodeCalls.increment()
                    return ["cas-demo-1", "cas-demo-2"]
                }
            }
        }

        await waitUntil { await coordinator.statsSnapshot().sharedReadHits == 4 }
        XCTAssertEqual(upstreamCalls.value, 1, "5 concurrent identical readers must share 1 upstream dispatch")
        await gate.resolve(())

        var outcomes: [ReadExecutionOutcome<[String]>] = []
        for t in tasks {
            outcomes.append(try await t.value)
        }
        XCTAssertEqual(upstreamCalls.value, 1)
        XCTAssertEqual(decodeCalls.value, 1, "Shared decode must run exactly once")
        XCTAssertTrue(outcomes.allSatisfy { $0.value == ["cas-demo-1", "cas-demo-2"] })
        XCTAssertEqual(outcomes.filter { $0.hitKind == .dispatchedFresh }.count, 1)
        XCTAssertEqual(outcomes.filter { $0.hitKind == .inFlightCoalesced }.count, 4)

        let stats = await coordinator.statsSnapshot()
        XCTAssertEqual(stats.sharedReadHits, 4)
        XCTAssertEqual(stats.inFlightCoalescedHits, 4)
        XCTAssertEqual(stats.duplicateDecodeCount, 0)
        XCTAssertEqual(stats.wrongReuseCount, 0)
        await coordinator.close()
    }

    func testGraceWindowHalfOpenBoundary299Rejoins300And301StartFresh() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let key = demoKey(method: "GetWorkspaceInfos")
        let dispatches = AtomicCounter()

        // Case A: Rejoin at 299ms -> rejoins SAME in-flight task
        let gate1 = AsyncGate<String>()
        let waiter1 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(
                    ttlMs: 0,
                    graceMs: LastConsumerGracePolicy.short300ms.graceMs,
                    estimatedResponseBytes: 4_096
                )
            ) { _ in
                dispatches.increment()
                return try await gate1.wait()
            }
        }
        await waitUntil { dispatches.value == 1 }

        await clock.advance(by: 100)
        waiter1.cancel()
        _ = try? await waiter1.value

        // Advance 299ms -> 1ms before 300ms grace expires
        await clock.advance(by: 299)
        let waiter2 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(
                    ttlMs: 0,
                    graceMs: LastConsumerGracePolicy.short300ms.graceMs,
                    estimatedResponseBytes: 4_096
                )
            ) { _ in
                dispatches.increment()
                return "unexpected-fresh"
            }
        }
        await waitUntil { await coordinator.statsSnapshot().graceRejoinHits == 1 }
        XCTAssertEqual(dispatches.value, 1, "Arrival at 299ms must rejoin existing task")
        await gate1.resolve("rejoined-payload")
        let outcome2 = try await waiter2.value
        XCTAssertEqual(outcome2.value, "rejoined-payload")
        XCTAssertEqual(outcome2.hitKind, .graceRejoin)
        let statsAfterRejoin = await coordinator.statsSnapshot()
        XCTAssertEqual(statsAfterRejoin.graceRejoinHits, 1)
        XCTAssertEqual(statsAfterRejoin.wastedCancelBytes, 0)

        // Case B: Exact 300ms boundary -> expired, MUST start fresh without resurrecting dead task
        let gate2 = AsyncGate<String>()
        let waiter3 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(
                    ttlMs: 0,
                    graceMs: LastConsumerGracePolicy.short300ms.graceMs,
                    estimatedResponseBytes: 8_192
                )
            ) { _ in
                dispatches.increment()
                return try await gate2.wait()
            }
        }
        await waitUntil { dispatches.value == 2 }
        waiter3.cancel()
        _ = try? await waiter3.value

        await clock.advance(by: 300)
        await waitUntil { await coordinator.activeInFlightCount() == 0 }
        let outcome4 = try await coordinator.executeWithOutcome(
            key: key,
            options: ReadExecutionOptions(ttlMs: 0, graceMs: LastConsumerGracePolicy.short300ms.graceMs)
        ) { _ in
            dispatches.increment()
            return "fresh-at-300ms"
        }
        XCTAssertEqual(dispatches.value, 3, "Arrival at exact 300ms boundary must start fresh")
        XCTAssertEqual(outcome4.value, "fresh-at-300ms")
        XCTAssertEqual(outcome4.hitKind, .dispatchedFresh)
        let statsAfter300 = await coordinator.statsSnapshot()
        XCTAssertEqual(statsAfter300.wastedCancelBytes, 8_192)

        // Case C: 301ms after departure -> starts fresh cleanly
        let gate3 = AsyncGate<String>()
        let waiter5 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(
                    ttlMs: 0,
                    graceMs: LastConsumerGracePolicy.short300ms.graceMs,
                    estimatedResponseBytes: 2_048
                )
            ) { _ in
                dispatches.increment()
                return try await gate3.wait()
            }
        }
        await waitUntil { dispatches.value == 4 }
        waiter5.cancel()
        _ = try? await waiter5.value

        await clock.advance(by: 301)
        await waitUntil { await coordinator.activeInFlightCount() == 0 }
        let outcome6 = try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 0)) { _ in
            dispatches.increment()
            return "fresh-at-301ms"
        }
        XCTAssertEqual(dispatches.value, 5)
        XCTAssertEqual(outcome6.value, "fresh-at-301ms")
        XCTAssertEqual(outcome6.hitKind, .dispatchedFresh)
        await coordinator.close()
    }

    func testMonotonicTtlHalfOpenBoundary499Hit500And501MissAndMidFlightInvalidation() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let key = demoKey(method: "GetAllCascadeTrajectories")
        let fetchCount = AtomicCounter()

        await clock.advance(by: 1_000)
        let r0 = try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 500)) { _ in
            "snap-\(fetchCount.increment())"
        }
        XCTAssertEqual(r0.value, "snap-1")
        XCTAssertEqual(r0.hitKind, .dispatchedFresh)

        // Hit at 200ms MUST NOT extend TTL
        await clock.advance(by: 200)
        let rMid = try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 500)) { _ in
            "snap-\(fetchCount.increment())"
        }
        XCTAssertEqual(rMid.value, "snap-1")
        XCTAssertEqual(rMid.hitKind, .completedCache)

        // Age 499ms -> HIT
        await clock.advance(by: 299)
        let r499 = try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 500)) { _ in
            "snap-\(fetchCount.increment())"
        }
        XCTAssertEqual(r499.value, "snap-1")
        XCTAssertEqual(r499.hitKind, .completedCache)
        XCTAssertEqual(fetchCount.value, 1)

        // Age 500ms (exact boundary) -> MUST re-validate!
        await clock.advance(by: 1)
        let r500 = try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 500)) { _ in
            "snap-\(fetchCount.increment())"
        }
        XCTAssertEqual(r500.value, "snap-2")
        XCTAssertEqual(r500.hitKind, .dispatchedFresh)

        // Age 501ms -> MUST re-validate!
        await clock.advance(by: 501)
        let r501 = try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 500)) { _ in
            "snap-\(fetchCount.increment())"
        }
        XCTAssertEqual(r501.value, "snap-3")
        XCTAssertEqual(r501.hitKind, .dispatchedFresh)

        // Mid-flight invalidation prevents stale late response from overwriting newer revision or refreshing TTL
        let revKey = demoKey(method: "GetCascadeTrajectory", resourceId: "cas-rev-1")
        let staleGate = AsyncGate<String>()
        let freshGate = AsyncGate<String>()
        let revDispatches = AtomicCounter()

        let staleTask = Task {
            try await coordinator.executeWithOutcome(key: revKey, options: ReadExecutionOptions(ttlMs: 5_000)) { _ in
                revDispatches.increment()
                return try await staleGate.wait()
            }
        }
        await waitUntil { revDispatches.value == 1 }

        await clock.advance(by: 100)
        await coordinator.invalidateResource(targetHostId: "demo-mac-1", resourceId: "cas-rev-1", reason: .newMessage)

        let freshTask = Task {
            try await coordinator.executeWithOutcome(key: revKey, options: ReadExecutionOptions(ttlMs: 5_000)) { _ in
                revDispatches.increment()
                return try await freshGate.wait()
            }
        }
        await waitUntil { revDispatches.value == 2 }

        await clock.advance(by: 50)
        await freshGate.resolve("fresh-rev-1")
        let freshVal = try await freshTask.value
        XCTAssertEqual(freshVal.value, "fresh-rev-1")

        // Stale finishes 2850ms later -> cannot overwrite fresh-rev-1 or refresh its TTL!
        await clock.advance(by: 2_850)
        await staleGate.resolve("stale-rev-0")
        let staleVal = try await staleTask.value
        XCTAssertEqual(staleVal.value, "stale-rev-0")

        let cachedCheck = try await coordinator.executeWithOutcome(key: revKey, options: ReadExecutionOptions(ttlMs: 5_000)) { _ in
            revDispatches.increment()
            return "unexpected"
        }
        XCTAssertEqual(cachedCheck.value, "fresh-rev-1")
        XCTAssertEqual(cachedCheck.hitKind, .completedCache)
        let stats = await coordinator.statsSnapshot()
        XCTAssertGreaterThanOrEqual(stats.staleWritePreventedCount, 1)
        XCTAssertEqual(stats.wrongReuseCount, 0)
        await coordinator.close()
    }

    func testWaiterTimeoutAndCancellationIsolationAndSharedFailureNotMultiplyingRetries() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let key = demoKey(method: "GetWorkspaceInfos")
        let gate = AsyncGate<String>()
        let dispatches = AtomicCounter()
        let promoted = AtomicList<ReadRequestPriority>()

        let waiter1 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(
                    ttlMs: 0,
                    priority: .p3Preload,
                    waiterDeadlineMs: 150,
                    onPriorityPromoted: { promoted.append($0) }
                )
            ) { _ in
                dispatches.increment()
                return try await gate.wait()
            }
        }
        await waitUntil { dispatches.value == 1 }

        let waiter2 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(ttlMs: 0, priority: .p0Interactive, waiterDeadlineMs: 1_000)
            ) { _ in
                dispatches.increment()
                return "unexpected"
            }
        }
        let waiter3 = Task {
            try await coordinator.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(ttlMs: 0, priority: .p2EssentialSync)
            ) { _ in
                dispatches.increment()
                return "unexpected"
            }
        }
        await waitUntil {
            let hits = await coordinator.statsSnapshot().inFlightCoalescedHits
            return promoted.snapshot() == [.p0Interactive] && hits == 2
        }

        // Explicitly cancel waiter3 at 50ms -> does NOT disturb waiter1 or waiter2
        await clock.advance(by: 50)
        waiter3.cancel()
        _ = try? await waiter3.value

        // Advance remaining 100ms (t = 150ms) -> waiter1 times out independently while waiter2 keeps waiting!
        await clock.advance(by: 100)
        do {
            _ = try await waiter1.value
            XCTFail("Waiter 1 should have timed out at 150ms")
        } catch is ReadWaiterTimeoutError {
            // expected
        }

        await clock.advance(by: 250)
        await gate.resolve("shared-ok")
        let out2 = try await waiter2.value
        XCTAssertEqual(out2.value, "shared-ok")
        XCTAssertEqual(dispatches.value, 1)

        // Shared failure does NOT multiply retries and NEVER populates success cache
        let failKey = demoKey(method: "ListInstances")
        let failGate = AsyncGate<String>()
        let failDispatches = AtomicCounter()
        let failWaiters: [Task<String, Error>] = (0..<5).map { _ in
            Task {
                try await coordinator.execute(key: failKey, options: ReadExecutionOptions(ttlMs: 2_000)) { _ in
                    failDispatches.increment()
                    return try await failGate.wait()
                }
            }
        }
        await waitUntil { await coordinator.statsSnapshot().inFlightCoalescedHits >= 6 }
        await failGate.fail(SimulatedRpcFailure())
        var failureCount = 0
        for w in failWaiters {
            do {
                _ = try await w.value
            } catch is SimulatedRpcFailure {
                failureCount += 1
            }
        }
        XCTAssertEqual(failureCount, 5)
        XCTAssertEqual(failDispatches.value, 1, "Shared failure must not multiply retries")

        let recovered = try await coordinator.executeWithOutcome(key: failKey, options: ReadExecutionOptions(ttlMs: 2_000)) { _ in
            failDispatches.increment()
            return "recovered"
        }
        XCTAssertEqual(recovered.value, "recovered")
        XCTAssertEqual(recovered.hitKind, .dispatchedFresh)
        XCTAssertEqual(failDispatches.value, 2)
        await coordinator.close()
    }

    func testEmptyAndPartialPagesLeaveMissingStepsRetryable() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let scope = StepRangeScopeKey(
            accountContextHash: ReadRequestKey.hashAccountContext(accountId: "demo-acct-1"),
            channel: "relay",
            targetHostId: "demo-mac-1",
            resourceId: "cas-demo-long",
            method: "GetCascadeTrajectorySteps",
            responseFormat: "application/proto",
            connectionGeneration: 1
        )
        let page = StepInterval(startInclusive: 30, endExclusive: 35)
        let options = ReadExecutionOptions(ttlMs: 30_000)
        for indices in [[Int](), [34, 30, 34, 33]] {
            let result = try await coordinator.executeStepRange(
                scopeKey: scope, requestedInterval: page, options: options,
                stepIndexOf: { (step: Int) in step }
            ) { _, _ in indices }
            XCTAssertEqual(result.dispatchedDeltas, [page])
        }
        let retry = try await coordinator.executeStepRange(
            scopeKey: scope, requestedInterval: page, options: options,
            stepIndexOf: { (step: Int) in step }
        ) { delta, _ in Array(delta.startInclusive..<delta.endExclusive) }
        XCTAssertEqual(retry.dispatchedDeltas, [StepInterval(startInclusive: 31, endExclusive: 33)])
        XCTAssertEqual(retry.steps, Array(30..<35))
        await coordinator.close()
    }

    func testIntervalSubtraction50CachedPlus50InFlightAnd120RequestFetchesOnly20Delta() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let scope = StepRangeScopeKey(
            accountContextHash: ReadRequestKey.hashAccountContext(accountId: "demo-acct-1"),
            channel: "relay",
            targetHostId: "demo-mac-1",
            resourceId: "cas-demo-long",
            method: "GetCascadeTrajectorySteps",
            responseFormat: "application/proto",
            connectionGeneration: 1
        )
        let dispatched = AtomicList<StepInterval>()

        // 1. Seed cached [3651, 3701) (50 steps)
        let cachedOut = try await coordinator.executeStepRange(
            scopeKey: scope,
            requestedInterval: StepInterval(startInclusive: 3651, endExclusive: 3701),
            options: ReadExecutionOptions(ttlMs: 5_000),
            stepIndexOf: { (s: FakeStep) in s.stepIndex }
        ) { delta, _ in
            dispatched.append(delta)
            return (delta.startInclusive..<delta.endExclusive).map { FakeStep(stepIndex: $0, body: "cached-\($0)") }
        }
        XCTAssertEqual(cachedOut.steps.count, 50)

        // 2. Start in-flight [3601, 3651) (50 steps)
        let inFlightGate = AsyncGate<Void>()
        let inFlightTask = Task {
            try await coordinator.executeStepRange(
                scopeKey: scope,
                requestedInterval: StepInterval(startInclusive: 3601, endExclusive: 3651),
                options: ReadExecutionOptions(ttlMs: 5_000),
                stepIndexOf: { (s: FakeStep) in s.stepIndex }
            ) { delta, _ in
                dispatched.append(delta)
                try await inFlightGate.wait()
                return (delta.startInclusive..<delta.endExclusive).map { FakeStep(stepIndex: $0, body: "inflight-\($0)") }
            }
        }
        await waitUntil { dispatched.snapshot().count == 2 }

        // 3. Request [3581, 3701) (120 steps) -> dispatches ONLY [3581, 3601) (20 steps)!
        let wideTask = Task {
            try await coordinator.executeStepRange(
                scopeKey: scope,
                requestedInterval: StepInterval(startInclusive: 3581, endExclusive: 3701),
                options: ReadExecutionOptions(ttlMs: 5_000),
                stepIndexOf: { (s: FakeStep) in s.stepIndex }
            ) { delta, _ in
                dispatched.append(delta)
                return (delta.startInclusive..<delta.endExclusive).map { FakeStep(stepIndex: $0, body: "delta-\($0)") }
            }
        }
        await waitUntil { dispatched.snapshot().count == 3 }
        await inFlightGate.resolve(())

        let inFlightOut = try await inFlightTask.value
        let wideOut = try await wideTask.value
        XCTAssertEqual(inFlightOut.steps.count, 50)
        XCTAssertEqual(wideOut.steps.count, 120)
        XCTAssertEqual(wideOut.steps.map(\.stepIndex), Array(3581..<3701))
        XCTAssertEqual(wideOut.dispatchedDeltas, [StepInterval(startInclusive: 3581, endExclusive: 3601)])
        XCTAssertEqual(wideOut.cachedIntervalsUsed, [StepInterval(startInclusive: 3651, endExclusive: 3701)])
        XCTAssertEqual(wideOut.inFlightIntervalsJoined, [StepInterval(startInclusive: 3601, endExclusive: 3651)])
        await coordinator.close()
    }

    func testCrossHostAccountFieldBinaryProtobufNonSharingAndIdenticalWritesKeptSeparate() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )

        // Binary-safe Protobuf bytes that would collapse if UTF-8 stringified
        let protoA = CanonicalRequestParams.fromProtobuf(Data([0x08, 0x80, 0xFF, 0x01]))
        let protoB = CanonicalRequestParams.fromProtobuf(Data([0x08, 0xFE, 0xC0, 0x01]))
        XCTAssertNotEqual(protoA, protoB)

        // Privacy safety: raw tokens/hosts/cascadeIds never appear in tags
        let secretKey = ReadRequestKey(
            accountContextHash: ReadRequestKey.hashAccountContext(
                accountId: "user@demo.invalid",
                authUser: "0",
                credentialFingerprintSeed: "SAPISID=super-secret-token"
            ),
            channel: "relay",
            targetHostId: "demo-mac-host",
            resourceId: "cas-secret-1",
            method: "GetCascadeTrajectorySteps",
            params: protoA
        )
        XCTAssertFalse(secretKey.accountContextHash.contains("super-secret-token"))
        XCTAssertFalse(secretKey.anonymizedTag().contains("demo-mac-host"))
        XCTAssertFalse(secretKey.anonymizedTag().contains("cas-secret-1"))

        let distinctKeys: [ReadRequestKey] = [
            demoKey(hostId: "demo-mac-1", accountId: "acct-1", params: protoA, fieldsSignature: "f=a", protocolCapabilitySignature: "cap=1", connectionGeneration: 1),
            demoKey(hostId: "demo-mac-2", accountId: "acct-1", params: protoA, fieldsSignature: "f=a", protocolCapabilitySignature: "cap=1", connectionGeneration: 1),
            demoKey(hostId: "demo-mac-1", accountId: "acct-2", params: protoA, fieldsSignature: "f=a", protocolCapabilitySignature: "cap=1", connectionGeneration: 1),
            demoKey(hostId: "demo-mac-1", accountId: "acct-1", params: protoA, fieldsSignature: "f=b", protocolCapabilitySignature: "cap=1", connectionGeneration: 1),
            demoKey(hostId: "demo-mac-1", accountId: "acct-1", params: protoA, fieldsSignature: "f=a", protocolCapabilitySignature: "cap=2", connectionGeneration: 1),
            demoKey(hostId: "demo-mac-1", accountId: "acct-1", params: protoA, fieldsSignature: "f=a", protocolCapabilitySignature: "cap=1", connectionGeneration: 2),
            demoKey(hostId: "demo-mac-1", accountId: "acct-1", params: protoB, fieldsSignature: "f=a", protocolCapabilitySignature: "cap=1", connectionGeneration: 1),
        ]
        let gate = AsyncGate<Void>()
        let dispatches = AtomicCounter()
        let tasks = distinctKeys.enumerated().map { (idx, key) in
            Task {
                try await coordinator.executeWithOutcome(key: key, options: ReadExecutionOptions(ttlMs: 10_000)) { _ in
                    dispatches.increment()
                    try await gate.wait()
                    return "res-\(idx)"
                }
            }
        }
        await waitUntil { dispatches.value == distinctKeys.count }
        await gate.resolve(())
        for (idx, t) in tasks.enumerated() {
            let out = try await t.value
            XCTAssertEqual(out.value, "res-\(idx)")
            XCTAssertEqual(out.hitKind, .dispatchedFresh)
        }

        // Two identical concurrent SendUserCascadeMessage writes MUST remain two separate messages!
        let sendKey = demoKey(
            method: "SendUserCascadeMessage",
            params: CanonicalRequestParams.fromKeyValues(["cascadeId": "cas-demo-1", "text": "continue"])
        )
        let sendDispatches = AtomicCounter()
        let sendGate = AsyncGate<Void>()
        let s1 = Task {
            try await coordinator.executeWithOutcome(key: sendKey, options: ReadExecutionOptions(ttlMs: 60_000)) { _ in
                let id = sendDispatches.increment()
                try await sendGate.wait()
                return "msg-\(id)"
            }
        }
        let s2 = Task {
            try await coordinator.executeWithOutcome(key: sendKey, options: ReadExecutionOptions(ttlMs: 60_000)) { _ in
                let id = sendDispatches.increment()
                try await sendGate.wait()
                return "msg-\(id)"
            }
        }
        await waitUntil { sendDispatches.value == 2 }
        await sendGate.resolve(())
        let out1 = try await s1.value
        let out2 = try await s2.value
        XCTAssertEqual(out1.hitKind, .bypassedUnlistedOrDisabled)
        XCTAssertEqual(out2.hitKind, .bypassedUnlistedOrDisabled)
        XCTAssertNotEqual(out1.value, out2.value)

        // Rollback flag disables coalescing cleanly
        ConnectionPowerPolicy.enableReadRequestCoalescing = false
        defer { ConnectionPowerPolicy.enableReadRequestCoalescing = true }
        let rollbackKey = demoKey(method: "GetWorkspaceInfos")
        let rbCalls = AtomicCounter()
        let rb1 = try await coordinator.executeWithOutcome(key: rollbackKey, options: ReadExecutionOptions(ttlMs: 20_000)) { _ in
            "v\(rbCalls.increment())"
        }
        let rb2 = try await coordinator.executeWithOutcome(key: rollbackKey, options: ReadExecutionOptions(ttlMs: 20_000)) { _ in
            "v\(rbCalls.increment())"
        }
        XCTAssertEqual(rbCalls.value, 2)
        XCTAssertEqual(rb1.hitKind, .bypassedUnlistedOrDisabled)
        XCTAssertEqual(rb2.hitKind, .bypassedUnlistedOrDisabled)
        await coordinator.close()
    }

    func testImmediateCancelOnHeavyResponseCongestionAccountSwitchAndSuspend() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )

        // 1. Heavy response cancels immediately (0ms grace) on last-consumer departure
        let heavyKey = demoKey(method: "GetCascadeTrajectorySteps", resourceId: "cas-heavy")
        let heavyCancelled = AtomicCounter()
        let heavyGate = AsyncGate<String>()
        let heavyTask = Task {
            try await coordinator.execute(
                key: heavyKey,
                options: ReadExecutionOptions(
                    graceMs: LastConsumerGracePolicy.long1000ms.graceMs,
                    estimatedResponseBytes: 1_048_576,
                    isHeavyResponse: true
                )
            ) { _ in
                do {
                    return try await heavyGate.wait()
                } catch is CancellationError {
                    heavyCancelled.increment()
                    throw CancellationError()
                }
            }
        }
        await waitUntil { await coordinator.activeInFlightCount() == 1 }
        heavyTask.cancel()
        _ = try? await heavyTask.value
        await waitUntil { heavyCancelled.value == 1 }
        let inFlightAfterHeavy = await coordinator.activeInFlightCount()
        XCTAssertEqual(inFlightAfterHeavy, 0, "Heavy response must cancel immediately with 0ms grace")

        // 2. Severe congestion bypasses grace and cancels immediately
        await coordinator.setSevereCongestion(true)
        let congestedKey = demoKey(method: "GetWorkspaceInfos")
        let congestedCancelled = AtomicCounter()
        let congestedGate = AsyncGate<String>()
        let congestedTask = Task {
            try await coordinator.execute(
                key: congestedKey,
                options: ReadExecutionOptions(graceMs: LastConsumerGracePolicy.medium500ms.graceMs)
            ) { _ in
                do {
                    return try await congestedGate.wait()
                } catch is CancellationError {
                    congestedCancelled.increment()
                    throw CancellationError()
                }
            }
        }
        await waitUntil { await coordinator.activeInFlightCount() == 1 }
        congestedTask.cancel()
        _ = try? await congestedTask.value
        await waitUntil { congestedCancelled.value == 1 }
        await coordinator.setSevereCongestion(false)

        // 3. ACCOUNT_SWITCH cancels in-flight immediately even with active waiter
        let accountKey = demoKey(method: "GetUserStatus")
        let accountCancelled = AtomicCounter()
        let accountGate = AsyncGate<String>()
        let accountTask = Task {
            try await coordinator.execute(
                key: accountKey,
                options: ReadExecutionOptions(graceMs: LastConsumerGracePolicy.long1000ms.graceMs)
            ) { _ in
                do {
                    return try await accountGate.wait()
                } catch is CancellationError {
                    accountCancelled.increment()
                    throw CancellationError()
                }
            }
        }
        await waitUntil { await coordinator.activeInFlightCount() == 1 }
        await coordinator.invalidateAll(reason: .accountSwitch)
        _ = try? await accountTask.value
        await waitUntil { accountCancelled.value == 1 }
        let inFlightAfterSwitch = await coordinator.activeInFlightCount()
        XCTAssertEqual(inFlightAfterSwitch, 0)
        await coordinator.close()
    }

    func testStrongProbeForceRefreshAndTtlZeroInFlightCoalescing() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let key = demoKey(method: "GetWorkspaceInfos")
        let dispatches = AtomicCounter()

        // Seed micro-cache
        let first = try await coordinator.executeWithOutcome(
            key: key,
            options: ReadExecutionOptions(ttlMs: 10_000, strength: .standard)
        ) { _ in
            dispatches.increment()
            return "cached-biz"
        }
        XCTAssertEqual(first.value, "cached-biz")

        // STRONG_PROBE never reads business micro-cache
        let probe = try await coordinator.executeWithOutcome(
            key: key,
            options: ReadExecutionOptions(ttlMs: 10_000, strength: .strongProbe)
        ) { _ in
            dispatches.increment()
            return "live-probe"
        }
        XCTAssertEqual(probe.value, "live-probe")
        XCTAssertEqual(probe.hitKind, .dispatchedFresh)
        XCTAssertEqual(dispatches.value, 2)

        // STRONG_PROBE never downgrades to weaker in-flight task
        let weakGate = AsyncGate<String>()
        let weakKey = demoKey(method: "GetAllCascadeTrajectories")
        let weakTask = Task {
            try await coordinator.executeWithOutcome(
                key: weakKey,
                options: ReadExecutionOptions(ttlMs: 1_000, strength: .weakBackground)
            ) { _ in
                dispatches.increment()
                return try await weakGate.wait()
            }
        }
        await waitUntil { dispatches.value == 3 }
        let strongOut = try await coordinator.executeWithOutcome(
            key: weakKey,
            options: ReadExecutionOptions(ttlMs: 0, strength: .strongProbe)
        ) { _ in
            dispatches.increment()
            return "strong-direct"
        }
        XCTAssertEqual(strongOut.value, "strong-direct")
        XCTAssertEqual(dispatches.value, 4)
        await weakGate.resolve("weak-done")
        let weakOut = try await weakTask.value
        XCTAssertEqual(weakOut.value, "weak-done")

        // FORCE_REFRESH skips stale cache
        let forced = try await coordinator.executeWithOutcome(
            key: key,
            options: ReadExecutionOptions(ttlMs: 10_000, strength: .forceRefresh)
        ) { _ in
            dispatches.increment()
            return "forced-fresh"
        }
        XCTAssertEqual(forced.value, "forced-fresh")
        XCTAssertEqual(forced.hitKind, .dispatchedFresh)

        // TTL=0 still coalesces concurrent in-flight reads, never caches after completion
        let ttl0Key = demoKey(method: "GetPermissionSettings")
        let ttl0Gate = AsyncGate<String>()
        let ttl0Calls = AtomicCounter()
        let c1 = Task {
            try await coordinator.executeWithOutcome(key: ttl0Key, options: ReadExecutionOptions(ttlMs: 0)) { _ in
                ttl0Calls.increment()
                return try await ttl0Gate.wait()
            }
        }
        await waitUntil { ttl0Calls.value == 1 }
        let c2 = Task {
            try await coordinator.executeWithOutcome(key: ttl0Key, options: ReadExecutionOptions(ttlMs: 0)) { _ in
                ttl0Calls.increment()
                return "unexpected"
            }
        }
        await waitUntil { await coordinator.statsSnapshot().inFlightCoalescedHits >= 1 }
        await ttl0Gate.resolve("live-1")
        let res1 = try await c1.value
        let res2 = try await c2.value
        XCTAssertEqual(ttl0Calls.value, 1)
        XCTAssertEqual(res1.value, "live-1")
        XCTAssertEqual(res2.value, "live-1")
        XCTAssertEqual(res2.hitKind, .inFlightCoalesced)

        let after = try await coordinator.executeWithOutcome(key: ttl0Key, options: ReadExecutionOptions(ttlMs: 0)) { _ in
            "live-\(ttl0Calls.increment())"
        }
        XCTAssertEqual(after.value, "live-2")
        XCTAssertEqual(after.hitKind, .dispatchedFresh)
        await coordinator.close()
    }

    func testOverlappingInFlightStepRangesJoinStrongestOnlyWithoutRedundantWeakerJoin() async throws {
        let clock = VirtualMonotonicClock()
        let coordinator = ReadRequestCoordinator(
            monotonicClockMs: { clock.nowMs() },
            sleepMs: { ms in try await clock.sleep(ms: ms) }
        )
        let scope = StepRangeScopeKey(
            accountContextHash: ReadRequestKey.hashAccountContext(accountId: "demo-acct-1"),
            channel: "relay",
            targetHostId: "demo-mac-1",
            resourceId: "cas-demo-overlap",
            method: "GetCascadeTrajectorySteps",
            responseFormat: "application/proto",
            connectionGeneration: 1
        )
        let weakGate = AsyncGate<Void>()
        let standardGate = AsyncGate<Void>()
        let dispatches = AtomicCounter()
        let interval = StepInterval(startInclusive: 3601, endExclusive: 3651)

        let weakTask = Task {
            try await coordinator.executeStepRange(
                scopeKey: scope,
                requestedInterval: interval,
                options: ReadExecutionOptions(ttlMs: 0, strength: .weakBackground),
                stepIndexOf: { (s: FakeStep) in s.stepIndex }
            ) { delta, _ in
                dispatches.increment()
                try await weakGate.wait()
                return (delta.startInclusive..<delta.endExclusive).map { FakeStep(stepIndex: $0, body: "weak") }
            }
        }
        await waitUntil { dispatches.value == 1 }

        let standardTask = Task {
            try await coordinator.executeStepRange(
                scopeKey: scope,
                requestedInterval: interval,
                options: ReadExecutionOptions(ttlMs: 0, strength: .standard),
                stepIndexOf: { (s: FakeStep) in s.stepIndex }
            ) { delta, _ in
                dispatches.increment()
                try await standardGate.wait()
                return (delta.startInclusive..<delta.endExclusive).map { FakeStep(stepIndex: $0, body: "standard") }
            }
        }
        await waitUntil { dispatches.value == 2 }

        // New WEAK_BACKGROUND follower must join ONLY the strongest (STANDARD) task so it completes
        // immediately when standardGate resolves while weakGate is still pending!
        let followerTask = Task {
            try await coordinator.executeStepRange(
                scopeKey: scope,
                requestedInterval: interval,
                options: ReadExecutionOptions(ttlMs: 0, strength: .weakBackground),
                stepIndexOf: { (s: FakeStep) in s.stepIndex }
            ) { delta, _ in
                dispatches.increment()
                return (delta.startInclusive..<delta.endExclusive).map { FakeStep(stepIndex: $0, body: "unexpected") }
            }
        }
        await waitUntil { await coordinator.statsSnapshot().inFlightCoalescedHits == 1 }
        XCTAssertEqual(dispatches.value, 2)

        await standardGate.resolve(())
        let followerOut = try await followerTask.value
        XCTAssertEqual(followerOut.steps.count, 50)
        XCTAssertTrue(followerOut.steps.allSatisfy { $0.body == "standard" })
        let statsAfterJoin = await coordinator.statsSnapshot()
        XCTAssertEqual(statsAfterJoin.inFlightCoalescedHits, 1, "Must join only the single strongest in-flight task")

        _ = try await standardTask.value
        await weakGate.resolve(())
        _ = try await weakTask.value
        await coordinator.close()
    }
}
