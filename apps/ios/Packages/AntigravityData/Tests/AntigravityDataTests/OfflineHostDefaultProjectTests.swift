import XCTest
@testable import AntigravityData

/// The composer's default project must land on a computer that can take work, and a paired direct
/// (LAN) computer that is gone must be removable. Neither may touch a project the user picked.
@MainActor
final class OfflineHostDefaultProjectTests: XCTestCase {

    private let directId = "direct-127.0.0.1"
    private let relayId = "uuid-online"

    private var directHost: RemoteHostInstance {
        RemoteHostInstance(
            instanceId: directId,
            hostname: "demo-lan",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18799")!,
            isOnline: false
        )
    }

    private func relayHost(isOnline: Bool) -> RemoteHostInstance {
        RemoteHostInstance(
            instanceId: relayId,
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/uuid-online")!,
            isOnline: isOnline
        )
    }

    /// Cached before origin ids existed: only the host name ties it to its computer.
    private let offlineProject = ProjectWorkspace(
        id: "lan-repo",
        name: "lan-repo",
        pathDisplay: "/demo/lan-repo",
        workspaceUri: "file:///demo/lan-repo",
        runtime: .macBookPro,
        hostName: "demo-lan",
        activeBranch: "main"
    )

    private let onlineProject = ProjectWorkspace(
        id: "online-repo",
        name: "online-repo",
        pathDisplay: "/demo/online-repo",
        workspaceUri: "file:///demo/online-repo",
        runtime: .macBookPro,
        hostName: "demo-mac",
        activeBranch: "main",
        originInstanceUuid: "uuid-online"
    )

    private var directCredentials: SavedBackendCredentials {
        SavedBackendCredentials(
            endpointURLString: "http://127.0.0.1:18799",
            channel: .directHost,
            hostname: "demo-lan",
            csrfToken: "demo-token"
        )
    }

    private func makeStore(
        relayOnline: Bool = true,
        secretStore: any SecretStore = InMemorySecretStore()
    ) -> AntigravitySessionStore {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("offline-default-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: directory),
            secretStore: secretStore,
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isCloudReauthRequired = false
        store.isCloudOnline = relayOnline
        store.isLiveBackendConnected = relayOnline
        store.activeHost = relayHost(isOnline: relayOnline)
        store.hosts = [directHost, relayHost(isOnline: relayOnline)]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: relayId, name: "demo-mac", status: relayOnline ? .connected : .disconnected)
        ]
        store.selectedHostScope = .allHosts
        store.selectedProjectId = ""
        store.selectedWorkspaceUri = ""
        return store
    }

    func testAllHostsDefaultSkipsProjectOnOfflineHost() {
        let store = makeStore()
        store.projects = [offlineProject, onlineProject]

        store.reconcileSelectedProjectForCurrentHostScope()

        XCTAssertEqual(store.selectedProjectId, onlineProject.id)
        XCTAssertEqual(store.selectedWorkspaceUri, onlineProject.workspaceUri)
    }

    func testAllHostsDefaultStaysEmptyUntilOnlineHostDeliversAProject() {
        let store = makeStore()
        store.projects = [offlineProject]
        store.reconcileSelectedProjectForCurrentHostScope()
        XCTAssertEqual(store.selectedProjectId, "", "An offline computer's project must not stand in for the online one")

        store.projects = [offlineProject, onlineProject]
        store.reconcileSelectedProjectForCurrentHostScope()
        XCTAssertEqual(store.selectedProjectId, onlineProject.id)
    }

    func testCachedDefaultMovesToOnlineHostOnceRelayRosterReportsIt() {
        let store = makeStore(relayOnline: false)
        store.projects = [offlineProject, onlineProject]
        store.reconcileSelectedProjectForCurrentHostScope()
        XCTAssertEqual(store.selectedProjectId, offlineProject.id, "With every host offline the cached default still shows")

        store.isLiveBackendConnected = true
        store.syncRelayInstancesToHosts([
            RelayInstanceInfo(uuid: relayId, name: "demo-mac", status: .connected)
        ])

        XCTAssertEqual(store.selectedProjectId, onlineProject.id)
    }

    func testProjectTheUserPickedSurvivesItsHostGoingOffline() {
        let store = makeStore()
        store.projects = [offlineProject, onlineProject]
        store.selectHomeProject(offlineProject.id, workspaceUri: offlineProject.workspaceUri)

        store.reconcileSelectedProjectForCurrentHostScope()
        store.syncRelayInstancesToHosts([
            RelayInstanceInfo(uuid: relayId, name: "demo-mac", status: .idle)
        ])

        XCTAssertEqual(store.selectedProjectId, offlineProject.id)
    }

    func testSingleHostScopeStillDefaultsToThatOfflineHost() {
        let store = makeStore()
        store.projects = [offlineProject, onlineProject]
        store.selectedHostScope = .localHost(id: directId, name: "demo-lan")

        store.reconcileSelectedProjectForCurrentHostScope()

        XCTAssertEqual(store.selectedProjectId, offlineProject.id)
    }

    // MARK: Removing a direct host

    func testSettingsListsPairedDirectHostAfterTheAccountRoster() {
        let store = makeStore()

        XCTAssertEqual(store.settingsHosts.map(\.uuid), [relayId, directId])
        XCTAssertEqual(store.settingsHosts.last?.status, .disconnected)
        XCTAssertNotNil(store.directHost(instanceId: directId))
        XCTAssertNil(store.directHost(instanceId: relayId))
        XCTAssertTrue(store.canRemoveOfflineHost(instanceId: directId))
    }

    func testRemovingDirectHostForgetsItsProjectsAndCache() async {
        let store = makeStore()
        store.projects = [offlineProject, onlineProject]
        await store.projectionStore.saveHostProjection(HostProjectionSnapshot(
            hostKey: "host:demo-lan",
            instanceId: nil,
            hostname: "demo-lan",
            summaries: [],
            projects: [offlineProject]
        ))

        let removed = await store.deleteOfflineHost(instanceUuid: directId)

        XCTAssertTrue(removed)
        XCTAssertNil(store.connectionErrorText)
        XCTAssertEqual(store.settingsHosts.map(\.uuid), [relayId])
        XCTAssertEqual(store.projects.map(\.id), [onlineProject.id])
        let shards = await store.projectionStore.loadAllHostProjections()
        XCTAssertFalse(shards.contains { $0.hostname == "demo-lan" })
    }

    /// The direct computer in use is the saved session itself; leaving it is "Sign Out & Disconnect".
    func testDirectHostInUseCannotBeRemoved() async {
        let store = makeStore(relayOnline: false)
        store.activeHost = directHost

        XCTAssertFalse(store.canRemoveOfflineHost(instanceId: directId))
        let removed = await store.deleteOfflineHost(instanceUuid: directId)

        XCTAssertFalse(removed)
        XCTAssertTrue(store.hosts.contains { $0.instanceId == directId })
    }

    func testRemovedDirectHostDoesNotReturnOnNextLaunch() async {
        let secrets = InMemorySecretStore()
        await secrets.saveCredentials(directCredentials)
        let store = makeStore(secretStore: secrets)

        let removed = await store.deleteOfflineHost(instanceUuid: directId)

        XCTAssertTrue(removed)
        let saved = await secrets.loadCredentials()
        XCTAssertNil(saved, "The next launch would reconnect to the removed computer")
    }

    func testRemovingDirectHostKeepsTheAccountSession() async {
        let secrets = InMemorySecretStore()
        let account = SavedBackendCredentials(
            endpointURLString: "https://antigravity.google.com/r/uuid-online",
            channel: .cloudRelay,
            hostname: "demo-mac",
            resolvedInstanceUuid: relayId
        )
        await secrets.saveCredentials(account)
        let store = makeStore(secretStore: secrets)

        let removed = await store.deleteOfflineHost(instanceUuid: directId)

        XCTAssertTrue(removed)
        let saved = await secrets.loadCredentials()
        XCTAssertEqual(saved, account)
    }

    func testSwitchingToDirectHostUsesItsSavedToken() async {
        let secrets = InMemorySecretStore()
        await secrets.saveCredentials(directCredentials)
        let store = makeStore(secretStore: secrets)

        _ = await store.switchActiveHost(directHost)

        let token = await store.rpcClient?.csrfToken
        XCTAssertEqual(token, "demo-token")
    }
}
