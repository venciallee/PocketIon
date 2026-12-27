import Foundation
import XCTest
@testable import AntigravityData

@MainActor
final class ServerSyncedSteerAndQueueTests: XCTestCase {

    private actor RecordingQueueEngine: AntigravityKmpEnginePort {
        nonisolated var engineName: String { "RecordingQueueEngine" }
        private(set) var sentQueued: [(cascadeId: String, text: String, clientMessageId: String?)] = []
        private(set) var deletedMessages: [(cascadeId: String, messageId: String)] = []
        private var onSendQueued: (@Sendable () -> Void)?
        private var onDeleteMessage: (@Sendable () -> Void)?

        func setCallbacks(
            onSendQueued: (@Sendable () -> Void)?,
            onDeleteMessage: (@Sendable () -> Void)?
        ) {
            self.onSendQueued = onSendQueued
            self.onDeleteMessage = onDeleteMessage
        }

        func connectDirectLan(
            endpointURLString: String,
            csrfToken: String,
            certSHA256: String?,
            hostName: String,
            isRestoringSavedSession: Bool
        ) async throws -> BackendHandshakeResult {
            BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], resolvedHostname: hostName, isSelectedHostOnline: true)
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
            BackendHandshakeResult(latencyMs: 15, workspaces: [], summaries: [], resolvedHostname: hostName, resolvedInstanceUuid: resolvedInstanceUuid, isSelectedHostOnline: true)
        }

        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
        }

        func refreshWorkspacesAndSummaries(
            hostScope: AgentsHostFilterScope,
            skipRelayListRefresh: Bool
        ) async throws -> KmpFederatedSyncResult {
            KmpFederatedSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [],
                availableRelayInstances: [],
                succeededInstanceUuids: [],
                cloudSucceeded: false,
                latencyMs: 10
            )
        }

        func syncSteps(
            cascadeId: String,
            knownStepCount: Int,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            []
        }

        func startConversation(
            workspaceUri: String,
            initialPrompt: String,
            modelId: String,
            cloudProjectId: String?,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> String {
            "srv-new"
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
            KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
        }

        func sendQueuedFollowUpToServer(
            cascadeId: String,
            text: String,
            attachments: [ComposerAttachmentChip],
            clientMessageId: String?,
            modelId: String,
            effort: ThinkingEffortLevel,
            mode: CascadeExecutionMode,
            agentPersona: String,
            isCloud: Bool,
            cloudProjectId: String?,
            permissionPreset: AgentPermissionPreset?,
            instanceUuidOverride: String?
        ) async throws -> Bool {
            sentQueued.append((cascadeId, text, clientMessageId))
            onSendQueued?()
            return true
        }

        func deleteServerAgentMessage(
            cascadeId: String,
            messageId: String,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> Bool {
            deletedMessages.append((cascadeId, messageId))
            onDeleteMessage?()
            return true
        }

        func resolveWaitingInteraction(
            step: CascadeStep,
            decision: InteractionDecision,
            workspaceUri: String?,
            instanceUuidOverride: String?
        ) async throws -> CascadeUserInteractionPayload {
            CascadeUserInteractionPayload(cascadeId: step.cascadeId, stepIndex: step.stepIndex, kind: .runCommand)
        }

        func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
        func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
        nonisolated func onBackground() {}
        func onForeground() async {}
        func disconnectAndClearCredentials() async {}
        func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
        nonisolated func syncSelectedHostScope(_ scope: AgentsHostFilterScope) {}
        nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
        nonisolated func workspaceUpdatesStream() -> AsyncStream<[WorkspaceInfo]> { AsyncStream { $0.finish() } }
        nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> { AsyncStream { $0.finish() } }
        nonisolated func failedConversationListUpdatesStream() -> AsyncStream<Set<String>> { AsyncStream { $0.finish() } }
        nonisolated var failedConversationListHostKeys: Set<String> { [] }
    }

    func testQueuedMessagesPersistAcrossRestartAndSyncWithServer() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("PocketIonQueueSyncTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let engine = RecordingQueueEngine()
        let sendExp = expectation(description: "WHEN_IDLE sent to server")
        let deleteExp = expectation(description: "DeleteAgentMessage sent to server")
        await engine.setCallbacks(
            onSendQueued: { sendExp.fulfill() },
            onDeleteMessage: { deleteExp.fulfill() }
        )

        let cid = "srv-ios-conv-1"
        let host = RemoteHostInstance(
            instanceId: "lan-dev-box",
            hostname: "DevBox",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42101")!
        )
        let store1 = AntigravitySessionStore(activeHost: host, projectionStore: projectionStore, kmpEngine: engine)
        store1.isVerificationMode = false
        store1.hasPairedBackend = false
        store1.isDeviceNetworkReachable = true
        store1.summaries = [
            CascadeSummary(cascadeId: cid, title: "Active", workspaceUri: "file:///Users/dev/demo", status: .inProgress, stepCount: 1)
        ]
        store1.activeCascadeId = cid

        store1.enqueueFollowUpMessage("Run Swift tests next")
        await fulfillment(of: [sendExp], timeout: 3.0)
        let sent = await engine.sentQueued
        XCTAssertEqual(sent.count, 1)
        XCTAssertEqual(sent[0].cascadeId, cid)
        XCTAssertEqual(sent[0].text, "Run Swift tests next")

        var savedOnDisk: [QueuedMessageItem] = []
        for _ in 0..<100 {
            savedOnDisk = await projectionStore.loadQueuedMessages()
            if !savedOnDisk.isEmpty { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertEqual(savedOnDisk.count, 1)

        // Simulate app restart with fresh store sharing the same LocalProjectionStore
        let store2 = AntigravitySessionStore(activeHost: host, projectionStore: projectionStore, kmpEngine: engine)
        store2.isVerificationMode = false
        store2.hasPairedBackend = false
        store2.isDeviceNetworkReachable = true
        store2.summaries = [
            CascadeSummary(cascadeId: cid, title: "Active", workspaceUri: "file:///Users/dev/demo", status: .inProgress, stepCount: 1)
        ]
        store2.activeCascadeId = cid
        await store2.hydratePersistedDeliveryState()
        XCTAssertEqual(store2.queuedMessages.count, 1)
        XCTAssertEqual(store2.queuedMessages[0].text, "Run Swift tests next")

        // Server live stream delivers both queued item echo (with serverMessageId) and pending Steer!
        store2.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [
                    CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Start task"),
                    CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .inProgress, fallbackSummary: "Running"),
                ],
                totalLength: 2,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: true,
                pendingAgentMessages: [
                    PendingAgentMessage(
                        id: "srv-q-1",
                        cascadeId: cid,
                        text: "Run Swift tests next",
                        deliveryStrategy: .whenIdle,
                        clientMessageId: store2.queuedMessages[0].clientMessageId
                    ),
                    PendingAgentMessage(
                        id: "srv-q-2",
                        cascadeId: cid,
                        text: "Queued from PC",
                        deliveryStrategy: .whenIdle
                    ),
                    PendingAgentMessage(
                        id: "srv-steer-1",
                        cascadeId: cid,
                        text: "Use strict concurrency",
                        deliveryStrategy: .nextInvocation,
                        clientMessageId: "cli-steer-1"
                    ),
                ],
                hasPendingAgentMessagesUpdate: true
            )
        )

        // Both Queue items synced (including PC's item) AND pending Steer bubble restored in timeline!
        XCTAssertEqual(store2.queuedMessages.count, 2)
        XCTAssertEqual(store2.queuedMessages[0].serverMessageId, "srv-q-1")
        XCTAssertEqual(store2.queuedMessages[1].serverMessageId, "srv-q-2")
        XCTAssertEqual(store2.queuedMessages[1].text, "Queued from PC")

        let timeline = store2.stepsByCascadeId[cid] ?? []
        XCTAssertEqual(timeline.count, 3)
        XCTAssertEqual(timeline.last?.userInput, "Use strict concurrency")
        XCTAssertEqual(timeline.last?.deliveryStrategy, .nextInvocation)
        XCTAssertEqual(timeline.last?.serverMessageId, "srv-steer-1")

        // Unsend PC's queued item -> calls DeleteAgentMessage with serverMessageId
        store2.unsendQueuedMessage(id: store2.queuedMessages[1].id)
        await fulfillment(of: [deleteExp], timeout: 3.0)
        let deleted = await engine.deletedMessages
        XCTAssertEqual(deleted.last?.cascadeId, cid)
        XCTAssertEqual(deleted.last?.messageId, "srv-q-2")
    }
}
