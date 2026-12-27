import XCTest
@testable import AntigravityData

/// Automation failures must be visible: a host that could not be read keeps its last known list, a refused
/// "Run Now" says why, and an accepted run that the host has not reported yet is not shown as finished.
@MainActor
final class AutomationFailureReportingTests: XCTestCase {
    private static let hostA = "host-a-demo"
    private static let hostB = "host-b-demo"
    private static let cloud = DirectOnePlatformCodec.cloudTriggerOriginUuid

    func testUnreachableHostKeepsItsLastKnownAutomationsAndIsNamed() async {
        let itemA = Self.item("auto-a", host: Self.hostA)
        let itemB = Self.item("auto-b", host: Self.hostB)
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [itemA, itemB])),
            .success(AutomationListResult(
                items: [itemA],
                unavailableHosts: [UnavailableAutomationHost(instanceUuid: Self.hostB, name: "Demo B")]
            )),
            .success(AutomationListResult(items: [itemA])),
        ]))

        await store.refreshAutomations()
        XCTAssertEqual(store.unavailableAutomationHostNames, [])

        await store.refreshAutomations()
        XCTAssertEqual(store.automations.map(\.id), ["auto-a", "auto-b"])
        XCTAssertEqual(store.unavailableAutomationHostNames, ["Demo B"])

        // Once the host answers again, an automation deleted there really disappears.
        await store.refreshAutomations()
        XCTAssertEqual(store.automations.map(\.id), ["auto-a"])
        XCTAssertEqual(store.unavailableAutomationHostNames, [])
    }

    func testListIsNotReportedAsLoadedUntilAHostHasAnswered() async {
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .failure(AntigravityRPCError.httpError(statusCode: 503, body: "unavailable")),
            .success(AutomationListResult(items: [])),
        ]))

        await store.refreshAutomations()
        XCTAssertFalse(store.hasLoadedAutomations)
        XCTAssertFalse((store.automationsErrorText ?? "").isEmpty)

        await store.refreshAutomations()
        XCTAssertTrue(store.hasLoadedAutomations)
        XCTAssertNil(store.automationsErrorText)
    }

    /// A computer that recovers is only asked for what someone waits for: the pull and Retry, not the quiet read.
    func testOnlyAReadSomeoneWaitsForAsksARecoveringHost() async {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: []))])
        let store = makeStore(engine)

        await store.refreshAutomations(silent: true, isScreenVisible: true)
        await store.refreshAutomations()
        await store.refreshAutomationsFromPull()

        XCTAssertEqual(engine.userWaits, [false, true, true])
    }

    func testExpiredSignInIsSurfacedEvenOnASilentRefresh() async {
        let store = makeStore(
            AutomationEngineDouble(listOutcomes: [.failure(AntigravityRPCError.unauthorized("Unauthenticated"))]),
            automations: [Self.item("auto-a", host: Self.hostA)]
        )

        await store.refreshAutomations(silent: true, isScreenVisible: true)

        XCTAssertTrue(store.isAutomationsAuthExpired)
        XCTAssertFalse((store.automationsErrorText ?? "").isEmpty)
        XCTAssertEqual(store.automations.map(\.id), ["auto-a"])
    }

    /// A computer that answers other requests can still refuse this list, and connecting again changes nothing about it.
    func testARefusedListStaysRefusedUntilItIsReadAgain() async {
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .failure(AntigravityRPCError.unauthorized("Unauthenticated")),
            .failure(AntigravityRPCError.httpError(statusCode: 500, body: "internal")),
            .failure(AntigravityRPCError.httpError(statusCode: 403, body: "denied")),
            .success(AutomationListResult(items: [])),
        ]))

        await store.refreshAutomations()
        XCTAssertEqual(store.automationsLoadFailure?.kind, .signIn)
        store.isAutomationsAuthExpired = false  // What a new connection does.
        XCTAssertEqual(store.automationsLoadFailure?.kind, .signIn)

        await store.refreshAutomations()
        XCTAssertTrue(store.didLastAutomationsReadFail)
        XCTAssertEqual(store.automationsLoadFailure?.kind, .other, "The last answer was an error and not a refusal")

        await store.refreshAutomations()
        XCTAssertEqual(store.automationsLoadFailure?.kind, .signIn)

        await store.refreshAutomations()
        XCTAssertFalse(store.didLastAutomationsReadFail)
        XCTAssertNil(store.automationsLoadFailure)
    }

    /// The rows stay, and one toast says that they aren't new.
    func testAFailedPullSaysSoInAToastWithRetry() async throws {
        let item = Self.item("auto-a", host: Self.hostA)
        let engine = AutomationEngineDouble(listOutcomes: [
            .failure(AntigravityRPCError.httpError(statusCode: 500, body: "internal")),
            .success(AutomationListResult(items: [item, Self.item("auto-b", host: Self.hostA)])),
        ])
        let store = makeStore(engine, automations: [item])
        store.actionFeedbackAutoDismissEnabled = false

        await store.refreshAutomationsFromPull()
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn’t refresh")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Retry")
        XCTAssertNil(store.automationsErrorText, "Not a banner as well")
        XCTAssertEqual(store.automations.map(\.id), ["auto-a"])
        XCTAssertFalse(store.isLoadingAutomations)

        store.invokeCurrentActionFeedbackAction()
        try await waitUntil { store.automations.count == 2 }
        XCTAssertNil(store.currentActionFeedback)
    }

    func testAPullOnAnEmptyPageOrWithAnExpiredSignInLeavesTheWordsToThePage() async {
        let empty = makeStore(AutomationEngineDouble(listOutcomes: [
            .failure(AntigravityRPCError.httpError(statusCode: 500, body: "internal")),
        ]))
        await empty.refreshAutomationsFromPull()
        XCTAssertNotNil(empty.automationsErrorText)
        XCTAssertNil(empty.currentActionFeedback)

        let expired = makeStore(
            AutomationEngineDouble(listOutcomes: [.failure(AntigravityRPCError.unauthorized("Unauthenticated"))]),
            automations: [Self.item("auto-a", host: Self.hostA)]
        )
        await expired.refreshAutomationsFromPull()
        XCTAssertTrue(expired.isAutomationsAuthExpired)
        XCTAssertNotNil(expired.automationsErrorText)
        XCTAssertNil(expired.currentActionFeedback)
    }

    func testAcceptedRunWithoutAReportSaysItIsAwaitingOne() async throws {
        let item = Self.item("auto-a", host: Self.hostA)
        let store = makeStore(
            AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [item]))]),
            automations: [item]
        )

        store.triggerAutomationNow("auto-a")
        try await waitUntil { store.automations.first?.isAwaitingRunReport == true }

        XCTAssertEqual(store.automations.first?.isRunningNow, false)
        XCTAssertNil(store.automationsErrorText)
    }

    func testRefusedRunRestoresTheAutomationAndShowsTheReason() async throws {
        let item = Self.item("auto-a", host: Self.hostA)
        let store = makeStore(
            AutomationEngineDouble(
                listOutcomes: [.success(AutomationListResult(items: [item]))],
                triggerError: AntigravityRPCError.interactionRejectedDetail("Sidecar is disabled")
            ),
            automations: [item]
        )

        store.triggerAutomationNow("auto-a")
        try await waitUntil { store.automationsErrorText != nil }

        XCTAssertEqual(store.automationsErrorText, "Couldn’t run the automation · Sidecar is disabled")
        XCTAssertEqual(store.automations.first?.isRunningNow, false)
        XCTAssertEqual(store.automations.first?.isAwaitingRunReport, false)
    }

    func testActionErrorBelongsToItsAutomationOnly() async throws {
        let items = [Self.item("auto-a", host: Self.hostA), Self.item("auto-b", host: Self.hostA)]
        let store = makeStore(
            AutomationEngineDouble(
                listOutcomes: [.success(AutomationListResult(items: items))],
                triggerError: AntigravityRPCError.interactionRejectedDetail("Sidecar is disabled")
            ),
            automations: items
        )

        store.triggerAutomationNow("auto-a")
        try await waitUntil { store.automationsErrorText != nil }

        XCTAssertEqual(
            store.automationActionError(for: "auto-a"),
            "Couldn’t run the automation · Sidecar is disabled"
        )
        XCTAssertNil(store.automationActionError(for: "auto-b"))
    }

    /// The computer the automation runs on, not the connected one, and Cloud is no computer of yours.
    func testAFailedActionNamesWhereTheAutomationRuns() async throws {
        let places: [(origin: String, english: String, chinese: String)] = [
            (Self.hostA, "Demo A didn’t answer.", "Demo A 没有回应。"),
            (Self.hostB, "Demo B didn’t answer.", "Demo B 没有回应。"),
            ("host-nobody-knows", "Your computer didn’t answer.", "你的电脑没有回应。"),
            (Self.cloud, "Cloud didn’t answer.", "云端没有回应。"),
        ]
        for place in places {
            for language in [AppLanguage.english, .zhHans] {
                let item = Self.item("auto-a", host: place.origin)
                let store = makeStore(
                    AutomationEngineDouble(
                        listOutcomes: [.success(AutomationListResult(items: [item]))],
                        triggerError: URLError(.timedOut)
                    ),
                    automations: [item]
                )
                store.appearancePreferences.language = language
                store.availableRelayInstances = [
                    RelayInstanceInfo(uuid: Self.hostA, name: "Demo A"),
                    RelayInstanceInfo(uuid: Self.hostB, name: "Demo B"),
                ]

                store.triggerAutomationNow("auto-a")
                try await waitUntil { store.automationsErrorText != nil }

                XCTAssertEqual(
                    store.automationsErrorText,
                    language.isChinese
                        ? "无法运行自动化 · \(place.chinese)"
                        : "Couldn’t run the automation · \(place.english)"
                )
            }
        }
    }

    func testEmptyListIsNotConfirmedWhileAHostIsOffline() async {
        let offline = UnavailableAutomationHost(instanceUuid: Self.hostB, name: "Demo B", isOffline: true)
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [], unavailableHosts: [offline])),
            .success(AutomationListResult(items: [])),
        ]))

        await store.refreshAutomations()
        XCTAssertFalse(store.hasCompleteAutomationList)
        XCTAssertEqual(store.offlineAutomationHostNames, ["Demo B"])
        XCTAssertEqual(store.unavailableAutomationHostNames, [], "Being offline is not a failure")

        await store.refreshAutomations()
        XCTAssertTrue(store.hasCompleteAutomationList)
    }

    func testDismissingTheNoticeDoesNotConfirmAnEmptyList() async {
        let failed = UnavailableAutomationHost(instanceUuid: Self.hostB, name: "Demo B")
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [], unavailableHosts: [failed])),
        ]))
        await store.refreshAutomations()

        store.dismissAutomationsError()

        XCTAssertTrue(store.isUnavailableAutomationsNoticeDismissed)
        XCTAssertFalse(store.hasCompleteAutomationList)
    }

    func testSwitchingScopeForgetsWhatTheLastReadCovered() async {
        let failed = UnavailableAutomationHost(instanceUuid: Self.hostB, name: "Demo B")
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [], unavailableHosts: [failed])),
        ]))
        store.selectedHostScope = .allHosts
        await store.refreshAutomations()

        store.selectHostScope(.localHost(id: Self.hostA, name: "Demo A"))

        XCTAssertEqual(store.unavailableAutomationHostNames, [])
        XCTAssertFalse(store.hasLoadedAutomations)
    }

    func testSwitchingScopeForgetsTheErrorOfThePreviousHosts() async {
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .failure(AntigravityRPCError.httpError(statusCode: 503, body: "unavailable")),
        ]))
        store.selectedHostScope = .allHosts
        await store.refreshAutomations()
        XCTAssertNotNil(store.automationsErrorText)

        store.resetAutomationReadStatus()

        XCTAssertNil(store.automationsErrorText)
    }

    func testAnItemThatWasReadIsNotAddedAgainFromAnUnavailableHost() {
        let item = Self.item("auto-cloud", host: "cloud:demo")
        let result = AutomationListResult(
            items: [item],
            unavailableHosts: [UnavailableAutomationHost(instanceUuid: "cloud:demo", name: "Cloud")]
        )
        XCTAssertEqual(result.itemsKeepingUnavailable(from: [item]).map(\.id), ["auto-cloud"])
    }

    func testDismissingALoadErrorDoesNotConfirmAnEmptyList() async {
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [])),
            .failure(AntigravityRPCError.httpError(statusCode: 503, body: "unavailable")),
            .success(AutomationListResult(items: [])),
        ]))
        await store.refreshAutomations()
        XCTAssertTrue(store.hasCompleteAutomationList)
        await store.refreshAutomations()

        store.dismissAutomationsError()

        XCTAssertNil(store.automationsErrorText)
        XCTAssertFalse(store.hasCompleteAutomationList)
        await store.refreshAutomations()
        XCTAssertTrue(store.hasCompleteAutomationList)
    }

    func testAnAnswerAboutThePreviousHostsIsDropped() async {
        let engine = AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [Self.item("auto-a", host: Self.hostA)])),
        ])
        let store = makeStore(engine)
        engine.beforeAnswer = { await store.resetAutomationReadStatus() }

        await store.refreshAutomations()

        XCTAssertEqual(store.automations.map(\.id), [])
        XCTAssertFalse(store.hasLoadedAutomations)
        XCTAssertFalse(store.isLoadingAutomations)
    }

    func testAHostThatNeedsASignInIsNamedSeparately() async {
        let cloud = UnavailableAutomationHost(instanceUuid: Self.cloud, name: "Cloud", needsSignIn: true)
        let store = makeStore(AutomationEngineDouble(listOutcomes: [
            .success(AutomationListResult(items: [], unavailableHosts: [cloud])),
        ]))

        await store.refreshAutomations()

        XCTAssertEqual(store.signInRequiredAutomationHostNames, ["Cloud"])
        XCTAssertEqual(store.unavailableAutomationHostNames, [])
        XCTAssertFalse(store.hasCompleteAutomationList)
    }

    func testRunningACloudAutomationReadsOnlyCloudAndKeepsTheOthers() async throws {
        let cloudItem = Self.item("auto-cloud", host: Self.cloud)
        var finished = cloudItem
        finished.recentRuns = [
            AutomationRunRecord(
                id: "run-1", status: .succeeded, summaryText: "Done", cascadeId: "chat-1"
            )
        ]
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: [finished]))])
        let store = makeStore(engine, automations: [Self.item("auto-a", host: Self.hostA), cloudItem])

        store.triggerAutomationNow("auto-cloud")
        try await waitUntil { store.automations.last?.recentRuns.first?.id == "run-1" }

        XCTAssertEqual(store.automations.map(\.id), ["auto-a", "auto-cloud"])
        XCTAssertEqual(engine.loadTargets, [Self.cloud])
    }

    func testAnExpiredSignInEndsTheWaitForACloudRun() async throws {
        let engine = AutomationEngineDouble(listOutcomes: [.failure(AntigravityRPCError.unauthorized("Unauthenticated"))])
        let store = makeStore(engine, automations: [Self.item("auto-cloud", host: Self.cloud)])

        store.triggerAutomationNow("auto-cloud")
        try await waitUntil { store.automations.first?.isAwaitingRunReport == true }

        XCTAssertTrue(store.isAutomationsAuthExpired)
        XCTAssertEqual(engine.loadTargets, [Self.cloud], "Reading again cannot succeed before a new sign-in")
    }

    private func waitUntil(_ condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(5)
        while !condition() {
            guard Date() < deadline else { return XCTFail("Timed out waiting for the store") }
            try await Task.sleep(for: .milliseconds(10))
        }
    }

    private func makeStore(_ engine: AutomationEngineDouble, automations: [AutomationItem] = []) -> AntigravitySessionStore {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        let host = RemoteHostInstance(
            instanceId: Self.hostA,
            hostname: "Demo A",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(Self.hostA)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            automations: automations,
            projectionStore: LocalProjectionStore(storageDirectory: directory)
        )
        store.kmpEngine = engine
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.selectedTab = .automations
        store.automationRunNowPollDelaysSeconds = [0.01, 0.01]
        return store
    }

    private static func item(_ id: String, host: String) -> AutomationItem {
        AutomationItem(
            id: id,
            title: id,
            projectSlug: "This Computer",
            scheduleSummary: "Daily 19:00",
            section: .scheduled,
            nextRunText: "Today, 19:00",
            lastRunText: "Succeeded",
            originInstanceUuid: host
        )
    }
}

final class AutomationEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
    private let lock = NSLock()
    private var listOutcomes: [Result<AutomationListResult, Error>]
    private let triggerError: Error?
    private var recordedTargets: [String?] = []
    private var recordedWaits: [Bool] = []
    private var recordedTriggers: [String?] = []
    var beforeAnswer: (@Sendable () async -> Void)?
    /// What the computer does with a Stop.
    var onCancel: (@Sendable () async throws -> Void)?
    /// Which computer was told to run an automation.
    var triggerTargets: [String?] { lock.withLock { recordedTriggers } }
    var loadTargets: [String?] { lock.withLock { recordedTargets } }
    /// Whether someone waited, for every time the list was asked for.
    var userWaits: [Bool] { lock.withLock { recordedWaits } }

    init(listOutcomes: [Result<AutomationListResult, Error>], triggerError: Error? = nil) {
        self.listOutcomes = listOutcomes
        self.triggerError = triggerError
    }

    var supportsNativeAutomations: Bool { true }

    /// Answers in order, then keeps repeating the last answer.
    func loadAutomations(
        includeAllOnlineLocalHosts: Bool,
        targetInstanceUuid: String?,
        isUserWaiting: Bool
    ) async throws -> AutomationListResult? {
        let outcome = lock.withLock {
            recordedTargets.append(targetInstanceUuid)
            recordedWaits.append(isUserWaiting)
            return listOutcomes.count > 1 ? listOutcomes.removeFirst() : listOutcomes[0]
        }
        await beforeAnswer?()
        return try outcome.get()
    }

    func triggerAutomationNow(automationId: String, instanceUuidOverride: String?) async throws -> Bool {
        lock.withLock { recordedTriggers.append(instanceUuidOverride) }
        if let triggerError { throw triggerError }
        return true
    }

    func fetchSidecarRunRecords(sidecarId: String, instanceUuidOverride: String?) async throws -> [AutomationRunRecord]? { [] }

    var engineName: String { "AutomationEngineDouble" }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 20, availableRelayInstances: [])
    }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { throw AntigravityRPCError.interactionRejected }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "chat-new" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws { try await onCancel?() }
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
