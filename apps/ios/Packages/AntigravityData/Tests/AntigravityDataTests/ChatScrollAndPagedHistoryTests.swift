import Foundation
import Observation
import Testing
@testable import AntigravityData

private actor PagedHistoryMockEngineRecorder {
    var loadEarlierCalls: [(cascadeId: String, beforeStepIndex: Int, pageSize: Int, knownStepCount: Int)] = []
    var forceSyncCalls: [String] = []
    var binaryDeltaCalls: [(cascadeId: String, startIndex: Int)] = []
    var syncStepsCalls: [String] = []

    func recordLoadEarlier(cascadeId: String, beforeStepIndex: Int, pageSize: Int, knownStepCount: Int) {
        loadEarlierCalls.append((cascadeId, beforeStepIndex, pageSize, knownStepCount))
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
    var liveChatStreamProvider: (@Sendable () -> AsyncStream<KmpLiveChatUpdate>)? = nil
    var earlierPageHandler: (@Sendable (String, Int, Int) throws -> [CascadeStep])? = nil
    var binaryDeltaHandler: (@Sendable (String, Int) -> [CascadeStep])? = nil
    var syncStepsHandler: (@Sendable (String) throws -> [CascadeStep])? = nil
    var supportsNativeLiveChatStreamFlag: Bool = false
    var isSummaryStreamHealthyFlag: Bool = false
    private let liveStreamLock = NSLock()
    private var startedLiveStreamIdsStorage: [String] = []
    private var openedChatIdsStorage: [String] = []

    var startedLiveStreamIds: [String] {
        liveStreamLock.lock()
        defer { liveStreamLock.unlock() }
        return startedLiveStreamIdsStorage
    }

    var openedChatIds: [String] {
        liveStreamLock.lock()
        defer { liveStreamLock.unlock() }
        return openedChatIdsStorage
    }

    var engineName: String { "MockPagedHistoryEngine" }
    var hasActiveBackendClient: Bool { true }
    var supportsNativeLiveChatStream: Bool { supportsNativeLiveChatStreamFlag }
    var isSummaryStreamHealthy: Bool { isSummaryStreamHealthyFlag }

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
        if let syncStepsHandler {
            return try syncStepsHandler(cascadeId)
        }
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
        await recorder.recordLoadEarlier(
            cascadeId: cascadeId,
            beforeStepIndex: beforeStepIndex,
            pageSize: pageSize,
            knownStepCount: knownStepCount
        )
        return try earlierPageHandler?(cascadeId, beforeStepIndex, pageSize) ?? []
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

    func markChatOpened(cascadeId: String) {
        liveStreamLock.lock()
        openedChatIdsStorage.append(cascadeId)
        liveStreamLock.unlock()
    }
    func startLiveChatStream(cascadeId: String, isCloud: Bool, instanceUuidOverride: String?) {
        liveStreamLock.lock()
        startedLiveStreamIdsStorage.append(cascadeId)
        liveStreamLock.unlock()
    }
    func stopLiveChatStream() {}
    func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> {
        liveChatStreamProvider?() ?? AsyncStream { $0.finish() }
    }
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
    @Test("Expansion stops at readable text or an unknown step and never scans beyond four bands")
    func sparseOlderEdge() {
        var steps = (100..<401).map { CascadeStep(cascadeId: "demo", stepIndex: $0, type: .plannerResponse, status: .done) }
        #expect(StepWindowMetrics.hiddenOlderEdge(steps, before: 100) == 200)
        steps[50].plannerResponse = PlannerResponsePayload(response: "Visible")
        #expect(StepWindowMetrics.hiddenOlderEdge(steps, before: 100) == 50)
        #expect(StepWindowMetrics.processOnlyPrefix(steps, before: 150, remaining: 400) == 100)
        #expect(StepWindowMetrics.processOnlyPrefix(steps, before: 151, remaining: 400) == nil)
        #expect(StepWindowMetrics.processOnlyPrefix(steps, before: 150, remaining: 50) == nil)
        steps.remove(at: 10)
        #expect(StepWindowMetrics.processOnlyPrefix(steps, before: 150, remaining: 400) == nil)
        #expect(StepWindowMetrics.hiddenOlderEdge(steps, before: 100) == 10)
    }

    @Test("Contiguous cached process prefix widens older-edge scan and stops at gaps or readable text")
    func sparseOlderEdgeAcrossContiguousCachedPrefix() {
        let loaded = (406..<486).map { idx -> CascadeStep in
            var step = CascadeStep(
                cascadeId: "demo-22m",
                stepIndex: idx,
                type: idx == 482 ? .plannerResponse : .runCommand,
                status: .done
            )
            if idx == 482 {
                step.plannerResponse = PlannerResponsePayload(response: "Latest reply after 22m")
            }
            return step
        }
        var cachedByIndex: [Int: CascadeStep] = [:]
        for idx in 316..<406 {
            cachedByIndex[idx] = CascadeStep(
                cascadeId: "demo-22m",
                stepIndex: idx,
                type: .runCommand,
                status: .done
            )
        }
        #expect(StepWindowMetrics.contiguousCachedBridgeCount(loaded, cachedByIndex: cachedByIndex, before: 316) == 90)
        #expect(StepWindowMetrics.hiddenOlderEdge(loaded, cachedByIndex: cachedByIndex, before: 316) == 166)
        #expect(StepWindowMetrics.historyExpansion(windowSize: loaded.count + 90, hiddenAtEdge: 166) == 200)

        // A readable message inside the cached prefix stops the scan immediately.
        var cachedWithMessage = cachedByIndex
        let readable = CascadeStep(cascadeId: "demo-22m", stepIndex: 340, type: .userInput, status: .done, userInput: "Earlier prompt")
        cachedWithMessage[340] = readable
        #expect(StepWindowMetrics.hiddenOlderEdge(loaded, cachedByIndex: cachedWithMessage, before: 316) == 24)

        // A missing hole in the cached bridge prevents falsely treating it as contiguous.
        var cachedWithHole = cachedByIndex
        cachedWithHole.removeValue(forKey: 360)
        #expect(StepWindowMetrics.contiguousCachedBridgeCount(loaded, cachedByIndex: cachedWithHole, before: 316) == 0)
        #expect(StepWindowMetrics.hiddenOlderEdge(loaded, cachedByIndex: cachedWithHole, before: 316) == 44)
    }

    @Test("Revealing a process-only cached page widens follow-up reads across a 460-step burst in one demand")
    @MainActor
    func cachedProcessOnlyRevealBridgesLongProcessBurst() async {
        let host = RemoteHostInstance(
            instanceId: "host-22m-burst",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-22m-burst")!,
            isOnline: true
        )
        let cid = "11111111-1111-4111-8111-000000000486"
        let allSteps: [CascadeStep] = (0..<486).map { idx in
            if idx == 21 {
                return CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .userInput,
                    status: .done,
                    userInput: "Prompt before 22m process group"
                )
            }
            if idx == 482 {
                var s = CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
                s.plannerResponse = PlannerResponsePayload(response: "Latest reply after 22m")
                return s
            }
            return CascadeStep(cascadeId: cid, stepIndex: idx, type: .runCommand, status: .done)
        }

        let engine = PagedHistoryMockKmpEngine()
        final class RecordedRangesBox: @unchecked Sendable {
            private let lock = NSLock()
            private var items: [(before: Int, pageSize: Int)] = []
            func append(_ item: (before: Int, pageSize: Int)) {
                lock.lock(); defer { lock.unlock() }; items.append(item)
            }
            func clear() {
                lock.lock(); defer { lock.unlock() }; items.removeAll()
            }
            func snapshot() -> [(before: Int, pageSize: Int)] {
                lock.lock(); defer { lock.unlock() }; return items
            }
        }
        let recordedRanges = RecordedRangesBox()
        engine.earlierPageHandler = { _, beforeIdx, pageSize in
            recordedRanges.append((beforeIdx, pageSize))
            let start = max(0, beforeIdx - pageSize)
            return Array(allSteps[start..<beforeIdx])
        }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isVerificationMode = false
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "22m burst",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 486,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        let initialTail = Array(allSteps[406..<486])
        store.stepsByCascadeId[cid] = initialTail
        store.confirmedServerStepsByCascadeId[cid] = initialTail
        store.prefetchedHistoryStepsByCascadeId[cid] = Dictionary(
            uniqueKeysWithValues: allSteps[316..<406].map { ($0.stepIndex, $0) }
        )

        // 1. Speculative prefetch ahead of contiguous process-only cache widens past default 90 steps.
        let specTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .scrollProgress,
            beforeStepIndex: 316,
            pageSize: 90,
            applyToVisibleTimeline: false
        )
        await specTask?.value
        #expect((recordedRanges.snapshot().first?.pageSize ?? 0) > 90)
        // Reset cached bucket to simulate single-page idle prefetch before user pull #1.
        recordedRanges.clear()
        store.prefetchedHistoryStepsByCascadeId[cid] = Dictionary(
            uniqueKeysWithValues: allSteps[316..<406].map { ($0.stepIndex, $0) }
        )

        // 2. Pull #1 reveals cached [316, 406) -> all process steps -> bridges through to readable step 21.
        let beforeReveal = store.activeSteps.first?.stepIndex ?? 0
        let revealed = await store.revealCachedEarlierHistoryPage(
            cascadeId: cid,
            maxSteps: ChatHistoryPagingConstants.processSpanSearchBudgetSteps
        )
        #expect(revealed == true)
        var boundary = beforeReveal
        var remaining = ChatHistoryPagingConstants.processSpanSearchBudgetSteps
        let firstProcessStart = StepWindowMetrics.processOnlyPrefix(
            store.activeSteps,
            before: boundary,
            remaining: remaining
        )
        #expect(firstProcessStart == 316)

        if let nextStart = firstProcessStart {
            remaining -= (boundary - nextStart)
            boundary = nextStart
            for _ in 0..<ChatHistoryPagingConstants.maxProcessSpanFollowUpPages {
                guard let task = store.requestEarlierHistoryPage(
                    cascadeId: cid,
                    triggerSource: .explicitTopOrRetry,
                    beforeStepIndex: boundary,
                    applyToVisibleTimeline: true,
                    remainingSearchSteps: remaining
                ) else { break }
                await task.value
                guard let nextBoundary = StepWindowMetrics.processOnlyPrefix(
                    store.activeSteps,
                    before: boundary,
                    remaining: remaining
                ) else { break }
                remaining -= (boundary - nextBoundary)
                boundary = nextBoundary
            }
        }

        // Reached readable user prompt at step 21 in <= 2 bounded follow-up RPCs, preserving latest reply 482.
        #expect(recordedRanges.snapshot().count <= 2)
        #expect(store.activeSteps.contains(where: { $0.stepIndex == 21 && $0.userInput == "Prompt before 22m process group" }))
        #expect(store.activeSteps.contains(where: { $0.stepIndex == 482 && $0.plannerResponse?.response == "Latest reply after 22m" }))
    }


    @Test("Process-only initial tail predicates, explicit Load Earlier pill eligibility, and short-list pull-to-refresh guard")
    func processOnlyTailPredicatesAndShortListGuards() {
        #expect(!StepWindowMetrics.needsProcessOnlyInitialBackfill([]))
        let fromZero = (0..<20).map { CascadeStep(cascadeId: "demo", stepIndex: $0, type: .viewFile, status: .done) }
        #expect(!StepWindowMetrics.needsProcessOnlyInitialBackfill(fromZero))

        let processTail = (319..<419).map { CascadeStep(cascadeId: "demo", stepIndex: $0, type: .viewFile, status: .done) }
        #expect(StepWindowMetrics.needsProcessOnlyInitialBackfill(processTail))

        var withUserPrompt = processTail
        withUserPrompt.insert(
            CascadeStep(cascadeId: "demo", stepIndex: 201, type: .userInput, status: .done, userInput: "Fix paging"),
            at: 0
        )
        #expect(!StepWindowMetrics.needsProcessOnlyInitialBackfill(withUserPrompt))

        #expect(!StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix: false,
            hasReadableBody: false,
            visibleDisplayItemCount: 1,
            isContentScrollable: false
        ))
        #expect(StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix: true,
            hasReadableBody: false,
            visibleDisplayItemCount: 1,
            isContentScrollable: false
        ))
        #expect(StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix: true,
            hasReadableBody: true,
            visibleDisplayItemCount: 2,
            isContentScrollable: false
        ))
        #expect(!StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix: true,
            hasReadableBody: true,
            visibleDisplayItemCount: 12,
            isContentScrollable: true
        ))

        let ptrBlockedOnShortList = ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: false,
            hasPendingDraft: false,
            activeCascadeId: "demo",
            isUnsentLocalNewConversation: false,
            hasPairedOrConnectedBackend: true,
            isLoadingSteps: false,
            hasInFlightStepSync: false,
            isLoadingOlderMessages: false,
            hiddenPrefixCount: 0,
            isCascadeStreaming: false,
            isConnectingToBackend: false,
            isRefreshingRelayHosts: false,
            isPullRefreshing: false,
            hasUnloadedPrefixOnShortList: true
        )
        #expect(ptrBlockedOnShortList.isBusy)
        #expect(!ptrBlockedOnShortList.canStartRefresh)
        #expect(!ptrBlockedOnShortList.isRefreshControlEnabled)
    }

    @Test("Opening a conversation with a 200+ step process-only tail automatically backfills until readable body appears")
    @MainActor
    func processOnlyInitialTailAutomaticallyBackfillsUntilReadableBodyAppears() async {
        let host = RemoteHostInstance(
            instanceId: "host-process-tail",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-process-tail")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-process-only-tail-419"
        let baseEpoch: TimeInterval = 1_750_000_000
        let allSteps: [CascadeStep] = (0..<419).map { idx in
            if idx == 200 {
                return CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: baseEpoch + Double(idx)),
                    plannerResponse: PlannerResponsePayload(response: "Prior readable assistant reply")
                )
            }
            if idx == 201 {
                return CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .userInput,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: baseEpoch + Double(idx)),
                    userInput: "Run the long Watch offline implementation"
                )
            }
            return CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .viewFile,
                status: .done,
                createdAt: Date(timeIntervalSince1970: baseEpoch + Double(idx)),
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/demo/File\(idx).swift", startLine: 1, endLine: 40)
            )
        }
        engine.syncStepsHandler = { requestedCid in
            guard requestedCid == cid else { return [] }
            return Array(allSteps[319..<419])
        }
        engine.earlierPageHandler = { requestedCid, beforeIdx, pageSize in
            guard requestedCid == cid else { return [] }
            let start = max(0, beforeIdx - pageSize)
            return Array(allSteps[start..<beforeIdx])
        }

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Long Tool Chain Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .done,
                stepCount: 419,
                currentStepIndex: 419,
                totalSteps: 419,
                updatedAt: Date(),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid

        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false)
        // Wait for live sync + bounded process-only backfill task to finish deterministically.
        for _ in 0..<60 {
            let stepsNow = store.stepsByCascadeId[cid] ?? []
            if stepsNow.contains(where: { CascadeTimelineCompleteness.hasReadableBodyStep($0) }),
               store.processOnlyInitialBackfillTask == nil {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        if let backfillTask = store.processOnlyInitialBackfillTask {
            await backfillTask.value
        }

        let finalSteps = store.stepsByCascadeId[cid] ?? []
        let hasUserPrompt201 = finalSteps.contains { $0.stepIndex == 201 && $0.type == .userInput }
        let hasReply200 = finalSteps.contains { $0.stepIndex == 200 && $0.type == .plannerResponse }
        #expect(hasUserPrompt201)
        #expect(hasReply200)
        #expect(finalSteps.contains(where: { CascadeTimelineCompleteness.hasReadableBodyStep($0) }))
        // Must stop immediately once readable body arrives — never sweeping all the way to step 0!
        #expect((finalSteps.first?.stepIndex ?? 0) > 0)
        let earlierCalls = await engine.recorder.loadEarlierCalls
        #expect(earlierCalls.count >= 1 && earlierCalls.count <= 3)
    }

    @Test("Ultra-long 500+ step process-only tail stops at bounded 3-page cap without looping")
    @MainActor
    func processOnlyInitialTailStopsAtBoundedCapOnUltraLongToolChain() async {
        let host = RemoteHostInstance(
            instanceId: "host-cap-tail",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-cap-tail")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-process-only-cap-700"
        let baseEpoch: TimeInterval = 1_750_000_000
        let allSteps: [CascadeStep] = (0..<700).map { idx in
            if idx == 0 {
                return CascadeStep(
                    cascadeId: cid,
                    stepIndex: 0,
                    type: .userInput,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: baseEpoch),
                    userInput: "Start huge migration"
                )
            }
            return CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .viewFile,
                status: .done,
                createdAt: Date(timeIntervalSince1970: baseEpoch + Double(idx)),
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/demo/File\(idx).swift", startLine: 1, endLine: 20)
            )
        }
        engine.syncStepsHandler = { requestedCid in
            guard requestedCid == cid else { return [] }
            return Array(allSteps[600..<700])
        }
        engine.earlierPageHandler = { requestedCid, beforeIdx, pageSize in
            guard requestedCid == cid else { return [] }
            let start = max(0, beforeIdx - pageSize)
            return Array(allSteps[start..<beforeIdx])
        }

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Ultra Long Tool Chain",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .done,
                stepCount: 700,
                currentStepIndex: 700,
                totalSteps: 700,
                updatedAt: Date(),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid

        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false)
        for _ in 0..<60 {
            if store.processOnlyInitialBackfillTask != nil { break }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        if let backfillTask = store.processOnlyInitialBackfillTask {
            await backfillTask.value
        }

        let earlierCalls = await engine.recorder.loadEarlierCalls
        #expect(earlierCalls.count >= 1 && earlierCalls.count <= 3)
        let finalSteps = store.stepsByCascadeId[cid] ?? []
        #expect((finalSteps.first?.stepIndex ?? 0) > 0, "Bounded cap must stop before sweeping to step 0")
        #expect(StepWindowMetrics.shouldOfferExplicitLoadEarlierPill(
            hasUnloadedServerHistoryPrefix: true,
            hasReadableBody: false,
            visibleDisplayItemCount: 1,
            isContentScrollable: false
        ))
    }

    @Test("Running conversation receiving a live-stream process-only tail automatically backfills user prompt")
    @MainActor
    func runningSessionLiveStreamProcessOnlyTailBackfillsPrompt() async {
        let host = RemoteHostInstance(
            instanceId: "host-running-tail",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-running-tail")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-running-process-tail"
        let baseEpoch: TimeInterval = 1_750_000_000
        let allSteps: [CascadeStep] = (0..<380).map { idx in
            if idx == 201 {
                return CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .userInput,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: baseEpoch + Double(idx)),
                    userInput: "Implement Watch offline mode"
                )
            }
            return CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .viewFile,
                status: idx == 379 ? .inProgress : .done,
                createdAt: Date(timeIntervalSince1970: baseEpoch + Double(idx)),
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/demo/SettingsScreen.kt", startLine: 1, endLine: 80)
            )
        }
        engine.earlierPageHandler = { requestedCid, beforeIdx, pageSize in
            guard requestedCid == cid else { return [] }
            let start = max(0, beforeIdx - pageSize)
            return Array(allSteps[start..<beforeIdx])
        }

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Running Long Tool Chain",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                branchName: "main",
                status: .inProgress,
                stepCount: 380,
                currentStepIndex: 380,
                totalSteps: 380,
                updatedAt: Date(),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid

        // Live stream delivers only the last 30 running tool steps [350..<380).
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: Array(allSteps[350..<380]),
                totalLength: 380,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false
            )
        )
        if let backfillTask = store.processOnlyInitialBackfillTask {
            await backfillTask.value
        }

        let finalSteps = store.stepsByCascadeId[cid] ?? []
        let hasPrompt201 = finalSteps.contains { $0.stepIndex == 201 && $0.type == .userInput }
        #expect(hasPrompt201)
        #expect(store.isCascadeStreaming)
    }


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
        store.recordSwiftTransportLatencySample(latencyMs: 80)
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
        await store.earlierHistoryPageTask?.value

        let earlierCalls = await engine.recorder.loadEarlierCalls
        let forceCalls = await engine.recorder.forceSyncCalls
        #expect(earlierCalls.count == 1)
        #expect(earlierCalls.first?.cascadeId == cid)
        #expect(earlierCalls.first?.beforeStepIndex == 252)
        #expect(earlierCalls.first?.pageSize == 120)
        #expect(forceCalls.isEmpty)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 132)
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
        let revisionBeforePrime = store.sidebarSnapshotRevision
        streamContinuation?.yield([summary])
        let primeDeadline = ContinuousClock.now + .seconds(3)
        while store.sidebarSnapshotRevision == revisionBeforePrime && ContinuousClock.now < primeDeadline {
            try? await Task.sleep(for: .milliseconds(10))
        }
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

    @Test("KMP summary stream defers @MainActor merges while scrolling and flushes latest coalesced batch on idle")
    @MainActor
    func kmpSummaryStreamDefersUpdatesWhileScrollingAndFlushesOnIdle() async {
        let host = RemoteHostInstance(
            instanceId: "host-scroll-defer-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-scroll-defer-1")!,
            isOnline: true
        )
        let cid = "cascade-scroll-defer-1"
        let baseDate = Date(timeIntervalSince1970: 1_750_001_000)
        let initialSummary = CascadeSummary(
            cascadeId: cid,
            title: "Initial Title",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 20,
            currentStepIndex: 20,
            totalSteps: 20,
            updatedAt: baseDate,
            statusSubtitle: "Done · 20 steps",
            isUnread: false,
            originInstanceUuid: host.instanceId,
            originHostName: host.hostname,
            hasResolvedTitle: true
        )
        let updatedSummary1 = CascadeSummary(
            cascadeId: cid,
            title: "Mid-Scroll Update 1",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 24,
            currentStepIndex: 24,
            totalSteps: 24,
            updatedAt: baseDate.addingTimeInterval(5),
            statusSubtitle: "Done · 24 steps",
            isUnread: false,
            originInstanceUuid: host.instanceId,
            originHostName: host.hostname,
            hasResolvedTitle: true
        )
        let updatedSummary2 = CascadeSummary(
            cascadeId: cid,
            title: "Latest Coalesced Update",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 28,
            currentStepIndex: 28,
            totalSteps: 28,
            updatedAt: baseDate.addingTimeInterval(10),
            statusSubtitle: "Done · 28 steps",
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
        store.deferredSummarySettleDelayNs = 80_000_000 // 80ms fast test cooldown
        store.summaries = [initialSummary]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.startKmpSummarySubscriptionIfNeeded()

        // Simulate active user scroll: incoming summary pushes must coalesce without mutating `summaries`.
        store.isUiBusyForPreload = true
        let revisionBeforeScroll = store.sidebarSnapshotRevision
        streamContinuation?.yield([updatedSummary1])
        streamContinuation?.yield([updatedSummary2])

        let deferDeadline = ContinuousClock.now + .seconds(2)
        while store.deferredKmpSummaryUpdatesById[cid]?.stepCount != 28 && ContinuousClock.now < deferDeadline {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(store.deferredKmpSummaryUpdatesById[cid]?.stepCount == 28)
        #expect(store.summaries.first(where: { $0.cascadeId == cid })?.stepCount == 20)
        #expect(store.sidebarSnapshotRevision == revisionBeforeScroll)

        // End scroll #1 briefly, then immediately start scroll #2 before cooldown elapses:
        // flush must remain deferred so back-to-back swipes never trigger mid-scroll merges.
        store.isUiBusyForPreload = false
        #expect(store.shouldDeferKmpSummaryMergeForScroll)
        store.isUiBusyForPreload = true
        #expect(store.deferredKmpSummaryFlushTask == nil)
        #expect(store.summaries.first(where: { $0.cascadeId == cid })?.stepCount == 20)

        // Truly stop scrolling and await cooldown flush: latest coalesced batch applies cleanly.
        store.isUiBusyForPreload = false
        await store.deferredKmpSummaryFlushTask?.value
        #expect(store.deferredKmpSummaryUpdatesById.isEmpty)
        #expect(store.summaries.first(where: { $0.cascadeId == cid })?.stepCount == 28)
        #expect(store.summaries.first(where: { $0.cascadeId == cid })?.title == "Latest Coalesced Update")

        streamContinuation?.finish()
        await store.kmpSummaryStreamTask?.value
    }

    @Test("KMP live chat stream defers @MainActor merges while scrolling and flushes on idle")
    @MainActor
    func kmpLiveChatStreamDefersUpdatesWhileScrollingAndFlushesOnIdle() async {
        let host = RemoteHostInstance(
            instanceId: "host-livechat-defer-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-livechat-defer-1")!,
            isOnline: true
        )
        let cid = "cascade-livechat-defer-1"
        let baseDate = Date(timeIntervalSince1970: 1_750_002_000)
        let initialStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .plannerResponse,
            status: .done,
            createdAt: baseDate,
            plannerResponse: PlannerResponsePayload(response: "Initial response")
        )
        let streamedStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .plannerResponse,
            status: .inProgress,
            createdAt: baseDate.addingTimeInterval(2),
            plannerResponse: PlannerResponsePayload(response: "Streaming chunk")
        )

        let engine = PagedHistoryMockKmpEngine()
        var liveChatContinuation: AsyncStream<KmpLiveChatUpdate>.Continuation?
        let liveChatStream = AsyncStream<KmpLiveChatUpdate> { cont in
            liveChatContinuation = cont
        }
        engine.liveChatStreamProvider = { liveChatStream }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.deferredSummarySettleDelayNs = 50_000_000
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.stepsByCascadeId[cid] = [initialStep]
        store.confirmedServerStepsByCascadeId[cid] = [initialStep]
        store.startKmpLiveChatSubscriptionIfNeeded()

        store.isUiBusyForPreload = true
        liveChatContinuation?.yield(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [initialStep, streamedStep],
                totalLength: 2,
                isSnapshotComplete: true
            )
        )
        let waitDefer = ContinuousClock.now + .seconds(2)
        while store.deferredKmpLiveChatUpdates.isEmpty && ContinuousClock.now < waitDefer {
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(store.deferredKmpLiveChatUpdates.count == 1)
        #expect(store.stepsByCascadeId[cid]?.count == 1)

        // End scrolling and await cooldown flush.
        store.isUiBusyForPreload = false
        await store.deferredKmpSummaryFlushTask?.value
        #expect(store.deferredKmpLiveChatUpdates.isEmpty)
        #expect(store.stepsByCascadeId[cid]?.count == 2)

        liveChatContinuation?.finish()
        await store.kmpLiveChatStreamTask?.value
    }

    @Test("Covered step intervals cache returns accurate gaps and invalidates cleanly on step or prefetch mutation")
    @MainActor
    func cachedCoveredStepIntervalsTracksStepAndPrefetchMutations() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cid = "cas-interval-cache"
        let baseDate = Date(timeIntervalSince1970: 1_750_003_000)
        let loaded = [10, 11, 12, 20, 21].map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done, createdAt: baseDate)
        }
        store.stepsByCascadeId[cid] = loaded
        let intervals1 = store.cachedCoveredStepIntervals(for: cid)
        #expect(intervals1.count == 2)
        #expect(intervals1[0].startIndex == 10 && intervals1[0].endIndexExclusive == 13)
        #expect(intervals1[1].startIndex == 20 && intervals1[1].endIndexExclusive == 22)

        // Add contiguous prefetched prefix [5..9] -> cache must invalidate and stitch [5..13).
        var prefetched: [Int: CascadeStep] = [:]
        for idx in 5..<10 {
            prefetched[idx] = CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done, createdAt: baseDate)
        }
        store.prefetchedHistoryStepsByCascadeId[cid] = prefetched
        let intervals2 = store.cachedCoveredStepIntervals(for: cid)
        #expect(intervals2.count == 2)
        #expect(intervals2[0].startIndex == 5 && intervals2[0].endIndexExclusive == 13)
        #expect(store.cachedContiguousFloorBefore(cascadeId: cid, beforeStepIndex: 10) == 5)
    }

    @Test("Offline rich-media stress fixture seeds user screenshots, 6 HTML widgets, 6 MP4 videos, and 10 HD images")
    @MainActor
    func richMediaStressFixtureSeedsAllArtifactCategories() {
        let store = AntigravitySessionStore.makeRichMediaStressVerificationStore()
        #expect(store.activeCascadeId == "stress-rich-media-cascade")
        #expect(store.activeSteps.count == 12)
        let userSteps = store.activeSteps.filter { $0.type == .userInput }
        #expect(userSteps.count == 6)
        #expect(userSteps.allSatisfy { step in
            step.attachedMedia.count == 1
                && step.attachedMedia[0].isImage
                && !(step.attachedMedia[0].inlineBase64Data ?? "").isEmpty
        })
        let assistantSteps = store.activeSteps.filter { $0.type == .plannerResponse }
        #expect(assistantSteps.allSatisfy { ($0.plannerResponse?.response ?? "").contains("`⌘ + ,`") })
        for i in 1...6 {
            #expect(store.cachedEmbedResource(for: "file:///Users/dev/.pocketion/stress/chart-\(i).html")?.isHTML == true)
            #expect(store.cachedEmbedResource(for: "file:///Users/dev/.pocketion/stress/clip-\(i).mp4")?.isVideo == true)
        }
        for i in 1...10 {
            #expect(store.cachedEmbedResource(for: "file:///Users/dev/.pocketion/stress/frame-\(i).jpg")?.isImage == true)
        }
    }

    @Test("Offline markdown preview stress fixture seeds full rich doc and no-mermaid control doc")
    @MainActor
    func markdownPreviewStressFixtureSeedsFullAndControlDocs() {
        let store = AntigravitySessionStore.makeMarkdownPreviewStressVerificationStore()
        #expect(store.activeCascadeId == "stress-markdown-preview-cascade")
        let full = store.cachedEmbedResource(for: "file:///Users/dev/.pocketion/stress/architecture-deep-dive.md")
        let control = store.cachedEmbedResource(for: "file:///Users/dev/.pocketion/stress/architecture-no-mermaid.md")
        let fullText = full?.textContent ?? ""
        let controlText = control?.textContent ?? ""
        #expect(!fullText.isEmpty && !controlText.isEmpty)

        let fullBlocks = AntigravityMarkdownParser.parse(fullText)
        let controlBlocks = AntigravityMarkdownParser.parse(controlText)
        let fullMermaidCount = fullBlocks.filter {
            if case .mermaid = $0 { return true }
            if case .codeBlock(_, let lang, _) = $0 { return lang?.lowercased() == "mermaid" }
            return false
        }.count
        let controlMermaidCount = controlBlocks.filter {
            if case .mermaid = $0 { return true }
            if case .codeBlock(_, let lang, _) = $0 { return lang?.lowercased() == "mermaid" }
            return false
        }.count
        #expect(fullMermaidCount == 8)
        #expect(controlMermaidCount == 0)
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

    @Test
    @MainActor
    func heartbeatNoOpStoreWritesSuppressRedundantObservableInvalidations() {
        let initialHost = RemoteHostInstance(
            instanceId: "host-obs-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-obs-1")!,
            isOnline: true,
            latencyMs: 22
        )
        let store = AntigravitySessionStore(
            activeHost: initialHost,
            createInitialRPCClient: false
        )
        store.connectionLifecyclePhase = .onlineIdle
        store.isLiveBackendConnected = true
        store.availableRelayInstances = [
            RelayInstanceInfo(
                uuid: "host-obs-1",
                name: "Demo Mac",
                status: .connected,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_000)
            )
        ]

        nonisolated(unsafe) var invalidationCount = 0
        withObservationTracking {
            _ = store.connectionLifecyclePhase
            _ = store.isLiveBackendConnected
            _ = store.activeHost
            _ = store.availableRelayInstances
        } onChange: {
            invalidationCount += 1
        }

        // Identical lifecycle/connected flags, latency-only host update, and updatedAt-only relay tick must NOT invalidate.
        store.connectionLifecyclePhase = .onlineIdle
        store.isLiveBackendConnected = true
        var latencyOnlyHost = initialHost
        latencyOnlyHost.latencyMs = 47
        store.activeHost = latencyOnlyHost
        store.availableRelayInstances = [
            RelayInstanceInfo(
                uuid: "host-obs-1",
                name: "Demo Mac",
                status: .connected,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_015)
            )
        ]
        #expect(invalidationCount == 0)
        #expect(store.activeHost.latencyMs == 47)

        // Real semantic change (host going offline) MUST invalidate immediately.
        var offlineHost = latencyOnlyHost
        offlineHost.isOnline = false
        store.activeHost = offlineHost
        #expect(invalidationCount == 1)
    }

    @Test
    @MainActor
    func scrollPinningAndWorkspaceURISnapshotDoNotTrackObservableChanges() {
        let host = RemoteHostInstance(
            instanceId: "host-obs-2",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-obs-2")!,
            isOnline: true
        )
        let summary = CascadeSummary(
            cascadeId: "cas-obs-pin",
            title: "Demo Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo-repo",
            status: .done,
            stepCount: 10,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000)
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [summary],
            activeCascadeId: summary.cascadeId,
            createInitialRPCClient: false
        )
        #expect(store.nonTrackingActiveWorkspaceURI == "file:///Users/dev/demo-repo")

        nonisolated(unsafe) var invalidationCount = 0
        withObservationTracking {
            _ = store.isAutoScrollPinnedToBottom
            _ = store.nonTrackingActiveWorkspaceURI
        } onChange: {
            invalidationCount += 1
        }

        store.isAutoScrollPinnedToBottom = false
        store.isAutoScrollPinnedToBottom = true
        #expect(invalidationCount == 0)
    }

    @Test
    func revealPrependedPrefixShowsServerPagedItemsImmediatelyWithoutBottomSnap() {
        // Case 1: Sparse tail (< 10 items) + 15 prepended server items while scrolled up.
        let sparseTail = (0..<6).map { "tail-\($0)" }
        let prepended15 = (0..<15).map { "old-\($0)" }
        let resolvedSparse = ChatTailWindowPolicy.resolve(
            itemIds: prepended15 + sparseTail,
            anchoredTopItemId: "tail-0",
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: sparseTail.count,
            pageSize: 60,
            disableWindowing: false,
            revealPrependedPrefix: true
        )
        #expect(resolvedSparse.hiddenPrefixCount == 0)
        #expect(resolvedSparse.nextAnchoredTopItemId == "old-0")
        #expect(!resolvedSparse.didBackfillHistoryPrepend)

        // Case 2: Medium tail (>= 10 items) + 20 prepended server items must NOT hide them behind hiddenPrefixCount.
        let mediumTail = (0..<18).map { "tail-\($0)" }
        let prepended20 = (0..<20).map { "old-\($0)" }
        let resolvedMedium = ChatTailWindowPolicy.resolve(
            itemIds: prepended20 + mediumTail,
            anchoredTopItemId: "tail-0",
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: mediumTail.count,
            pageSize: 60,
            disableWindowing: false,
            revealPrependedPrefix: true
        )
        #expect(resolvedMedium.hiddenPrefixCount == 0)
        #expect(resolvedMedium.nextAnchoredTopItemId == "old-0")
        #expect(!resolvedMedium.didBackfillHistoryPrepend)

        // Case 3: Large full-history fallback (150 prepended items) bounds immediate reveal to pageSize (60).
        let prepended150 = (0..<150).map { "old-\($0)" }
        let resolvedLarge = ChatTailWindowPolicy.resolve(
            itemIds: prepended150 + mediumTail,
            anchoredTopItemId: "tail-0",
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: mediumTail.count,
            pageSize: 60,
            disableWindowing: false,
            revealPrependedPrefix: true
        )
        #expect(resolvedLarge.hiddenPrefixCount == 90)
        #expect(resolvedLarge.nextAnchoredTopItemId == "old-90")
        #expect(!resolvedLarge.didBackfillHistoryPrepend)
    }

    @Test
    func autoLoadEarlierServerHistoryPolicyGuardsPinnedBottomBusyAndFailureLoop() {
        #expect(ChatEarlierServerHistoryAutoLoadPolicy.preloadThreshold(viewportHeight: 800) == 520)
        #expect(ChatEarlierServerHistoryAutoLoadPolicy.preloadThreshold(viewportHeight: 300) == 320)

        // Approaching top while scrolled away from bottom triggers preload.
        #expect(
            ChatEarlierServerHistoryAutoLoadPolicy.shouldAutoLoad(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isAutoScrollPinnedToBottom: false,
                isPullingPastTopEdge: false,
                isWithinPreloadThreshold: true,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isSettlingAutoScroll: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                failedBeforeStepIndex: nil
            )
        )

        // Pinned at bottom on initial open must NOT auto-load unless user actively pulls past top edge.
        #expect(
            !ChatEarlierServerHistoryAutoLoadPolicy.shouldAutoLoad(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isAutoScrollPinnedToBottom: true,
                isPullingPastTopEdge: false,
                isWithinPreloadThreshold: true,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isSettlingAutoScroll: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                failedBeforeStepIndex: nil
            )
        )
        #expect(
            ChatEarlierServerHistoryAutoLoadPolicy.shouldAutoLoad(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isAutoScrollPinnedToBottom: true,
                isPullingPastTopEdge: true,
                isWithinPreloadThreshold: true,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isSettlingAutoScroll: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                failedBeforeStepIndex: nil
            )
        )

        // Failed at the same firstStepIndex pauses auto-load until manual retry or prefix advance.
        #expect(
            !ChatEarlierServerHistoryAutoLoadPolicy.shouldAutoLoad(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isAutoScrollPinnedToBottom: false,
                isPullingPastTopEdge: false,
                isWithinPreloadThreshold: true,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isSettlingAutoScroll: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                failedBeforeStepIndex: 252
            )
        )

        // Local hidden prefix must expand before fetching another server page.
        #expect(
            !ChatEarlierServerHistoryAutoLoadPolicy.shouldAutoLoad(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 12,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isAutoScrollPinnedToBottom: false,
                isPullingPastTopEdge: false,
                isWithinPreloadThreshold: true,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isSettlingAutoScroll: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                failedBeforeStepIndex: nil
            )
        )
    }

    @Test
    @MainActor
    func loadFullHistoryForCascadeRecordsFailureForRetryAndClearsOnSuccessfulRetry() async {
        let host = RemoteHostInstance(
            instanceId: "host-retry-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-retry-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-tail-retry-1"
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
        engine.earlierPageHandler = { _, _, _ in
            throw AntigravityRPCError.httpError(statusCode: 504, body: "Temporary relay timeout")
        }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.recordSwiftTransportLatencySample(latencyMs: 80)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Retry Chat",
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

        // First attempt fails -> records retryable failure scoped to step 252 without spamming stepLoadErrorText.
        store.loadFullHistoryForCascade(cid)
        await store.earlierHistoryPageTask?.value
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid]?.beforeStepIndex == 252)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
        #expect(!store.isLoadingSteps)
        #expect(store.stepLoadErrorText == nil)

        // An empty successful response must not suppress the next tap during the cache TTL.
        engine.earlierPageHandler = { _, _, _ in [] }
        store.loadFullHistoryForCascade(cid)
        await store.earlierHistoryPageTask?.value
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid]?.beforeStepIndex == 252)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 252)

        // The next tap can prepend steps 132..251 immediately (EXCELLENT_WIFI historyPageSteps = 120).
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
        store.loadFullHistoryForCascade(cid)
        await store.earlierHistoryPageTask?.value
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 132)
    }

    @Test
    func idlePreloadPolicyGuardsStreamingLowPowerCloudAndAlreadyPreloaded() {
        #expect(
            ChatEarlierServerHistoryAutoLoadPolicy.shouldIdlePreload(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isCascadeStreaming: false,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                isLowPowerMode: false,
                isVerificationMode: false,
                isCloudSession: false,
                hasAlreadyIdlePreloaded: false,
                failedBeforeStepIndex: nil
            )
        )

        // Streaming chat -> defer idle preload so it never competes with active turn.
        #expect(
            !ChatEarlierServerHistoryAutoLoadPolicy.shouldIdlePreload(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isCascadeStreaming: true,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                isLowPowerMode: false,
                isVerificationMode: false,
                isCloudSession: false,
                hasAlreadyIdlePreloaded: false,
                failedBeforeStepIndex: nil
            )
        )

        // Low Power Mode or already preloaded once -> skip.
        #expect(
            !ChatEarlierServerHistoryAutoLoadPolicy.shouldIdlePreload(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isCascadeStreaming: false,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                isLowPowerMode: true,
                isVerificationMode: false,
                isCloudSession: false,
                hasAlreadyIdlePreloaded: false,
                failedBeforeStepIndex: nil
            )
        )
        #expect(
            !ChatEarlierServerHistoryAutoLoadPolicy.shouldIdlePreload(
                hasSettledInitialScroll: true,
                hiddenPrefixCount: 0,
                hasUnloadedServerHistoryPrefix: true,
                firstStepIndex: 252,
                isCascadeStreaming: false,
                isLoadingSteps: false,
                isLoadingEarlierServerHistory: false,
                isLoadingOlderMessages: false,
                isPullRefreshing: false,
                isAwaitingHistoricalPrefix: false,
                isNetworkReachable: true,
                isLowPowerMode: false,
                isVerificationMode: false,
                isCloudSession: false,
                hasAlreadyIdlePreloaded: true,
                failedBeforeStepIndex: nil
            )
        )
    }

    @Test
    @MainActor
    func silentBackgroundPreloadDoesNotFlashLoadingOrRecordFailurePill() async {
        let host = RemoteHostInstance(
            instanceId: "host-silent-preload-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-silent-preload-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cascade-silent-preload-1"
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
        engine.earlierPageHandler = { _, _, _ in
            throw AntigravityRPCError.httpError(statusCode: 504, body: "Transient timeout")
        }

        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.recordSwiftTransportLatencySample(latencyMs: 80)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Silent Preload Chat",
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

        // Transient failure during silent preload must not flash `isLoadingSteps` or record a red retry pill.
        store.loadFullHistoryForCascade(cid, silentBackgroundPreload: true)
        #expect(!store.isLoadingSteps)
        await store.speculativeHistoryPrefetchTask?.value
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        #expect(!store.isLoadingSteps)

        // Successful silent preload buffers steps 132..251 without flashing `isLoadingSteps`.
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
        store.loadFullHistoryForCascade(cid, silentBackgroundPreload: true)
        #expect(!store.isLoadingSteps)
        await store.speculativeHistoryPrefetchTask?.value
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 132)
    }

    @Test
    @MainActor
    func cloudSyncFailureStillHandsOffToNativeLiveChatStreamAndPreservesOptimisticWindow() async {
        #expect(AntigravitySessionStore.optimisticSendWindow(isCloud: true) == 150)
        #expect(AntigravitySessionStore.optimisticSendWindow(isCloud: false) == 90)

        let host = RemoteHostInstance(
            instanceId: "host-cloud-handoff-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-cloud-handoff-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        engine.supportsNativeLiveChatStreamFlag = true
        engine.syncStepsHandler = { _ in
            throw AntigravityRPCError.httpError(statusCode: 504, body: "Transient cloud relay timeout")
        }

        let cid = "cloud-cascade-handoff-1"
        let store = AntigravitySessionStore(
            activeHost: host,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isCloudOnline = true
        store.knownCloudCascadeIds.insert(cid)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Cloud Chat",
                projectSlug: "demo",
                workspaceUri: "cloud://demo",
                status: .inProgress,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: true
            )
        ]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.optimisticActiveUntilByCascadeId[cid] = Date().addingTimeInterval(
            AntigravitySessionStore.optimisticSendWindow(isCloud: true)
        )

        store.syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: false, bypassIdleCache: true)
        await store.stepPollingTask?.value

        #expect(engine.startedLiveStreamIds.contains(cid))
    }

    @Test("Large stale cache gap adopts clean tail slice without middle hole while contiguous and live sparse updates still stitch")
    func staleCacheLargeGapAdoptsCleanTailSliceWithoutMiddleHole() {
        let cid = "cas-stale-gap-tail-1"
        let stalePrefix = (0..<16).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: idx == 0 ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx == 0 ? "initial prompt" : nil,
                plannerResponse: idx == 0 ? nil : PlannerResponsePayload(response: "step \(idx)")
            )
        }
        let freshTail = (272..<320).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "tail step \(idx)")
            )
        }

        // 1. Disjoint fresh tail snapshot must replace stale 0..15 cleanly (no 16..271 hole!)
        let confirmedMerged = AntigravitySessionStore.mergeConfirmedServerPrefix(
            existingConfirmed: stalePrefix,
            incoming: freshTail
        )
        #expect(confirmedMerged.first?.stepIndex == 272)
        #expect(confirmedMerged.count == freshTail.count)

        let incomingMerged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: stalePrefix,
            incoming: freshTail,
            isSnapshotComplete: true
        )
        #expect(incomingMerged.first?.stepIndex == 272)
        #expect(incomingMerged.count == freshTail.count)

        // 2. Contiguous/overlapping suffix still stitches seamlessly
        let contiguousSuffix = (14..<25).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "step \(idx)")
            )
        }
        let stitched = AntigravitySessionStore.mergeConfirmedServerPrefix(
            existingConfirmed: stalePrefix,
            incoming: contiguousSuffix
        )
        #expect(stitched.first?.stepIndex == 0)
        #expect(stitched.last?.stepIndex == 24)
        #expect(stitched.count == 25)

        // 3. Sparse incomplete live stream frame still preserves cached prefix
        let sparseFrame = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 20,
                type: .plannerResponse,
                status: .inProgress,
                plannerResponse: PlannerResponsePayload(response: "streaming")
            )
        ]
        let liveMerged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: stalePrefix,
            incoming: sparseFrame,
            isSnapshotComplete: false
        )
        #expect(liveMerged.first?.stepIndex == 0)
        #expect(liveMerged.last?.stepIndex == 20)
    }

    @Test("Disjoint tailPage / contiguous liveDelta with isSnapshotComplete=false adopts clean tail and self-heals poisoned disk cache")
    func disjointTailPageAndContiguousLiveDeltaAdoptCleanTailAndSelfHealPoisonedDiskCache() async throws {
        let cid = "cas-disjoint-tail-self-heal-1"
        let stalePrefix = (0..<16).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: idx == 0 ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx == 0 ? "initial prompt" : nil,
                plannerResponse: idx == 0 ? nil : PlannerResponsePayload(response: "old reply \(idx)")
            )
        }
        let freshTail = (272..<320).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .runCommand,
                status: idx == 319 ? .inProgress : .done,
                runCommand: RunCommandPayload(commandId: "cmd-\(idx)", commandLine: "echo \(idx)", cwd: "/Users/dev/demo")
            )
        }

        // 1. syncStepsForCascade passes source: .tailPage, isSnapshotComplete: false — must NOT stitch a [16, 272) hole!
        let syncMerged = AntigravitySessionStore.mergeConfirmedServerPrefix(
            existingConfirmed: stalePrefix,
            incoming: freshTail,
            source: .tailPage,
            isSnapshotComplete: false
        )
        #expect(syncMerged.first?.stepIndex == 272)
        #expect(syncMerged.last?.stepIndex == 319)
        #expect(syncMerged.count == freshTail.count)
        #expect(StepWindowMetrics.needsProcessOnlyInitialBackfill(syncMerged))

        // 2. Preload path (MessageEchoReconciler.mergeServerSteps) with .tailPage / contiguous .streamDelta & isSnapshotComplete: false
        let preloadMerged = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed: stalePrefix,
            incomingSteps: freshTail,
            source: .tailPage,
            isSnapshotComplete: false
        ).steps
        #expect(preloadMerged.first?.stepIndex == 272)
        #expect(preloadMerged.count == freshTail.count)

        let streamMerged = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed: stalePrefix,
            incomingSteps: freshTail,
            source: .streamDelta,
            isSnapshotComplete: false
        ).steps
        #expect(streamMerged.first?.stepIndex == 272)
        #expect(streamMerged.count == freshTail.count)

        // 3. applyKmpLiveChatUpdate (.liveDelta, isSnapshotComplete: false) with contiguous disjoint tail adopts clean tail
        let livePolicyMerged = StepHistoryMergePolicy.merge(
            existing: stalePrefix,
            incoming: freshTail,
            semantics: .liveDelta(totalLengthHint: 320, isSnapshotComplete: false)
        )
        #expect(livePolicyMerged.steps.first?.stepIndex == 272)
        #expect(livePolicyMerged.steps.count == freshTail.count)
        #expect(livePolicyMerged.missingGaps.isEmpty)

        // 4. Legacy poisoned disk JSON ([0..15, 272..319, queued 320]) self-heals on loadProjectedSteps
        let tmpDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-self-heal-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tmpDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tmpDir) }

        let queued = CascadeStep(
            cascadeId: cid,
            stepIndex: 320,
            type: .userInput,
            status: .pending,
            userInput: "Queued follow-up",
            isQueuedInOutbox: true
        )
        let poisoned = stalePrefix + freshTail + [queued]
        let projectionsDir = tmpDir.appendingPathComponent("AntigravityProjections", isDirectory: true)
        try FileManager.default.createDirectory(at: projectionsDir, withIntermediateDirectories: true)
        let fileURL = projectionsDir.appendingPathComponent("steps_\(cid).json")
        let encoded = try JSONEncoder().encode(poisoned)
        try encoded.write(to: fileURL, options: .atomic)

        let diskStore = LocalProjectionStore(storageDirectory: tmpDir)
        let loaded = await diskStore.loadProjectedSteps(cascadeId: cid)
        #expect(loaded.first?.stepIndex == 272)
        #expect(loaded.last?.stepIndex == 320)
        #expect(loaded.count == freshTail.count + 1)
        #expect(loaded.last?.isQueuedInOutbox == true)
    }

    @Test("Settled idle large local Cloud Relay chat defers 18MB StreamAgentStateUpdates until active")
    @MainActor
    func idleLargeRelayLiveStreamDeferralRespectsActivityAndSummaryStreamHealth() {
        let host = RemoteHostInstance(
            instanceId: "demo-relay-host-01",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-relay-host-01")!,
            isOnline: true
        )
        let cid = "cas-idle-mega-300"
        let idleSummary = CascadeSummary(
            cascadeId: cid,
            title: "Long Idle Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo-repo",
            status: .done,
            stepCount: 300,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000)
        )
        let tailSteps = (280..<300).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [idleSummary],
            activeCascadeId: cid,
            stepsByCascadeId: [cid: tailSteps],
            createInitialRPCClient: false
        )
        // Without a healthy summary stream, live stream must NOT be deferred.
        #expect(!store.shouldDeferIdleLargeRelayLiveStream(cascadeId: cid, summary: idleSummary, isCloud: false))

        // With healthy summary stream + settled idle 300-step local chat, defer opening StreamAgentStateUpdates.
        store.localSummaryStreamTasks["demo-relay-host-01"] = Task { try? await Task.sleep(nanoseconds: 60_000_000_000) }
        store.hasReceivedLocalStreamEvent = true
        defer { store.cancelAllSummaryStreams() }
        #expect(store.shouldDeferIdleLargeRelayLiveStream(cascadeId: cid, summary: idleSummary, isCloud: false))

        // Active status or unseen newer server steps immediately disable deferral.
        var activeSummary = idleSummary
        activeSummary.status = .inProgress
        #expect(!store.shouldDeferIdleLargeRelayLiveStream(cascadeId: cid, summary: activeSummary, isCloud: false))

        var advancedSummary = idleSummary
        advancedSummary.stepCount = 305
        #expect(!store.shouldDeferIdleLargeRelayLiveStream(cascadeId: cid, summary: advancedSummary, isCloud: false))

        // Cloud chats and small chats (<200 steps) never defer.
        #expect(!store.shouldDeferIdleLargeRelayLiveStream(cascadeId: cid, summary: idleSummary, isCloud: true))
        var smallSummary = idleSummary
        smallSummary.stepCount = 40
        store.stepsByCascadeId[cid] = Array(tailSteps.prefix(5)).enumerated().map { i, s in
            var copy = s
            copy.stepIndex = i
            return copy
        }
        #expect(!store.shouldDeferIdleLargeRelayLiveStream(cascadeId: cid, summary: smallSummary, isCloud: false))
    }

    private static let smallIdleChatId = "11111111-1111-4111-8111-0000000000a1"
    private static let largeIdleChatId = "11111111-1111-4111-8111-0000000000b2"

    /// A relay store with two fully cached idle chats. The large one leaves its live stream off.
    @MainActor
    private func makeStoreWithCachedIdleChats(engine: PagedHistoryMockKmpEngine) -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: "demo-relay-host-02",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-relay-host-02")!,
            isOnline: true
        )
        engine.supportsNativeLiveChatStreamFlag = true
        engine.isSummaryStreamHealthyFlag = true
        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isVerificationMode = false
        store.kmpSummaryStreamTask = Task { try? await Task.sleep(nanoseconds: 60_000_000_000) }
        let stepCounts = [Self.smallIdleChatId: 4, Self.largeIdleChatId: 300]
        store.summaries = [Self.smallIdleChatId, Self.largeIdleChatId].map { cid in
            CascadeSummary(
                cascadeId: cid,
                title: "Idle chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo-repo",
                status: .done,
                stepCount: stepCounts[cid] ?? 0,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_000),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        }
        for (cid, count) in stepCounts {
            let steps = (0..<count).map { idx in
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
                )
            }
            store.stepsByCascadeId[cid] = steps
            store.confirmedServerStepsByCascadeId[cid] = steps
        }
        return store
    }

    @Test("Opening a cached idle chat tells the shared code, also when its live stream stays off")
    @MainActor
    func openingCachedIdleChatReportsItWithoutALiveStream() async {
        let engine = PagedHistoryMockKmpEngine()
        let store = makeStoreWithCachedIdleChats(engine: engine)
        defer { store.kmpSummaryStreamTask?.cancel() }

        store.selectCascade(Self.smallIdleChatId)
        await store.stepPollingTask?.value
        #expect(engine.startedLiveStreamIds == [Self.smallIdleChatId])

        store.selectCascade(Self.largeIdleChatId)
        await store.stepPollingTask?.value
        #expect(engine.startedLiveStreamIds == [Self.smallIdleChatId])
        #expect(await engine.recorder.syncStepsCalls.isEmpty)
        #expect(engine.openedChatIds == [Self.smallIdleChatId, Self.largeIdleChatId])
    }

    @Test("The sync of a chat the user has left does not start its live stream")
    @MainActor
    func supersededSyncLeavesTheLiveStreamAlone() async {
        let engine = PagedHistoryMockKmpEngine()
        let store = makeStoreWithCachedIdleChats(engine: engine)
        defer { store.kmpSummaryStreamTask?.cancel() }

        // The first sync has not run yet when the second chat opens.
        store.selectCascade(Self.smallIdleChatId)
        let supersededSync = store.stepPollingTask
        store.selectCascade(Self.largeIdleChatId)
        await supersededSync?.value
        await store.stepPollingTask?.value

        #expect(engine.startedLiveStreamIds.isEmpty)
        #expect(engine.openedChatIds.last == Self.largeIdleChatId)
    }

    @Test("P0 absolute server stepIndex, disjoint intervals, and negative/bounded StreamAgentStateUpdates request bounds")
    func boundedPagingModelsAndStreamBoundsParity() {
        let cid = "cas-swift-p0-3701"
        let tailSteps = (3601..<3701).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: idx == 3651 ? .inProgress : .done,
                plannerResponse: PlannerResponsePayload(response: "Step #\(idx)")
            )
        }
        // Array position is 50, server absolute stepIndex is 3651.
        #expect(CascadeStep.earliestNonTerminalStepIndex(in: tailSteps) == 50)
        #expect(CascadeStep.earliestNonTerminalServerStepIndex(in: tailSteps) == 3651)

        // Disjoint intervals [3500, 3574) + [3651, 3701)
        let prefixSteps = (3500..<3574).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
        }
        let disjoint = prefixSteps + (3651..<3701).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
        }
        let covered = CascadeStep.coveredStepIntervals(in: disjoint)
        #expect(covered == [CascadeStep.StepInterval(startIndex: 3500, endIndexExclusive: 3574), CascadeStep.StepInterval(startIndex: 3651, endIndexExclusive: 3701)])
        let nextPage1 = CascadeStep.nextMissingRangeBefore(in: disjoint, beforeStepIndex: 3651, pageSize: 50)
        #expect(nextPage1 == CascadeStep.StepInterval(startIndex: 3601, endIndexExclusive: 3651))
        let nextPage2 = CascadeStep.nextMissingRangeBefore(in: disjoint, beforeStepIndex: 3601, pageSize: 50)
        #expect(nextPage2 == CascadeStep.StepInterval(startIndex: 3574, endIndexExclusive: 3601))
        let cacheHit = CascadeStep.nextMissingRangeBefore(in: disjoint, beforeStepIndex: 3551, pageSize: 50)
        #expect(cacheHit == nil)

        // Negative tail slice (-50) and bounded [start, endExclusive) wire payloads
        let negBody = AntigravityRPCClient.buildAgentStateUpdatesRequestBody(
            cascadeId: cid,
            subscriberId: "sub-1",
            strippedFields: [],
            tailStartIndex: -50
        )
        if case let .object(bounds) = negBody["initialStepsPageBounds"] {
            #expect(bounds["startIndex"] == .int(-50))
            #expect(bounds["endIndexExclusive"] == nil)
        } else {
            Issue.record("Expected initialStepsPageBounds for negative tail slice -50")
        }
        let pageBody = AntigravityRPCClient.buildAgentStateUpdatesRequestBody(
            cascadeId: cid,
            subscriberId: "sub-2",
            strippedFields: [],
            tailStartIndex: 3601,
            tailEndIndexExclusive: 3651
        )
        if case let .object(bounds) = pageBody["initialStepsPageBounds"] {
            #expect(bounds["startIndex"] == .int(3601))
            #expect(bounds["endIndexExclusive"] == .int(3651))
        } else {
            Issue.record("Expected initialStepsPageBounds for bounded page [3601, 3651)")
        }
    }

    @Test("P1 five network quality tiers, byte-budget shrinking, and device resource idle gating")
    @MainActor
    func adaptiveNetworkTiersAndIdleResourceGatingParity() {
        var fakeNow: TimeInterval = 1_000_000.0
        let tracker = AdaptiveNetworkQualityTracker()

        // 1. EXCELLENT_WIFI
        tracker.recordControlRttSample(rttMs: 120)
        let excellent = tracker.classify(isReachable: true, isExpensiveOrCellular: false, isConstrainedLowData: false, now: fakeNow)
        #expect(excellent.tier == .excellentWiFi)
        #expect(excellent.initialWindowSteps == 100)
        #expect(excellent.historyPageSteps == 120)
        #expect(excellent.adjacentPagePrefetchDepth == 2)
        #expect(excellent.completedUnreadPreloadSteps == 30)
        #expect(excellent.allowBackgroundPreload)

        // 2. CELLULAR_5G
        let cell = tracker.classify(isReachable: true, isExpensiveOrCellular: true, isConstrainedLowData: false, now: fakeNow)
        #expect(cell.tier == .cellular5G)
        #expect(cell.initialWindowSteps == 60)
        #expect(cell.historyPageSteps == 60)
        #expect(cell.adjacentPagePrefetchDepth == 1)
        #expect(cell.completedUnreadPreloadSteps == 12)
        #expect(cell.maxPreloadCandidates == 2)

        // 3. NORMAL_WIFI (RTT ~650ms)
        for _ in 0..<6 { tracker.recordControlRttSample(rttMs: 650) }
        let normal = tracker.classify(isReachable: true, isExpensiveOrCellular: false, isConstrainedLowData: false, now: fakeNow)
        #expect(normal.tier == .normalWiFi)
        #expect(normal.initialWindowSteps == 80)
        #expect(normal.historyPageSteps == 90)
        #expect(normal.completedUnreadPreloadSteps == 20)

        // 4. WEAK (Low Data Mode pauses preload)
        let weak = tracker.classify(isReachable: true, isExpensiveOrCellular: false, isConstrainedLowData: true, now: fakeNow)
        #expect(weak.tier == .weak)
        #expect(weak.historyPageSteps == 10)
        #expect(!weak.allowBackgroundPreload)

        // 5. VERY_WEAK (tunnel degraded)
        tracker.recordTunnelDegraded(now: fakeNow)
        let veryWeak = tracker.classify(isReachable: true, isExpensiveOrCellular: false, isConstrainedLowData: false, now: fakeNow)
        #expect(veryWeak.tier == .veryWeak)
        #expect(veryWeak.historyPageSteps == 5)
        #expect(!veryWeak.allowBackgroundPreload)

        // 6. Byte-budget shrinking & rolling 1-minute cap
        fakeNow += 30.0
        for _ in 0..<10 { tracker.recordPayloadBytesPerStep(payloadBytes: 512_000, stepCount: 10) }
        let shrunk = tracker.effectiveStepWindow(requestedSteps: 20, budget: normal, isPreload: true)
        #expect(shrunk >= 5 && shrunk <= 12)
        tracker.recordPreloadBytes(normal.perMinutePreloadMaxBytes, now: fakeNow)
        #expect(!tracker.canAffordPreload(stepCount: 5, budget: normal, now: fakeNow))
        fakeNow += 61.0
        #expect(tracker.canAffordPreload(stepCount: 5, budget: normal, now: fakeNow))

        // 7. Device resource idle gating on AntigravitySessionStore
        let host = RemoteHostInstance(
            instanceId: "demo-host-idle",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-host-idle")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.lowPowerModeOverrideForTesting = false
        store.thermalThrottledOverrideForTesting = false
        #expect(store.isDeviceResourceIdleForPreload())
        // Cold start with 0 RTT samples starts conservatively at NORMAL_WIFI (90),
        // then promotes to EXCELLENT_WIFI (120) once a real fast RTT sample arrives.
        #expect(store.recommendedHistoryPageSize() == 90)
        store.recordSwiftTransportLatencySample(latencyMs: 80)
        #expect(store.recommendedHistoryPageSize() == 120)

        // Target-scoped KMP telemetry must also warm global fallback so target-agnostic callers upgrade.
        let kmpNow = fakeNow
        let kmpTracker = AdaptiveNetworkQualityTracker(clock: { kmpNow })
        kmpTracker.applyLiveKmpTelemetry(
            targetId: "relay-mac-1",
            controlEwmaRttMs: 95,
            controlRttSampleCount: 5,
            ttfbEwmaMs: 180,
            throughputBytesPerSec: 2_000_000,
            timeoutRate: 0.0,
            isTunnelDegraded: false,
            isCircuitOpen: false,
            now: kmpNow
        )
        #expect(kmpTracker.classify(isReachable: true, isExpensiveOrCellular: false, isConstrainedLowData: false, now: kmpNow).tier == .excellentWiFi)

        store.thermalThrottledOverrideForTesting = true
        #expect(!store.isDeviceResourceIdleForPreload())
        store.thermalThrottledOverrideForTesting = false

        store.isMemoryUnderPressure = true
        #expect(!store.isDeviceResourceIdleForPreload())
        store.isMemoryUnderPressure = false

        store.isUiBusyForPreload = true
        #expect(!store.isDeviceResourceIdleForPreload())
        store.isUiBusyForPreload = false

        store.loadingEarlierHistoryCascadeId = "cas-history-active"
        #expect(!store.isDeviceResourceIdleForPreload())
        store.loadingEarlierHistoryCascadeId = nil

        store.markColdStartSettling(durationSeconds: 10.0)
        #expect(!store.isDeviceResourceIdleForPreload())
        store.coldStartSettlingUntil = Date.distantPast
        #expect(store.isDeviceResourceIdleForPreload())

        // Cellular & Low Data shrink recommendedHistoryPageSize dynamically
        store.isNetworkExpensive = true
        store.isNetworkConstrained = false
        #expect(store.recommendedHistoryPageSize() == 60)
        store.isNetworkConstrained = true
        #expect(store.recommendedHistoryPageSize() == 10)
    }

    @Test("Bounded RPC range validator rejects server-ignored unbounded dumps and clips valid overlapping slices")
    func boundedHistoryRangeValidationRejectsIgnoredRange() throws {
        let cid = "cas-range-validate"
        // 1. Server ignored [3601, 3651) and dumped 0..<3701 -> MUST fail clearly with 501
        let dumpedAll = (0..<400).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
        }
        #expect(throws: AntigravityRPCError.self) {
            _ = try AntigravityRPCClient.validateAndSliceBoundedHistoryPage(
                dumpedAll,
                requestedStart: 3601,
                requestedEndExclusive: 3651
            )
        }

        // 2. Server returned disjoint range [0, 50) when [3601, 3651) was requested -> MUST fail with 501
        let disjoint = (0..<50).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
        }
        #expect(throws: AntigravityRPCError.self) {
            _ = try AntigravityRPCClient.validateAndSliceBoundedHistoryPage(
                disjoint,
                requestedStart: 3601,
                requestedEndExclusive: 3651
            )
        }

        // 3. Valid slightly wider response [3595, 3660) -> clipped strictly to [3601, 3651)
        let overlapping = (3595..<3660).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
        }
        let clipped = try AntigravityRPCClient.validateAndSliceBoundedHistoryPage(
            overlapping,
            requestedStart: 3601,
            requestedEndExclusive: 3651
        )
        #expect(clipped.count == 50)
        #expect(clipped.first?.stepIndex == 3601)
        #expect(clipped.last?.stepIndex == 3650)

        // 4. Last partial page [0, 35) succeeds cleanly
        let lastPartial = (0..<35).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .plannerResponse, status: .done)
        }
        let clippedPartial = try AntigravityRPCClient.validateAndSliceBoundedHistoryPage(
            lastPartial,
            requestedStart: 0,
            requestedEndExclusive: 35
        )
        #expect(clippedPartial.count == 35)
        #expect(clippedPartial.first?.stepIndex == 0)
    }

    @Test("Speculative prefetch writes to range cache without dumping into visible timeline, then reveals seamlessly with 0 extra RPCs")
    @MainActor
    func speculativePrefetchToRangeCacheAndSeamlessReveal() async {
        let host = RemoteHostInstance(
            instanceId: "host-range-cache-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-range-cache-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cas-3701-cache"
        let tailSteps = (3651..<3701).map { idx in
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
            return (start..<beforeIdx).map { idx in
                CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                    plannerResponse: PlannerResponsePayload(response: "Cached #\(idx)")
                )
            }
        }

        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "3701 Step Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 3701,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps

        // 1. Speculative scroll prefetch -> writes ONLY to range cache (stepsByCascadeId remains 3651..<3701)
        let prefetchTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .scrollProgress,
            beforeStepIndex: 3651,
            pageSize: 50,
            applyToVisibleTimeline: false
        )
        await prefetchTask?.value
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 3651)
        #expect(store.bufferedCachedStepsAboveLoaded(for: cid) == 50)
        #expect(store.cachedContiguousFloorBefore(cascadeId: cid, beforeStepIndex: 3651) == 3601)
        #expect(!store.isLoadingSteps)

        // 2. Cache hole test: inject disjoint [3500, 3550) into cache -> contiguous floor MUST stop at 3601 (first gap!)
        for idx in 3500..<3550 {
            store.prefetchedHistoryStepsByCascadeId[cid, default: [:]][idx] = CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done
            )
        }
        #expect(store.cachedContiguousFloorBefore(cascadeId: cid, beforeStepIndex: 3651) == 3601)

        // 3. Explicit top reach adopts local range cache with ZERO additional network calls!
        let revealTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        await revealTask?.value
        let calls = await engine.recorder.loadEarlierCalls
        #expect(calls.count == 1)
        #expect(calls.first?.beforeStepIndex == 3651)
        #expect(calls.first?.pageSize == 50)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 3601)
        #expect(store.historyPagingEngine.instrumentation.snapshot().remotePrefetchHitCount == 1)
    }

    @Test("Three explicit loads: timeout, empty page, then bounded recovery on the same cursor")
    @MainActor
    func threeLoadsRetryWithoutLosingTailOrHidingDiagnostic() async {
        let host = RemoteHostInstance(instanceId: "sample-private-host", hostname: "Demo",
            channel: .cloudRelay, endpointURL: URL(string: "https://example.org")!, isOnline: true)
        let engine = PagedHistoryMockKmpEngine()
        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        let trace = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: trace) }
        store.refreshJournal = DrawerRefreshJournal(file: trace)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        let cid = "sample-private-cascade"
        let tail = [CascadeStep(cascadeId: cid, stepIndex: 3700, type: .plannerResponse, status: .done)]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = tail
        store.confirmedServerStepsByCascadeId[cid] = tail
        func load() async {
            let task = store.requestEarlierHistoryPage(cascadeId: cid, triggerSource: .explicitTopOrRetry,
                                                       beforeStepIndex: 3700, pageSize: 5)
            await task?.value
        }
        engine.earlierPageHandler = { _, _, _ in
            throw AntigravityRPCError.httpError(statusCode: 504, body: "private-payload")
        }
        await load()
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] != nil)
        engine.earlierPageHandler = { _, _, _ in [] }
        await load()
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] != nil)
        engine.earlierPageHandler = { cid, before, count in
            ((before-count)..<before).map { CascadeStep(cascadeId: cid, stepIndex: $0, type: .plannerResponse, status: .done) }
        }
        await load()
        let calls = await engine.recorder.loadEarlierCalls
        #expect(calls.count == 3)
        #expect(calls.allSatisfy { $0.beforeStepIndex == 3700 && $0.pageSize == 5 })
        #expect(store.stepsByCascadeId[cid]?.map(\.stepIndex) == Array(3695...3700))
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        let report = store.refreshJournal.recentHistory() ?? ""
        #expect(report.contains("failed=rpc-504"))
        #expect(report.contains("rows=0"))
        #expect(report.contains("merge first=3695"))
        #expect(!report.contains("private"))
        await store.refreshJournal.drain()
    }

    @Test("Concurrent idle + scroll + explicit requests coalesce into a single RPC and discard stale responses after revert")
    @MainActor
    func concurrentTriggersCoalesceAndRevertInvalidatesStaleResponse() async {
        let host = RemoteHostInstance(
            instanceId: "host-coalesce-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-coalesce-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cas-coalesce-1"
        let tailSteps = (3651..<3701).map { idx in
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
            Thread.sleep(forTimeInterval: 0.05)
            let start = max(0, beforeIdx - pageSize)
            return (start..<beforeIdx).map { idx in
                CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .plannerResponse,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                    plannerResponse: PlannerResponsePayload(response: "Coalesced #\(idx)")
                )
            }
        }

        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Coalesce Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 3701,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps

        // Launch post-entry idle prefetch, scroll prefetch, and explicit top load concurrently for [3601, 3651)
        let tIdle = store.requestEarlierHistoryPage(cascadeId: cid, triggerSource: .postEntryIdle, beforeStepIndex: 3651, pageSize: 50, applyToVisibleTimeline: false)
        let tScroll = store.requestEarlierHistoryPage(cascadeId: cid, triggerSource: .scrollProgress, beforeStepIndex: 3651, pageSize: 50, applyToVisibleTimeline: false)
        let tExplicit = store.requestEarlierHistoryPage(cascadeId: cid, triggerSource: .explicitTopOrRetry, beforeStepIndex: 3651, pageSize: 50, applyToVisibleTimeline: true)

        await tIdle?.value
        await tScroll?.value
        await tExplicit?.value

        let calls = await engine.recorder.loadEarlierCalls
        #expect(calls.count == 1)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 3601)

        // Now launch a next-page fetch [3551, 3601) and immediately invalidate dataVersion (simulating revert/rollback)
        let tStale = store.requestEarlierHistoryPage(cascadeId: cid, triggerSource: .explicitTopOrRetry, beforeStepIndex: 3601, pageSize: 50, applyToVisibleTimeline: true)
        store.invalidateHistoryPagingDataVersion(for: cid, reason: "test-revert")
        await tStale?.value

        // Stale response MUST NOT overwrite or prepend into stepsByCascadeId after invalidation
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 3601)
    }

    @Test("Merged KMP engine return containing cached [0..50) + [3601..3701) succeeds without false HTTP 501")
    @MainActor
    func mergedKmpEngineResponseWithStepZeroSucceedsWithoutFalse501() async {
        let host = RemoteHostInstance(
            instanceId: "host-kmp-merged-1",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-kmp-merged-1")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cas-kmp-merged-3701"
        let tailSteps = (3651..<3701).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                plannerResponse: PlannerResponsePayload(response: "Tail #\(idx)")
            )
        }
        // KMP returns merged cache: previously cached [0..<80) + newly fetched [3601..<3651) + tail [3651..<3701) (total 180 > 150, starting at 0!)
        engine.earlierPageHandler = { cascadeId, _, _ in
            let cachedPrefix = (0..<80).map { idx in
                CascadeStep(cascadeId: cascadeId, stepIndex: idx, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Early #\(idx)"))
            }
            let tailWithNewPage = (3601..<3701).map { idx in
                CascadeStep(cascadeId: cascadeId, stepIndex: idx, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Page #\(idx)"))
            }
            return cachedPrefix + tailWithNewPage
        }

        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Merged KMP Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 3701,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = tailSteps
        store.confirmedServerStepsByCascadeId[cid] = tailSteps

        let task = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 3651,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        await task?.value

        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 3601)
        #expect(store.stepsByCascadeId[cid]?.count == 100)
    }

    @Test("Unknown summary.stepCount == 0 passes knownStepCount == 0 (never fabricated from coveredStepExtent) and refuses legacy fallback")
    @MainActor
    func unknownSummaryStepCountDoesNotFabricateKnownTotalOrAllowLegacyFallback() async {
        let host = RemoteHostInstance(
            instanceId: "host-unknown-total-1",
            hostname: "Demo Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18999")!,
            isOnline: true
        )
        let engine = PagedHistoryMockKmpEngine()
        let cid = "cas-unknown-total-1"
        // Sparse/non-tail slice [100..<150) while summary.stepCount == 0 (unknown total)
        let sliceSteps = (100..<150).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                plannerResponse: PlannerResponsePayload(response: "Slice #\(idx)")
            )
        }
        engine.earlierPageHandler = { cascadeId, beforeIdx, pageSize in
            let start = max(0, beforeIdx - pageSize)
            return (start..<beforeIdx).map { idx in
                CascadeStep(cascadeId: cascadeId, stepIndex: idx, type: .plannerResponse, status: .done)
            }
        }

        let store = AntigravitySessionStore(activeHost: host, kmpEngine: engine, createInitialRPCClient: false)
        store.isVerificationMode = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Unknown Total Chat",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 0,
                updatedAt: Date(timeIntervalSince1970: 1_750_000_500),
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = sliceSteps
        store.confirmedServerStepsByCascadeId[cid] = sliceSteps

        let task = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 100,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        await task?.value

        let calls = await engine.recorder.loadEarlierCalls
        #expect(calls.count == 1)
        #expect(calls.first?.knownStepCount == 0)

        // Verify fallback RPC client with negative-cached StreamAgentStateUpdates refuses legacy fallback when knownStepCount == 0
        await Self.verifyUnknownTotalRefusesLegacyFallback(host: host, cascadeId: cid)
    }

    private nonisolated static func verifyUnknownTotalRefusesLegacyFallback(
        host: RemoteHostInstance,
        cascadeId: String
    ) async {
        let rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf"
        )
        await rpcClient.mutateCapabilityProfile(for: nil) { profile in
            profile.recordMethodUnsupported("StreamAgentStateUpdates")
        }
        do {
            _ = try await rpcClient.fetchBoundedHistoryPage(
                cascadeId: cascadeId,
                startIndex: 50,
                endIndexExclusive: 100,
                knownStepCount: 0,
                isCloud: false
            )
            Issue.record("Expected HTTP 501 refusing legacy fallback when knownStepCount == 0")
        } catch let AntigravityRPCError.httpError(statusCode, _) {
            #expect(statusCode == 501)
        } catch {
            Issue.record("Unexpected error type: \(error)")
        }
    }

    @Test("setHistoryPaginationTopState skips observation invalidation for non-visual bookkeeping changes")
    @MainActor
    func setHistoryPaginationTopStateSkipsObservationForNonVisualBookkeeping() {
        let host = RemoteHostInstance(
            instanceId: "demo-host-obs",
            hostname: "Demo",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.org")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        let cid = "cas-top-state-obs"

        final class FlagBox: @unchecked Sendable { var value = false }

        let nonVisualNotified = FlagBox()
        withObservationTracking {
            _ = store.historyPaginationTopState(for: cid)
        } onChange: {
            nonVisualNotified.value = true
        }

        let bookkeepingOnly = HistoryPaginationTopState(
            phase: .idle,
            isAtTopBoundary: true,
            isSilentPrefetchInFlight: true,
            isLocalExpandPending: true,
            localExpandStartedAtMonotonicMs: 12_345
        )
        store.setHistoryPaginationTopState(bookkeepingOnly, for: cid)
        #expect(!nonVisualNotified.value)
        #expect(store.historyPaginationTopState(for: cid) == bookkeepingOnly)

        let visualNotified = FlagBox()
        withObservationTracking {
            _ = store.historyPaginationTopState(for: cid)
        } onChange: {
            visualNotified.value = true
        }

        let delayedLoading = HistoryPaginationTopState(
            phase: .loadingLocalDelayed,
            isAtTopBoundary: true,
            isLocalExpandPending: true,
            localExpandStartedAtMonotonicMs: 12_345
        )
        store.setHistoryPaginationTopState(delayedLoading, for: cid)
        #expect(visualNotified.value)
        #expect(store.historyPaginationTopState(for: cid).phase == HistoryPaginationPhase.loadingLocalDelayed)

        let clearNotified = FlagBox()
        withObservationTracking {
            _ = store.historyPaginationTopState(for: cid)
        } onChange: {
            clearNotified.value = true
        }
        store.setHistoryPaginationTopState(.idle, for: cid)
        #expect(clearNotified.value)
        #expect(store.historyPaginationTopState(for: cid) == .idle)
    }

    @Test("syncSubagentWaitingStepsFromSummaries fast-paths empty waiting lists and tracks active waiting steps")
    @MainActor
    func syncSubagentWaitingStepsFastPathAndParity() {
        let host = RemoteHostInstance(
            instanceId: "demo-host-subagent",
            hostname: "Demo",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.org")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        let cid = "cas-subagent-fastpath"
        let emptySummary = CascadeSummary(
            cascadeId: cid,
            title: "Demo Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .inProgress,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000)
        )
        store.syncSubagentWaitingStepsFromSummaries([emptySummary])
        #expect(store.pendingSubagentWaitingStepsByCascadeId[cid] == nil)

        let waitingStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 3,
            type: .runCommand,
            status: .waiting,
            requestedInteraction: RequestedInteraction(kind: .runCommand)
        )
        var summaryWithWait = emptySummary
        summaryWithWait.pendingWaitingSteps = [waitingStep]
        store.syncSubagentWaitingStepsFromSummaries([summaryWithWait])
        #expect(store.pendingSubagentWaitingStepsByCascadeId[cid]?.count == 1)

        var doneSummary = emptySummary
        doneSummary.status = .done
        doneSummary.pendingWaitingSteps = []
        store.syncSubagentWaitingStepsFromSummaries([doneSummary])
        #expect(store.pendingSubagentWaitingStepsByCascadeId[cid] == nil)
    }

    @Test("AntigravityMarkdownParser prewarmCache and inline embed fast-path preserve case-insensitive tags")
    func markdownParserPrewarmAndInlineEmbedParity() {
        let cid = "cas-md-prewarm"
        let steps: [CascadeStep] = (0..<80).flatMap { round -> [CascadeStep] in
            let base = round * 2
            return [
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: base,
                    type: .userInput,
                    status: .done,
                    userInput: "Round \(round) plain prompt without angle brackets"
                ),
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: base + 1,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(
                        response: "Updated `RichMarkdownInlineBlockView` and `ChatTimelineViewController` in round \(round)."
                    )
                )
            ]
        }
        AntigravityMarkdownParser.prewarmCache(for: steps, maxSteps: 128)

        let plainBlocks = AntigravityMarkdownParser.parse("Updated `RichMarkdownInlineBlockView` and `ChatTimelineViewController` in round 79.")
        #expect(plainBlocks.count == 1)

        let embedBlocks = AntigravityMarkdownParser.parse(
            "Before text\n<AGENT-EMBED src=\"file:///Users/dev/demo.html\"></AGENT-EMBED>\n<PLUGIN-CARD catalog-id=\"demo/card\"></PLUGIN-CARD>"
        )
        #expect(embedBlocks.contains { if case .agentEmbed = $0 { return true }; return false })
        #expect(embedBlocks.contains { if case .pluginCard = $0 { return true }; return false })
    }

    @MainActor
    @Test("Advancing oldest loaded step clears stale earlier-history failure and unlocks process-only backfill")
    func advancingFloorClearsStaleFailureAndUnlocksBackfill() {
        let host = RemoteHostInstance(
            instanceId: "host-stale-clear",
            hostname: "DevMac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.com")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        let cid = "cas-stale-failure-clear"
        store.activeCascadeId = cid

        let scope = store.currentPagingScopeKey(for: cid)
        let dedupKey = "\(scope.conversationKey)|v:\(scope.dataVersion)|gen:\(scope.connectionGeneration)"
        store.earlierHistoryLoadFailureByCascadeId[cid] = EarlierHistoryLoadFailure(
            beforeStepIndex: 180,
            message: "Timed out"
        )
        store.setHistoryPaginationTopState(
            HistoryPaginationTopState(
                phase: .retryableError,
                isAtTopBoundary: true,
                failedBeforeStepIndex: 180,
                errorMessage: "Timed out"
            ),
            for: cid
        )
        store.processOnlyInitialBackfillAttemptedKeys.insert(dedupKey)
        store.processOnlyInitialBackfillRestartedKeys.insert(dedupKey)

        // Same boundary (180) must NOT clear the failure.
        #expect(!store.clearStaleEarlierHistoryFailureIfAdvanced(for: cid, currentOldestStepIndex: 180))
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid]?.beforeStepIndex == 180)
        #expect(store.historyPaginationTopState(for: cid).phase == HistoryPaginationPhase.retryableError)
        #expect(store.processOnlyInitialBackfillAttemptedKeys.contains(dedupKey))

        // Live stream widens tail from [180..208] to [159..208]: stale failure clears and backfill unlocks.
        #expect(store.clearStaleEarlierHistoryFailureIfAdvanced(for: cid, currentOldestStepIndex: 159))
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        #expect(store.historyPaginationTopState(for: cid).phase == HistoryPaginationPhase.idle)
        #expect(!store.processOnlyInitialBackfillAttemptedKeys.contains(dedupKey))
        #expect(!store.processOnlyInitialBackfillRestartedKeys.contains(dedupKey))
    }

    @MainActor
    @Test("Network recovery unlocks process-only initial backfill at most once per scope")
    func networkRecoveryRetriesProcessOnlyBackfillAtMostOnce() {
        let host = RemoteHostInstance(
            instanceId: "host-net-recovery",
            hostname: "DevMac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.com")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        let cid = "cas-net-recovery-backfill"
        store.activeCascadeId = cid
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.stepsByCascadeId[cid] = (180..<201).map { idx in
            CascadeStep(cascadeId: cid, stepIndex: idx, type: .runCommand, status: .inProgress)
        }
        let scope = store.currentPagingScopeKey(for: cid)
        let dedupKey = "\(scope.conversationKey)|v:\(scope.dataVersion)|gen:\(scope.connectionGeneration)"
        store.processOnlyInitialBackfillAttemptedKeys.insert(dedupKey)
        store.earlierHistoryLoadFailureByCascadeId[cid] = EarlierHistoryLoadFailure(
            beforeStepIndex: 180,
            message: "Network lost"
        )

        // First recovery clears failure boundary and consumes the single automatic recovery retry slot.
        store.retryProcessOnlyInitialBackfillAfterNetworkRecoveryIfNeeded()
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        #expect(store.processOnlyInitialBackfillRestartedKeys.contains(dedupKey))

        // Second flap failure on the same scope must NOT auto-clear or storm retries.
        store.earlierHistoryLoadFailureByCascadeId[cid] = EarlierHistoryLoadFailure(
            beforeStepIndex: 180,
            message: "Network lost again"
        )
        store.retryProcessOnlyInitialBackfillAfterNetworkRecoveryIfNeeded()
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid]?.beforeStepIndex == 180)
    }
}
