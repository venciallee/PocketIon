import Foundation
import Testing
@testable import AntigravityData

private actor PagedHistoryMockEngineRecorder {
    var loadEarlierCalls: [(cascadeId: String, beforeStepIndex: Int, pageSize: Int)] = []
    var forceSyncCalls: [String] = []
    var binaryDeltaCalls: [(cascadeId: String, startIndex: Int)] = []
    var syncStepsCalls: [String] = []

    func recordLoadEarlier(cascadeId: String, beforeStepIndex: Int, pageSize: Int) {
        loadEarlierCalls.append((cascadeId, beforeStepIndex, pageSize))
    }

    func recordForceSync(cascadeId: String) {
        forceSyncCalls.append(cascadeId)
    }

    func recordBinaryDelta(cascadeId: String, startIndex: Int) {
        binaryDeltaCalls.append((cascadeId, startIndex))
    }

    func recordSyncSteps(cascadeId: String) {
        syncStepsCalls.append(cascadeId)
    }
}

private final class PagedHistoryMockKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
    let recorder = PagedHistoryMockEngineRecorder()
    var summaryStreamProvider: (@Sendable () -> AsyncStream<[CascadeSummary]>)? = nil
    var earlierPageHandler: (@Sendable (String, Int, Int) -> [CascadeStep])? = nil
    var binaryDeltaHandler: (@Sendable (String, Int) -> [CascadeStep])? = nil

    var engineName: String { "MockPagedHistoryEngine" }
    var hasActiveBackendClient: Bool { true }
    var supportsNativeLiveChatStream: Bool { false }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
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
        throw AntigravityRPCError.invalidEndpoint
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        throw AntigravityRPCError.invalidEndpoint
    }

    func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> HostReachabilityProbeResult {
        throw AntigravityRPCError.invalidEndpoint
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> HostReachabilityProbeResult {
        throw AntigravityRPCError.invalidEndpoint
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        throw AntigravityRPCError.invalidEndpoint
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        await recorder.recordSyncSteps(cascadeId: cascadeId)
        return []
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        await recorder.recordForceSync(cascadeId: cascadeId)
        return []
    }

    func loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        await recorder.recordLoadEarlier(cascadeId: cascadeId, beforeStepIndex: beforeStepIndex, pageSize: pageSize)
        return earlierPageHandler?(cascadeId, beforeStepIndex, pageSize) ?? []
    }

    func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        await recorder.recordBinaryDelta(cascadeId: cascadeId, startIndex: startIndex)
        return binaryDeltaHandler?(cascadeId, startIndex) ?? []
    }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] { [] }

    func startLiveChatStream(cascadeId: String, isCloud: Bool, instanceUuidOverride: String?) {}
    func stopLiveChatStream() {}
    func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> { AsyncStream { $0.finish() } }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?, localProjectId: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func replayPendingOutboxWithMigrations(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> KmpOutboxReplayResult {
        KmpOutboxReplayResult(replayedCount: 0)
    }
    func replayPendingOutboxNow(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> KmpOutboxReplayResult {
        KmpOutboxReplayResult(replayedCount: 0)
    }
    func dismissFailedSend(cascadeId: String) async -> Bool { false }
    func hydratePersistedDeliveryState() async -> Bool { false }
    func chatDeliveryStateUpdatesStream() -> AsyncStream<KmpChatDeliveryStateSnapshot> { AsyncStream { $0.finish() } }
    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]? { nil }
    func listCloudTriggerOptions() async throws -> CloudTriggerAuthState? { nil }
    func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> CloudTriggerRenewCredentialsResult? { nil }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
        summaryStreamProvider?() ?? AsyncStream { $0.finish() }
    }
    func onBackground() {}
    func onForeground() async {}
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    func disconnectAndClearCredentials() async {}
}

@Suite("Chat Scroll & Paged History Performance")
struct ChatScrollAndPagedHistoryTests {

    @Test
    @MainActor
    func loadFullHistoryForCascadeUsesPagedEarlierHistoryOnHydratedTail() async {
        let host = RemoteHostInstance(
            instanceId: "host-paged-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-paged-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-tail-paged-1"
        let tailSteps = (252..<300).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                plannerResponse: PlannerResponsePayload(response: "Tail #\(idx)")
            )
        }
        engine.earlierPageHandler = { cascadeId, beforeIdx, pageSize in
            let start = max(0, beforeIdx - pageSize)
            return (start..<300).map { idx in
                CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                    plannerResponse: PlannerResponsePayload(response: "Step #\(idx)")
                )
            }
        }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Long Demo Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 300,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps

        store.loadFullHistoryForCascade(cid)
        await store.stepPollingTask?.value

        let earlierCalls = await engine.recorder.loadEarlierCalls
        let forceCalls = await engine.recorder.forceSyncCalls
        #expect(earlierCalls.count == 1)
        #expect(earlierCalls.first?.cascadeId == cid)
        #expect(earlierCalls.first?.beforeStepIndex == 252)
        #expect(earlierCalls.first?.pageSize == 80)
        #expect(forceCalls.isEmpty)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 172)
        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 299)
        #expect(!store.isLoadingSteps)
    }

    @Test
    @MainActor
    func refreshStepsForCascadeUsesIncrementalDeltaInsteadOfForceSync() async {
        let host = RemoteHostInstance(
            instanceId: "host-refresh-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-refresh-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-tail-refresh-1"
        let tailSteps = (252..<300).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                plannerResponse: PlannerResponsePayload(response: "Tail #\(idx)")
            )
        }
        engine.binaryDeltaHandler = { cascadeId, startIdx in
            (startIdx..<301).map { idx in
                CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                    plannerResponse: PlannerResponsePayload(response: "Tail #\(idx)")
                )
            }
        }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Refresh Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 300,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps

        await store.refreshStepsForCascade(cid)

        let deltaCalls = await engine.recorder.binaryDeltaCalls
        let forceCalls = await engine.recorder.forceSyncCalls
        #expect(deltaCalls.count == 1)
        #expect(deltaCalls.first?.startIndex == 299)
        #expect(forceCalls.isEmpty)
        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 300)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 252)
    }

    @Test
    @MainActor
    func kmpSummaryStreamSkipsRedundantStepSyncForHydratedTailAndSkipsUnchangedWrites() async {
        let host = RemoteHostInstance(
            instanceId: "host-stream-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-stream-1")!,
            isOnline: true
        )
        let cid = "cascade-tail-stream-1"
        let fixedDate = Date(timeIntervalSince1970: 1_750_000_500)
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Hydrated Tail Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 300,
            currentStepIndex: 300,
            totalSteps: 300,
            updatedAt: fixedDate,
            statusSubtitle: "Done · 300 steps",
            isUnread: false,
            originInstanceUuid: host.instanceId,
            originHostName: host.hostname,
            hasResolvedTitle: true
        )

        let engine = PagedHistoryMockKmpEngine()
        var streamContinuation: AsyncStream<[CascadeSummary]>.Continuation?
        let stream = AsyncStream<[CascadeSummary]> { cont in
            streamContinuation = cont
        }
        engine.summaryStreamProvider = { stream }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [summary]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        let tailSteps = (252..<300).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                createdAt: fixedDate,
                plannerResponse: PlannerResponsePayload(response: "Tail #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps

        store.startKmpSummarySubscriptionIfNeeded()
        // Prime initial reconciled state once, then verify a second identical emission triggers 0 sidebar writes and 0 step syncs.
        streamContinuation?.yield([summary])
        try? await Task.sleep(for: .milliseconds(80))
        let revisionAfterPrime = store.sidebarSnapshotRevision

        streamContinuation?.yield([summary])
        streamContinuation?.finish()
        await store.kmpSummaryStreamTask?.value

        #expect(store.sidebarSnapshotRevision == revisionAfterPrime)
        let deltaCalls = await engine.recorder.binaryDeltaCalls
        let syncCalls = await engine.recorder.syncStepsCalls
        let forceCalls = await engine.recorder.forceSyncCalls
        #expect(deltaCalls.isEmpty)
        #expect(syncCalls.isEmpty)
        #expect(forceCalls.isEmpty)
    }

    @Test
    func markdownParserHandlesNativeLFAndCRLFForeignStringsIdentically() {
        let lfInput = "# Heading\n\nParagraph with `inlineCode` and **bold**.\n\n- Item 1\n- Item 2"
        let crlfNSString = NSString(string: lfInput.replacingOccurrences(of: "\n", with: "\r\n")) as String

        let lfBlocks = AntigravityMarkdownParser.parse(lfInput)
        let crlfBlocks = AntigravityMarkdownParser.parse(crlfNSString)

        #expect(!lfBlocks.isEmpty)
        #expect(lfBlocks.count == crlfBlocks.count)
    }
}
