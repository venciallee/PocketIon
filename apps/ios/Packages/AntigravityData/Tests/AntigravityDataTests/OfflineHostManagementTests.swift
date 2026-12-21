import XCTest
@testable import AntigravityData

final class OfflineHostManagementTests: XCTestCase {

    func testDeleteInstanceCodecAndSortingCollapseMatchBrowserRules() throws {
        let encoded = try CloudRelayJSPBCodec.encodeDeleteInstanceRequest(instanceUuid: "  uuid-offline-1  ")
        XCTAssertEqual(String(data: encoded, encoding: .utf8), #"["uuid-offline-1"]"#)
        XCTAssertTrue(CloudRelayJSPBCodec.isInstanceAlreadyDeletedError(statusCode: 404, bodyText: ""))
        XCTAssertTrue(CloudRelayJSPBCodec.isInstanceAlreadyDeletedError(statusCode: 400, bodyText: #"[5,"NOT_FOUND"]"#))
        XCTAssertFalse(CloudRelayJSPBCodec.isInstanceAlreadyDeletedError(statusCode: 500, bodyText: "internal"))

        let offOld = RelayInstanceInfo(uuid: "u-off-old", name: "demo-off-old", status: .disconnected, updatedAt: Date(timeIntervalSince1970: 1000))
        let onNew = RelayInstanceInfo(uuid: "u-on", name: "demo-on", status: .connected, updatedAt: Date(timeIntervalSince1970: 5000))
        let idle = RelayInstanceInfo(uuid: "u-idle", name: "demo-idle", status: .idle, updatedAt: Date(timeIntervalSince1970: 4000))
        let offRecent = RelayInstanceInfo(uuid: "u-off-new", name: "demo-off-new", status: .disconnected, updatedAt: Date(timeIntervalSince1970: 3000))
        let offExtra = RelayInstanceInfo(uuid: "u-off-extra", name: "demo-off-extra", status: .disconnected, updatedAt: Date(timeIntervalSince1970: 500))

        let sorted = RelayInstanceInfo.sortForDisplay([offOld, idle, offExtra, onNew, offRecent])
        XCTAssertEqual(sorted.map(\.uuid), ["u-on", "u-idle", "u-off-new", "u-off-old", "u-off-extra"])

        let collapsed = RelayInstanceInfo.partitionCollapsed(sorted, showAll: false, mustIncludeUuid: nil)
        XCTAssertTrue(collapsed.canCollapse)
        XCTAssertEqual(collapsed.visible.map(\.uuid), ["u-on", "u-idle", "u-off-new"])
        XCTAssertEqual(collapsed.hiddenCount, 2)

        let pinnedCollapsed = RelayInstanceInfo.partitionCollapsed(sorted, showAll: false, mustIncludeUuid: "u-off-extra")
        XCTAssertTrue(pinnedCollapsed.canCollapse)
        XCTAssertEqual(pinnedCollapsed.visible.map(\.uuid), ["u-on", "u-idle", "u-off-new", "u-off-extra"])

        let expanded = RelayInstanceInfo.partitionCollapsed(sorted, showAll: true, mustIncludeUuid: nil)
        XCTAssertEqual(expanded.visible.count, 5)
    }

    @MainActor
    func testSessionStoreDeleteOfflineHostCallsEnginePrunesStateAndBlocksOnlineHost() async throws {
        actor DeletingMockKmpEngine: AntigravityKmpEnginePort {
            var deletedUuids: [String] = []
            var shouldFail = false
            nonisolated var engineName: String { "mock-delete-kmp" }

            func setShouldFail(_ fail: Bool) { shouldFail = fail }

            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                HostReachabilityProbeResult(latencyMs: 12)
            }
            func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
            func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
                KmpFederatedSyncResult(workspaces: [], summaries: [])
            }
            func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
            func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
                KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false)
            }
            func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
                throw AntigravityRPCError.interactionRejected
            }
            func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
            func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
            nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
            nonisolated func onBackground() {}
            func onForeground() async {}
            func disconnectAndClearCredentials() async {}
            func deleteRelayInstance(instanceUuid: String) async throws {
                if shouldFail {
                    throw AntigravityRPCError.httpError(statusCode: 500, body: "DeleteInstance server HTTP 500")
                }
                deletedUuids.append(instanceUuid)
            }
        }

        let engine = DeletingMockKmpEngine()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        let onlineInst = RelayInstanceInfo(uuid: "uuid-online", name: "demo-mac", version: "2.42.0", status: .connected)
        let offlineInst = RelayInstanceInfo(uuid: "uuid-offline", name: "demo-pc", version: "2.42.0", status: .disconnected)
        let staleHost = RemoteHostInstance(
            instanceId: "uuid-stale",
            hostname: "demo-stale",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/uuid-stale")!,
            isOnline: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: "uuid-online",
            hostname: "demo-mac",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/uuid-online")!,
            isOnline: true
        )
        store.hosts = [
            store.activeHost,
            RemoteHostInstance(
                instanceId: "uuid-offline",
                hostname: "demo-pc",
                version: "2.42.0",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/uuid-offline")!,
                isOnline: false
            ),
            staleHost
        ]
        store.availableRelayInstances = [onlineInst, offlineInst]

        // Authoritative availableRelayInstances hides stale absent Cloud Relay host from pairedLocalHosts
        XCTAssertEqual(Set(store.pairedLocalHosts.map(\.instanceId)), ["uuid-online", "uuid-offline"])

        // 1. Online host is rejected safely
        let deletedOnline = await store.deleteOfflineHost(instanceUuid: "uuid-online")
        XCTAssertFalse(deletedOnline)
        let deletedSoFar = await engine.deletedUuids
        XCTAssertTrue(deletedSoFar.isEmpty)

        // 2. Backend 500 error preserves host and surfaces connectionErrorText
        await engine.setShouldFail(true)
        let deletedFailed = await store.deleteOfflineHost(instanceUuid: "uuid-offline")
        XCTAssertFalse(deletedFailed)
        XCTAssertNotNil(store.connectionErrorText)
        XCTAssertTrue(store.availableRelayInstances.contains(where: { $0.uuid == "uuid-offline" }))
        XCTAssertTrue(store.deletingHostIds.isEmpty)

        // 3. Succeeding delete removes offline host cleanly
        await engine.setShouldFail(false)
        let deletedOk = await store.deleteOfflineHost(instanceUuid: "uuid-offline")
        XCTAssertTrue(deletedOk)
        let recorded = await engine.deletedUuids
        XCTAssertEqual(recorded, ["uuid-offline"])
        XCTAssertEqual(store.availableRelayInstances.map(\.uuid), ["uuid-online"])
        XCTAssertFalse(store.hosts.contains(where: { $0.instanceId == "uuid-offline" }))
        XCTAssertNil(store.connectionErrorText)
    }
}
