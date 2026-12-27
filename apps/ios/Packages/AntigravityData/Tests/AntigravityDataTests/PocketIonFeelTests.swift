import Foundation
import Testing
@testable import AntigravityData

/// What the store says can be felt. What a finger does is in `PocketIonFeelUITests`.
@Suite("What you feel")
@MainActor
final class PocketIonFeelTests {
    private let clock = WaitClockByHand()
    private let store: AntigravitySessionStore
    private var felt: [PocketIonFeel] = []

    init() {
        store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("feel-\(UUID().uuidString)", isDirectory: true)
            ),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        store.waitClock = clock.clock
        store.onFeel = { [weak self] in self?.felt.append($0) }
        store.isDeviceNetworkReachable = false
        store.suspendNetworkingForBackground()
        store.isAppInForeground = true
    }

    private func open(_ cascadeId: String, _ steps: [CascadeStep] = []) {
        store.activeCascadeId = cascadeId
        store.activeRoute = .cascadeChat(cascadeId)
        if !steps.isEmpty { store.stepsByCascadeId[cascadeId] = steps }
    }

    private func said(in cascadeId: String) -> CascadeStep {
        CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .userInput, status: .done, userInput: "Raise the limit")
    }

    private func asks(in cascadeId: String, stepIndex: Int = 2) -> CascadeStep {
        CascadeStep(cascadeId: cascadeId, stepIndex: stepIndex, type: .runCommand, status: .waiting)
    }

    private func failed(_ message: String, in cascadeId: String, at date: Date = Date(), attempts: Int = 0) -> PersistedFailedSendRecord {
        PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: 1,
            message: message,
            errorMessage: "No internet connection",
            attemptCount: attempts,
            failedAt: date,
            clientMessageId: "id of \(message)"
        )
    }

    private func summary(_ cascadeId: String, _ status: CortexStepStatus) -> CascadeSummary {
        CascadeSummary(
            cascadeId: cascadeId,
            title: "Raise the limit",
            projectSlug: "ledger",
            workspaceUri: "file:///Users/dev/ledger",
            status: status,
            stepCount: 2
        )
    }

    // MARK: - Opening

    @Test("Opening ten conversations plays nothing, also not when one asks and one has failed")
    func openingPlaysNothing() async {
        let ids = (1...10).map { "conversation-\($0)" }
        store.summaries = ids.map { summary($0, .done) }
        store.lastFailedSendByCascadeId[ids[3]] = failed("First", in: ids[3])
        for id in ids {
            store.selectCascade(id)
            store.activeRoute = .cascadeChat(id)
            store.stepsByCascadeId[id] = id == ids[6] ? [said(in: id), asks(in: id)] : [said(in: id)]
            await clock.settle()
        }
        #expect(felt == [])
    }

    // MARK: - A message that fails

    @Test("A message that fails plays failed once, however often it is tried")
    func failedMessagePlaysOnce() {
        open("a", [said(in: "a")])
        for attempt in 0...3 {
            store.applyKmpChatDeliveryState(KmpChatDeliveryStateSnapshot(
                failedSendsByCascadeId: ["a": failed("First", in: "a", attempts: attempt)]
            ))
            store.applyKmpChatDeliveryState(KmpChatDeliveryStateSnapshot())
        }
        #expect(felt == [.failed])

        store.lastFailedSendByCascadeId["a"] = failed("Second", in: "a")
        #expect(felt == [.failed, .failed], "Another message is another act")
    }

    @Test("What failed elsewhere, in the background or before the app was opened is only seen")
    func failedMessageThatIsNotInFrontOfYou() {
        open("a", [said(in: "a")])
        store.lastFailedSendByCascadeId["b"] = failed("Elsewhere", in: "b")
        store.lastFailedSendByCascadeId["a"] = failed("Yesterday", in: "a", at: Date().addingTimeInterval(-86_400))
        store.isAppInForeground = false
        store.lastFailedSendByCascadeId["a"] = failed("In the background", in: "a")
        #expect(felt == [])
    }

    // MARK: - Something needs you

    @Test("A run that stops and asks plays needsYou once")
    func requestInTheOpenConversation() {
        open("a", [said(in: "a")])
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        // The same steps come again, and once more after a reload that didn't have it.
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        store.stepsByCascadeId["a"] = [said(in: "a")]
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        #expect(felt == [.needsYou])
    }

    @Test("Without notifications a request in another conversation plays needsYou, with them the notification does it")
    func requestElsewhere() {
        open("a", [said(in: "a")])
        let asksNow = [(previous: Optional(summary("b", .inProgress)), updated: summary("b", .waiting))]
        store.appearancePreferences.notificationsEnabled = true
        store.feelRequestsElsewhere(asksNow)
        #expect(felt == [])

        store.appearancePreferences.notificationsEnabled = false
        store.feelRequestsElsewhere(asksNow)
        store.feelRequestsElsewhere([(previous: summary("b", .waiting), updated: summary("b", .waiting))])
        store.feelRequestsElsewhere([(previous: nil, updated: summary("c", .waiting))])
        store.feelRequestsElsewhere([(previous: summary("a", .inProgress), updated: summary("a", .waiting))])
        #expect(felt == [.needsYou])
    }

    // MARK: - The end of an act

    @Test("It worked is felt only after a wait, it failed always")
    func endOfAnAct() async {
        open("a", [said(in: "a")])
        let start = store.waitClock.now()
        await clock.advance(PocketIonSpec.Wait.show - 0.001)
        store.feelEnd(in: "a", worked: true, since: start)
        #expect(felt == [])
        store.feelEnd(in: "a", worked: false, since: start)
        #expect(felt == [.failed])
        await clock.advance(0.001)
        store.feelEnd(in: "a", worked: true, since: start)
        #expect(felt == [.failed, .worked])
        store.feelEnd(in: "b", worked: false, since: start)
        #expect(felt.count == 2, "Another conversation is open by now")
    }

    // MARK: - An answer to a request

    @Test(
        "A request that is allowed plays worked at the end of a wait, and nothing when the answer was there at once",
        arguments: [(PocketIonSpec.Wait.show, [PocketIonFeel.worked]), (PocketIonSpec.Wait.show - 0.001, [])]
    )
    func allowedRequest(waited: TimeInterval, plays: [PocketIonFeel]) async throws {
        try await answer(.allowOnce, engine: AnsweringEngineDouble(), waited: waited, result: .success(()))
        #expect(felt == plays)
    }

    @Test("A request that couldn't be answered plays failed, however quick that was")
    func refusedRequest() async throws {
        let refused = AntigravityRPCError.interactionRejected
        try await answer(.allowOnce, engine: AnsweringEngineDouble(), waited: 0, result: .failure(refused))
        #expect(felt == [.failed])
    }

    @Test("An answer in words was felt when it was sent, so its end plays nothing")
    func answerInWords() async throws {
        let question = CascadeStep(
            cascadeId: "a",
            stepIndex: 2,
            type: .generic,
            status: .waiting,
            requestedInteraction: RequestedInteraction(kind: .askQuestion)
        )
        try await answer(
            .answerQuestion(selectedOptions: ["Postgres"], customWriteIn: nil),
            to: question,
            engine: AnsweringEngineDouble(),
            waited: 1,
            result: .success(())
        )
        #expect(felt == [])
    }

    @Test("A fork that fails is felt once, with the toast that says so")
    func failedFork() async throws {
        let engine = AnsweringEngineDouble()
        connect(engine)
        open("a", [said(in: "a")])
        store.forkConversation(fromStep: said(in: "a"))
        try await until { engine.isAsked }
        engine.answer(.failure(AntigravityRPCError.interactionRejected))
        try await until { !self.store.isForkingConversation }
        #expect(store.currentActionFeedback?.tone == .error)
        #expect(felt == [.failed])
    }

    private func connect(_ engine: AnsweringEngineDouble) {
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost.isOnline = true
    }

    private func answer(
        _ decision: InteractionDecision,
        to request: CascadeStep? = nil,
        engine: AnsweringEngineDouble,
        waited: TimeInterval,
        result: Result<Void, Error>
    ) async throws {
        connect(engine)
        let request = request ?? CascadeStep(
            cascadeId: "a",
            stepIndex: 2,
            type: .runCommand,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .permission,
                permission: PermissionInteractionSpec(action: "command", target: "go test ./...")
            )
        )
        open("a", [said(in: "a"), request])
        store.resolveWaitingStep(stepIndex: request.stepIndex, decision: decision, stepOverride: request)
        try await until { engine.isAsked }
        await clock.advance(waited)
        engine.answer(result)
        try await until { self.store.submittingApprovals.isEmpty }
        await clock.settle()
    }

    /// The answer comes from another thread, so the clock by hand can't tell when it is there.
    private func until(_ isDone: () -> Bool) async throws {
        for _ in 0..<500 where !isDone() { try await Task.sleep(for: .milliseconds(10)) }
        try #require(isDone())
    }

    // MARK: - Toasts

    @Test("A toast under a sheet is felt when the sheet is closed, or when the sheet says it itself, and only once")
    func toastUnderASheet() {
        store.activeHost.isOnline = true
        store.isToastCovered = { true }
        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        #expect(felt == [])
        store.setActionFeedbackHeld(false)
        #expect(felt == [.failed])

        felt = []
        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        store.feelToastNow()
        store.setActionFeedbackHeld(false)
        #expect(felt == [.failed], "The line in the sheet played it")

        felt = []
        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        store.dismissActionFeedback()
        store.setActionFeedbackHeld(false)
        #expect(felt.isEmpty, "Nobody saw it")
    }

    @Test("A toast plays only when it ends a wait or says that something failed")
    func toasts() async {
        store.activeHost.isOnline = true
        store.postActionFeedback(.idCopied())
        store.postActionFeedback(.confirmedPin(isPinned: true))
        #expect(felt == [])
        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        #expect(felt == [.failed])

        felt = []
        store.postActionFeedback(.syncing())
        await clock.advance(PocketIonSpec.Wait.hold)
        store.postActionFeedback(.confirmedPin(isPinned: true))
        #expect(felt == [.worked], "It takes the place of a ring")

        felt = []
        store.activeHost.isOnline = false
        store.postActionFeedback(.failedSync(reasonEn: "MacBook Pro is offline", reasonZh: "MacBook Pro 离线"))
        #expect(felt.isEmpty, "Without the computer it says why, without a buzz")
    }

    @Test("A toast stays 2 seconds, with a button 3")
    func toastTimes() async {
        store.postActionFeedback(.idCopied())
        await clock.advance(1.999)
        #expect(store.currentActionFeedback != nil)
        await clock.advance(0.001)
        #expect(store.currentActionFeedback == nil)

        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        await clock.advance(2.999)
        #expect(store.currentActionFeedback != nil)
        await clock.advance(0.001)
        #expect(store.currentActionFeedback == nil)
    }

    @Test("With VoiceOver a toast with a button stays until it is closed")
    func toastWithVoiceOver() async {
        store.setScreenReaderOn(true)
        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        await clock.advance(600)
        #expect(store.currentActionFeedback != nil)
        store.dismissActionFeedback()
        #expect(store.currentActionFeedback == nil)

        store.postActionFeedback(.failedSync(reasonEn: "It didn’t answer", reasonZh: "没有响应"))
        store.setScreenReaderOn(false)
        await clock.advance(3)
        #expect(store.currentActionFeedback == nil, "Its time begins when VoiceOver is turned off")
    }

    @Test("A ring comes after 300 ms and stays for 500 ms, whatever the answer")
    func ringInAToast() async {
        store.schedulePendingActionFeedback(operationKey: "sync", feedback: .syncing())
        await clock.advance(0.299)
        #expect(store.currentActionFeedback == nil)
        await clock.advance(0.001)
        #expect(store.currentActionFeedback?.tone == .progress)

        await clock.advance(0.1)
        store.postActionFeedback(.upToDate())
        await clock.advance(0.399)
        #expect(store.currentActionFeedback?.tone == .progress, "It would only flash")
        await clock.advance(0.001)
        #expect(store.currentActionFeedback?.tone != .progress)
    }

    @Test("An answer within 300 ms shows no ring")
    func quickAnswerShowsNoRing() async {
        store.schedulePendingActionFeedback(operationKey: "sync", feedback: .syncing())
        await clock.advance(0.2)
        store.cancelPendingActionFeedback(operationKey: "sync")
        store.postActionFeedback(.upToDate())
        #expect(store.currentActionFeedback?.tone != .progress)
        await clock.advance(0.2)
        #expect(store.currentActionFeedback?.tone != .progress)
        #expect(felt == [])
    }
}

/// Waits with an answer until the test gives it.
private final class AnsweringEngineDouble: AntigravityKmpEnginePort, @unchecked Sendable {
    private let lock = NSLock()
    private var asked: CheckedContinuation<Void, Error>?

    var isAsked: Bool { lock.withLock { asked != nil } }

    func answer(_ result: Result<Void, Error>) {
        let waiting = lock.withLock {
            defer { asked = nil }
            return asked
        }
        waiting?.resume(with: result)
    }

    private func waitForAnswer() async throws {
        try await withCheckedThrowingContinuation { waiting in lock.withLock { asked = waiting } }
    }

    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        try await waitForAnswer()
        guard let payload = InteractionBuilder.buildPayload(step: step, decision: decision, workspaceUri: workspaceUri) else {
            throw AntigravityRPCError.interactionRejected
        }
        return payload
    }

    func forkConversation(cascadeId: String, forkAtStepIndex: Int, target: ForkConversationTarget, isCloud: Bool, instanceUuidOverride: String?) async throws -> ForkConversationResult? {
        try await waitForAnswer()
        return nil
    }

    var engineName: String { "AnsweringEngineDouble" }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.interactionRejected }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, availableRelayInstances: [], activeRelayInstance: nil, isSelectedHostOnline: true, isCloudReachable: false)
    }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], cloudProjects: [], cloudWarmingUp: false, availableRelayInstances: [], succeededInstanceUuids: [], cloudSucceeded: false, latencyMs: 10)
    }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "a" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { _ in } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
