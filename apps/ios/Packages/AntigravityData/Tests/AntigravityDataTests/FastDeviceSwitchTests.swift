import Foundation
import XCTest
@testable import AntigravityData

@MainActor
final class FastDeviceSwitchTests: XCTestCase {

    private final class MockFailingKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
        var switchCalls: [String] = []
        var syncScopeCalls: [AgentsHostFilterScope] = []
        var refreshCalls: [(scope: AgentsHostFilterScope, skipRelayList: Bool)] = []
        var shouldThrowOnSwitch = false
        var refreshDelayNs: UInt64 = 0
        var summariesToReturnByHostId: [String: [CascadeSummary]] = [:]

        var engineName: String { "mock-fast-switch-kmp" }

        func connectDirectLan(
            endpointURLString: String,
            csrfToken: String,
            certSHA256: String?,
            hostName: String,
            isRestoringSavedSession: Bool
        ) async throws -> BackendHandshakeResult {
            BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], resolvedHostname: hostName, isSelectedHostOnline: true)
        }

        func connectCloudRelay(
            relayURLString: String,
            sessionCookie: String,
            authUser: String?,
            resolvedInstanceUuid: String?,
            relayApiKey: String?,
            hostName: String,
            isRestoringSavedSession: Bool,
            strictTargetMatch: Bool
        ) async throws -> BackendHandshakeResult {
            BackendHandshakeResult(latencyMs: 15, workspaces: [], summaries: [], resolvedHostname: hostName, resolvedInstanceUuid: resolvedInstanceUuid, isSelectedHostOnline: true)
        }

        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            HostReachabilityProbeResult(latencyMs: 15, isSelectedHostOnline: true)
        }

        func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {
            switchCalls.append(instance.uuid)
            if shouldThrowOnSwitch {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Relay target binding failed")
            }
        }

        func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {
            syncScopeCalls.append(scope)
        }

        func refreshWorkspacesAndSummaries(
            hostScope: AgentsHostFilterScope,
            skipRelayListRefresh: Bool
        ) async throws -> KmpFederatedSyncResult {
            refreshCalls.append((hostScope, skipRelayListRefresh))
            if refreshDelayNs > 0 {
                try await Task.sleep(nanoseconds: refreshDelayNs)
            }
            if case .localHost(let id, _) = hostScope {
                return KmpFederatedSyncResult(
                    workspaces: [],
                    summaries: summariesToReturnByHostId[id] ?? [],
                    cloudProjects: [],
                    availableRelayInstances: [],
                    succeededInstanceUuids: [id],
                    cloudSucceeded: false,
                    latencyMs: 30,
                    authoritativeSummaryInstanceUuids: [id],
                    authoritativeWorkspaceInstanceUuids: [id]
                )
            }
            return KmpFederatedSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [],
                availableRelayInstances: [],
                succeededInstanceUuids: [],
                cloudSucceeded: hostScope == .antigravityCloud,
                latencyMs: 25,
                authoritativeSummaryInstanceUuids: [],
                authoritativeWorkspaceInstanceUuids: []
            )
        }

        func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
        func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cas-mock" }
        func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
            KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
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
    }

    func testListedTargetWithoutSyncEvidenceIsNotOfflineAndSelectionReachesEngine() {
        let engine = MockFailingKmpEngine()
        let host = RemoteHostInstance(instanceId: "alpha", hostname: "One", channel: .cloudRelay,
                                      endpointURL: URL(string: "https://example.invalid/r/alpha")!, isOnline: true)
        let store = AntigravitySessionStore(hosts: [host], activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "alpha", name: "One", status: .connected),
            RelayInstanceInfo(uuid: "beta", name: "Two", status: .connected)
        ]
        let beta = AgentsHostFilterScope.localHost(id: "beta", name: "Two")
        store.selectedHostScope = beta
        XCTAssertTrue(store.isLocalHostOnline(instanceId: "beta", hostname: "Two"))
        XCTAssertEqual(store.currentTargetHostSyncHealth.syncState, .syncing)
        XCTAssertEqual(engine.syncScopeCalls.last, beta)
        let alpha = AgentsHostFilterScope.localHost(id: "alpha", name: "One")
        store.recordVerifiedSummaries(["alpha"], cloud: false)
        XCTAssertEqual(store.displaySyncState(for: alpha), .fresh)
        XCTAssertEqual(store.displaySyncState(for: beta), .syncing)
        store.hostSyncHealthTracker.recordSyncFailure(hostId: "beta", reason: "unregistered", isTunnelUnavailable: true)
        XCTAssertEqual(store.displaySyncState(for: beta), .unavailable)
        XCTAssertEqual(store.displaySyncState(for: alpha), .fresh)
        store.recordVerifiedSummaries(["beta"], cloud: false)
        XCTAssertEqual(store.displaySyncState(for: beta), .fresh)
        store.hostSyncHealthTracker.recordStreamDisconnected(hostId: "beta")
        XCTAssertEqual(store.displaySyncState(for: beta), .degraded)
        store.kmpDisplayStatusByHost = ["alpha": .degraded, "beta": .fresh]
        XCTAssertEqual(store.displaySyncState(for: alpha), .degraded)
        XCTAssertEqual(store.displaySyncState(for: beta), .fresh)
        XCTAssertEqual(store.displaySyncState(for: .allHosts), .degraded)
        // A dropped tunnel is "reconnecting" even when the host list already says offline.
        store.kmpDisplayStatusByHost = ["alpha": .fresh, "beta": .reconnecting]
        XCTAssertEqual(store.displaySyncState(for: beta), .reconnecting)
        store.availableRelayInstances[1] = store.availableRelayInstances[1].withStatus(.disconnected)
        XCTAssertEqual(store.displaySyncState(for: beta), .reconnecting)
        // The header must not jump to "Cloud Only" while the only computer reconnects.
        store.availableRelayInstances[0] = store.availableRelayInstances[0].withStatus(.disconnected)
        store.isCloudOnline = true
        XCTAssertTrue(store.isCloudOnlyConnected)
        XCTAssertFalse(store.showsCloudOnly)
        XCTAssertEqual(store.displaySyncState(for: .allHosts), .reconnecting)
        store.kmpDisplayStatusByHost["beta"] = .unavailable
        XCTAssertTrue(store.showsCloudOnly)
        XCTAssertEqual(store.displaySyncState(for: beta), .unavailable)
        store.kmpDisplayStatusByHost["beta"] = .reconnecting
        store.isDeviceNetworkReachable = false
        XCTAssertEqual(store.displaySyncState(for: beta), .unavailable)
        XCTAssertEqual(store.displaySyncState(for: alpha), .unavailable)
    }

    func testMenuSwitchHasZero140msArtificialDelayAndRecords5Milestones() async throws {
        let hostA = RemoteHostInstance(
            instanceId: "host-a-uuid",
            hostname: "Host-Alpha",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-a-uuid")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "host-b-uuid",
            hostname: "Host-Beta",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-b-uuid")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(hosts: [hostA, hostB], activeHost: hostA, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-a-uuid", name: "Host-Alpha", version: "2.40.0", status: .connected),
            RelayInstanceInfo(uuid: "host-b-uuid", name: "Host-Beta", version: "2.40.0", status: .connected),
        ]
        store.selectedHostScope = .localHost(id: "host-a-uuid", name: "Host-Alpha")
        store.summaries = [
            CascadeSummary(cascadeId: "cas-a", title: "Alpha Cached", workspaceUri: "file:///Users/dev/alpha", status: .done, stepCount: 4, originInstanceUuid: "host-a-uuid", originHostName: "Host-Alpha"),
            CascadeSummary(cascadeId: "cas-b", title: "Beta Cached", workspaceUri: "file:///Users/dev/beta", status: .done, stepCount: 3, originInstanceUuid: "host-b-uuid", originHostName: "Host-Beta"),
        ]
        store.hostRefreshExecutorOverrideForTesting = { _ in
            try await Task.sleep(nanoseconds: 120_000_000)
            return ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [
                    CascadeSummary(cascadeId: "cas-b-fresh", title: "Beta Fresh", workspaceUri: "file:///Users/dev/beta", status: .done, stepCount: 5, originInstanceUuid: "host-b-uuid", originHostName: "Host-Beta"),
                ],
                cloudProjects: [],
                relayInstances: [],
                refreshedLocalHostUuids: ["host-b-uuid"],
                refreshedLocalHostNames: ["Host-Beta"],
                refreshedCloud: false,
                targetReachable: true,
                latencyMs: 120
            )
        }

        let scopeB = AgentsHostFilterScope.localHost(id: "host-b-uuid", name: "Host-Beta")
        store.scheduleHostScopeSwitchFromMenu(scopeB, entryPoint: .homeMenu)
        // Yield a couple of main-actor turns (well below the old 140ms artificial sleep!)
        try await Task.sleep(nanoseconds: 25_000_000)

        XCTAssertEqual(store.selectedHostScope, scopeB)
        XCTAssertEqual(store.activeHost.instanceId, "host-b-uuid")
        XCTAssertFalse(store.isSwitchingHost, "Fast interactive switch must not hold blocking isSwitchingHost spinner")

        let record = try XCTUnwrap(store.deviceSwitchTelemetry.latestRecord())
        XCTAssertLessThan(record.selectionVisibleMs ?? 999, 100, "Must not have 140ms artificial menu sleep")
        XCTAssertLessThan(record.firstContentMs ?? 999, 100)
        XCTAssertLessThan(record.interactiveReadyMs ?? 999, 100)
        XCTAssertFalse(record.toTargetHash.contains("Host-Beta"))
        XCTAssertFalse(record.toTargetHash.contains("host-b-uuid"))
    }

    func testScopedRefreshPreservesOtherHostPreloadCooldowns() async {
        let hostA = RemoteHostInstance(
            instanceId: "host-a-uuid",
            hostname: "Host-Alpha",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-a-uuid")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "host-b-uuid",
            hostname: "Host-Beta",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-b-uuid")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(hosts: [hostA, hostB], activeHost: hostB, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.summaries = [
            CascadeSummary(cascadeId: "cas-a-1", title: "Alpha", workspaceUri: "file:///Users/dev/alpha", status: .done, stepCount: 2, originInstanceUuid: "host-a-uuid", originHostName: "Host-Alpha"),
            CascadeSummary(cascadeId: "cas-b-1", title: "Beta", workspaceUri: "file:///Users/dev/beta", status: .done, stepCount: 2, originInstanceUuid: "host-b-uuid", originHostName: "Host-Beta"),
        ]
        let cooldownDate = Date()
        store.preloadAttemptedAtByCascadeId["cas-a-1"] = cooldownDate
        store.preloadAttemptedAtByCascadeId["cas-b-1"] = cooldownDate

        store.invalidatePreloadCooldowns(forHostKeys: ["host:host-b-uuid"])

        XCTAssertNotNil(store.preloadAttemptedAtByCascadeId["cas-a-1"], "Host A cooldown must survive Host B refresh")
        XCTAssertNil(store.preloadAttemptedAtByCascadeId["cas-b-1"], "Refreshed Host B cooldown should clear")
    }

    func testSwitchToRelayInstancePropagatesKmpFailureAndAvoidsDuplicateCalls() async {
        let hostA = RemoteHostInstance(
            instanceId: "host-a-uuid",
            hostname: "Host-Alpha",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-a-uuid")!,
            isOnline: true
        )
        let engine = MockFailingKmpEngine()
        let store = AntigravitySessionStore(hosts: [hostA], activeHost: hostA, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = AntigravityRPCClient(host: hostA, csrfToken: "test")
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-a-uuid", name: "Host-Alpha", version: "2.40.0", status: .connected),
            RelayInstanceInfo(uuid: "host-b-uuid", name: "Host-Beta", version: "2.40.0", status: .connected),
        ]

        // 1. When KMP fails to bind relay target, switchToRelayInstance MUST return false (no silent try? swallow)
        engine.shouldThrowOnSwitch = true
        let failed = await store.switchToRelayInstance(
            RelayInstanceInfo(uuid: "host-b-uuid", name: "Host-Beta", version: "2.40.0", status: .connected)
        )
        XCTAssertFalse(failed, "KMP binding failure must propagate as false to Pairing caller")
        XCTAssertEqual(engine.switchCalls, ["host-b-uuid"], "Must call kmpEngine.switchToRelayInstance exactly ONCE, not twice")

        // 2. When KMP succeeds, switchToRelayInstance calls KMP once and returns true after verification
        engine.switchCalls.removeAll()
        engine.shouldThrowOnSwitch = false
        let succeeded = await store.switchToRelayInstance(
            RelayInstanceInfo(uuid: "host-b-uuid", name: "Host-Beta", version: "2.40.0", status: .connected)
        )
        XCTAssertTrue(succeeded)
        XCTAssertEqual(engine.switchCalls, ["host-b-uuid"])
        XCTAssertEqual(engine.refreshCalls.last?.skipRelayList, true, "Known online target must skip redundant ListInstances")
    }

    func testKmpConnectionSnapshotNotDroppedDuringHostSwitchAndOfflineTargetBlocked() {
        let hostB = RemoteHostInstance(
            instanceId: "host-b-uuid",
            hostname: "Host-Beta",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-b-uuid")!,
            isOnline: false
        )
        let store = AntigravitySessionStore(hosts: [hostB], activeHost: hostB, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isSwitchingHost = true
        store.selectedHostScope = .localHost(id: "host-b-uuid", name: "Host-Beta")

        // Offline Host B must be blocked from mutating actions
        XCTAssertFalse(store.canMutateTargetHost(targetInstanceUuid: "host-b-uuid"))

        // Snapshot emitted while isSwitchingHost == true must NOT be silently dropped
        let snap = KmpConnectionStateSnapshot(
            hasPairedBackend: true,
            isConnected: true,
            isCloudOnline: true,
            isConnecting: false,
            requiresCloudSignIn: false,
            statusText: "Connected · Host-Beta",
            errorText: nil,
            activeHostInstanceId: "host-b-uuid",
            activeHostName: "Host-Beta",
            activeHostIsOnline: true,
            isCloudRelay: true,
            availableRelayInstances: [
                RelayInstanceInfo(uuid: "host-b-uuid", name: "Host-Beta", version: "2.40.0", status: .connected),
            ],
            connectGeneration: 2
        )
        store.applyKmpConnectionStateSnapshot(snap)
        XCTAssertTrue(store.activeHost.isOnline, "KMP connection snapshot must not be dropped during switching")
        XCTAssertTrue(store.canMutateTargetHost(targetInstanceUuid: "host-b-uuid"))
    }

    func testBeforeVsAfterSwiftMenuSwitchBenchmark() async throws {
        let hostA = RemoteHostInstance(
            instanceId: "host-a-uuid",
            hostname: "Host-Alpha",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-a-uuid")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "host-b-uuid",
            hostname: "Host-Beta",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-b-uuid")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(hosts: [hostA, hostB], activeHost: hostA, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = AntigravityRPCClient(host: hostA, csrfToken: "test")
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-a-uuid", name: "Host-Alpha", version: "2.40.0", status: .connected),
            RelayInstanceInfo(uuid: "host-b-uuid", name: "Host-Beta", version: "2.40.0", status: .connected),
        ]
        store.selectedHostScope = .localHost(id: "host-a-uuid", name: "Host-Alpha")
        store.summaries = [
            CascadeSummary(cascadeId: "cas-a", title: "Alpha Cached", workspaceUri: "file:///Users/dev/alpha", status: .done, stepCount: 4, originInstanceUuid: "host-a-uuid", originHostName: "Host-Alpha"),
            CascadeSummary(cascadeId: "cas-b", title: "Beta Cached", workspaceUri: "file:///Users/dev/beta", status: .done, stepCount: 3, originInstanceUuid: "host-b-uuid", originHostName: "Host-Beta"),
        ]
        store.hostRefreshExecutorOverrideForTesting = { scope in
            // Simulates 300ms summary return (decoupled from local switch interactivity)
            try await Task.sleep(nanoseconds: 120_000_000)
            let id = (scope == .localHost(id: "host-a-uuid", name: "Host-Alpha")) ? "host-a-uuid" : "host-b-uuid"
            let name = (id == "host-a-uuid") ? "Host-Alpha" : "Host-Beta"
            return ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [
                    CascadeSummary(cascadeId: "cas-\(id)-fresh", title: "\(name) Fresh", workspaceUri: "file:///Users/dev/\(id)", status: .done, stepCount: 5, originInstanceUuid: id, originHostName: name),
                ],
                cloudProjects: [],
                relayInstances: [],
                refreshedLocalHostUuids: [id],
                refreshedLocalHostNames: [name],
                refreshedCloud: false,
                targetReachable: true,
                latencyMs: 120
            )
        }

        let scopeA = AgentsHostFilterScope.localHost(id: "host-a-uuid", name: "Host-Alpha")
        let scopeB = AgentsHostFilterScope.localHost(id: "host-b-uuid", name: "Host-Beta")
        let targets = [scopeB, scopeA, scopeB, scopeA, scopeB, scopeA]
        for target in targets {
            store.scheduleHostScopeSwitchFromMenu(target, entryPoint: .homeMenu)
            for _ in 0..<40 {
                if let rec = store.deviceSwitchTelemetry.latestRecord(),
                   rec.toTargetHash == DeviceSwitchTelemetryRecorder.anonymizeScopeTarget(target),
                   rec.latestReadyMs != nil {
                    break
                }
                try await Task.sleep(nanoseconds: 15_000_000)
            }
        }

        let report = store.deviceSwitchTelemetry.buildReport()
        print(
            "[BENCH_IOS] samples=\(report.sampleCount) " +
            "selP50=\(report.selectionVisible.p50Ms ?? -1)ms selP95=\(report.selectionVisible.p95Ms ?? -1)ms selWorst=\(report.selectionVisible.worstMs ?? -1)ms " +
            "firstContentP50=\(report.firstContent.p50Ms ?? -1)ms firstContentP95=\(report.firstContent.p95Ms ?? -1)ms firstContentWorst=\(report.firstContent.worstMs ?? -1)ms " +
            "interactiveP50=\(report.interactiveReady.p50Ms ?? -1)ms interactiveP95=\(report.interactiveReady.p95Ms ?? -1)ms interactiveWorst=\(report.interactiveReady.worstMs ?? -1)ms " +
            "remoteP50=\(report.remoteReady.p50Ms ?? -1)ms remoteP95=\(report.remoteReady.p95Ms ?? -1)ms " +
            "latestP50=\(report.latestReady.p50Ms ?? -1)ms latestP95=\(report.latestReady.p95Ms ?? -1)ms latestWorst=\(report.latestReady.worstMs ?? -1)ms " +
            "staleDrops=\(report.totalStaleDrops) wrongTargetBlocked=\(report.totalWrongTargetBlocked)"
        )
        XCTAssertEqual(report.sampleCount, 6)
        XCTAssertLessThanOrEqual(report.firstContent.p95Ms ?? 999, 200)
        XCTAssertLessThanOrEqual(report.interactiveReady.p95Ms ?? 999, 300)
        XCTAssertEqual(report.totalWrongTargetBlocked, 0)
    }
}
