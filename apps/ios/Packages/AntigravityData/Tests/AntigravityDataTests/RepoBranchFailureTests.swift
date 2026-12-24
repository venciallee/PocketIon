import XCTest
@testable import AntigravityData

/// The same cases as `RepoBranchFailureTest.kt`, for the store of the iPhone app.
@MainActor
final class RepoBranchFailureTests: XCTestCase {
    private static let repo = "file:///Users/alex/code/ledger-svc"
    private static let repos = """
    {"repos":[{"repoUri":"\(repo)","branches":[{"name":"main","isCurrentBranch":true},{"name":"feat/a"}]}]}
    """

    override func setUp() async throws {
        BranchesHost.answer.onRequest = nil
    }

    func testSaysWhyThereAreNoBranches() async {
        func kindAfter(_ status: Int, _ body: String = "host error") async -> SheetListFailure.Kind? {
            let store = makeStore()
            BranchesHost.answer.set(status, body)
            let snapshot = await store.refreshRepoBranches(repoUri: Self.repo, forceRefresh: true)
            XCTAssertNil(snapshot)
            XCTAssertTrue(store.loadingRepoBranchKeys.isEmpty, "Nothing waits any more")
            return failure(in: store)?.kind
        }
        let timedOut = await kindAfter(504)
        XCTAssertEqual(timedOut, .noAnswer)
        let unauthorized = await kindAfter(401)
        XCTAssertEqual(unauthorized, .signIn)
        let forbidden = await kindAfter(403)
        XCTAssertEqual(forbidden, .signIn)
        let noRepository = await kindAfter(200, #"{"repos":[]}"#)
        XCTAssertNil(noRepository, "A folder without a repository isn't a failure")
        let tooOld = await kindAfter(404, #"{"code":"unimplemented","message":"GetRepoInfos is not implemented"}"#)
        XCTAssertNil(tooOld)
    }

    func testWithNobodyToAskItDoesNotWaitForever() async {
        let store = makeStore()
        store.rpcClient = nil
        await store.refreshRepoBranches(repoUri: Self.repo)
        XCTAssertEqual(failure(in: store)?.kind, .noAnswer)

        let unreachable = makeStore()
        unreachable.adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: "lan-dev", unreachable: true)
        await unreachable.refreshRepoBranches(repoUri: Self.repo, instanceUuidOverride: "lan-dev", isScreenVisible: false)
        XCTAssertNil(failure(in: unreachable, instanceUuid: "lan-dev"), "Nobody looks")
        await unreachable.refreshRepoBranches(repoUri: Self.repo, instanceUuidOverride: "lan-dev", forceRefresh: true)
        XCTAssertEqual(failure(in: unreachable, instanceUuid: "lan-dev")?.kind, .noAnswer)

        let verification = makeStore()
        verification.rpcClient = nil
        verification.isVerificationMode = true
        await verification.refreshRepoBranches(repoUri: Self.repo)
        XCTAssertNil(failure(in: verification))
    }

    func testTheFailureStaysUntilTheNextLoadHasEnded() async {
        let store = makeStore()
        BranchesHost.answer.set(200, Self.repos)
        await store.refreshRepoBranches(repoUri: Self.repo)
        BranchesHost.answer.set(504, "host error")
        await store.refreshRepoBranches(repoUri: Self.repo, forceRefresh: true)
        XCTAssertEqual(store.cachedRepoBranches(forRepoUri: Self.repo)?.branches.count, 2, "What was there stays")
        XCTAssertEqual(failure(in: store)?.kind, .noAnswer)

        BranchesHost.answer.set(200, Self.repos)
        let asked = expectation(description: "The computer was asked again")
        BranchesHost.answer.onRequest = { asked.fulfill() }
        BranchesHost.answer.hold()
        let retry = Task { await store.refreshRepoBranches(repoUri: Self.repo, forceRefresh: true) }
        await fulfillment(of: [asked], timeout: 5)
        XCTAssertEqual(failure(in: store)?.kind, .noAnswer)
        BranchesHost.answer.release()
        _ = await retry.value
        XCTAssertNil(failure(in: store))
    }

    func testAnotherComputerStartsWithoutTheFailureOfTheLast() async {
        let store = makeStore()
        BranchesHost.answer.set(504, "host error")
        await store.refreshRepoBranches(repoUri: Self.repo)
        XCTAssertNotNil(failure(in: store))
        store.resetRepoBranchesCache()
        XCTAssertNil(failure(in: store))
    }

    private func failure(in store: AntigravitySessionStore, instanceUuid: String? = nil) -> SheetListFailure? {
        store.repoBranchFailureByKey[RepoBranchesSnapshot.cacheKey(repoUri: Self.repo, instanceUuid: instanceUuid)]
    }

    private func makeStore() -> AntigravitySessionStore {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [BranchesHost.self]
        let host = RemoteHostInstance(
            instanceId: "lan-dev",
            hostname: "dev-mac",
            version: "v2.38.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:9")!,
            certificateFingerprintSHA256: ""
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf",
            urlSession: URLSession(configuration: config)
        )
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        return store
    }
}

/// Answers `GetRepoInfos` as told, at once or when it is let go.
private final class BranchesHost: URLProtocol, @unchecked Sendable {
    final class Answer: @unchecked Sendable {
        private let lock = NSLock()
        private var current = (status: 200, body: "{}")
        private var isHolding = false
        private var waiting: [() -> Void] = []
        private var requested: (@Sendable () -> Void)?

        var onRequest: (@Sendable () -> Void)? {
            get { lock.withLock { requested } }
            set { lock.withLock { requested = newValue } }
        }

        func set(_ status: Int, _ body: String) {
            lock.withLock { current = (status, body) }
        }

        func get() -> (status: Int, body: String) {
            lock.withLock { current }
        }

        func hold() {
            lock.withLock { isHolding = true }
        }

        func whenFree(_ send: @escaping () -> Void) {
            let isFree = lock.withLock {
                if isHolding { waiting.append(send) }
                return !isHolding
            }
            if isFree { send() }
        }

        func release() {
            let sends = lock.withLock {
                defer { waiting = [] }
                isHolding = false
                return waiting
            }
            sends.forEach { $0() }
        }
    }

    static let answer = Answer()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard request.url?.lastPathComponent == "GetRepoInfos" else { return send((200, "{}")) }
        Self.answer.onRequest?()
        Self.answer.whenFree { [self] in send(Self.answer.get()) }
    }

    override func stopLoading() {}

    private func send(_ answer: (status: Int, body: String)) {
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
}
