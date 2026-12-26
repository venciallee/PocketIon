import Foundation
import Testing
@testable import AntigravityData

private final class ControllableClockBox: @unchecked Sendable {
    private let lock = NSLock()
    private var nowMs: Int64

    init(initialMs: Int64 = 1_000) {
        self.nowMs = initialMs
    }

    func now() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return nowMs
    }

    func advance(by deltaMs: Int64) {
        lock.lock()
        nowMs += deltaMs
        lock.unlock()
    }

    func set(_ valueMs: Int64) {
        lock.lock()
        nowMs = valueMs
        lock.unlock()
    }
}

private actor AsyncBarrierGate {
    private var isOpen = false
    private var startedWaiters: [CheckedContinuation<Void, Never>] = []
    private var releaseWaiters: [CheckedContinuation<Void, Never>] = []
    private var enterCount = 0

    func waitForEntryCount(_ expected: Int) async {
        if enterCount >= expected { return }
        await withCheckedContinuation { continuation in
            startedWaiters.append(continuation)
        }
    }

    func arriveAndWait() async {
        enterCount += 1
        let waiters = startedWaiters
        startedWaiters.removeAll()
        for waiter in waiters {
            waiter.resume()
        }
        if isOpen { return }
        await withCheckedContinuation { continuation in
            releaseWaiters.append(continuation)
        }
    }

    func release() {
        isOpen = true
        let waiters = releaseWaiters
        releaseWaiters.removeAll()
        for waiter in waiters {
            waiter.resume()
        }
    }

    func reset() {
        isOpen = false
        enterCount = 0
        startedWaiters.removeAll()
        releaseWaiters.removeAll()
    }
}

private actor TopFeedbackMockRecorder {
    var loadEarlierCalls: [(cascadeId: String, beforeStepIndex: Int, pageSize: Int)] = []
    var prefetchCalls: [(cascadeId: String, beforeStepIndex: Int, pageSize: Int)] = []

    func recordLoadEarlier(cascadeId: String, beforeStepIndex: Int, pageSize: Int) {
        loadEarlierCalls.append((cascadeId, beforeStepIndex, pageSize))
    }

    func recordPrefetch(cascadeId: String, beforeStepIndex: Int, pageSize: Int) {
        prefetchCalls.append((cascadeId, beforeStepIndex, pageSize))
    }

    var totalRemoteCalls: Int {
        loadEarlierCalls.count + prefetchCalls.count
    }
}

private final class TopFeedbackMockKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
    let recorder = TopFeedbackMockRecorder()
    var asyncPageHandler: (@Sendable (String, Int, Int, Bool) async throws -> [CascadeStep])?

    var engineName: String { "TopFeedbackMockKmpEngine" }
    var hasActiveBackendClient: Bool { true }
    var supportsNativeLiveChatStream: Bool { false }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }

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
    ) async throws -> KmpFederatedSyncResult { throw AntigravityRPCError.invalidEndpoint }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        await recorder.recordLoadEarlier(cascadeId: cascadeId, beforeStepIndex: beforeStepIndex, pageSize: pageSize)
        return try await asyncPageHandler?(cascadeId, beforeStepIndex, pageSize, true) ?? []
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
        await recorder.recordPrefetch(cascadeId: cascadeId, beforeStepIndex: beforeStepIndex, pageSize: pageSize)
        return try await asyncPageHandler?(cascadeId, beforeStepIndex, pageSize, false) ?? []
    }

    func cancelSpeculativeHistoryPrefetch(cascadeId: String, reason: String) {}
    func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [CascadeStep] { [] }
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
    func replayPendingOutboxWithMigrations(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> KmpOutboxReplayResult { KmpOutboxReplayResult(replayedCount: 0) }
    func replayPendingOutboxNow(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> KmpOutboxReplayResult { KmpOutboxReplayResult(replayedCount: 0) }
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
}

private func makeSyntheticSteps(cascadeId: String, range: Range<Int>, labelPrefix: String = "Message") -> [CascadeStep] {
    range.map { idx in
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: idx,
            type: idx % 2 == 0 ? .userInput : .plannerResponse,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
            userInput: idx % 2 == 0 ? "\(labelPrefix) #\(idx)" : nil,
            plannerResponse: idx % 2 == 1 ? PlannerResponsePayload(response: "\(labelPrefix) reply #\(idx)") : nil
        )
    }
}

@MainActor
private func makeTestStore(
    cascadeId: String,
    initialRange: Range<Int>,
    knownTotalStepCount: Int,
    engine: TopFeedbackMockKmpEngine
) -> AntigravitySessionStore {
    let host = RemoteHostInstance(
        instanceId: "host-topfb-1",
        hostname: "Demo Mac",
        channel: .cloudRelay,
        endpointURL: URL(string: "https://antigravity.google.com/r/host-topfb-1")!,
        isOnline: true
    )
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
            cascadeId: cascadeId,
            title: "Synthetic Long Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: knownTotalStepCount,
            updatedAt: Date(timeIntervalSince1970: 1_750_001_000),
            originInstanceUuid: host.instanceId,
            originHostName: host.hostname
        )
    ]
    store.activeCascadeId = cascadeId
    let initialSteps = makeSyntheticSteps(cascadeId: cascadeId, range: initialRange)
    _ = store.commitStepsWithSemantics(
        cascadeId: cascadeId,
        incoming: initialSteps,
        semantics: .tailRefresh(totalLengthHint: knownTotalStepCount, isSnapshotComplete: true),
        readSource: .initialOpenTail,
        persistToDisk: false
    )
    return store
}

@Suite("P0 Top Loading Feedback State Machine & Store Regression")
struct P0TopLoadingFeedbackTests {

    @Test("Slow network: silent while distant -> shows loadingRemote immediately at top -> hides cleanly on completion")
    func slowNetworkSilentDistantThenTopLoadingThenClear() {
        let clock = ControllableClockBox(initialMs: 10_000)
        let engine = ChatHistoryScrollPagingEngine(monotonicClockMs: { clock.now() })
        let scope = ChatPagingScopeKey(channel: "cloud_relay", hostId: "host-1", cascadeId: "cas-slow-net")
        let steps = StepWindowMetrics(
            oldestLoadedStepIndex: 150,
            oldestContiguousCachedStepIndex: 150,
            knownTotalStepCount: 218,
            hasUnloadedServerHistoryPrefix: true
        )
        let local = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 68, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0)
        let wifiEnv = ChatPagingEnvironmentState(networkTier: .excellentWiFi, recommendedRemotePageSteps: 50)

        // 1. User scrolls upward while still distant from top (260pt > 4pt): speculative prefetch starts SILENTLY!
        let distant = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 260,
                upwardVelocityPtsPerSec: 1_200,
                isDragging: true,
                hasSettledInitialScroll: true
            ),
            steps: steps,
            localWindow: local,
            env: wifiEnv
        )
        #expect(distant.remotePrefetchPlan.action == .prefetchToCache)
        #expect(distant.topState.phase == .idle)
        #expect(distant.topState.isSilentPrefetchInFlight)
        #expect(!distant.topState.shouldShowTopLoading)

        let range = StepInterval(startInclusive: 100, endExclusive: 150)
        engine.markRemoteRequestStarted(
            scope: scope,
            range: range,
            triggerSource: .scrollProgress,
            oldestLoadedStepIndex: 150
        )
        #expect(engine.topStateFor(cascadeId: "cas-slow-net").phase == .idle)
        #expect(engine.topStateFor(cascadeId: "cas-slow-net").isSilentPrefetchInFlight)

        // 2. Slow network: still in flight while user is at 120pt (still away from top!) -> MUST stay silent
        let approaching = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 120,
                upwardVelocityPtsPerSec: 800,
                isDragging: true,
                hasSettledInitialScroll: true
            ),
            steps: steps,
            localWindow: local,
            env: wifiEnv
        )
        #expect(approaching.topState.phase == .idle)
        #expect(!approaching.topState.shouldShowTopLoading)

        // 3. User hits top boundary (distance = 2pt <= 4pt) while slow request is still in flight ->
        //    IMMEDIATELY upgrades to loadingRemote with adoptInFlightAsExplicit (ZERO duplicate RPC!)
        let atTop = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 2.0,
                upwardVelocityPtsPerSec: 400,
                isDragging: true,
                hasSettledInitialScroll: true
            ),
            steps: steps,
            localWindow: local,
            env: wifiEnv
        )
        #expect(atTop.remotePrefetchPlan.action == .adoptInFlightAsExplicit)
        #expect(atTop.topState.phase == .loadingRemote)
        #expect(atTop.topState.shouldShowTopLoading)
        #expect(atTop.topState.wasPromotedFromSilentPrefetch)
        #expect(atTop.topState.isAtTopBoundary)

        // 4. Request completes -> loading hides cleanly
        engine.markRemoteRequestSucceeded(
            scope: scope,
            range: range,
            triggerSource: .explicitTopOrRetry,
            networkTier: .excellentWiFi,
            networkMs: 1_800,
            revealedImmediately: true
        )
        let afterDone = engine.topStateFor(cascadeId: "cas-slow-net")
        #expect(afterDone.phase == .idle)
        #expect(!afterDone.shouldShowTopLoading)
    }

    @Test("Hitting top mid-silent-prefetch executes EXACTLY 1 RPC, upgrades to loadingRemote, reveals cleanly, and preserves step 217")
    @MainActor
    func hittingTopMidSilentPrefetchReusesSingleRpcAndPreservesTail() async {
        let cid = "cas-promote-single-rpc"
        let gate = AsyncBarrierGate()
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { cascadeId, beforeIdx, pageSize, _ in
            await gate.arriveAndWait()
            let start = max(0, beforeIdx - pageSize)
            return makeSyntheticSteps(cascadeId: cascadeId, range: start..<beforeIdx, labelPrefix: "History")
        }

        // Conversation has 218 steps (0..<218), initial tail loaded is 160..<218 (contains confirmed step 217).
        let store = makeTestStore(cascadeId: cid, initialRange: 160..<218, knownTotalStepCount: 218, engine: engine)
        let originalStep217 = store.stepsByCascadeId[cid]?.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response
        #expect(originalStep217 == "Message reply #217")

        // 1. Start silent prefetch while away from top (applyToVisibleTimeline: false)
        let specTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .scrollProgress,
            beforeStepIndex: 160,
            pageSize: 60,
            applyToVisibleTimeline: false
        )
        #expect(specTask != nil)
        await gate.waitForEntryCount(1)

        // While away from top: silent (phase == .idle, loadingEarlierHistoryCascadeId == nil)
        #expect(store.historyPaginationTopState(for: cid).phase == .idle)
        #expect(store.historyPaginationTopState(for: cid).isSilentPrefetchInFlight)
        #expect(!store.historyPaginationTopState(for: cid).shouldShowTopLoading)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
        #expect(await engine.recorder.totalRemoteCalls == 1)

        // 2. User reaches top mid-prefetch: explicit request / promotion MUST reuse the same in-flight task!
        let promotedTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 160,
            pageSize: 60,
            applyToVisibleTimeline: true
        )
        #expect(promotedTask != nil)
        #expect(store.historyPaginationTopState(for: cid).phase == .loadingRemote)
        #expect(store.historyPaginationTopState(for: cid).wasPromotedFromSilentPrefetch)
        #expect(store.loadingEarlierHistoryCascadeId == cid)

        // Cancel speculative (e.g. from unrelated hook) MUST NOT kill promoted user-waiting request!
        store.cancelSpeculativeHistoryPrefetch(cascadeId: cid, reason: "test-should-ignore-promoted")
        #expect(store.historyPaginationTopState(for: cid).phase == .loadingRemote)

        // 3. Release single RPC barrier -> reveals cleanly into visible timeline with ZERO duplicate RPC!
        await gate.release()
        await promotedTask?.value

        #expect(await engine.recorder.totalRemoteCalls == 1)
        #expect(await engine.recorder.prefetchCalls.count == 1)
        #expect(await engine.recorder.loadEarlierCalls.isEmpty)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
        #expect(store.historyPaginationTopState(for: cid).phase == .idle)
        #expect(!store.historyPaginationTopState(for: cid).shouldShowTopLoading)

        // Newly loaded [100..<160) revealed cleanly AND latest step 217 completely intact!
        let mergedSteps = store.stepsByCascadeId[cid] ?? []
        #expect(mergedSteps.first?.stepIndex == 100)
        #expect(mergedSteps.last?.stepIndex == 217)
        #expect(mergedSteps.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response == originalStep217)
    }

    @Test("Local expand <= 150ms stays silent (zero flicker) while > 150ms at top shows loadingLocalDelayed and clears on finish")
    func localExpand150msThresholdControllableClock() {
        let clock = ControllableClockBox(initialMs: 5_000)
        let engine = ChatHistoryScrollPagingEngine(monotonicClockMs: { clock.now() })
        let scope = ChatPagingScopeKey(channel: "direct_lan", hostId: "host-local", cascadeId: "cas-local-delay")

        // Fast local expand (<= 150ms): NEVER emits loadingLocalDelayed
        let startFast = engine.beginLocalHistoryExpand(scope: scope, isAtTopBoundary: true, nowMonotonicMs: 5_000)
        #expect(startFast.phase == .idle)
        #expect(!startFast.shouldShowTopLoading)

        clock.set(5_150) // Exact boundary 150ms -> still <= 150ms -> silent!
        let at150 = engine.pollLocalHistoryExpandDelay(scope: scope, isAtTopBoundary: true, nowMonotonicMs: 5_150)
        #expect(at150.phase == .idle)
        #expect(!at150.shouldShowTopLoading)

        let finishFast = engine.completeLocalHistoryExpand(scope: scope, nowMonotonicMs: 5_150)
        #expect(finishFast.phase == .idle)
        #expect(!finishFast.isLocalExpandPending)

        // Slow local expand (> 150ms) while NOT at top boundary -> stays silent
        _ = engine.beginLocalHistoryExpand(scope: scope, isAtTopBoundary: false, nowMonotonicMs: 6_000)
        let slowAwayFromTop = engine.pollLocalHistoryExpandDelay(scope: scope, isAtTopBoundary: false, nowMonotonicMs: 6_300)
        #expect(slowAwayFromTop.phase == .idle)
        _ = engine.completeLocalHistoryExpand(scope: scope, nowMonotonicMs: 6_350)

        // Slow local expand (> 150ms) while AT top boundary -> transitions to loadingLocalDelayed, then clears cleanly
        _ = engine.beginLocalHistoryExpand(scope: scope, isAtTopBoundary: true, nowMonotonicMs: 7_000)
        #expect(engine.pollLocalHistoryExpandDelay(scope: scope, isAtTopBoundary: true, nowMonotonicMs: 7_150).phase == .idle)

        let at151 = engine.pollLocalHistoryExpandDelay(scope: scope, isAtTopBoundary: true, nowMonotonicMs: 7_151)
        #expect(at151.phase == .loadingLocalDelayed)
        #expect(at151.shouldShowTopLoading)

        let cleared = engine.completeLocalHistoryExpand(scope: scope, nowMonotonicMs: 7_260)
        #expect(cleared.phase == .idle)
        #expect(!cleared.shouldShowTopLoading)
        #expect(!cleared.isLocalExpandPending)
    }

    @Test("Continuous rapid upward scroll across multiple pages preserves anchor, never overwrites step 217, and confirms exhaustedEarliest at step 0")
    @MainActor
    func continuousRapidMultiPageUpwardScrollPreservesAnchorAndStep217() async {
        let cid = "cas-rapid-multipage"
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { cascadeId, beforeIdx, pageSize, _ in
            let start = max(0, beforeIdx - pageSize)
            return makeSyntheticSteps(cascadeId: cascadeId, range: start..<beforeIdx, labelPrefix: "Page")
        }

        let store = makeTestStore(cascadeId: cid, initialRange: 180..<218, knownTotalStepCount: 218, engine: engine)
        let original217 = store.stepsByCascadeId[cid]?.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response
        #expect(original217 == "Message reply #217")

        let boundaries = [180, 120, 60]
        for boundary in boundaries {
            let previousIds = (store.stepsByCascadeId[cid] ?? []).map(\.id)
            let task = store.requestEarlierHistoryPage(
                cascadeId: cid,
                triggerSource: .explicitTopOrRetry,
                beforeStepIndex: boundary,
                pageSize: 60,
                applyToVisibleTimeline: true
            )
            #expect(store.historyPaginationTopState(for: cid).phase == .loadingRemote)
            await task?.value

            let updatedSteps = store.stepsByCascadeId[cid] ?? []
            let newIds = updatedSteps.map(\.id)
            // Anchor resolution keeps the previous topmost visible content row anchored cleanly
            let anchor = ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: previousIds,
                newContentIds: newIds,
                visibleOrderedContentIds: Array(previousIds.prefix(6)),
                isAutoScrollPinnedToBottom: false
            )
            #expect(anchor == previousIds.first)
            // Latest reply (step 217) is NEVER dropped or overwritten
            #expect(updatedSteps.last?.stepIndex == 217)
            #expect(updatedSteps.first(where: { $0.stepIndex == 217 })?.plannerResponse?.response == original217)
        }

        // All 218 steps [0..<218) loaded contiguously with knownTotalStepCount == 218 -> exhaustedEarliest!
        let finalSteps = store.stepsByCascadeId[cid] ?? []
        #expect(finalSteps.count == 218)
        #expect(finalSteps.first?.stepIndex == 0)
        #expect(store.historyPaginationTopState(for: cid).phase == .exhaustedEarliest)
        #expect(store.historyPaginationTopState(for: cid).shouldShowExhaustedEarliest)
    }

    @Test("Failure -> retry -> recovery, offline notice, and strict never-exhausted guards (unknown total / gap / failure)")
    @MainActor
    func failureRetryOfflineAndStrictNeverExhaustedGuards() async {
        // 1. Strict never-exhausted guard checks (pure policy)
        let localEmptyHidden = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 50, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0)

        // Unknown total (`knownTotalStepCount == 0`, unconfirmed start) -> NEVER exhausted
        let unknownTotalSteps = StepWindowMetrics(
            oldestLoadedStepIndex: 0,
            oldestContiguousCachedStepIndex: 0,
            knownTotalStepCount: 0,
            hasUnloadedServerHistoryPrefix: false
        )
        #expect(!HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps: unknownTotalSteps,
            localWindow: localEmptyHidden,
            failedBoundary: nil
        ))

        // Interior missing gap `[10..<20)` -> NEVER exhausted even with step 0 & knownTotal > 0
        let gappedSteps = StepWindowMetrics(
            oldestLoadedStepIndex: 0,
            oldestContiguousCachedStepIndex: 0,
            knownTotalStepCount: 200,
            hasUnloadedServerHistoryPrefix: false,
            hasConfirmedBeginningOfHistory: true,
            missingGaps: [StepInterval(startInclusive: 10, endExclusive: 20)],
            loadedStepsNotEmpty: true
        )
        #expect(!HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps: gappedSteps,
            localWindow: localEmptyHidden,
            failedBoundary: nil
        ))

        // Failed boundary -> NEVER exhausted
        let confirmedSteps = StepWindowMetrics(
            oldestLoadedStepIndex: 0,
            oldestContiguousCachedStepIndex: 0,
            knownTotalStepCount: 200,
            hasUnloadedServerHistoryPrefix: false,
            hasConfirmedBeginningOfHistory: true,
            missingGaps: [],
            loadedStepsNotEmpty: true
        )
        #expect(!HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps: confirmedSteps,
            localWindow: localEmptyHidden,
            failedBoundary: 60
        ))

        // Hidden local prefix remaining -> NEVER exhausted
        let localWithHidden = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 120, hiddenLocalPrefixItemCount: 30, estimatedHiddenPrefixHeightPts: 2_760)
        #expect(!HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps: confirmedSteps,
            localWindow: localWithHidden,
            failedBoundary: nil
        ))

        // All invariants satisfied -> emits exhaustedEarliest!
        #expect(HistoryPaginationTopState.canEmitExhaustedEarliest(
            steps: confirmedSteps,
            localWindow: localEmptyHidden,
            failedBoundary: nil
        ))

        // 2. Store failure -> retry -> recovery + offline notice
        let cid = "cas-fail-retry-offline"
        let shouldFailBox = ControllableClockBox(initialMs: 1) // 1 = fail, 0 = succeed
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { cascadeId, beforeIdx, pageSize, _ in
            if shouldFailBox.now() == 1 {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Simulated timeout")
            }
            let start = max(0, beforeIdx - pageSize)
            return makeSyntheticSteps(cascadeId: cascadeId, range: start..<beforeIdx, labelPrefix: "Recovered")
        }

        let store = makeTestStore(cascadeId: cid, initialRange: 50..<100, knownTotalStepCount: 100, engine: engine)

        // Offline explicit demand -> offlineCachedOnly (never exhausted, preserves messages)
        store.isDeviceNetworkReachable = false
        let offlineTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 50,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        #expect(offlineTask == nil)
        #expect(store.historyPaginationTopState(for: cid).phase == .offlineCachedOnly)
        #expect(store.historyPaginationTopState(for: cid).shouldShowOfflineNotice)
        #expect(!store.historyPaginationTopState(for: cid).shouldShowExhaustedEarliest)
        #expect(store.stepsByCascadeId[cid]?.count == 50)

        // Reconnect online -> explicit load fails -> retryableError (never exhausted, existing messages intact)
        store.isDeviceNetworkReachable = true
        let failedTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 50,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        await failedTask?.value
        #expect(store.historyPaginationTopState(for: cid).phase == .retryableError)
        #expect(store.historyPaginationTopState(for: cid).shouldShowRetry)
        #expect(!store.historyPaginationTopState(for: cid).shouldShowExhaustedEarliest)
        #expect(store.stepsByCascadeId[cid]?.count == 50)

        // Retry succeeds -> recovers [0..<50) and confirms exhaustedEarliest!
        shouldFailBox.set(0)
        let retryTask = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 50,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        await retryTask?.value
        #expect(store.stepsByCascadeId[cid]?.count == 100)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 0)
        #expect(store.historyPaginationTopState(for: cid).phase == .exhaustedEarliest)
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
    }

    @Test("The phone is online and the computer of the conversation is not: nobody is asked, and the top says so")
    @MainActor
    func offlineComputerIsNotAskedForEarlierMessages() {
        let cid = "cas-offline-computer"
        let store = makeTestStore(cascadeId: cid, initialRange: 50..<100, knownTotalStepCount: 100, engine: TopFeedbackMockKmpEngine())
        store.isVerificationMode = false
        store.hasPairedBackend = true
        let computer = RelayInstanceInfo(uuid: "host-topfb-1", name: "Demo Mac", version: "2.38.0", status: .connected)

        store.availableRelayInstances = [computer.withStatus(.disconnected)]
        #expect(store.isDeviceNetworkReachable)
        #expect(!store.canAskForEarlierMessages(of: cid))
        #expect(store.canAskForEarlierMessages(of: "cas-other"), "Only the open conversation is known to be on that computer")
        let decision = evaluateAtTop(store, cascadeId: cid, oldest: 50, total: 100)
        #expect(decision.remotePrefetchPlan.action == .none)
        #expect(decision.topState.phase == .offlineCachedOnly)

        store.availableRelayInstances = [computer]
        #expect(store.canAskForEarlierMessages(of: cid))
        #expect(evaluateAtTop(store, cascadeId: cid, oldest: 50, total: 100).topState.phase == .loadingRemote)
    }

    @Test("Strict state isolation: initial load, latest sync, and earlier pagination never clobber one another")
    @MainActor
    func strictIndependenceBetweenInitialLoadLatestSyncAndEarlierPaging() async {
        let cidA = "cas-iso-a"
        let cidB = "cas-iso-b"
        let gate = AsyncBarrierGate()
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { cascadeId, beforeIdx, pageSize, _ in
            await gate.arriveAndWait()
            let start = max(0, beforeIdx - pageSize)
            return makeSyntheticSteps(cascadeId: cascadeId, range: start..<beforeIdx)
        }

        let store = makeTestStore(cascadeId: cidA, initialRange: 100..<160, knownTotalStepCount: 160, engine: engine)

        // Baseline: all three independent states false / idle
        #expect(!store.isLoadingInitialChat)
        #expect(!store.isSyncingLatestSteps)
        #expect(store.historyPaginationTopState(for: cidA).phase == .idle)

        // Start earlier pagination on cidA -> must NOT flip isLoadingInitialChat or isSyncingLatestSteps
        let pageTask = store.requestEarlierHistoryPage(
            cascadeId: cidA,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 100,
            pageSize: 50,
            applyToVisibleTimeline: true
        )
        await gate.waitForEntryCount(1)
        #expect(store.historyPaginationTopState(for: cidA).phase == .loadingRemote)
        #expect(store.historyPaginationTopState(for: cidB).phase == .idle)
        #expect(!store.isLoadingInitialChat)
        #expect(!store.isSyncingLatestSteps)

        // Toggle latest sync and initial load independently -> must NOT clobber cidA's loadingRemote state
        store.isSyncingLatestSteps = true
        store.isLoadingSteps = true
        #expect(store.isLoadingInitialChat)
        #expect(store.isSyncingLatestSteps)
        #expect(store.historyPaginationTopState(for: cidA).phase == .loadingRemote)

        // Complete earlier pagination -> clears cidA's top state WITHOUT touching isLoadingInitialChat or isSyncingLatestSteps!
        await gate.release()
        await pageTask?.value
        #expect(store.historyPaginationTopState(for: cidA).phase == .idle)
        #expect(store.isLoadingInitialChat)
        #expect(store.isSyncingLatestSteps)

        // Clear initial load & latest sync -> cidA remains clean
        store.isLoadingSteps = false
        store.isSyncingLatestSteps = false
        #expect(!store.isLoadingInitialChat)
        #expect(!store.isSyncingLatestSteps)
        #expect(store.historyPaginationTopState(for: cidA).phase == .idle)
    }

    // MARK: - Cancelled history loads

    @MainActor
    private func evaluateAtTop(_ store: AntigravitySessionStore, cascadeId: String, oldest: Int, total: Int) -> ChatHistoryPagingDecision {
        store.historyPagingEngine.evaluate(
            scope: store.currentPagingScopeKey(for: cascadeId),
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 0,
                upwardVelocityPtsPerSec: 0,
                isPinnedToBottom: false,
                hasSettledInitialScroll: true
            ),
            steps: StepWindowMetrics(
                oldestLoadedStepIndex: oldest,
                oldestContiguousCachedStepIndex: oldest,
                knownTotalStepCount: total,
                hasUnloadedServerHistoryPrefix: true,
                loadedStepsNotEmpty: true
            ),
            localWindow: LocalDisplayWindowMetrics(
                totalLocalDisplayItemCount: 3,
                hiddenLocalPrefixItemCount: 0,
                estimatedHiddenPrefixHeightPts: 0
            ),
            env: store.currentPagingEnvironmentState(for: cascadeId)
        )
    }

    @Test("Engine cancels an explicit load while the same chat stays selected -> spinner clears and the next pull loads")
    @MainActor
    func engineCancelledExplicitLoadClearsSpinnerAndAllowsNextLoad() async {
        let cid = "cas-explicit-cancelled"
        let shouldCancel = ControllableClockBox(initialMs: 1) // 1 = cancel, 0 = succeed
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { cascadeId, beforeIdx, pageSize, _ in
            if shouldCancel.now() == 1 { throw CancellationError() }
            let start = max(0, beforeIdx - pageSize)
            return makeSyntheticSteps(cascadeId: cascadeId, range: start..<beforeIdx, labelPrefix: "History")
        }
        let store = makeTestStore(cascadeId: cid, initialRange: 170..<180, knownTotalStepCount: 180, engine: engine)

        let cancelled = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 170,
            pageSize: 90,
            applyToVisibleTimeline: true
        )
        #expect(store.historyPaginationTopState(for: cid).phase == .loadingRemote)
        await cancelled?.value

        #expect(store.historyPaginationTopState(for: cid).phase == .idle)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
        #expect(store.earlierHistoryLoadFailureByCascadeId[cid] == nil)
        let decision = evaluateAtTop(store, cascadeId: cid, oldest: 170, total: 180)
        #expect(decision.remotePrefetchPlan.action == .explicitLoad)

        shouldCancel.set(0)
        let retried = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 170,
            pageSize: 90,
            applyToVisibleTimeline: true
        )
        await retried?.value
        #expect((store.stepsByCascadeId[cid]?.first?.stepIndex ?? 170) < 170)
        #expect(store.stepsByCascadeId[cid]?.last?.stepIndex == 179)
        #expect(store.historyPaginationTopState(for: cid).phase == .idle)
    }

    @Test("Engine cancels a silent prefetch the user was already waiting on -> spinner clears")
    @MainActor
    func engineCancelledPromotedPrefetchClearsSpinner() async {
        let cid = "cas-promoted-cancelled"
        let gate = AsyncBarrierGate()
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { _, _, _, _ in
            await gate.arriveAndWait()
            throw CancellationError()
        }
        let store = makeTestStore(cascadeId: cid, initialRange: 160..<218, knownTotalStepCount: 218, engine: engine)
        _ = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .scrollProgress,
            beforeStepIndex: 160,
            pageSize: 60,
            applyToVisibleTimeline: false
        )
        await gate.waitForEntryCount(1)
        let promoted = store.requestEarlierHistoryPage(
            cascadeId: cid,
            triggerSource: .explicitTopOrRetry,
            beforeStepIndex: 160,
            pageSize: 60,
            applyToVisibleTimeline: true
        )
        #expect(store.historyPaginationTopState(for: cid).phase == .loadingRemote)

        await gate.release()
        await promoted?.value
        #expect(store.historyPaginationTopState(for: cid).phase == .idle)
        #expect(store.loadingEarlierHistoryCascadeId == nil)
    }

    @Test("A cancelled opening backfill runs again on the next open")
    @MainActor
    func cancelledOpeningBackfillRunsAgain() async {
        let cid = "cas-backfill-cancelled"
        let shouldCancel = ControllableClockBox(initialMs: 1) // 1 = cancel, 0 = succeed
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { cascadeId, beforeIdx, pageSize, _ in
            if shouldCancel.now() == 1 { throw CancellationError() }
            let start = max(0, beforeIdx - pageSize)
            return makeSyntheticSteps(cascadeId: cascadeId, range: start..<beforeIdx, labelPrefix: "History")
        }
        let store = makeTestStore(cascadeId: cid, initialRange: 0..<0, knownTotalStepCount: 180, engine: engine)
        store.isVerificationMode = false
        let toolTail = (170..<180).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .viewFile,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/demo/File\(idx).swift", startLine: 1, endLine: 40)
            )
        }
        store.confirmedServerStepsByCascadeId[cid] = toolTail
        store.stepsByCascadeId[cid] = toolTail

        store.scheduleInitialWindowBackfillIfNeeded(cascadeId: cid, loadedSteps: toolTail, summary: store.routingSummary(for: cid))
        await store.processOnlyInitialBackfillTask?.value
        #expect(await engine.recorder.loadEarlierCalls.count == 1)
        #expect(store.stepsByCascadeId[cid]?.first?.stepIndex == 170)
        #expect(store.historyPaginationTopState(for: cid).phase == .idle)

        shouldCancel.set(0)
        store.scheduleInitialWindowBackfillIfNeeded(cascadeId: cid, loadedSteps: toolTail, summary: store.routingSummary(for: cid))
        await store.processOnlyInitialBackfillTask?.value
        #expect(await engine.recorder.loadEarlierCalls.count == 2)
        #expect((store.stepsByCascadeId[cid]?.first?.stepIndex ?? 170) < 170)
    }

    @Test("With the chat open, a dropped opening backfill runs once more and then stops")
    @MainActor
    func droppedOpeningBackfillDoesNotRepeatOnEveryLiveUpdate() async {
        let cid = "cas-backfill-dropped"
        let engine = TopFeedbackMockKmpEngine()
        engine.asyncPageHandler = { _, _, _, _ in throw CancellationError() }
        let store = makeTestStore(cascadeId: cid, initialRange: 0..<0, knownTotalStepCount: 180, engine: engine)
        store.isVerificationMode = false
        let toolTail = (170..<180).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .viewFile,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                viewFile: ViewFilePayload(fileUri: "file:///Users/dev/demo/File\(idx).swift", startLine: 1, endLine: 40)
            )
        }
        store.confirmedServerStepsByCascadeId[cid] = toolTail
        store.stepsByCascadeId[cid] = toolTail

        // Every live update of a running turn asks for the backfill again.
        for _ in 0..<6 {
            store.scheduleInitialWindowBackfillIfNeeded(cascadeId: cid, loadedSteps: toolTail, summary: store.routingSummary(for: cid))
            await store.processOnlyInitialBackfillTask?.value
        }
        #expect(await engine.recorder.loadEarlierCalls.count == 2)
        #expect(store.historyPaginationTopState(for: cid).phase == .idle)
    }

    @Test("A load under an earlier host never shows as the load of the current one")
    func topStateBelongsToExactScope() {
        let engine = ChatHistoryScrollPagingEngine()
        func scope(host: String, generation: Int64) -> ChatPagingScopeKey {
            ChatPagingScopeKey(
                accountKey: "acct",
                channel: "cloudRelay",
                hostId: host,
                cascadeId: "cas-two-hosts",
                connectionGeneration: generation
            )
        }
        let range = StepInterval(startInclusive: 80, endExclusive: 170)
        engine.markRemoteRequestStarted(
            scope: scope(host: "old", generation: 1),
            range: range,
            triggerSource: .explicitTopOrRetry,
            oldestLoadedStepIndex: 170
        )
        #expect(engine.topStateFor(scope: scope(host: "old", generation: 1)).phase == .loadingRemote)
        #expect(engine.topStateFor(scope: scope(host: "new", generation: 1)).phase == .idle)
        #expect(engine.topStateFor(scope: scope(host: "old", generation: 2)).phase == .idle)
    }

    @Test("A late cancellation never clears a newer load")
    func lateCancellationKeepsNewerLoad() {
        let engine = ChatHistoryScrollPagingEngine()
        func scope(generation: Int64) -> ChatPagingScopeKey {
            ChatPagingScopeKey(
                accountKey: "acct",
                channel: "cloudRelay",
                hostId: "host",
                cascadeId: "cas-late-cancel",
                connectionGeneration: generation
            )
        }
        let range = StepInterval(startInclusive: 80, endExclusive: 170)
        engine.markRemoteRequestStarted(scope: scope(generation: 1), range: range, triggerSource: .explicitTopOrRetry, oldestLoadedStepIndex: 170)
        engine.markRemoteRequestStarted(scope: scope(generation: 2), range: range, triggerSource: .explicitTopOrRetry, oldestLoadedStepIndex: 170)

        // Same range, older connection.
        engine.markRemoteRequestCancelled(scope: scope(generation: 1), range: range, networkTier: .weak)
        #expect(engine.topStateFor(cascadeId: "cas-late-cancel").phase == .loadingRemote)
        // Same connection, another range; and a speculative-only cancel.
        engine.markRemoteRequestCancelled(
            scope: scope(generation: 2),
            range: StepInterval(startInclusive: 130, endExclusive: 170),
            networkTier: .weak
        )
        engine.markRemoteRequestCancelled(scope: scope(generation: 2), range: nil, networkTier: .weak)
        #expect(engine.topStateFor(cascadeId: "cas-late-cancel").phase == .loadingRemote)

        engine.markRemoteRequestCancelled(scope: scope(generation: 2), range: range, networkTier: .weak)
        #expect(engine.topStateFor(cascadeId: "cas-late-cancel").phase == .idle)
    }
}
