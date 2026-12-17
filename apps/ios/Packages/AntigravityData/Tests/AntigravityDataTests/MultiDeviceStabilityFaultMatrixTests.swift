import XCTest
@testable import AntigravityData

final class MultiDeviceStabilityFaultMatrixTests: XCTestCase {

    @MainActor
    func testEmptyLocalHostASyncNeverMarksActiveHostBOfflineOrGlobalDisconnected() async {
        let hostA = RemoteHostInstance(
            instanceId: "host-a-ios-uuid",
            hostname: "Mac-A",
            version: "2.35.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-a-ios-uuid")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "host-b-ios-uuid",
            hostname: "Mac-B",
            version: "2.35.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-b-ios-uuid")!,
            isOnline: true
        )

        final class EmptyHostAKmpDouble: AntigravityKmpEnginePort, @unchecked Sendable {
            let hostAId: String
            let hostBId: String
            init(hostAId: String, hostBId: String) {
                self.hostAId = hostAId
                self.hostBId = hostBId
            }
            var engineName: String { "EmptyHostAKmpDouble" }
            var lastHandshakeDiagnostic: String { "" }
            var isSummaryStreamHealthy: Bool { true }
            var isUsingShortPollingFallback: Bool { false }
            var hasActiveBackendClient: Bool { true }

            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "unused")
            }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "unused")
            }
            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                HostReachabilityProbeResult(latencyMs: 20, isSelectedHostOnline: false)
            }
            func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
                // Host A is disconnected in relay list and returned empty succeededInstanceUuids,
                // while Host B is connected and healthy.
                return KmpFederatedSyncResult(
                    workspaces: [],
                    summaries: [],
                    cloudProjects: [],
                    cloudWarmingUp: false,
                    availableRelayInstances: [
                        RelayInstanceInfo(uuid: hostBId, name: "Mac-B", version: "2.35.0", supportsChunking: true, status: .connected),
                        RelayInstanceInfo(uuid: hostAId, name: "Mac-A", version: "2.35.0", supportsChunking: true, status: .disconnected)
                    ],
                    succeededInstanceUuids: [],
                    cloudSucceeded: true,
                    authoritativeSummaryInstanceUuids: []
                )
            }
            func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cas-1" }
            func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
                KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
            }
            func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
                throw AntigravityRPCError.interactionRejected
            }
            func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
            func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
            func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
            func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
            func onBackground() {}
            func onForeground() async {}
            func disconnectAndClearCredentials() async {}
        }

        let store = AntigravitySessionStore.makeLiveStore()
        let kmp = EmptyHostAKmpDouble(hostAId: hostA.instanceId, hostBId: hostB.instanceId)
        store.kmpEngine = kmp
        store.rpcClient = AntigravityRPCClient(
            host: hostB,
            sessionCookie: "SAPISID=test; SID=test",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000"
        )
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.activeHost = hostB
        store.hosts = [hostB, hostA]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostB.instanceId, name: "Mac-B", version: "2.35.0", supportsChunking: true, status: .connected),
            RelayInstanceInfo(uuid: hostA.instanceId, name: "Mac-A", version: "2.35.0", supportsChunking: true, status: .connected)
        ]
        store.selectedHostScope = AgentsHostFilterScope.localHost(id: hostA.instanceId, name: hostA.hostname)

        // Trigger multiple empty syncs for target Host A so failure threshold is exceeded.
        for _ in 0..<3 {
            await store.refreshWorkspacesAndSummaries(
                forceFullSync: true,
                includeAutomations: false,
                skipRelayMetadataProbe: true,
                targetScope: AgentsHostFilterScope.localHost(id: hostA.instanceId, name: hostA.hostname)
            )
        }

        XCTAssertTrue(store.activeHost.isOnline, "Healthy activeHost B must NEVER be marked offline when target Host A returns empty!")
        XCTAssertEqual(store.activeHost.instanceId, hostB.instanceId)
        XCTAssertTrue(store.isLiveBackendConnected, "Global isLiveBackendConnected must stay true while activeHost B is online!")
        let hostBEntry = store.hosts.first(where: { $0.instanceId == hostB.instanceId })
        let hostAEntry = store.hosts.first(where: { $0.instanceId == hostA.instanceId })
        XCTAssertEqual(hostBEntry?.isOnline, true, "Host B entry in hosts[] must stay online")
        XCTAssertEqual(hostAEntry?.isOnline, false, "Target Host A entry in hosts[] must be marked offline")
    }

    @MainActor
    func testDuplicateDisplayNameHostsAndEmptyRelayListNeverCrossContaminateOnlineStatus() {
        let store = AntigravitySessionStore.makeLiveStore()
        let hostA = RemoteHostInstance(
            instanceId: "dup-uuid-a",
            hostname: "MacBook Pro",
            version: "2.35.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/dup-uuid-a")!,
            isOnline: false
        )
        let hostB = RemoteHostInstance(
            instanceId: "dup-uuid-b",
            hostname: "MacBook Pro",
            version: "2.35.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/dup-uuid-b")!,
            isOnline: true
        )
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.activeHost = hostB
        store.hosts = [hostB, hostA]
        // Host A is absent from availableRelayInstances while same-name Host B is connected.
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostB.instanceId, name: "MacBook Pro", version: "2.35.0", supportsChunking: true, status: .connected)
        ]

        XCTAssertFalse(
            store.isLocalHostOnline(instanceId: hostA.instanceId, hostname: hostA.hostname),
            "Absent Host A must NEVER inherit online status from another physical machine with the same display name 'MacBook Pro'"
        )
        XCTAssertTrue(
            store.isLocalHostOnline(instanceId: hostB.instanceId, hostname: hostB.hostname),
            "Host B must report online"
        )

        // When availableRelayInstances is empty and target UUID is unknown, must NOT fall back to activeHost.isOnline!
        store.availableRelayInstances = []
        XCTAssertFalse(
            store.isLocalHostOnline(instanceId: "unknown-host-uuid", hostname: "Unknown Mac"),
            "Unknown host with empty relay list must NOT inherit activeHost.isOnline"
        )
    }
}
