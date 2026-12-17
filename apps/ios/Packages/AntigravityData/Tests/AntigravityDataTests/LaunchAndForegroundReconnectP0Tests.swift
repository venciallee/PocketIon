import Foundation
import Testing
@testable import AntigravityData

@Suite("Launch & Foreground Reconnect P0 Optimization")
struct LaunchAndForegroundReconnectP0Tests {

    @Test("P0-0: LaunchResumeTimeline tracks monotonic milestones, renders unknown defaults, and redacts secrets")
    @MainActor
    func launchResumeTimelineMonotonicAndPrivacySafe() {
        var nowMs: Int64 = 10_000
        let timeline = LaunchResumeTimeline(nowMonotonicMs: { nowMs })

        let launchId = timeline.beginSession(
            trigger: .coldLaunch,
            connectGeneration: 2,
            targetHostId: "secret-macbook-host-99",
            cacheState: "hit"
        )
        #expect(launchId == "launch-1")

        nowMs += 30
        _ = timeline.markMilestone(LaunchResumeTimeline.stageFirstFrame)
        nowMs += 20
        _ = timeline.markMilestone(LaunchResumeTimeline.stageFirstContent)
        timeline.recordClientReady(origin: "created", connectGeneration: 2)
        nowMs += 110
        timeline.recordRelayListed(
            source: "wire",
            registrationStatus: "connected",
            controlRttMs: 110,
            targetHostId: "secret-macbook-host-99",
            connectGeneration: 2
        )
        nowMs += 170
        timeline.recordTargetVerified(
            source: "target_rpc:GetWorkspaceInfos",
            targetHostId: "secret-macbook-host-99",
            targetRpcLatencyMs: 170,
            evidenceAgeMs: 0,
            connectedLatencySource: "target_rpc_rtt",
            connectGeneration: 2
        )
        nowMs += 5
        timeline.recordOnlinePublished(
            connectedLatencySource: "target_rpc_rtt",
            handshakeTrace: "verify:start->SAPISID=supersecretcookie123 AIzaSySUPERSECRETAPIKEY00000000000000",
            targetHostId: "secret-macbook-host-99",
            connectGeneration: 2
        )
        nowMs += 10
        _ = timeline.markMilestone(LaunchResumeTimeline.stageOnlineVisible)
        timeline.recordHydrationDone(domain: "workspaces", succeeded: true)
        timeline.recordHydrationDone(domain: "automations", succeeded: false, errorTag: "client-timeout")

        let report = timeline.formatReportLines().joined(separator: "\n")
        #expect(report.contains("launch-1 [cold_launch]"))
        #expect(report.contains("ctrlRtt=110ms targetRtt=170ms"))
        #expect(report.contains("connectedSrc=target_rpc_rtt"))
        #expect(report.contains("latestReady=unknown"))
        #expect(report.contains("workspaces@345ms:ok"))
        #expect(report.contains("automations@345ms:client-timeout"))
        #expect(!report.contains("secret-macbook-host-99"))
        #expect(!report.contains("supersecretcookie123"))
        #expect(!report.contains("AIzaSySUPERSECRETAPIKEY"))
    }

    @Test("P0-1 & P0-4: applyVerifiedLiveConnection separates control RTT, omits fake 1ms, and preserves active chat draft/attachments")
    @MainActor
    func applyVerifiedLiveConnectionSeparatesRttAndPreservesActiveComposer() {
        let store = AntigravitySessionStore.makeLiveStore()
        let hostUuid = "11111111-1111-4111-8111-111111111111"
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "sample-dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host)

        // Pre-populate paired session + active chat with draft & attachment
        store.hasPairedBackend = true
        store.activeHost = host
        store.activeCascadeId = "cas-active-1"
        store.activeRoute = .cascadeChat("cas-active-1")
        store.composerDraftText = "Keep my draft on reconnect"
        store.composerAttachments = [
            ComposerAttachmentChip(
                id: "att-1",
                kind: .genericFile,
                label: "notes.txt",
                targetUri: "file:///Users/dev/notes.txt",
                mimeType: "text/plain",
                byteSize: 12
            )
        ]

        // Handshake took 7115ms total, but control plane RTT was 240ms and target RPC RTT was 310ms
        let handshake = BackendHandshakeResult(
            latencyMs: 310,
            workspaces: [],
            summaries: [
                CascadeSummary(
                    cascadeId: "cas-active-1",
                    title: "Active chat",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    status: .done,
                    stepCount: 5,
                    updatedAt: Date(),
                    originInstanceUuid: hostUuid,
                    originHostName: "sample-dev-mac"
                )
            ],
            resolvedHostname: "sample-dev-mac",
            resolvedInstanceUuid: hostUuid,
            isSelectedHostOnline: true,
            isCloudReachable: true,
            succeededInstanceUuids: [hostUuid],
            initialSyncCompleted: true,
            controlPlaneRttMs: 240,
            targetLatencyMs: 310,
            handshakeTotalMs: 7115,
            targetVerified: true,
            targetVerificationSource: "target_rpc:GetWorkspaceInfos",
            targetEvidenceAgeMs: 0,
            handshakeTraceSummary: "verify:start@0ms->target:ok@310ms"
        )

        store.applyVerifiedLiveConnection(host: host, client: client, handshake: handshake)

        // Status text must reflect real target RTT (310ms), NOT 7115ms!
        #expect(store.connectionStatusText == "Connected · sample-dev-mac · 310ms")
        #expect(store.lastPingLatencyMs == 310)
        // Control EWMA RTT must record controlPlaneRttMs (240ms), NEVER 7115ms!
        #expect(store.adaptiveNetworkTracker.currentControlEwmaRttMs(targetId: hostUuid) == 240)
        // Active chat draft & attachments MUST survive reconnect!
        #expect(store.composerDraftText == "Keep my draft on reconnect")
        #expect(store.composerAttachments.count == 1)
        #expect(store.composerAttachments.first?.id == "att-1")

        // Diagnostics report must include the iOS Launch/Resume timeline
        let report = store.connectionDiagnosticsReport()
        #expect(report.contains("target_rpc_rtt"))

        // Reused fresh evidence without wire RTT must omit bogus "1ms"
        let reusedHandshake = BackendHandshakeResult(
            latencyMs: 0,
            workspaces: [],
            summaries: [],
            resolvedHostname: "sample-dev-mac",
            resolvedInstanceUuid: hostUuid,
            isSelectedHostOnline: true,
            isCloudReachable: true,
            succeededInstanceUuids: [hostUuid],
            initialSyncCompleted: true,
            controlPlaneRttMs: nil,
            targetLatencyMs: nil,
            handshakeTotalMs: 2,
            targetVerified: true,
            targetVerificationSource: "fresh_evidence",
            targetEvidenceAgeMs: 850
        )
        store.applyVerifiedLiveConnection(host: host, client: client, handshake: reusedHandshake)
        #expect(store.connectionStatusText == "Connected · sample-dev-mac")
        #expect(store.lastPingLatencyMs == nil)
    }

    @Test("P0-1: Unverified target (Relay CONNECTED, Desktop silent) never displays Connected")
    @MainActor
    func unverifiedTargetNeverDisplaysConnected() {
        let store = AntigravitySessionStore.makeLiveStore()
        let hostUuid = "22222222-2222-4222-8222-222222222222"
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "sample-silent-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: false
        )
        let client = AntigravityRPCClient(host: host)

        let unverifiedHandshake = BackendHandshakeResult(
            latencyMs: 210,
            workspaces: [],
            summaries: [],
            resolvedHostname: "sample-silent-mac",
            resolvedInstanceUuid: hostUuid,
            isSelectedHostOnline: false,
            isCloudReachable: true,
            succeededInstanceUuids: [],
            initialSyncCompleted: false,
            controlPlaneRttMs: 210,
            targetLatencyMs: nil,
            handshakeTotalMs: 4120,
            targetVerified: false,
            targetVerificationSource: "unverified"
        )

        store.applyVerifiedLiveConnection(host: host, client: client, handshake: unverifiedHandshake)
        #expect(!store.isLiveBackendConnected)
        #expect(!store.connectionStatusText.hasPrefix("Connected"))
        #expect(store.connectionStatusText.contains("not responding"))
        #expect(store.lastPingLatencyMs == nil)
    }

    @Test("P0-2: Background grace generation blocks stale suspension callbacks and foreground resume avoids unconditional pool reset")
    @MainActor
    func backgroundGraceGenerationGuardAndNoUnconditionalPoolReset() async {
        final class CountingKmpPort: AntigravityKmpEnginePort, @unchecked Sendable {
            let engineName: String = "CountingKmpPort"
            var poolResetCalls = 0
            var onForegroundCalls = 0
            var hasActiveBackendClient: Bool { true }
            func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
                throw AntigravityRPCError.invalidEndpoint
            }
            func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
                try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback, verifyEndToEnd: false, deferOfflineTransition: false)
            }
            func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
            func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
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
            func disconnectAndClearCredentials() async {}
            func resetTransportConnectionPool(reason: String, force: Bool) async {
                poolResetCalls += 1
            }
            func onForeground() async {
                onForegroundCalls += 1
            }
            func probeHostReachability(
                allowCrossHostFallback: Bool,
                verifyEndToEnd: Bool,
                deferOfflineTransition: Bool
            ) async throws -> HostReachabilityProbeResult {
                HostReachabilityProbeResult(
                    latencyMs: 85,
                    isSelectedHostOnline: true,
                    isCloudReachable: true,
                    controlPlaneRttMs: 40,
                    targetLatencyMs: 85,
                    targetVerified: true,
                    targetVerificationSource: "target_rpc:GetWorkspaceInfos"
                )
            }
            func refreshWorkspacesAndSummaries(
                hostScope: AgentsHostFilterScope,
                skipRelayListRefresh: Bool
            ) async throws -> KmpFederatedSyncResult {
                KmpFederatedSyncResult(
                    workspaces: [],
                    summaries: [],
                    cloudProjects: [],
                    availableRelayInstances: [],
                    succeededInstanceUuids: ["33333333-3333-4333-8333-333333333333"],
                    cloudSucceeded: true,
                    latencyMs: 85
                )
            }
        }

        let store = AntigravitySessionStore.makeLiveStore()
        let hostUuid = "33333333-3333-4333-8333-333333333333"
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "sample-grace-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let mockEngine = CountingKmpPort()
        store.kmpEngine = mockEngine
        store.rpcClient = AntigravityRPCClient(host: host)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = host
        store.activeRoute = .cascadeChat("cas-viewing-1")

        // 1. Schedule short background grace, then cancel before grace expires: must stay unsuspended!
        store.isAppInForeground = false
        store.shortBackgroundGraceSeconds = 0.08
        store.scheduleBackgroundSuspensionWithGrace()
        store.isAppInForeground = true
        store.cancelPendingBackgroundSuspension()
        try? await Task.sleep(nanoseconds: 120_000_000)
        #expect(!store.isNetworkingSuspended, "Cancelled grace timer must NEVER suspend an active foreground session")

        // 2. Suspend for background, then resume directly into an active chat:
        //    Must NOT unconditionally force-reset the HTTP/2 connection pool!
        store.isAppInForeground = false
        store.suspendNetworkingForBackground()
        #expect(store.isNetworkingSuspended)

        store.isAppInForeground = true
        await store.resumeNetworkingFromForeground()

        #expect(!store.isNetworkingSuspended)
        #expect(mockEngine.poolResetCalls == 0, "Foreground resume while viewing chat must NOT unconditionally force-reset transport pool")
        #expect(mockEngine.onForegroundCalls == 1)
    }
}
