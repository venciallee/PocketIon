import XCTest
@testable import AntigravityData

final class CircuitBreakerAndIosBudgetWiringTests: XCTestCase {

    private final class MockKmpTelemetryAndFallbackEngine: AntigravityKmpEnginePort, @unchecked Sendable {
        let engineName: String = "MockKmpTelemetryEngine"
        var supportsNativeModelCatalog: Bool = true
        var supportsNativeRepoBranches: Bool = true
        var supportsNativeAutomations: Bool = true
        var supportsNativeUserProfile: Bool = true
        var hasActiveBackendClient: Bool = true

        private let lock = NSLock()
        var telemetryByHost: [String: KmpNetworkQualitySnapshot] = [:]
        var circuitStateByHost: [String: String] = [:]
        var admitAuxiliaryByHost: [String: Bool] = [:]
        var explicitReconnectHostIds: [String?] = []
        var repoBranchesCalls: Int = 0
        var modelCatalogCalls: Int = 0
        var automationsCalls: Int = 0
        var userProfileCalls: Int = 0
        /// Answers of `fetchUserDisplayName`, first to last. No entry left means no name.
        var userDisplayNames: [String?] = []
        var onFetchUserDisplayName: (@MainActor () -> Void)? = nil
        var repoBranchesErrorToThrow: Error? = nil
        var repoBranchFailureToReport: SheetListFailure? = nil
        var repoBranchesToReturn: RepoBranchesSnapshot? = nil
        var swarmBoardFailureToReport: SheetListFailure? = nil

        func refreshSwarmBoard(cascadeId: String, forceRefresh: Bool) async -> SwarmBoardPayload? { nil }

        func swarmBoardFailure(cascadeId: String) async -> SheetListFailure? { swarmBoardFailureToReport }

        func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
            throw AntigravityRPCError.invalidEndpoint
        }
        func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
            throw AntigravityRPCError.invalidEndpoint
        }
        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            throw AntigravityRPCError.invalidEndpoint
        }
        func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
            KmpFederatedSyncResult(workspaces: [], summaries: [])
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
        func onForeground() async {}
        func disconnectAndClearCredentials() async {}

        func currentNetworkQualitySnapshot(targetHostId: String?) async -> KmpNetworkQualitySnapshot? {
            lock.withLock {
                if let key = targetHostId, let snap = telemetryByHost[key] {
                    return snap
                }
                return telemetryByHost["default"]
            }
        }

        func shouldAdmitRequest(hostId: String?, isInteractiveOrEssential: Bool) -> Bool {
            lock.withLock {
                let key = hostId ?? "default"
                if circuitStateByHost[key] == "circuit-open" {
                    return false
                }
                if !isInteractiveOrEssential {
                    return admitAuxiliaryByHost[key] ?? true
                }
                return true
            }
        }

        func hostCircuitStateLabel(hostId: String?) -> String {
            lock.withLock {
                circuitStateByHost[hostId ?? "default"] ?? "healthy"
            }
        }

        func notifyExplicitUserReconnect(hostId: String?) {
            lock.withLock {
                explicitReconnectHostIds.append(hostId)
                // As the shared core does: the next request is let through to see whether the computer answers.
                for (id, state) in circuitStateByHost where state == "circuit-open" && (hostId == nil || hostId == id) {
                    circuitStateByHost[id] = "half-open"
                }
            }
        }

        func fetchRepoBranches(repoUri: String, instanceUuidOverride: String?, forceRefresh: Bool) async throws -> RepoBranchesSnapshot? {
            let (err, stored) = lock.withLock {
                repoBranchesCalls += 1
                return (repoBranchesErrorToThrow, repoBranchesToReturn)
            }
            if let err { throw err }
            return stored // nil: EMPTY_DATA
        }

        func repoBranchFailure(repoUri: String, instanceUuid: String?) -> SheetListFailure? {
            lock.withLock { repoBranchFailureToReport }
        }

        func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? {
            lock.withLock {
                modelCatalogCalls += 1
            }
            return nil // EMPTY_DATA / temporary failure
        }

        func fetchUserDisplayName() async -> String? {
            let name: String? = lock.withLock {
                userProfileCalls += 1
                return userDisplayNames.isEmpty ? nil : userDisplayNames.removeFirst()
            }
            if let onFetchUserDisplayName {
                await onFetchUserDisplayName()
            }
            return name // nil: EMPTY_DATA
        }

        func listAutomations(includeAllOnlineLocalHosts: Bool, targetInstanceUuid: String?) async throws -> [AutomationItem]? {
            lock.withLock {
                automationsCalls += 1
            }
            return nil
        }
    }

    private final class CountingURLProtocol: URLProtocol {
        nonisolated(unsafe) static var requestCount: Int = 0
        static let lock = NSLock()

        static func reset() {
            lock.lock()
            requestCount = 0
            lock.unlock()
        }

        static func currentCount() -> Int {
            lock.lock()
            defer { lock.unlock() }
            return requestCount
        }

        override class func canInit(with request: URLRequest) -> Bool { true }
        override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

        override func startLoading() {
            Self.lock.lock()
            Self.requestCount += 1
            Self.lock.unlock()
            let resp = HTTPURLResponse(
                url: request.url ?? URL(string: "http://127.0.0.1:42998")!,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json"]
            )!
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data("{}".utf8))
            client?.urlProtocolDidFinishLoading(self)
        }

        override func stopLoading() {}
    }

    @MainActor
    private func makeTestStore(kmpEngine: (any AntigravityKmpEnginePort)? = nil) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("cb-ios-wiring-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.kmpEngine = kmpEngine
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        return store
    }

    func testConservativeColdStartAndCanonicalSampleMatrixMatchKmpParity() {
        let now: TimeInterval = 5_000.0
        let tracker = AdaptiveNetworkQualityTracker(clock: { now })

        // 1. 0 samples / 0ms starts conservatively at NORMAL_WIFI (NEVER EXCELLENT_WIFI!).
        XCTAssertEqual(tracker.currentControlEwmaRttMs(), 0)
        XCTAssertEqual(tracker.controlRttSampleCount(), 0)
        tracker.recordControlRttSample(rttMs: 0)
        XCTAssertEqual(tracker.controlRttSampleCount(), 0, "0ms unmeasured RTT must be ignored and must not fabricate a sample")
        XCTAssertEqual(tracker.currentControlEwmaRttMs(), 0)
        let coldStart = tracker.classify(
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(coldStart.tier, .normalWiFi, "0ms/0-sample cold start must be NORMAL_WIFI, never EXCELLENT_WIFI")
        XCTAssertEqual(coldStart.initialWindowSteps, 80)
        XCTAssertEqual(coldStart.historyPageSteps, 90)
        XCTAssertEqual(coldStart.ordinaryReadConcurrency, 2)

        // Congestion controller with 0ms default signal also stays conservatively at NORMAL_WIFI.
        let controller = AdaptiveCongestionController(clockMs: { 5_000_000 })
        let coldDecision = controller.evaluate(signals: CongestionSignals(controlRttMs: 0), nowMs: 5_000_000)
        XCTAssertEqual(coldDecision.rawTargetTier, .normalWiFi)
        XCTAssertEqual(coldDecision.effectiveTier, .normalWiFi)

        // 2. Canonical injected sample matrix (exact parity with KMP CircuitBreakerAndIosBudgetWiringTest):
        tracker.recordControlRttSample(rttMs: 120, targetId: "demo-mac-b")
        let fastWifi = tracker.classifyForTarget(
            targetId: "demo-mac-b",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(fastWifi.tier, .excellentWiFi)
        XCTAssertEqual(fastWifi.initialWindowSteps, 100)
        XCTAssertEqual(fastWifi.historyPageSteps, 120)
        XCTAssertEqual(fastWifi.ordinaryReadConcurrency, 3)

        let cellular = tracker.classifyForTarget(
            targetId: "demo-mac-b",
            isReachable: true,
            isExpensiveOrCellular: true,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(cellular.tier, .cellular5G)
        XCTAssertEqual(cellular.initialWindowSteps, 60)
        XCTAssertEqual(cellular.historyPageSteps, 60)
        XCTAssertEqual(cellular.ordinaryReadConcurrency, 2)

        tracker.recordControlRttSample(rttMs: 1_500, targetId: "demo-mac-slow")
        let weak = tracker.classifyForTarget(
            targetId: "demo-mac-slow",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(weak.tier, .weak)
        XCTAssertEqual(weak.initialWindowSteps, 15)
        XCTAssertEqual(weak.historyPageSteps, 10)
        XCTAssertEqual(weak.ordinaryReadConcurrency, 1)
        XCTAssertFalse(weak.allowBackgroundPreload)

        // 3. Per-target TEMPORARILY_UNREACHABLE -> cache-only until half-open probe succeeds; peer Host B unaffected.
        tracker.setTargetTemporarilyUnreachable(targetId: "demo-mac-a", unreachable: true)
        let unreachableA = tracker.classifyForTarget(
            targetId: "demo-mac-a",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(unreachableA.tier, .temporarilyUnreachable)
        XCTAssertTrue(unreachableA.isCacheOnly)
        XCTAssertEqual(unreachableA.ordinaryReadConcurrency, 0)
        XCTAssertFalse(unreachableA.allowBackgroundPreload)

        let stillHealthyB = tracker.classifyForTarget(
            targetId: "demo-mac-b",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(stillHealthyB.tier, .excellentWiFi)

        // Half-open probe succeeds with 180ms RTT -> exits TEMPORARILY_UNREACHABLE.
        tracker.recordControlRttSample(rttMs: 180, targetId: "demo-mac-a")
        let recoveredA = tracker.classifyForTarget(
            targetId: "demo-mac-a",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            now: now
        )
        XCTAssertEqual(recoveredA.tier, .excellentWiFi)
        XCTAssertFalse(recoveredA.isCacheOnly)
    }

    @MainActor
    func testKmpNetworkQualityTelemetryBridgeAndPerHostCircuitIsolationOnIos() async {
        let mockEngine = MockKmpTelemetryAndFallbackEngine()
        mockEngine.circuitStateByHost["demo-mac-a"] = "circuit-open"
        mockEngine.circuitStateByHost["demo-mac-b"] = "healthy"
        mockEngine.telemetryByHost["demo-mac-a"] = KmpNetworkQualitySnapshot(
            tier: .temporarilyUnreachable,
            controlEwmaRttMs: 2_800,
            controlRttSampleCount: 3,
            ttfbEwmaMs: 3_000,
            throughputBytesPerSec: 0,
            timeoutRate: 0.5,
            isTunnelDegraded: true,
            circuitStateLabel: "circuit-open",
            budget: NetworkQualityBudget.forTier(.temporarilyUnreachable)
        )
        mockEngine.telemetryByHost["demo-mac-b"] = KmpNetworkQualitySnapshot(
            tier: .excellentWiFi,
            controlEwmaRttMs: 95,
            controlRttSampleCount: 4,
            ttfbEwmaMs: 110,
            throughputBytesPerSec: 4_000_000,
            timeoutRate: 0.0,
            isTunnelDegraded: false,
            circuitStateLabel: "healthy",
            budget: NetworkQualityBudget.forTier(.excellentWiFi)
        )

        let store = makeTestStore(kmpEngine: mockEngine)
        _ = await store.syncAdaptiveNetworkQualityFromKmp(targetHostId: "demo-mac-a")
        _ = await store.syncAdaptiveNetworkQualityFromKmp(targetHostId: "demo-mac-b")

        let budgetA = store.currentNetworkBudget(forTarget: "demo-mac-a")
        let budgetB = store.currentNetworkBudget(forTarget: "demo-mac-b")
        XCTAssertEqual(budgetA.tier, .temporarilyUnreachable)
        XCTAssertTrue(budgetA.isCacheOnly)
        XCTAssertEqual(budgetB.tier, .excellentWiFi)
        XCTAssertEqual(budgetB.ordinaryReadConcurrency, 3)
        XCTAssertTrue(store.shouldShedAuxiliaryMetadata(forTarget: "demo-mac-a"))
        XCTAssertFalse(store.shouldShedAuxiliaryMetadata(forTarget: "demo-mac-b"))
    }

    /// After a load that failed the engine answers with the rows it has. The sheet shows them and still says why they
    /// aren't new.
    @MainActor
    func testRowsTheEngineHadAnywayDoNotHideThatTheLoadFailed() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        let store = makeTestStore(kmpEngine: engine)
        store.isLiveBackendConnected = true
        let repo = "file:///Users/dev/workspace/demo-repo"
        engine.repoBranchesToReturn = RepoBranchesSnapshot(
            repoUri: repo, branches: [RepoBranchInfo(name: "main", isCurrentBranch: true), RepoBranchInfo(name: "feat/a")]
        )
        let key = RepoBranchesSnapshot.cacheKey(repoUri: repo, instanceUuid: "demo-mac-a")
        for kind in [SheetListFailure.Kind.noAnswer, .signIn] {
            engine.repoBranchFailureToReport = SheetListFailure(kind: kind)
            let rows = await store.refreshRepoBranches(
                repoUri: repo, instanceUuidOverride: "demo-mac-a", forceRefresh: true
            )
            XCTAssertEqual(rows?.branches.count, 2)
            XCTAssertEqual(store.repoBranchFailureByKey[key]?.kind, kind)
        }
        engine.repoBranchFailureToReport = nil
        await store.refreshRepoBranches(repoUri: repo, instanceUuidOverride: "demo-mac-a", forceRefresh: true)
        XCTAssertNil(store.repoBranchFailureByKey[key])
    }

    @MainActor
    func testEmptyKmpResultOrTimeoutDoesNotTriggerDuplicateSwiftRpcFallback() async {
        CountingURLProtocol.reset()
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [CountingURLProtocol.self]
        let mockSession = URLSession(configuration: config)

        let mockEngine = MockKmpTelemetryAndFallbackEngine()
        let store = makeTestStore(kmpEngine: mockEngine)
        let host = RemoteHostInstance(
            instanceId: "demo-mac-a",
            hostname: "Demo Mac A",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42998")!,
            isOnline: true
        )
        store.activeHost = host
        store.hosts = [host]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "demo-csrf",
            urlSession: mockSession
        )

        // 1. KMP returns EMPTY_DATA (nil) for GetRepoInfos -> ZERO duplicate Swift RPCs!
        _ = await store.refreshRepoBranches(
            repoUri: "file:///Users/dev/workspace/demo-repo",
            instanceUuidOverride: "demo-mac-a",
            forceRefresh: true
        )
        XCTAssertEqual(mockEngine.repoBranchesCalls, 1)
        XCTAssertEqual(CountingURLProtocol.currentCount(), 0, "EMPTY_DATA from KMP must NOT trigger duplicate Swift GetRepoInfos RPC")
        let branchKey = RepoBranchesSnapshot.cacheKey(repoUri: "file:///Users/dev/workspace/demo-repo", instanceUuid: "demo-mac-a")
        XCTAssertNil(store.repoBranchFailureByKey[branchKey], "A folder without a repository isn't a failure")

        // The engine swallows a refused session and answers nothing: the sheet still has to hear about it.
        mockEngine.repoBranchFailureToReport = SheetListFailure(kind: .signIn)
        _ = await store.refreshRepoBranches(
            repoUri: "file:///Users/dev/workspace/demo-repo",
            instanceUuidOverride: "demo-mac-a",
            forceRefresh: true
        )
        XCTAssertEqual(store.repoBranchFailureByKey[branchKey]?.kind, .signIn)

        // 2. KMP throws TEMPORARY_FAILURE (504 timeout) -> ZERO duplicate Swift RPCs & host stays online!
        mockEngine.repoBranchesErrorToThrow = AntigravityRPCError.httpError(statusCode: 504, body: "Gateway Timeout")
        _ = await store.refreshRepoBranches(
            repoUri: "file:///Users/dev/workspace/demo-repo",
            instanceUuidOverride: "demo-mac-a",
            forceRefresh: true
        )
        XCTAssertEqual(mockEngine.repoBranchesCalls, 3)
        XCTAssertEqual(store.repoBranchFailureByKey[branchKey]?.kind, .noAnswer)
        XCTAssertEqual(CountingURLProtocol.currentCount(), 0, "TEMPORARY_FAILURE from KMP must NOT trigger duplicate Swift GetRepoInfos RPC")
        XCTAssertTrue(store.isLiveBackendConnected, "GetRepoInfos timeout must NEVER vote host offline")

        // 3. KMP returns nil for user profile & automations -> ZERO duplicate Swift RPCs!
        await store.refreshUserProfile()
        await store.refreshAutomations(silent: false)
        XCTAssertEqual(mockEngine.userProfileCalls, 1)
        XCTAssertEqual(mockEngine.automationsCalls, 1)
        XCTAssertEqual(CountingURLProtocol.currentCount(), 0, "EMPTY_DATA from KMP must NOT trigger duplicate Swift profile/automations RPC")

        // 4. Verify explicit classification: ONLY CAPABILITY_UNSUPPORTED allows Swift fallback.
        XCTAssertFalse(
            AntigravitySessionStore.classifyKmpFallbackReason(
                hasKmpEngine: true,
                kmpSupportsCapability: true,
                kmpHasActiveClient: true,
                returnedEmptyOrNil: true
            ).allowsSwiftRpcFallback
        )
        XCTAssertFalse(
            AntigravitySessionStore.classifyKmpFallbackReason(
                hasKmpEngine: true,
                kmpSupportsCapability: true,
                kmpHasActiveClient: true,
                returnedEmptyOrNil: false,
                error: AntigravityRPCError.httpError(statusCode: 504, body: "timed out")
            ).allowsSwiftRpcFallback
        )
        XCTAssertTrue(
            AntigravitySessionStore.classifyKmpFallbackReason(
                hasKmpEngine: true,
                kmpSupportsCapability: false,
                kmpHasActiveClient: true,
                returnedEmptyOrNil: true
            ).allowsSwiftRpcFallback
        )
        XCTAssertTrue(
            AntigravitySessionStore.classifyKmpFallbackReason(
                hasKmpEngine: true,
                kmpSupportsCapability: true,
                kmpHasActiveClient: true,
                returnedEmptyOrNil: false,
                error: AntigravityRPCError.httpError(statusCode: 501, body: "unimplemented")
            ).allowsSwiftRpcFallback
        )
    }

    @MainActor
    func testStaleOfflineGuardsSingleHostIsolationStaleRunningCopyAndAutoClearOnRecovery() {
        let store = makeTestStore()
        let hostA = RemoteHostInstance(
            instanceId: "demo-mac-a",
            hostname: "Demo Mac A",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-mac-a")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "demo-mac-b",
            hostname: "Demo Mac B",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-mac-b")!,
            isOnline: true
        )
        store.activeHost = hostA
        store.hosts = [hostA, hostB]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "demo-mac-a", name: "Demo Mac A", version: "2.40.0", status: .connected),
            RelayInstanceInfo(uuid: "demo-mac-b", name: "Demo Mac B", version: "2.40.0", status: .connected),
        ]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true

        let runningOnA = CascadeSummary(
            cascadeId: "cas-run-a",
            title: "Long Build Task",
            projectSlug: "demo-repo",
            workspaceUri: "file:///Users/dev/workspace/demo-repo",
            status: .inProgress,
            stepCount: 9,
            statusSubtitle: "Running · Step 9",
            originInstanceUuid: "demo-mac-a",
            originHostName: "Demo Mac A"
        )
        store.summaries = [runningOnA]

        // Format check for both EN and ZH stale running copy.
        XCTAssertEqual(
            AntigravitySessionStore.formatStaleRunningStatusSubtitle(for: runningOnA, isHostOnline: false, preferChinese: false),
            "Last synced while running"
        )
        XCTAssertEqual(
            AntigravitySessionStore.formatStaleRunningStatusSubtitle(for: runningOnA, isHostOnline: false, preferChinese: true),
            "上次同步时任务正在运行"
        )
        XCTAssertEqual(
            AntigravitySessionStore.formatStaleRunningStatusSubtitle(for: runningOnA, isHostOnline: true, preferChinese: false),
            "Running · Step 9"
        )

        // Stale failure started before newer online confirmation MUST be rejected!
        let confirmedAt = Date(timeIntervalSince1970: 1_750_000_100)
        store.recordConfirmedHostOnline("demo-mac-a", at: confirmedAt)
        store.markLocalHostOffline(
            instanceUuid: "demo-mac-a",
            hostname: "Demo Mac A",
            error: AntigravityRPCError.httpError(statusCode: 504, body: "old timeout"),
            operationStartedAt: confirmedAt.addingTimeInterval(-5.0),
            expectedGeneration: store.hostSwitchGeneration
        )
        XCTAssertTrue(store.isLocalHostOnline(instanceId: "demo-mac-a", hostname: "Demo Mac A"))

        // Current single-host failure marks ONLY Host A offline (Host B stays online) and updates running copy.
        store.repoBranchFailureByKey["demo-mac-a|demo-repo"] = SheetListFailure(kind: .noAnswer)
        store.markLocalHostOffline(
            instanceUuid: "demo-mac-a",
            hostname: "Demo Mac A",
            error: AntigravityRPCError.httpError(statusCode: 400, body: "INSTANCE_NOT_REGISTERED"),
            operationStartedAt: confirmedAt.addingTimeInterval(5.0),
            expectedGeneration: store.hostSwitchGeneration
        )
        XCTAssertFalse(store.isLocalHostOnline(instanceId: "demo-mac-a", hostname: "Demo Mac A"))
        XCTAssertTrue(
            store.isLocalHostOnline(instanceId: "demo-mac-b", hostname: "Demo Mac B"),
            "Host A failure must NEVER mark peer Host B offline"
        )
        XCTAssertEqual(store.summaries.first?.status, .unspecified)
        XCTAssertEqual(store.summaries.first?.statusSubtitle, "Last synced while running")

        // Recovery auto-clears stale errors and clears TEMPORARILY_UNREACHABLE.
        store.markBackendReconnected()
        XCTAssertNil(store.connectionErrorText)
        XCTAssertNil(store.automationsErrorText)
        XCTAssertTrue(store.repoBranchFailureByKey.isEmpty)
        XCTAssertFalse(store.adaptiveNetworkTracker.isTargetTemporarilyUnreachable(targetId: "demo-mac-a"))
    }

    @MainActor
    func testBranchesRefusedThroughTheKmpEngineAreMarkedAsRefused() async {
        let repo = "file:///Users/dev/workspace/sample-svc"
        let key = RepoBranchesSnapshot.cacheKey(repoUri: repo, instanceUuid: nil)
        for refusal in [
            AntigravityRPCError.unauthorized("sign in again"),
            AntigravityRPCError.httpError(statusCode: 401, body: ""),
            AntigravityRPCError.httpError(statusCode: 403, body: "")
        ] {
            let engine = MockKmpTelemetryAndFallbackEngine()
            engine.repoBranchesErrorToThrow = refusal
            let store = makeTestStore(kmpEngine: engine)
            await store.refreshRepoBranches(repoUri: repo, forceRefresh: true)
            XCTAssertEqual(store.repoBranchFailureByKey[key]?.kind, .signIn, "\(refusal)")

            engine.repoBranchesErrorToThrow = AntigravityRPCError.httpError(statusCode: 502, body: "")
            await store.refreshRepoBranches(repoUri: repo, forceRefresh: true)
            XCTAssertEqual(store.repoBranchFailureByKey[key]?.kind, .noAnswer)
        }
    }

    /// “No Swarm yet” may only be said once the computer has answered. Which answer is which decides the shared store
    /// (`ListLoadFailureTest.kt`).
    @MainActor
    func testASwarmThatCouldNotBeReadIsNotAMissingSwarm() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        let store = makeTestStore(kmpEngine: engine)
        store.activeCascadeId = "cas-swarm"

        for kind in [SheetListFailure.Kind.signIn, .other, .noAnswer] {
            let failure = SheetListFailure(kind: kind, detail: "host error", isHostRefusal: false)
            engine.swarmBoardFailureToReport = failure
            await store.refreshSwarmBoard(forceRefresh: true)
            XCTAssertEqual(store.swarmBoardFailure, failure, "As the engine wrote it down")
            XCTAssertFalse(store.isRefreshingSwarmBoard)
        }

        engine.swarmBoardFailureToReport = nil
        await store.refreshSwarmBoard(forceRefresh: true)
        XCTAssertNil(store.swarmBoardFailure)
    }

    @MainActor
    func testRetryAsksForTheBranchesOfAComputerThatWasNotAskedForAWhile() async {
        let repo = "file:///Users/dev/workspace/sample-svc"
        let engine = MockKmpTelemetryAndFallbackEngine()
        engine.circuitStateByHost = ["demo-mac-a": "circuit-open", "demo-mac-b": "circuit-open"]
        let store = makeOnlineStore(kmpEngine: engine)
        store.adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: "demo-mac-a", unreachable: true)

        await store.refreshRepoBranches(repoUri: repo, instanceUuidOverride: "demo-mac-a", forceRefresh: true)
        XCTAssertEqual(engine.repoBranchesCalls, 0)

        store.askAgainNow(instanceId: "demo-mac-a")
        await store.refreshRepoBranches(repoUri: repo, instanceUuidOverride: "demo-mac-a", forceRefresh: true)
        XCTAssertEqual(engine.repoBranchesCalls, 1)
        XCTAssertEqual(engine.hostCircuitStateLabel(hostId: "demo-mac-b"), "circuit-open", "Nobody asked for that one")

        store.adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: "demo-mac-a", unreachable: true)
        store.askAgainNow()
        XCTAssertEqual(engine.hostCircuitStateLabel(hostId: "demo-mac-b"), "half-open", "Without a name it is all of them")
        XCTAssertFalse(store.adaptiveNetworkTracker.isTargetTemporarilyUnreachable(targetId: "demo-mac-a"))
    }

    // MARK: - Missing name in the Home greeting

    @MainActor
    private func makeOnlineStore(kmpEngine: MockKmpTelemetryAndFallbackEngine) -> AntigravitySessionStore {
        let store = makeTestStore(kmpEngine: kmpEngine)
        let host = RemoteHostInstance(
            instanceId: "demo-mac-a",
            hostname: "Demo Mac A",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42998")!,
            isOnline: true
        )
        store.activeHost = host
        store.hosts = [host]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        return store
    }

    @MainActor
    func testMissingNameIsReadAfterASlowHandshake() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        engine.userDisplayNames = ["Vencial Lee"]
        let store = makeOnlineStore(kmpEngine: engine)
        store.recordSwiftTransportLatencySample(latencyMs: 12_000, targetHostId: "demo-mac-a")
        XCTAssertTrue(store.shouldShedAuxiliaryMetadata(forTarget: "demo-mac-a"), "A slow handshake must rate the link as very weak")

        await store.refreshUserProfile()
        XCTAssertEqual(store.userDisplayName, "Vencial")

        // A known name can wait for a better link.
        await store.refreshUserProfile()
        XCTAssertEqual(engine.userProfileCalls, 1)
    }

    @MainActor
    func testMissingNameIsReadInLowPowerMode() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        engine.userDisplayNames = ["Vencial Lee"]
        let store = makeOnlineStore(kmpEngine: engine)
        store.lowPowerModeOverrideForTesting = true

        await store.refreshUserProfile()
        XCTAssertEqual(store.userDisplayName, "Vencial")
    }

    @MainActor
    func testMissingNameIsNotReadWhileTheHostCannotAnswer() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        engine.circuitStateByHost["demo-mac-a"] = "circuit-open"
        let store = makeOnlineStore(kmpEngine: engine)
        await store.refreshUserProfile()

        engine.circuitStateByHost = [:]
        store.isDeviceNetworkReachable = false
        await store.refreshUserProfile()
        XCTAssertEqual(engine.userProfileCalls, 0)
    }

    @MainActor
    func testSyncAsksAgainForAMissingName() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        engine.userDisplayNames = [nil, "Vencial Lee"]
        let store = makeOnlineStore(kmpEngine: engine)
        await store.refreshUserProfile()
        XCTAssertNil(store.userDisplayName)

        let nameArrived = expectation(description: "The sync asks for the name again")
        engine.onFetchUserDisplayName = { nameArrived.fulfill() }
        await store.refreshWorkspacesAndSummaries(forceFullSync: true)
        await fulfillment(of: [nameArrived], timeout: 5)
        for _ in 0..<200 where store.userDisplayName == nil {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        XCTAssertEqual(store.userDisplayName, "Vencial")

        // Once the name is known, a sync does not ask for it.
        await store.refreshWorkspacesAndSummaries(forceFullSync: true)
        XCTAssertEqual(engine.userProfileCalls, 2)
    }

    @MainActor
    func testLateNameIsDroppedAfterTheConnectionChanged() async {
        let engine = MockKmpTelemetryAndFallbackEngine()
        engine.userDisplayNames = ["Vencial Lee"]
        let store = makeOnlineStore(kmpEngine: engine)
        engine.onFetchUserDisplayName = { store.hostSwitchGeneration &+= 1 }
        await store.refreshUserProfile()
        XCTAssertNil(store.userDisplayName)
    }
}
