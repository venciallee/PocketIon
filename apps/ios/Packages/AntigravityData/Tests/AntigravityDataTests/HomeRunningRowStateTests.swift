import Foundation
import XCTest
@testable import AntigravityData

/// Home keeps the Running rows of a computer that cannot be reached, without saying that they still run.
final class HomeRunningRowStateTests: XCTestCase {
    private static let hostId = "demo-mac-running"
    private static let hostName = "Dev Mac"
    private static let scope = AgentsHostFilterScope.localHost(id: hostId, name: hostName)
    private static let hostIsGone = AntigravityRPCError.httpError(statusCode: 400, body: "INSTANCE_NOT_REGISTERED")

    // MARK: The words, in step with the Kotlin copy

    func testComputerThatAnswersShowsTheRunItself() {
        for host in [HostBusinessSyncState.fresh, .syncing, .unknown] {
            let row = HomeRunningRowState(host: host)
            XCTAssertEqual(row, .live, "\(host)")
            XCTAssertTrue(row.showsRing)
            XCTAssertTrue(row.isAnimated)
            XCTAssertTrue(row.showsElapsedTime)
            XCTAssertNil(row.subtitle(relativeTime: "5m ago", language: .english))
        }
    }

    func testLateSyncStopsTheTimeButNotTheRing() {
        for host in [HostBusinessSyncState.stale, .degraded] {
            let row = HomeRunningRowState(host: host)
            XCTAssertEqual(row, .syncing, "\(host)")
            XCTAssertTrue(row.showsRing)
            XCTAssertTrue(row.isAnimated)
            XCTAssertFalse(row.showsElapsedTime)
        }
    }

    func testReconnectingKeepsTheRingTurningWithoutElapsedTime() {
        let row = HomeRunningRowState(host: .reconnecting)
        XCTAssertEqual(row, .reconnecting)
        XCTAssertTrue(row.showsRing)
        XCTAssertTrue(row.isAnimated)
        XCTAssertFalse(row.showsElapsedTime)
    }

    func testOfflineShowsDotInsteadOfRingAndStopsElapsedTime() {
        let row = HomeRunningRowState(host: .unavailable)
        XCTAssertEqual(row, .offline)
        XCTAssertFalse(row.showsRing)
        XCTAssertFalse(row.isAnimated)
        XCTAssertFalse(row.showsElapsedTime)
    }

    func testEveryHostStateShowsEitherATurningRingOrTheDotNeverAStoppedRing() {
        for host in HostBusinessSyncState.allCases {
            let row = HomeRunningRowState(host: host)
            if row.showsRing {
                XCTAssertTrue(row.isAnimated, "\(host) must never show a ring with isAnimated == false")
            } else {
                XCTAssertFalse(row.isAnimated, "\(host) shows the offline dot")
                XCTAssertEqual(host, .unavailable, "\(host)")
            }
        }
    }

    func testSaysWhatIsKnownAboutTheRun() {
        let reconnecting = HomeRunningRowState(host: .reconnecting)
        XCTAssertEqual(reconnecting.subtitle(relativeTime: "5m ago", language: .english), "Updated 5m ago · Syncing")
        XCTAssertEqual(reconnecting.subtitle(relativeTime: "5 分钟前", language: .zhHans), "上次更新 5 分钟前 · 正在恢复同步")
        XCTAssertEqual(reconnecting.subtitle(relativeTime: "", language: .english), "Syncing latest status")
        XCTAssertEqual(reconnecting.subtitle(relativeTime: " ", language: .zhHans), "正在恢复同步")
        XCTAssertEqual(
            HomeRunningRowState.syncing.subtitle(relativeTime: "5 分钟前", language: .zhHans),
            "上次更新 5 分钟前 · 正在恢复同步"
        )

        let offline = HomeRunningRowState(host: .unavailable)
        XCTAssertEqual(offline.subtitle(relativeTime: "5m ago", language: .english), "Last synced while running")
        XCTAssertEqual(offline.subtitle(relativeTime: "5 分钟前", language: .zhHans), "上次同步时任务正在运行")
    }

    // MARK: The rows

    @MainActor
    func testRunningRowsStayOnHomeWhenTheComputerGoesOffline() {
        let store = makeStore([
            running("chat-turn"),
            background("chat-background"),
            running("chat-unread", isUnread: true),
        ])
        XCTAssertEqual(homeIds(store), ["chat-turn", "chat-background", "chat-unread"])

        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)

        XCTAssertEqual(homeIds(store), ["chat-turn", "chat-background", "chat-unread"])
        for summary in store.summaries {
            XCTAssertFalse(summary.isEffectivelyRunning, "The app must not claim that \(summary.cascadeId) still runs")
            XCTAssertEqual(store.homeRunningRowState(for: summary), .offline)
        }
        XCTAssertEqual(store.runningCount(for: Self.scope), 0, "The watch counts only what is known to run")
        XCTAssertTrue(store.unreadHomeSummaries(for: Self.scope).isEmpty, "A row must not be in two lists")
    }

    @MainActor
    func testRowsOfAnotherComputerKeepRunning() {
        let store = makeStore([running("chat-here"), running("chat-there", host: "demo-mac-other")], channel: .cloudRelay)
        store.hosts.append(Self.host("demo-mac-other", channel: .cloudRelay))
        store.availableRelayInstances = store.hosts.map {
            RelayInstanceInfo(uuid: $0.instanceId, name: $0.hostname, version: "1", status: .connected)
        }
        store.kmpDisplayStatusByHost["demo-mac-other"] = .fresh
        store.selectedHostScope = .allHosts

        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)

        XCTAssertEqual(homeIds(store, scope: .allHosts), ["chat-here", "chat-there"])
        XCTAssertEqual(store.runningCount(for: .allHosts), 1)
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .offline)
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[1]), .live)
    }

    @MainActor
    func testRowsSayThatTheySyncWhileTheComputerReconnects() {
        let store = makeStore([running("chat-turn")])
        store.kmpDisplayStatusByHost = [Self.hostId: .reconnecting]
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .reconnecting)

        // The computer list already calls it offline while the check still runs.
        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)
        XCTAssertEqual(homeIds(store), ["chat-turn"])
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .reconnecting)
    }

    /// Conversations of a computer connected without the relay carry its name, but not its id.
    @MainActor
    func testComputerConnectedDirectlyIsFoundByItsName() {
        var untagged = running("chat-turn")
        untagged.originInstanceUuid = nil
        let store = makeStore([untagged])
        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .offline)

        store.kmpDisplayStatusByHost = [Self.hostId: .reconnecting]
        XCTAssertEqual(homeIds(store), ["chat-turn"])
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .reconnecting)
    }

    @MainActor
    func testRowsStayWhenThePhoneHasNoNetwork() {
        let store = makeStore([running("chat-turn")])

        store.handleNetworkPathChange(.unsatisfied)

        XCTAssertEqual(homeIds(store), ["chat-turn"])
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .offline)
    }

    @MainActor
    func testRowsSyncUntilTheComputerThatIsBackHasSentItsList() async {
        let store = makeStore([running("chat-finished"), running("chat-running")])
        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)

        bringBack(store)
        XCTAssertEqual(homeIds(store), ["chat-finished", "chat-running"])
        XCTAssertEqual(store.homeRunningRowState(for: store.summaries[0]), .syncing)

        var finished = running("chat-finished")
        finished.status = .done
        await store.applyScopedHostRefreshResult(Self.refresh([finished, running("chat-running")]), for: Self.scope)

        XCTAssertEqual(homeIds(store), ["chat-running"])
        XCTAssertEqual(store.runningCount(for: Self.scope), 1)
        XCTAssertTrue(store.summaries.allSatisfy { !$0.wasRunningWhenHostWasLost })
    }

    @MainActor
    func testLiveUpdateSettlesTheRowsOfAComputerThatIsBack() async {
        let store = makeStore([running("chat-finished"), running("chat-running")])
        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)
        bringBack(store)

        var finished = running("chat-finished")
        finished.status = .done
        await store.applyKmpSummaryUpdatesBatch(
            [finished, running("chat-running")],
            generation: store.summaryStreamGeneration
        )

        XCTAssertEqual(homeIds(store), ["chat-running"])
        XCTAssertTrue(store.summaries.allSatisfy { !$0.wasRunningWhenHostWasLost })
    }

    @MainActor
    func testOldCloudRowLeavesOnceTheCloudAnsweredWithoutIt() async {
        var lost = summary("chat-there", host: "", status: .done, isUnread: false)
        lost.isCloud = true
        lost.wasRunningWhenHostWasLost = true
        let store = makeStore([lost])
        store.selectedHostScope = .antigravityCloud
        XCTAssertEqual(homeIds(store, scope: .antigravityCloud), ["chat-there"])

        var newer = summary("chat-turn", host: "", status: .done, isUnread: false)
        newer.isCloud = true
        let answer = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [newer],
            cloudProjects: [],
            cloudWarmingUp: false,
            relayInstances: [],
            refreshedLocalHostUuids: [],
            refreshedLocalHostNames: [],
            refreshedCloud: true,
            targetReachable: true,
            latencyMs: 20,
            hasMoreCloudPages: true
        )
        await store.applyScopedHostRefreshResult(answer, for: .antigravityCloud)

        XCTAssertEqual(Set(store.summaries.map(\.cascadeId)), ["chat-turn", "chat-there"])
        XCTAssertTrue(homeIds(store, scope: .antigravityCloud).isEmpty)
    }

    @MainActor
    func testOldCloudRowLeavesOnceAReconnectBroughtTheCloudListWithoutIt() {
        var lost = summary("chat-there", host: "", status: .done, isUnread: false)
        lost.isCloud = true
        lost.wasRunningWhenHostWasLost = true
        let store = makeStore([lost])
        var newer = summary("chat-turn", host: "", status: .done, isUnread: false)
        newer.isCloud = true

        store.applyVerifiedLiveConnection(
            host: store.activeHost,
            client: AntigravityRPCClient(baseURL: URL(string: "http://127.0.0.1:1")!, csrfToken: nil),
            handshake: BackendHandshakeResult(
                latencyMs: 20,
                workspaces: [],
                summaries: [newer],
                cloudProjects: [],
                serverVersion: "2.38.0",
                resolvedHostname: Self.hostName,
                resolvedInstanceUuid: Self.hostId,
                availableRelayInstances: [],
                isSelectedHostOnline: true,
                isCloudReachable: true,
                succeededInstanceUuids: [Self.hostId],
                initialSyncCompleted: true,
                hasMoreCloudPages: true
            )
        )

        XCTAssertEqual(Set(store.summaries.map(\.cascadeId)), ["chat-turn", "chat-there"])
        XCTAssertTrue(store.summaries.allSatisfy { !$0.wasRunningWhenHostWasLost })
    }

    // MARK: The mark

    @MainActor
    func testAnyNewStatusEndsTheMark() {
        for status in [CortexStepStatus.done, .cancelled, .error, .inProgress, .waiting] {
            let store = makeStore([running("chat-turn")])
            store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)
            XCTAssertTrue(store.summaries[0].wasRunningWhenHostWasLost)

            store.summaries[0].status = status
            XCTAssertFalse(store.summaries[0].wasRunningWhenHostWasLost, "\(status)")
        }
    }

    @MainActor
    func testUpdateWithoutAnyStatusKeepsTheMark() {
        let store = makeStore([running("chat-turn")])
        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)
        let existing = store.summaries[0]

        func merged(hasStatus: Bool, hasActivity: Bool) -> CascadeSummary {
            var incoming = existing
            incoming.status = .unspecified
            incoming.hasExplicitStatus = hasStatus
            incoming.hasAuthoritativeActivityState = hasActivity
            var merged = incoming
            store.applyActivityStatePreservingMerge(existing: existing, merged: &merged, incoming: incoming)
            return merged
        }

        XCTAssertTrue(merged(hasStatus: false, hasActivity: false).wasRunningWhenHostWasLost)
        XCTAssertFalse(merged(hasStatus: true, hasActivity: false).wasRunningWhenHostWasLost)
        XCTAssertFalse(merged(hasStatus: false, hasActivity: true).wasRunningWhenHostWasLost)
    }

    @MainActor
    func testTheMarkIsNotSaved() throws {
        let store = makeStore([running("chat-turn")])
        store.markLocalHostOffline(instanceUuid: Self.hostId, hostname: Self.hostName, error: Self.hostIsGone)

        let saved = try JSONEncoder().encode(store.summaries[0])
        XCTAssertFalse(try JSONDecoder().decode(CascadeSummary.self, from: saved).wasRunningWhenHostWasLost)
    }

    // MARK: Fixtures

    @MainActor
    private func makeStore(
        _ summaries: [CascadeSummary],
        channel: RemoteConnectionChannel = .directHost
    ) -> AntigravitySessionStore {
        let host = Self.host(Self.hostId, channel: channel)
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.hosts = [host]
        store.selectedHostScope = Self.scope
        store.summaries = summaries
        bringBack(store)
        return store
    }

    @MainActor
    private func bringBack(_ store: AntigravitySessionStore) {
        let host = Self.host(Self.hostId, channel: store.activeHost.channel)
        store.activeHost = host
        store.hosts = store.hosts.map { $0.instanceId == Self.hostId ? host : $0 }
        store.isLiveBackendConnected = true
        store.connectionLifecyclePhase = .onlineIdle
        store.kmpDisplayStatusByHost = [Self.hostId: .fresh]
    }

    /// In the order of the list on screen, newest first.
    @MainActor
    private func homeIds(_ store: AntigravitySessionStore, scope: AgentsHostFilterScope = scope) -> [String] {
        store.runningHomeSummaries(for: scope).map(\.cascadeId)
    }

    private static func host(_ id: String, channel: RemoteConnectionChannel = .directHost) -> RemoteHostInstance {
        RemoteHostInstance(
            instanceId: id,
            hostname: id == hostId ? hostName : id,
            channel: channel,
            endpointURL: URL(string: "http://127.0.0.1:42100")!,
            isOnline: true
        )
    }

    private func running(_ id: String, host: String = hostId, isUnread: Bool = false) -> CascadeSummary {
        summary(id, host: host, status: .inProgress, isUnread: isUnread)
    }

    private func background(_ id: String) -> CascadeSummary {
        var summary = summary(id, host: Self.hostId, status: .done, isUnread: false)
        summary.notFullyIdle = true
        summary.backgroundTaskCount = 2
        return summary
    }

    private func summary(_ id: String, host: String, status: CortexStepStatus, isUnread: Bool) -> CascadeSummary {
        // Names in the order of the list: the older the row, the later its name comes in the tests.
        let age = ["chat-turn", "chat-finished", "chat-here", "chat-background", "chat-running", "chat-there", "chat-unread"]
            .firstIndex(of: id) ?? 0
        return CascadeSummary(
            cascadeId: id,
            title: id,
            workspaceUri: "file:///Users/dev/sample-svc",
            status: status,
            stepCount: 3,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000 - Double(age)),
            isUnread: isUnread,
            originInstanceUuid: host,
            originHostName: host == Self.hostId ? Self.hostName : host
        )
    }

    private static func refresh(_ summaries: [CascadeSummary]) -> ScopedWorkspaceSyncResult {
        ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: summaries,
            cloudProjects: [],
            cloudWarmingUp: false,
            relayInstances: [],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: [hostName],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 20,
            hasMoreCloudPages: false,
            authoritativeSummaryLocalHostUuids: [hostId],
            authoritativeSummaryLocalHostNames: [hostName]
        )
    }

    @MainActor
    func testARunCountsFromTheLastMessageThatReachedTheComputer() {
        let store = makeStore([])
        let asked = Date(timeIntervalSince1970: 1_773_135_000)
        func message(_ index: Int, _ date: Date, isLocal: Bool = false) -> CascadeStep {
            CascadeStep(
                cascadeId: "c1", stepIndex: index, type: .userInput, status: .done, createdAt: date,
                userInput: "Add a test", isOptimisticLocal: isLocal
            )
        }
        XCTAssertNil(store.turnStartedAt(forCascadeId: "c1"))
        store.stepsByCascadeId["c1"] = [message(0, asked.addingTimeInterval(-600)), message(4, asked)]
        XCTAssertEqual(store.turnStartedAt(forCascadeId: "c1"), asked)
        store.stepsByCascadeId["c1"] = [message(0, asked), message(4, Date(timeIntervalSince1970: 0))]
        XCTAssertNil(store.turnStartedAt(forCascadeId: "c1"))
        store.stepsByCascadeId["c1"] = [message(0, asked), message(4, asked, isLocal: true)]
        XCTAssertNil(store.turnStartedAt(forCascadeId: "c1"))
    }
}
