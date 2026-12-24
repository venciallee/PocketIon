import XCTest
@testable import AntigravityData

/// A list that could not be read never looks like an empty one. The same cases as `ListLoadFailureTest.kt`.
@MainActor
final class ListLoadFailureTests: XCTestCase {
    private let cascade = "cas-list"
    private let repo = "file:///Users/dev/workspace/sample-svc"
    private let oneArtifact =
        ##"{"artifactSnapshots":[{"artifactAbsoluteUri":"file:///Users/dev/brain/plan.md","artifactName":"plan.md","content":"# Plan"}]}"##

    override func tearDown() async throws {
        ListLoadURLProtocol.answers.reset()
    }

    func testArtifactsThatCouldNotBeReadSayWhy() async {
        let store = makeStore()

        await load(store, artifacts: (403, "host error"))
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .auth)
        XCTAssertFalse(store.hasReadArtifacts)

        await load(store, artifacts: (502, "host error"))
        XCTAssertEqual(store.artifactsLoadFailure?.kind, .other)
        XCTAssertFalse(store.hasReadArtifacts)

        await load(store, artifacts: (200, "{}"))
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertTrue(store.hasReadArtifacts)
        XCTAssertTrue(store.activeArtifacts.isEmpty)
    }

    func testAHostWithoutTheMethodHasNoFailure() async {
        let store = makeStore()
        await load(store, artifacts: (404, #"{"code":"unimplemented","message":"not implemented"}"#))
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertTrue(store.hasReadArtifacts)
    }

    func testAFailedReadKeepsTheArtifactsOfThisConversationOnly() async {
        let store = makeStore()
        await load(store, artifacts: (200, oneArtifact))
        XCTAssertEqual(store.activeArtifacts.count, 1)

        await load(store, artifacts: (502, "host error"))
        XCTAssertEqual(store.activeArtifacts.count, 1)
        XCTAssertNotNil(store.artifactsLoadFailure)

        store.activeCascadeId = "cas-other"
        await load(store, artifacts: (502, "host error"))
        XCTAssertTrue(store.activeArtifacts.isEmpty)
        XCTAssertNotNil(store.artifactsLoadFailure)

        store.selectCascade("cas-third")
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertFalse(store.hasReadArtifacts)
    }

    func testAReadThatWasCancelledChangesNothing() async {
        let store = makeStore()
        await load(store, artifacts: (200, oneArtifact))
        ListLoadURLProtocol.answers.cancelArtifacts()
        await store.loadLiveArtifactsAndDiffs(forceRefresh: true)
        XCTAssertEqual(store.activeArtifacts.count, 1)
        XCTAssertNil(store.artifactsLoadFailure)
        XCTAssertTrue(store.hasReadArtifacts)
    }

    func testBranchesThatWereRefusedAreToldFromBranchesThatFailed() async {
        let store = makeStore()
        let key = RepoBranchesSnapshot.cacheKey(repoUri: repo, instanceUuid: nil)

        ListLoadURLProtocol.answers.set(everythingElse: (401, "host error"))
        await store.refreshRepoBranches(repoUri: repo, forceRefresh: true)
        XCTAssertNotNil(store.repoBranchErrorByKey[key])
        XCTAssertTrue(store.repoBranchRefusedKeys.contains(key))

        ListLoadURLProtocol.answers.set(everythingElse: (502, "host error"))
        await store.refreshRepoBranches(repoUri: repo, forceRefresh: true)
        XCTAssertNotNil(store.repoBranchErrorByKey[key])
        XCTAssertTrue(store.repoBranchRefusedKeys.isEmpty)
    }

    func testAHostWithoutBranchesHasAnswered() async {
        let store = makeStore()
        ListLoadURLProtocol.answers.set(everythingElse: (502, "host error"))
        await store.refreshRepoBranches(repoUri: repo, forceRefresh: true)
        XCTAssertNil(store.cachedRepoBranches(forRepoUri: repo))

        ListLoadURLProtocol.answers.set(everythingElse: (200, "{}"))
        await store.refreshRepoBranches(repoUri: repo, forceRefresh: true)
        XCTAssertEqual(store.cachedRepoBranches(forRepoUri: repo)?.branches, [])
        XCTAssertTrue(store.repoBranchErrorByKey.isEmpty)
    }

    private func load(_ store: AntigravitySessionStore, artifacts: (Int, String)) async {
        ListLoadURLProtocol.answers.set(artifacts: artifacts)
        await store.loadLiveArtifactsAndDiffs(forceRefresh: true)
    }

    private func makeStore() -> AntigravitySessionStore {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [ListLoadURLProtocol.self]
        let host = RemoteHostInstance(
            instanceId: "lan-dev",
            hostname: "dev-mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18931")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.rpcClient = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: URLSession(configuration: config))
        store.activeCascadeId = cascade
        return store
    }
}

private final class ListLoadAnswers: @unchecked Sendable {
    private let lock = NSLock()
    private var artifacts: (Int, String)? = (200, "{}")
    private var everythingElse: (Int, String) = (200, "{}")

    func set(artifacts: (Int, String)) { lock.withLock { self.artifacts = artifacts } }
    func set(everythingElse: (Int, String)) { lock.withLock { self.everythingElse = everythingElse } }
    func cancelArtifacts() { lock.withLock { artifacts = nil } }
    func reset() {
        set(artifacts: (200, "{}"))
        set(everythingElse: (200, "{}"))
    }

    /// nil: the request is cancelled.
    func answer(to url: URL) -> (Int, String)? {
        lock.withLock { url.path.contains("GetArtifactSnapshots") ? artifacts : everythingElse }
    }
}

private final class ListLoadURLProtocol: URLProtocol {
    static let answers = ListLoadAnswers()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url, let (status, body) = Self.answers.answer(to: url),
              let response = HTTPURLResponse(
                  url: url, statusCode: status, httpVersion: nil, headerFields: ["Content-Type": "application/json"]
              ) else {
            client?.urlProtocol(self, didFailWithError: URLError(.cancelled))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
