import XCTest
@testable import AntigravityData

final class AdaptiveThroughputAndInteractivePriorityTests: XCTestCase {

    func testBulkTransferSampleUpdatesThroughputWithoutPollutingControlEwmaRtt() {
        let tracker = AdaptiveNetworkQualityTracker()
        tracker.recordControlRttSample(rttMs: 180)
        tracker.recordControlRttSample(rttMs: 220)
        let rttBefore = tracker.currentControlEwmaRttMs()
        XCTAssertTrue(rttBefore >= 150 && rttBefore <= 250)

        tracker.recordBulkTransferSample(bytes: 16 * 1024 * 1024, elapsedMs: 12_000)

        XCTAssertEqual(tracker.currentControlEwmaRttMs(), rttBefore)
        XCTAssertGreaterThan(tracker.currentThroughputBytesPerSec(), 1_000_000)
        let budget = tracker.classify(
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false
        )
        XCTAssertEqual(budget.tier, .excellentWiFi)
    }

    @MainActor
    func testInteractivePriorityAndRecoveryQuietWindowGateBackgroundPreload() {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("interactive-priority-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.coldStartSettlingUntil = .distantPast
        XCTAssertTrue(store.isDeviceResourceIdleForPreload())

        store.beginInteractivePriorityRequest()
        XCTAssertFalse(store.isDeviceResourceIdleForPreload(), "P0 interactive action must immediately suspend background preload")
        store.endInteractivePriorityRequest()
        XCTAssertTrue(store.isDeviceResourceIdleForPreload())

        store.markRecoveryPreloadQuietWindow(minSeconds: 10.0, maxSeconds: 12.0)
        XCTAssertFalse(store.isDeviceResourceIdleForPreload(), "Staged recovery quiet window must defer background preload")
    }

    @MainActor
    func testRecoveryQuietWindowDefersAndAutoReschedulesUnreadPreload() async {
        let engine = PreloadClosureMockKmpEngine()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("quiet-window-reschedule-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.coldStartSettlingUntil = .distantPast
        store.activeHost = RemoteHostInstance(
            instanceId: "host-demo-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.invalid")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-demo-1", name: "Demo Mac", status: .connected)
        ]

        let unreadId = "srv-unread-quiet-1"
        store.summaries = [
            CascadeSummary(
                cascadeId: unreadId,
                title: "Completed unread task",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 24,
                updatedAt: Date(),
                isUnread: true,
                originInstanceUuid: "host-demo-1",
                originHostName: "Demo Mac"
            )
        ]

        store.markRecoveryPreloadQuietWindow(minSeconds: 0.12, maxSeconds: 0.12)
        store.scheduleConversationPreload()

        // Must NOT fire during the quiet window.
        try? await Task.sleep(nanoseconds: 50_000_000)
        let duringQuiet = await engine.recordedPreloadIds()
        XCTAssertTrue(duringQuiet.isEmpty, "Preload must wait until the recovery quiet window expires")

        // Must automatically reschedule and fetch once the quiet window ends, without another caller.
        let hitAfterQuiet = await engine.waitForPreload(cascadeId: unreadId, timeoutMs: 2_000)
        XCTAssertTrue(hitAfterQuiet, "Deferred preload timer must automatically preload P1 unread session after quiet window")
        store.cancelConversationPreload()
    }

    @MainActor
    func testLiveKmpSummaryPushBecomingUnreadTriggersPriorityPreload() async {
        let engine = PreloadClosureMockKmpEngine()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("live-unread-preload-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.coldStartSettlingUntil = .distantPast
        store.recoveryPreloadQuietUntil = .distantPast
        store.activeHost = RemoteHostInstance(
            instanceId: "host-demo-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.invalid")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-demo-1", name: "Demo Mac", status: .connected)
        ]
        store.activeCascadeId = ""

        let targetId = "srv-live-unread-1"
        let earlier = Date(timeIntervalSince1970: 1_700_000_100)
        store.summaries = [
            CascadeSummary(
                cascadeId: targetId,
                title: "Background run",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .inProgress,
                stepCount: 10,
                updatedAt: earlier,
                isUnread: false,
                originInstanceUuid: "host-demo-1",
                originHostName: "Demo Mac"
            )
        ]
        // Seed stale earlier steps from before the latest turn completed.
        store.stepsByCascadeId[targetId] = [
            CascadeStep(cascadeId: targetId, stepIndex: 0, type: .userInput, status: .done, userInput: "Old prompt")
        ]

        let completedUpdate = CascadeSummary(
            cascadeId: targetId,
            title: "Background run",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 42,
            updatedAt: earlier.addingTimeInterval(60),
            isUnread: true,
            originInstanceUuid: "host-demo-1",
            originHostName: "Demo Mac"
        )
        await store.applyKmpSummaryUpdatesBatch([completedUpdate], generation: store.summaryStreamGeneration)

        let preloaded = await engine.waitForPreload(cascadeId: targetId, timeoutMs: 2_000)
        XCTAssertTrue(preloaded, "Live summary push transitioning a non-active chat to unread must trigger P1 preload")
        store.cancelConversationPreload()
    }

    @MainActor
    func testRequestPreloadForVisibleConversationsIncludesLargeAndStaleCachedUnread() async {
        let engine = PreloadClosureMockKmpEngine()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("visible-unread-large-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.coldStartSettlingUntil = .distantPast
        store.recoveryPreloadQuietUntil = .distantPast
        store.activeHost = RemoteHostInstance(
            instanceId: "host-demo-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.invalid")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "host-demo-1", name: "Demo Mac", status: .connected)
        ]

        let largeUnreadId = "srv-large-unread-relay"
        store.summaries = [
            CascadeSummary(
                cascadeId: largeUnreadId,
                title: "Long completed unread chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 280,
                updatedAt: Date(),
                isUnread: true,
                originInstanceUuid: "host-demo-1",
                originHostName: "Demo Mac"
            )
        ]
        // Stale cached slice from an earlier turn (covered extent 20 < summary stepCount 280).
        store.stepsByCascadeId[largeUnreadId] = [
            CascadeStep(cascadeId: largeUnreadId, stepIndex: 19, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Earlier reply"))
        ]

        store.requestPreloadForVisibleConversations([largeUnreadId])

        let preloaded = await engine.waitForPreload(cascadeId: largeUnreadId, timeoutMs: 2_000)
        XCTAssertTrue(preloaded, "Visible large/stale-cached unread conversation must not be skipped on Cloud Relay")
        store.cancelConversationPreload()
    }
}

private actor PreloadClosureMockKmpEngine: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "PreloadClosureMock" }
    nonisolated var hasActiveBackendClient: Bool { true }
    nonisolated var isSummaryStreamHealthy: Bool { true }
    private var preloadedIds: [String] = []

    func recordedPreloadIds() -> [String] {
        preloadedIds
    }

    func waitForPreload(cascadeId: String, timeoutMs: Int) async -> Bool {
        let deadline = Date().addingTimeInterval(Double(timeoutMs) / 1_000.0)
        while Date() < deadline {
            if preloadedIds.contains(cascadeId) {
                return true
            }
            try? await Task.sleep(nanoseconds: 15_000_000)
        }
        return preloadedIds.contains(cascadeId)
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 5, workspaces: [], summaries: [])
    }

    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 5, workspaces: [], summaries: [])
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 5, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }

    func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [CascadeStep] {
        preloadedIds.append(cascadeId)
        let tailIdx = max(0, knownStepCount - 1)
        return [
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: tailIdx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Preloaded tail response")
            )
        ]
    }

    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "srv-1" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
