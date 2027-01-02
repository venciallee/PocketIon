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

    func testNewConversationClearsPreviousArtifactsDiffsAndOverviewWithoutLeaking() async {
        let store = makeStore()
        let diffJson = """
        {"files":[{"filePath":"Sources/Monitor.swift","additions":12,"deletions":2,"hunks":[]}]}
        """
        ArtifactsHost.answer.set(200, Self.plan)
        ArtifactsHost.changedFiles.set(200, diffJson)
        defer {
            ArtifactsHost.answer.set(200, "{}")
            ArtifactsHost.changedFiles.set(200, "{}")
        }

        await store.refreshConversationOverview()
        XCTAssertEqual(store.activeArtifacts.count, 1)
        XCTAssertEqual(store.activeTurnDiffs.count, 1)
        XCTAssertEqual(store.conversationOverview.artifacts.count, 1)
        XCTAssertEqual(store.conversationOverview.modifiedFiles, ["Sources/Monitor.swift"])

        // Creating a brand-new conversation must immediately wipe the previous chat's artifacts & diffs.
        let draftId = store.createConversationInProject("demo-repo", title: "New chat")
        XCTAssertTrue(AntigravitySessionStore.isOptimisticLocalDraftId(draftId))
        XCTAssertTrue(store.activeArtifacts.isEmpty, "New conversation must not inherit previous artifacts")
        XCTAssertTrue(store.activeTurnDiffs.isEmpty, "New conversation must not inherit previous diffs")
        XCTAssertTrue(store.conversationOverview.artifacts.isEmpty)
        XCTAssertTrue(store.conversationOverview.modifiedFiles.isEmpty)
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertNil(store.turnDiffLoadFailure)

        // Refreshing the unsent local draft must not hit the server or surface a failure even if the host errors.
        ArtifactsHost.answer.set(500, "not found")
        ArtifactsHost.changedFiles.set(500, "not found")
        await store.refreshConversationOverview()
        XCTAssertTrue(store.activeArtifacts.isEmpty)
        XCTAssertTrue(store.activeTurnDiffs.isEmpty)
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertNil(store.turnDiffLoadFailure)
        XCTAssertTrue(store.hasReadArtifacts)
    }

    func testCanonicalCloudIdUpdateKeepsSameConversationArtifactsWhileOtherConversationClearsThem() async {
        let store = makeStore()
        store.activeCascadeId = "cas-cloud-123"
        ArtifactsHost.answer.set(200, Self.plan)
        defer { ArtifactsHost.answer.set(200, "{}") }
        await store.refreshConversationOverview()
        XCTAssertEqual(store.activeArtifacts.count, 1)

        // Canonicalizing the same Cloud conversation ID keeps its artifacts intact.
        store.activeCascadeId = "conversations/cas-cloud-123"
        XCTAssertEqual(store.activeArtifacts.count, 1)

        // Switching to an automation pending draft (blank activeCascadeId) wipes them immediately.
        store.activeCascadeId = ""
        XCTAssertTrue(store.activeArtifacts.isEmpty)
        XCTAssertTrue(store.conversationOverview.artifacts.isEmpty)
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
