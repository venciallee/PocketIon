import XCTest
@testable import AntigravityData

private actor WorkspaceStreamKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "WorkspaceStreamKmpEngineDouble" }
    nonisolated var isSummaryStreamHealthy: Bool { true }

    private var workspaceContinuation: AsyncStream<[WorkspaceInfo]>.Continuation?
    private let workspaceStreamValue: AsyncStream<[WorkspaceInfo]>

    init() {
        var captured: AsyncStream<[WorkspaceInfo]>.Continuation?
        self.workspaceStreamValue = AsyncStream { continuation in
            captured = continuation
        }
        self.workspaceContinuation = captured
    }

    func emitWorkspaces(_ workspaces: [WorkspaceInfo]) {
        workspaceContinuation?.yield(workspaces)
    }

    func finish() {
        workspaceContinuation?.finish()
    }

    nonisolated func workspaceUpdatesStream() -> AsyncStream<[WorkspaceInfo]> {
        workspaceStreamValue
    }

    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
        AsyncStream { $0.finish() }
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] { [] }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "" }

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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}

    func replayPendingOutbox(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> Int { 0 }

    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]? { nil }
    func triggerAutomationNow(automationId: String, instanceUuidOverride: String?) async throws -> Bool { false }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
    nonisolated func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {}
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

@MainActor
final class BackgroundProjectRenameSyncTests: XCTestCase {

    func testBackgroundWorkspaceStreamReconcilesRenamedLocalProjectOnIOS() async throws {
        let hostId = "mac-ios-rename-01"
        let hostName = "DemoMac"
        let stableProjectId = "dddddddd-eeee-4fff-8000-222222222222"
        let engine = WorkspaceStreamKmpEngineDouble()

        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostId)")!,
            isOnline: true
        )

        let initialWorkspaces = [
            WorkspaceInfo(
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                displayName: "NewApp",
                activeBranch: "main",
                isCloud: false,
                localProjectId: nil,
                originInstanceUuid: hostId,
                originHostName: hostName
            )
        ]
        let initialSummaries = [
            CascadeSummary(
                cascadeId: "cas-new-1",
                title: "Post-rename chat",
                projectSlug: "NewApp",
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostId,
                originHostName: hostName,
                hasResolvedTitle: true
            ),
            CascadeSummary(
                cascadeId: "cas-old-1",
                title: "Pre-rename chat",
                projectSlug: "OldApp",
                workspaceUri: "file:///Users/dev/workspace/OldApp",
                branchName: "main",
                status: .done,
                stepCount: 15,
                updatedAt: Date(timeIntervalSince1970: 1_740_000_100),
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostId,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]

        var reconciledInitSummaries = initialSummaries
        let initialProjects = AntigravitySessionStore.reconcileLiveProjects(
            workspaces: initialWorkspaces,
            summaries: &reconciledInitSummaries,
            existingProjects: [],
            hostName: hostName
        )

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projects: initialProjects,
            workspaces: initialWorkspaces,
            selectedWorkspaceUri: "file:///Users/dev/workspace/OldApp",
            summaries: reconciledInitSummaries,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.isNetworkingSuspended = false
        store.selectedProjectId = "OldApp"

        XCTAssertEqual(
            Set(store.projects.filter { !$0.isNoProject }.map { $0.name }),
            Set(["NewApp", "OldApp"]),
            "Before background ReadProject hydration, OldApp and NewApp are split"
        )

        store.startKmpSummarySubscriptionIfNeeded()

        await engine.emitWorkspaces([
            WorkspaceInfo(
                workspaceUri: "file:///Users/dev/workspace/NewApp",
                displayName: "NewApp",
                activeBranch: "main",
                isCloud: false,
                localProjectId: stableProjectId,
                originInstanceUuid: hostId,
                originHostName: hostName
            )
        ])

        let deadline = ContinuousClock.now + .seconds(2)
        while ContinuousClock.now < deadline {
            let names = store.projects.filter { !$0.isNoProject }.map { $0.name }
            if names == ["NewApp"] && store.summaries.allSatisfy({ $0.projectSlug == "NewApp" }) {
                break
            }
            try await Task.sleep(for: .milliseconds(20))
        }

        XCTAssertEqual(
            store.projects.filter { !$0.isNoProject }.map { $0.name },
            ["NewApp"],
            "Background KMP workspace update must immediately merge OldApp into NewApp on iOS"
        )
        XCTAssertEqual(store.projects.first { !$0.isNoProject }?.localProjectId, stableProjectId)
        XCTAssertTrue(store.summaries.allSatisfy { $0.projectSlug == "NewApp" })
        XCTAssertTrue(store.summaries.allSatisfy { $0.workspaceUri == "file:///Users/dev/workspace/NewApp" })

        await engine.finish()
        store.cancelAllSummaryStreams()
    }
}
