import XCTest
@testable import AntigravityData

/// Removing an offline computer must stick, and a removal that fails must say so.
/// Kotlin twin: `OfflineHostRemovalTest.kt`.
@MainActor
final class OfflineHostRemovalTests: XCTestCase {
    private let online = RelayInstanceInfo(uuid: "uuid-online", name: "demo-mac", version: "2.42.0", status: .connected)
    private let offline = RelayInstanceInfo(uuid: "uuid-offline", name: "demo-pc", version: "2.42.0", status: .disconnected)

    private func host(_ instance: RelayInstanceInfo) -> RemoteHostInstance {
        RemoteHostInstance(
            instanceId: instance.uuid,
            hostname: instance.name,
            version: instance.version,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instance.uuid)")!,
            isOnline: instance.status.isReachable
        )
    }

    /// A store connected to `demo-mac`, whose `DeleteInstance` answers with `deleteStatus`.
    private func makeStore(
        deleteStatus: Int = 200,
        kmpEngine: (any AntigravityKmpEnginePort)? = nil
    ) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: kmpEngine)
        store.actionFeedbackAutoDismissEnabled = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = host(online)
        store.hosts = [host(online), host(offline)]
        store.availableRelayInstances = [online, offline]
        store.rpcClient = AntigravityRPCClient(
            host: host(online),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            authUser: "0",
            resolvedInstanceUuid: online.uuid,
            relayApiKey: "AI" + "zaSyTESTHOSTREMOVAL0000000000000000",
            urlSession: DeleteInstanceMockURLProtocol.session(status: deleteStatus)
        )
        return store
    }

    private func lists(_ store: AntigravitySessionStore, _ id: String) -> Bool {
        store.availableRelayInstances.contains { $0.uuid == id } || store.hosts.contains { $0.instanceId == id }
    }

    func testListRequestedBeforeTheRemovalDoesNotBringTheComputerBack() async {
        let store = makeStore()

        let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)
        store.syncRelayInstancesToHosts([online, offline])

        XCTAssertTrue(removed)
        XCTAssertFalse(lists(store, offline.uuid))
        XCTAssertTrue(lists(store, online.uuid))
    }

    func testConnectingWithAnOldListDoesNotBringTheComputerBack() async {
        let store = makeStore()

        let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)
        store.applySwiftRelayResolvedProgress(
            selected: online,
            allInstances: [online, offline],
            matchedAuthUser: "0",
            originPrefix: "https://antigravity.google.com"
        )

        XCTAssertTrue(removed)
        XCTAssertFalse(lists(store, offline.uuid))
    }

    func testEngineSnapshotWithAnOldListDoesNotBringTheComputerBack() async {
        for isConnecting in [true, false] {
            let store = makeStore()
            let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)

            store.isConnectingToBackend = isConnecting
            store.applyKmpConnectionStateSnapshot(KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: true,
                isCloudOnline: true,
                isConnecting: isConnecting,
                activeHostInstanceId: online.uuid,
                activeHostName: online.name,
                activeHostIsOnline: true,
                isCloudRelay: true,
                availableRelayInstances: [online, offline]
            ))

            XCTAssertTrue(removed)
            XCTAssertFalse(lists(store, offline.uuid), "isConnecting: \(isConnecting)")
        }
    }

    func testProbeOfTheRemovedComputerDoesNotSelectItAgain() async {
        let engine = RemovalMockKmpEngine()
        let store = makeStore(kmpEngine: engine)
        store.activeHost = host(offline)
        store.isLiveBackendConnected = false
        let (online, offline) = (online, offline)
        engine.probe = { @MainActor in
            let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)
            XCTAssertTrue(removed)
            return HostReachabilityProbeResult(
                latencyMs: 12,
                availableRelayInstances: [online, offline],
                activeRelayInstance: offline,
                isSelectedHostOnline: false,
                isCloudReachable: true
            )
        }

        await store.refreshAvailableRelayHosts(verifyEndToEnd: true)

        XCTAssertFalse(lists(store, offline.uuid))
        XCTAssertEqual(store.activeHost.instanceId, online.uuid)
        XCTAssertTrue(store.activeHost.isOnline, "The answer was about the removed computer")
    }

    func testConnectionThatFailsDoesNotReturnToTheRemovedComputer() async throws {
        let store = makeStore()
        let client = try XCTUnwrap(store.rpcClient)

        let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)
        await store.applyOfflinePairedSession(
            host: host(offline),
            client: client,
            errorText: "Cloud Relay error (500)",
            statusText: "Offline"
        )

        XCTAssertTrue(removed)
        XCTAssertFalse(lists(store, offline.uuid))
        XCTAssertEqual(store.activeHost.instanceId, online.uuid)
    }

    /// The removal dialog promises this.
    func testRemovedComputerReturnsWhenRemoteControlIsTurnedBackOn() async {
        let store = makeStore()
        _ = await store.deleteOfflineHost(instanceUuid: offline.uuid)

        store.syncRelayInstancesToHosts([online, offline.withStatus(.connected)])
        XCTAssertTrue(lists(store, offline.uuid))

        store.syncRelayInstancesToHosts([online, offline])
        XCTAssertTrue(lists(store, offline.uuid), "It is a normal offline computer again")
    }

    func testFailedRemovalSaysWhyWithoutReportingAConnectionProblem() async {
        let store = makeStore(deleteStatus: 500)

        let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)

        XCTAssertFalse(removed)
        XCTAssertEqual(store.currentActionFeedback?.tone, .error)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn't remove demo-pc · Google returned an error (500)")
        XCTAssertEqual(store.currentActionFeedback?.textZh, "移除 demo-pc 失败 · Google 服务返回错误（500）")
        XCTAssertNotNil(store.currentActionFeedback?.action)
        XCTAssertNil(store.connectionErrorText, "The connection itself is fine")
        XCTAssertTrue(lists(store, offline.uuid))
    }

    func testExpiredSignInAsksForSignInInsteadOfRetry() async {
        let store = makeStore(deleteStatus: 401)

        let removed = await store.deleteOfflineHost(instanceUuid: offline.uuid)

        XCTAssertFalse(removed)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn't remove demo-pc · Google sign-in expired")
        XCTAssertNil(store.currentActionFeedback?.action)
        XCTAssertTrue(store.isCloudReauthRequired)
    }

    func testComputerThatCameOnlineMeanwhileIsKeptAndExplained() async {
        let store = makeStore()

        let removed = await store.deleteOfflineHost(instanceUuid: online.uuid)

        XCTAssertFalse(removed)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn't remove demo-mac · Turn off Remote Control on it first")
        XCTAssertNil(store.currentActionFeedback?.action)
    }
}

/// Answers every request with the status carried in the session's headers, so tests share no state.
private final class DeleteInstanceMockURLProtocol: URLProtocol {
    private static let statusHeader = "X-Mock-Status"

    static func session(status: Int) -> URLSession {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DeleteInstanceMockURLProtocol.self]
        config.httpAdditionalHeaders = [statusHeader: String(status)]
        return URLSession(configuration: config)
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url,
              let status = request.value(forHTTPHeaderField: Self.statusHeader).flatMap(Int.init),
              let response = HTTPURLResponse(
                  url: url, statusCode: status, httpVersion: nil,
                  headerFields: ["Content-Type": "application/json"]
              ) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data("[]".utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

/// Removal succeeds; `probe` lets a test act while a reachability probe is running.
private final class RemovalMockKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
    var probe: (@Sendable () async -> HostReachabilityProbeResult)?
    var engineName: String { "mock-removal-kmp" }

    func deleteRelayInstance(instanceUuid: String) async throws {}
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        guard let probe else { throw AntigravityRPCError.invalidEndpoint }
        return await probe()
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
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
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
