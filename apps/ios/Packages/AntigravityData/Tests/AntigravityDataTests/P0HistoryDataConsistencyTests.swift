import Foundation
import Testing
@testable import AntigravityData

private final class ReproLockedBox<Value>: @unchecked Sendable {
    private let lock = NSLock()
    private var storage: Value
    init(_ value: Value) { self.storage = value }
    func withValue<T>(_ body: (inout Value) -> T) -> T {
        lock.withLock { body(&storage) }
    }
}

private actor ReproBarrier {
    private var enteredContinuation: CheckedContinuation<Void, Never>?
    private var releaseContinuation: CheckedContinuation<Void, Never>?
    private var hasEntered = false
    private var isReleased = false

    func arriveAndWait() async {
        hasEntered = true
        enteredContinuation?.resume()
        enteredContinuation = nil
        if isReleased { return }
        await withCheckedContinuation { cont in
            releaseContinuation = cont
        }
    }

    func waitUntilArrived() async {
        if hasEntered { return }
        await withCheckedContinuation { cont in
            enteredContinuation = cont
        }
    }

    func release() {
        isReleased = true
        releaseContinuation?.resume()
        releaseContinuation = nil
    }
}

private final class P0ReproMockKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
    var earlierPageAsyncHandler: (@Sendable (String, Int, Int, Int) async throws -> [CascadeStep])? = nil
    var prefetchPageAsyncHandler: (@Sendable (String, Int, Int, Int) async throws -> [CascadeStep])? = nil
    var syncStepsHandler: (@Sendable (String) async throws -> [CascadeStep])? = nil
    var binaryDeltaHandler: (@Sendable (String, Int) async throws -> [CascadeStep])? = nil

    private let lock = NSLock()
    private var recordedStagesStorage: [(cascadeId: String, stage: String)] = []
    private var syncStepsCallCountStorage: Int = 0
    private var binaryDeltaCallCountStorage: Int = 0
    private var earlierPageCallCountStorage: Int = 0

    var recordedStages: [(cascadeId: String, stage: String)] {
        lock.withLock { recordedStagesStorage }
    }

    var syncStepsCallCount: Int {
        lock.withLock { syncStepsCallCountStorage }
    }

    var binaryDeltaCallCount: Int {
        lock.withLock { binaryDeltaCallCountStorage }
    }

    var earlierPageCallCount: Int {
        lock.withLock { earlierPageCallCountStorage }
    }

    var engineName: String { "P0ReproMockKmpEngine" }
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
        lock.withLock { syncStepsCallCountStorage += 1 }
        if let syncStepsHandler {
            return try await syncStepsHandler(cascadeId)
        }
        return []
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        lock.withLock { syncStepsCallCountStorage += 1 }
        if let syncStepsHandler {
            return try await syncStepsHandler(cascadeId)
        }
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
        lock.withLock { earlierPageCallCountStorage += 1 }
        if let earlierPageAsyncHandler {
            return try await earlierPageAsyncHandler(cascadeId, beforeStepIndex, pageSize, knownStepCount)
        }
        return []
    }

    func prefetchEarlierHistoryPageToCache(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        isPostEntryIdle: Bool
    ) async throws -> [CascadeStep] {
        if let prefetchPageAsyncHandler {
            return try await prefetchPageAsyncHandler(cascadeId, beforeStepIndex, pageSize, knownStepCount)
        }
        return try await loadEarlierHistoryPage(
            cascadeId: cascadeId,
            beforeStepIndex: beforeStepIndex,
            pageSize: pageSize,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        lock.withLock { binaryDeltaCallCountStorage += 1 }
        if let binaryDeltaHandler {
            return try await binaryDeltaHandler(cascadeId, startIndex)
        }
        return []
    }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] {
        []
    }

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
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    func disconnectAndClearCredentials() async {}
    func recordChatOpenStage(cascadeId: String, stage: String) {
        lock.withLock { recordedStagesStorage.append((cascadeId, stage)) }
    }
}

private func makeReproStep(
    cascadeId: String,
    index: Int,
    type: CortexStepType = .plannerResponse,
    text: String? = nil,
    status: CortexStepStatus = .done
) -> CascadeStep {
    let baseTime = Date(timeIntervalSince1970: 1_750_000_000 + Double(index))
    switch type {
    case .userInput:
        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .userInput,
            status: status,
            createdAt: baseTime,
            userInput: text ?? "User prompt #\(index)"
        )
    default:
        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: type,
            status: status,
            createdAt: baseTime,
            plannerResponse: PlannerResponsePayload(response: text ?? "Assistant reply #\(index)")
        )
    }
}

@Suite("P0 History Data Consistency & Appendix B 218-Step Reproduction")
struct P0HistoryDataConsistencyTests {

    @Test("Function-level [198,218) + [193,198) preserves step 217 and yields [193,218)")
    func mergeEarlierPagePreservesTail217() {
        let cid = "cas-218-func-1"
        let tail = (198..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        let page = (193..<198).map { makeReproStep(cascadeId: cid, index: $0) }

        let confirmed = AntigravitySessionStore.mergeConfirmedServerPrefix(
            existingConfirmed: tail,
            incoming: page
        )
        #expect(confirmed.first?.stepIndex == 193)
        #expect(confirmed.last?.stepIndex == 217)
        #expect(confirmed.count == 25)
        #expect(confirmed.contains(where: { $0.stepIndex == 217 && $0.plannerResponse?.response == "Assistant reply #217" }))

        let merged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: tail,
            incoming: page,
            isSnapshotComplete: false
        )
        #expect(merged.first?.stepIndex == 193)
        #expect(merged.last?.stepIndex == 217)
        #expect(merged.count == 25)
    }

    @Test("Function-level [198,219) + stale [193,218) preserves newly arrived step 218")
    func mergeStaleSnapshotPreservesNewTail218() {
        let cid = "cas-218-func-2"
        let tailWith218 = (198..<219).map { makeReproStep(cascadeId: cid, index: $0) }
        let staleMerged = (193..<218).map { makeReproStep(cascadeId: cid, index: $0) }

        let confirmed = AntigravitySessionStore.mergeConfirmedServerPrefix(
            existingConfirmed: tailWith218,
            incoming: staleMerged
        )
        #expect(confirmed.first?.stepIndex == 193)
        #expect(confirmed.last?.stepIndex == 218)
        #expect(confirmed.count == 26)

        let merged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: tailWith218,
            incoming: staleMerged,
            isSnapshotComplete: false
        )
        #expect(merged.first?.stepIndex == 193)
        #expect(merged.last?.stepIndex == 218)
        #expect(merged.count == 26)
    }

    @Test("Function-level sequential paging [198,218) + [193,198) + [188,193) + [183,188) yields [183,218)")
    func sequentialEarlierPagingPreservesTail217() {
        let cid = "cas-218-func-3"
        var steps = (198..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        for range in [193..<198, 188..<193, 183..<188] {
            let page = range.map { makeReproStep(cascadeId: cid, index: $0) }
            steps = AntigravitySessionStore.mergeConfirmedServerPrefix(
                existingConfirmed: steps,
                incoming: page
            )
        }
        #expect(steps.first?.stepIndex == 183)
        #expect(steps.last?.stepIndex == 217)
        #expect(steps.count == 35)
    }

    @Test("Real SessionStore: stale [193,218) live/snapshot update after step 218 arrives must never drop 218")
    @MainActor
    func realStoreStaleMergedSnapshotNeverDropsStep218() async {
        let cid = "cas-218-store-stale"
        let host = RemoteHostInstance(
            instanceId: "host-218-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-218-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeCascadeId = cid

        let tailWith218 = (198..<219).map { makeReproStep(cascadeId: cid, index: $0) }
        store.stepsByCascadeId[cid] = tailWith218
        store.confirmedServerStepsByCascadeId[cid] = tailWith218

        // Stale snapshot covering [193,218) arrives after 218 was already confirmed.
        let staleSnapshot = (193..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: staleSnapshot,
                totalLength: 218,
                runStatus: "IDLE",
                isSnapshotComplete: false
            )
        )

        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 218)
        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 218)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 193)
        #expect(store.stepsByCascadeId[cid]?.count == 26)
    }

    @Test("Real SessionStore: barrier-paused earlier page [193,198) preserves concurrent step 218 and in-place 217 growth")
    @MainActor
    func realStoreConcurrentStep218AndInPlace217GrowthPreservedAcrossEarlierPage() async {
        let cid = "cas-218-store-race"
        let host = RemoteHostInstance(
            instanceId: "host-218-2",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-218-2")!,
            isOnline: true
        )
        let barrier = ReproBarrier()
        let engine = P0ReproMockKmpEngine()
        engine.earlierPageAsyncHandler = { cascadeId, beforeIdx, pageSize, _ in
            await barrier.arriveAndWait()
            let start = max(0, beforeIdx - pageSize)
            // Page-only return [193,198), NO tail compensation, NO live push!
            return (start..<beforeIdx).map { makeReproStep(cascadeId: cascadeId, index: $0) }
        }

        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Race Test Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 218,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid

        let initialTail = (198..<218).map { idx in
            makeReproStep(
                cascadeId: cid,
                index: idx,
                text: idx == 217 ? "Tail reply v1" : "Step #\(idx)"
            )
        }
        store.stepsByCascadeId[cid] = initialTail
        store.confirmedServerStepsByCascadeId[cid] = initialTail

        // Start earlier page request [193,198)
        let pageTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 198,
            pageSize: 5,
            applyToVisibleTimeline: true
        )

        // Wait until the earlier page network call is in-flight (confirmedBase already captured!)
        await barrier.waitUntilArrived()

        // While page [193,198) is in-flight, step 217 grows in-place AND step 218 arrives!
        var liveUpdated = initialTail
        liveUpdated[liveUpdated.count - 1] = makeReproStep(
            cascadeId: cid,
            index: 217,
            text: "Tail reply v2 expanded with final summary"
        )
        liveUpdated.append(makeReproStep(cascadeId: cid, index: 218, text: "Brand new step 218"))
        store.confirmedServerStepsByCascadeId[cid] = liveUpdated
        store.stepsByCascadeId[cid] = liveUpdated

        // Release the earlier page fetch
        await barrier.release()
        await pageTask?.value
        await store.activeDisplayProjectionTasks[cid]?.value

        let finalConfirmed = store.confirmedServerStepsByCascadeId[cid] ?? []
        let finalVisible = store.stepsByCascadeId[cid] ?? []
        #expect(finalConfirmed.first?.stepIndex == 193)
        #expect(finalConfirmed.last?.stepIndex == 218)
        #expect(finalVisible.first?.stepIndex == 193)
        #expect(finalVisible.last?.stepIndex == 218)
        #expect(finalVisible.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response == "Tail reply v2 expanded with final summary")
        #expect(finalVisible.first(where: { $0.stepIndex == 218 })?.plannerResponse?.response == "Brand new step 218")
        #expect(engine.syncStepsCallCount == 0)
        #expect(engine.binaryDeltaCallCount == 0)
    }

    @Test("Large list >64 steps mid-array mutation with unchanged count/first/last must invalidate displayItems")
    @MainActor
    func midArrayMutationOver64StepsInvalidatesDisplayItems() async {
        let cid = "cas-mid-mutation-65"
        let host = RemoteHostInstance(
            instanceId: "host-mid-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-mid-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.activeCascadeId = cid

        var steps = (0..<65).map { makeReproStep(cascadeId: cid, index: $0, text: "Original #\($0)") }
        store.stepsByCascadeId[cid] = steps
        let beforeItems = store.displayItems
        let before32 = beforeItems.compactMap { item -> String? in
            if case .single(let s) = item, s.stepIndex == 32 { return s.plannerResponse?.response }
            return nil
        }.first
        #expect(before32 == "Original #32")

        // Mutate middle step #32 with identical count (65), identical first (0), identical last (64)
        steps[32] = makeReproStep(cascadeId: cid, index: 32, text: "Updated middle #32")
        store.stepsByCascadeId[cid] = steps

        let afterItems = store.displayItems
        let after32 = afterItems.compactMap { item -> String? in
            if case .single(let s) = item, s.stepIndex == 32 { return s.plannerResponse?.response }
            return nil
        }.first
        #expect(after32 == "Updated middle #32")
    }

    @Test("displayItems cache miss with >40 steps must not flash empty array")
    @MainActor
    func displayItemsCacheMissOver40StepsDoesNotFlashEmpty() async {
        let cid = "cas-flash-empty-45"
        let host = RemoteHostInstance(
            instanceId: "host-flash-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-flash-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.activeCascadeId = cid

        let steps = (0..<45).map { makeReproStep(cascadeId: cid, index: $0) }
        store.stepsByCascadeId[cid] = steps
        // First read on cache miss MUST NOT flash empty []
        let items = store.displayItems
        #expect(!items.isEmpty)
        await store.activeDisplayProjectionTasks[cid]?.value
        #expect(store.activeDisplayProjectionTasks[cid] == nil)
    }

    @Test("P0-1: Page-only mock [193,198) with tail compensation disabled preserves step 217 across confirmed, visible, displayItems & disk")
    @MainActor
    func realStorePageOnlyMockPreservesStep217EverywhereAndSurvivesOfflineRestart() async {
        let cid = "cas-218-page-only-disk"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("p0-ios-restart-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let host = RemoteHostInstance(
            instanceId: "host-218-disk",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-218-disk")!,
            isOnline: true
        )
        let engine = P0ReproMockKmpEngine()
        engine.earlierPageAsyncHandler = { cascadeId, beforeIdx, pageSize, _ in
            let start = max(0, beforeIdx - pageSize)
            // Strictly page-only [193,198), NOT [193,218)!
            return (start..<beforeIdx).map { makeReproStep(cascadeId: cascadeId, index: $0) }
        }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore(
            activeHost: host,
            projectionStore: projectionStore,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "218-Step Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 218,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.composerDraftText = "unsent draft text"

        let initialTail = (198..<218).map { idx in
            makeReproStep(
                cascadeId: cid,
                index: idx,
                text: idx == 217 ? "Final confirmed answer 217" : "Tail step #\(idx)"
            )
        }
        store.confirmedServerStepsByCascadeId[cid] = initialTail
        store.stepsByCascadeId[cid] = initialTail
        await projectionStore.saveProjectedSteps(initialTail, for: cid, contentRevision: 1)

        let pageTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 198,
            pageSize: 5,
            applyToVisibleTimeline: true
        )
        await pageTask?.value
        await store.activeDisplayProjectionTasks[cid]?.value
        await store.waitForPendingStepsPersistenceForTesting(for: cid)

        // 1. Post-merge verification (zero tail compensation or live push!)
        #expect(engine.syncStepsCallCount == 0)
        #expect(engine.binaryDeltaCallCount == 0)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.first?.stepIndex == 193)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 217)
        #expect(store.stepsByCascadeId[cid]?.count == 25)
        let has217InDisplay = store.displayItems.contains { item in
            if case .single(let s) = item {
                return s.stepIndex == 217 && s.plannerResponse?.response == "Final confirmed answer 217"
            }
            return false
        }
        #expect(has217InDisplay)
        #expect(store.composerDraftText == "unsent draft text")

        // 2. Post-process-kill offline reopen from fresh LocalProjectionStore on same disk directory
        let coldProjectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let reopenedSteps = await coldProjectionStore.loadProjectedSteps(cascadeId: cid)
        #expect(reopenedSteps.first?.stepIndex == 193)
        #expect(reopenedSteps.last?.stepIndex == 217)
        #expect(reopenedSteps.count == 25)
        #expect(reopenedSteps.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response == "Final confirmed answer 217")
    }

    @Test("P0-1: Non-adjacent page [183,188) with existing [198,218) preserves BOTH and tracks explicit gap [188,198)")
    @MainActor
    func nonAdjacentEarlierPagePreservesTailAndTracksExplicitGap() async {
        let cid = "cas-218-non-adjacent"
        let host = RemoteHostInstance(
            instanceId: "host-gap-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-gap-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.activeCascadeId = cid

        let tail = (198..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        store.confirmedServerStepsByCascadeId[cid] = tail
        store.stepsByCascadeId[cid] = tail

        let nonAdjacentPage = (183..<188).map { makeReproStep(cascadeId: cid, index: $0) }
        let result = store.commitStepsWithSemantics(
            cascadeId: cid,
            incoming: nonAdjacentPage,
            semantics: .earlierPage(approvedRange: StepInterval(startInclusive: 183, endExclusive: 188)),
            readSource: .earlierPageExplicit,
            persistToDisk: false
        )

        #expect(!result.didRejectLossyCommit)
        // Active visible/confirmed tail [198,218) stays 100% intact (never replaced by isolated [183,188)!)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.first?.stepIndex == 198)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 217)
        #expect(store.stepsByCascadeId[cid]?.count == 20)
        // Non-adjacent page [183,188) stored in range cache
        #expect(store.prefetchedHistoryStepsByCascadeId[cid]?.count == 5)
        #expect(store.prefetchedHistoryStepsByCascadeId[cid]?[183]?.stepIndex == 183)
        // Explicit gap [188,198) tracked!
        #expect(result.missingGaps == [CascadeStep.StepInterval(startIndex: 188, endIndexExclusive: 198)])
        #expect(result.coveredIntervals == [
            CascadeStep.StepInterval(startIndex: 183, endIndexExclusive: 188),
            CascadeStep.StepInterval(startIndex: 198, endIndexExclusive: 218)
        ])

        // Bridging the gap [188,198) stitches everything contiguously into [183,218)!
        let bridgePage = (188..<198).map { makeReproStep(cascadeId: cid, index: $0) }
        let bridged = store.commitStepsWithSemantics(
            cascadeId: cid,
            incoming: bridgePage,
            semantics: .earlierPage(approvedRange: StepInterval(startInclusive: 188, endExclusive: 198)),
            readSource: .earlierPageExplicit,
            persistToDisk: false
        )
        #expect(bridged.missingGaps.isEmpty)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.first?.stepIndex == 183)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 217)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.count == 35)
        #expect(store.prefetchedHistoryStepsByCascadeId[cid] == nil)
    }

    @Test("P0-1: Earlier page never confirms pending optimistic send, clears failed send, or drops waiting approval")
    @MainActor
    func earlierPageNeverClearsPendingSendFailedBubbleOrApproval() async {
        let cid = "cas-218-pending-protect"
        let host = RemoteHostInstance(
            instanceId: "host-protect-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-protect-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.activeCascadeId = cid

        var tail = (198..<217).map { makeReproStep(cascadeId: cid, index: $0) }
        tail.append(
            CascadeStep(
                cascadeId: cid,
                stepIndex: 217,
                type: .runCommand,
                status: .waiting,
                createdAt: Date(timeIntervalSince1970: 1_750_000_217),
                runCommand: RunCommandPayload(commandId: "cmd-217", commandLine: "npm test", cwd: "/Users/dev/demo")
            )
        )
        let optimisticStep = makeReproStep(cascadeId: cid, index: 218, type: .userInput, text: "Queued follow-up", status: .pending)
        store.confirmedServerStepsByCascadeId[cid] = tail
        store.stepsByCascadeId[cid] = tail + [optimisticStep]
        store.pendingOptimisticTurnsByCascadeId[cid] = [
            AntigravitySessionStore.PendingOptimisticUserTurn(
                identity: MessageIdentity(
                    clientMessageId: "opt-1",
                    cascadeId: cid,
                    createdAtMs: 1_750_000_218_000,
                    sendSequence: 1
                ),
                baselineMaxStepIndex: 217,
                normalizedPrompt: "queued follow-up",
                attachmentSignature: AttachmentMatchSignature(),
                isBrandNewSession: false,
                step: optimisticStep,
                expiresAt: Date().addingTimeInterval(120)
            )
        ]
        store.lastFailedSendByCascadeId[cid] = PersistedFailedSendRecord(
            cascadeId: cid,
            stepIndex: 218,
            message: "Queued follow-up",
            attachments: [],
            deliveryStrategy: .unspecified,
            errorMessage: "Network offline",
            attemptCount: 1,
            clientMessageId: "client-msg-1",
            deliveryStateCode: SendDeliveryState.failed.rawValue
        )

        let earlierPage = (193..<198).map { makeReproStep(cascadeId: cid, index: $0) }
        store.commitStepsWithSemantics(
            cascadeId: cid,
            incoming: earlierPage,
            semantics: .earlierPage(approvedRange: StepInterval(startInclusive: 193, endExclusive: 198)),
            readSource: .earlierPageExplicit,
            persistToDisk: false
        )

        #expect(store.confirmedServerStepsByCascadeId[cid]?.first?.stepIndex == 193)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 217)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.isWaitingForUser == true)
        #expect(store.pendingOptimisticTurnsByCascadeId[cid]?.count == 1)
        #expect(store.lastFailedSendByCascadeId[cid] != nil)
        #expect(store.stepsByCascadeId[cid]?.last?.userInput == "Queued follow-up")
    }

    @Test("P0-1: Authoritative rollback deletes tail and rejects late earlier page from older historyGeneration")
    @MainActor
    func authoritativeRollbackTruncatesAndRejectsStaleGenerationPages() async {
        let cid = "cas-218-rollback"
        let host = RemoteHostInstance(
            instanceId: "host-rb-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-rb-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.activeCascadeId = cid

        let initial = (190..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        store.confirmedServerStepsByCascadeId[cid] = initial
        store.stepsByCascadeId[cid] = initial
        let oldGen = store.historyDataVersionByCascadeId[cid] ?? 0

        // Authoritative rollback to step 205 at higher historyGeneration
        let rollbackResult = store.commitStepsWithSemantics(
            cascadeId: cid,
            incoming: [],
            semantics: .rollback(targetStepIndex: 205, historyGeneration: oldGen + 1),
            readSource: .rollbackSync,
            persistToDisk: false
        )
        #expect(!rollbackResult.didRejectLossyCommit)
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 205)
        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 205)

        // Late earlier page carrying oldGen MUST be rejected and cannot resurrect deleted steps!
        let stalePage = (206..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        let staleOutcome = store.commitStepsWithSemantics(
            cascadeId: cid,
            incoming: stalePage,
            semantics: .earlierPage(approvedRange: StepInterval(startInclusive: 206, endExclusive: 218)),
            readSource: .earlierPageExplicit,
            expectedHistoryGeneration: oldGen,
            persistToDisk: false
        )
        #expect(staleOutcome.didRejectLossyCommit)
        #expect(staleOutcome.rejectionReason == "stale_history_generation_rejected")
        #expect(store.confirmedServerStepsByCascadeId[cid]?.last?.stepIndex == 205)
    }

    @Test("P0-1/P1-1: Concurrent step 218 arriving during paused off-main projection is never overwritten")
    @MainActor
    func concurrentStep218DuringOffMainProjectionIsNeverOverwritten() async {
        let cid = "cas-218-proj-race"
        let host = RemoteHostInstance(
            instanceId: "host-proj-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-proj-1")!,
            isOnline: true
        )
        let barrier = ReproBarrier()
        let pausedBox = ReproLockedBox(false)
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.activeCascadeId = cid
        store.projectionDelayHookForTesting = { _ in
            let shouldPause = pausedBox.withValue { paused -> Bool in
                if paused { return false }
                paused = true
                return true
            }
            if shouldPause {
                await barrier.arriveAndWait()
            }
        }

        // >40 steps so off-main projection runs
        let initial = (170..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        store.confirmedServerStepsByCascadeId[cid] = initial
        store.stepsByCascadeId[cid] = initial
        await barrier.waitUntilArrived()

        // While projection for [170,218) is paused off-main, step 218 arrives!
        var updated = initial
        updated.append(makeReproStep(cascadeId: cid, index: 218, text: "Live step 218 during projection"))
        store.confirmedServerStepsByCascadeId[cid] = updated
        store.stepsByCascadeId[cid] = updated

        await barrier.release()
        while let task = store.activeDisplayProjectionTasks[cid] {
            await task.value
        }

        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 218)
        let has218Display = store.displayItems.contains { item in
            if case .single(let s) = item {
                return s.stepIndex == 218 && s.plannerResponse?.response == "Live step 218 during projection"
            }
            return false
        }
        #expect(has218Display)
        #expect(store.activeDisplayProjectionTasks[cid] == nil)
    }

    @Test("P0-2: Serialized persistence skips older revision writes and selectRicherStep never downgrades content")
    @MainActor
    func serializedPersistenceSkipsOlderRevisionAndRichnessNeverDowngrades() async {
        let cid = "cas-218-persist-rev"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("p0-ios-rev-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let newerSteps = (198..<219).map { idx in
            makeReproStep(
                cascadeId: cid,
                index: idx,
                text: idx == 217 ? "Rich expanded reply 217 v2" : "Step #\(idx)"
            )
        }
        let olderStaleSteps = (193..<218).map { idx in
            makeReproStep(
                cascadeId: cid,
                index: idx,
                text: idx == 217 ? "v1" : "Step #\(idx)"
            )
        }

        // Persist newer revision 5 first, then older revision 3 arrives late -> MUST BE SKIPPED!
        await projectionStore.saveProjectedSteps(newerSteps, for: cid, contentRevision: 5)
        await projectionStore.saveProjectedSteps(olderStaleSteps, for: cid, contentRevision: 3)

        let loaded = await projectionStore.loadProjectedSteps(cascadeId: cid)
        #expect(loaded.last?.stepIndex == 218)
        #expect(loaded.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response == "Rich expanded reply 217 v2")
        #expect(await projectionStore.lastPersistedContentRevision(for: cid) == 5)

        // Even at higher revision 6, merging [193,218) with thinner step 217 preserves 218 AND keeps richer 217!
        await projectionStore.saveProjectedSteps(olderStaleSteps, for: cid, contentRevision: 6)
        let loadedAfterMerge = await projectionStore.loadProjectedSteps(cascadeId: cid)
        #expect(loadedAfterMerge.first?.stepIndex == 193)
        #expect(loadedAfterMerge.last?.stepIndex == 218)
        #expect(loadedAfterMerge.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response == "Rich expanded reply 217 v2")
    }

    @Test("P0-3: Earlier paging task, cancellation, and loading state are isolated from tail sync")
    @MainActor
    func taskOwnershipAndCancellationIsolatedBetweenEarlierPagingAndTailSync() async {
        let cid = "cascade-218-task-iso"
        let host = RemoteHostInstance(
            instanceId: "host-iso-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-iso-1")!,
            isOnline: true
        )
        let tailBarrier = ReproBarrier()
        let pageBarrier = ReproBarrier()
        let engine = P0ReproMockKmpEngine()
        engine.syncStepsHandler = { cascadeId in
            await tailBarrier.arriveAndWait()
            return (198..<219).map { makeReproStep(cascadeId: cascadeId, index: $0) }
        }
        engine.earlierPageAsyncHandler = { cascadeId, beforeIdx, pageSize, _ in
            await pageBarrier.arriveAndWait()
            let start = max(0, beforeIdx - pageSize)
            return (start..<beforeIdx).map { makeReproStep(cascadeId: cascadeId, index: $0) }
        }

        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Isolation Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .inProgress,
                stepCount: 218,
                updatedAt: Date(),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        let tail = (198..<218).map { makeReproStep(cascadeId: cid, index: $0) }
        store.confirmedServerStepsByCascadeId[cid] = tail
        store.stepsByCascadeId[cid] = tail

        // Start tail sync
        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: true)
        await tailBarrier.waitUntilArrived()
        let genBeforePaging = store.stepSyncGeneration
        let tailTaskBeforePaging = store.stepPollingTask
        #expect(tailTaskBeforePaging != nil)

        // Start earlier page concurrently -> MUST NOT cancel stepPollingTask or bump stepSyncGeneration!
        let pageTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 198,
            pageSize: 5,
            applyToVisibleTimeline: true
        )
        await pageBarrier.waitUntilArrived()
        #expect(store.stepSyncGeneration == genBeforePaging)
        #expect(store.stepPollingTask != nil)
        #expect(store.loadingEarlierHistoryCascadeId == cid)

        // Cancelling foreground paging cancels ONLY earlier page, leaving tail sync alive!
        store.cancelForegroundPagingAndPeerSync(for: cid)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
        #expect(store.earlierHistoryPageTask == nil)
        #expect(store.stepPollingTask != nil)
        #expect(store.stepSyncGeneration == genBeforePaging)

        await pageBarrier.release()
        await tailBarrier.release()
        await pageTask?.value
        await store.stepPollingTask?.value

        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 218)
    }

    @Test("P0-4: Separated body completeness, ordered 5-step recovery without loops, and ChatOpenVisibilityTracker metrics")
    @MainActor
    func bodyCompletenessOrderedRecoveryAndVisibilityTimelineMetrics() async {
        let cid = "cas-218-body-metrics"
        let host = RemoteHostInstance(
            instanceId: "host-body-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-body-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.activeCascadeId = cid

        // Legitimate process-only conversation (tool step only, settled, no readable agent reply yet)
        let toolOnlySteps = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .runCommand,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000),
                runCommand: RunCommandPayload(commandId: "cmd-0", commandLine: "swift test", cwd: "/Users/dev/demo")
            )
        ]
        #expect(toolOnlySteps[0].hasRenderableChatContent == true)
        store.confirmedServerStepsByCascadeId[cid] = toolOnlySteps
        store.stepsByCascadeId[cid] = toolOnlySteps
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Process Only",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 1,
                updatedAt: Date(),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]

        let completeness = store.evaluateTimelineCompleteness(for: cid)
        #expect(completeness.hasAnyDisplayRow == true)
        #expect(completeness.hasReadableBody == false)
        #expect(completeness.hasCurrentTurnAgentReply == false)
        #expect(completeness.isProcessOnly == true)

        // Step 5: Legitimately process-only settled chat -> NO network loop!
        let processAction = store.evaluateOrderedBodyRecovery(for: cid, hasReadableBodyInViewport: false)
        #expect(processAction == .showRealStateWithoutNetwork(reason: "legitimate_process_only"))

        // Step 4: Completed with missing tail evidence -> bounded tail verification ONCE per revision, never loops!
        store.summaries[0].stepCount = 5
        let verifyFirst = store.evaluateOrderedBodyRecovery(for: cid, hasReadableBodyInViewport: false)
        if case .boundedTailVerification(let start, let end, _) = verifyFirst {
            #expect(start == 0)
            #expect(end == 5)
        } else {
            Issue.record("Expected boundedTailVerification, got \(verifyFirst)")
        }
        let verifySecond = store.evaluateOrderedBodyRecovery(for: cid, hasReadableBodyInViewport: false)
        #expect(verifySecond == .showRealStateWithoutNetwork(reason: "bounded_tail_already_verified_for_revision"))

        // Step 1: Confirmed has readable body, displayItems missing it -> rebuild locally without network!
        let confirmedWithBody = [makeReproStep(cascadeId: cid, index: 0, text: "Readable body")]
        let rebuildAction = ChatBodyRecoveryPlanner.evaluate(
            cascadeId: cid,
            confirmedSteps: confirmedWithBody,
            displayItems: [],
            hasReadableBodyInViewport: false,
            hasValidSameIdentityCacheWithBody: false,
            summaryStatus: .done,
            knownTotalStepCount: 1,
            contentRevision: 1,
            verifiedTailDedupKeys: [],
            isActivelyStreaming: false,
            hasPendingInteraction: false,
            hasFailedSend: false,
            isRemoteSyncSettled: true
        )
        #expect(rebuildAction == .rebuildProjectionLocally)

        // ChatOpenVisibilityTracker: does not terminate at process-group "visible", computes processOnlyDurationMs, records unobserved on leave!
        let clockBox = ReproLockedBox<Int64>(1_000)
        let tracker = ChatOpenVisibilityTracker(clockMs: { clockBox.withValue { $0 } })
        tracker.recordStage(cascadeId: cid, stage: "select")
        clockBox.withValue { $0 = 1_050 }
        tracker.recordStage(cascadeId: cid, stage: "visible")
        tracker.recordStage(cascadeId: cid, stage: "firstRowVisible")
        clockBox.withValue { $0 = 1_300 }
        tracker.recordStage(cascadeId: cid, stage: "firstReadableBodyVisible")
        clockBox.withValue { $0 = 1_450 }
        tracker.recordStage(cascadeId: cid, stage: "latestReplyVisible")
        clockBox.withValue { $0 = 1_500 }
        tracker.recordStage(cascadeId: cid, stage: "remoteConfirmedCaughtUp")

        let snap = tracker.latestSnapshot(for: cid)
        #expect(snap?.firstRowVisibleMs == 50)
        #expect(snap?.firstReadableBodyVisibleMs == 300)
        #expect(snap?.latestReplyVisibleMs == 450)
        #expect(snap?.remoteConfirmedCaughtUpMs == 500)
        #expect(snap?.processOnlyDurationMs == 250)
        #expect(snap?.unobservedMilestones.isEmpty == true)
        #expect(snap?.wasLeftBeforeCompletion == false)

        // Leave before body visible records unobserved milestones instead of 0ms!
        let cidLeft = "cas-218-left-early"
        clockBox.withValue { $0 = 2_000 }
        tracker.recordStage(cascadeId: cidLeft, stage: "select")
        clockBox.withValue { $0 = 2_040 }
        tracker.recordStage(cascadeId: cidLeft, stage: "firstRowVisible")
        clockBox.withValue { $0 = 2_240 }
        tracker.recordStage(cascadeId: cidLeft, stage: "leave")
        let leftSnap = tracker.latestSnapshot(for: cidLeft)
        #expect(leftSnap?.firstRowVisibleMs == 40)
        #expect(leftSnap?.firstReadableBodyVisibleMs == nil)
        #expect(leftSnap?.latestReplyVisibleMs == nil)
        #expect(leftSnap?.processOnlyDurationMs == 200)
        #expect(leftSnap?.wasLeftBeforeCompletion == true)
        #expect(leftSnap?.unobservedMilestones.contains("firstReadableBodyVisible") == true)
        #expect(leftSnap?.unobservedMilestones.contains("latestReplyVisible") == true)

        // Settled process-only completion leaving does NOT falsely mark wasLeftBeforeCompletion = true!
        let cidSettledProcess = "cas-218-settled-process"
        clockBox.withValue { $0 = 3_000 }
        tracker.recordStage(cascadeId: cidSettledProcess, stage: "select")
        clockBox.withValue { $0 = 3_030 }
        tracker.recordStage(cascadeId: cidSettledProcess, stage: "firstRowVisible")
        clockBox.withValue { $0 = 3_120 }
        tracker.recordStage(cascadeId: cidSettledProcess, stage: "terminalOutcomeVisible")
        tracker.recordStage(cascadeId: cidSettledProcess, stage: "remoteConfirmedCaughtUp")
        clockBox.withValue { $0 = 3_200 }
        tracker.recordStage(cascadeId: cidSettledProcess, stage: "leave")
        let settledSnap = tracker.latestSnapshot(for: cidSettledProcess)
        #expect(settledSnap?.wasLeftBeforeCompletion == false)
    }

    @Test("P1-1: Mid-array mutation across 39, 40, 41, 63, 64, 65, 218, and 1000 steps invalidates displayItems")
    @MainActor
    func midArrayMutationAcrossBoundarySizesInvalidatesDisplayItems() async {
        let host = RemoteHostInstance(
            instanceId: "host-sizes-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-sizes-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true

        for totalCount in [39, 40, 41, 63, 64, 65, 218, 1000] {
            let cid = "cas-mid-size-\(totalCount)"
            let midIdx = totalCount / 2
            store.activeCascadeId = cid
            var steps = (0..<totalCount).map { makeReproStep(cascadeId: cid, index: $0, text: "Init \(totalCount)#\($0)") }
            store.stepsByCascadeId[cid] = steps
            _ = store.displayItems

            // Mutate middle step with unchanged count, first, and last!
            steps[midIdx] = makeReproStep(cascadeId: cid, index: midIdx, text: "Mutated \(totalCount)#\(midIdx)", status: .waiting)
            store.stepsByCascadeId[cid] = steps

            let updatedMid = store.displayItems.compactMap { item -> CascadeStep? in
                if case .single(let s) = item, s.stepIndex == midIdx { return s }
                return nil
            }.first
            #expect(updatedMid?.plannerResponse?.response == "Mutated \(totalCount)#\(midIdx)")
            #expect(updatedMid?.status == .waiting)
        }
    }

    @Test("P1-2: Detail repair policy verifies incomplete approvals immediately, defers non-critical tools, and diagnostics stay anonymized")
    @MainActor
    func detailRepairDeferralApprovalVerificationAndAnonymizedDiagnostics() async {
        let cid = "secret-real-cascade-id-999"
        let incompleteApproval = CascadeStep(
            cascadeId: cid,
            stepIndex: 5,
            type: .runCommand,
            status: .waiting
        )
        #expect(StepDetailRepairPolicy.isApprovalActionReady(for: incompleteApproval) == false)
        #expect(
            StepDetailRepairPolicy.evaluateRepair(
                step: incompleteApproval,
                isUserExpanded: false,
                hasRenderedReadableBody: false,
                hasActiveInteractiveSend: true
            ) == .repairImmediately(reason: .approvalVerification)
        )

        let nonCriticalTool = CascadeStep(
            cascadeId: cid,
            stepIndex: 4,
            type: .runCommand,
            status: .done
        )
        #expect(
            StepDetailRepairPolicy.evaluateRepair(
                step: nonCriticalTool,
                isUserExpanded: false,
                hasRenderedReadableBody: false,
                hasActiveInteractiveSend: false
            ) == .deferUntilBodyAndInteractiveIdle(reason: .deferredToolDetail)
        )
        #expect(
            StepDetailRepairPolicy.evaluateRepair(
                step: nonCriticalTool,
                isUserExpanded: false,
                hasRenderedReadableBody: true,
                hasActiveInteractiveSend: true
            ) == .deferUntilBodyAndInteractiveIdle(reason: .deferredToolDetail)
        )
        #expect(
            StepDetailRepairPolicy.evaluateRepair(
                step: nonCriticalTool,
                isUserExpanded: false,
                hasRenderedReadableBody: true,
                hasActiveInteractiveSend: false
            ) == .repairImmediately(reason: .deferredToolDetail)
        )

        // Verify diagnostics contain ONLY anonymized tags & intervals, ZERO secret text or real cascade IDs!
        let host = RemoteHostInstance(
            instanceId: "host-diag-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-diag-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.activeCascadeId = cid
        let secretSteps = [
            makeReproStep(cascadeId: cid, index: 198, text: "SUPER_SECRET_USER_PROMPT_DO_NOT_LOG")
        ]
        store.commitStepsWithSemantics(
            cascadeId: cid,
            incoming: secretSteps,
            semantics: .tailRefresh(),
            readSource: .initialOpenTail,
            persistToDisk: false
        )
        let summary = store.consistencyDiagnosticSummary(for: cid)
        #expect(summary.conversationTag.hasPrefix("c:"))
        #expect(!summary.conversationTag.contains(cid))
        let checkpointsText = store.historyConsistencyCheckpoints.map { "\($0)" }.joined(separator: "\n")
        #expect(!checkpointsText.contains(cid))
        #expect(!checkpointsText.contains("SUPER_SECRET_USER_PROMPT_DO_NOT_LOG"))
    }
}
