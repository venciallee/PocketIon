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

    @MainActor
    func testConcurrentOutboxReplayNeverDropsFollowUpMigrationAndCoalescesWaiters() async {
        actor GateableOutboxKmpDouble: AntigravityKmpEnginePort {
            nonisolated var engineName: String { "GateableOutboxKmpDouble" }
            nonisolated var lastHandshakeDiagnostic: String { "" }
            nonisolated var isSummaryStreamHealthy: Bool { true }
            nonisolated var isUsingShortPollingFallback: Bool { false }
            nonisolated var hasActiveBackendClient: Bool { true }

            private var callCount: Int = 0
            private var inFlightCount: Int = 0
            private var maxConcurrentCount: Int = 0
            private var firstCallStarted: CheckedContinuation<Void, Never>?
            private var firstCallRelease: CheckedContinuation<Void, Never>?
            private var nextResult = KmpOutboxReplayResult(replayedCount: 0, migratedCascadeIds: [:])

            func setNextResult(_ result: KmpOutboxReplayResult) {
                nextResult = result
            }

            func waitForFirstCallToStart() async {
                if callCount > 0 { return }
                await withCheckedContinuation { cont in
                    firstCallStarted = cont
                }
            }

            func releaseFirstCall() {
                firstCallRelease?.resume()
                firstCallRelease = nil
            }

            func stats() -> (calls: Int, maxConcurrent: Int) {
                (callCount, maxConcurrentCount)
            }

            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "unused")
            }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "unused")
            }
            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
            }
            func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
                KmpFederatedSyncResult(workspaces: [], summaries: [], cloudProjects: [], cloudWarmingUp: false, availableRelayInstances: [])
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
            func replayPendingOutboxWithMigrations(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> KmpOutboxReplayResult {
                callCount += 1
                inFlightCount += 1
                maxConcurrentCount = max(maxConcurrentCount, inFlightCount)
                defer { inFlightCount -= 1 }
                if callCount == 1 {
                    firstCallStarted?.resume()
                    firstCallStarted = nil
                    await withCheckedContinuation { cont in
                        firstCallRelease = cont
                    }
                    return KmpOutboxReplayResult(replayedCount: 0, migratedCascadeIds: [:])
                }
                return nextResult
            }
            func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
            nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
            nonisolated func onBackground() {}
            func onForeground() async {}
            func disconnectAndClearCredentials() async {}
        }

        let host = RemoteHostInstance(
            instanceId: "inst-outbox-race-1",
            hostname: "Mac-Outbox",
            version: "2.35.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-outbox-race-1")!,
            isOnline: true
        )
        let engine = GateableOutboxKmpDouble()
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isCloudOnline = true

        let optimisticId = "cas-race-77"
        let serverId = "srv-race-77"
        store.summaries.insert(
            CascadeSummary(
                cascadeId: optimisticId,
                title: "Queued Prompt",
                projectSlug: "Recents",
                workspaceUri: "",
                branchName: "",
                status: .pending,
                stepCount: 1,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            ),
            at: 0
        )
        store.stepsByCascadeId[optimisticId] = [
            CascadeStep(cascadeId: optimisticId, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello", isQueuedInOutbox: true)
        ]
        store.activeCascadeId = optimisticId
        store.activeRoute = .cascadeChat(optimisticId)

        // Start Pass 1 (simulating background reconnect replay) and pause it while in-flight.
        let pass1 = Task { @MainActor in
            await store.replayPendingOutbox()
        }
        await engine.waitForFirstCallToStart()

        // While Pass 1 is in-flight, configure the migration and fire TWO concurrent replay calls.
        await engine.setNextResult(KmpOutboxReplayResult(replayedCount: 1, migratedCascadeIds: [optimisticId: serverId]))
        let pass2a = Task { @MainActor in
            await store.replayPendingOutbox()
        }
        let pass2b = Task { @MainActor in
            await store.replayPendingOutbox()
        }
        await Task.yield()
        await engine.releaseFirstCall()

        await pass1.value
        await pass2a.value
        await pass2b.value

        let stats = await engine.stats()
        XCTAssertEqual(stats.maxConcurrent, 1, "Outbox replay passes must never execute concurrently")
        XCTAssertEqual(stats.calls, 2, "Two concurrent waiters while Pass 1 is busy must coalesce into exactly ONE follow-up pass")
        XCTAssertEqual(store.activeCascadeId, serverId, "Follow-up replay must not be silently dropped when Pass 1 was in-flight")
        XCTAssertEqual(store.activeRoute, .cascadeChat(serverId))
        XCTAssertEqual(store.stepsByCascadeId[serverId]?.first?.isQueuedInOutbox, false)
    }
}
