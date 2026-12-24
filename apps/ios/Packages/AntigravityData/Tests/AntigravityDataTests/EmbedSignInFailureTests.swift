import XCTest
@testable import AntigravityData

/// A file that can't be had: the sign-in was refused, or it just isn't there. The rules are those of the shared
/// `EmbedSignInFailureProtocolTest`.
final class EmbedSignInFailureTests: XCTestCase {

    private static let path = "/Users/dev/workspace/sample-svc/notes.md"
    private static let cloudHost = "aicode.clients6.google.com"
    private static let refused = Answer(401, "unauthorized")
    private static let notFound = Answer(404, #"{"code":"not_found","message":"file not found"}"#)
    /// The ways a computer on the local network is asked for a file, in their order.
    private static let directWays = [
        "ReadFile", "ReadArtifactFile", "GetArtifactSnapshots", "GetRevisionArtifact", "GetRevisionArtifact"
    ]

    struct Answer: Sendable {
        let status: Int
        let body: String

        init(_ status: Int, _ body: String) {
            self.status = status
            self.body = body
        }
    }

    override func tearDown() {
        EmbedMockURLProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    // MARK: - The ways to a file

    func testEveryWayRefusedIsASignInFailure() async throws {
        let client = directClient { _ in Self.refused }
        await assertSignInFailure { try await self.read(client) }
        XCTAssertEqual(EmbedMockURLProtocol.storage.askedMethods, Self.directWays, "Telling the reason must not cost a request")
    }

    func testForbiddenIsASignInFailureToo() async throws {
        let client = directClient { _ in Answer(403, "forbidden") }
        await assertSignInFailure { try await self.read(client) }
    }

    func testLaterBytesOfAFileReportTheRefusalAsWell() async throws {
        let client = directClient { _ in Self.refused }
        await assertSignInFailure { try await self.read(client, startOffset: 1_024) }
        XCTAssertEqual(EmbedMockURLProtocol.storage.askedMethods, ["ReadFile"])
    }

    func testContentFromAnotherWayWins() async throws {
        let snapshots = ##"{"artifacts":[{"artifactPath":"\##(Self.path)","content":"# Notes"}]}"##
        let client = directClient { $0 == "GetArtifactSnapshots" ? Answer(200, snapshots) : Self.refused }
        let found = try await read(client)
        XCTAssertEqual(found?.textContent, "# Notes")
        XCTAssertEqual(EmbedMockURLProtocol.storage.askedMethods, Array(Self.directWays.prefix(3)))
    }

    func testAProperNotFoundProvesTheSignInWorks() async throws {
        let client = directClient { $0 == "ReadArtifactFile" ? Self.notFound : Self.refused }
        let found = try await read(client)
        XCTAssertNil(found)
        XCTAssertEqual(EmbedMockURLProtocol.storage.askedMethods, Self.directWays)
    }

    func testAnEmptyAnswerProvesTheSignInWorks() async throws {
        let client = directClient { $0 == "GetArtifactSnapshots" ? Answer(200, "{}") : Self.refused }
        let found = try await read(client)
        XCTAssertNil(found)
    }

    func testAMissingMethodProvesNothing() async throws {
        let unimplemented = Answer(404, #"{"code":"unimplemented","message":"unknown method"}"#)
        let client = directClient { $0 == "ReadFile" ? Self.refused : unimplemented }
        await assertSignInFailure { try await self.read(client) }
    }

    func testServerErrorsAndTimeoutsAreOrdinaryFailures() async throws {
        for status in [500, 504] {
            let client = directClient { _ in Answer(status, "host error") }
            let found = try await read(client)
            XCTAssertNil(found, "\(status)")
        }
    }

    func testGoogleRefusingBothWaysOfTheRelayIsASignInFailure() async throws {
        let client = relayClient(relay: Self.refused, cloud: Self.refused)
        await assertSignInFailure { try await self.read(client) }
    }

    func testANotFoundOfTheCloudOutweighsARefusingRelay() async throws {
        let client = relayClient(relay: Self.refused, cloud: Self.notFound)
        let found = try await read(client)
        XCTAssertNil(found)
    }

    // MARK: - The rules

    func testWhatCountsAsARefusal() {
        func isExpired(_ tell: (inout EmbedSignInEvidence) -> Void) -> Bool {
            var evidence = EmbedSignInEvidence()
            tell(&evidence)
            do {
                try evidence.throwIfExpired()
                return false
            } catch {
                return true
            }
        }

        XCTAssertFalse(isExpired { _ in })
        XCTAssertTrue(isExpired { $0.failed(AntigravityRPCError.unauthorized("HTTP 401")) })
        XCTAssertTrue(isExpired { $0.failed(AntigravityRPCError.httpError(statusCode: 403, body: "forbidden")) })
        XCTAssertTrue(isExpired { $0.answeredByCloud(.unavailable("no-cookie")) })
        XCTAssertTrue(isExpired { $0.answeredByCloud(.unavailable("auth-401")) })
        XCTAssertTrue(isExpired { $0.answeredByCloud(.unavailable("auth-403:unauthenticated")) })

        // An invalid key, and a bare 403 of the cloud, are something else.
        XCTAssertFalse(isExpired { $0.failed(AntigravityRPCError.unauthorized("HTTP 403: API key not valid")) })
        XCTAssertFalse(isExpired { $0.answeredByCloud(.unavailable("auth-403:invalid-api-key")) })
        XCTAssertFalse(isExpired { $0.answeredByCloud(.unavailable("auth-403:The caller does not have permission")) })
        XCTAssertFalse(isExpired { $0.failed(AntigravityRPCError.httpError(statusCode: 504, body: "timeout")) })
        XCTAssertFalse(isExpired { $0.failed(URLError(.timedOut)) })

        // One accepted way outweighs the refusals before and after it.
        XCTAssertFalse(isExpired {
            $0.failed(AntigravityRPCError.unauthorized("HTTP 401"))
            $0.answeredByCloud(.notFound("http-404"))
            $0.failed(AntigravityRPCError.unauthorized("HTTP 401"))
        })
    }

    // MARK: - The conversation

    @MainActor
    func testTheStoreTellsWhoRefusedAndForgetsIt() async throws {
        let refusals: [(RemoteConnectionChannel, EmbedSignInRefusal)] = [(.cloudRelay, .google), (.directHost, .host)]
        for (channel, expected) in refusals {
            let engine = EmbedKmpEngineDouble(.refused)
            let store = pairedStore(channel: channel, engine: engine)
            do {
                _ = try await store.loadEmbedResource(uri: "file://\(Self.path)", cascadeId: "cas-1")
                XCTFail("Expected a refusal")
            } catch let refusal as EmbedSignInRefusal {
                XCTAssertEqual(refusal, expected)
            }
            // The callers that only want to know whether there is something keep their nil.
            let quiet = await store.resolveEmbedResource(uri: "file://\(Self.path)", cascadeId: "cas-1")
            XCTAssertNil(quiet)

            engine.set(.found)
            let found = try await store.loadEmbedResource(uri: "file://\(Self.path)", cascadeId: "cas-1")
            XCTAssertEqual(found?.textContent, "# Notes")
        }
    }

    @MainActor
    func testAnOrdinaryFailureOfTheEngineStaysAnEmptyAnswer() async throws {
        let store = pairedStore(channel: .cloudRelay, engine: EmbedKmpEngineDouble(.missing))
        let found = try await store.loadEmbedResource(uri: "file://\(Self.path)", cascadeId: "cas-1")
        XCTAssertNil(found)
    }

    @MainActor
    func testASignedInEngineOutweighsTheOlderClient() async throws {
        let store = pairedStore(channel: .directHost, engine: EmbedKmpEngineDouble(.missing))
        store.rpcClient = directClient { _ in Self.refused }
        let found = try await store.loadEmbedResource(uri: "file://\(Self.path)", cascadeId: "cas-1")
        XCTAssertNil(found)
    }

    // MARK: - Helpers

    private func assertSignInFailure(
        _ read: () async throws -> ResolvedEmbedResource?,
        file: StaticString = #filePath,
        line: UInt = #line
    ) async {
        do {
            let found = try await read()
            XCTFail("Expected a sign-in failure, got \(String(describing: found))", file: file, line: line)
        } catch AntigravityRPCError.unauthorized {
            // As it should be.
        } catch {
            XCTFail("Expected a sign-in failure, got \(error)", file: file, line: line)
        }
    }

    private func read(_ client: AntigravityRPCClient, startOffset: Int64 = 0) async throws -> ResolvedEmbedResource? {
        try await client.fetchRemoteArtifactResource(
            uri: "file://\(Self.path)",
            cascadeId: "cas-embed-1",
            startOffset: startOffset
        )
    }

    private func directClient(_ answer: @escaping @Sendable (String) -> Answer) -> AntigravityRPCClient {
        AntigravityRPCClient(
            host: Self.host(.directHost),
            urlSession: mockSession { answer($0.lastPathComponent) }
        )
    }

    private func relayClient(relay: Answer, cloud: Answer) -> AntigravityRPCClient {
        let cloudHost = Self.cloudHost
        return AntigravityRPCClient(
            host: Self.host(.cloudRelay),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: mockSession { $0.host == cloudHost ? cloud : relay }
        )
    }

    private func mockSession(_ answer: @escaping @Sendable (URL) -> Answer) -> URLSession {
        EmbedMockURLProtocol.storage.setHandler(answer)
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [EmbedMockURLProtocol.self]
        return URLSession(configuration: config)
    }

    private static func host(_ channel: RemoteConnectionChannel) -> RemoteHostInstance {
        RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: channel,
            endpointURL: channel == .cloudRelay
                ? URL(string: "https://antigravity.google.com/r/mac-dev-01")!
                : URL(string: "http://127.0.0.1:9")!,
            isOnline: true
        )
    }

    @MainActor
    private func pairedStore(
        channel: RemoteConnectionChannel,
        engine: EmbedKmpEngineDouble
    ) -> AntigravitySessionStore {
        let store = AntigravitySessionStore(
            activeHost: Self.host(channel),
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        return store
    }
}

private final class EmbedMockURLProtocol: URLProtocol {
    final class Box: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: (@Sendable (URL) -> EmbedSignInFailureTests.Answer)?
        private var asked: [String] = []

        var askedMethods: [String] {
            lock.lock()
            defer { lock.unlock() }
            return asked
        }

        func setHandler(_ next: (@Sendable (URL) -> EmbedSignInFailureTests.Answer)?) {
            lock.lock()
            defer { lock.unlock() }
            handler = next
            asked = []
        }

        func answer(_ url: URL) -> EmbedSignInFailureTests.Answer? {
            lock.lock()
            defer { lock.unlock() }
            asked.append(url.lastPathComponent)
            return handler?(url)
        }
    }

    static let storage = Box()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url, let answer = Self.storage.answer(url),
              let response = HTTPURLResponse(
                  url: url,
                  statusCode: answer.status,
                  httpVersion: "HTTP/1.1",
                  headerFields: ["Content-Type": "application/json"]
              ) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(answer.body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

private final class EmbedKmpEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
    enum Outcome { case refused, missing, found }

    private let lock = NSLock()
    private var outcome: Outcome

    init(_ outcome: Outcome) { self.outcome = outcome }

    func set(_ next: Outcome) {
        lock.withLock { outcome = next }
    }

    func resolveEmbedResource(uri: String, cascadeId: String?) async throws -> ResolvedEmbedResource? {
        switch lock.withLock({ outcome }) {
        case .refused: throw AntigravityRPCError.unauthorized("Google sign-in expired (401/403)")
        case .missing: return nil
        case .found: return ResolvedEmbedResource(
            uri: uri,
            mimeType: "text/markdown",
            textContent: "# Notes",
            source: .remoteHost
        )
        }
    }

    var engineName: String { "EmbedKmpEngineDouble" }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { KmpFederatedSyncResult(workspaces: [], summaries: []) }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult { KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false) }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
