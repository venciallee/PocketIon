import Foundation
import XCTest
@testable import AntigravityData

private final class ReauthRelayMockURLProtocol: URLProtocol {
    final class HandlerBox: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

        func set(_ next: ((URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock()
            handler = next
            lock.unlock()
        }

        func get() -> ((URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock()
            defer { lock.unlock() }
            return handler
        }
    }

    static let box = HandlerBox()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.box.get() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (response, data) = try handler(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

private actor RelayResolvedThenTimeoutKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "RelayResolvedThenTimeoutKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=RelayResolvedThenTimeoutKmpEngineDouble trace=proxy:504" }

    private let streamPair: (
        stream: AsyncStream<KmpConnectionStateSnapshot>,
        continuation: AsyncStream<KmpConnectionStateSnapshot>.Continuation
    ) = AsyncStream.makeStream(of: KmpConnectionStateSnapshot.self)

    let resolvedUuid = "inst-demo-mac-1"
    let resolvedHostName = "demo-mac-studio"

    nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> {
        streamPair.stream
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Unused in test")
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
        streamPair.continuation.yield(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isCloudOnline: false,
                isConnecting: true,
                requiresCloudSignIn: false,
                statusText: "Syncing · \(resolvedHostName)...",
                errorText: nil,
                activeHostInstanceId: resolvedUuid,
                activeHostName: resolvedHostName,
                activeHostIsOnline: true,
                isCloudRelay: true,
                availableRelayInstances: [
                    RelayInstanceInfo(uuid: resolvedUuid, name: resolvedHostName, version: "2.38.0", status: .connected)
                ]
            )
        )
        try? await Task.sleep(nanoseconds: 40_000_000)
        throw AntigravityRPCError.httpError(
            statusCode: 504,
            body: "Cloud Relay handshake timed out waiting on workspace sync"
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 18, isSelectedHostOnline: false)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "cas-1" }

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
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Unused in test")
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Unused in test")
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

final class CloudRelayReauthBannerRegressionTests: XCTestCase {

    @MainActor
    func testHomeCloudReauthBannerHiddenWhileConnectingAndClearedBySignInCallback() async {
        let hostUuid = "inst-demo-mac-1"
        let relayEndpoint = "\(SAPISIDHashGenerator.defaultOrigin)/r/\(hostUuid)"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-reauth-banner-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }

        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "demo-mac-studio",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: false
        )
        store.hasPairedBackend = true
        store.activeHost = host
        store.hosts = [host]
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: 4)
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized: please sign in again."

        XCTAssertTrue(store.shouldShowHomeCloudReauthBanner)

        store.beginOptimisticConnectingSession(
            hostName: "demo-mac-studio",
            channel: .cloudRelay,
            endpointURLString: relayEndpoint,
            instanceId: hostUuid,
            isRestoringSaved: true
        )
        XCTAssertTrue(store.isConnectingToBackend)
        XCTAssertFalse(
            store.shouldShowHomeCloudReauthBanner,
            "Expired banner must never render concurrently with the top connecting spinner"
        )

        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .disconnected
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.isPresentingCloudReauthSheet = true
        store.shouldClearCookiesOnNextCloudReauth = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized"
        XCTAssertTrue(store.shouldShowHomeCloudReauthBanner)

        store.beginCloudRelayReauthReconnect(targetRelayURLString: relayEndpoint)
        XCTAssertFalse(store.isCloudReauthRequired)
        XCTAssertFalse(store.isAutomationsAuthExpired)
        XCTAssertFalse(store.isPresentingCloudReauthSheet)
        XCTAssertFalse(store.shouldClearCookiesOnNextCloudReauth)
        XCTAssertNil(store.connectionErrorText)
        XCTAssertTrue(store.isConnectingToBackend)
        XCTAssertEqual(store.connectionLifecyclePhase, .connecting)
        XCTAssertEqual(store.connectionStatusText, "Connecting · demo-mac-studio...")
        XCTAssertFalse(store.shouldShowHomeCloudReauthBanner)
    }

    @MainActor
    func testKmpOnRelayResolvedSnapshotClearsExpiredStateAndSurvivesHandshakeTimeout() async {
        let hostUuid = "inst-demo-mac-1"
        let relayEndpoint = "\(SAPISIDHashGenerator.defaultOrigin)/r/\(hostUuid)"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-reauth-kmp-resolved-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let secretStore = InMemorySecretStore()
        let saved = SavedBackendCredentials(
            endpointURLString: relayEndpoint,
            channel: .cloudRelay,
            hostname: "Antigravity Desktop",
            sessionCookie: nil,
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyIOSREAUTHTEST0000000000000000000"
        )
        await secretStore.saveCredentials(saved)

        let engine = RelayResolvedThenTimeoutKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: secretStore,
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.liveCookieReader = { _ in "SAPISID=test; SID=test" }
        store.hasPairedBackend = true
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized"

        let connected = await store.restoreSavedBackendSession()
        XCTAssertFalse(connected)
        XCTAssertFalse(store.isConnectingToBackend)
        XCTAssertFalse(
            store.isCloudReauthRequired,
            "Once ListInstances (onRelayResolved) succeeds with 200 OK, a downstream 504 timeout must not leave isCloudReauthRequired = true"
        )
        XCTAssertFalse(store.isAutomationsAuthExpired)
        XCTAssertEqual(store.activeHost.hostname, "demo-mac-studio")
        XCTAssertEqual(store.connectionStatusText, "Offline · demo-mac-studio")
        XCTAssertFalse(store.shouldShowHomeCloudReauthBanner)
    }

    @MainActor
    func testSwiftVerifyConnectionOnRelayResolvedCallbackClearsExpiredStateImmediately() async {
        let hostUuid = "inst-demo-mac-1"
        let hostName = "demo-mac-studio"
        let origin = SAPISIDHashGenerator.defaultOrigin
        let relayEndpoint = "\(origin)/r/\(hostUuid)"
        defer { ReauthRelayMockURLProtocol.box.set(nil) }

        ReauthRelayMockURLProtocol.box.set { request in
            let url = request.url ?? URL(string: origin)!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = Data(#"[[["\#(hostUuid)",["\#(hostName)","2.38.0",true],1,[1740000000,0]]],5]"#.utf8)
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, body)
            } else {
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 504,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "text/plain"]
                )!
                return (resp, Data("gateway timeout".utf8))
            }
        }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [ReauthRelayMockURLProtocol.self]
        let mockSession = URLSession(configuration: config)

        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-reauth-swift-resolved-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }

        let initialHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "Antigravity Desktop",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: false
        )
        store.hasPairedBackend = true
        store.activeHost = initialHost
        store.hosts = [initialHost]
        store.isConnectingToBackend = true
        store.connectionLifecyclePhase = .connecting
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized"

        let client = AntigravityRPCClient(
            host: initialHost,
            sessionCookie: "SAPISID=test; SID=test",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSySWIFTONRELAY00000000000000000000",
            urlSession: mockSession
        )

        var callbackFired = false
        _ = try? await client.verifyConnection(
            allowCrossHostFallback: true,
            onRelayResolved: { selected, allInstances, matchedAuthUser in
                await MainActor.run {
                    callbackFired = true
                    store.applySwiftRelayResolvedProgress(
                        selected: selected,
                        allInstances: allInstances,
                        matchedAuthUser: matchedAuthUser,
                        originPrefix: origin
                    )
                }
            }
        )

        XCTAssertTrue(callbackFired, "verifyConnection must invoke onRelayResolved as soon as ListInstances returns 200 OK")
        XCTAssertFalse(store.isCloudReauthRequired)
        XCTAssertFalse(store.isAutomationsAuthExpired)
        XCTAssertNil(store.connectionErrorText)
        XCTAssertEqual(store.activeHost.hostname, hostName)
        XCTAssertEqual(store.connectionStatusText, "Syncing · \(hostName)...")
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: 4)
        XCTAssertFalse(store.shouldShowHomeCloudReauthBanner)
    }

    func testFreshInteractiveSignInSkipsRedundantSilentRenewalAndRespectsHandshakeBudget() async throws {
        let hostUuid = "11111111-2222-3333-4444-555555555555-v2"
        let origin = "https://127.0.0.1:49398"
        let relayEndpoint = "\(origin)/r/\(hostUuid)"

        let mockConfig = URLSessionConfiguration.ephemeral
        mockConfig.protocolClasses = [ReauthRelayMockURLProtocol.self]
        let mockSession = URLSession(configuration: mockConfig)

        // 1. Fresh interactive sign-in hitting 403 on ListInstances must skip headless silent renewal
        //    (preventing a 12s+ stall into 504), record `skipRenewFresh`, and clear suppression afterward.
        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            let http = HTTPURLResponse(
                url: url,
                statusCode: 403,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "text/plain"]
            )!
            return (http, Data("PERMISSION_DENIED".utf8))
        }
        defer { ReauthRelayMockURLProtocol.box.set(nil) }

        let renewCounter = RenewalCallCounter()
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "Antigravity Desktop",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=fresh_sap; __Secure-1PAPISID=fresh_1p; SID=fresh_sid; __Secure-1PSID=fresh_1psid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyFRESHINTERACTIVE00000000000000000",
            urlSession: mockSession,
            onSilentSessionRenew: { _, _ in
                await renewCounter.increment()
                return CloudRelaySilentRenewalOutcome(
                    cookieHeader: "SAPISID=renewed_sap; SID=renewed_sid",
                    requiresInteractiveSignIn: false
                )
            }
        )
        await client.setSuppressSilentRenewalDuringHandshake(true)

        do {
            _ = try await client.verifyConnection(allowCrossHostFallback: true)
            XCTFail("Expected unauthorized error on 403 ListInstances")
        } catch AntigravityRPCError.unauthorized {
            // Expected fast failure without headless silent renewal
        }
        let callsDuringFreshHandshake = await renewCounter.value()
        XCTAssertEqual(callsDuringFreshHandshake, 0, "Fresh interactive handshake must not trigger headless silent renewal on 403")
        XCTAssertTrue(
            client.currentHandshakeDiagnostic().contains("skipRenewFresh"),
            "Diagnostic must record skipRenewFresh, got: \(client.currentHandshakeDiagnostic())"
        )

        // After verifyConnection exits, suppression is cleared so later mid-session calls still renew normally.
        _ = try? await client.listRelayInstances(authUserOverride: "0")
        let callsAfterHandshake = await renewCounter.value()
        XCTAssertEqual(callsAfterHandshake, 1, "Mid-session ListInstances 403 after handshake must still trigger silent renewal")

        // 2. Tight handshake budget skips initial federated sync cleanly instead of blowing past the watchdog.
        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            if url.path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(hostUuid)",["dev-workstation-alpha","2.36.0",true],1,[1740000000,0]]],5]
                """
                let http = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (http, Data(body.utf8))
            }
            let http = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json"]
            )!
            return (http, Data("{}".utf8))
        }
        let budgetClient = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=fresh_sap; SID=fresh_sid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyBUDGETBOUNDED00000000000000000000",
            urlSession: mockSession
        )
        await budgetClient.setHandshakeBudgetSeconds(1.0)
        let handshake = try await budgetClient.verifyConnection(allowCrossHostFallback: true)
        XCTAssertEqual(handshake.resolvedHostname, "dev-workstation-alpha")
        XCTAssertFalse(handshake.initialSyncCompleted, "Tight handshake budget must defer initial sync instead of stalling")
        XCTAssertTrue(
            budgetClient.currentHandshakeDiagnostic().contains("sync:skipBudget"),
            "Diagnostic must record sync:skipBudget, got: \(budgetClient.currentHandshakeDiagnostic())"
        )
    }

    func testSwiftDiscoverKeyFetchesBootstrapJsWhenHtmlHasTwoBlockedWizKeysAndClearsStaleKeyOnKeyErr504() async throws {
        let blockedWizKey1 = "AI" + "zaSyWIZBLOCKEDKEY11111111111111111111"
        let blockedWizKey2 = "AI" + "zaSyWIZBLOCKEDKEY22222222222222222222"
        let realConfigKey = "AI" + "zaSyREALBOQCFGKEY33333333333333333333"
        let hostUuid = "a1b2c3d4-0001-4000-8000-000000000099-v2"
        let relayEndpoint = "https://antigravity.google.com/r/\(hostUuid)"

        let padding = String(
            repeating: "<link rel=\"stylesheet\" href=\"/static/style.css\"><meta name=\"viewport\" content=\"width=device-width\">",
            count: 1500
        )
        let htmlPayload = """
            <html><head>
            \(padding)
            <script>window.WIZ_global_data={"WIu0Nc":"\(blockedWizKey1)","QrtxK":"\(blockedWizKey2)"};</script>
            <link rel="modulepreload" href="/_/boq-jetski/_/js/main_bundle.mjs">
            </head><body></body></html>
            """
        let jsPayload = "var pad='\(String(repeating: "x", count: 200_000))';_.Zg.ConfigService.API_KEY=\"\(realConfigKey)\";"

        XCTAssertEqual(SAPISIDHashGenerator.extractAllWebApiKeys(from: htmlPayload), [blockedWizKey1, blockedWizKey2])
        XCTAssertTrue(SAPISIDHashGenerator.extractHighConfidenceWebApiKeys(from: htmlPayload).isEmpty)
        XCTAssertEqual(SAPISIDHashGenerator.extractHighConfidenceWebApiKeys(from: jsPayload), [realConfigKey])

        let jsCounter = RenewalCallCounter()
        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            if url.path.hasSuffix("/ListInstances") {
                let apiKey = req.value(forHTTPHeaderField: "X-Goog-Api-Key") ?? ""
                if apiKey == realConfigKey {
                    let body = """
                    [[["\(hostUuid)",["dev-workstation-alpha","2.36.0",true],1,[1740000000,0]]],5]
                    """
                    let http = HTTPURLResponse(
                        url: url,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/json+protobuf"]
                    )!
                    return (http, Data(body.utf8))
                } else {
                    let body = "[7,\"Requests to this API devtools_jetski_boq_api_proto.ApiService method ListInstances are blocked.\"]"
                    let http = HTTPURLResponse(
                        url: url,
                        statusCode: 403,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/json+protobuf"]
                    )!
                    return (http, Data(body.utf8))
                }
            }
            if url.path.hasSuffix("/main_bundle.mjs") {
                Task { await jsCounter.increment() }
                let http = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/javascript"]
                )!
                return (http, Data(jsPayload.utf8))
            }
            if url.path == "/r/\(hostUuid)" || url.path == "/" {
                let http = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "text/html"]
                )!
                return (http, Data(htmlPayload.utf8))
            }
            let http = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json"]
            )!
            return (http, Data("{}".utf8))
        }
        defer { ReauthRelayMockURLProtocol.box.set(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [ReauthRelayMockURLProtocol.self]
        let mockSession = URLSession(configuration: config)
        defer { mockSession.invalidateAndCancel() }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: hostUuid,
                hostname: "Antigravity Desktop",
                channel: .cloudRelay,
                endpointURL: URL(string: relayEndpoint)!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=fresh_sap; SID=fresh_sid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: blockedWizKey1,
            urlSession: mockSession
        )

        let handshake = try await client.verifyConnection(allowCrossHostFallback: true)
        XCTAssertEqual(handshake.resolvedHostname, "dev-workstation-alpha")
        XCTAssertEqual(handshake.resolvedRelayApiKey, realConfigKey)
        XCTAssertTrue(
            client.currentHandshakeDiagnostic().contains("discoverKey:js("),
            "Diagnostic must record bootstrap JS inspection, got: \(client.currentHandshakeDiagnostic())"
        )

        // Verify store clears stale cached origin API key on 504 with keyErr trace and forwards cancel to KMP engine.
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-keyerr-504-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let secretStore = InMemorySecretStore()
        await secretStore.saveRelayWebApiKey(blockedWizKey1, forOrigin: "https://antigravity.google.com")
        let keyErrEngine = KeyErr504AndCancelSpyKmpEngineDouble()
        let store = await MainActor.run {
            let s = AntigravitySessionStore.makeLiveStore(
                projectionStore: LocalProjectionStore(storageDirectory: tempDir),
                secretStore: secretStore,
                preferencesStore: InMemoryPreferencesStore()
            )
            s.kmpEngine = keyErrEngine
            return s
        }
        defer {
            Task { @MainActor in store.suspendNetworkingForBackground() }
        }
        let ok = await store.connectCloudRelay(
            relayURLString: relayEndpoint,
            sessionCookie: "SAPISID=fresh_sap; SID=fresh_sid",
            authUser: "0"
        )
        XCTAssertFalse(ok)
        let remainingKey = await secretStore.loadRelayWebApiKey(forOrigin: "https://antigravity.google.com")
        XCTAssertNil(remainingKey, "Stale origin relay API key must be cleared after a 504 handshake containing keyErr")

        await MainActor.run {
            store.cancelPendingConnectionAttempt()
        }
        XCTAssertTrue(keyErrEngine.didCancelPendingAttempt, "Store cancelPendingConnectionAttempt must cancel KMP engine too")
    }

    /// Twin of `CloudRelayReauthStateTest` in `shared/core-domain`. Welcome shows this status as its badge
    /// (`testExpiredLinkIsSaidOnWelcome`).
    @MainActor
    func testARefusedLinkOnAFreshPhoneSaysThatTheSignInExpired() async throws {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-refused-link-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: directory),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.kmpEngine = KeyErr504AndCancelSpyKmpEngineDouble(relayError: .unauthorized("401"))
        defer { store.suspendNetworkingForBackground() }

        let isConnected = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555",
            sessionCookie: "SAPISID=made_up; SID=made_up",
            authUser: "0"
        )

        XCTAssertFalse(isConnected)
        XCTAssertEqual(store.connectionStatusText, "Google Sign-In Expired")
        XCTAssertTrue(store.isCloudReauthRequired)
        XCTAssertFalse(store.hasPairedBackend)
        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertNotNil(store.connectionErrorText)
    }

    @MainActor
    func testOfflineRecoveryAndReconnectSkipHeadlessRenewalWhenSignInSheetOrReauthActive() async throws {
        XCTAssertEqual(CloudRelaySignInUXPolicy.navigationRequestTimeoutSeconds, 15.0)
        XCTAssertEqual(CloudRelaySignInUXPolicy.navigationStallTimeoutNanoseconds, 15_000_000_000)
        XCTAssertFalse(CloudRelaySignInUXPolicy.localizedWebContentTerminatedMessage(language: .english).isEmpty)
        XCTAssertFalse(CloudRelaySignInUXPolicy.localizedWebContentTerminatedMessage(language: .zhHans).isEmpty)

        let hostUuid = "11111111-2222-3333-4444-666666666666-v2"
        let relayEndpoint = "https://antigravity.google.com/r/\(hostUuid)"
        let secretStore = InMemorySecretStore()
        await secretStore.saveCredentials(
            SavedBackendCredentials(
                endpointURLString: relayEndpoint,
                channel: .cloudRelay,
                hostname: "demo-mac",
                sessionCookie: nil,
                authUser: "0",
                resolvedInstanceUuid: hostUuid
            )
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-signin-suppress-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let renewCounter = RenewalCallCounter()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: secretStore,
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }

        store.liveCookieReader = { _ in nil }
        store.liveSessionRenewer = { _, _ in
            await renewCounter.increment()
            return CloudRelaySilentRenewalOutcome(
                requiresInteractiveSignIn: true,
                failureReason: "interactive-signin-required"
            )
        }
        store.isDeviceNetworkReachable = true
        store.hasPairedBackend = true
        store.activeHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: false
        )
        store.rpcClient = AntigravityRPCClient(
            host: store.activeHost,
            sessionCookie: "",
            resolvedInstanceUuid: hostUuid
        )

        // 1. When a local interactive Sign-In sheet is already open (e.g. from Home/Settings/Welcome),
        //    connectCloudRelay with missing cookies must NOT flip isPresentingCloudReauthSheet = true
        //    (which would tear down and recreate a duplicate sheet).
        store.beginInteractiveCloudSignInPresentation()
        defer { store.endInteractiveCloudSignInPresentation() }
        XCTAssertTrue(store.isAnyCloudSignInSheetPresented)

        let okMissing = await store.connectCloudRelay(
            relayURLString: relayEndpoint,
            sessionCookie: "",
            isRestoringSavedSession: true
        )
        XCTAssertFalse(okMissing)
        XCTAssertTrue(store.isCloudReauthRequired)
        XCTAssertFalse(
            store.isPresentingCloudReauthSheet,
            "Must not present a duplicate shell reauth sheet while an interactive Sign-In sheet is already visible"
        )
        let renewalsAfterFirstRestore = await renewCounter.value()
        XCTAssertEqual(renewalsAfterFirstRestore, 1)

        // 2. Background offline recovery probe and non-user reconnect must skip headless renewal
        //    completely while interactive Sign-In is open or Cloud reauth is required.
        let recovered = await store.performOfflineRecoveryProbe()
        XCTAssertFalse(recovered)
        await store.reconnectNow(userInitiated: false)
        let renewalsAfterBackgroundChecks = await renewCounter.value()
        XCTAssertEqual(
            renewalsAfterBackgroundChecks,
            1,
            "Offline recovery probes and background reconnects must never spawn headless renewals while Sign-In/reauth is active"
        )

        // 3. Even after the interactive Sign-In sheet closes (e.g. user dismissed a stuck sheet,
        //    connected VPN, and returned to the app), foreground resume with rpcClient == nil while
        //    isCloudReauthRequired == true must NOT re-launch a 12s cold-start headless renewal.
        store.endInteractiveCloudSignInPresentation()
        store.rpcClient = nil
        store.isNetworkingSuspended = true
        await store.resumeNetworkingFromForeground()
        let renewalsAfterForegroundResume = await renewCounter.value()
        XCTAssertEqual(
            renewalsAfterForegroundResume,
            1,
            "Foreground resume must not relaunch headless renewal when Cloud Relay reauth is already required"
        )
        store.beginInteractiveCloudSignInPresentation()
    }

    @MainActor
    func testDiscoveryDeadlineIsNotDesktopOfflineEvidence() {
        for code in [503, 504, -1] {
            let discovery = AntigravityRPCError.httpError(statusCode: code, body: "ListInstances client timeout")
            XCTAssertFalse(AntigravitySessionStore.isBackendOfflineError(discovery))
        }
        XCTAssertTrue(AntigravitySessionStore.isBackendOfflineError(
            AntigravityRPCError.httpError(statusCode: 400, body: "TUNNEL_UNAVAILABLE")))
        XCTAssertTrue(AntigravitySessionStore.isBackendOfflineError(
            AntigravityRPCError.httpError(statusCode: 504, body: "ProxyCommand/GetWorkspaceInfos timed out")))
    }

    func testSwift400ApiKeyRecoveryAndTransient500RetryDuringLogin() async throws {
        // 1. Validate Google API key filter & Boq <link rel="preload" as="script"> script extraction
        XCTAssertTrue(SAPISIDHashGenerator.isPlausibleGoogleApiKey("AI" + "zaSyVALIDSWIFTKEY00000000000000000000"))
        XCTAssertFalse(SAPISIDHashGenerator.isPlausibleGoogleApiKey("AM1234567890abcdef:1740000000000"))
        let preloadURLs = SAPISIDHashGenerator.extractBootstrapScriptURLs(
            fromHTML: #"<html><head><link rel="preload" href="https://www.gstatic.com/_/mss/boq-jetski/_/js/k=test/m=SIH86" as="script"></head></html>"#,
            baseURL: URL(string: "https://antigravity.google.com/")!
        )
        XCTAssertTrue(preloadURLs.contains { $0.absoluteString.contains("/m=SIH86") })

        // 2. Transient 500 -> 503 -> 200 on ListInstances recovers automatically
        let hostUuid = "11111111-2222-3333-4444-555555555555-v2"
        let relayEndpoint = "https://antigravity.google.com/r/\(hostUuid)"
        let validKey = "AI" + "zaSySWIFTLOGIN500RETRY000000000000000"
        let mockConfig = URLSessionConfiguration.ephemeral
        mockConfig.protocolClasses = [ReauthRelayMockURLProtocol.self]
        let mockSession = URLSession(configuration: mockConfig)
        let attemptsBox = NSLockedInt()

        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            if url.path.hasSuffix("/ListInstances") {
                let n = attemptsBox.increment()
                if n == 1 {
                    return (HTTPURLResponse(url: url, statusCode: 500, httpVersion: "HTTP/1.1", headerFields: nil)!, Data("Internal Server Error".utf8))
                }
                if n == 2 {
                    return (HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!, Data("Service Unavailable".utf8))
                }
                let okBody = #"[[["\#(hostUuid)",["dev-swift-500ok","2.38.0",true],1,[1740000000,0]]],5]"#
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!, Data(okBody.utf8))
            }
            return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!, Data("{}".utf8))
        }
        defer { ReauthRelayMockURLProtocol.box.set(nil) }

        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "Antigravity Desktop",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: true
        )
        let retryClient = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=sap_live; SID=sid_live",
            authUser: "0",
            relayApiKey: validKey,
            urlSession: mockSession
        )
        let instances = try await retryClient.listRelayInstances(authUserOverride: "0")
        XCTAssertEqual(instances.first?.name, "dev-swift-500ok")
        XCTAssertEqual(attemptsBox.value, 3)
        let resets = await retryClient.unaryPoolResetCount
        XCTAssertEqual(resets, 0, "HTTP 503 must not retire the messaging pool")

        // 3. 400 API_KEY_INVALID during fresh handshake triggers 1-shot silent key recovery even with suppression set
        let recoveredKey = "AI" + "zaSySWIFT400RECOVERY00000000000000000"
        let renewCounter = RenewalCallCounter()
        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            if url.path.hasSuffix("/ListInstances") {
                if req.value(forHTTPHeaderField: "X-Goog-Api-Key") == recoveredKey {
                    let okBody = #"[[["\#(hostUuid)",["dev-swift-400ok","2.38.0",true],1,[1740000000,0]]],5]"#
                    return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!, Data(okBody.utf8))
                }
                let errBody = #"[3,"API key not valid. Please pass a valid API key.",[["type.googleapis.com/google.rpc.ErrorInfo",["API_KEY_INVALID","googleapis.com",[["service","cloudcode-pa.googleapis.com"]]]]]]"#
                return (HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!, Data(errBody.utf8))
            }
            return (HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!, Data("Unavailable".utf8))
        }
        let recoveryClient = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=sap_live; SID=sid_live",
            authUser: "0",
            relayApiKey: nil,
            urlSession: mockSession,
            onSilentSessionRenew: { _, _ in
                await renewCounter.increment()
                return CloudRelaySilentRenewalOutcome(
                    cookieHeader: "SAPISID=sap_live; SID=sid_live",
                    relayApiKey: recoveredKey,
                    requiresInteractiveSignIn: false
                )
            }
        )
        await recoveryClient.setSuppressSilentRenewalDuringHandshake(true)
        let recovered = try await recoveryClient.listRelayInstances(authUserOverride: "0")
        XCTAssertEqual(recovered.first?.name, "dev-swift-400ok")
        let renewCalls = await renewCounter.value()
        XCTAssertEqual(renewCalls, 1)
    }
}

private final class NSLockedInt: @unchecked Sendable {
    private let lock = NSLock()
    private var storage = 0
    func increment() -> Int {
        lock.lock()
        defer { lock.unlock() }
        storage += 1
        return storage
    }
    var value: Int {
        lock.lock()
        defer { lock.unlock() }
        return storage
    }
}

private final class KeyErr504AndCancelSpyKmpEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
    var didCancelPendingAttempt = false
    private let relayError: AntigravityRPCError

    init(
        relayError: AntigravityRPCError = .httpError(
            statusCode: 504,
            body: "Cloud Relay handshake timed out after 22s. [trace=list(u=0):keyErr@225ms->discoverKey:start@225ms]"
        )
    ) {
        self.relayError = relayError
    }

    nonisolated var engineName: String { "KeyErr504Spy" }
    nonisolated var isSummaryStreamHealthy: Bool { false }
    nonisolated var isUsingShortPollingFallback: Bool { false }
    nonisolated var connectionDiagnosticsReport: String { "" }
    nonisolated var hasActiveBackendClient: Bool { false }
    nonisolated var lastHandshakeDiagnostic: String { "trace=list(u=0):http403->list(u=0):keyErr->discoverKey:start" }

    func cancelPendingConnectionAttempt() {
        didCancelPendingAttempt = true
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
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
        throw relayError
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]? { nil }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    func stopSummaryStream() {}
    func disconnectAndClearCredentials() async {}
    func fetchUserDisplayName() async -> String? { nil }
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? { nil }
}

private actor RenewalCallCounter {
    private var count: Int = 0
    func increment() { count += 1 }
    func value() -> Int { count }
}
