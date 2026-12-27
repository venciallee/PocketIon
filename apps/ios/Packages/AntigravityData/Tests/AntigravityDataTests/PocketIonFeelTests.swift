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

    /// The computer is there. No request leaves the test all the same.
    private func connect(_ engine: (any AntigravityKmpEnginePort)? = nil) {
        store.kmpEngine = engine
        store.isDeviceNetworkReachable = true
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost.isOnline = true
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

    @Test("What was asked before a conversation is opened isn't new, also when its stored steps don't show it yet")
    func openingWhatAsks() {
        store.summaries = [summary("a", .waiting)]
        store.stepsByCascadeId["a"] = [said(in: "a")]
        store.selectCascade("a")
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        #expect(felt == [])

        store.stepsByCascadeId["a"] = [said(in: "a")]
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a", stepIndex: 5)]
        #expect(felt == [.needsYou], "That one is new")
    }

    @Test("A conversation that is read for the first time plays nothing for what it asks")
    func firstReadOfWhatAsks() {
        open("a")
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        store.stepsByCascadeId["a"] = [said(in: "a")]
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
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

    @Test("A request is felt once: in its conversation or elsewhere, whichever is first")
    func requestInBothPlaces() {
        store.appearancePreferences.notificationsEnabled = false
        store.summaries = [summary("a", .waiting), summary("b", .waiting)]
        store.stepsByCascadeId = ["a": [said(in: "a")], "b": [said(in: "b")]]
        store.activeRoute = .tabRoot
        store.feelRequestsElsewhere([(previous: summary("a", .inProgress), updated: summary("a", .waiting))])
        #expect(felt == [.needsYou])
        store.selectCascade("a")
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        #expect(felt == [.needsYou], "Home played it")

        felt = []
        store.summaries = [summary("a", .waiting), summary("b", .inProgress)]
        store.selectCascade("b")
        store.stepsByCascadeId["b"] = [said(in: "b"), asks(in: "b")]
        #expect(felt == [.needsYou])
        store.activeRoute = .tabRoot
        store.feelRequestsElsewhere([(previous: summary("b", .inProgress), updated: summary("b", .waiting))])
        #expect(felt == [.needsYou], "The conversation played it, the list learned of it later")
    }

    @Test("A request that was answered elsewhere leaves nothing behind: the next one is new")
    func requestAnsweredElsewhere() {
        store.summaries = [summary("a", .waiting)]
        store.stepsByCascadeId["a"] = [said(in: "a")]
        store.selectCascade("a")
        store.feelRequestsElsewhere([(previous: summary("a", .waiting), updated: summary("a", .inProgress))])
        store.stepsByCascadeId["a"] = [said(in: "a"), asks(in: "a")]
        #expect(felt == [.needsYou])
    }

    // MARK: - The end of an act

    @Test("It worked is felt only after a wait, it failed always")
    func endOfAnAct() async {
        connect()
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
        store.isDeviceNetworkReachable = false
        store.feelEnd(in: "a", worked: false, since: start)
        #expect(felt.count == 2, "Without the computer it was no try")
    }

    @Test(
        "A connection asked for by hand plays its end, with what is saved as well",
        arguments: [
            (true, PocketIonSpec.Wait.show, nil, [PocketIonFeel.worked]),
            (true, 0, nil, []),
            (false, 0, "MacBook Pro didn’t answer", [.failed]),
            (false, 1, "Unauthorized", []),
            (false, 1, nil, []),
        ] as [(Bool, TimeInterval, String?, [PocketIonFeel])]
    )
    func connectingByHand(isConnected: Bool, waited: TimeInterval, error: String?, plays: [PocketIonFeel]) async {
        store.isDeviceNetworkReachable = true
        let ended = await store.feelConnecting(asksToSignIn: true) {
            await clock.advance(waited)
            store.connectionErrorText = error
            return isConnected
        }
        #expect(ended == isConnected)
        #expect(felt == plays)
    }

    @Test("Without a network connecting is no try, and a sign-in that is refused is a failure where nothing follows it")
    func connectingThatFails() async {
        store.connectionErrorText = "Unauthorized"
        store.isDeviceNetworkReachable = false
        _ = await store.feelConnecting { false }
        #expect(felt == [])
        store.isDeviceNetworkReachable = true
        _ = await store.feelConnecting { false }
        #expect(felt == [.failed])
    }

    // MARK: - Automations

    private static let refusal = AntigravityRPCError.interactionRejectedDetail("Sidecar is disabled")

    @Test("An automation that couldn't be paused is felt once. A list that couldn't be read in the background isn't")
    func refusedAutomation() {
        connect()
        store.recordAutomationError(Self.refusal, silent: true)
        store.recordAutomationError(CancellationError(), automationId: "nightly", couldnt: "pause the automation")
        #expect(felt == [])
        store.recordAutomationError(Self.refusal, automationId: "nightly", couldnt: "pause the automation")
        #expect(felt == [.failed])

        store.activeHost.isOnline = false
        store.recordAutomationError(Self.refusal, automationId: "nightly", couldnt: "pause the automation")
        #expect(felt == [.failed], "Without the computer the line only says why")
    }

    @Test("Refreshing credentials plays failed the first time, and worked after a wait")
    func credentials() async throws {
        let engine = AnsweringEngineDouble()
        connect(engine)
        store.isCloudOnline = true
        for _ in 0..<2 {
            let refused = Task { await store.renewAllCloudTriggerCredentials() }
            try await until { engine.isAsked }
            engine.answer(.failure(Self.refusal))
            await refused.value
            #expect(store.cloudTriggerAuthNoticeIsError)
            #expect(felt == [.failed], "Its Refresh is the same act")
        }

        let renewed = Task { await store.renewAllCloudTriggerCredentials() }
        try await until { engine.isAsked }
        await clock.advance(PocketIonSpec.Wait.show)
        engine.answer(.success(()))
        await renewed.value
        #expect(felt == [.failed, .worked])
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

    private static let failedPin = ActionFeedback.failedPin(
        isPinning: true,
        reasonEn: "It didn’t answer",
        reasonZh: "没有响应"
    )

    @Test("A toast under a sheet is felt when the sheet is closed, or when the sheet says it itself, and only once")
    func toastUnderASheet() {
        connect()
        store.isToastCovered = { true }
        store.postActionFeedback(Self.failedPin)
        #expect(felt == [])
        store.setActionFeedbackHeld(false)
        #expect(felt == [.failed])

        felt = []
        store.postActionFeedback(Self.failedPin)
        store.feelToastNow()
        store.setActionFeedbackHeld(false)
        #expect(felt == [.failed], "The line in the sheet played it")

        felt = []
        store.postActionFeedback(Self.failedPin)
        store.dismissActionFeedback()
        store.setActionFeedbackHeld(false)
        #expect(felt.isEmpty, "Nobody saw it")
    }

    @Test("A toast plays only when it ends a wait or says that something failed")
    func toasts() async {
        connect()
        store.postActionFeedback(.idCopied())
        store.postActionFeedback(.confirmedPin(isPinned: true))
        #expect(felt == [])
        store.postActionFeedback(Self.failedPin)
        #expect(felt == [.failed])

        felt = []
        store.postActionFeedback(.pendingPin(isPinning: true))
        await clock.advance(PocketIonSpec.Wait.hold)
        store.postActionFeedback(.confirmedPin(isPinned: true))
        #expect(felt == [.worked], "It takes the place of its ring")

        felt = []
        store.postActionFeedback(.pendingPin(isPinning: true))
        await clock.advance(PocketIonSpec.Wait.hold)
        store.postActionFeedback(.idCopied())
        #expect(felt.isEmpty, "Copying was no wait")
    }

    @Test("What can't work now is only said")
    func toastsWithoutWhatTheyNeed() {
        connect()
        store.activeHost.isOnline = false
        store.postActionFeedback(Self.failedPin)
        #expect(felt == [], "Without the computer")
        store.postActionFeedback(.failedHostRemoval(hostName: "Mac mini", failure: .unreachable))
        #expect(felt == [.failed], "Google was asked, not the computer")

        felt = []
        store.isDeviceNetworkReachable = false
        store.postActionFeedback(.failedHostRemoval(hostName: "Mac mini", failure: .unreachable))
        #expect(felt == [], "Without a network")
        store.postActionFeedback(.failedAttachments(names: ["notes.pdf"]))
        #expect(felt == [.failed], "A file on the phone needs neither")
    }

    @Test("Retry in a toast is the same act: when it fails again nothing is felt")
    func toastThatFailsAgain() async {
        connect()
        postFailedPin()
        #expect(felt == [.failed])
        for _ in 0..<3 {
            store.invokeCurrentActionFeedbackAction()
            await clock.settle()
            #expect(store.currentActionFeedback?.tone == .error)
        }
        #expect(felt == [.failed])
        store.postActionFeedback(Self.failedPin)
        #expect(felt == [.failed, .failed], "Pinned from the menu: a new act")

        felt = []
        store.activeHost.isOnline = false
        postFailedPin()
        #expect(felt == [])
        store.activeHost.isOnline = true
        store.invokeCurrentActionFeedbackAction()
        await clock.settle()
        #expect(felt == [.failed], "The first time that was a try")
    }

    /// Its Retry fails as well, after an answer from the computer.
    private func postFailedPin() {
        store.postActionFeedback(Self.failedPin) { [weak self] in
            Task { @MainActor in
                await Task.yield()
                self?.postFailedPin()
            }
        }
    }

    @Test("A failure that waits for its turn isn't lost when another toast comes first")
    func failureWaitsForTheRing() async {
        connect()
        store.postActionFeedback(.pendingPin(isPinning: true))
        await clock.advance(0.1)
        store.postActionFeedback(Self.failedPin)
        await clock.advance(0.1)
        store.postActionFeedback(.idCopied())
        #expect(store.currentActionFeedback?.kind == .copyID)
        #expect(felt == [])
        await clock.advance(PocketIonSpec.Wait.hold - 0.2)
        #expect(store.currentActionFeedback == Self.failedPin)
        #expect(felt == [.failed])
    }

    @Test("A toast that is taken back while it waits never comes")
    func waitingToastIsTakenBack() async {
        connect()
        store.postActionFeedback(.pendingPin(isPinning: true))
        store.postActionFeedback(Self.failedPin)
        store.dismissActionFeedback(id: Self.failedPin.id)
        await clock.advance(PocketIonSpec.Wait.hold)
        #expect(store.currentActionFeedback?.tone == .progress)
        #expect(felt == [])
    }

    @Test("A toast stays 2 seconds, with a button 3")
    func toastTimes() async {
        store.postActionFeedback(.idCopied())
        await clock.advance(1.999)
        #expect(store.currentActionFeedback != nil)
        await clock.advance(0.001)
        #expect(store.currentActionFeedback == nil)

        store.postActionFeedback(Self.failedPin)
        await clock.advance(2.999)
        #expect(store.currentActionFeedback != nil)
        await clock.advance(0.001)
        #expect(store.currentActionFeedback == nil)
    }

    @Test("With VoiceOver a toast with a button stays until it is closed")
    func toastWithVoiceOver() async {
        store.setScreenReaderOn(true)
        store.postActionFeedback(Self.failedPin)
        await clock.advance(600)
        #expect(store.currentActionFeedback != nil)
        store.dismissActionFeedback()
        #expect(store.currentActionFeedback == nil)

        store.postActionFeedback(Self.failedPin)
        store.setScreenReaderOn(false)
        await clock.advance(3)
        #expect(store.currentActionFeedback == nil, "Its time begins when VoiceOver is turned off")
    }

    @Test("A ring comes after 300 ms and stays for 500 ms, whatever the answer")
    func ringInAToast() async {
        store.schedulePendingActionFeedback(operationKey: "pin", feedback: .pendingPin(isPinning: true))
        await clock.advance(0.299)
        #expect(store.currentActionFeedback == nil)
        await clock.advance(0.001)
        #expect(store.currentActionFeedback?.tone == .progress)

        await clock.advance(0.1)
        store.postActionFeedback(.confirmedPin(isPinned: true))
        await clock.advance(0.399)
        #expect(store.currentActionFeedback?.tone == .progress, "It would only flash")
        await clock.advance(0.001)
        #expect(store.currentActionFeedback?.tone != .progress)
    }

    @Test("An answer within 300 ms shows no ring")
    func quickAnswerShowsNoRing() async {
        store.schedulePendingActionFeedback(operationKey: "pin", feedback: .pendingPin(isPinning: true))
        await clock.advance(0.2)
        store.cancelPendingActionFeedback(operationKey: "pin")
        store.postActionFeedback(.confirmedPin(isPinned: true))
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

    func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> CloudTriggerRenewCredentialsResult? {
        try await waitForAnswer()
        return CloudTriggerRenewCredentialsResult(renewedCount: 1, triggerCount: 1)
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
