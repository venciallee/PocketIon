import XCTest
@testable import AntigravityData

final class SmartHeartbeatParityTests: XCTestCase {

    func testRelayTopologyIntervalPickerOpenVsClosedAndRollbackFlag() {
        // Picker open preserves baseline 15s / 25s (and 2x in Low Power Mode).
        XCTAssertEqual(
            ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                isLowPowerMode: false,
                isExpensiveNetwork: false,
                isHostPickerOpen: true
            ),
            15.0
        )
        XCTAssertEqual(
            ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                isLowPowerMode: false,
                isExpensiveNetwork: true,
                isHostPickerOpen: true
            ),
            25.0
        )
        // Picker closed relaxes foreground Relay list polling while staying <= 60s.
        XCTAssertEqual(
            ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                isLowPowerMode: false,
                isExpensiveNetwork: false,
                isHostPickerOpen: false
            ),
            30.0
        )
        XCTAssertEqual(
            ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                isLowPowerMode: true,
                isExpensiveNetwork: true,
                isHostPickerOpen: false
            ),
            60.0
        )

        // Internal rollback flag defaults to true and can be flipped without UI/remote config.
        let original = ConnectionPowerPolicy.enableAdaptiveHeartbeat
        defer { ConnectionPowerPolicy.enableAdaptiveHeartbeat = original }
        XCTAssertTrue(original)
        ConnectionPowerPolicy.enableAdaptiveHeartbeat = false
        XCTAssertFalse(ConnectionPowerPolicy.enableAdaptiveHeartbeat)
    }

    func testSmartHeartbeatDecisionSnapshotConvenienceFlags() {
        let skip = SmartHeartbeatDecisionSnapshot(
            kindLabel: "skip-passive-fresh",
            nextDelayMs: 25_000,
            learnedIntervalSec: 45,
            effectiveIntervalSec: 45,
            triggerReason: "passive-fresh",
            probeSourceLabel: "skipped",
            generation: 2
        )
        XCTAssertTrue(skip.isSkipPassiveFresh)
        XCTAssertFalse(skip.isProbeTargetE2e)

        let targetProbe = SmartHeartbeatDecisionSnapshot(
            kindLabel: "probe-target-e2e",
            nextDelayMs: 0,
            learnedIntervalSec: 45,
            effectiveIntervalSec: 45,
            triggerReason: "target-idle-due",
            probeSourceLabel: "active",
            generation: 2,
            shouldRefreshRelayList: false,
            shouldProbeTargetLiveness: true,
            shouldVerifySessionSync: false,
            requiredIdleWindowMs: 45_000,
            elapsedSinceLastRealEvidenceMs: 46_000
        )
        XCTAssertTrue(targetProbe.isProbeTargetE2e)
        XCTAssertFalse(targetProbe.isSkipPassiveFresh)

        let relayOnly = SmartHeartbeatDecisionSnapshot(
            kindLabel: "probe-relay-list",
            nextDelayMs: 0,
            learnedIntervalSec: 45,
            effectiveIntervalSec: 45,
            triggerReason: "relay-list-clock",
            probeSourceLabel: "passive",
            generation: 2,
            shouldRefreshRelayList: true,
            shouldProbeTargetLiveness: false
        )
        XCTAssertTrue(relayOnly.isProbeRelayListOnly)

        let stall = SmartHeartbeatDecisionSnapshot(
            kindLabel: "verify-session-stall",
            nextDelayMs: 0,
            learnedIntervalSec: 45,
            effectiveIntervalSec: 30,
            triggerReason: "session-sync-stall",
            probeSourceLabel: "active",
            generation: 2,
            shouldVerifySessionSync: true
        )
        XCTAssertTrue(stall.isVerifySessionStall)
    }

    @MainActor
    func testSessionStoreHeartbeatTickUsesSharedKmpDecisionAndReportsIdleLearning() async {
        final class StubSmartHeartbeatKmpPort: AntigravityKmpEnginePort, @unchecked Sendable {
            var engineName: String { "StubKmp" }
            var lastHandshakeDiagnostic: String { "" }
            var isSummaryStreamHealthy: Bool { true }
            var isUsingShortPollingFallback: Bool { false }
            var hasActiveBackendClient: Bool { true }
            var connectionDiagnosticsReport: String {
                "SmartHeartbeat: adaptive=on gen=1 host=h#deadbeef state=online"
            }

            var recordedVerifyEndToEndFlags: [Bool] = []
            var recordedLearningOutcomes: [(Bool, Int64, Int64)] = []

            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                try await probeHostReachability(
                    allowCrossHostFallback: allowCrossHostFallback,
                    verifyEndToEnd: false,
                    deferOfflineTransition: false
                )
            }

            func probeHostReachability(
                allowCrossHostFallback: Bool,
                verifyEndToEnd: Bool
            ) async throws -> HostReachabilityProbeResult {
                try await probeHostReachability(
                    allowCrossHostFallback: allowCrossHostFallback,
                    verifyEndToEnd: verifyEndToEnd,
                    deferOfflineTransition: false
                )
            }

            func probeHostReachability(
                allowCrossHostFallback: Bool,
                verifyEndToEnd: Bool,
                deferOfflineTransition: Bool
            ) async throws -> HostReachabilityProbeResult {
                recordedVerifyEndToEndFlags.append(verifyEndToEnd)
                let inst = RelayInstanceInfo(
                    uuid: "demo-host-1",
                    name: "demo-mac",
                    version: "1.0.0",
                    supportsChunking: true,
                    status: .connected
                )
                return HostReachabilityProbeResult(
                    latencyMs: 120,
                    availableRelayInstances: [inst],
                    activeRelayInstance: inst,
                    relayTopologyChanged: false,
                    relayMetadataChanged: false,
                    isSelectedHostOnline: true,
                    isCloudReachable: true
                )
            }

            func recordSmartHeartbeatIdleProbeOutcome(
                isSuccess: Bool,
                elapsedSinceLastRealEvidenceMs: Int64,
                requiredIdleWindowMs: Int64,
                isExcludedSample: Bool
            ) {
                recordedLearningOutcomes.append((isSuccess, elapsedSinceLastRealEvidenceMs, requiredIdleWindowMs))
            }

            func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { true }
            func stopSummaryStream() {}
            func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
                KmpFederatedSyncResult(workspaces: [], summaries: [])
            }
            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
            func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cid" }
            func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
                KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
            }
            func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
            func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
            func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
            func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
            func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
            func onBackground() {}
            func onForeground() async {}
            func disconnectAndClearCredentials() async {}
        }

        let stub = StubSmartHeartbeatKmpPort()
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = stub
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.activeHost = RemoteHostInstance(
            instanceId: "demo-host-1",
            hostname: "demo-mac",
            version: "1.0.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-host-1")!,
            isOnline: true,
            latencyMs: 30
        )

        let e2eDecision = SmartHeartbeatDecisionSnapshot(
            kindLabel: "probe-target-e2e",
            nextDelayMs: 0,
            learnedIntervalSec: 30,
            effectiveIntervalSec: 30,
            triggerReason: "target-idle-due",
            probeSourceLabel: "active",
            generation: 1,
            shouldRefreshRelayList: false,
            shouldProbeTargetLiveness: true,
            shouldVerifySessionSync: false,
            requiredIdleWindowMs: 30_000,
            elapsedSinceLastRealEvidenceMs: 31_000
        )

        await store.performLightweightHeartbeatTick(
            allowFullReconciliation: false,
            cloudOnlyReconciliation: false,
            smartDecision: e2eDecision
        )

        XCTAssertEqual(stub.recordedVerifyEndToEndFlags, [true])
        XCTAssertEqual(stub.recordedLearningOutcomes.count, 1)
        XCTAssertEqual(stub.recordedLearningOutcomes[0].0, true)
        XCTAssertEqual(stub.recordedLearningOutcomes[0].1, 31_000)
        XCTAssertEqual(stub.recordedLearningOutcomes[0].2, 30_000)
        XCTAssertTrue(store.connectionDiagnosticsReport().contains("SmartHeartbeat: adaptive=on"))
    }
}
