import Foundation
import Testing
@testable import AntigravityData

/// What a pull on Home and in the sidebar says when it ends. Kotlin twin: `PullToRefreshResultTest`.
@MainActor
struct PullToRefreshResultTests {
    enum Pull: CaseIterable {
        case home, sidebar

        @MainActor
        func run(on store: AntigravitySessionStore) async {
            switch self {
            case .home: await store.refreshFromHomePull()
            case .sidebar: await store.refreshFromDrawerPull()
            }
        }
    }

    private func makeStore(isOnline: Bool = true) -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: "demo-host", hostname: "MacBook Pro", channel: .cloudRelay,
            endpointURL: URL(string: "https://example.org")!, isOnline: isOnline
        )
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let store = AntigravitySessionStore(
            hosts: [host], activeHost: host, projectionStore: LocalProjectionStore(storageDirectory: directory)
        )
        store.refreshJournal = DrawerRefreshJournal(file: directory.appendingPathComponent("trace"))
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        store.isLiveBackendConnected = isOnline
        store.actionFeedbackAutoDismissEnabled = false
        return store
    }

    @Test(arguments: Pull.allCases)
    func aFailedPullSaysSoOnceAndRetryPullsAgain(pull: Pull) async {
        let store = makeStore()
        var calls = 0
        store.hostRefreshExecutorOverrideForTesting = { _ in
            calls += 1
            if calls == 1 { throw AntigravityRPCError.httpError(statusCode: 500, body: "") }
            return ScopedWorkspaceSyncResult(workspaces: [], summaries: [])
        }
        await pull.run(on: store)
        let toast = store.currentActionFeedback
        #expect(toast?.textEn == "Couldn’t refresh")
        #expect(toast?.textZh == "无法刷新")
        #expect(toast?.action?.labelEn == "Retry")
        #expect(toast?.action?.labelZh == "重试")
        #expect(toast?.tone == .error)

        store.invokeCurrentActionFeedbackAction()
        for _ in 0..<200 where calls < 2 || !store.inFlightHostRefreshTasks.isEmpty { await Task.yield() }
        #expect(calls == 2)
        #expect(store.currentActionFeedback == nil, "Nothing says that a refresh worked")
    }

    @Test(arguments: Pull.allCases)
    func anOfflineComputerEndsThePullAtOnceAndWithoutAToast(pull: Pull) async {
        let store = makeStore(isOnline: false)
        var calls = 0
        store.hostRefreshExecutorOverrideForTesting = { _ in
            calls += 1
            return ScopedWorkspaceSyncResult(workspaces: [], summaries: [])
        }
        #expect(store.displaySyncState(for: store.selectedHostScope) == .unavailable)
        await pull.run(on: store)
        let report = store.refreshJournal.report()
        #expect(report.contains("reconnect-start"), "The phone looks for the computer: \(report)")
        #expect(!report.contains("reconnect-return"), "The pull must not wait for the computer: \(report)")
        #expect(calls == 0)
        #expect(store.currentActionFeedback == nil)
    }

    /// The ring is gone at once, so the next pull can come at once.
    @Test
    func pullsWhileOfflineShareOneSearch() async {
        let store = makeStore(isOnline: false)
        await store.refreshFromHomePull()
        let first = store.pulledReconnect
        await store.refreshFromDrawerPull()
        await store.refreshArtifactsFromPull()
        #expect(first != nil)
        #expect(store.pulledReconnect == first)
        let report = store.refreshJournal.report()
        #expect(report.components(separatedBy: "reconnect-start").count == 2, "One search: \(report)")
        #expect(report.contains("reconnect-join"), "\(report)")
        await first?.value
        #expect(store.pulledReconnect == nil, "The next pull can search again")
        #expect(store.currentActionFeedback == nil)
    }

    @Test
    func aConversationOfAnOfflineComputerEndsThePullAtOnce() async {
        let store = makeStore(isOnline: false)
        store.activeCascadeId = "cas-1"
        var searches = 0
        store.hostRefreshExecutorOverrideForTesting = { _ in
            searches += 1
            throw AntigravityRPCError.httpError(statusCode: 503, body: "")
        }
        store.summaries = [CascadeSummary(
            cascadeId: "cas-1", title: "Demo", workspaceUri: "file:///demo", status: .done, stepCount: 2,
            originInstanceUuid: "demo-host", originHostName: "MacBook Pro"
        )]
        #expect(store.isOpenConversationOffline)
        await store.refreshConversationFromPull()
        await store.refreshConversationFromPull()
        #expect(searches == 0, "The pull must not wait for the computer")
        #expect(store.conversationsWaitingForComputer == ["cas-1"])
        // By the clock and not by turns: on a busy Mac 500 turns are over before the search is.
        let deadline = ContinuousClock.now + .seconds(10)
        while !store.conversationsWaitingForComputer.isEmpty, ContinuousClock.now < deadline {
            try? await Task.sleep(for: .milliseconds(5))
        }
        #expect(searches == 1)
        #expect(store.conversationsWaitingForComputer.isEmpty)
    }

    @Test
    func aRefreshThatAnotherOneTookOverDidNotFail() async {
        let store = makeStore()
        // Runs until it is cancelled, so it cannot be over before the test looks.
        store.hostRefreshExecutorOverrideForTesting = { _ in
            try await Task.sleep(for: .seconds(60))
            throw CancellationError()
        }
        let pull = Task { @MainActor in await store.refreshFromHomePull() }
        let deadline = ContinuousClock.now + .seconds(10)
        while store.inFlightHostRefreshTasks.isEmpty, ContinuousClock.now < deadline { await Task.yield() }
        #expect(!store.inFlightHostRefreshTasks.isEmpty)
        store.inFlightHostRefreshTasks.values.forEach { $0.cancel() }
        await pull.value
        #expect(store.currentActionFeedback == nil)
    }
}
