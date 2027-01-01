import XCTest
@testable import AntigravityData

/// The shared core answers an All Hosts refresh after the active host and refreshes the others in the
/// background. Treating those as missing made the app repeat the full sync every few seconds.
@MainActor
final class AllHostsBackgroundSyncTests: XCTestCase {
    private static let activeId = "host-active-demo"
    private static let peerId = "host-peer-demo"

    func testFullSyncIsCompleteWhenOtherHostsRefreshInBackground() async {
        let store = makeStore(result: Self.activeHostResult(backgroundPeers: [Self.peerId], cloudInBackground: true))

        await store.refreshWorkspacesAndSummaries(forceFullSync: true, skipRelayMetadataProbe: true, silent: true)

        XCTAssertFalse(store.hasIncompleteSummarySync)
        XCTAssertLessThan(Date().timeIntervalSince(store.lastFullSyncAt), 5)
    }

    func testFullSyncStaysIncompleteWhenAReachableHostIsReallyMissing() async {
        let store = makeStore(result: Self.activeHostResult(backgroundPeers: [], cloudInBackground: false))

        await store.refreshWorkspacesAndSummaries(forceFullSync: true, skipRelayMetadataProbe: true, silent: true)

        XCTAssertTrue(store.hasIncompleteSummarySync)
    }

    func testScopedRefreshIsCompleteWhenOtherHostsRefreshInBackground() async {
        let store = makeStore(result: Self.activeHostResult(backgroundPeers: [Self.peerId], cloudInBackground: true))

        let didRefresh = await store.refreshConversationsForHostScope(.allHosts, forceFullSync: true)

        XCTAssertTrue(didRefresh)
        XCTAssertFalse(store.hasIncompleteSummarySync)
    }

    /// The cloud can't answer for a computer that is online: its list on the phone is still the old one.
    func testAPullSaysSoWhenOnlyTheCloudAnswered() async {
        let store = makeStore(result: Self.cloudResult())
        await store.refreshFromHomePull()
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn’t refresh")

        let quiet = makeStore(result: Self.cloudResult(computerInBackground: true))
        await quiet.refreshFromHomePull()
        XCTAssertNil(quiet.currentActionFeedback, "The computer is asked in the background")
    }

    /// Only the pull is that strict. Whoever else refreshes all computers got an answer.
    func testARefreshOfAllComputersIsDoneWhenOnlyTheCloudAnswered() async {
        let store = makeStore(result: Self.cloudResult())
        let didRefresh = await store.refreshConversationsForHostScope(.allHosts, forceFullSync: true)
        XCTAssertTrue(didRefresh)
    }

    func testAFailedPullOnTheComputersSaysSoWithRetry() async {
        let store = makeStore(result: Self.cloudResult(), probeError: AntigravityRPCError.httpError(statusCode: 500, body: ""))
        await store.refreshHostsFromPull()
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn’t refresh")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Retry")
        XCTAssertNil(store.pulledReconnect)

        let fine = makeStore(result: Self.cloudResult())
        await fine.refreshHostsFromPull()
        XCTAssertNil(fine.currentActionFeedback)

        let noNetwork = makeStore(result: Self.cloudResult(), probeError: AntigravityRPCError.httpError(statusCode: 500, body: ""))
        noNetwork.isDeviceNetworkReachable = false
        await noNetwork.refreshHostsFromPull()
        XCTAssertNil(noNetwork.currentActionFeedback, "The page says that there is no network")
    }

    func testCloudOnlyPassKeepsWaitingForAMissingHost() async {
        let store = makeStore(result: Self.cloudResult())
        store.hasIncompleteSummarySync = true

        await store.refreshWorkspacesAndSummaries(
            forceFullSync: true,
            skipRelayMetadataProbe: true,
            targetScope: .antigravityCloud,
            silent: true
        )

        XCTAssertTrue(store.hasIncompleteSummarySync, "The missing Desktop host was not asked")
        XCTAssertLessThan(Date().timeIntervalSince(store.lastCloudActiveSyncAt), 5)
    }

    func testCloudPassCompletesTheCloudScope() async {
        let store = makeStore(result: Self.cloudResult())
        store.selectedHostScope = .antigravityCloud
        store.hasIncompleteSummarySync = true

        await store.refreshWorkspacesAndSummaries(forceFullSync: true, skipRelayMetadataProbe: true, silent: true)

        XCTAssertFalse(store.hasIncompleteSummarySync)
    }

    func testCloudSyncFailureStaysSilentInBackgroundAndToastsOnPull() async {
        let failedCloud = KmpFederatedSyncResult(
            workspaces: [],
            summaries: [],
            availableRelayInstances: [
                RelayInstanceInfo(uuid: Self.activeId, name: "demo-active", version: "2.38.0", status: .connected)
            ],
            succeededInstanceUuids: [],
            cloudSucceeded: false,
            latencyMs: 25
        )
        let store = makeStore(result: failedCloud)
        store.selectedHostScope = .antigravityCloud
        store.isCloudOnline = true

        await store.refreshWorkspacesAndSummaries(forceFullSync: true, skipRelayMetadataProbe: true, silent: true)
        XCTAssertNil(store.connectionErrorText, "Background Cloud sync failure must not show a persistent Home banner")
        XCTAssertNil(store.currentActionFeedback)

        await store.refreshFromHomePull()
        XCTAssertNil(store.connectionErrorText)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn’t refresh")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Retry")
    }

    func testIncompleteSyncRetriesBackOffToOneMinute() {
        let waits = (0..<6).map(ConnectionPowerPolicy.incompleteSyncRetryInterval(attempt:))
        XCTAssertEqual(waits, [10, 20, 40, 60, 60, 60])
    }

    private func makeStore(result: KmpFederatedSyncResult, probeError: Error? = nil) -> AntigravitySessionStore {
        let relayURL = URL(string: "https://antigravity.google.com/r/\(Self.activeId)")!
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: Self.activeId,
                hostname: "demo-active",
                version: "2.38.0",
                channel: .cloudRelay,
                endpointURL: relayURL,
                isOnline: true,
                latencyMs: 30
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: AllHostsEngineDouble(result: result, probeError: probeError),
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.selectedHostScope = .allHosts
        store.availableRelayInstances = result.availableRelayInstances
        store.lastFullSyncAt = .distantPast
        return store
    }

    private static func cloudResult(computerInBackground: Bool = false) -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(
            workspaces: [],
            summaries: [],
            availableRelayInstances: [
                RelayInstanceInfo(uuid: activeId, name: "demo-active", version: "2.38.0", status: .connected)
            ],
            succeededInstanceUuids: [],
            cloudSucceeded: true,
            latencyMs: 25,
            backgroundSyncInstanceUuids: computerInBackground ? [activeId] : []
        )
    }

    private static func activeHostResult(
        backgroundPeers: [String],
        cloudInBackground: Bool
    ) -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(
            workspaces: [],
            summaries: [
                CascadeSummary(
                    cascadeId: "chat-active",
                    title: "Demo",
                    workspaceUri: "file:///demo",
                    status: .done,
                    stepCount: 2,
                    originInstanceUuid: activeId,
                    originHostName: "demo-active"
                )
            ],
            availableRelayInstances: [
                RelayInstanceInfo(uuid: activeId, name: "demo-active", version: "2.38.0", status: .connected),
                RelayInstanceInfo(uuid: peerId, name: "demo-peer", version: "2.38.0", status: .connected)
            ],
            succeededInstanceUuids: [activeId],
            latencyMs: 25,
            authoritativeSummaryInstanceUuids: [activeId],
            authoritativeWorkspaceInstanceUuids: [activeId],
            backgroundSyncInstanceUuids: backgroundPeers,
            cloudSyncsInBackground: cloudInBackground
        )
    }
}

private final class AllHostsEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
    private let result: KmpFederatedSyncResult
    private let probeError: Error?

    init(result: KmpFederatedSyncResult, probeError: Error? = nil) {
        self.result = result
        self.probeError = probeError
    }

    var engineName: String { "AllHostsEngineDouble" }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        if let probeError { throw probeError }
        return HostReachabilityProbeResult(latencyMs: 20, availableRelayInstances: result.availableRelayInstances)
    }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { result }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "chat-new" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
