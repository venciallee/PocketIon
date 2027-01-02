import XCTest
@testable import AntigravityData

/// The same cases as `ArtifactsLoadFailureTest.kt`, for the store of the iPhone app.
@MainActor
final class ArtifactsLoadFailureTests: XCTestCase {
    private static let plan = """
    {"artifactSnapshots":[{"artifactName":"plan.md","artifactAbsoluteUri":"file:///repo/brain/plan.md"}]}
    """

    func testSaysWhyTheListDidNotCome() {
        func kind(_ error: any Error) -> SheetListFailure.Kind? { SheetListFailure.from(error)?.kind }
        XCTAssertEqual(kind(AntigravityRPCError.unauthorized("")), .signIn)
        XCTAssertEqual(kind(AntigravityRPCError.httpError(statusCode: 401, body: "")), .signIn)
        XCTAssertEqual(kind(AntigravityRPCError.httpError(statusCode: 403, body: "forbidden")), .signIn)
        for code in [-1, 408, 502, 503, 504] {
            XCTAssertEqual(kind(AntigravityRPCError.httpError(statusCode: code, body: "")), .noAnswer, "\(code)")
        }
        XCTAssertEqual(kind(URLError(.timedOut)), .noAnswer)
        XCTAssertEqual(kind(URLError(.networkConnectionLost)), .noAnswer)
        XCTAssertEqual(kind(AntigravityRPCError.httpError(statusCode: 500, body: "internal")), .other)
        XCTAssertEqual(kind(AntigravityRPCError.decodingError("bad")), .other)
        XCTAssertNil(kind(AntigravityRPCError.httpError(
            statusCode: 404,
            body: #"{"code":"unimplemented","message":"GetArtifactSnapshots is not implemented"}"#
        )))
        XCTAssertTrue(SheetListFailure.isCancellation(CancellationError()))
        XCTAssertTrue(SheetListFailure.isCancellation(URLError(.cancelled)))
        XCTAssertFalse(SheetListFailure.isCancellation(URLError(.timedOut)))
    }

    func testAFailedRefreshKeepsTheListAndSaysSo() async {
        let store = makeStore()
        ArtifactsHost.answer.set(200, Self.plan)
        await store.refreshConversationOverview()
        XCTAssertEqual(store.activeArtifacts.count, 1)
        XCTAssertNil(store.artifactsLoadFailure)

        ArtifactsHost.answer.set(504, "host error")
        await store.refreshConversationOverview()
        XCTAssertEqual(store.activeArtifacts.count, 1, "What was there stays")
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .noAnswer)

        let client = store.rpcClient
        store.rpcClient = nil
        await store.refreshConversationOverview()
        XCTAssertEqual(store.activeArtifacts.count, 1, "It stays without a connection too")
        store.rpcClient = client

        ArtifactsHost.answer.set(200, #"{"artifactSnapshots":[]}"#)
        await store.refreshConversationOverview()
        XCTAssertTrue(store.activeArtifacts.isEmpty)
        XCTAssertNil(store.artifactsLoadFailure)
    }

    func testARejectedSessionIsNotAnEmptyList() async {
        let store = makeStore()
        ArtifactsHost.answer.set(401, "host error")
        await store.refreshConversationOverview()
        XCTAssertTrue(store.activeArtifacts.isEmpty)
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .signIn)

        ArtifactsHost.answer.set(200, Self.plan)
        await store.refreshConversationOverview()
        XCTAssertEqual(store.activeArtifacts.count, 1)
        XCTAssertNil(store.artifactsLoadFailure, "The next good answer clears it")
    }

    func testWithoutArtifactsTheMissingChangedFilesAreTheReason() async {
        let store = makeStore()
        ArtifactsHost.answer.set(200, #"{"artifactSnapshots":[]}"#)
        ArtifactsHost.changedFiles.set(504, "host error")
        defer { ArtifactsHost.changedFiles.set(200, "{}") }
        await store.refreshConversationOverview()
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertEqual(store.artifactsSheetFailure(hasRows: false)?.kind, .noAnswer, "No artifacts yet would be a guess")
        XCTAssertNil(store.artifactsSheetFailure(hasRows: true), "The rows that came are right")

        ArtifactsHost.changedFiles.set(200, "{}")
        await store.refreshConversationOverview()
        XCTAssertNil(store.artifactsSheetFailure(hasRows: false))
    }

    func testAComputerThatHasNoChangedFilesListIsNotAFailure() async {
        let store = makeStore()
        ArtifactsHost.answer.set(200, #"{"artifactSnapshots":[]}"#)
        ArtifactsHost.changedFiles.set(404, #"{"code":"unimplemented","message":"GetTrajectoryFileDiffs is not implemented"}"#)
        defer { ArtifactsHost.changedFiles.set(200, "{}") }
        await store.refreshConversationOverview()
        XCTAssertNil(store.artifactsSheetFailure(hasRows: false))
    }

    func testWhoseSignInItIs() async {
        let direct = makeStore()
        ArtifactsHost.answer.set(401, "host error")
        await direct.refreshConversationOverview()
        XCTAssertEqual(direct.artifactsSheetFailure(hasRows: false)?.kind, .signIn)
        XCTAssertEqual(direct.artifactsSheetFailure(hasRows: false)?.isHostRefusal, true)

        ArtifactsHost.others.set(401, "host error")
        defer { ArtifactsHost.others.set(200, "{}") }
        let relayed = makeStore(channel: .cloudRelay)
        await relayed.refreshConversationOverview()
        XCTAssertEqual(relayed.artifactsSheetFailure(hasRows: false)?.kind, .signIn)
        XCTAssertEqual(relayed.artifactsSheetFailure(hasRows: false)?.isHostRefusal, false, "Google's, through the relay")
        ArtifactsHost.answer.set(200, "{}")
    }

    func testAnExpiredGoogleSignInIsSaidBeforeAnythingIsAsked() {
        let relayed = makeStore(channel: .cloudRelay)
        relayed.isCloudReauthRequired = true
        XCTAssertNil(relayed.artifactsSheetFailure(hasRows: true), "Nothing is paired")
        relayed.hasPairedBackend = true
        XCTAssertEqual(relayed.artifactsSheetFailure(hasRows: true), SheetListFailure(kind: .signIn, isHostRefusal: false))

        let direct = makeStore()
        direct.hasPairedBackend = true
        direct.isCloudReauthRequired = true
        XCTAssertNil(direct.artifactsSheetFailure(hasRows: true), "A direct computer doesn't need Google")
    }

    func testWhatTheComputerSaidIsInTheDiagnostics() async {
        let store = makeStore()
        ArtifactsHost.answer.set(500, "made-up trouble")
        await store.refreshConversationOverview()
        ArtifactsHost.answer.set(200, "{}")
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .other)
        XCTAssertTrue(store.connectionDiagnosticsReport().contains("Artifacts.failed"))
        XCTAssertTrue(store.connectionDiagnosticsReport().contains("500"))
    }

    func testAConversationInTheCloudRunsOnNoComputer() {
        let store = makeStore()
        XCTAssertEqual(store.openConversationComputerName(.english), "dev-mac")
        store.activeCascadeId = ""
        store.pendingDraftConversation = PendingDraftConversation(projectSlug: "demo", isCloud: true)
        XCTAssertTrue(store.isOpenConversationInCloud)
        XCTAssertEqual(store.openConversationComputerName(.english), "Cloud")
        XCTAssertEqual(store.openConversationComputerName(.zhHans), "云端")
    }

    func testWithoutAConnectionNothingStoredIsNotAnEmptyList() async {
        let store = makeStore()
        store.hasPairedBackend = true
        store.rpcClient = nil
        await store.refreshConversationOverview()
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .noAnswer)
    }

    func testAFailedPullLeavesTheWordsToTheSheet() async {
        let store = makeStore()
        ArtifactsHost.answer.set(200, Self.plan)
        await store.refreshArtifactsFromPull()
        XCTAssertEqual(store.activeArtifacts.count, 1)

        ArtifactsHost.answer.set(504, "host error")
        await store.refreshArtifactsFromPull()
        XCTAssertEqual(store.activeArtifacts.count, 1, "What was there stays")
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .noAnswer)
        XCTAssertNil(store.currentActionFeedback, "A toast would be under the sheet")
    }

    func testAPullEndsAtOnceWhileTheComputerIsOffline() async {
        let store = makeStore()
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = false
        XCTAssertEqual(store.displaySyncState(for: store.selectedHostScope), .unavailable)
        ArtifactsHost.answer.set(504, "host error")
        await store.refreshArtifactsFromPull()
        XCTAssertNil(store.artifactsLoadFailure, "Nobody was asked")
        XCTAssertNil(store.currentActionFeedback)
    }

    func testAnOpenConversationIsOfflineWhenItsComputerOrThePhoneIs() {
        let store = makeStore()
        XCTAssertFalse(store.isOpenConversationOffline, "Nothing is paired")
        store.hasPairedBackend = true
        XCTAssertTrue(store.isOpenConversationOffline, "Paired, and not connected")

        store.isVerificationMode = true
        XCTAssertFalse(store.isOpenConversationOffline)
    }

    func testAnotherConversationStartsWithoutTheFailureOfTheLast() async {
        let store = makeStore()
        ArtifactsHost.answer.set(401, "host error")
        await store.refreshConversationOverview()
        XCTAssertNotNil(store.artifactsLoadFailure)

        store.selectCascade("cas-2")
        XCTAssertNil(store.artifactsLoadFailure)
    }

    func testAComputerThatHasNoArtifactsListIsNotAFailure() async {
        let store = makeStore()
        ArtifactsHost.answer.set(404, #"{"code":"unimplemented","message":"GetArtifactSnapshots is not implemented"}"#)
        await store.refreshConversationOverview()
        XCTAssertNil(store.artifactsLoadFailure)
    }

    func testPendingLocalDraftSkipsRemoteArtifactAndDiffRpcs() async {
        let store = makeStore()
        store.activeCascadeId = "cas-a1b2c3d4"
        store.stepsByCascadeId["cas-a1b2c3d4"] = [
            CascadeStep(
                cascadeId: "cas-a1b2c3d4",
                stepIndex: 0,
                type: .userInput,
                status: .pending,
                userInput: "Hello from brand new cloud draft"
            )
        ]
        ArtifactsHost.answer.set(404, #"[5,"not_found: trajectory not found"]"#)
        ArtifactsHost.changedFiles.set(404, #"[5,"not_found: trajectory not found"]"#)
        defer {
            ArtifactsHost.answer.set(200, "{}")
            ArtifactsHost.changedFiles.set(200, "{}")
        }

        await store.refreshConversationOverview()
        XCTAssertNil(store.artifactsLoadFailure, "Pending local draft must not fail with 404")
        XCTAssertNil(store.turnDiffLoadFailure, "Pending local draft must not fail diff load with 404")
        XCTAssertNil(store.artifactsSheetFailure(hasRows: false))
    }

    func testStreamedArtifactsAndDiffsPopulateStoreAndClearStaleFailures() async {
        let store = makeStore()
        ArtifactsHost.answer.set(504, "host error")
        await store.refreshConversationOverview()
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .noAnswer)

        let streamedArtifact = ArtifactSnapshot(
            artifactPath: "file:///brain/implementation_plan.md",
            title: "implementation_plan.md",
            summary: "Streamed plan",
            kind: .implementationPlan,
            content: "# Streamed",
            userFacing: true
        )
        let streamedDiff = FilePatchDiff(
            filePath: "src/App.swift",
            additions: 3,
            deletions: 1,
            lines: []
        )
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: "cas-1",
                steps: [],
                artifactSnapshots: [streamedArtifact],
                hasArtifactSnapshotsUpdate: true,
                trajectoryFileDiffs: [streamedDiff],
                hasTrajectoryFileDiffsUpdate: true
            )
        )

        XCTAssertEqual(store.activeArtifacts.count, 1)
        XCTAssertEqual(store.activeArtifacts.first?.summary, "Streamed plan")
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertEqual(store.activeTurnDiffs.count, 1)
        XCTAssertEqual(store.activeTurnDiffs.first?.filePath, "src/App.swift")
        XCTAssertNil(store.turnDiffLoadFailure)
    }

    func testDraftMigrationClearsStaleArtifactAndDiffFailures() {
        let store = makeStore()
        store.activeCascadeId = "cas-a1b2c3d4"
        store.artifactsLoadFailure = SheetListFailure(kind: .other, detail: "HTTP 404")
        store.turnDiffLoadFailure = DiffLoadFailure(kind: .other, detail: "HTTP 404")

        store.migrateCascadeSession(
            from: "cas-a1b2c3d4",
            to: "v1/default/jetski_remote_agents_3p_devbox/real-1"
        )

        XCTAssertEqual(store.activeCascadeId, "v1/default/jetski_remote_agents_3p_devbox/real-1")
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertNil(store.turnDiffLoadFailure)
    }

    func testDirectCloudGetTrajectoryFileDiffsCodecRoundTrips() {
        let req = DirectOnePlatformCodec.encodeGetTrajectoryFileDiffsRequest(
            conversationId: "v1/default/jetski_remote_agents_3p_devbox/real-1",
            fileUris: ["file:///repo/App.swift"]
        )
        XCTAssertFalse(req.isEmpty)

        // Build TrajectoryFileDiff { uri = 1, original_content = 2, modified_content = 3 } wrapped in field 1
        var diffMsg = Data()
        func appendString(_ field: UInt8, _ value: String, to target: inout Data) {
            let bytes = Data(value.utf8)
            target.append((field << 3) | 2)
            target.append(UInt8(bytes.count))
            target.append(bytes)
        }
        appendString(1, "file:///repo/App.swift", to: &diffMsg)
        appendString(2, "let a = 1\n", to: &diffMsg)
        appendString(3, "let a = 2\n", to: &diffMsg)

        var resp = Data()
        resp.append((1 << 3) | 2)
        resp.append(UInt8(diffMsg.count))
        resp.append(diffMsg)
        appendString(2, "file:///repo/Gone.swift", to: &resp)

        let decoded = DirectOnePlatformCodec.decodeGetTrajectoryFileDiffsResponse(resp)
        XCTAssertEqual(decoded.diffs.count, 1)
        XCTAssertEqual(decoded.diffs[0].uri, "file:///repo/App.swift")
        XCTAssertEqual(decoded.diffs[0].originalContent, "let a = 1\n")
        XCTAssertEqual(decoded.diffs[0].modifiedContent, "let a = 2\n")
        XCTAssertEqual(decoded.unavailableUris, ["file:///repo/Gone.swift"])
    }

    private func makeStore(channel: RemoteConnectionChannel = .directHost) -> AntigravitySessionStore {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [ArtifactsHost.self]
        let host = RemoteHostInstance(
            instanceId: "lan-dev",
            hostname: "dev-mac",
            version: "v2.38.0",
            channel: channel,
            endpointURL: URL(string: "http://127.0.0.1:9")!,
            certificateFingerprintSHA256: ""
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf",
            urlSession: URLSession(configuration: config)
        )
        store.activeCascadeId = "cas-1"
        return store
    }
}

/// Answers as told. A computer behind the relay is asked with another request, which counts to the others.
private final class ArtifactsHost: URLProtocol {
    final class Answer: @unchecked Sendable {
        private let lock = NSLock()
        private var current = (status: 200, body: "{}")

        func set(_ status: Int, _ body: String) {
            lock.withLock { current = (status, body) }
        }

        func get() -> (status: Int, body: String) {
            lock.withLock { current }
        }
    }

    static let answer = Answer()
    static let changedFiles = Answer()
    static let others = Answer()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let answer = switch request.url?.lastPathComponent {
        case "GetArtifactSnapshots": Self.answer.get()
        case "GetTrajectoryFileDiffs", "GetTurnDiff": Self.changedFiles.get()
        default: Self.others.get()
        }
        guard let url = request.url,
              let response = HTTPURLResponse(
                  url: url,
                  statusCode: answer.status,
                  httpVersion: nil,
                  headerFields: ["Content-Type": "application/json"]
              ) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(answer.body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
