import Foundation
import XCTest
@testable import AntigravityData

private final class DuplicateSendMockURLProtocol: URLProtocol {
    nonisolated(unsafe) static var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.handler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}

    static func readBody(from request: URLRequest) -> Data {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let read = stream.read(&buf, maxLength: buf.count)
            if read > 0 { data.append(buf, count: read) } else { break }
        }
        return data
    }
}

private final class SafeStringRecorder: @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String] = []

    func append(_ value: String) {
        lock.lock()
        values.append(value)
        lock.unlock()
    }

    var snapshot: [String] {
        lock.lock()
        defer { lock.unlock() }
        return values
    }
}

private actor DedupeTestKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "DedupeTestDouble" }
    nonisolated var hasActiveBackendClient: Bool { true }
    nonisolated var isSummaryStreamHealthy: Bool { true }
    nonisolated let supportsNativeDurableOutbox: Bool

    private(set) var sendCalls: [(cascadeId: String, message: String, clientMessageId: String?)] = []
    private(set) var stepReadCount = 0
    private var forcedRemoteSteps: [CascadeStep]
    private var shouldFailSyncSteps: Bool = false
    private var scriptedOutcomes: [KmpSendMessageResult]
    private var gateFirstSendMessage: String? = nil
    private var firstSendEnteredContinuation: CheckedContinuation<Void, Never>? = nil
    private var firstSendDidEnter: Bool = false
    private var firstSendReleaseContinuation: CheckedContinuation<Void, Error>? = nil
    private var firstSendDidRelease: Bool = false

    init(
        forcedRemoteSteps: [CascadeStep] = [],
        scriptedOutcomes: [KmpSendMessageResult] = [],
        supportsNativeDurableOutbox: Bool = false,
        gateSendContaining: String? = nil
    ) {
        self.forcedRemoteSteps = forcedRemoteSteps
        self.scriptedOutcomes = scriptedOutcomes
        self.supportsNativeDurableOutbox = supportsNativeDurableOutbox
        self.gateFirstSendMessage = gateSendContaining
    }

    func waitForGatedSendEntry() async {
        if firstSendDidEnter { return }
        await withCheckedContinuation { cont in
            firstSendEnteredContinuation = cont
        }
    }

    func releaseGatedSend() {
        firstSendDidRelease = true
        if let cont = firstSendReleaseContinuation {
            firstSendReleaseContinuation = nil
            cont.resume()
        }
    }

    func setForcedRemoteSteps(_ steps: [CascadeStep]) {
        forcedRemoteSteps = steps
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [],
            summaries: [
                CascadeSummary(
                    cascadeId: "demo-live-cid",
                    title: "Demo Chat",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    branchName: "main",
                    status: .inProgress,
                    stepCount: 5,
                    currentStepIndex: 5,
                    totalSteps: 5,
                    updatedAt: Date(),
                    statusSubtitle: "Running",
                    isPinned: false,
                    isArchived: false,
                    isUnread: false,
                    modelLabel: "Gemini",
                    lastMessagePreview: "prev"
                )
            ]
        )
    }

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult {
        try await connectDirectLan(
            endpointURLString: relayURLString,
            csrfToken: "",
            certSHA256: nil,
            hostName: hostName,
            isRestoringSavedSession: isRestoringSavedSession
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 12, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func setShouldFailSyncSteps(_ fail: Bool) {
        shouldFailSyncSteps = fail
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        stepReadCount += 1
        if shouldFailSyncSteps {
            throw AntigravityRPCError.httpError(statusCode: 504, body: "GetCascadeTrajectorySteps timed out")
        }
        return forcedRemoteSteps
    }

    func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [CascadeStep] {
        forcedRemoteSteps
    }

    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String {
        "demo-live-cid"
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> KmpSendMessageResult {
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: nil,
            deliveryStrategy: .unspecified,
            clientMessageId: nil
        )
    }

    private var cancelShouldFail = false
    private(set) var cancelCalls = 0
    private(set) var serverQueueSendCalls = 0

    func setCancelShouldFail(_ fail: Bool) {
        cancelShouldFail = fail
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult {
        sendCalls.append((cascadeId, message, clientMessageId))
        if let gateToken = gateFirstSendMessage, message.contains(gateToken) {
            gateFirstSendMessage = nil
            firstSendDidEnter = true
            if let enteredCont = firstSendEnteredContinuation {
                firstSendEnteredContinuation = nil
                enteredCont.resume()
            }
            if !firstSendDidRelease {
                try await withTaskCancellationHandler {
                    try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                        if Task.isCancelled {
                            cont.resume(throwing: CancellationError())
                        } else if firstSendDidRelease {
                            cont.resume()
                        } else {
                            firstSendReleaseContinuation = cont
                        }
                    }
                } onCancel: {
                    Task { await self.cancelGatedSend() }
                }
            }
        }
        if !scriptedOutcomes.isEmpty {
            return scriptedOutcomes.removeFirst()
        }
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func cancelGatedSend() {
        if let cont = firstSendReleaseContinuation {
            firstSendReleaseContinuation = nil
            cont.resume(throwing: CancellationError())
        }
    }

    func sendQueuedFollowUpToServer(
        cascadeId: String,
        text: String,
        attachments: [ComposerAttachmentChip],
        clientMessageId: String?,
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?
    ) async throws -> Bool {
        serverQueueSendCalls += 1
        return true
    }

    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {
        cancelCalls += 1
        if cancelShouldFail {
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Service Unavailable")
        }
    }
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

final class DuplicateSendPreventionTests: XCTestCase {
    /// How often a wait looks again, 10 ms apart: up to 10 s. A busy machine needs more than one second,
    /// and a wait ends as soon as what it waits for is there.
    private static let waitSteps = 1_000


    func testCloudRelaySanitizerPreservesClientMessageIdAndDeliveryStrategy() async throws {
        let host = RemoteHostInstance(
            instanceId: "a1b2c3d4-0001-4000-8000-000000000001-v2",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2")!
        )
        let client = AntigravityRPCClient(host: host, sessionCookie: "SAPISID=demo")
        let rawBody: [String: JSONValue] = [
            "cascadeId": .string("demo-cid-1"),
            "items": .array([.object(["text": .string("sample follow-up")])]),
            "deliveryStrategy": .string("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION"),
            "clientMessageId": .string("msg-idemp-swift-1"),
            "cascadeConfig": .object(["plannerConfig": .object([:])])
        ]

        let sanitized = try await client.sanitizeCloudRelayPayload(method: "SendUserCascadeMessage", body: rawBody)
        XCTAssertEqual(sanitized["clientMessageId"]?.stringValue, "msg-idemp-swift-1")
        XCTAssertEqual(sanitized["deliveryStrategy"]?.stringValue, "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION")

        let unspecifiedBody: [String: JSONValue] = [
            "cascadeId": .string("demo-cid-1"),
            "items": .array([.object(["text": .string("regular prompt")])]),
            "deliveryStrategy": .string("MESSAGE_DELIVERY_STRATEGY_UNSPECIFIED"),
            "clientMessageId": .string("msg-idemp-swift-2")
        ]
        let sanitizedRegular = try await client.sanitizeCloudRelayPayload(method: "SendUserCascadeMessage", body: unspecifiedBody)
        XCTAssertEqual(sanitizedRegular["clientMessageId"]?.stringValue, "msg-idemp-swift-2")
        XCTAssertNil(sanitizedRegular["deliveryStrategy"], "UNSPECIFIED deliveryStrategy should be omitted on wire")
    }

    func testSendUserCascadeMessageAlwaysEmitsClientMessageIdOverCloudRelayAndDoesNotFailoverOn504() async throws {
        let uuidA = "a1b2c3d4-0001-4000-8000-000000000001-v2"
        let uuidB = "a1b2c3d4-0002-4000-8000-000000000002-v2"
        let targetRecorder = SafeStringRecorder()
        let innerBodyRecorder = SafeStringRecorder()

        DuplicateSendMockURLProtocol.handler = { req in
            let url = req.url!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(uuidA)",["demo-host-win1","2.38.0",true],1,[1740000000,0]],["\(uuidB)",["demo-host-win2","2.38.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let isSend = url.query?.contains("SendUserCascadeMessage") == true
                if !isSend {
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let okResp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (okResp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
                let raw = DuplicateSendMockURLProtocol.readBody(from: req)
                if let outer = try? JSONSerialization.jsonObject(with: raw) as? [Any],
                   let target = outer.first as? String {
                    targetRecorder.append(target)
                    if outer.count >= 3, let b64 = outer[2] as? String,
                       let innerData = Data(base64Encoded: b64),
                       let innerStr = String(data: innerData, encoding: .utf8) {
                        innerBodyRecorder.append(innerStr)
                    }
                }
                let resp = HTTPURLResponse(url: url, statusCode: 504, httpVersion: nil, headerFields: ["Content-Type": "text/plain"])!
                return (resp, Data("Gateway Timeout".utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!
            return (resp, Data())
        }
        defer { DuplicateSendMockURLProtocol.handler = nil }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DuplicateSendMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: uuidA,
            hostname: "demo-host-win1",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(uuidA)")!
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=demo_sapisid; SID=demo_sid",
            relayApiKey: "AI" + "zaSyVERIFY000000000000000000000000000",
            urlSession: session
        )

        do {
            try await client.sendUserCascadeMessage(
                cascadeId: "demo-cid-no-failover",
                message: "check single attempt",
                modelId: "MODEL_PLACEHOLDER_M37"
            )
            XCTFail("Expected HTTP 504 error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 504)
        }

        XCTAssertEqual(targetRecorder.snapshot, [uuidA], "SendUserCascadeMessage must not fail over on 504")
        XCTAssertEqual(innerBodyRecorder.snapshot.count, 1)
        XCTAssertTrue(
            innerBodyRecorder.snapshot.first?.contains("\"clientMessageId\"") == true,
            "Cloud Relay SendUserCascadeMessage must emit clientMessageId even for UNSPECIFIED deliveryStrategy"
        )
    }

    @MainActor
    func testRetryLastFailedSendPreservesStableClientMessageIdAcrossEnginePortAndPersistence() async throws {
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: false,
                    queuedInOutbox: false,
                    errorMessage: "ProxyCommand/SendUserCascadeMessage timed out"
                ),
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: true,
                    queuedInOutbox: false
                )
            ]
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("dedupe-retry-id-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        await Task.yield()
        for _ in 0..<Self.waitSteps where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        store.outboxAutoReplayTask?.cancel()
        store.outboxAutoReplayTask = nil

        store.activeCascadeId = "demo-live-cid"
        store.activeRoute = .cascadeChat("demo-live-cid")
        store.composerDraftText = "retryable prompt"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        for _ in 0..<Self.waitSteps where store.lastFailedSendByCascadeId["demo-live-cid"] == nil {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let persistedFailed = await projection.loadFailedSends().first(where: { $0.cascadeId == "demo-live-cid" })
        let firstClientId = store.lastFailedSendByCascadeId["demo-live-cid"]?.clientMessageId
        XCTAssertNotNil(firstClientId)
        XCTAssertEqual(persistedFailed?.clientMessageId, firstClientId, "Failed send persistence must keep clientMessageId")
        XCTAssertEqual(store.composerDraftText, "retryable prompt", "What was typed is not lost")

        store.retryLastFailedSend(for: "demo-live-cid")
        XCTAssertEqual(store.composerDraftText, "", "Retry sends the message that stands in the composer")
        for _ in 0..<Self.waitSteps {
            let calls = await engine.sendCalls
            if calls.count >= 2 { break }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let calls = await engine.sendCalls
        XCTAssertEqual(calls.count, 2)
        XCTAssertEqual(calls.first?.clientMessageId, firstClientId)
        XCTAssertEqual(calls.last?.clientMessageId, firstClientId, "Manual retry must reuse the exact original clientMessageId")
    }

    /// The shared store found the message on the host while checking before the retry, so nothing was sent.
    @MainActor
    func testRetryOfMessageFoundOnHostLoadsNothing() async throws {
        let cid = "demo-live-cid"
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: cid,
                    dispatchedLive: false,
                    queuedInOutbox: false,
                    errorMessage: "SendUserCascadeMessage timed out",
                    deliveryOutcomeUnknown: true
                ),
                KmpSendMessageResult(
                    resolvedCascadeId: cid,
                    dispatchedLive: true,
                    queuedInOutbox: false,
                    endedByDeliveryCheck: true
                )
            ]
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("retry-found-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        store.activeCascadeId = cid
        store.composerDraftText = "Run the tests"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        for _ in 0..<200 where !store.hasFailedSend(for: cid) || store.hasInFlightSend(for: cid) {
            try await Task.sleep(nanoseconds: 10_000_000)
        }
        XCTAssertTrue(store.hasFailedSend(for: cid))
        let readsBefore = await engine.stepReadCount

        store.retryLastFailedSend(for: cid)
        for _ in 0..<200 {
            let sendCount = await engine.sendCalls.count
            if sendCount == 2, !store.hasInFlightSend(for: cid) { break }
            try await Task.sleep(nanoseconds: 10_000_000)
        }

        let readsAfter = await engine.stepReadCount
        XCTAssertEqual(readsAfter, readsBefore, "nothing was sent, so there is no answer to load")
        XCTAssertFalse(store.hasFailedSend(for: cid))
        XCTAssertFalse(store.hasPendingOptimisticUserTurn(for: cid))
        XCTAssertNil(store.optimisticActiveUntilByCascadeId[cid])
        XCTAssertFalse((store.stepsByCascadeId[cid] ?? []).contains(where: \.isOptimisticLocal))
        XCTAssertNotEqual(store.summaries.first(where: { $0.cascadeId == cid })?.status, .inProgress)
    }

    /// The check before the retry could not tell. Where the message was first sent must not get lost.
    @MainActor
    func testRetryThatStaysUnconfirmedIsStillFoundAtItsOldPlace() async throws {
        let cid = "demo-live-cid"
        let unconfirmed = KmpSendMessageResult(
            resolvedCascadeId: cid,
            dispatchedLive: false,
            queuedInOutbox: false,
            errorMessage: "SendUserCascadeMessage timed out",
            deliveryOutcomeUnknown: true
        )
        let stillUnconfirmed = KmpSendMessageResult(
            resolvedCascadeId: cid,
            dispatchedLive: false,
            queuedInOutbox: false,
            errorMessage: "Waiting to verify delivery on server before retrying",
            deliveryOutcomeUnknown: true,
            endedByDeliveryCheck: true
        )
        let engine = DedupeTestKmpEngineDouble(scriptedOutcomes: [unconfirmed, stillUnconfirmed])
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("retry-unclear-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        func work(_ index: Int) -> CascadeStep {
            CascadeStep(
                cascadeId: cid,
                stepIndex: index,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Working on step \(index)")
            )
        }
        func receive(_ steps: [CascadeStep]) {
            store.applyKmpLiveChatUpdate(
                KmpLiveChatUpdate(cascadeId: cid, steps: steps, totalLength: 10, isSnapshotComplete: true)
            )
        }
        func settle() async throws {
            for _ in 0..<200 where !store.hasFailedSend(for: cid) || store.hasInFlightSend(for: cid) {
                try await Task.sleep(nanoseconds: 10_000_000)
            }
        }
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = (0...4).map(work)
        store.composerDraftText = "Run the tests"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        try await settle()
        XCTAssertTrue(store.hasFailedSend(for: cid))
        XCTAssertFalse(store.isAwaitingUserTurn(for: cid), "a kept failure must not keep the conversation loading")
        receive((6...9).map(work))
        XCTAssertTrue(store.hasFailedSend(for: cid), "later steps are no answer")
        XCTAssertEqual((store.stepsByCascadeId[cid] ?? []).compactMap(\.userInput).filter { !$0.isEmpty }, ["Run the tests"])

        store.retryLastFailedSend(for: cid)
        try await settle()
        let sendCount = await engine.sendCalls.count
        XCTAssertEqual(sendCount, 2)
        XCTAssertTrue(store.hasFailedSend(for: cid))
        XCTAssertFalse(store.isAwaitingUserTurn(for: cid))
        XCTAssertEqual(store.lastFailedSendByCascadeId[cid]?.earliestStepIndex, 5)

        let message = CascadeStep(cascadeId: cid, stepIndex: 5, type: .userInput, status: .done, userInput: "Run the tests")
        receive((0...4).map(work) + [message] + (6...9).map(work))

        XCTAssertFalse(store.hasFailedSend(for: cid))
        XCTAssertEqual((store.stepsByCascadeId[cid] ?? []).compactMap(\.userInput).filter { !$0.isEmpty }, ["Run the tests"])
    }

    @MainActor
    func testPersistedOutboxProbesViaKmpEngineAndMarksDispatchedOnlineAfterFailedRetry() async throws {
        let deliveredStep = CascadeStep(
            cascadeId: "demo-live-cid",
            stepIndex: 558,
            type: .userInput,
            status: .done,
            createdAt: Date(),
            userInput: "already landed prompt"
        )
        let engine = DedupeTestKmpEngineDouble(
            forcedRemoteSteps: [deliveredStep],
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: false,
                    queuedInOutbox: true,
                    errorMessage: "Transient disconnect during replay"
                )
            ]
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("dedupe-kmp-probe-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)

        // 1. Persisted online-dispatched entry already landed at step 558 (> baseline 557) -> probed via kmpEngine & skipped
        let orphanedEntry = OutboxEntry(
            cascadeId: "demo-live-cid",
            kind: .userMessage,
            messageText: "already landed prompt",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            clientMessageId: "msg-stable-558",
            baselineMaxStepIndex: 557,
            wasDispatchedOnline: true
        )
        await projection.enqueueOutbox(orphanedEntry)

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        await Task.yield()
        for _ in 0..<Self.waitSteps where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        store.outboxAutoReplayTask?.cancel()
        store.outboxAutoReplayTask = nil

        await store.replayPendingOutbox()
        let callsAfterConfirmedSkip = await engine.sendCalls
        XCTAssertEqual(callsAfterConfirmedSkip.count, 0, "KMP-backed Swift outbox replay must probe server and skip already-delivered turns")
        let remainingAfterSkip = await projection.loadPendingOutbox()
        XCTAssertTrue(remainingAfterSkip.isEmpty, "Confirmed outbox entry must be removed from disk")

        // 2. Offline-queued entry (wasDispatchedOnline == false) fails on replay #1 -> marks wasDispatchedOnline = true.
        //    When server actually committed step 559 before replay #2, replay #2 probes server and skips duplicate send!
        let offlineEntry = OutboxEntry(
            cascadeId: "demo-live-cid",
            kind: .userMessage,
            messageText: "queued while offline",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            clientMessageId: "msg-stable-559",
            baselineMaxStepIndex: 558,
            wasDispatchedOnline: false
        )
        await projection.enqueueOutbox(offlineEntry)
        await store.replayPendingOutbox()

        let pendingAfterRetry1 = await projection.loadPendingOutbox()
        XCTAssertEqual(pendingAfterRetry1.count, 1)
        XCTAssertEqual(pendingAfterRetry1.first?.wasDispatchedOnline, true, "Failed replay attempt must set wasDispatchedOnline=true")
        XCTAssertEqual(pendingAfterRetry1.first?.clientMessageId, "msg-stable-559")
        let callsAfterRetry1 = await engine.sendCalls
        XCTAssertEqual(callsAfterRetry1.count, 1)
        XCTAssertEqual(callsAfterRetry1.first?.clientMessageId, "msg-stable-559")

        await engine.setForcedRemoteSteps([
            deliveredStep,
            CascadeStep(
                cascadeId: "demo-live-cid",
                stepIndex: 559,
                type: .userInput,
                status: .done,
                createdAt: Date(),
                userInput: "queued while offline"
            )
        ])
        await store.replayPendingOutbox()

        let callsAfterRetry2 = await engine.sendCalls
        XCTAssertEqual(callsAfterRetry2.count, 1, "Retry #2 must probe server after wasDispatchedOnline flipped true and avoid duplicate send")
        let remainingAfterRetry2 = await projection.loadPendingOutbox()
        XCTAssertTrue(remainingAfterRetry2.isEmpty)
    }

    @MainActor
    func testAmbiguousStartCascadeFailuresDoNotAutoQueueAndNativeKmpOutboxPreventsDualAmplification() async throws {
        // 1. Ambiguous online StartCascade failures must never auto-queue for 4x background retries
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                URLError(.networkConnectionLost),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                URLError(.timedOut),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 502, body: "Bad Gateway"),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 504, body: ""),
                isDeviceNetworkReachable: true
            )
        )
        // Confirmed pre-execution rejections (offline, INSTANCE_NOT_REGISTERED, explicit 503) still safely queue
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                URLError(.networkConnectionLost),
                isDeviceNetworkReachable: false
            )
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 400, body: "INSTANCE_NOT_REGISTERED"),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 503, body: "Selected Antigravity Desktop host is offline"),
                isDeviceNetworkReachable: true
            )
        )

        // 2. When KMP owns the durable outbox (`supportsNativeDurableOutbox == true`):
        //    (a) Offline send delegates to KMP without creating a duplicate Swift outbox entry.
        //    (b) Replaying a legacy Swift outbox entry that KMP adopts (`queuedInOutbox == true`) removes
        //        the Swift shadow entry immediately so subsequent replay ticks cannot multiply StartCascade.
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "cas-0ff10001",
                    dispatchedLive: false,
                    queuedInOutbox: true,
                    errorMessage: "No internet connection"
                ),
                KmpSendMessageResult(
                    resolvedCascadeId: "cas-0ff20002",
                    dispatchedLive: false,
                    queuedInOutbox: true,
                    errorMessage: "Host is offline"
                )
            ],
            supportsNativeDurableOutbox: true
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("dedupe-native-outbox-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        await Task.yield()
        for _ in 0..<Self.waitSteps where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        store.outboxAutoReplayTask?.cancel()
        store.outboxAutoReplayTask = nil

        // (a) Offline send must delegate to KMP without duplicating into Swift outbox_queue.json
        store.isDeviceNetworkReachable = false
        store.activeCascadeId = "cas-0ff10001"
        store.activeRoute = .cascadeChat("cas-0ff10001")
        store.composerDraftText = "offline draft prompt"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        for _ in 0..<Self.waitSteps {
            let calls = await engine.sendCalls
            if !calls.isEmpty { break }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let callsAfterOffline = await engine.sendCalls
        XCTAssertEqual(callsAfterOffline.count, 1)
        let swiftOutboxAfterOffline = await projection.loadPendingOutbox()
        XCTAssertTrue(
            swiftOutboxAfterOffline.isEmpty,
            "Native KMP outbox owner must prevent Swift outbox_queue.json from creating a duplicate shadow entry offline"
        )

        // (b) Legacy Swift outbox entry adopted by KMP must be deleted from Swift outbox immediately
        store.isDeviceNetworkReachable = true
        let legacyEntry = OutboxEntry(
            cascadeId: "cas-0ff20002",
            kind: .userMessage,
            messageText: "legacy draft prompt",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            isOptimisticDraft: true,
            clientMessageId: "msg-legacy-draft-2",
            wasDispatchedOnline: false
        )
        await projection.enqueueOutbox(legacyEntry)
        await store.replayPendingOutbox()

        let swiftOutboxAfterAdoption = await projection.loadPendingOutbox()
        XCTAssertTrue(
            swiftOutboxAfterAdoption.isEmpty,
            "Once KMP adopts a Swift outbox entry (queuedInOutbox=true), Swift must remove its copy so retries cannot multiply StartCascade"
        )
        let callsAfterFirstReplay = await engine.sendCalls
        XCTAssertEqual(callsAfterFirstReplay.count, 2)

        // Second replay tick must NOT re-call engine.sendMessage for the already-adopted entry
        await store.replayPendingOutbox()
        let callsAfterSecondReplay = await engine.sendCalls
        XCTAssertEqual(callsAfterSecondReplay.count, 2)
    }

    @MainActor
    func testSlowImageSendSerializesAheadOfTextFollowUpAndBlocksPrematureQueuedFlush() async throws {
        // Verifies:
        // 1. Sending a slow image message on an optimistic draft (`cas-*`) followed immediately by a fast
        //    text-only message on the same conversation strictly preserves FIFO send order and reuses the
        //    migrated server UUID for message 2.
        // 2. While message 1 is still in flight (or retrying in outbox / failed), `flushNextQueuedMessageIfIdle()`
        //    never flushes a queued follow-up ahead of it.
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "srv-ios-fifo-1",
                    dispatchedLive: true,
                    queuedInOutbox: false
                ),
                KmpSendMessageResult(
                    resolvedCascadeId: "srv-ios-fifo-1",
                    dispatchedLive: true,
                    queuedInOutbox: false
                )
            ],
            supportsNativeDurableOutbox: true,
            gateSendContaining: "first with images"
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("fifo-send-order-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)

        let draftCid = "cas-f1f00001"
        store.summaries.insert(
            CascadeSummary(
                cascadeId: draftCid,
                title: "New Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 0,
                currentStepIndex: 0,
                totalSteps: 0,
                updatedAt: Date(),
                statusSubtitle: "Idle",
                isPinned: false,
                isArchived: false,
                isUnread: false,
                modelLabel: "Gemini",
                lastMessagePreview: nil
            ),
            at: 0
        )
        store.stepsByCascadeId[draftCid] = []
        store.activeCascadeId = draftCid
        store.activeRoute = .cascadeChat(draftCid)

        let imageChip = ComposerAttachmentChip(
            id: "img-1",
            kind: .imageScreenshot,
            label: "photo-1.jpg",
            targetUri: "attachment://photo/1/photo-1.jpg",
            mimeType: "image/jpeg",
            byteSize: 4096,
            inlineBase64Data: "dGVzdA=="
        )
        store.composerDraftText = "first with images"
        store.composerAttachments = [imageChip]
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        await engine.waitForGatedSendEntry()
        XCTAssertTrue(store.hasInFlightSend(for: draftCid))

        // Queued follow-up must NOT flush prematurely while message 1 is still uploading.
        store.enqueueFollowUpMessage("queued while uploading")
        store.flushNextQueuedMessageIfIdle()
        XCTAssertEqual(store.queuedMessages.count, 1)
        store.queuedMessages.removeAll()

        // Even an explicit immediate follow-up (`bypassStreamingQueue: true`) must wait strictly behind message 1.
        store.composerDraftText = "second without images"
        store.composerAttachments = []
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true, deliveryStrategyOverride: .nextInvocation))

        // Yield to MainActor / executor; message 2 must NOT have entered engine.sendMessage yet.
        try? await Task.sleep(nanoseconds: 50_000_000)
        let callsBeforeRelease = await engine.sendCalls
        XCTAssertEqual(
            callsBeforeRelease.map(\.message),
            ["first with images"],
            "Fast text-only follow-up must not overtake an earlier in-flight image upload"
        )

        await engine.releaseGatedSend()
        for _ in 0..<Self.waitSteps {
            let calls = await engine.sendCalls
            if calls.count >= 2 && !store.hasInFlightSend(for: "srv-ios-fifo-1") {
                break
            }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let finalCalls = await engine.sendCalls
        XCTAssertEqual(finalCalls.map(\.message), ["first with images", "second without images"])
        XCTAssertEqual(finalCalls.first?.cascadeId, draftCid)
        XCTAssertEqual(
            finalCalls.last?.cascadeId,
            "srv-ios-fifo-1",
            "Message 2 must adopt the server UUID migrated by Message 1"
        )

        // When an earlier message is retrying in outbox, flushNextQueuedMessageIfIdle must stay blocked
        // even if summary status flips to .pending and isCascadeStreaming becomes false.
        store.activeCascadeId = "srv-ios-fifo-1"
        store.optimisticActiveUntilByCascadeId.removeValue(forKey: "srv-ios-fifo-1")
        if let idx = store.summaries.firstIndex(where: { $0.cascadeId == "srv-ios-fifo-1" }) {
            store.summaries[idx].status = .pending
        }
        store.markStepQueuedInOutbox(cascadeId: "srv-ios-fifo-1", stepIndex: 0)
        store.retryingOutboxByCascadeId["srv-ios-fifo-1"] = KmpOutboxRetryInfo(
            cascadeId: "srv-ios-fifo-1",
            stepIndex: 0,
            attemptCount: 1,
            maxAttempts: 4,
            nextRetryAt: Date().addingTimeInterval(5),
            isRetryingNow: false,
            lastErrorMessage: "Temporary 503"
        )
        store.enqueueFollowUpMessage("queued behind outbox retry")
        XCTAssertFalse(store.isCascadeStreaming)
        store.flushNextQueuedMessageIfIdle()
        XCTAssertEqual(
            store.queuedMessages.map(\.text),
            ["queued behind outbox retry"],
            "Queued follow-up must not leapfrog an outbox-retrying earlier message"
        )
    }

    @MainActor
    func testSwiftOutboxReplayPreservesSameCascadeHeadOfLineOrder() async throws {
        // Pure-Swift outbox replay: if entry 1 (with image) on cascade C fails transiently (503),
        // entry 2 (without image) on the SAME cascade C must NOT be replayed ahead of entry 1;
        // once host recovers, both replay strictly in FIFO order [entry 1, entry 2].
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                // Pass 1: entry 1 fails with transient 503 (queuedInOutbox = true with non-native outbox)
                KmpSendMessageResult(
                    resolvedCascadeId: "srv-swift-outbox-1",
                    dispatchedLive: false,
                    queuedInOutbox: true,
                    errorMessage: "Service Unavailable"
                ),
                // Pass 2: entry 1 succeeds, then entry 2 succeeds
                KmpSendMessageResult(
                    resolvedCascadeId: "srv-swift-outbox-1",
                    dispatchedLive: true,
                    queuedInOutbox: false
                ),
                KmpSendMessageResult(
                    resolvedCascadeId: "srv-swift-outbox-1",
                    dispatchedLive: true,
                    queuedInOutbox: false
                )
            ],
            supportsNativeDurableOutbox: false
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("swift-outbox-hol-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.outboxBackoffDelaysSecondsForTesting = [0.01, 0.01, 0.01]
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        await Task.yield()
        for _ in 0..<Self.waitSteps where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        store.outboxAutoReplayTask?.cancel()
        store.outboxAutoReplayTask = nil

        let entry1 = OutboxEntry(
            cascadeId: "srv-swift-outbox-1",
            kind: .userMessage,
            messageText: "first image outbox entry",
            attachments: [
                ComposerAttachmentChip(
                    id: "img-hol-1",
                    kind: .imageScreenshot,
                    label: "photo.jpg",
                    targetUri: "attachment://photo/hol/photo.jpg",
                    mimeType: "image/jpeg",
                    byteSize: 2048,
                    inlineBase64Data: "dGVzdA=="
                )
            ],
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            isOptimisticDraft: false,
            clientMessageId: "msg-hol-1",
            wasDispatchedOnline: false
        )
        let entry2 = OutboxEntry(
            cascadeId: "srv-swift-outbox-1",
            kind: .userMessage,
            messageText: "second text outbox entry",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            isOptimisticDraft: false,
            clientMessageId: "msg-hol-2",
            wasDispatchedOnline: false
        )
        await projection.enqueueOutbox(entry1)
        await projection.enqueueOutbox(entry2)

        // Pass 1: entry 1 fails transiently -> entry 2 MUST be skipped so it never leapfrogs entry 1.
        await store.replayPendingOutbox()
        let callsAfterPass1 = await engine.sendCalls
        XCTAssertEqual(
            callsAfterPass1.map(\.message),
            ["first image outbox entry"],
            "Pass 1 must stop same-cascade replay when entry 1 stays queued after transient failure"
        )
        let remainingAfterPass1 = await projection.loadPendingOutbox()
        XCTAssertEqual(remainingAfterPass1.count, 2)

        // Pass 2: entry 1 succeeds, then entry 2 succeeds in exact FIFO order.
        await store.replayPendingOutbox()
        let callsAfterPass2 = await engine.sendCalls
        XCTAssertEqual(
            callsAfterPass2.map(\.message),
            ["first image outbox entry", "first image outbox entry", "second text outbox entry"]
        )
        let remainingAfterPass2 = await projection.loadPendingOutbox()
        XCTAssertTrue(remainingAfterPass2.isEmpty)
    }

    @MainActor
    func testMidFlightTunnelSessionClosedDoesNotAutoQueueAndFailedDedupProbeRefusesDuplicateReplay() async throws {
        // 1. Mid-flight "tunnel session closed" must NOT silently auto-queue into 4x Outbox,
        //    while pre-execution "tunnel not found" may still queue.
        let tunnelClosedErr = AntigravityRPCError.httpError(
            statusCode: 400,
            body: #"[,[9,"tunnel session closed",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"#
        )
        let tunnelNotFoundErr = AntigravityRPCError.httpError(
            statusCode: 400,
            body: #"[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"#
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(tunnelClosedErr, isDeviceNetworkReachable: true),
            "Mid-flight tunnel session closed must not silently auto-queue into 4x background replay"
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueOptimisticDraftStartFailureInOutbox(tunnelClosedErr, isDeviceNetworkReachable: true)
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(tunnelNotFoundErr, isDeviceNetworkReachable: true)
        )

        // 2. When wasDispatchedOnline == true and forceSyncSteps throws 504, replayPendingOutbox
        //    MUST refuse to blindly re-send a duplicate, and retire with 0 sends once probe recovers.
        let cid = "srv-swift-failsafe-1"
        let deliveredStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .userInput,
            status: .done,
            createdAt: Date(),
            userInput: "already received on desktop"
        )
        let engine = DedupeTestKmpEngineDouble(
            forcedRemoteSteps: [deliveredStep],
            supportsNativeDurableOutbox: false
        )
        await engine.setShouldFailSyncSteps(true)

        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("dedup-failsafe-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.outboxBackoffDelaysSecondsForTesting = [60.0, 60.0, 60.0, 60.0]
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        await Task.yield()
        for _ in 0..<Self.waitSteps where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        store.outboxAutoReplayTask?.cancel()
        store.outboxAutoReplayTask = nil

        let entry = OutboxEntry(
            cascadeId: cid,
            kind: .userMessage,
            messageText: "already received on desktop",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            isOptimisticDraft: false,
            stepIndex: 1,
            clientMessageId: "msg-swift-failsafe-1",
            baselineMaxStepIndex: 0,
            wasDispatchedOnline: true
        )
        await projection.enqueueOutbox(entry)

        // Tick 1: probe throws 504 -> MUST NOT call sendMessage!
        await store.replayPendingOutbox()
        let callsAfterTick1 = await engine.sendCalls
        XCTAssertEqual(callsAfterTick1.count, 0, "Failed dedup probe on wasDispatchedOnline entry must NEVER blindly re-send a duplicate")
        let remainingAfterTick1 = await projection.loadPendingOutbox()
        XCTAssertEqual(remainingAfterTick1.count, 1)

        // Tick 2: probe recovers and sees step 1 -> retires outbox with 0 sendMessage calls!
        await engine.setShouldFailSyncSteps(false)
        await store.replayPendingOutbox()
        let callsAfterTick2 = await engine.sendCalls
        XCTAssertEqual(callsAfterTick2.count, 0, "Recovered probe seeing committed turn must retire outbox without sending duplicate")
        let remainingAfterTick2 = await projection.loadPendingOutbox()
        XCTAssertTrue(remainingAfterTick2.isEmpty)
    }

    @MainActor
    func testStopCancelsStuckInFlightSendClearsSendingRestoresDraftAndDoesNotUndoOnCancelError() async throws {
        let cid = "srv-ios-stop-stuck-1"
        let engine = DedupeTestKmpEngineDouble(
            supportsNativeDurableOutbox: true,
            gateSendContaining: "stuck with photo"
        )
        await engine.setCancelShouldFail(true)

        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("stop-stuck-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)

        store.summaries.insert(
            CascadeSummary(
                cascadeId: cid,
                title: "Stuck Send Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 1,
                currentStepIndex: 1,
                totalSteps: 1,
                updatedAt: Date(),
                statusSubtitle: "Done",
                isPinned: false,
                isArchived: false,
                isUnread: false,
                modelLabel: "Gemini",
                lastMessagePreview: "prev"
            ),
            at: 0
        )
        store.stepsByCascadeId[cid] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .plannerResponse,
                status: .done,
                createdAt: Date(),
                plannerResponse: PlannerResponsePayload(response: "Earlier reply")
            )
        ]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)

        let screenshot = ComposerAttachmentChip(
            id: "img-stop-1",
            kind: .imageScreenshot,
            label: "photo-1.jpg",
            targetUri: "attachment://photo/1/photo-1.jpg",
            mimeType: "image/jpeg",
            byteSize: 2048,
            inlineBase64Data: "dGVzdA=="
        )
        store.composerDraftText = "stuck with photo"
        store.composerAttachments = [screenshot]
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        await engine.waitForGatedSendEntry()
        XCTAssertTrue(store.isSendingActiveMessage)
        XCTAssertTrue(store.hasInFlightSend(for: cid))
        XCTAssertTrue(store.inFlightSendCascadeIds.contains(cid))

        // Queuing a follow-up while send #1 is still in flight must NOT bypass FIFO with WHEN_IDLE.
        store.enqueueFollowUpMessage("queued while stuck")
        try? await Task.sleep(nanoseconds: 50_000_000)
        let queueCalls = await engine.serverQueueSendCalls
        XCTAssertEqual(queueCalls, 0, "WHEN_IDLE server sync must not overtake an in-flight send")

        // Tap Stop while remote cancel returns 503: local Sending… must clear IMMEDIATELY and stay cleared.
        store.stopCascadeStreaming(cid)
        XCTAssertFalse(store.isSendingActiveMessage, "Stop must synchronously clear isSendingActiveMessage")
        XCTAssertFalse(store.hasInFlightSend(for: cid))
        XCTAssertFalse(store.inFlightSendCascadeIds.contains(cid))
        XCTAssertEqual(store.composerDraftText, "stuck with photo")
        XCTAssertEqual(store.composerAttachments.map(\.label), ["photo-1.jpg"])

        for _ in 0..<Self.waitSteps {
            if await engine.cancelCalls >= 1 { break }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        try? await Task.sleep(nanoseconds: 50_000_000)

        // Remote 503 must NOT undo the local stop or resurrect Sending… / error banner.
        XCTAssertFalse(store.isSendingActiveMessage)
        XCTAssertNil(store.lastFailedSendByCascadeId[cid])
        XCTAssertNil(store.stepLoadErrorText)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == cid })?.status, .cancelled)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 1, "Unconfirmed optimistic bubble must be removed on Stop")

        // Subsequent send must go through immediately without blocking behind the cancelled send.
        store.composerDraftText = "fresh message after stop"
        store.composerAttachments = []
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))
        for _ in 0..<Self.waitSteps {
            let calls = await engine.sendCalls
            if calls.count >= 2 && !store.hasInFlightSend(for: cid) { break }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let finalCalls = await engine.sendCalls
        XCTAssertEqual(finalCalls.map(\.message), ["stuck with photo", "fresh message after stop"])
        XCTAssertFalse(store.hasInFlightSend(for: cid))
    }
}
