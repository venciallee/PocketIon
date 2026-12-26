import XCTest
@testable import AntigravityData

/// The sidebar shows no mark for what ran or waited on a computer that is gone. Twin of `NotLiveConversationsTest.kt`.
final class NotLiveConversationsTests: XCTestCase {
    private static let gone = AntigravityRPCError.httpError(statusCode: 400, body: "INSTANCE_NOT_REGISTERED")

    @MainActor
    func testNothingIsOldWhileTheComputersAnswer() {
        XCTAssertEqual(makeStore().notLiveConversationIds, [])
    }

    @MainActor
    func testOnlyWhatRanOrWaitedOnTheLostComputer() {
        let store = makeStore()

        store.kmpDisplayStatusByHost["demo-a"] = .reconnecting
        XCTAssertEqual(store.notLiveConversationIds, ["a-running", "a-waiting"])

        store.kmpDisplayStatusByHost["demo-a"] = nil
        store.markLocalHostOffline(instanceUuid: "demo-a", hostname: "demo-a", error: Self.gone)
        XCTAssertEqual(store.notLiveConversationIds, ["a-running", "a-waiting"], "Also after its rows were taken back to idle")
    }

    @MainActor
    func testNoNetworkMakesAllOfThemOld() {
        let store = makeStore()
        store.handleNetworkPathChange(.unsatisfied)
        XCTAssertEqual(store.notLiveConversationIds, ["a-running", "a-waiting", "b-running"])
    }

    @MainActor
    private func makeStore() -> AntigravitySessionStore {
        let hosts = ["demo-a", "demo-b"].map {
            RemoteHostInstance(
                instanceId: $0,
                hostname: $0,
                channel: .cloudRelay,
                endpointURL: URL(string: "http://127.0.0.1:42100")!,
                isOnline: true
            )
        }
        let store = AntigravitySessionStore(activeHost: hosts[0], createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.hosts = hosts
        store.availableRelayInstances = hosts.map {
            RelayInstanceInfo(uuid: $0.instanceId, name: $0.hostname, version: "1", status: .connected)
        }
        store.selectedHostScope = .allHosts
        store.isLiveBackendConnected = true
        store.connectionLifecyclePhase = .onlineIdle
        store.kmpDisplayStatusByHost = ["demo-a": .fresh, "demo-b": .fresh]
        store.summaries = [
            summary("a-running", host: "demo-a", .inProgress),
            summary("a-waiting", host: "demo-a", .waiting),
            summary("a-unread", host: "demo-a", .done, isUnread: true),
            summary("b-running", host: "demo-b", .inProgress),
        ]
        return store
    }

    private func summary(_ id: String, host: String, _ status: CortexStepStatus, isUnread: Bool = false) -> CascadeSummary {
        CascadeSummary(
            cascadeId: id,
            title: id,
            workspaceUri: "file:///Users/dev/sample-svc",
            status: status,
            stepCount: 1,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000),
            isUnread: isUnread,
            originInstanceUuid: host,
            originHostName: host
        )
    }
}
