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

        // 2. Backend 500 error preserves host and tells the user
        await engine.setShouldFail(true)
        let deletedFailed = await store.deleteOfflineHost(instanceUuid: "uuid-offline")
        XCTAssertFalse(deletedFailed)
        XCTAssertEqual(store.currentActionFeedback?.tone, .error)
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

    @MainActor
    func testDeleteOfflineHostPurgesMemoryDiskAndDoesNotResurrectOnColdLaunch() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("offline-host-purge-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(projectionStore: projectionStore)
        store.isVerificationMode = true
        let baseEndpoint = store.activeHost.endpointURL
        let onlineHost = RemoteHostInstance(
            instanceId: "uuid-online",
            hostname: "demo-mac",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: baseEndpoint.appendingPathComponent("r/uuid-online"),
            isOnline: true
        )
        let offlineHost = RemoteHostInstance(
            instanceId: "uuid-offline",
            hostname: "demo-pc",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: baseEndpoint.appendingPathComponent("r/uuid-offline"),
            isOnline: false
        )
        store.activeHost = onlineHost
        store.hosts = [onlineHost, offlineHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "uuid-online", name: "demo-mac", version: "2.42.0", status: .connected),
            RelayInstanceInfo(uuid: "uuid-offline", name: "demo-pc", version: "2.42.0", status: .disconnected)
        ]

        let onlineURI = URL(fileURLWithPath: "/demo/online-repo").absoluteString
        let offlineURI = URL(fileURLWithPath: "/demo/offline-repo").absoluteString
        let cloudURI = "cloud" + "://cloud-repo"

        let onlineProj = ProjectWorkspace(
            id: "proj-online",
            name: "online-repo",
            pathDisplay: "/demo/online-repo",
            workspaceUri: onlineURI,
            runtime: .macBookPro,
            hostName: "demo-mac",
            activeBranch: "main",
            originInstanceUuid: "uuid-online"
        )
        let offlineProj = ProjectWorkspace(
            id: "proj-offline",
            name: "offline-repo",
            pathDisplay: "/demo/offline-repo",
            workspaceUri: offlineURI,
            runtime: .macBookPro,
            hostName: "demo-pc",
            activeBranch: "main",
            originInstanceUuid: "uuid-offline"
        )
        let cloudProj = ProjectWorkspace(
            id: "proj-cloud",
            name: "cloud-repo",
            pathDisplay: "cloud-repo",
            workspaceUri: cloudURI,
            runtime: .cloud,
            hostName: "Antigravity",
            activeBranch: "main"
        )
        let onlineSum = CascadeSummary(
            cascadeId: "cid-online",
            title: "Online task",
            projectSlug: "online-repo",
            workspaceUri: onlineURI,
            status: .done,
            stepCount: 1,
            statusSubtitle: "Done",
            originInstanceUuid: "uuid-online",
            originHostName: "demo-mac"
        )
        let offlineSum = CascadeSummary(
            cascadeId: "cid-offline",
            title: "Offline task",
            projectSlug: "offline-repo",
            workspaceUri: offlineURI,
            status: .done,
            stepCount: 1,
            statusSubtitle: "Done",
            originInstanceUuid: "uuid-offline",
            originHostName: "demo-pc"
        )
        let cloudSum = CascadeSummary(
            cascadeId: "cid-cloud",
            title: "Cloud task",
            projectSlug: "cloud-repo",
            workspaceUri: cloudURI,
            status: .done,
            stepCount: 1,
            statusSubtitle: "Done",
            isCloud: true
        )

        store.projects = [onlineProj, offlineProj, cloudProj]
        store.workspaces = [
            WorkspaceInfo(workspaceUri: onlineProj.workspaceUri, displayName: "online-repo", originInstanceUuid: "uuid-online", originHostName: "demo-mac"),
            WorkspaceInfo(workspaceUri: offlineProj.workspaceUri, displayName: "offline-repo", originInstanceUuid: "uuid-offline", originHostName: "demo-pc")
        ]
        store.summaries = [onlineSum, offlineSum, cloudSum]
        store.selectedProjectId = "proj-offline"
        store.activeCascadeId = "cid-offline"
        let offlineStep = CascadeStep(cascadeId: "cid-offline", stepIndex: 0, type: .userInput, status: .done, userInput: "hello")
        store.stepsByCascadeId["cid-offline"] = [offlineStep]

        await projectionStore.saveHostProjection(HostProjectionSnapshot(
            hostKey: "host:uuid-online",
            instanceId: "uuid-online",
            hostname: "demo-mac",
            isCloud: false,
            summaries: [onlineSum],
            projects: [onlineProj]
        ))
        await projectionStore.saveHostProjection(HostProjectionSnapshot(
            hostKey: "host:uuid-offline",
            instanceId: "uuid-offline",
            hostname: "demo-pc",
            isCloud: false,
            summaries: [offlineSum],
            projects: [offlineProj]
        ))
        await projectionStore.saveHostProjection(HostProjectionSnapshot(
            hostKey: "cloud",
            instanceId: nil,
            hostname: "Antigravity",
            isCloud: true,
            summaries: [cloudSum],
            projects: [cloudProj]
        ))
        await projectionStore.saveProjectedSteps([offlineStep], for: "cid-offline")
        await projectionStore.saveProjects(store.projects)
        await projectionStore.saveProjectedSummaries(store.summaries)

        let deleted = await store.deleteOfflineHost(instanceUuid: "uuid-offline")
        XCTAssertTrue(deleted)

        // In-memory purge verified
        XCTAssertFalse(store.projects.contains(where: { $0.originInstanceUuid == "uuid-offline" }))
        XCTAssertFalse(store.workspaces.contains(where: { $0.originInstanceUuid == "uuid-offline" }))
        XCTAssertFalse(store.summaries.contains(where: { $0.originInstanceUuid == "uuid-offline" }))
        XCTAssertNil(store.stepsByCascadeId["cid-offline"])
        XCTAssertEqual(store.activeCascadeId, "")
        XCTAssertNotEqual(store.selectedProjectId, "proj-offline")
        XCTAssertTrue(store.projects.contains(where: { $0.id == "proj-online" }))
        XCTAssertTrue(store.projects.contains(where: { $0.id == "proj-cloud" }))

        // Disk purge verified
        let remainingShards = await projectionStore.loadAllHostProjections()
        XCTAssertFalse(remainingShards.contains(where: { $0.hostKey == "host:uuid-offline" }))
        let cachedOfflineSteps = await projectionStore.loadProjectedSteps(cascadeId: "cid-offline")
        XCTAssertTrue(cachedOfflineSteps.isEmpty)

        // Cold-start rehydration must NOT resurrect deleted offline host
        let coldProjectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let coldStore = AntigravitySessionStore.makeLiveStore(projectionStore: coldProjectionStore)
        await coldStore.hydratePersistedHostProjectionsIfNeeded()
        XCTAssertFalse(coldStore.projects.contains(where: { $0.originInstanceUuid == "uuid-offline" }))
        XCTAssertFalse(coldStore.summaries.contains(where: { $0.originInstanceUuid == "uuid-offline" }))
        XCTAssertTrue(coldStore.projects.contains(where: { $0.name == "online-repo" && $0.originInstanceUuid == "uuid-online" }))
        XCTAssertTrue(coldStore.projects.contains(where: { $0.name == "cloud-repo" && $0.runtime == .cloud }))
    }

    @MainActor
    func testOrphanedCloudRelayHostPrunedWhileRetainedOfflineDirectAndCloudSurvive() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("orphan-relay-prune-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(projectionStore: projectionStore)
        let baseEndpoint = store.activeHost.endpointURL

        let onlineHost = RemoteHostInstance(
            instanceId: "uuid-online",
            hostname: "demo-mac",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: baseEndpoint.appendingPathComponent("r/uuid-online"),
            isOnline: true
        )
        let offlineHost = RemoteHostInstance(
            instanceId: "uuid-offline",
            hostname: "demo-pc",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: baseEndpoint.appendingPathComponent("r/uuid-offline"),
            isOnline: false
        )
        let orphanHost = RemoteHostInstance(
            instanceId: "uuid-orphan",
            hostname: "demo-orphan",
            version: "2.42.0",
            channel: .cloudRelay,
            endpointURL: baseEndpoint.appendingPathComponent("r/uuid-orphan"),
            isOnline: false
        )
        let directHost = RemoteHostInstance(
            instanceId: "direct-demo-lan",
            hostname: "demo-lan",
            version: "2.42.0",
            channel: .directHost,
            endpointURL: baseEndpoint,
            isOnline: true
        )
        let onlineInst = RelayInstanceInfo(uuid: "uuid-online", name: "demo-mac", version: "2.42.0", status: .connected)
        let offlineInst = RelayInstanceInfo(uuid: "uuid-offline", name: "demo-pc", version: "2.42.0", status: .disconnected)

        store.activeHost = onlineHost
        store.hosts = [onlineHost, offlineHost, orphanHost, directHost]
        store.availableRelayInstances = [onlineInst, offlineInst]

        let onlineURI = URL(fileURLWithPath: "/demo/online").absoluteString
        let offlineURI = URL(fileURLWithPath: "/demo/offline").absoluteString
        let orphanURI = URL(fileURLWithPath: "/demo/orphan").absoluteString
        let lanURI = URL(fileURLWithPath: "/demo/lan").absoluteString
        let cloudURI = "cloud" + "://cloud-repo"

        let onlineProj = ProjectWorkspace(id: "p-online", name: "online-repo", pathDisplay: "/demo/online", workspaceUri: onlineURI, runtime: .macBookPro, hostName: "demo-mac", activeBranch: "main", originInstanceUuid: "uuid-online")
        let offlineProj = ProjectWorkspace(id: "p-offline", name: "offline-repo", pathDisplay: "/demo/offline", workspaceUri: offlineURI, runtime: .macBookPro, hostName: "demo-pc", activeBranch: "main", originInstanceUuid: "uuid-offline")
        let orphanProj = ProjectWorkspace(id: "p-orphan", name: "orphan-repo", pathDisplay: "/demo/orphan", workspaceUri: orphanURI, runtime: .macBookPro, hostName: "demo-orphan", activeBranch: "main", originInstanceUuid: "uuid-orphan")
        let directProj = ProjectWorkspace(id: "p-direct", name: "lan-repo", pathDisplay: "/demo/lan", workspaceUri: lanURI, runtime: .macBookPro, hostName: "demo-lan", activeBranch: "main", originInstanceUuid: "direct-demo-lan")
        let cloudProj = ProjectWorkspace(id: "p-cloud", name: "cloud-repo", pathDisplay: "cloud-repo", workspaceUri: cloudURI, runtime: .cloud, hostName: "Antigravity", activeBranch: "main")

        let offlineSum = CascadeSummary(cascadeId: "c-offline", title: "Offline retained", projectSlug: "offline-repo", workspaceUri: offlineURI, status: .done, stepCount: 1, statusSubtitle: "Done", originInstanceUuid: "uuid-offline", originHostName: "demo-pc")
        let orphanSum = CascadeSummary(cascadeId: "c-orphan", title: "Orphan stale", projectSlug: "orphan-repo", workspaceUri: orphanURI, status: .done, stepCount: 1, statusSubtitle: "Done", originInstanceUuid: "uuid-orphan", originHostName: "demo-orphan")
        let directSum = CascadeSummary(cascadeId: "c-direct", title: "LAN retained", projectSlug: "lan-repo", workspaceUri: lanURI, status: .done, stepCount: 1, statusSubtitle: "Done", originInstanceUuid: "direct-demo-lan", originHostName: "demo-lan")
        let cloudSum = CascadeSummary(cascadeId: "c-cloud", title: "Cloud retained", projectSlug: "cloud-repo", workspaceUri: cloudURI, status: .done, stepCount: 1, statusSubtitle: "Done", isCloud: true)

        store.projects = [onlineProj, offlineProj, orphanProj, directProj, cloudProj]
        store.summaries = [offlineSum, orphanSum, directSum, cloudSum]

        await projectionStore.saveHostProjection(HostProjectionSnapshot(hostKey: "host:uuid-online", instanceId: "uuid-online", hostname: "demo-mac", summaries: [], projects: [onlineProj]))
        await projectionStore.saveHostProjection(HostProjectionSnapshot(hostKey: "host:uuid-offline", instanceId: "uuid-offline", hostname: "demo-pc", summaries: [offlineSum], projects: [offlineProj]))
        await projectionStore.saveHostProjection(HostProjectionSnapshot(hostKey: "host:uuid-orphan", instanceId: "uuid-orphan", hostname: "demo-orphan", summaries: [orphanSum], projects: [orphanProj]))
        await projectionStore.saveHostProjection(HostProjectionSnapshot(hostKey: "host:direct-demo-lan", instanceId: "direct-demo-lan", hostname: "demo-lan", summaries: [directSum], projects: [directProj]))
        await projectionStore.saveHostProjection(HostProjectionSnapshot(hostKey: "cloud", instanceId: nil, hostname: "Antigravity", isCloud: true, summaries: [cloudSum], projects: [cloudProj]))

        // Authoritative ListInstances includes online + disconnected offline host, excludes uuid-orphan
        await store.pruneOrphanedCloudRelayHostsIfAuthoritative([onlineInst, offlineInst])

        XCTAssertFalse(store.hosts.contains(where: { $0.instanceId == "uuid-orphan" }))
        XCTAssertFalse(store.projects.contains(where: { $0.id == "p-orphan" }))
        XCTAssertFalse(store.summaries.contains(where: { $0.cascadeId == "c-orphan" }))

        // Retained online, retained offline (disconnected), Direct LAN, and Cloud all survive
        XCTAssertTrue(store.projects.contains(where: { $0.id == "p-online" }))
        XCTAssertTrue(store.projects.contains(where: { $0.id == "p-offline" }))
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == "c-offline" }))
        XCTAssertTrue(store.projects.contains(where: { $0.id == "p-direct" }))
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == "c-direct" }))
        XCTAssertTrue(store.projects.contains(where: { $0.id == "p-cloud" }))
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == "c-cloud" }))

        let shardsAfter = await projectionStore.loadAllHostProjections()
        XCTAssertFalse(shardsAfter.contains(where: { $0.hostKey == "host:uuid-orphan" }))
        XCTAssertTrue(shardsAfter.contains(where: { $0.hostKey == "host:uuid-offline" }))
        XCTAssertTrue(shardsAfter.contains(where: { $0.hostKey == "host:direct-demo-lan" }))
        XCTAssertTrue(shardsAfter.contains(where: { $0.hostKey == "cloud" }))
    }
}
