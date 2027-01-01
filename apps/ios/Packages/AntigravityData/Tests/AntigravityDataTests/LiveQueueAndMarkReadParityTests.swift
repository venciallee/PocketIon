import Foundation
import Testing
@testable import AntigravityData

private final class InMemoryPrefsForMarkReadTests: KeyValuePreferencesStore, @unchecked Sendable {
    private let lock = NSLock()
    private var storage: [String: String] = [:]

    func string(forKey key: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        return storage[key]
    }

    func set(_ value: String?, forKey key: String) {
        lock.lock()
        defer { lock.unlock() }
        if let value {
            storage[key] = value
        } else {
            storage.removeValue(forKey: key)
        }
    }
}

private final class MockKmpMarkReadEngine: AntigravityKmpEnginePort, @unchecked Sendable {
    var engineName: String { "MockKmpMarkReadEngine" }
    var supportsNativePinSync: Bool { true }

    let lock = NSLock()
    var markReadCalls: [String] = []
    var syncViewedCalls: [String] = []
    var unreadCalls: [(cascadeId: String, isUnread: Bool)] = []
    var batchUnreadCalls: [(cascadeIds: [String], isUnread: Bool)] = []
    var foregroundViewedIds: [String?] = []
    var nextError: Error? = nil
    var nextOutcome: KmpMarkReadOutcome = .confirmed

    func markRead(cascadeId: String, instanceUuidOverride: String?) async throws -> KmpMarkReadOutcome {
        let (err, ret): (Error?, KmpMarkReadOutcome) = lock.withLock {
            markReadCalls.append(cascadeId)
            return (nextError, nextOutcome)
        }
        if let err { throw err }
        return ret
    }

    func syncConversationViewed(cascadeId: String, instanceUuidOverride: String?) async throws -> KmpMarkReadOutcome {
        let (err, ret): (Error?, KmpMarkReadOutcome) = lock.withLock {
            syncViewedCalls.append(cascadeId)
            return (nextError, nextOutcome)
        }
        if let err { throw err }
        return ret
    }

    func setConversationUnread(cascadeId: String, isUnread: Bool, instanceUuidOverride: String?) async throws {
        let err: Error? = lock.withLock {
            unreadCalls.append((cascadeId: cascadeId, isUnread: isUnread))
            return nextError
        }
        if let err { throw err }
    }

    func setConversationsUnreadBatch(cascadeIds: [String], isUnread: Bool, instanceUuidOverride: String?) async throws {
        let err: Error? = lock.withLock {
            batchUnreadCalls.append((cascadeIds: cascadeIds, isUnread: isUnread))
            return nextError
        }
        if let err { throw err }
    }

    func setForegroundViewedCascadeId(_ cascadeId: String?) {
        lock.withLock {
            foregroundViewedIds.append(cascadeId)
        }
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 0, availableRelayInstances: [], activeRelayInstance: nil, isSelectedHostOnline: false, isCloudReachable: false)
    }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], cloudProjects: [], cloudWarmingUp: false, availableRelayInstances: [], succeededInstanceUuids: [], cloudSucceeded: false, latencyMs: 0)
    }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "new-id" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private final class DirectLanReadStubBox: @unchecked Sendable {
    private let lock = NSLock()
    private var annotationBodies: [String] = []
    private var nextAnnotationStatus: Int = 200

    func setNextStatus(_ status: Int) {
        lock.withLock { nextAnnotationStatus = status }
    }

    func recordAnnotation(body: String) -> Int {
        lock.withLock {
            annotationBodies.append(body)
            return nextAnnotationStatus
        }
    }

    func snapshotBodies() -> [String] {
        lock.withLock { annotationBodies }
    }
}

private final class DirectLanReadStubProtocol: URLProtocol {
    nonisolated(unsafe) static var handler: (@Sendable (URLRequest) -> (Int, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let (code, data) = Self.handler?(request) ?? (200, Data("{}".utf8))
        let resp = HTTPURLResponse(
            url: request.url!,
            statusCode: code,
            httpVersion: "HTTP/1.1",
            headerFields: ["Content-Type": "application/json"]
        )!
        client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}

    static func bodyString(of request: URLRequest) -> String {
        if let body = request.httpBody {
            return String(data: body, encoding: .utf8) ?? ""
        }
        guard let stream = request.httpBodyStream else { return "" }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let count = stream.read(&buffer, maxLength: buffer.count)
            if count <= 0 { break }
            data.append(buffer, count: count)
        }
        return String(data: data, encoding: .utf8) ?? ""
    }
}

@Suite("LiveQueue, Late-Tap Guard & MarkRead Parity")
struct LiveQueueAndMarkReadParityTests {
    private let baseNow = Date(timeIntervalSince1970: 1_750_000_000)

    private func makeSummary(
        id: String,
        status: CortexStepStatus = .done,
        isUnread: Bool = false,
        isArchived: Bool = false,
        updatedAtOffset: TimeInterval = -60,
        isBackgroundWorking: Bool = false,
        hasRunningSubagents: Bool = false,
        waitingStepIndex: Int? = nil,
        stepCount: Int = 5,
        hostName: String = "studio-box"
    ) -> CascadeSummary {
        CascadeSummary(
            cascadeId: id,
            title: "Task \(id)",
            projectSlug: "sample-repo",
            workspaceUri: "file:///workspace/sample-repo",
            branchName: "main",
            status: status,
            stepCount: stepCount,
            currentStepIndex: waitingStepIndex ?? 4,
            totalSteps: stepCount,
            updatedAt: baseNow.addingTimeInterval(updatedAtOffset),
            isArchived: isArchived,
            isUnread: isUnread,
            originInstanceUuid: "host-1",
            originHostName: hostName,
            pendingWaitingSteps: waitingStepIndex.map { idx in
                [CascadeStep(cascadeId: id, stepIndex: idx, type: .runCommand, status: .waiting)]
            } ?? [],
            notFullyIdle: isBackgroundWorking,
            hasRunningSubagents: hasRunningSubagents,
            hasAuthoritativeAnnotations: true
        )
    }

    @Test("Orders groups needsYou -> running -> failed -> unread, newest first, excludes archived")
    func ordersGroupsAndExcludesArchived() {
        let summaries = [
            makeSummary(id: "unread-old", status: .done, isUnread: true, updatedAtOffset: -20),
            makeSummary(id: "unread-new", status: .done, isUnread: true, updatedAtOffset: -5),
            makeSummary(id: "failed-old", status: .error, isUnread: true, updatedAtOffset: -30),
            makeSummary(id: "failed-new", status: .error, isUnread: true, updatedAtOffset: -10),
            makeSummary(id: "running-old", status: .inProgress, updatedAtOffset: -40),
            makeSummary(id: "running-bg", status: .done, updatedAtOffset: -8, isBackgroundWorking: true),
            makeSummary(id: "needs-old", status: .waiting, updatedAtOffset: -15, waitingStepIndex: 3),
            makeSummary(id: "needs-new", status: .blocked, updatedAtOffset: -2, waitingStepIndex: 4),
            makeSummary(id: "archived-wait", status: .waiting, isArchived: true, updatedAtOffset: -1),
            makeSummary(id: "read-done", status: .done, isUnread: false, updatedAtOffset: -1),
        ]

        let state = LiveQueue.update(
            previous: LiveQueueState(),
            summaries: summaries,
            isHostOnline: { _ in true },
            now: baseNow
        )

        #expect(state.items.map(\.cascadeId) == [
            "needs-new",
            "needs-old",
            "running-bg",
            "running-old",
            "failed-new",
            "failed-old",
            "unread-new",
            "unread-old",
        ])
        #expect(state.items[0].group == .needsYou)
        #expect(state.items[2].group == .running)
        #expect(state.items[4].group == .failed)
        #expect(state.items[6].group == .unread)
        #expect(state.front?.cascadeId == "needs-new")
        #expect(state.focus?.cascadeId == "needs-new")
    }

    @Test("Caps 10 conversations at 9")
    func capsTenAtNine() {
        let summaries = (1...10).map { i in
            makeSummary(id: "conv-\(i)", status: .done, isUnread: true, updatedAtOffset: -Double(11 - i))
        }
        let state = LiveQueue.update(previous: LiveQueueState(), summaries: summaries, isHostOnline: { _ in true }, now: baseNow)
        #expect(state.count == 9)
        #expect(state.items.first?.cascadeId == "conv-10")
        #expect(state.items.last?.cascadeId == "conv-2")
        #expect(!state.items.contains { $0.cascadeId == "conv-1" })
    }

    @Test("next() wraps around and leaves every isUnread untouched")
    func nextWrapsAndLeavesIsUnreadUntouched() {
        let summaries = [
            makeSummary(id: "c1", status: .inProgress, isUnread: false, updatedAtOffset: -1),
            makeSummary(id: "c2", status: .error, isUnread: true, updatedAtOffset: -2),
            makeSummary(id: "c3", status: .done, isUnread: true, updatedAtOffset: -3),
        ]
        var state = LiveQueue.update(previous: LiveQueueState(), summaries: summaries, isHostOnline: { _ in true }, now: baseNow)
        #expect(state.focus?.cascadeId == "c1")

        state = LiveQueue.next(state: state, now: baseNow.addingTimeInterval(1))
        #expect(state.focus?.cascadeId == "c2")
        #expect(state.lastTapAt == baseNow.addingTimeInterval(1))
        #expect(state.shownAt == baseNow.addingTimeInterval(1))

        state = LiveQueue.next(state: state, now: baseNow.addingTimeInterval(2))
        #expect(state.focus?.cascadeId == "c3")

        state = LiveQueue.next(state: state, now: baseNow.addingTimeInterval(3))
        #expect(state.focus?.cascadeId == "c1")

        #expect(state.items.map(\.isUnread) == [false, true, true])
    }

    @Test("Removal of first, middle, last, and only item takes over properly")
    func removalTakeover() {
        let s1 = makeSummary(id: "a", status: .done, isUnread: true, updatedAtOffset: -1)
        let s2 = makeSummary(id: "b", status: .done, isUnread: true, updatedAtOffset: -2)
        let s3 = makeSummary(id: "c", status: .done, isUnread: true, updatedAtOffset: -3)

        let initial = LiveQueue.update(previous: LiveQueueState(), summaries: [s1, s2, s3], isHostOnline: { _ in true }, now: baseNow)
        #expect(initial.focus?.cascadeId == "a")

        // Remove first -> second takes over
        let afterFirst = LiveQueue.update(previous: initial, summaries: [s2, s3], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(1))
        #expect(afterFirst.focus?.cascadeId == "b")

        // Remove middle -> third takes over
        let onMiddle = LiveQueue.next(state: initial, now: baseNow.addingTimeInterval(0.5))
        #expect(onMiddle.focus?.cascadeId == "b")
        let afterMiddle = LiveQueue.update(previous: onMiddle, summaries: [s1, s3], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(1))
        #expect(afterMiddle.focus?.cascadeId == "c")

        // Remove last -> first takes over
        let onLast = LiveQueue.next(state: onMiddle, now: baseNow.addingTimeInterval(0.8))
        #expect(onLast.focus?.cascadeId == "c")
        let afterLast = LiveQueue.update(previous: onLast, summaries: [s1, s2], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(1.2))
        #expect(afterLast.focus?.cascadeId == "a")

        // Remove only -> empty and nil focus
        let single = LiveQueue.update(previous: LiveQueueState(), summaries: [s1], isHostOnline: { _ in true }, now: baseNow)
        let afterOnly = LiveQueue.update(previous: single, summaries: [], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(1))
        #expect(afterOnly.isEmpty)
        #expect(afterOnly.focus == nil)
        #expect(afterOnly.focusCascadeId == nil)
    }

    @Test("New ask takes focus once while on unread card; non-ask joins without moving focus")
    func newAskTakesFocusOnce() {
        let run1 = makeSummary(id: "r1", status: .inProgress, updatedAtOffset: -2)
        let unread1 = makeSummary(id: "u1", status: .done, isUnread: true, updatedAtOffset: -5)

        var state = LiveQueue.update(previous: LiveQueueState(), summaries: [run1, unread1], isHostOnline: { _ in true }, now: baseNow)
        state = LiveQueue.next(state: state, now: baseNow.addingTimeInterval(1))
        #expect(state.focus?.cascadeId == "u1")

        // New running item joins without moving focus away from u1
        let run2 = makeSummary(id: "r2", status: .inProgress, updatedAtOffset: -1)
        state = LiveQueue.update(previous: state, summaries: [run1, run2, unread1], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(2))
        #expect(state.focus?.cascadeId == "u1")
        #expect(state.front?.cascadeId == "r2")

        // New ask takes focus once
        let ask1 = makeSummary(id: "ask1", status: .waiting, updatedAtOffset: 0, waitingStepIndex: 7)
        state = LiveQueue.update(previous: state, summaries: [ask1, run1, run2, unread1], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(3))
        #expect(state.focus?.cascadeId == "ask1")

        // User flips away; subsequent update with same ask does not steal focus again
        state = LiveQueue.next(state: state, now: baseNow.addingTimeInterval(4))
        #expect(state.focus?.cascadeId == "r2")
        state = LiveQueue.update(previous: state, summaries: [ask1, run1, run2, unread1], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(5))
        #expect(state.focus?.cascadeId == "r2")
    }

    @Test("Offline host includes failed and unread, excludes needsYou and running; 25h excluded vs <24h included")
    func offlineHostAnd24HourWindow() {
        let summaries = [
            makeSummary(id: "wait-off", status: .waiting, updatedAtOffset: -1),
            makeSummary(id: "run-off", status: .inProgress, updatedAtOffset: -2),
            makeSummary(id: "fail-23h", status: .error, isUnread: true, updatedAtOffset: -23 * 3600),
            makeSummary(id: "fail-25h", status: .error, isUnread: true, updatedAtOffset: -25 * 3600),
            makeSummary(id: "unread-23h", status: .done, isUnread: true, updatedAtOffset: -23 * 3600),
            makeSummary(id: "unread-25h", status: .done, isUnread: true, updatedAtOffset: -25 * 3600),
        ]

        let state = LiveQueue.update(previous: LiveQueueState(), summaries: summaries, isHostOnline: { _ in false }, now: baseNow)
        #expect(state.items.map(\.cascadeId) == ["fail-23h", "unread-23h"])
    }

    @Test("10-second tap timeout returns focus to front")
    func tenSecondTapTimeout() {
        let run1 = makeSummary(id: "r1", status: .inProgress, updatedAtOffset: -1)
        let unread1 = makeSummary(id: "u1", status: .done, isUnread: true, updatedAtOffset: -2)

        var state = LiveQueue.update(previous: LiveQueueState(), summaries: [run1, unread1], isHostOnline: { _ in true }, now: baseNow)
        state = LiveQueue.next(state: state, now: baseNow.addingTimeInterval(1))
        #expect(state.focus?.cascadeId == "u1")

        // At +9.9 s since tap: still on u1
        state = LiveQueue.update(previous: state, summaries: [run1, unread1], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(10.9))
        #expect(state.focus?.cascadeId == "u1")

        // At +10.0 s since tap: resets to front (r1)
        state = LiveQueue.update(previous: state, summaries: [run1, unread1], isHostOnline: { _ in true }, now: baseNow.addingTimeInterval(11.0))
        #expect(state.focus?.cascadeId == "r1")
        #expect(state.lastTapAt == nil)
    }

    @Test("Disk persistence round-trip and cold-start advanceNext in LiveQueueSnapshotStore")
    func diskPersistenceRoundTrip() {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("live-queue-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let initial = LiveQueue.update(
            previous: LiveQueueState(),
            summaries: [
                makeSummary(id: "ask1", status: .waiting, updatedAtOffset: -1, waitingStepIndex: 5),
                makeSummary(id: "u1", status: .done, isUnread: true, updatedAtOffset: -2),
            ],
            isHostOnline: { _ in true },
            now: baseNow
        )

        #expect(LiveQueueSnapshotStore.save(initial, storageDirectory: tempDir))
        let loaded = LiveQueueSnapshotStore.load(storageDirectory: tempDir)
        #expect(loaded == initial)

        let advanced = LiveQueueSnapshotStore.advanceNext(
            now: baseNow.addingTimeInterval(1.5),
            storageDirectory: tempDir
        )
        #expect(advanced?.focus?.cascadeId == "u1")
        #expect(LiveQueueSnapshotStore.load(storageDirectory: tempDir)?.focus?.cascadeId == "u1")

        LiveQueueSnapshotStore.clear(storageDirectory: tempDir)
        #expect(LiveQueueSnapshotStore.load(storageDirectory: tempDir) == nil)
    }

    @Test("Late-tap guard: 0.3s rejected, 0.8s accepted, next accepted at 0.1s, answered ask rejected")
    func lateTapGuardBehavior() {
        let shownAt = baseNow
        let waitingItem = LiveQueueItem(
            cascadeId: "ask1",
            title: "Approve command",
            group: .needsYou,
            status: .waiting,
            pendingApprovalStepIndex: 7
        )

        // 0.3s rejected for allow, deny, stop, markRead
        for kind in [LiveQueueActionKind.allow, .deny, .stop, .markRead] {
            let action = LiveQueueAction(kind: kind, cascadeId: "ask1", stepIndex: 7, shownAt: shownAt)
            let result = LiveActionGuard.evaluate(action: action, currentItem: waitingItem, now: shownAt.addingTimeInterval(0.3))
            #expect(result == .rejected(.lateTapTooSoon))
        }

        // 0.8s accepted
        let allowAction = LiveQueueAction(kind: .allow, cascadeId: "ask1", stepIndex: 7, shownAt: shownAt)
        #expect(LiveActionGuard.evaluate(action: allowAction, currentItem: waitingItem, now: shownAt.addingTimeInterval(0.8)) == .accepted)

        // next accepted at 0.1s
        let nextAction = LiveQueueAction(kind: .next, cascadeId: "ask1", shownAt: shownAt)
        #expect(LiveActionGuard.evaluate(action: nextAction, currentItem: waitingItem, now: shownAt.addingTimeInterval(0.1)) == .accepted)

        // allow/deny rejected when ask was answered elsewhere
        var answeredItem = waitingItem
        answeredItem.group = .running
        answeredItem.status = .inProgress
        #expect(LiveActionGuard.evaluate(action: allowAction, currentItem: answeredItem, now: shownAt.addingTimeInterval(1.0)) == .rejected(.askNoLongerWaiting))

        let denyAction = LiveQueueAction(kind: .deny, cascadeId: "ask1", stepIndex: 7, shownAt: shownAt)
        #expect(LiveActionGuard.evaluate(action: denyAction, currentItem: nil, now: shownAt.addingTimeInterval(1.0)) == .rejected(.askNoLongerWaiting))

        // step mismatch rejected
        let staleStepAction = LiveQueueAction(kind: .allow, cascadeId: "ask1", stepIndex: 6, shownAt: shownAt)
        #expect(LiveActionGuard.evaluate(action: staleStepAction, currentItem: waitingItem, now: shownAt.addingTimeInterval(1.0)) == .rejected(.stepMismatch))
    }

    @MainActor
    @Test("markRead is idempotent, offline-sticky across restarts, drops on newer reply, and reverts only on explicit host refusal")
    func markReadEndToEndParity() async {
        let prefs = InMemoryPrefsForMarkReadTests()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("mark-read-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let host = RemoteHostInstance(
            instanceId: "host-1",
            hostname: "studio-box",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https" + "://localhost:42100")!,
            isOnline: true,
            latencyMs: 12,
            certificateFingerprintSHA256: "SHA256:TEST"
        )
        let engine = MockKmpMarkReadEngine()
        let store1 = AntigravitySessionStore(
            activeHost: host,
            summaries: [makeSummary(id: "cid-1", status: .done, isUnread: true, updatedAtOffset: -10, stepCount: 5)],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: prefs,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store1.isLiveBackendConnected = false
        store1.isDeviceNetworkReachable = true

        var clearedNotifications: [String] = []
        store1.onMarkReadNotificationClear = { cid in clearedNotifications.append(cid) }

        // 1. Calling twice offline stays read (idempotent) and fires notification clear hook
        let firstMark = await store1.markRead("cid-1", now: baseNow)
        #expect(firstMark == true)
        #expect(store1.summaries.first?.isUnread == false)
        let secondMark = await store1.markRead("cid-1", now: baseNow.addingTimeInterval(0.5))
        #expect(secondMark == true)
        #expect(store1.summaries.first?.isUnread == false)
        #expect(clearedNotifications == ["cid-1", "cid-1"])
        #expect(store1.pendingMarkReadSnapshot().count == 1)

        // 2. Incoming stale summary with isUnread=true is still overridden to read
        let staleIncoming = makeSummary(id: "cid-1", status: .done, isUnread: true, updatedAtOffset: -10, stepCount: 5)
        let resolvedWhileOffline = store1.resolveMergedUnreadState(
            cascadeId: "cid-1",
            fallbackUnread: true,
            incoming: staleIncoming,
            now: baseNow.addingTimeInterval(60)
        )
        #expect(resolvedWhileOffline == false)

        // 3. Survives app restart (new store instance reading same preferencesStore)
        let store2 = AntigravitySessionStore(
            activeHost: host,
            summaries: [staleIncoming],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: prefs,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        #expect(store2.pendingMarkReadSnapshot().count == 1)
        #expect(store2.summaries.first?.isUnread == false)

        // 4. Timeout error on reconnect keeps conversation read and keeps pending record
        store2.isLiveBackendConnected = true
        engine.nextError = AntigravityRPCError.httpError(statusCode: 504, body: "gateway timeout")
        let flushedOnTimeout = await store2.flushPendingMarkReadRecords()
        #expect(flushedOnTimeout == 0)
        #expect(store2.summaries.first?.isUnread == false)
        #expect(store2.pendingMarkReadSnapshot().count == 1)

        // 4b. KMP returning .queuedPending (offline/transient inside KMP) retains Swift's pending record
        engine.nextError = nil
        engine.nextOutcome = .queuedPending
        let queuedFlush = await store2.flushPendingMarkReadRecords()
        #expect(queuedFlush == 0)
        #expect(store2.summaries.first?.isUnread == false)
        #expect(store2.pendingMarkReadSnapshot().count == 1)
        let queuedDirect = await store2.markRead("cid-1", now: baseNow.addingTimeInterval(2))
        #expect(queuedDirect == true)
        #expect(store2.summaries.first?.isUnread == false)
        #expect(store2.pendingMarkReadSnapshot().count == 1)

        // 5. Reconnect succeeds (.confirmed) -> flushes and drops pending record
        engine.nextOutcome = .confirmed
        let flushedOnSuccess = await store2.flushPendingMarkReadRecords()
        #expect(flushedOnSuccess == 1)
        #expect(store2.pendingMarkReadSnapshot().isEmpty)

        // 6. Newer reply drops pending record and restores unread
        store2.isLiveBackendConnected = false
        store2.summaries[0].isUnread = true
        let offlineAgain = await store2.markRead("cid-1", now: baseNow)
        #expect(offlineAgain == true)
        #expect(store2.pendingMarkReadSnapshot().count == 1)
        let newerReply = makeSummary(id: "cid-1", status: .done, isUnread: true, updatedAtOffset: 15, stepCount: 6)
        let resolvedAfterReply = store2.resolveMergedUnreadState(
            cascadeId: "cid-1",
            fallbackUnread: true,
            incoming: newerReply,
            now: baseNow.addingTimeInterval(20)
        )
        #expect(resolvedAfterReply == true)
        #expect(store2.pendingMarkReadSnapshot().isEmpty)

        // 7. Explicit host refusal (403) reverts to unread, drops pending record, and emits no error banner/toast
        store2.isLiveBackendConnected = true
        engine.nextError = AntigravityRPCError.unauthorized("permission denied")
        let refusedResult = await store2.markRead("cid-1", now: baseNow, emitErrors: false)
        #expect(refusedResult == false)
        #expect(store2.summaries.first?.isUnread == true)
        #expect(store2.pendingMarkReadSnapshot().isEmpty)
        #expect(store2.compatibilityNoticeText == nil)
        #expect(store2.currentActionFeedback == nil)

        // Classification sanity checks
        #expect(AntigravitySessionStore.isExplicitHostRefusalForMarkRead(AntigravityRPCError.unauthorized("403")) == true)
        #expect(AntigravitySessionStore.isExplicitHostRefusalForMarkRead(AntigravityRPCError.httpError(statusCode: 400, body: "bad")) == true)
        #expect(AntigravitySessionStore.isExplicitHostRefusalForMarkRead(AntigravityRPCError.httpError(statusCode: 408, body: "timeout")) == false)
        #expect(AntigravitySessionStore.isExplicitHostRefusalForMarkRead(AntigravityRPCError.httpError(statusCode: 503, body: "offline")) == false)
    }

    @MainActor
    @Test("PendingMarkReadRecord supersession detects newer reply when phone clock is ahead of server clock")
    func markReadClockSkewSupersession() async {
        // Server baseline updatedAt = baseNow - 600s, phone clock is 5 minutes ahead (markedAt = baseNow),
        // newer server reply arrives at baseNow - 500s (still < markedAt, but > baselineUpdatedAt).
        let serverBaseline = baseNow.addingTimeInterval(-600)
        let phoneMarkedAt = baseNow
        let baselineSummary = makeSummary(id: "cid-skew", status: .done, isUnread: true, updatedAtOffset: -600, stepCount: 5)
        let newerServerSummary = makeSummary(id: "cid-skew", status: .done, isUnread: true, updatedAtOffset: -500, stepCount: 5)
        let postMarkSummary = makeSummary(id: "cid-skew-zero", status: .done, isUnread: true, updatedAtOffset: 1, stepCount: 5)

        let record = PendingMarkReadRecord(
            cascadeId: "cid-skew",
            markedAt: phoneMarkedAt,
            baselineUpdatedAt: serverBaseline,
            baselineStepCount: 5
        )
        #expect(record.isSuperseded(by: newerServerSummary) == true)
        #expect(record.isSuperseded(by: baselineSummary) == false)

        // When baselineUpdatedAt is absent (epoch 0), fall back to markedAt
        let fallbackRecord = PendingMarkReadRecord(
            cascadeId: "cid-skew-zero",
            markedAt: phoneMarkedAt,
            baselineUpdatedAt: Date(timeIntervalSince1970: 0),
            baselineStepCount: 5
        )
        #expect(fallbackRecord.isSuperseded(by: newerServerSummary) == false)
        #expect(fallbackRecord.isSuperseded(by: postMarkSummary) == true)

        // End-to-end store check
        let prefs = InMemoryPrefsForMarkReadTests()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("mark-read-skew-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let host = RemoteHostInstance(
            instanceId: "host-1",
            hostname: "studio-box",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https" + "://localhost:42100")!,
            isOnline: true,
            latencyMs: 12,
            certificateFingerprintSHA256: "SHA256:TEST"
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [baselineSummary],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: prefs,
            kmpEngine: MockKmpMarkReadEngine(),
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = false
        let marked = await store.markRead("cid-skew", now: phoneMarkedAt)
        #expect(marked == true)
        #expect(store.pendingMarkReadSnapshot().count == 1)

        let mergedUnread = store.resolveMergedUnreadState(
            cascadeId: "cid-skew",
            fallbackUnread: true,
            incoming: newerServerSummary,
            now: phoneMarkedAt.addingTimeInterval(10)
        )
        #expect(mergedUnread == true)
        #expect(store.pendingMarkReadSnapshot().isEmpty)
    }

    @MainActor
    @Test("Cold-start host shard hydration preserves offline markRead")
    func coldStartShardHydrationPreservesOfflineMarkRead() async {
        let prefs = InMemoryPrefsForMarkReadTests()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("mark-read-shard-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let host = RemoteHostInstance(
            instanceId: "host-1",
            hostname: "studio-box",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https" + "://localhost:42100")!,
            isOnline: true,
            latencyMs: 12,
            certificateFingerprintSHA256: "SHA256:TEST"
        )
        let unreadSummary = makeSummary(id: "cid-shard", status: .done, isUnread: true, updatedAtOffset: -30, stepCount: 5)
        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let hostKey = AntigravitySessionStore.projectionHostKey(
            isCloud: false,
            instanceId: "host-1",
            hostname: "studio-box",
            fallbackHostId: "host-1",
            fallbackHostName: "studio-box"
        )

        // Seed shard on disk with unread=true
        await projectionStore.saveHostProjection(
            HostProjectionSnapshot(
                hostKey: hostKey,
                instanceId: "host-1",
                hostname: "studio-box",
                isCloud: false,
                summaries: [unreadSummary],
                projects: [],
                updatedAt: baseNow.addingTimeInterval(-30)
            )
        )

        // Session 1 marks read while offline (persists pending record + updated shard)
        let store1 = AntigravitySessionStore(
            activeHost: host,
            summaries: [unreadSummary],
            projectionStore: projectionStore,
            preferencesStore: prefs,
            kmpEngine: MockKmpMarkReadEngine(),
            createInitialRPCClient: false
        )
        store1.isLiveBackendConnected = false
        let marked = await store1.markRead("cid-shard", now: baseNow)
        #expect(marked == true)
        #expect(store1.summaries.first?.isUnread == false)

        // Verify the host shard on disk was updated to isUnread == false
        let persistedShard = await projectionStore.loadHostProjection(hostKey: hostKey)
        #expect(persistedShard?.summaries.first(where: { $0.cascadeId == "cid-shard" })?.isUnread == false)

        // Even if the shard on disk still held an older unread=true copy, cold-start hydration
        // must apply pendingMarkReadRecords via resolveMergedUnreadState.
        await projectionStore.saveHostProjection(
            HostProjectionSnapshot(
                hostKey: hostKey,
                instanceId: "host-1",
                hostname: "studio-box",
                isCloud: false,
                summaries: [unreadSummary],
                projects: [],
                updatedAt: baseNow.addingTimeInterval(-20)
            )
        )

        let coldStore = AntigravitySessionStore(
            activeHost: host,
            summaries: [],
            projectionStore: projectionStore,
            preferencesStore: prefs,
            kmpEngine: MockKmpMarkReadEngine(),
            createInitialRPCClient: false
        )
        await coldStore.hydratePersistedHostProjectionsIfNeeded()
        #expect(coldStore.summaries.first(where: { $0.cascadeId == "cid-shard" })?.isUnread == false)
        #expect(coldStore.pendingMarkReadSnapshot().count == 1)
    }

    @MainActor
    @Test("selectCascade on Direct LAN syncs viewed read state, clears notification, persists, and survives 404")
    func selectCascadeOnDirectLanSyncsReadStateAndClearsNotification() async throws {
        let box = DirectLanReadStubBox()
        DirectLanReadStubProtocol.handler = { @Sendable req in
            let path = req.url?.path ?? ""
            if path.hasSuffix("/UpdateConversationAnnotations") {
                let bodyText = DirectLanReadStubProtocol.bodyString(of: req)
                let status = box.recordAnnotation(body: bodyText)
                if status == 404 {
                    return (404, Data("{\"code\":\"unimplemented\",\"message\":\"unknown method\"}".utf8))
                }
                return (status, Data("{}".utf8))
            }
            return (200, Data("{\"steps\":[]}".utf8))
        }
        defer { DirectLanReadStubProtocol.handler = nil }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DirectLanReadStubProtocol.self]
        let session = URLSession(configuration: config)

        let host = RemoteHostInstance(
            instanceId: "lan-host-1",
            hostname: "studio-lan",
            version: "2.4.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18799")!,
            isOnline: true,
            latencyMs: 5
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("direct-lan-open-read-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)

        var unreadLan = makeSummary(id: "cid-lan-open", status: .done, isUnread: true, updatedAtOffset: -20)
        unreadLan.originInstanceUuid = host.instanceId
        unreadLan.originHostName = host.hostname

        var legacyLan = makeSummary(id: "cid-legacy-open", status: .done, isUnread: true, updatedAtOffset: -15)
        legacyLan.originInstanceUuid = host.instanceId
        legacyLan.originHostName = host.hostname

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [unreadLan, legacyLan],
            projectionStore: projectionStore,
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            createInitialRPCClient: false
        )
        store.rpcClient = client
        store.hosts = [host]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true

        var clearedNotifications: [String] = []
        store.onMarkReadNotificationClear = { cid in clearedNotifications.append(cid) }

        // 1. Opening an unread Direct LAN conversation clears unread locally, clears notification, persists, and calls UpdateConversationAnnotations
        store.selectCascade("cid-lan-open")
        #expect(store.summaries.first(where: { $0.cascadeId == "cid-lan-open" })?.isUnread == false)
        #expect(clearedNotifications == ["cid-lan-open"])

        for _ in 0..<40 {
            if !box.snapshotBodies().isEmpty { break }
            try? await Task.sleep(for: .milliseconds(25))
        }
        let sentBodies = box.snapshotBodies()
        #expect(sentBodies.count == 1)
        #expect(sentBodies[0].contains("cid-lan-open"))
        #expect(sentBodies[0].contains("lastUserViewTime"))

        var persistedUnread: Bool? = true
        for _ in 0..<40 {
            let loaded = await projectionStore.loadProjectedSummaries()
            if let match = loaded.first(where: { $0.cascadeId == "cid-lan-open" }) {
                persistedUnread = match.isUnread
                if persistedUnread == false { break }
            }
            try? await Task.sleep(for: .milliseconds(25))
        }
        #expect(persistedUnread == false)

        // 2. Legacy Direct LAN host returning 404 on UpdateConversationAnnotations must NOT revert local read state
        box.setNextStatus(404)
        store.selectCascade("cid-legacy-open")
        #expect(store.summaries.first(where: { $0.cascadeId == "cid-legacy-open" })?.isUnread == false)
        for _ in 0..<40 {
            if box.snapshotBodies().count >= 2 { break }
            try? await Task.sleep(for: .milliseconds(25))
        }
        #expect(box.snapshotBodies().count >= 2)
        #expect(store.summaries.first(where: { $0.cascadeId == "cid-legacy-open" })?.isUnread == false)
    }

    @MainActor
    @Test("In-app manual mark-read actions clear delivered notifications without firing on mark-unread")
    func inAppMarkReadActionsClearDeliveredNotifications() async {
        let host = RemoteHostInstance(
            instanceId: "host-notif",
            hostname: "studio-box",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https" + "://localhost:42100")!,
            isOnline: true,
            latencyMs: 12,
            certificateFingerprintSHA256: "SHA256:TEST"
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("in-app-mark-read-notif-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let s1 = makeSummary(id: "cid-toggle", status: .done, isUnread: true, updatedAtOffset: -10)
        let s2 = makeSummary(id: "cid-home-1", status: .done, isUnread: true, updatedAtOffset: -20)
        let s3 = makeSummary(id: "cid-home-2", status: .done, isUnread: true, updatedAtOffset: -30)
        let s4 = makeSummary(id: "cid-all", status: .done, isUnread: true, updatedAtOffset: -40)

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [s1, s2, s3, s4],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: MockKmpMarkReadEngine(),
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = false

        var clearedNotifications: [String] = []
        store.onMarkReadNotificationClear = { cid in clearedNotifications.append(cid) }

        // 1. Toggle unread -> read clears notification; toggling back to unread does NOT clear
        store.toggleUnreadCascade("cid-toggle")
        #expect(clearedNotifications == ["cid-toggle"])
        store.toggleUnreadCascade("cid-toggle")
        #expect(clearedNotifications == ["cid-toggle"])

        // 2. Home Unread batch mark-read clears all targeted items
        store.markHomeUnreadAsReadWithUndo([s2, s3])
        #expect(Set(clearedNotifications.dropFirst()) == Set(["cid-home-1", "cid-home-2"]))

        // 3. Mark all conversations read clears all remaining unread conversations
        let beforeAllCount = clearedNotifications.count
        store.markAllConversationsAsRead()
        let clearedByAll = Set(clearedNotifications.dropFirst(beforeAllCount))
        #expect(clearedByAll == Set(["cid-toggle", "cid-all"]))
    }

    @MainActor
    @Test("selectCascade and Mark all read route through KMP engine first even when Swift rpcClient is present")
    func selectCascadeAndMarkAllReadPreferKmpEngineOverSwiftRpcClient() async {
        let host = RemoteHostInstance(
            instanceId: "cloud-host-1",
            hostname: "Cloud",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/auto")!,
            isOnline: true,
            latencyMs: 12
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("kmp-first-read-sync-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let kmp = MockKmpMarkReadEngine()
        var cloudOpen = makeSummary(id: "v1/default/jetski_remote_agents_3p_devbox/open-1", status: .done, isUnread: true, updatedAtOffset: -20)
        cloudOpen.isCloud = true
        var cloudBatch = makeSummary(id: "v1/default/jetski_remote_agents_3p_devbox/batch-1", status: .done, isUnread: true, updatedAtOffset: -10)
        cloudBatch.isCloud = true

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [cloudOpen, cloudBatch],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: kmp,
            createInitialRPCClient: true
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true
        #expect(store.rpcClient != nil)

        // 1. Opening an unread Cloud conversation routes through KMP syncConversationViewed first
        store.selectCascade(cloudOpen.cascadeId)
        for _ in 0..<40 {
            let calls = kmp.lock.withLock { kmp.syncViewedCalls }
            if !calls.isEmpty { break }
            try? await Task.sleep(for: .milliseconds(25))
        }
        #expect(kmp.lock.withLock { kmp.syncViewedCalls } == [cloudOpen.cascadeId])
        #expect(kmp.lock.withLock { kmp.foregroundViewedIds.last ?? nil } == cloudOpen.cascadeId)

        // 2. Home "Mark all read" routes through KMP setConversationsUnreadBatch first
        store.markHomeUnreadAsReadWithUndo([cloudBatch])
        for _ in 0..<40 {
            let calls = kmp.lock.withLock { kmp.batchUnreadCalls }
            if !calls.isEmpty { break }
            try? await Task.sleep(for: .milliseconds(25))
        }
        let batchCalls = kmp.lock.withLock { kmp.batchUnreadCalls }
        #expect(batchCalls.count == 1)
        #expect(batchCalls[0].cascadeIds == [cloudBatch.cascadeId])
        #expect(batchCalls[0].isUnread == false)
    }

    @MainActor
    @Test("Reply finishing while viewing in foreground stays read and syncs read state to KMP")
    func replyFinishingWhileViewingInForegroundSyncsReadState() async {
        let host = RemoteHostInstance(
            instanceId: "cloud-host-fg",
            hostname: "Cloud",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/auto")!,
            isOnline: true,
            latencyMs: 12
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("fg-finish-read-sync-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let kmp = MockKmpMarkReadEngine()
        let baseDate = Date().addingTimeInterval(-30)
        var running = makeSummary(id: "v1/default/jetski_remote_agents_3p_devbox/fg-1", status: .inProgress, isUnread: false, updatedAtOffset: -30)
        running.isCloud = true
        running.stepCount = 4
        running.updatedAt = baseDate

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [running],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: kmp,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true

        store.selectCascade(running.cascadeId)
        #expect(kmp.lock.withLock { kmp.syncViewedCalls }.isEmpty)

        // Reply finishes while user is actively viewing the chat
        var finished = running
        finished.status = .done
        finished.stepCount = 6
        finished.updatedAt = baseDate.addingTimeInterval(20)
        finished.isUnread = true
        await store.applyKmpSummaryUpdatesBatch([finished], generation: store.summaryStreamGeneration)

        #expect(store.summaries.first(where: { $0.cascadeId == running.cascadeId })?.isUnread == false)
        for _ in 0..<40 {
            let calls = kmp.lock.withLock { kmp.syncViewedCalls }
            if !calls.isEmpty { break }
            try? await Task.sleep(for: .milliseconds(25))
        }
        #expect(kmp.lock.withLock { kmp.syncViewedCalls } == [running.cascadeId])
    }

    @MainActor
    @Test("Reconnect handshake and authoritative server-read timestamp updates never resurrect read conversations as unread")
    func reconnectAndServerReadTimestampAdvancePreserveReadState() async {
        let host = RemoteHostInstance(
            instanceId: "cloud-host-reconn",
            hostname: "Cloud",
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/auto")!,
            isOnline: true,
            latencyMs: 12
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("reconn-read-preserve-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let kmp = MockKmpMarkReadEngine()
        kmp.nextOutcome = .queuedPending
        let baseDate = Date().addingTimeInterval(-60)
        var cloudSummary = makeSummary(id: "v1/default/jetski_remote_agents_3p_devbox/reconn-1", status: .done, isUnread: true, updatedAtOffset: -60)
        cloudSummary.isCloud = true
        cloudSummary.updatedAt = baseDate
        cloudSummary.stepCount = 6

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [cloudSummary],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: kmp,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true

        // Open and leave conversation while remote write is still pending
        store.selectCascade(cloudSummary.cascadeId)
        store.activeRoute = .tabRoot
        #expect(store.summaries.first?.isUnread == false)
        #expect(store.pendingMarkReadSnapshot().count == 1)

        // 1. Handshake reconnect returning stale remote isUnread=true must keep conversation read
        let staleClient = AntigravityRPCClient(host: host, csrfToken: "test-csrf")
        let handshake = BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [],
            summaries: [cloudSummary],
            cloudProjects: [],
            serverVersion: "2.4.0",
            isSelectedHostOnline: true,
            isCloudReachable: true
        )
        store.applyVerifiedLiveConnection(host: host, client: staleClient, handshake: handshake)
        #expect(store.summaries.first(where: { $0.cascadeId == cloudSummary.cascadeId })?.isUnread == false)

        // 2. Server metadata update advancing updatedAt with authoritative isUnread=false (lastUserViewTime >= updatedAt) must NOT flip back to unread
        store.clearPendingMarkRead(cascadeId: cloudSummary.cascadeId)
        var metadataRefresh = cloudSummary
        metadataRefresh.updatedAt = baseDate.addingTimeInterval(10)
        metadataRefresh.lastUserViewTime = baseDate.addingTimeInterval(12)
        metadataRefresh.isUnread = false
        metadataRefresh.hasAuthoritativeAnnotations = true
        await store.applyKmpSummaryUpdatesBatch([metadataRefresh], generation: store.summaryStreamGeneration)
        #expect(store.summaries.first(where: { $0.cascadeId == cloudSummary.cascadeId })?.isUnread == false)
    }

    @Test("Brand-new Cloud conversation settling in background without lastUserViewTime becomes unread")
    @MainActor
    func cloudConversationSettlingInBackgroundWithoutLastUserViewTimeBecomesUnread() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("cloud-bg-unread-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let host = RemoteHostInstance(
            instanceId: "host-cloud-bg",
            hostname: "Antigravity",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.invalid")!
        )
        let kmp = MockKmpMarkReadEngine()
        let baseDate = Date().addingTimeInterval(-30)

        var runningWithSteps = makeSummary(
            id: "v1/default/jetski_remote_agents_3p/bg-steps",
            status: .inProgress,
            isUnread: false,
            updatedAtOffset: -30
        )
        runningWithSteps.isCloud = true
        runningWithSteps.originInstanceUuid = nil
        runningWithSteps.updatedAt = baseDate
        runningWithSteps.stepCount = 4
        runningWithSteps.lastUserViewTime = nil
        runningWithSteps.hasAuthoritativeAnnotations = true

        var runningStatusOnly = runningWithSteps
        runningStatusOnly.cascadeId = "v1/default/jetski_remote_agents_3p/bg-status-only"

        var runningViewedElsewhere = runningWithSteps
        runningViewedElsewhere.cascadeId = "v1/default/jetski_remote_agents_3p/bg-viewed"

        var runningCancelled = runningWithSteps
        runningCancelled.cascadeId = "v1/default/jetski_remote_agents_3p/bg-cancelled"

        var runningReconnect = runningWithSteps
        runningReconnect.cascadeId = "v1/default/jetski_remote_agents_3p/bg-reconnect"

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [runningWithSteps, runningStatusOnly, runningViewedElsewhere, runningCancelled, runningReconnect],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: kmp,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true
        store.activeRoute = .tabRoot

        var doneWithSteps = runningWithSteps
        doneWithSteps.status = .done
        doneWithSteps.stepCount = 7
        doneWithSteps.updatedAt = baseDate.addingTimeInterval(20)
        doneWithSteps.isUnread = false
        doneWithSteps.lastUserViewTime = nil
        doneWithSteps.hasAuthoritativeAnnotations = true

        var doneStatusOnly = runningStatusOnly
        doneStatusOnly.status = .done
        doneStatusOnly.isUnread = false
        doneStatusOnly.lastUserViewTime = nil
        doneStatusOnly.hasAuthoritativeAnnotations = true

        var doneViewedElsewhere = runningViewedElsewhere
        doneViewedElsewhere.status = .done
        doneViewedElsewhere.stepCount = 7
        doneViewedElsewhere.updatedAt = baseDate.addingTimeInterval(20)
        doneViewedElsewhere.lastUserViewTime = baseDate.addingTimeInterval(22)
        doneViewedElsewhere.isUnread = false
        doneViewedElsewhere.hasAuthoritativeAnnotations = true

        var cancelled = runningCancelled
        cancelled.status = .cancelled
        cancelled.stepCount = 5
        cancelled.updatedAt = baseDate.addingTimeInterval(15)
        cancelled.isUnread = false
        cancelled.lastUserViewTime = nil
        cancelled.hasAuthoritativeAnnotations = true

        await store.applyKmpSummaryUpdatesBatch(
            [doneWithSteps, doneStatusOnly, doneViewedElsewhere, cancelled],
            generation: store.summaryStreamGeneration
        )

        #expect(store.summaries.first(where: { $0.cascadeId == doneWithSteps.cascadeId })?.isUnread == true)
        #expect(store.summaries.first(where: { $0.cascadeId == doneStatusOnly.cascadeId })?.isUnread == true)
        #expect(store.summaries.first(where: { $0.cascadeId == doneViewedElsewhere.cascadeId })?.isUnread == false)
        #expect(store.summaries.first(where: { $0.cascadeId == cancelled.cascadeId })?.isUnread == false)

        // Handshake reconnect settling a previously running Cloud conversation without lastUserViewTime marks it unread
        var doneReconnect = runningReconnect
        doneReconnect.status = .done
        doneReconnect.stepCount = 6
        doneReconnect.updatedAt = baseDate.addingTimeInterval(25)
        doneReconnect.isUnread = false
        doneReconnect.lastUserViewTime = nil
        doneReconnect.hasAuthoritativeAnnotations = true

        let handshakeClient = AntigravityRPCClient(host: host, csrfToken: "test-csrf")
        let handshake = BackendHandshakeResult(
            latencyMs: 10,
            workspaces: [],
            summaries: [doneReconnect],
            cloudProjects: [],
            serverVersion: "2.4.0",
            isSelectedHostOnline: true,
            isCloudReachable: true
        )
        store.applyVerifiedLiveConnection(host: host, client: handshakeClient, handshake: handshake)
        #expect(store.summaries.first(where: { $0.cascadeId == doneReconnect.cascadeId })?.isUnread == true)

        // Known tracked Cloud bucket persists across paginated Cloud batches with no viewed siblings
        let now = Date()
        var page2Unviewed = doneWithSteps
        page2Unviewed.cascadeId = "v1/default/jetski_remote_agents_3p/page2-unviewed"
        page2Unviewed.updatedAt = now.addingTimeInterval(-120)
        page2Unviewed.isUnread = false
        page2Unviewed.lastUserViewTime = nil
        var unknownTime = page2Unviewed
        unknownTime.cascadeId = "v1/default/jetski_remote_agents_3p/page2-no-time"
        unknownTime.updatedAt = Date(timeIntervalSince1970: 0)
        var pageMap: [String: CascadeSummary] = [
            page2Unviewed.cascadeId: page2Unviewed,
            unknownTime.cascadeId: unknownTime
        ]
        let tracked = AntigravityRPCClient.reconcileBatchUnreadStates(
            &pageMap,
            now: now,
            knownTrackedBuckets: ["__cloud__"]
        )
        #expect(tracked.contains("__cloud__"))
        #expect(pageMap[page2Unviewed.cascadeId]?.isUnread == true)
        #expect(pageMap[unknownTime.cascadeId]?.isUnread == false)
    }

    @MainActor
    @Test("Cloud UpsertConversationConfig encodes marked_as_unread and selectCascade syncs missing server view time")
    func cloudUpsertMarkedAsUnreadAndSelectCascadeSyncsMissingServerViewTime() async throws {
        // 1. DirectOnePlatformCodec.encodeUpsertConversationConfigRequest parity with live boq-jetski
        let readReq = DirectOnePlatformCodec.encodeUpsertConversationConfigRequest(
            interactionId: "v1/default/jetski_remote_agents_3p/cid-cloud-1",
            markedAsUnread: false,
            updateLastUserViewTime: true
        )
        let readText = String(decoding: readReq, as: UTF8.self)
        #expect(readText.contains("marked_as_unread"))
        #expect(readText.contains("last_user_view_time"))

        let unreadReq = DirectOnePlatformCodec.encodeUpsertConversationConfigRequest(
            interactionId: "v1/default/jetski_remote_agents_3p/cid-cloud-1",
            markedAsUnread: true,
            updateLastUserViewTime: false
        )
        let unreadText = String(decoding: unreadReq, as: UTF8.self)
        #expect(unreadText.contains("marked_as_unread"))
        #expect(!unreadText.contains("last_user_view_time"))

        // 2. JSON decoder must NOT short-circuit to read when markedAsUnread=false but lastModifiedTime > lastUserViewTime
        let decodedNewer = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "cid-newer-after-read",
            value: .object([
                "summary": .string("Previously Read Chat With New Reply"),
                "stepCount": .int(5),
                "status": .string("CASCADE_RUN_STATUS_IDLE"),
                "lastModifiedTime": .string("2026-12-31T06:10:00Z"),
                "annotations": .object([
                    "markedAsUnread": .bool(false),
                    "lastUserViewTime": .string("2026-12-31T06:00:00Z")
                ])
            ])
        )
        #expect(decodedNewer?.isUnread == true)

        let decodedOffline = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "cid-offline",
            value: .object([
                "summary": .string("Offline Cache"),
                "stepCount": .int(4),
                "status": .string("CASCADE_RUN_STATUS_IDLE"),
                "lastModifiedTime": .string("2026-12-31T06:10:00Z"),
                "offlineRemoteControlCache": .bool(true),
                "annotations": .object(["markedAsUnread": .bool(true)])
            ])
        )
        #expect(decodedOffline?.isUnread == false)

        // 3. iOS selectCascade syncs viewed state when settled conversation has isUnread=false but lastUserViewTime=nil,
        //    and does NOT stamp lastUserViewTime or sync while running.
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-select-view-sync-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let kmp = MockKmpMarkReadEngine()
        let host = RemoteHostInstance(
            instanceId: "host-cloud-view",
            hostname: "Mac-View",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com")!,
            isOnline: true
        )
        let settledNoServerView = CascadeSummary(
            cascadeId: "v1/default/jetski_remote_agents_3p/no-view-ts",
            title: "Cloud Chat Without Server View Time",
            projectSlug: "PocketIon",
            workspaceUri: "cloud://owner/PocketIon",
            branchName: "main",
            status: .done,
            stepCount: 6,
            currentStepIndex: 6,
            totalSteps: 6,
            updatedAt: Date(timeIntervalSince1970: 1_780_000_000),
            isUnread: false,
            isCloud: true,
            originInstanceUuid: nil,
            originHostName: "Antigravity",
            lastUserViewTime: nil,
            hasAuthoritativeAnnotations: true
        )
        var runningNoServerView = settledNoServerView
        runningNoServerView.cascadeId = "v1/default/jetski_remote_agents_3p/running-no-view-ts"
        runningNoServerView.status = .inProgress

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [settledNoServerView, runningNoServerView],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: kmp,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true
        store.activeRoute = .tabRoot

        store.selectCascade(runningNoServerView.cascadeId)
        try await Task.sleep(nanoseconds: 50_000_000)
        #expect(store.summaries.first(where: { $0.cascadeId == runningNoServerView.cascadeId })?.lastUserViewTime == nil)
        let runningSynced = kmp.lock.withLock { kmp.syncViewedCalls.contains(runningNoServerView.cascadeId) }
        #expect(!runningSynced)

        store.selectCascade(settledNoServerView.cascadeId)
        var settledSynced = false
        for _ in 0..<40 {
            settledSynced = kmp.lock.withLock { kmp.syncViewedCalls.contains(settledNoServerView.cascadeId) }
            if settledSynced { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        #expect(settledSynced)
    }

    @MainActor
    @Test("Cloud unread matches live boq-jetski _.rBc, decodes server view timestamp, and recovers from stale local view time")
    func cloudReadStateMatchesBoqJetskiAndRecoversFromStaleLocalViewTime() async throws {
        func pbVarint(_ field: Int, _ value: UInt64) -> Data {
            var out = Data()
            func appendVarint(_ v: UInt64) {
                var n = v
                while n >= 0x80 {
                    out.append(UInt8((n & 0x7F) | 0x80))
                    n >>= 7
                }
                out.append(UInt8(n))
            }
            appendVarint(UInt64((field << 3) | 0))
            appendVarint(value)
            return out
        }
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            func appendVarint(_ v: UInt64) {
                var n = v
                while n >= 0x80 {
                    out.append(UInt8((n & 0x7F) | 0x80))
                    n >>= 7
                }
                out.append(UInt8(n))
            }
            appendVarint(UInt64((field << 3) | 2))
            appendVarint(UInt64(payload.count))
            out.append(payload)
            return out
        }
        func pbStr(_ field: Int, _ text: String) -> Data { pbLen(field, Data(text.utf8)) }
        func pbTs(_ field: Int, secs: Int64, nanos: Int32 = 0) -> Data {
            var payload = pbVarint(1, UInt64(bitPattern: secs))
            if nanos > 0 { payload.append(pbVarint(2, UInt64(nanos))) }
            return pbLen(field, payload)
        }

        let baseSec: Int64 = 1_780_000_000
        // 1. Direct Cloud ListConversations exact boq-jetski _.rBc parity:
        //    - never-viewed Cloud entry (even > 7 days old) decodes immediately as unread
        //    - same-second lastModified (baseSec.800) vs lastUserViewTime (baseSec.100) -> read
        //    - next-second lastModified ((baseSec+1).000) vs lastUserViewTime (baseSec.800) -> unread
        //    - markedAsUnread=true with lastUserViewTime >= lastModified -> unread
        //    - archived=true with no lastUserViewTime -> read
        let oldNeverViewed = pbStr(1, "Old Unviewed Cloud")
            + pbVarint(2, 6)
            + pbTs(3, secs: baseSec - 10 * 86_400)
            + pbStr(4, "v1/default/jetski_remote_agents_3p/old-unviewed")
            + pbVarint(5, 1)
        let sameSecondRead = pbStr(1, "Same Second Read")
            + pbVarint(2, 6)
            + pbTs(3, secs: baseSec, nanos: 800_000_000)
            + pbStr(4, "v1/default/jetski_remote_agents_3p/same-sec")
            + pbVarint(5, 1)
            + pbLen(15, pbTs(7, secs: baseSec, nanos: 100_000_000))
        let nextSecondUnread = pbStr(1, "Next Second Unread")
            + pbVarint(2, 6)
            + pbTs(3, secs: baseSec + 1, nanos: 0)
            + pbStr(4, "v1/default/jetski_remote_agents_3p/next-sec")
            + pbVarint(5, 1)
            + pbLen(15, pbTs(7, secs: baseSec, nanos: 800_000_000))
        let manualUnread = pbStr(1, "Manually Marked Unread")
            + pbVarint(2, 6)
            + pbTs(3, secs: baseSec - 60)
            + pbStr(4, "v1/default/jetski_remote_agents_3p/manual-unread")
            + pbVarint(5, 1)
            + pbLen(15, pbTs(7, secs: baseSec) + pbVarint(8, 1))
        let archivedUnviewed = pbStr(1, "Archived Unviewed")
            + pbVarint(2, 6)
            + pbTs(3, secs: baseSec - 30)
            + pbStr(4, "v1/default/jetski_remote_agents_3p/archived-unviewed")
            + pbVarint(5, 1)
            + pbLen(15, pbVarint(4, 1))

        let page = DirectOnePlatformCodec.decodeListConversationsResponse(
            pbLen(1, oldNeverViewed)
                + pbLen(1, sameSecondRead)
                + pbLen(1, nextSecondUnread)
                + pbLen(1, manualUnread)
                + pbLen(1, archivedUnviewed)
        )
        let decodedById = Dictionary(uniqueKeysWithValues: page.summaries.map { ($0.cascadeId, $0) })
        #expect(decodedById["v1/default/jetski_remote_agents_3p/old-unviewed"]?.isUnread == true)
        #expect(decodedById["v1/default/jetski_remote_agents_3p/same-sec"]?.isUnread == false)
        #expect(decodedById["v1/default/jetski_remote_agents_3p/next-sec"]?.isUnread == true)
        #expect(decodedById["v1/default/jetski_remote_agents_3p/manual-unread"]?.isUnread == true)
        #expect(decodedById["v1/default/jetski_remote_agents_3p/archived-unviewed"]?.isUnread == false)

        // 2. UpsertConversationConfigResponse decodes server-stamped config.last_user_view_time (field 1 -> field 6)
        let upsertResp = pbLen(1, pbStr(1, "v1/default/jetski_remote_agents_3p/cid-1") + pbTs(6, secs: baseSec + 42, nanos: 250_000_000))
        let decodedServerView = DirectOnePlatformCodec.decodeUpsertConversationConfigResponse(upsertResp)
        #expect(decodedServerView != nil)
        #expect(abs((decodedServerView?.timeIntervalSince1970 ?? 0) - Double(baseSec + 42) - 0.25) < 0.01)

        // 3. Authoritative Cloud summary (isUnread=true, lastUserViewTime=nil OR markedAsUnread=true)
        //    must override stale cached local lastUserViewTime and locallyViewedAtByCascadeId.
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-cloud-stale-view-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let kmp = MockKmpMarkReadEngine()
        let host = RemoteHostInstance(
            instanceId: "host-cloud-stale",
            hostname: "Mac-Stale",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com")!,
            isOnline: true
        )
        let cidUnviewed = "v1/default/jetski_remote_agents_3p/stale-local-view"
        let cidManualUnread = "v1/default/jetski_remote_agents_3p/desktop-marked-unread"
        let updatedDate = Date(timeIntervalSince1970: Double(baseSec - 60))
        let staleLocalViewed = Date(timeIntervalSince1970: Double(baseSec + 60))

        let staleCachedUnviewed = CascadeSummary(
            cascadeId: cidUnviewed,
            title: "Stale Local Read",
            projectSlug: "PocketIon",
            workspaceUri: "cloud://owner/PocketIon",
            branchName: "main",
            status: .done,
            stepCount: 8,
            currentStepIndex: 8,
            totalSteps: 8,
            updatedAt: updatedDate,
            isUnread: false,
            isCloud: true,
            originInstanceUuid: nil,
            originHostName: "Antigravity",
            lastUserViewTime: staleLocalViewed,
            hasAuthoritativeAnnotations: true
        )
        var staleCachedManual = staleCachedUnviewed
        staleCachedManual.cascadeId = cidManualUnread

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [staleCachedUnviewed, staleCachedManual],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: InMemoryPrefsForMarkReadTests(),
            kmpEngine: kmp,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true
        store.activeRoute = .tabRoot
        store.locallyViewedAtByCascadeId[cidUnviewed] = staleLocalViewed
        store.locallyViewedAtByCascadeId[cidManualUnread] = staleLocalViewed

        var serverUnviewed = staleCachedUnviewed
        serverUnviewed.isUnread = true
        serverUnviewed.lastUserViewTime = nil

        var serverManualUnread = staleCachedManual
        serverManualUnread.isUnread = true
        serverManualUnread.lastUserViewTime = staleLocalViewed // markedAsUnread=true keeps old view time

        await store.applyKmpSummaryUpdatesBatch(
            [serverUnviewed, serverManualUnread],
            generation: store.summaryStreamGeneration
        )

        let recoveredUnviewed = store.summaries.first(where: { $0.cascadeId == cidUnviewed })
        #expect(recoveredUnviewed?.isUnread == true)
        #expect(recoveredUnviewed?.lastUserViewTime == nil)
        let recoveredManual = store.summaries.first(where: { $0.cascadeId == cidManualUnread })
        #expect(recoveredManual?.isUnread == true)

        // 4. Leaving a chat that was NOT opened while running but still has missing server lastUserViewTime
        //    must sync viewed state to backend.
        var openIdleNoServerView = staleCachedUnviewed
        openIdleNoServerView.cascadeId = "v1/default/jetski_remote_agents_3p/leave-sync-idle"
        openIdleNoServerView.isUnread = false
        openIdleNoServerView.lastUserViewTime = nil
        store.summaries.append(openIdleNoServerView)
        store.activeRoute = .cascadeChat(openIdleNoServerView.cascadeId)
        store.activeRoute = .tabRoot
        var leaveSynced = false
        for _ in 0..<40 {
            leaveSynced = kmp.lock.withLock { kmp.syncViewedCalls.contains(openIdleNoServerView.cascadeId) }
            if leaveSynced { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        #expect(leaveSynced)
    }

    @MainActor
    @Test("ConfirmedReadGuard prevents Cloud stale-poll, write-echo, and post-restart bounce while yielding to real unread")
    func confirmedReadGuardPreventsCloudBounceAcrossStalePollsWriteEchoAndRestart() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-confirmed-read-guard-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let prefs = InMemoryPrefsForMarkReadTests()
        let host = RemoteHostInstance(
            instanceId: "host-cloud-guard",
            hostname: "Mac-Guard",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com")!,
            isOnline: true
        )
        let now = Date()
        let fourHoursAgo = now.addingTimeInterval(-4 * 3600)
        let cid = "v1/default/jetski_remote_agents_3p/cloud-guard-1"
        let initialUnread = CascadeSummary(
            cascadeId: cid,
            title: "Explain Cloud read sync",
            projectSlug: "PocketIon",
            workspaceUri: "cloud://owner/PocketIon",
            branchName: "main",
            status: .done,
            stepCount: 20,
            currentStepIndex: 20,
            totalSteps: 20,
            updatedAt: fourHoursAgo,
            isUnread: true,
            isCloud: true,
            originInstanceUuid: nil,
            originHostName: "Antigravity",
            lastUserViewTime: nil,
            hasAuthoritativeAnnotations: true,
            isMarkedAsUnread: false
        )

        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [initialUnread],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: prefs,
            kmpEngine: MockKmpMarkReadEngine(),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true
        store.activeRoute = .tabRoot

        _ = store.applyPendingMarkReadLocally(cascadeId: cid, now: now)
        store.confirmServerViewedTime(cascadeId: cid, viewedAt: now)
        store.clearPendingMarkRead(cascadeId: cid)
        #expect(store.pendingMarkReadSnapshot().isEmpty)
        #expect(store.confirmedReadGuardSnapshot().count == 1)

        // 1. Stale in-flight poll with lastUserViewTime=nil, isUnread=true stays read
        await store.applyKmpSummaryUpdatesBatch([initialUnread], generation: store.summaryStreamGeneration)
        let afterStale = try #require(store.summaries.first(where: { $0.cascadeId == cid }))
        #expect(afterStale.isUnread == false)
        #expect(afterStale.lastUserViewTime != nil)
        #expect(store.isServerViewBehind(afterStale) == false)

        // 2. Write-echo updatedAt bump (+2s, same stepCount=20) stays read
        var writeEcho = initialUnread
        writeEcho.updatedAt = now.addingTimeInterval(2.0)
        writeEcho.lastUserViewTime = nil
        await store.applyKmpSummaryUpdatesBatch([writeEcho], generation: store.summaryStreamGeneration)
        let afterEcho = try #require(store.summaries.first(where: { $0.cascadeId == cid }))
        #expect(afterEcho.isUnread == false)
        #expect(store.isServerViewBehind(writeEcho) == false)

        // 3. Restart sharing preferencesStore preserves ConfirmedReadGuard
        let restarted = AntigravitySessionStore(
            activeHost: host,
            summaries: [],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            preferencesStore: prefs,
            kmpEngine: MockKmpMarkReadEngine(),
            createInitialRPCClient: false
        )
        restarted.activeRoute = .tabRoot
        restarted.reloadPendingMarkReadsFromPreferences()
        await restarted.applyKmpSummaryUpdatesBatch([writeEcho], generation: restarted.summaryStreamGeneration)
        let afterRestart = try #require(restarted.summaries.first(where: { $0.cascadeId == cid }))
        #expect(afterRestart.isUnread == false)

        // 4. Explicit remote markedAsUnread=true immediately recovers to unread
        var remoteMarked = writeEcho
        remoteMarked.isMarkedAsUnread = true
        await restarted.applyKmpSummaryUpdatesBatch([remoteMarked], generation: restarted.summaryStreamGeneration)
        let afterRemote = try #require(restarted.summaries.first(where: { $0.cascadeId == cid }))
        #expect(afterRemote.isUnread == true)
        #expect(restarted.confirmedReadGuardSnapshot().isEmpty)

        // 5. Genuine new reply (stepCount advances) immediately supersedes ConfirmedReadGuard
        restarted.confirmServerViewedTime(cascadeId: cid, viewedAt: now)
        #expect(restarted.confirmedReadGuardSnapshot().count == 1)
        var newReply = writeEcho
        newReply.stepCount = 21
        newReply.updatedAt = now.addingTimeInterval(3.0)
        await restarted.applyKmpSummaryUpdatesBatch([newReply], generation: restarted.summaryStreamGeneration)
        let afterReply = try #require(restarted.summaries.first(where: { $0.cascadeId == cid }))
        #expect(afterReply.isUnread == true)
        #expect(restarted.confirmedReadGuardSnapshot().isEmpty)
    }
}



