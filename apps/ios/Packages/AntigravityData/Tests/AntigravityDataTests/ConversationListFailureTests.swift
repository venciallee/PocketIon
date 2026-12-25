import Foundation
import XCTest
@testable import AntigravityData

/// The desktop answers status checks while its conversation list fails.
final class ConversationListFailureTests: XCTestCase {
    private static let hostId = "demo-mac-list"
    private static let hostKey = "host:demo-mac-list"

    @MainActor
    func testFailedListIsNotRecordedAsSynced() async {
        let store = makeStore()
        store.hostRefreshExecutorOverrideForTesting = { _ in Self.result(listArrived: false) }

        _ = await store.refreshConversationsForHostScope(store.selectedHostScope, forceFullSync: true)

        XCTAssertTrue(store.hasIncompleteSummarySync)
        XCTAssertNil(
            store.confirmedSyncedAtByHostKey[Self.hostKey],
            "Only the project list arrived, but the host was stamped as synced"
        )
    }

    @MainActor
    func testArrivedListIsRecordedAsSynced() async {
        let store = makeStore()
        store.hostRefreshExecutorOverrideForTesting = { _ in Self.result(listArrived: true) }

        _ = await store.refreshConversationsForHostScope(store.selectedHostScope, forceFullSync: true)

        XCTAssertFalse(store.hasIncompleteSummarySync)
        XCTAssertNotNil(store.confirmedSyncedAtByHostKey[Self.hostKey])
    }

    @MainActor
    func testMissingListIsShownForTheSelectedComputerOnly() {
        let store = makeStore()
        store.failedListHostKeys = [Self.hostKey]
        XCTAssertTrue(store.isSelectedConversationListMissing)

        store.failedListHostKeys = ["host:demo-other"]
        XCTAssertFalse(store.isSelectedConversationListMissing)
    }

    @MainActor
    func testAllComputersIncludesTheOneConnectedDirectly() {
        let store = makeStore(channel: .directHost)
        store.selectedHostScope = .allHosts
        XCTAssertFalse(store.isSelectedConversationListMissing)

        store.failedListHostKeys = [Self.hostKey]
        XCTAssertTrue(store.isSelectedConversationListMissing)
    }

    @MainActor
    func testOfflineComputerHasItsOwnNotice() {
        let store = makeStore()
        store.failedListHostKeys = [Self.hostKey]
        XCTAssertTrue(store.isSelectedConversationListMissing)

        store.isDeviceNetworkReachable = false
        XCTAssertFalse(store.isSelectedConversationListMissing)
    }

    @MainActor
    func testReconnectingComputerHasItsOwnNotice() {
        for scope in [AgentsHostFilterScope.localHost(id: Self.hostId, name: "demo-mac"), .allHosts] {
            let store = makeStore(channel: .directHost)
            store.selectedHostScope = scope
            store.failedListHostKeys = [Self.hostKey]
            store.kmpDisplayStatusByHost = [Self.hostId: .reconnecting]
            XCTAssertFalse(store.isSelectedConversationListMissing, "\(scope)")

            store.kmpDisplayStatusByHost = [Self.hostId: .stale]
            XCTAssertTrue(store.isSelectedConversationListMissing, "Back online, the list is still missing: \(scope)")
        }
    }

    @MainActor
    func testRetryIsMarkedAsAskedForByTheUser() async {
        let store = makeStore()
        var flags: [Bool] = []
        store.hostRefreshExecutorOverrideForTesting = { _ in
            flags.append(DrawerRefreshContext.isUserInitiated)
            return Self.result(listArrived: true)
        }

        _ = await store.refreshConversationsForHostScope(store.selectedHostScope, forceFullSync: true)
        await store.reloadMissingConversationList()

        XCTAssertEqual(flags, [false, true])
    }

    @MainActor
    func testJoiningARunningRefreshStillResumesAPausedComputer() async {
        let store = makeStore()
        let engine = FailedListEngineDouble()
        store.kmpEngine = engine
        let gate = AsyncStream<Void>.makeStream()
        store.hostRefreshExecutorOverrideForTesting = { _ in
            for await _ in gate.stream { break }
            return Self.result(listArrived: true)
        }
        let running = store.ensureInFlightHostRefreshTask(store.selectedHostScope, forceFullSync: true)
        XCTAssertEqual(engine.resumedHostIds, [])

        let joined = store.ensureInFlightHostRefreshTask(store.selectedHostScope, forceFullSync: true, isUserInitiated: true)
        XCTAssertEqual(engine.resumedHostIds, [Self.hostId])

        gate.continuation.finish()
        _ = await running.value
        _ = await joined.value
    }

    @MainActor
    func testTheSharedCoreHasTheLastWordOnWhetherAListArrived() async {
        let store = makeStore()
        store.kmpEngine = FailedListEngineDouble(failedHostKeys: [Self.hostKey])
        store.hostRefreshExecutorOverrideForTesting = { _ in Self.result(listArrived: true) }

        _ = await store.refreshConversationsForHostScope(store.selectedHostScope, forceFullSync: true)

        XCTAssertNil(store.confirmedSyncedAtByHostKey[Self.hostKey])
    }

    @MainActor
    private func makeStore(channel: RemoteConnectionChannel = .cloudRelay) -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: Self.hostId,
            hostname: "demo-mac",
            version: "2.38.0",
            channel: channel,
            endpointURL: URL(string: "https://example.org")!,
            isOnline: true
        )
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("list-failure-\(UUID().uuidString)", isDirectory: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projectionStore: LocalProjectionStore(storageDirectory: directory)
        )
        store.selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        return store
    }

    private static func result(listArrived: Bool) -> ScopedWorkspaceSyncResult {
        ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: ["demo-mac"],
            targetReachable: true,
            authoritativeSummaryLocalHostUuids: listArrived ? [hostId] : [],
            authoritativeSummaryLocalHostNames: listArrived ? ["demo-mac"] : [],
            authoritativeWorkspaceLocalHostUuids: [hostId],
            authoritativeWorkspaceLocalHostNames: ["demo-mac"]
        )
    }
}

private final class FailedListEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
    let failedConversationListHostKeys: Set<String>
    private let lock = NSLock()
    private var resumed: [String?] = []

    init(failedHostKeys: Set<String> = []) {
        failedConversationListHostKeys = failedHostKeys
    }

    var resumedHostIds: [String?] { lock.withLock { resumed } }
    func notifyExplicitUserReconnect(hostId: String?) { lock.withLock { resumed.append(hostId) } }

    var engineName: String { "FailedListEngineDouble" }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult { throw AntigravityRPCError.interactionRejected }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { throw AntigravityRPCError.interactionRejected }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "chat-new" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult { throw AntigravityRPCError.interactionRejected }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
