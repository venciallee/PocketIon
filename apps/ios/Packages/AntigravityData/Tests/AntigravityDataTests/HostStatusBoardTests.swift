import XCTest
@testable import AntigravityData

/// Kotlin twins: `HostStatusBoardTest.kt` and `HostStatusPresenterTest.kt`.
@MainActor
final class HostStatusBoardTests: XCTestCase {
    private let scopeA = AgentsHostFilterScope.localHost(id: "a", name: "Studio")
    private let scopeB = AgentsHostFilterScope.localHost(id: "b", name: "Laptop")

    private func makeStore(_ states: [String: HostBusinessSyncState] = [:]) -> AntigravitySessionStore {
        let hosts = [("a", "Studio"), ("b", "Laptop")].map { id, name in
            RemoteHostInstance(instanceId: id, hostname: name, channel: .cloudRelay,
                               endpointURL: URL(string: "https://example.invalid/r/\(id)")!, isOnline: true)
        }
        let store = AntigravitySessionStore(hosts: hosts, activeHost: hosts[0], createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.isConnectingToBackend = false
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.availableRelayInstances = hosts.map { RelayInstanceInfo(uuid: $0.instanceId, name: $0.hostname, status: .connected) }
        store.selectedHostScope = scopeA
        store.isVerifyingSelectedHost = false
        store.isSwitchingHost = false
        store.kmpDisplayStatusByHost = states
        return store
    }

    // MARK: Facts

    func testEveryKnownStateIsAFact() {
        let facts: [(HostBusinessSyncState, HostStatusInput)] = [
            (.fresh, .init(.online)), (.unknown, .init(.behind)), (.syncing, .init(.behind)), (.stale, .init(.late)),
            (.degraded, .init(.late)), (.reconnecting, .init(.trying, .reconnecting)), (.unavailable, .init(.offline))
        ]
        for (state, input) in facts { XCTAssertEqual(makeStore(["a": state]).hostStatusInput(for: scopeA), input, "\(state)") }
    }

    func testConnectingWinsOverSyncingForTheSelectedComputerOnly() {
        let trying: [(AntigravitySessionStore) -> Void] = [
            { $0.isLiveBackendConnected = false; $0.isConnectingToBackend = true },
            { $0.isLiveBackendConnected = false; $0.connectionLifecyclePhase = .connecting },
            { $0.isSwitchingHost = true },
            { $0.isVerifyingSelectedHost = true }
        ]
        for start in trying {
            let store = makeStore(["a": .syncing, "b": .fresh])
            start(store)
            XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.trying))
            XCTAssertEqual(store.hostStatusInput(for: scopeB), .init(.online))
        }
        // A connection that is there already is no reason for a ring.
        let connected = makeStore(["a": .syncing])
        connected.isConnectingToBackend = true
        XCTAssertEqual(connected.hostStatusInput(for: scopeA), .init(.behind))
    }

    func testTheCloudDoesNotWaitForAComputer() {
        let store = makeStore()
        store.selectedHostScope = .antigravityCloud
        store.isVerifyingSelectedHost = false
        store.isLiveBackendConnected = false
        store.isConnectingToBackend = true
        XCTAssertEqual(store.hostStatusInput(for: .antigravityCloud).fact, .online)
        store.isCloudOnline = false
        XCTAssertEqual(store.hostStatusInput(for: .antigravityCloud).fact, .trying)
    }

    func testOfflineKeepsItsReason() {
        let noNetwork = makeStore(["a": .fresh])
        noNetwork.isDeviceNetworkReachable = false
        noNetwork.isConnectingToBackend = true
        XCTAssertEqual(noNetwork.hostStatusInput(for: scopeA), .init(.offline, .noNetwork))
        let signedOut = makeStore(["a": .fresh])
        signedOut.isCloudReauthRequired = true
        XCTAssertEqual(signedOut.hostStatusInput(for: scopeA), .init(.offline, .signIn))
    }

    func testWithoutAComputerNothingIsWrong() {
        let store = makeStore(["a": .unavailable])
        store.hasPairedBackend = false
        XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.online))
        store.hasPairedBackend = true
        store.isVerificationMode = true
        XCTAssertEqual(store.shownHostStatus(for: scopeA), HostStatusShown(.online))
    }

    func testAllComputersAreDelayedOnlyIfOneOfThemIs() {
        func all(_ a: HostBusinessSyncState, _ b: HostBusinessSyncState) -> HostBusinessSyncState {
            makeStore(["a": a, "b": b]).displaySyncState(for: .allHosts)
        }
        XCTAssertEqual(all(.fresh, .fresh), .fresh)
        XCTAssertEqual(all(.fresh, .syncing), .syncing)
        XCTAssertEqual(all(.fresh, .reconnecting), .syncing)
        XCTAssertEqual(all(.fresh, .degraded), .degraded)
        XCTAssertEqual(all(.stale, .syncing), .degraded)
        XCTAssertEqual(all(.stale, .stale), .stale)
        // One that refuses the app stays visible.
        XCTAssertEqual(all(.fresh, .unavailable), .degraded)
    }

    // MARK: The board

    func testOneFreshAndOneSyncingComputerAreNeverDelayed() {
        let inputs = makeStore(["a": .fresh, "b": .syncing]).hostStatusInputs()
        var board = HostStatusBoard().next(inputs, now: 0)
        while let wakeAt = board.wakeAtMs {
            XCTAssertFalse(board.shown.values.contains { $0.state == .delayed })
            board = board.next(inputs, now: wakeAt)
        }
        XCTAssertEqual(board.shown["all"]?.state, .syncing)
        XCTAssertEqual(board.shown["host:a"]?.state, .online)
        XCTAssertEqual(board.shown["host:b"]?.state, .syncing)
    }

    func testTheWaitBelongsToTheComputer() {
        let store = makeStore(["a": .fresh, "b": .syncing])
        let waited = HostStatusBoard().next(store.hostStatusInputs(), now: 0).next(store.hostStatusInputs(), now: 2_000)
        store.selectedHostScope = scopeB
        store.isVerifyingSelectedHost = false
        // Picking the other one doesn't start its wait again.
        let other = waited.next(store.hostStatusInputs(), now: 2_100)
        XCTAssertEqual(other.shown[scopeB.statusKey]?.state, .syncing)
        XCTAssertEqual(other.shown[scopeA.statusKey]?.state, .online)
    }

    func testARingThatIsHeldKeepsItsReason() {
        let ring = HostStatusBoard().next(["host:a": .init(.trying, .reconnecting)], now: 0)
        let held = ring.next(["host:a": .init(.online)], now: 100)
        XCTAssertEqual(held.shown["host:a"], HostStatusShown(.trying, .reconnecting))
        XCTAssertEqual(held.wakeAtMs, 500)
        let online = held.next(["host:a": .init(.online)], now: 500)
        XCTAssertEqual(online.shown["host:a"], HostStatusShown(.online))
        XCTAssertNil(online.wakeAtMs)
        // A network that is gone for less than the wait leaves no trace of its reason.
        XCTAssertEqual(online.next(["host:a": .init(.offline, .noNetwork)], now: 1_000).shown["host:a"], HostStatusShown(.online))
    }

    /// Offline, ring, halo, Online: each once.
    func testANetworkThatGoesAndComesBackShowsEachStateOnce() {
        let store = makeStore(["a": .fresh, "b": .fresh])
        var board = HostStatusBoard()
        var shown: [HostStatusShown] = []
        func ask(at now: Int64) {
            board = board.next(store.hostStatusInputs(), now: now)
            if let state = board.shown[scopeA.statusKey], shown.last != state { shown.append(state) }
        }
        ask(at: 0)
        store.isDeviceNetworkReachable = false
        store.isLiveBackendConnected = false
        ask(at: 1_000)
        ask(at: 1_300)
        store.isDeviceNetworkReachable = true
        store.isConnectingToBackend = true
        ask(at: 20_000)
        store.isLiveBackendConnected = true
        store.isConnectingToBackend = false
        store.kmpDisplayStatusByHost = ["a": .syncing, "b": .fresh]
        ask(at: 21_000)
        store.kmpDisplayStatusByHost = ["a": .fresh, "b": .fresh]
        ask(at: 22_000)
        XCTAssertEqual(shown, [.init(.online), .init(.offline, .noNetwork), .init(.trying), .init(.catchingUp), .init(.online)])
        XCTAssertNil(board.wakeAtMs)
    }

    func testARemovedComputerIsForgotten() {
        let board = HostStatusBoard().next(["host:a": .init(.online), "host:b": .init(.behind)], now: 0)
        XCTAssertEqual(Set(board.next(["host:a": .init(.online)], now: 100).shown.keys), ["host:a"])
    }

    func testAComputerWithoutAnIdIsKnownByItsName() {
        XCTAssertEqual(AgentsHostFilterScope.localHost(id: "", name: "Studio").statusKey, "host:Studio")
    }

    // MARK: The store

    func testTheStoreFollowsWhatIsKnownAndWakesUpOnce() async {
        let clock = ManualClock()
        let store = makeStore(["a": .fresh, "b": .fresh])
        store.hostStatusPresenter = clock.presenter()
        store.startHostStatusUpdates()
        XCTAssertEqual(store.shownHostStatus(for: scopeA).state, .online)

        store.kmpDisplayStatusByHost = ["a": .syncing, "b": .fresh]
        await clock.waitForSleep(of: 2_000)
        XCTAssertEqual(store.shownHostStatus(for: scopeA).state, .online)
        await clock.finishSleep()
        XCTAssertEqual(store.shownHostStatus(for: scopeA).state, .syncing)
        XCTAssertEqual(clock.sleeping, [])
    }

    func testTheBackgroundAsksNothingAndTheWayBackAsksOnce() async {
        let clock = ManualClock()
        let presenter = clock.presenter()
        presenter.update(["all": .init(.online)])
        presenter.update(["all": .init(.late)])
        await clock.waitForSleep(of: 2_000)
        presenter.update(nil)
        await clock.settle()
        XCTAssertEqual(clock.sleeping, [])
        let reads = clock.reads
        clock.now += 60_000
        await clock.settle()
        XCTAssertEqual(clock.reads, reads)
        XCTAssertEqual(presenter.shown["all"]?.state, .online)
        presenter.update(["all": .init(.online)])
        XCTAssertEqual(clock.reads, reads + 1)
        XCTAssertEqual(presenter.shown["all"]?.state, .online)
    }

    func testTheSameFactAgainAsksNothing() {
        let clock = ManualClock()
        let presenter = clock.presenter()
        for _ in 0..<5 { presenter.update(["all": .init(.online)]) }
        XCTAssertEqual(clock.reads, 1)
    }
}

/// Time stands still until the test moves it.
@MainActor
private final class ManualClock {
    var now: Int64 = 0
    private(set) var reads = 0
    private var sleepers: [(id: Int, until: Int64, length: Int64, wake: CheckedContinuation<Void, any Error>)] = []
    private var lastId = 0

    var sleeping: [Int64] { sleepers.map(\.length) }

    func presenter() -> HostStatusPresenter {
        HostStatusPresenter(nowMs: { self.reads += 1; return self.now }, sleep: { try await self.sleep($0) })
    }

    private func sleep(_ length: Int64) async throws {
        lastId += 1
        let id = lastId
        try await withTaskCancellationHandler {
            try Task.checkCancellation()
            try await withCheckedThrowingContinuation { sleepers.append((id, now + length, length, $0)) }
        } onCancel: {
            Task { @MainActor in self.cancel(id) }
        }
    }

    private func cancel(_ id: Int) {
        guard let index = sleepers.firstIndex(where: { $0.id == id }) else { return }
        sleepers.remove(at: index).wake.resume(throwing: CancellationError())
    }

    func waitForSleep(of length: Int64, file: StaticString = #filePath, line: UInt = #line) async {
        for _ in 0..<1_000 where sleeping != [length] { await Task.yield() }
        XCTAssertEqual(sleeping, [length], file: file, line: line)
    }

    func finishSleep() async {
        guard !sleepers.isEmpty else { return XCTFail("Nobody sleeps") }
        let sleeper = sleepers.removeFirst()
        now = sleeper.until
        sleeper.wake.resume()
        await settle()
    }

    func settle() async {
        for _ in 0..<100 { await Task.yield() }
    }
}
