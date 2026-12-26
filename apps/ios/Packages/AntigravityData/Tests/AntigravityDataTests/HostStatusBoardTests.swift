import XCTest
@testable import AntigravityData

/// Kotlin twins: `HostStatusBoardTest.kt` and `HostStatusPresenterTest.kt`.
@MainActor
final class HostStatusBoardTests: XCTestCase {
    private let scopeA = AgentsHostFilterScope.localHost(id: "a", name: "Studio")
    private let scopeB = AgentsHostFilterScope.localHost(id: "b", name: "Laptop")
    private let wifi = NetworkReachabilityStatus.satisfied(interfaceFingerprint: "wifi", isExpensive: false, isConstrained: false)
    private let directComputer = RemoteHostInstance(instanceId: "a", hostname: "Studio", channel: .directHost,
                                                    endpointURL: URL(string: "http://127.0.0.1:9")!, isOnline: true)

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
        let trying: [(isPicked: Bool, start: (AntigravitySessionStore) -> Void)] = [
            (false, { $0.isLiveBackendConnected = false; $0.isConnectingToBackend = true }),
            (false, { $0.isLiveBackendConnected = false; $0.connectionLifecyclePhase = .connecting }),
            (true, { $0.isSwitchingHost = true }),
            (true, { $0.isVerifyingSelectedHost = true })
        ]
        for (isPicked, start) in trying {
            let store = makeStore(["a": .syncing, "b": .fresh])
            start(store)
            XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.trying, isPicked: isPicked))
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
        // Without the relay nothing else carries the cloud.
        store.activeHost = directComputer
        XCTAssertEqual(store.hostStatusInput(for: .antigravityCloud).fact, .trying)
        store.activeHost = store.hosts[0]
        store.isCloudOnline = false
        XCTAssertEqual(store.hostStatusInput(for: .antigravityCloud).fact, .trying)
    }

    func testAComputerThatConnectsSaysNothingAboutTheOthers() {
        let store = makeStore(["a": .fresh, "b": .fresh])
        store.isLiveBackendConnected = false
        store.isConnectingToBackend = true
        XCTAssertEqual(store.displaySyncState(for: .allHosts), .syncing)
        XCTAssertEqual(store.displaySyncState(for: .allHosts, isConnectingCounted: false), .fresh)
        XCTAssertEqual(store.hostStatusInput(for: .allHosts), .init(.online))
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

    /// Connecting is for the first time and for a computer that was picked. Any other computer was there before.
    func testATriedComputerIsReconnectingUnlessItIsNew() {
        func said(_ facts: [HostStatusInput]) -> [HostStatusReason] {
            var board = HostStatusBoard()
            return facts.enumerated().map { index, fact in
                board = board.next(["host:a": fact], now: Int64(index) * 400)
                board = board.next(["host:a": fact], now: Int64(index) * 400 + 300)
                return board.shown["host:a"]!.reason
            }
        }
        XCTAssertEqual(said([.init(.trying), .init(.trying)]), [.none, .none])
        XCTAssertEqual(said([.init(.online), .init(.trying), .init(.trying)]), [.none, .reconnecting, .reconnecting])
        XCTAssertEqual(said([.init(.offline), .init(.trying)]), [.none, .reconnecting])
        XCTAssertEqual(said([.init(.offline, .noNetwork), .init(.trying)]), [.noNetwork, .reconnecting])
        XCTAssertEqual(said([.init(.online), .init(.trying, isPicked: true), .init(.trying)]), [.none, .none, .none])
        XCTAssertEqual(said([.init(.trying, .reconnecting), .init(.trying, isPicked: true)]), [.reconnecting, .none])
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
        store.handleNetworkPathChange(.unsatisfied)
        ask(at: 1_000)
        ask(at: 1_300)
        store.handleNetworkPathChange(wifi)
        store.networkPathReconnectTask?.cancel()
        ask(at: 20_000)
        store.isLiveBackendConnected = true
        store.connectionLifecyclePhase = .onlineIdle
        store.kmpDisplayStatusByHost = ["a": .syncing, "b": .fresh]
        ask(at: 21_000)
        store.kmpDisplayStatusByHost = ["a": .fresh, "b": .fresh]
        ask(at: 22_000)
        XCTAssertEqual(shown, [
            .init(.online), .init(.offline, .noNetwork), .init(.trying, .reconnecting), .init(.catchingUp), .init(.online)
        ])
        XCTAssertNil(board.wakeAtMs)
    }

    /// The app connects again by itself, without a word in the raw state: what decides something must not change.
    func testTheAutomaticReconnectAfterALostNetworkIsARing() async {
        for host in [makeStore().hosts[0], directComputer] {
            let store = makeStore(["a": .unavailable, "b": .fresh])
            store.activeHost = host
            store.handleNetworkPathChange(.unsatisfied)
            XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.offline, .noNetwork))
            XCTAssertNotNil(store.connectionErrorText)

            store.handleNetworkPathChange(wifi)
            XCTAssertNil(store.connectionErrorText, "The phone isn't offline any more")
            XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.trying), "\(host.channel)")
            XCTAssertFalse(store.isConnectingToBackend)
            XCTAssertEqual(store.displaySyncState(for: scopeA), .unavailable)

            // Another try takes over from the first one, and the first one's end is not the end.
            let first = store.networkPathReconnectTask
            store.handleNetworkPathChange(.satisfied(interfaceFingerprint: "cellular", isExpensive: true, isConstrained: false))
            await first?.value
            XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.trying), "\(host.channel)")

            // Nobody answered.
            store.networkHandoffSettleSeconds = 0
            store.handleNetworkPathChange(wifi)
            await store.networkPathReconnectTask?.value
            XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.offline), "\(host.channel)")
        }
    }

    func testTheFirstAnswerEndsTheRing() {
        let store = makeStore(["a": .fresh, "b": .fresh])
        store.handleNetworkPathChange(.unsatisfied)
        store.handleNetworkPathChange(wifi)
        store.networkPathReconnectTask?.cancel()
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 1, nextRetrySeconds: 3)
        store.kmpDisplayStatusByHost = ["a": .unavailable]
        XCTAssertEqual(store.hostStatusInput(for: scopeA), .init(.offline))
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

    /// Nobody looked meanwhile, so a wait that ran when the app went away starts anew.
    func testAWaitDoesNotGoOnInTheBackground() async {
        for fact in [HostFact.behind, .late] {
            let clock = ManualClock()
            let presenter = clock.presenter()
            presenter.update(["all": .init(.online)])
            presenter.update(["all": .init(fact)])
            await clock.waitForSleep(of: 2_000)
            presenter.update(nil)
            await clock.settle()
            clock.now += 60_000
            presenter.update(["all": .init(fact)])
            XCTAssertEqual(presenter.shown["all"]?.state, .online, "\(fact)")
            await clock.waitForSleep(of: 2_000)
            await clock.finishSleep()
            XCTAssertEqual(presenter.shown["all"]?.state, .syncing, "\(fact)")
        }
    }

    func testWhatIsShownStaysOnTheWayBack() async {
        let clock = ManualClock()
        let presenter = clock.presenter()
        presenter.update(["all": .init(.late)])
        await clock.waitForSleep(of: 2_000)
        await clock.finishSleep()
        await clock.waitForSleep(of: 8_000)
        presenter.update(nil)
        await clock.settle()
        XCTAssertEqual(presenter.shown["all"]?.state, .syncing)
        clock.now += 60_000
        presenter.update(["all": .init(.late)])
        XCTAssertEqual(presenter.shown["all"]?.state, .syncing)
        await clock.waitForSleep(of: 10_000)
        await clock.finishSleep()
        XCTAssertEqual(presenter.shown["all"]?.state, .delayed)
    }

    /// Settings explains a loss only when the loss is shown.
    func testAShortLossIsNotExplained() async {
        let clock = ManualClock()
        let store = makeStore(["a": .fresh, "b": .fresh])
        store.hostStatusPresenter = clock.presenter()
        store.startHostStatusUpdates()
        XCTAssertFalse(store.isHostLossTooShortToShow(for: scopeA))
        store.isDeviceNetworkReachable = false
        XCTAssertTrue(store.isHostLossTooShortToShow(for: scopeA))
        await clock.waitForSleep(of: 300)
        XCTAssertTrue(store.isHostLossTooShortToShow(for: scopeA))
        await clock.finishSleep()
        XCTAssertFalse(store.isHostLossTooShortToShow(for: scopeA))
        XCTAssertEqual(store.shownHostStatus(for: scopeA), HostStatusShown(.offline, .noNetwork))
    }

    /// The words, the pill and Send are about the same computer: they never contradict each other.
    func testAPageThatWasNotSentSaysOfflineOnlyWhileSendIsOff() {
        func page(_ shown: HostStatusShown, blocked: Bool, tooShort: Bool = false, internet: Bool = true) -> HostStatusShown {
            shown.forUnsentPage(isSendBlocked: blocked, isTooShortToShow: tooShort, hasInternet: internet)
        }
        let online = HostStatusShown(.online)
        let trying = HostStatusShown(.trying, .reconnecting)
        let signedOut = HostStatusShown(.offline, .signIn)
        let offline = HostStatusShown(.offline)
        let noNetwork = HostStatusShown(.offline, .noNetwork)

        XCTAssertEqual(page(online, blocked: false), online)
        XCTAssertEqual(page(trying, blocked: false), trying)
        XCTAssertEqual(page(noNetwork, blocked: false), online, "it is back, and still shown as gone")
        XCTAssertEqual(page(online, blocked: true, tooShort: true, internet: false), online, "over in a moment")
        XCTAssertEqual(page(online, blocked: true), offline)
        XCTAssertEqual(page(trying, blocked: true), offline)
        XCTAssertEqual(page(signedOut, blocked: true), signedOut)
        XCTAssertEqual(page(signedOut, blocked: true, internet: false), noNetwork)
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
