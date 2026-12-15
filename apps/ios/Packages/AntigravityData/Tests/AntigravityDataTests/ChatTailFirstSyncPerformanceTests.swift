import Foundation
import XCTest
@testable import AntigravityData

final class ChatTailFirstSyncPerformanceTests: XCTestCase {

    private actor DeltaRecordingKmpEngine: AntigravityKmpEnginePort {
        nonisolated let engineName: String = "DeltaRecordingKmpEngine"
        var deltaRequests: [(cascadeId: String, startIndex: Int, knownStepCount: Int)] = []
        var forceSyncRequests: [String] = []
        var refreshLatestRequests: [String] = []
        var syncRequests: [String] = []
        var resetPoolCallCount: Int = 0
        var deltaStepsToReturn: [CascadeStep] = []
        var fullStepsToReturn: [CascadeStep] = []
        private var gatePoolReset: Bool = false
        private var poolResetEntered: Bool = false
        private var poolResetWaiters: [CheckedContinuation<Void, Never>] = []

        func configure(delta: [CascadeStep], full: [CascadeStep]) {
            deltaStepsToReturn = delta
            fullStepsToReturn = full
        }

        func enablePoolResetGate() {
            gatePoolReset = true
            poolResetEntered = false
        }

        func hasEnteredPoolReset() -> Bool {
            poolResetEntered
        }

        func releasePoolResetGate() {
            gatePoolReset = false
            let waiters = poolResetWaiters
            poolResetWaiters.removeAll()
            for waiter in waiters {
                waiter.resume()
            }
        }

        func connectDirectLan(
            endpointURLString: String,
            csrfToken: String,
            certSHA256: String?,
            hostName: String,
            isRestoringSavedSession: Bool
        ) async throws -> BackendHandshakeResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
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
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func refreshWorkspacesAndSummaries(
            hostScope: AgentsHostFilterScope,
            skipRelayListRefresh: Bool
        ) async throws -> KmpFederatedSyncResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func resolveWaitingInteraction(
            step: CascadeStep,
            decision: InteractionDecision,
            workspaceUri: String?,
            instanceUuidOverride: String?
        ) async throws -> CascadeUserInteractionPayload {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}

        func startConversation(
            workspaceUri: String,
            initialPrompt: String,
            modelId: String,
            cloudProjectId: String?,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> String {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func sendMessage(
            cascadeId: String,
            message: String,
            workspaceUri: String,
            attachments: [ComposerAttachmentChip],
            modelId: String,
            effort: ThinkingEffortLevel,
            mode: CascadeExecutionMode,
            agentPersona: String,
            isCloud: Bool,
            cloudProjectId: String?,
            permissionPreset: AgentPermissionPreset?,
            instanceUuidOverride: String?,
            isOptimisticDraft: Bool
        ) async throws -> KmpSendMessageResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func replayPendingOutbox(
            modelId: String,
            effort: ThinkingEffortLevel,
            mode: CascadeExecutionMode
        ) async -> Int { 0 }

        func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}

        nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
            AsyncStream { $0.finish() }
        }

        nonisolated func onBackground() {}
        func onForeground() async {}
        func disconnectAndClearCredentials() async {}

        func fetchBinaryStepDelta(
            cascadeId: String,
            startIndex: Int,
            knownStepCount: Int,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            deltaRequests.append((cascadeId, startIndex, knownStepCount))
            return deltaStepsToReturn
        }

        func syncSteps(
            cascadeId: String,
            knownStepCount: Int,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            syncRequests.append(cascadeId)
            return fullStepsToReturn
        }

        func forceSyncSteps(
            cascadeId: String,
            knownStepCount: Int,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            forceSyncRequests.append(cascadeId)
            return fullStepsToReturn
        }

        func refreshLatestSteps(
            cascadeId: String,
            knownStepCount: Int,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            refreshLatestRequests.append(cascadeId)
            return fullStepsToReturn
        }

        func resetTransportConnectionPool(reason: String, force: Bool) async {
            resetPoolCallCount += 1
            if gatePoolReset {
                poolResetEntered = true
                await withCheckedContinuation { continuation in
                    poolResetWaiters.append(continuation)
                }
            }
        }
    }

    func testContiguousTailSliceHelpersDistinguishHydratedTailFromSparseOptimisticStub() {
        let cid = "cas-tail-helper-1"
        let hydratedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        XCTAssertTrue(CascadeStep.hasContiguousStepRange(in: hydratedTail))
        XCTAssertEqual(CascadeStep.coveredStepExtent(in: hydratedTail), 100)
        XCTAssertTrue(CascadeStep.isHydratedTailSlice(in: hydratedTail))

        // Full 0..N history is contiguous, NOT a tail slice (first.stepIndex == 0).
        let fullHistory = (0..<10).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: idx == 0 ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx == 0 ? "Hello" : nil,
                plannerResponse: idx == 0 ? nil : PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        XCTAssertTrue(CascadeStep.hasContiguousStepRange(in: fullHistory))
        XCTAssertEqual(CascadeStep.coveredStepExtent(in: fullHistory), 10)
        XCTAssertFalse(CascadeStep.isHydratedTailSlice(in: fullHistory))

        // Sparse optimistic user-only stub at stepIndex > 0 is NOT a hydrated tail slice.
        let optimisticStub = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .userInput,
                status: .done,
                userInput: "Follow up"
            )
        ]
        XCTAssertFalse(CascadeStep.hasContiguousStepRange(in: optimisticStub))
        XCTAssertFalse(CascadeStep.isHydratedTailSlice(in: optimisticStub))

        // Non-contiguous gap must fail contiguity check.
        let gapped = [hydratedTail[0], hydratedTail[2]]
        XCTAssertFalse(CascadeStep.hasContiguousStepRange(in: gapped))
        XCTAssertFalse(CascadeStep.isHydratedTailSlice(in: gapped))
    }

    @MainActor
    func testIdleCachedFastPathAcceptsHydratedTailSliceAndRejectsOptimisticStub() {
        let cid = "cas-idle-tail-cache"
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Long Cached Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 100,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000),
            hasResolvedTitle: true
        )
        let tailSlice = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        XCTAssertTrue(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: tailSlice, summary: summary),
            "Contiguous hydrated tail slice covering summary.stepCount must hit 0-RTT idle cache"
        )

        let staleSummary = CascadeSummary(
            cascadeId: cid,
            title: "Long Cached Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 103,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_100),
            hasResolvedTitle: true
        )
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: tailSlice, summary: staleSummary),
            "Tail slice behind new summary.stepCount must miss 0-RTT cache so delta sync runs"
        )

        let optimisticStub = [
            CascadeStep(cascadeId: cid, stepIndex: 100, type: .userInput, status: .done, userInput: "Hi")
        ]
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: optimisticStub, summary: summary),
            "Optimistic user-only stub must never hit 0-RTT idle cache"
        )
    }

    @MainActor
    func testPrioritizeLatestRefreshUsesIncrementalBinaryDeltaOnTailCachedConversation() async throws {
        let cid = "approve-notif-tail-delta-1"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Approve Notification Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .waiting,
                stepCount: 102,
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]

        // Seed contiguous tail slice 52..99 (48 steps)
        let cachedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.confirmedServerStepsByCascadeId[cid] = cachedTail

        // Server returns delta starting at anchor 99 -> 99, 100, 101 (new waiting approval step)
        let deltaResponse = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 99,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #99")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Ready to run command")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 101,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(commandId: "cmd-1", commandLine: "swift test", cwd: "/Users/dev/demo")
            )
        ]
        await engine.configure(delta: deltaResponse, full: [])

        // Simulate tapping an Approve notification (`prioritizeLatestRefresh: true`)
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        XCTAssertTrue(store.isSyncingLatestSteps)

        for _ in 0..<80 where (store.stepsByCascadeId[cid]?.last?.stepIndex ?? 0) < 101 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let deltas = await engine.deltaRequests
        let fullForces = await engine.forceSyncRequests
        XCTAssertEqual(deltas.count, 1, "Approve notification tap must use fast incremental binary delta")
        XCTAssertEqual(deltas.first?.startIndex, 99, "Delta must anchor at last contiguous tail index 99")
        XCTAssertTrue(fullForces.isEmpty, "Approve notification tap must NOT trigger full 0..N forceSyncSteps when delta succeeds")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.first?.stepIndex, 52)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.stepIndex, 101)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.status, .waiting)
    }

    @MainActor
    func testPartialTailSliceWithoutUserInputClearsLoadingSpinnerImmediately() {
        let cid = "cas-tail-no-user-input"
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.activeCascadeId = cid
        store.isLoadingSteps = true

        // 32 planner/tool steps at offset 350..381 with ZERO userInput steps (matches real long agent turn)
        let tailSteps = (350..<382).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Step #\(idx)")
            )
        }
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: tailSteps,
                totalLength: 382,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: false
            )
        )
        XCTAssertFalse(
            store.isLoadingSteps,
            "Renderable tail slice must clear isLoadingSteps immediately even when the tail contains no USER_INPUT"
        )
    }

    func testHardDiskStepCacheTtlPurgesExpiredFilesWhilePreservingFreshOnes() async throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-ttl-test-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempRoot, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }

        let cidExpired = "ttl-expired-chat"
        let cidFresh = "ttl-fresh-chat"
        let writer = LocalProjectionStore(
            storageDirectory: tempRoot,
            maxStepCacheAgeSeconds: 60.0
        )
        let sampleSteps = [
            CascadeStep(cascadeId: cidExpired, stepIndex: 0, type: .userInput, status: .done, userInput: "Old prompt"),
            CascadeStep(cascadeId: cidExpired, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Old reply"))
        ]
        await writer.saveProjectedSteps(sampleSteps, for: cidExpired)
        await writer.saveProjectedSteps(sampleSteps, for: cidFresh)

        // Backdate the expired step file past the 60s TTL.
        let expiredFile = tempRoot
            .appendingPathComponent("AntigravityProjections", isDirectory: true)
            .appendingPathComponent("steps_\(cidExpired).json")
        try FileManager.default.setAttributes(
            [.modificationDate: Date().addingTimeInterval(-120.0)],
            ofItemAtPath: expiredFile.path
        )

        let reader = LocalProjectionStore(
            storageDirectory: tempRoot,
            maxStepCacheAgeSeconds: 60.0
        )
        let loadedExpired = await reader.loadProjectedSteps(cascadeId: cidExpired)
        let loadedFresh = await reader.loadProjectedSteps(cascadeId: cidFresh)
        XCTAssertTrue(loadedExpired.isEmpty, "Expired disk step cache file must be purged on load")
        XCTAssertFalse(FileManager.default.fileExists(atPath: expiredFile.path), "Expired step cache file must be removed from disk")
        XCTAssertEqual(loadedFresh.count, 2, "Fresh disk step cache file must still load intact")
    }

    @MainActor
    func testSoftTtlSwrRevalidatesViaIncrementalDeltaWithoutBlockingSpinner() async throws {
        let cid = "swr-revalidate-tail-1"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.stepCacheSoftTtlSeconds = 120.0
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        let summaryUpdated = Date(timeIntervalSince1970: 1_750_000_000)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "SWR Revalidate Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 100,
                updatedAt: summaryUpdated,
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        let cachedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.confirmedServerStepsByCascadeId[cid] = cachedTail
        store.syncedStepsMarkerByCascadeId[cid] = (stepCount: 100, updatedAt: summaryUpdated)
        store.stepCacheValidatedAtByCascadeId[cid] = Date()

        // 1. Fresh within 120s soft TTL -> 0-RTT fast-path
        XCTAssertTrue(store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedTail, summary: store.summaries.first))

        // 2. Mark stale (simulates foreground resume or >120s elapsed) -> SWR triggers incremental delta with isLoadingSteps=false
        store.markAllStepCachesStaleForRevalidation()
        XCTAssertFalse(store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedTail, summary: store.summaries.first))

        let updatedDelta = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 99,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #99")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Server-verified fresh reply #100")
            )
        ]
        await engine.configure(delta: updatedDelta, full: [])

        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false)
        XCTAssertFalse(store.isLoadingSteps, "SWR revalidation on cached chat must not show blocking spinner")

        for _ in 0..<80 where (store.stepsByCascadeId[cid]?.last?.stepIndex ?? 0) < 100 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let deltas = await engine.deltaRequests
        let fullForces = await engine.forceSyncRequests
        XCTAssertEqual(deltas.count, 1, "SWR must revalidate via lightweight incremental binary delta")
        XCTAssertEqual(deltas.first?.startIndex, 99)
        XCTAssertTrue(fullForces.isEmpty, "SWR must not fall back to full 0..N forceSyncSteps")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Server-verified fresh reply #100")
        XCTAssertTrue(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: store.stepsByCascadeId[cid] ?? [], summary: store.summaries.first),
            "Validation timestamp must refresh after SWR completes"
        )
    }

    @MainActor
    func testBypassIdleCachePushWakeUsesIncrementalBinaryDeltaWithoutFullReload() async throws {
        let cid = "push-wake-delta-1"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        let summaryUpdated = Date(timeIntervalSince1970: 1_750_000_000)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Push Wake Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 100,
                updatedAt: summaryUpdated,
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        let cachedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.confirmedServerStepsByCascadeId[cid] = cachedTail
        store.syncedStepsMarkerByCascadeId[cid] = (stepCount: 100, updatedAt: summaryUpdated)
        store.stepCacheValidatedAtByCascadeId[cid] = Date()

        let pushedDelta = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 99,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #99")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Live pushed reply #100")
            )
        ]
        await engine.configure(delta: pushedDelta, full: [])

        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        // Simulate summary push / host online reconnect wake (bypasses 0-RTT cache without wiping local steps)
        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false, bypassIdleCache: true)

        for _ in 0..<80 where (store.stepsByCascadeId[cid]?.last?.stepIndex ?? 0) < 100 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let deltas = await engine.deltaRequests
        let fullForces = await engine.forceSyncRequests
        XCTAssertEqual(deltas.count, 1, "Push wake with bypassIdleCache must use fast incremental binary delta")
        XCTAssertEqual(deltas.first?.startIndex, 99)
        XCTAssertTrue(fullForces.isEmpty, "Push wake must not fall back to full 0..N forceSyncSteps when delta succeeds")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Live pushed reply #100")
    }

    @MainActor
    func testDynamicIslandUncachedPrioritizedTapUsesTailFirstRefreshLatestStepsNotFullForceSync() async throws {
        let cid = "dyn-island-uncached-large"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.38.0", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Chat Page Scrolling Lag Trace",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 250,
                updatedAt: Date(),
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        store.stepsByCascadeId.removeValue(forKey: cid)
        let tailSlice = (202..<250).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Tail step #\(idx)")
            )
        }
        await engine.configure(delta: [], full: tailSlice)

        store.selectCascade(cid, prioritizeLatestRefresh: true)
        XCTAssertTrue(store.isSyncingLatestSteps)

        for _ in 0..<80 where store.isSyncingLatestSteps || (store.stepsByCascadeId[cid]?.isEmpty ?? true) {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let refreshCalls = await engine.refreshLatestRequests
        let fullForceCalls = await engine.forceSyncRequests
        XCTAssertEqual(refreshCalls, [cid], "Dynamic Island prioritized tap on uncached chat must use tail-first refreshLatestSteps")
        XCTAssertTrue(fullForceCalls.isEmpty, "Dynamic Island prioritized tap must NOT trigger full 0..N forceSyncSteps")
        XCTAssertFalse(store.isSyncingLatestSteps, "Syncing latest indicator must clear once tail steps load")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.stepIndex, 249)
    }

    @MainActor
    func testDynamicIslandDeepLinkDuringTransportPoolResetAndConcurrentResumeLoadsStepsCleanly() async throws {
        let cid = "dyn-island-mid-reset"
        let engine = DeltaRecordingKmpEngine()
        await engine.enablePoolResetGate()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.38.0", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Mid Reset Deep Link",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 120,
                updatedAt: Date(),
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        store.activeRoute = .tabRoot
        store.stepsByCascadeId.removeValue(forKey: cid)
        let tailSlice = (80..<120).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Recovered step #\(idx)")
            )
        }
        await engine.configure(delta: [], full: tailSlice)

        store.suspendNetworkingForBackground()
        store.lastBackgroundedAt = Date().addingTimeInterval(-60)
        XCTAssertTrue(store.isNetworkingSuspended)

        // Start foreground resume (from scenePhase == .active while still on .tabRoot)
        let resumeTask1 = Task { @MainActor in
            await store.resumeNetworkingFromForeground()
        }
        for _ in 0..<80 where !(await engine.hasEnteredPoolReset()) {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let enteredPoolReset = await engine.hasEnteredPoolReset()
        XCTAssertTrue(enteredPoolReset)

        // Dynamic Island onOpenURL arrives mid-pool-reset and triggers a second concurrent resume
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        XCTAssertTrue(store.isSyncingLatestSteps, "Indicator stays active while transport reset finishes")
        let resumeTask2 = Task { @MainActor in
            await store.resumeNetworkingFromForeground()
        }

        await engine.releasePoolResetGate()
        await resumeTask1.value
        await resumeTask2.value

        for _ in 0..<80 where store.isSyncingLatestSteps || (store.stepsByCascadeId[cid]?.isEmpty ?? true) {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let resetCount = await engine.resetPoolCallCount
        let refreshCalls = await engine.refreshLatestRequests
        XCTAssertEqual(resetCount, 1, "Concurrent foreground resumes must coalesce to a single transport pool reset")
        XCTAssertFalse(refreshCalls.isEmpty, "Deep-linked chat arriving mid-reset must execute refreshLatestSteps once reset completes")
        XCTAssertFalse(store.isSyncingLatestSteps, "Syncing indicator must clear after steps arrive")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.stepIndex, 119)
    }

    @MainActor
    func testBackgroundGraceSuspensionDoesNotSuspendWhenAlreadyForegrounded() async throws {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isAppInForeground = false
        store.shortBackgroundGraceSeconds = 0.05

        var didInvokeCallback = false
        store.scheduleBackgroundSuspensionWithGrace {
            didInvokeCallback = true
        }
        // User immediately re-enters foreground via Dynamic Island before grace timer fires
        store.isAppInForeground = true

        for _ in 0..<80 where !didInvokeCallback {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        XCTAssertTrue(didInvokeCallback)
        XCTAssertFalse(
            store.isNetworkingSuspended,
            "Deferred background grace expiration must never suspend networking once the app is already in foreground"
        )
    }

    @MainActor
    func testStaleConnectGenerationSnapshotDoesNotFlipOnlineHostOffline() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isConnectingToBackend = false
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-gen-guard",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-gen-guard")!,
            isOnline: true
        )
        store.hosts = [store.activeHost]
        store.minAcceptedKmpConnectGeneration = 2

        // 1. Delayed buffered offline snapshot from earlier generation (gen 1 < minAccepted 2) must be discarded.
        store.applyKmpConnectionStateSnapshot(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isCloudOnline: false,
                isConnecting: false,
                activeHostInstanceId: "inst-gen-guard",
                activeHostName: "demo-mac",
                activeHostIsOnline: false,
                isCloudRelay: true,
                connectGeneration: 1
            )
        )
        XCTAssertTrue(store.isLiveBackendConnected, "Stale connectGeneration snapshot must not flip host offline")
        XCTAssertTrue(store.activeHost.isOnline, "Stale connectGeneration snapshot must keep activeHost online")

        // 2. Delayed buffered isConnecting=true snapshot from the same generation (gen 2) after handshake succeeded is ignored.
        store.applyKmpConnectionStateSnapshot(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isCloudOnline: false,
                isConnecting: true,
                activeHostInstanceId: "inst-gen-guard",
                activeHostName: "demo-mac",
                activeHostIsOnline: false,
                isCloudRelay: true,
                connectGeneration: 2
            )
        )
        XCTAssertTrue(store.isLiveBackendConnected)
        XCTAssertTrue(store.activeHost.isOnline)

        // 3. Genuine post-connect offline snapshot from current generation (gen 2, isConnecting=false) IS honored.
        store.applyKmpConnectionStateSnapshot(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isCloudOnline: false,
                isConnecting: false,
                activeHostInstanceId: "inst-gen-guard",
                activeHostName: "demo-mac",
                activeHostIsOnline: false,
                isCloudRelay: true,
                connectGeneration: 2
            )
        )
        XCTAssertFalse(store.isLiveBackendConnected, "Current-generation offline transition must still be honored")
        XCTAssertFalse(store.activeHost.isOnline)
    }

    @MainActor
    func testColdCacheWatermarkInvalidatesUnvisitedChatAndMergePreservesTailDespiteStaleTotalHint() {
        let cid = "cas-ios-watermark-and-tail"
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        let cachedSteps = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello"),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Stale completed reply")
            )
        ]
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Stale Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 2,
            hasResolvedTitle: true
        )

        // Mark stale before cid was ever loaded into stepsByCascadeId or syncedStepsMarkerByCascadeId.
        store.markAllStepCachesStaleForRevalidation()
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedSteps, summary: summary),
            "Unvisited disk-cached chat must bypass 0-RTT after revalidation watermark is set"
        )

        // Once validated after watermark, 0-RTT is eligible again unless summary sync is incomplete.
        store.stepCacheValidatedAtByCascadeId[cid] = Date().addingTimeInterval(1)
        XCTAssertTrue(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedSteps, summary: summary)
        )
        store.hasIncompleteSummarySync = true
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedSteps, summary: summary),
            "Incomplete summary sync must disable 0-RTT idle cache fast-path"
        )

        // Merging incoming tail [200..247] with buggy totalLengthHint == 48 must NEVER drop steps >= 48.
        let existingTail = (190..<210).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Old #\(idx)")
            )
        }
        let incomingTail = (200..<248).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "New #\(idx)")
            )
        }
        let merged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: existingTail,
            incoming: incomingTail,
            totalLengthHint: incomingTail.count,
            isSnapshotComplete: false
        )
        XCTAssertEqual(merged.first?.stepIndex, 190)
        XCTAssertEqual(merged.last?.stepIndex, 247, "Stale totalLengthHint == 48 must never truncate tail steps [200..247]")
        XCTAssertEqual(merged.count, 58)
    }

    @MainActor
    func testLocalProjectionStorePersistsHydratedTailAndPreservesExistingFullPrefix() async throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-tail-disk-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempRoot, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }

        let cidTailOnly = "cas-ios-tail-disk-persist"
        let cidPreserveFull = "cas-ios-tail-preserves-full-prefix"
        let projection = LocalProjectionStore(storageDirectory: tempRoot)

        // 1. Live tail-hydrated conversation (`first.stepIndex == 72`, 48 renderable steps) must persist to disk
        //    so a cold-started app paints immediately without a 6s blank loading screen.
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }
        store.isVerificationMode = false
        store.activeCascadeId = cidTailOnly
        let hydratedTail = (72..<120).map { idx in
            CascadeStep(
                cascadeId: cidTailOnly,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Tail step #\(idx)")
            )
        }
        XCTAssertTrue(CascadeStep.isHydratedTailSlice(in: hydratedTail))
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cidTailOnly,
                steps: hydratedTail,
                totalLength: 120,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        await store.waitForPendingStepsPersistenceForTesting(for: cidTailOnly)

        let coldReader = LocalProjectionStore(storageDirectory: tempRoot)
        let persistedTail = await coldReader.loadProjectedSteps(cascadeId: cidTailOnly)
        XCTAssertEqual(persistedTail.count, 48, "Hydrated tail slice must persist to disk for 0ms cold reopen")
        XCTAssertEqual(persistedTail.first?.stepIndex, 72)
        XCTAssertEqual(persistedTail.last?.stepIndex, 119)

        // 2. Saving a newer hydrated tail slice `[72..125]` over an existing full `0..119` disk history
        //    must preserve the earlier `0..71` prefix rather than truncating disk history.
        let fullHistory = (0..<120).map { idx in
            CascadeStep(
                cascadeId: cidPreserveFull,
                stepIndex: idx,
                type: idx == 0 ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx == 0 ? "Original prompt" : nil,
                plannerResponse: idx == 0 ? nil : PlannerResponsePayload(response: "Full reply #\(idx)")
            )
        }
        await projection.saveProjectedSteps(fullHistory, for: cidPreserveFull)

        let newerTail = (72..<126).map { idx in
            CascadeStep(
                cascadeId: cidPreserveFull,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Updated tail #\(idx)")
            )
        }
        await projection.saveProjectedSteps(newerTail, for: cidPreserveFull)

        let coldReaderFull = LocalProjectionStore(storageDirectory: tempRoot)
        let stitchedDisk = await coldReaderFull.loadProjectedSteps(cascadeId: cidPreserveFull)
        XCTAssertEqual(stitchedDisk.count, 126, "Persisting a tail slice must preserve existing 0..71 disk prefix")
        XCTAssertEqual(stitchedDisk.first?.stepIndex, 0)
        XCTAssertEqual(stitchedDisk.first?.userInput, "Original prompt")
        XCTAssertEqual(stitchedDisk.last?.stepIndex, 125)
        XCTAssertEqual(stitchedDisk.last?.plannerResponse?.response, "Updated tail #125")
    }
}
