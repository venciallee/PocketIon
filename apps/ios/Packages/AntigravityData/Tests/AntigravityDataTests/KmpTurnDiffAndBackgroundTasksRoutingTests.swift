import Foundation
import XCTest
@testable import AntigravityData

/// Verifies that iOS routes `GetTurnDiff` (live diffs, turn changes summary, scoped turn diffs)
/// and `ListBackgroundTasks` through `AntigravityKmpEnginePort` under the strict
/// `KmpRpcFallbackReason` rule (Swift fallback ONLY on `.capabilityUnsupported`).
@MainActor
final class KmpTurnDiffAndBackgroundTasksRoutingTests: XCTestCase {

    // MARK: - Hand-written Engine Port Double & Counting Swift Transport

    private final class RoutingKmpEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
        let engineName: String = "RoutingTestDouble"
        var hasActiveBackendClient: Bool = true
        var supportsNativeTurnDiff: Bool
        var supportsNativeBackgroundTaskList: Bool

        private let lock = NSLock()
        private(set) var turnChangesCalls: [(cascadeId: String, stepIndex: Int, instanceUuid: String?, isCloud: Bool)] = []
        private(set) var turnDiffCalls: [(cascadeId: String, turnNumber: Int?, compareMode: DiffCompareMode, instanceUuid: String?, stepIndex: Int?, isCloud: Bool, fileUris: [String])] = []
        private(set) var listRunningTasksCalls: [(conversationId: String, instanceUuid: String?)] = []

        var turnChangesHandler: (@Sendable (String, Int) async throws -> TurnChangesSummary)?
        var turnDiffHandler: (@Sendable (String, Int?, [String]) async throws -> [FilePatchDiff])?
        var listRunningTasksHandler: (@Sendable (String, String?) async throws -> [BackgroundTaskItem])?

        init(
            supportsNativeTurnDiff: Bool = true,
            supportsNativeBackgroundTaskList: Bool = true
        ) {
            self.supportsNativeTurnDiff = supportsNativeTurnDiff
            self.supportsNativeBackgroundTaskList = supportsNativeBackgroundTaskList
        }

        func getTurnChanges(
            cascadeId: String,
            stepIndex: Int,
            instanceUuidOverride: String?,
            isCloudHint: Bool
        ) async throws -> TurnChangesSummary {
            let handler = lock.withLock { () -> (@Sendable (String, Int) async throws -> TurnChangesSummary)? in
                turnChangesCalls.append((cascadeId, stepIndex, instanceUuidOverride, isCloudHint))
                return turnChangesHandler
            }
            if let handler {
                return try await handler(cascadeId, stepIndex)
            }
            return TurnChangesSummary(cascadeId: cascadeId, requestStepIndex: stepIndex)
        }

        func getTurnDiff(
            cascadeId: String,
            turnNumber: Int?,
            compareMode: DiffCompareMode,
            instanceUuidOverride: String?,
            stepIndex: Int?,
            isCloudHint: Bool,
            fileUris: [String]
        ) async throws -> [FilePatchDiff] {
            let handler = lock.withLock { () -> (@Sendable (String, Int?, [String]) async throws -> [FilePatchDiff])? in
                turnDiffCalls.append((cascadeId, turnNumber, compareMode, instanceUuidOverride, stepIndex, isCloudHint, fileUris))
                return turnDiffHandler
            }
            if let handler {
                return try await handler(cascadeId, stepIndex, fileUris)
            }
            return []
        }

        func listRunningTasks(
            conversationId: String,
            instanceUuid: String?
        ) async throws -> [BackgroundTaskItem] {
            let handler = lock.withLock { () -> (@Sendable (String, String?) async throws -> [BackgroundTaskItem])? in
                listRunningTasksCalls.append((conversationId, instanceUuid))
                return listRunningTasksHandler
            }
            if let handler {
                return try await handler(conversationId, instanceUuid)
            }
            return []
        }

        // Unused required protocol stubs
        func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
            throw AntigravityRPCError.invalidEndpoint
        }
        func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
            throw AntigravityRPCError.invalidEndpoint
        }
        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            throw AntigravityRPCError.invalidEndpoint
        }
        func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
            KmpFederatedSyncResult(workspaces: [], summaries: [])
        }
        func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
        func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
        func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
            KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false)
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

    private final class SwiftTransportBox: @unchecked Sendable {
        private let lock = NSLock()
        private var methods: [String] = []
        private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?

        func reset(handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? = nil) {
            lock.withLock {
                methods.removeAll()
                self.handler = handler
            }
        }

        func record(method: String) {
            lock.withLock { methods.append(method) }
        }

        func recordedMethods() -> [String] {
            lock.withLock { methods }
        }

        func currentHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.withLock { handler }
        }
    }

    private final class RoutingMockURLProtocol: URLProtocol {
        static let box = SwiftTransportBox()

        override class func canInit(with request: URLRequest) -> Bool { true }
        override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

        override func startLoading() {
            let method = request.url?.lastPathComponent ?? ""
            Self.box.record(method: method)
            guard let handler = Self.box.currentHandler() else {
                let url = request.url ?? URL(string: "http://127.0.0.1:18991")!
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "application/json"]
                )!
                client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
                client?.urlProtocol(self, didLoad: Data("{}".utf8))
                client?.urlProtocolDidFinishLoading(self)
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
    }

    // MARK: - Helpers

    private let testCascadeId = "cas-kmp-route"
    private let testHostUuid = "host-uuid-1"

    override func tearDown() async throws {
        RoutingMockURLProtocol.box.reset()
    }

    private func makeStore(
        engine: (any AntigravityKmpEnginePort)? = nil,
        attachSwiftClient: Bool = true
    ) -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: testHostUuid,
            hostname: "MacBook Pro",
            version: "v2.38.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18991")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        if attachSwiftClient {
            let config = URLSessionConfiguration.ephemeral
            config.protocolClasses = [RoutingMockURLProtocol.self]
            store.rpcClient = AntigravityRPCClient(
                host: host,
                csrfToken: "test-csrf",
                urlSession: URLSession(configuration: config)
            )
        }
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        let summary = CascadeSummary(
            cascadeId: testCascadeId,
            title: "Test Chat",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/workspace/sample-svc",
            branchName: "main",
            status: .inProgress,
            stepCount: 6,
            currentStepIndex: 6,
            totalSteps: 6,
            updatedAt: Date(),
            statusSubtitle: "Running",
            isPinned: false,
            isArchived: false,
            isUnread: false,
            modelLabel: "Gemini",
            lastMessagePreview: "hi",
            isCloud: false,
            originInstanceUuid: testHostUuid
        )
        store.summaries = [summary]
        store.activeCascadeId = testCascadeId
        return store
    }

    private nonisolated static func makeSampleDiff(
        path: String = "file:///workspace/Sources/App.swift",
        additions: Int = 3
    ) -> FilePatchDiff {
        FilePatchDiff(
            turnNumber: 1,
            filePath: path,
            additions: additions,
            deletions: 1,
            hunkHeader: "@@ -1,1 +1,3 @@",
            statusLetter: .modified,
            compareScope: .turn,
            lines: [DiffLine(id: 0, kind: .addition, oldLineNumber: nil, newLineNumber: 1, text: "let x = 1")]
        )
    }

    private func makeTurnScope(focusUri: String? = "file:///workspace/Sources/Focus.swift") -> TurnDiffReviewScope {
        let summary = TurnChangesSummary(
            cascadeId: testCascadeId,
            requestStepIndex: 4,
            turnStartIndex: 4,
            files: [
                TurnChangeFileSummary(uri: "file:///workspace/Sources/Focus.swift", additions: 2, deletions: 0),
                TurnChangeFileSummary(uri: "file:///workspace/Sources/Other.swift", additions: 5, deletions: 1),
            ]
        )
        return TurnDiffReviewScope(
            cascadeId: testCascadeId,
            summary: summary,
            initialFocusFileUri: focusUri
        )
    }

    private func defaultSwiftPayloadHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data)) {
        let cid = testCascadeId
        return { request in
            let url = request.url ?? URL(string: "http://127.0.0.1:18991")!
            let method = url.lastPathComponent
            let body: String
            switch method {
            case "GetTrajectoryFileDiffs":
                body = """
                {
                  "diffs": [
                    {
                      "uri": "file:///workspace/Sources/SwiftFallback.swift",
                      "originalContent": "a\\n",
                      "modifiedContent": "b\\n"
                    }
                  ]
                }
                """
            case "GetTurnDiff":
                body = """
                {
                  "turnStartIndex": 4,
                  "fileDiffs": {
                    "file:///workspace/Sources/SwiftFallback.swift": {
                      "additions": 4,
                      "deletions": 1,
                      "originalContents": "old\\n",
                      "modifiedContents": "new\\n",
                      "isArtifactFile": false
                    }
                  }
                }
                """
            case "ListBackgroundTasks":
                body = """
                {
                  "tasks": [
                    {
                      "conversationId": "\(cid)",
                      "task": {"taskId": "swift-task-1", "toolSummary": "Swift fallback task"}
                    }
                  ]
                }
                """
            default:
                body = "{}"
            }
            let resp = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: nil,
                headerFields: ["Content-Type": "application/json"]
            )!
            return (resp, Data(body.utf8))
        }
    }

    // MARK: - 1. Flag On -> All 5 Call Sites Use Port, Zero Swift Transport Requests

    func testFlagOnRoutesAllFiveCallSitesThroughPortWithZeroSwiftRequests() async throws {
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.turnDiffHandler = { _, _, fileUris in
            if let focus = fileUris.first {
                return [Self.makeSampleDiff(path: focus, additions: 2)]
            }
            return [
                Self.makeSampleDiff(path: "file:///workspace/Sources/Focus.swift", additions: 2),
                Self.makeSampleDiff(path: "file:///workspace/Sources/Other.swift", additions: 5),
            ]
        }
        engine.turnChangesHandler = { cid, step in
            TurnChangesSummary(
                cascadeId: cid,
                requestStepIndex: step,
                turnStartIndex: step,
                files: [TurnChangeFileSummary(uri: "file:///workspace/Sources/Summary.swift", additions: 9, deletions: 1)]
            )
        }
        engine.listRunningTasksHandler = { _, _ in
            [BackgroundTaskItem(id: "kmp-task-1", title: "Build project", commandSummary: "", status: .inProgress, elapsedLabel: "running", canCancel: false)]
        }

        let store = makeStore(engine: engine, attachSwiftClient: true)

        // Call site 1: loadLiveArtifactsAndDiffs (getTurnDiff)
        await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
        XCTAssertEqual(store.activeTurnDiffs.count, 2)
        XCTAssertNil(store.turnDiffLoadFailure)

        // Call site 2: startTurnChangesQueueIfNeeded (getTurnChanges)
        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        await store.turnChangesQueueTask?.value
        XCTAssertEqual(store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.fileCount, 1)
        XCTAssertEqual(store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.files.first?.uri, "file:///workspace/Sources/Summary.swift")

        // Call sites 3 & 4: loadScopedTurnDiff Stage 1 (fileUris: [focusUri]) and Stage 2 (fileUris: [])
        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
        let scoped = store.scopedTurnDiffState(for: scope)
        XCTAssertTrue(scoped.loadedFullTurn)
        XCTAssertEqual(scoped.diffs.count, 2)
        XCTAssertNil(scoped.failure)

        // Call site 5: listRunningTasks()
        let tasks = try await store.listRunningTasks()
        XCTAssertEqual(tasks.map(\.id), ["kmp-task-1"])
        XCTAssertEqual(tasks.first?.canCancel, false)

        // Verify all 5 port calls occurred and Swift transport saw zero requests.
        XCTAssertEqual(engine.turnChangesCalls.count, 1)
        XCTAssertEqual(engine.turnDiffCalls.count, 3)
        XCTAssertEqual(engine.turnDiffCalls[0].fileUris, [])
        XCTAssertEqual(engine.turnDiffCalls[1].fileUris, ["file:///workspace/Sources/Focus.swift"])
        XCTAssertEqual(engine.turnDiffCalls[2].fileUris, [])
        XCTAssertEqual(engine.listRunningTasksCalls.count, 1)
        XCTAssertTrue(RoutingMockURLProtocol.box.recordedMethods().isEmpty, "Swift transport must see no requests when KMP handles all five call sites")
    }

    // MARK: - 2. Empty List From Port Is Valid -> No Swift Fallback

    func testEmptyResultFromPortIsValidAndNeverFallsBackToSwift() async throws {
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.turnDiffHandler = { _, _, _ in [] }
        engine.turnChangesHandler = { cid, step in TurnChangesSummary(cascadeId: cid, requestStepIndex: step, files: []) }
        engine.listRunningTasksHandler = { _, _ in [] }

        let store = makeStore(engine: engine, attachSwiftClient: true)

        await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
        XCTAssertTrue(store.activeTurnDiffs.isEmpty)
        XCTAssertNil(store.turnDiffLoadFailure)

        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        await store.turnChangesQueueTask?.value
        XCTAssertEqual(store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.files, [])

        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
        let scoped = store.scopedTurnDiffState(for: scope)
        XCTAssertTrue(scoped.loadedFullTurn)
        XCTAssertTrue(scoped.diffs.isEmpty)
        XCTAssertNil(scoped.failure)

        let tasks = try await store.listRunningTasks()
        XCTAssertTrue(tasks.isEmpty)

        XCTAssertTrue(RoutingMockURLProtocol.box.recordedMethods().isEmpty, "Empty results must not trigger Swift fallback")
    }

    // MARK: - 3. Transient Port Error (Including CIRCUIT_OPEN) -> Failure State, Zero Swift Fallback

    func testTransientPortErrorSurfacesFailureWithZeroSwiftFallback() async {
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let circuitOpen = AntigravityRPCError.httpError(
            statusCode: 503,
            body: "CIRCUIT_OPEN: target host circuit breaker is open [GetTurnDiff]"
        )
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.turnDiffHandler = { _, _, _ in throw circuitOpen }
        engine.turnChangesHandler = { _, _ in throw circuitOpen }
        engine.listRunningTasksHandler = { _, _ in
            throw AntigravityRPCError.httpError(
                statusCode: 503,
                body: "CIRCUIT_OPEN: target host circuit breaker is open [ListBackgroundTasks]"
            )
        }

        let store = makeStore(engine: engine, attachSwiftClient: true)

        // Call site 1: loadLiveArtifactsAndDiffs
        await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
        XCTAssertEqual(store.turnDiffLoadFailure?.kind, .other)
        XCTAssertEqual(store.turnDiffLoadFailure?.detail, "MacBook Pro can’t be reached right now")
        XCTAssertEqual(store.turnDiffLoadFailure?.listFailure?.kind, .noAnswer)

        // Call site 2: requestTurnChangesSummary -> stored as .failed
        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        await store.turnChangesQueueTask?.value
        let key = TurnChangesKey(
            scopeKey: store.turnChangesScopeKey(for: testCascadeId),
            cascadeId: testCascadeId,
            stepIndex: 4
        )
        if case .failed = store.turnChangesSummaries[key] {
            // Expected
        } else {
            XCTFail("Expected .failed turn changes entry on transient KMP error")
        }

        // Call sites 3 & 4: loadScopedTurnDiff
        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
        let scoped = store.scopedTurnDiffState(for: scope)
        XCTAssertFalse(scoped.isLoading)
        XCTAssertEqual(scoped.failure?.kind, .other)
        XCTAssertEqual(scoped.failure?.detail, "MacBook Pro can’t be reached right now")
        XCTAssertEqual(scoped.failure?.listFailure?.kind, .noAnswer)

        // Call site 5: listRunningTasks() rethrows transient error for SheetListFailure.from
        do {
            _ = try await store.listRunningTasks()
            XCTFail("Expected CIRCUIT_OPEN error to be rethrown")
        } catch {
            XCTAssertEqual(SheetListFailure.from(error, channel: .directHost)?.kind, .noAnswer)
        }

        XCTAssertTrue(RoutingMockURLProtocol.box.recordedMethods().isEmpty, "Transient KMP errors must never fall back to Swift RPC")
    }

    // MARK: - 4. Capability Unsupported -> Falls Back to Swift Once

    func testCapabilityUnsupportedErrorFallsBackToSwiftOncePerCallSite() async throws {
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let unimplemented = AntigravityRPCError.httpError(
            statusCode: 501,
            body: #"{"code":"unimplemented","message":"method not implemented"}"#
        )
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.turnDiffHandler = { _, _, _ in throw unimplemented }
        engine.turnChangesHandler = { _, _ in throw unimplemented }
        engine.listRunningTasksHandler = { _, _ in throw unimplemented }

        let store = makeStore(engine: engine, attachSwiftClient: true)

        // Call site 1: loadLiveArtifactsAndDiffs -> falls back to Swift once
        await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
        XCTAssertEqual(store.activeTurnDiffs.first?.filePath, "file:///workspace/Sources/SwiftFallback.swift")
        XCTAssertEqual(RoutingMockURLProtocol.box.recordedMethods(), ["GetTrajectoryFileDiffs"])

        // Call site 2: startTurnChangesQueueIfNeeded -> falls back to Swift once
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        await store.turnChangesQueueTask?.value
        XCTAssertEqual(store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.files.first?.uri, "file:///workspace/Sources/SwiftFallback.swift")
        XCTAssertEqual(RoutingMockURLProtocol.box.recordedMethods(), ["GetTurnDiff"])

        // Call sites 3 & 4: loadScopedTurnDiff -> falls back to Swift once per stage
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
        XCTAssertTrue(store.scopedTurnDiffState(for: scope).loadedFullTurn)
        XCTAssertEqual(store.scopedTurnDiffState(for: scope).diffs.first?.filePath, "file:///workspace/Sources/SwiftFallback.swift")
        XCTAssertEqual(RoutingMockURLProtocol.box.recordedMethods(), ["GetTurnDiff", "GetTurnDiff"])

        // Call site 5: listRunningTasks() -> falls back to Swift once
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let tasks = try await store.listRunningTasks()
        XCTAssertEqual(tasks.map(\.id), ["swift-task-1"])
        XCTAssertEqual(RoutingMockURLProtocol.box.recordedMethods(), ["ListBackgroundTasks"])
    }

    // MARK: - 5. No Engine or Flag Off -> Swift Path Used Unchanged

    func testNoEngineAndFlagOffUseSwiftPathWithoutTouchingPort() async throws {
        for attachFlagOffEngine in [false, true] {
            RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
            let engine: RoutingKmpEngineDouble? = attachFlagOffEngine
                ? RoutingKmpEngineDouble(supportsNativeTurnDiff: false, supportsNativeBackgroundTaskList: false)
                : nil
            let store = makeStore(engine: engine, attachSwiftClient: true)

            await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
            XCTAssertEqual(store.activeTurnDiffs.first?.filePath, "file:///workspace/Sources/SwiftFallback.swift")

            store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
            await store.turnChangesQueueTask?.value
            XCTAssertEqual(store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.files.first?.uri, "file:///workspace/Sources/SwiftFallback.swift")

            let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
            await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
            XCTAssertEqual(store.scopedTurnDiffState(for: scope).diffs.first?.filePath, "file:///workspace/Sources/SwiftFallback.swift")

            let tasks = try await store.listRunningTasks()
            XCTAssertEqual(tasks.map(\.id), ["swift-task-1"])

            if let engine {
                XCTAssertTrue(engine.turnChangesCalls.isEmpty, "Flag-off engine must never be called for getTurnChanges")
                XCTAssertTrue(engine.turnDiffCalls.isEmpty, "Flag-off engine must never be called for getTurnDiff")
                XCTAssertTrue(engine.listRunningTasksCalls.isEmpty, "Flag-off engine must never be called for listRunningTasks")
            }
            XCTAssertEqual(
                RoutingMockURLProtocol.box.recordedMethods(),
                ["GetTrajectoryFileDiffs", "GetTurnDiff", "GetTurnDiff", "GetTurnDiff", "ListBackgroundTasks"]
            )
        }
    }

    // MARK: - 6. Nil Swift Client Works When Engine Supports Native Path

    func testNilSwiftClientWorksForBackgroundTasksAndTurnDiffWhenEngineSupportsThem() async throws {
        let expectedCid = testCascadeId
        let expectedHostUuid = testHostUuid
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.listRunningTasksHandler = { cid, uuid in
            XCTAssertEqual(cid, expectedCid)
            XCTAssertEqual(uuid, expectedHostUuid)
            return [BackgroundTaskItem(id: "nil-client-task", title: "Running via KMP", commandSummary: "", status: .inProgress, elapsedLabel: "running", canCancel: false)]
        }
        engine.turnDiffHandler = { _, _, _ in
            [Self.makeSampleDiff(path: "file:///workspace/Sources/KmpOnly.swift", additions: 7)]
        }
        engine.turnChangesHandler = { cid, step in
            TurnChangesSummary(
                cascadeId: cid,
                requestStepIndex: step,
                turnStartIndex: step,
                files: [TurnChangeFileSummary(uri: "file:///workspace/Sources/KmpOnly.swift", additions: 7, deletions: 0)]
            )
        }

        let store = makeStore(engine: engine, attachSwiftClient: false)
        XCTAssertNil(store.rpcClient)

        let tasks = try await store.listRunningTasks()
        XCTAssertEqual(tasks.map(\.id), ["nil-client-task"])

        await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
        XCTAssertEqual(store.activeTurnDiffs.first?.filePath, "file:///workspace/Sources/KmpOnly.swift")
        XCTAssertNil(store.turnDiffLoadFailure)

        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        await store.turnChangesQueueTask?.value
        XCTAssertEqual(store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.files.first?.uri, "file:///workspace/Sources/KmpOnly.swift")

        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/KmpOnly.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
        XCTAssertEqual(store.scopedTurnDiffState(for: scope).diffs.first?.filePath, "file:///workspace/Sources/KmpOnly.swift")
    }

    func testListRunningTasksDropsStaleEngineAnswerWhenConversationChangesInFlight() async throws {
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        let store = makeStore(engine: engine, attachSwiftClient: false)
        engine.listRunningTasksHandler = { _, _ in
            await MainActor.run {
                store.activeCascadeId = "cas-switched"
            }
            return [BackgroundTaskItem(id: "stale-task", title: "Old chat task", commandSummary: "", status: .inProgress, elapsedLabel: "running", canCancel: false)]
        }

        let tasks = try await store.listRunningTasks()
        XCTAssertTrue(tasks.isEmpty, "Stale engine result must be discarded when active conversation changes mid-flight")
    }

    // MARK: - 7. Attached Engine Without Active Client Routes Directly to Swift

    func testAttachedEngineWithoutActiveClientRoutesToSwiftClientWithoutCallingEngine() async throws {
        RoutingMockURLProtocol.box.reset(handler: defaultSwiftPayloadHandler())
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.hasActiveBackendClient = false
        engine.turnDiffHandler = { _, _, _ in
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Host not connected.")
        }
        engine.turnChangesHandler = { _, _ in
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Host not connected.")
        }
        engine.listRunningTasksHandler = { _, _ in
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Host not connected.")
        }

        let store = makeStore(engine: engine, attachSwiftClient: true)

        await store.loadLiveArtifactsAndDiffs(includeArtifacts: false, forceRefresh: true)
        XCTAssertEqual(store.activeTurnDiffs.first?.filePath, "file:///workspace/Sources/SwiftFallback.swift")
        XCTAssertNil(store.turnDiffLoadFailure)

        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        await store.turnChangesQueueTask?.value
        XCTAssertEqual(
            store.turnChangesSummary(for: testCascadeId, stepIndex: 4)?.files.first?.uri,
            "file:///workspace/Sources/SwiftFallback.swift"
        )

        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)
        XCTAssertTrue(store.scopedTurnDiffState(for: scope).loadedFullTurn)
        XCTAssertEqual(
            store.scopedTurnDiffState(for: scope).diffs.first?.filePath,
            "file:///workspace/Sources/SwiftFallback.swift"
        )
        XCTAssertNil(store.scopedTurnDiffState(for: scope).failure)

        let tasks = try await store.listRunningTasks()
        XCTAssertEqual(tasks.map(\.id), ["swift-task-1"])

        XCTAssertTrue(engine.turnChangesCalls.isEmpty, "Engine without active client must not be called for getTurnChanges")
        XCTAssertTrue(engine.turnDiffCalls.isEmpty, "Engine without active client must not be called for getTurnDiff")
        XCTAssertTrue(engine.listRunningTasksCalls.isEmpty, "Engine without active client must not be called for listRunningTasks")
        XCTAssertEqual(
            RoutingMockURLProtocol.box.recordedMethods(),
            ["GetTrajectoryFileDiffs", "GetTurnDiff", "GetTurnDiff", "GetTurnDiff", "ListBackgroundTasks"]
        )
    }

    // MARK: - 8. Scoped Diff Stage 1 Stops on Non-Capability Error & Continues Only on Capability Error

    func testScopedDiffStage1TransientAuthAndCancelDoNotAskStage2() async {
        for failureCase in [
            ("timeout", URLError(.timedOut) as Error),
            ("auth", AntigravityRPCError.unauthorized("expired") as Error),
            ("offline", AntigravityRPCError.httpError(statusCode: 503, body: "Selected Antigravity Desktop host is offline") as Error),
            ("cancel", CancellationError() as Error),
        ] {
            let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
            let errToThrow = failureCase.1
            engine.turnDiffHandler = { _, _, _ in throw errToThrow }

            let store = makeStore(engine: engine, attachSwiftClient: false)
            let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
            await store.loadScopedTurnDiff(for: scope, forceRefresh: true)

            XCTAssertEqual(
                engine.turnDiffCalls.count,
                1,
                "Stage 1 \(failureCase.0) must stop after 1 request without calling Stage 2"
            )
            XCTAssertEqual(engine.turnDiffCalls.first?.fileUris, ["file:///workspace/Sources/Focus.swift"])
            let state = store.scopedTurnDiffState(for: scope)
            XCTAssertFalse(state.isLoading)
            XCTAssertFalse(state.loadedFullTurn)
            if errToThrow is CancellationError {
                XCTAssertNil(state.failure)
            } else {
                XCTAssertNotNil(state.failure, "Stage 1 \(failureCase.0) must surface failure state")
            }
        }
    }

    func testScopedDiffStage1ContinuesToStage2WhenFileFilterIsUnsupported() async {
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.turnDiffHandler = { _, _, fileUris in
            if !fileUris.isEmpty {
                throw AntigravityRPCError.httpError(
                    statusCode: 400,
                    body: #"{"code":"invalid_argument","message":"unknown field \"fileUris\""}"#
                )
            }
            return [
                Self.makeSampleDiff(path: "file:///workspace/Sources/Focus.swift", additions: 2),
                Self.makeSampleDiff(path: "file:///workspace/Sources/Other.swift", additions: 5),
            ]
        }

        let store = makeStore(engine: engine, attachSwiftClient: false)
        let scope = makeTurnScope(focusUri: "file:///workspace/Sources/Focus.swift")
        await store.loadScopedTurnDiff(for: scope, forceRefresh: true)

        XCTAssertEqual(engine.turnDiffCalls.count, 2)
        XCTAssertEqual(engine.turnDiffCalls[0].fileUris, ["file:///workspace/Sources/Focus.swift"])
        XCTAssertEqual(engine.turnDiffCalls[1].fileUris, [])
        let state = store.scopedTurnDiffState(for: scope)
        XCTAssertTrue(state.loadedFullTurn)
        XCTAssertEqual(state.diffs.count, 2)
        XCTAssertNil(state.failure)
    }

    // MARK: - 9. Turn-Changes Queue Does Not Stall on Kotlin-Side CancellationError

    func testTurnChangesQueueContinuesDrainingAfterKotlinSideCancellationError() async {
        let engine = RoutingKmpEngineDouble(supportsNativeTurnDiff: true, supportsNativeBackgroundTaskList: true)
        engine.turnChangesHandler = { cid, step in
            if step == 4 {
                throw CancellationError()
            }
            return TurnChangesSummary(
                cascadeId: cid,
                requestStepIndex: step,
                turnStartIndex: step,
                files: [TurnChangeFileSummary(uri: "file:///workspace/Sources/Turn8.swift", additions: 6, deletions: 1)]
            )
        }

        let store = makeStore(engine: engine, attachSwiftClient: false)
        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 4)
        store.requestTurnChangesSummary(cascadeId: testCascadeId, stepIndex: 8)
        await store.turnChangesQueueTask?.value

        let scopeKey = store.turnChangesScopeKey(for: testCascadeId)
        let key4 = TurnChangesKey(scopeKey: scopeKey, cascadeId: testCascadeId, stepIndex: 4)
        if case .failed = store.turnChangesSummaries[key4] {
            // Expected: non-task CancellationError marks that item failed and continues draining.
        } else {
            XCTFail("Expected step 4 to be marked .failed after engine-side CancellationError")
        }
        XCTAssertEqual(
            store.turnChangesSummary(for: testCascadeId, stepIndex: 8)?.files.first?.uri,
            "file:///workspace/Sources/Turn8.swift",
            "Queue must continue draining step 8 after step 4 threw CancellationError"
        )
        XCTAssertEqual(engine.turnChangesCalls.map(\.stepIndex), [4, 8])
    }
}
