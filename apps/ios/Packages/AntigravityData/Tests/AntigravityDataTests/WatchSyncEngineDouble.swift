import Foundation
@testable import AntigravityData

/// Scripted engine for Watch sync tests: a full server-side history plus switchable failures,
/// so tests can tell "nothing to show" apart from "could not load".
actor WatchSyncEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "WatchSyncEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=WatchSyncEngineDouble" }
    nonisolated var validatesRelayCommandBeforeWrite: Bool { false }

    struct SentMessage: Sendable, Equatable {
        let cascadeId: String
        let text: String
        let attachmentCount: Int
        let strategy: MessageDeliveryStrategy
        let clientMessageId: String?
    }

    private(set) var serverSteps: [String: [CascadeStep]] = [:]
    private var serverSummaries: [CascadeSummary] = []
    private var readError: AntigravityRPCError?
    private var remainingWriteFailures = 0
    private var landsFailedWrites = false
    private var earlierPageCap = Int.max
    private var sendError: AntigravityRPCError?
    private var losesAnswersToSends = false
    private(set) var tailReads = 0
    private(set) var earlierReads: [Range<Int>] = []
    private(set) var watchEarlierReads: [Range<Int>] = []
    private(set) var approvalReads = 0
    private(set) var approvalWrites = 0
    private(set) var decisions: [InteractionDecision] = []
    private(set) var sent: [SentMessage] = []

    func script(summary: CascadeSummary, steps: [CascadeStep]) {
        serverSummaries = [summary]
        serverSteps[summary.cascadeId] = steps
    }

    func failReads(with error: AntigravityRPCError?) {
        readError = error
    }

    /// Answers with only the newest steps of a page, like a read retried with a smaller range.
    func shrinkEarlierPages(to count: Int) {
        earlierPageCap = count
    }

    func failSends(with error: AntigravityRPCError?) {
        sendError = error
    }

    /// Nobody can say whether a message arrived.
    func loseAnswersToSends() {
        losesAnswersToSends = true
    }

    func append(_ step: CascadeStep) {
        serverSteps[step.cascadeId, default: []].append(step)
    }

    /// The host now waits for something else at the same step, as after a rewind.
    func replaceStep(with step: CascadeStep) {
        serverSteps[step.cascadeId] = (serverSteps[step.cascadeId] ?? []).map { $0.stepIndex == step.stepIndex ? step : $0 }
    }

    /// The next approval write times out. `landing` says whether the computer still received it.
    func failNextApprovalWrite(landing: Bool) {
        remainingWriteFailures = 1
        landsFailedWrites = landing
    }

    private func readSteps(_ cascadeId: String) throws -> [CascadeStep] {
        if let readError { throw readError }
        return serverSteps[cascadeId] ?? []
    }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] {
        return Array(try readSteps(cascadeId).suffix(20))
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        Array(try readSteps(cascadeId).suffix(20))
    }

    func refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        tailReads += 1
        return Array(try readSteps(cascadeId).suffix(20))
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        try readSteps(cascadeId)
    }

    func loadEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        let range = max(0, beforeStepIndex - pageSize)..<beforeStepIndex
        earlierReads.append(range)
        return Array(try readSteps(cascadeId).filter { range.contains($0.stepIndex) }.suffix(earlierPageCap))
    }

    func loadWatchEarlierHistoryPage(
        cascadeId: String,
        beforeStepIndex: Int,
        pageSize: Int,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        let range = max(0, beforeStepIndex - pageSize)..<beforeStepIndex
        watchEarlierReads.append(range)
        return try await loadEarlierHistoryPage(
            cascadeId: cascadeId,
            beforeStepIndex: beforeStepIndex,
            pageSize: pageSize,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func checkApprovalStep(
        cascadeId: String,
        sourceCascadeId: String,
        index: Int,
        origin: String?,
        isCloud: Bool
    ) async throws -> CascadeStep? {
        approvalReads += 1
        return try readSteps(cascadeId).first { $0.stepIndex == index }
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        approvalWrites += 1
        decisions.append(decision)
        let fails = remainingWriteFailures > 0
        if fails { remainingWriteFailures -= 1 }
        if !fails || landsFailedWrites {
            serverSteps[step.cascadeId] = (serverSteps[step.cascadeId] ?? []).map { item in
                guard item.stepIndex == step.stepIndex else { return item }
                var settled = item
                settled.status = decision == .reject ? .cancelled : .done
                return settled
            }
        }
        if fails { throw AntigravityRPCError.httpError(statusCode: 504, body: "gateway timeout") }
        return CascadeUserInteractionPayload(
            cascadeId: step.cascadeId,
            stepIndex: step.stepIndex,
            kind: .runCommand,
            runCommand: .init(
                confirm: decision != .reject,
                proposedCommandLine: step.runCommand?.proposedCommandLine ?? "",
                submittedCommandLine: step.runCommand?.commandLine ?? "",
                faceIdVerified: true
            )
        )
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
        record(cascadeId, message, attachments.count, .unspecified, nil)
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
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult {
        if let sendError { throw sendError }
        if losesAnswersToSends {
            return KmpSendMessageResult(
                resolvedCascadeId: cascadeId,
                dispatchedLive: false,
                queuedInOutbox: false,
                errorMessage: "SendUserCascadeMessage timed out",
                deliveryOutcomeUnknown: true
            )
        }
        return record(cascadeId, message, attachments.count, deliveryStrategy, clientMessageId)
    }

    private func record(
        _ cascadeId: String,
        _ text: String,
        _ attachmentCount: Int,
        _ strategy: MessageDeliveryStrategy,
        _ clientMessageId: String?
    ) -> KmpSendMessageResult {
        sent.append(SentMessage(
            cascadeId: cascadeId,
            text: text,
            attachmentCount: attachmentCount,
            strategy: strategy,
            clientMessageId: clientMessageId
        ))
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(
            workspaces: [],
            summaries: serverSummaries,
            succeededInstanceUuids: ["mac-1"],
            cloudSucceeded: true
        )
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Not connected")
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
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Not connected")
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "cas-created" }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func resetTransportConnectionPool(reason: String, force: Bool) async {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

/// Builds a paired store backed by `WatchSyncEngineDouble` with isolated storage.
@MainActor
struct WatchSyncFixture {
    let engine = WatchSyncEngineDouble()
    let store: AntigravitySessionStore
    let summary: CascadeSummary
    var cascadeId: String { summary.cascadeId }

    init(
        steps: (String) -> [CascadeStep],
        status: CortexStepStatus = .done,
        preview: String? = nil,
        loadsStepsOnPhone: Bool = false,
        phoneInBackground: Bool = false
    ) async {
        let cascadeId = "watch-sync-\(UUID().uuidString.lowercased())"
        let serverSteps = steps(cascadeId)
        let count = (serverSteps.map(\.stepIndex).max() ?? -1) + 1
        var summary = CascadeSummary(
            cascadeId: cascadeId, title: "Rate limiter", workspaceUri: "file:///w", status: status,
            stepCount: count, currentStepIndex: count, totalSteps: count, isCloud: false,
            originInstanceUuid: "mac-1", originHostName: "MacBook Pro"
        )
        summary.lastMessagePreview = preview
        self.summary = summary
        await engine.script(summary: summary, steps: serverSteps)

        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("watch-sync-\(UUID().uuidString)", isDirectory: true)
        store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: directory),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        let mac = RemoteHostInstance(
            instanceId: "mac-1", hostname: "MacBook Pro", version: "2.42.0", channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-1")!, isOnline: true, latencyMs: 20
        )
        store.hosts = [mac]
        store.activeHost = mac
        store.availableRelayInstances = [RelayInstanceInfo(uuid: "mac-1", name: "MacBook Pro", status: .connected)]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [summary]
        store.stepsByCascadeId = loadsStepsOnPhone ? [cascadeId: serverSteps] : [:]
        if phoneInBackground { store.suspendNetworkingForBackground() }
    }

    /// Alternating question/answer steps: `Q0, A1, Q2, …`.
    nonisolated static func turns(_ count: Int, every stride: Int = 1) -> (String) -> [CascadeStep] {
        { cascadeId in
            (0..<count * stride).map { index in
                guard index % stride == 0 else {
                    return CascadeStep(cascadeId: cascadeId, stepIndex: index, type: .generic, status: .done, fallbackSummary: "tool")
                }
                let turn = index / stride
                return turn % 2 == 0
                    ? CascadeStep(cascadeId: cascadeId, stepIndex: index, type: .userInput, status: .done, userInput: "Q\(turn)")
                    : CascadeStep(cascadeId: cascadeId, stepIndex: index, type: .plannerResponse, status: .done,
                                  plannerResponse: PlannerResponsePayload(response: "A\(turn)"))
            }
        }
    }

    nonisolated static func waitingCommand(at index: Int = 3, _ line: String = "npm test") -> (String) -> [CascadeStep] {
        { cascadeId in
            let command = RunCommandPayload(commandId: "c", commandLine: line, proposedCommandLine: line, cwd: "/w")
            return [CascadeStep(
                cascadeId: cascadeId, stepIndex: index, type: .runCommand, status: .waiting, runCommand: command,
                requestedInteraction: RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(proposedCommandLine: line, cwd: "/w")
                )
            )]
        }
    }

    nonisolated static func waitingPlan(at index: Int = 3) -> (String) -> [CascadeStep] {
        { cascadeId in
            [CascadeStep(
                cascadeId: cascadeId, stepIndex: index, type: .plannerResponse, status: .waiting,
                plannerResponse: PlannerResponsePayload(response: "Here is the plan")
            )]
        }
    }

    nonisolated static func waitingQuestion(
        at index: Int = 3,
        _ spec: AskQuestionInteractionSpec = AskQuestionInteractionSpec(
            question: "Which limit for staging?",
            options: ["200 a second", "1,000 a second (Recommended)", "No limit"]
        ),
        kind: RequestedInteraction.MemberKind = .askQuestion
    ) -> (String) -> [CascadeStep] {
        { cascadeId in
            [CascadeStep(
                cascadeId: cascadeId, stepIndex: index, type: .generic, status: .waiting,
                requestedInteraction: RequestedInteraction(kind: kind, askQuestion: spec)
            )]
        }
    }

    /// The id the Watch got with the request it shows.
    func requestId(_ steps: (String) -> [CascadeStep] = WatchSyncFixture.waitingCommand()) -> String? {
        steps(cascadeId).first.map { ApprovalRequestReference(step: $0).encoded }
    }

    func waitUntilSent(_ count: Int = 1) async -> [WatchSyncEngineDouble.SentMessage] {
        for _ in 0..<100 {
            let sent = await engine.sent
            if sent.count >= count { return sent }
            try? await Task.sleep(for: .milliseconds(20))
        }
        return await engine.sent
    }
}
