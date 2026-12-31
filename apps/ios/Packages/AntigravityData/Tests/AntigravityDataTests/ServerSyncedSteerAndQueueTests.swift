import Foundation
import XCTest
@testable import AntigravityData

@MainActor
final class ServerSyncedSteerAndQueueTests: XCTestCase {

    private actor RecordingQueueEngine: AntigravityKmpEnginePort {
        nonisolated var engineName: String { "RecordingQueueEngine" }
        private(set) var sentQueued: [(cascadeId: String, text: String, clientMessageId: String?, isCloud: Bool)] = []
        private(set) var deletedMessages: [(cascadeId: String, messageId: String, isCloud: Bool)] = []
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
            sentQueued.append((cascadeId, text, clientMessageId, isCloud))
            onSendQueued?()
            return true
        }

        func deleteServerAgentMessage(
            cascadeId: String,
            messageId: String,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> Bool {
            deletedMessages.append((cascadeId, messageId, isCloud))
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

    func testCloudWithdrawOnEditAndRestoreOnCancelAndUnsend() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("PocketIonCloudQueueEditTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let engine = RecordingQueueEngine()
        let withdrawExp = expectation(description: "Withdraw both Cloud queued items on edit")
        withdrawExp.expectedFulfillmentCount = 2
        let cancelRestoreExp = expectation(description: "Re-enqueue both Cloud queued items on cancel")
        cancelRestoreExp.expectedFulfillmentCount = 2
        await engine.setCallbacks(
            onSendQueued: { cancelRestoreExp.fulfill() },
            onDeleteMessage: { withdrawExp.fulfill() }
        )

        let cid = "v1/default/jetski_remote_agent/cloud-edit-1"
        let host = RemoteHostInstance(
            instanceId: "cloud-relay",
            hostname: "Antigravity Cloud",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com")!
        )
        let store = AntigravitySessionStore(activeHost: host, projectionStore: projectionStore, kmpEngine: engine)
        store.isVerificationMode = false
        store.hasPairedBackend = false
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Cloud Run",
                workspaceUri: "file:///workspace/app",
                status: .inProgress,
                stepCount: 2,
                isCloud: true,
                cloudProjectId: "proj-1"
            )
        ]
        store.activeCascadeId = cid

        store.reconcileServerPendingQueuedMessages(
            for: cid,
            serverQueued: [
                PendingAgentMessage(id: "cloud-q-1", cascadeId: cid, text: "Step one", deliveryStrategy: .whenIdle),
                PendingAgentMessage(id: "cloud-q-2", cascadeId: cid, text: "Step two", deliveryStrategy: .whenIdle),
            ]
        )
        XCTAssertEqual(store.queuedMessages.count, 2)

        // Tapping edit withdraws both Cloud items immediately via DeleteAgentMessage(isCloud: true)
        store.beginEditingQueuedMessage(id: store.queuedMessages[0].id)
        await fulfillment(of: [withdrawExp], timeout: 3.0)
        let withdrawn = await engine.deletedMessages
        XCTAssertEqual(withdrawn.map(\.messageId), ["cloud-q-1", "cloud-q-2"])
        XCTAssertTrue(withdrawn.allSatisfy(\.isCloud))

        // Canceling edit restores both Cloud items in exact original order via WHEN_IDLE(isCloud: true)
        store.cancelEditingQueuedMessage()
        await fulfillment(of: [cancelRestoreExp], timeout: 3.0)
        let restored = await engine.sentQueued
        XCTAssertEqual(restored.map(\.text), ["Step one", "Step two"])
        XCTAssertTrue(restored.allSatisfy(\.isCloud))
    }

    func testUnsendBeforeEchoSurvivesEmptyFramesSuppressesSteerAndDeletesLateEchoWithoutClientId() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("PocketIonUnsendRaceTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let engine = RecordingQueueEngine()
        let sendExp = expectation(description: "WHEN_IDLE sent to server")
        let deleteExp = expectation(description: "Late echo deleted via DeleteAgentMessage")
        await engine.setCallbacks(
            onSendQueued: { sendExp.fulfill() },
            onDeleteMessage: { deleteExp.fulfill() }
        )

        let cid = "srv-ios-unsend-race-1"
        let otherCid = "srv-ios-other-2"
        let host = RemoteHostInstance(
            instanceId: "lan-dev-box",
            hostname: "DevBox",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42101")!
        )
        let store = AntigravitySessionStore(activeHost: host, projectionStore: projectionStore, kmpEngine: engine)
        store.isVerificationMode = false
        store.hasPairedBackend = false
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(cascadeId: cid, title: "Active", workspaceUri: "file:///Users/dev/demo", status: .inProgress, stepCount: 1)
        ]
        store.activeCascadeId = cid

        store.enqueueFollowUpMessage("输入框残影是什么问题")
        await fulfillment(of: [sendExp], timeout: 3.0)
        guard let queuedId = store.queuedMessages.first?.id else {
            return XCTFail("Expected queued item")
        }

        // User unsends BEFORE server echoes serverMessageId
        store.unsendQueuedMessage(id: queuedId)
        XCTAssertTrue(store.queuedMessages.isEmpty)

        // Intervening empty frame for same cascade and frame for another cascade must NOT wipe pending deletion
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [],
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false,
                pendingAgentMessages: [],
                hasPendingAgentMessagesUpdate: true
            )
        )
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: otherCid,
                steps: [],
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false,
                pendingAgentMessages: [],
                hasPendingAgentMessagesUpdate: true
            )
        )

        // Late server echo arrives WITHOUT clientMessageId and classified as NEXT_INVOCATION (Steer):
        // must be suppressed from both timeline Steer projection and queued list, and deleted on server.
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [
                    CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "为啥 Apple Watch 还没连上"),
                ],
                totalLength: 1,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: true,
                pendingAgentMessages: [
                    PendingAgentMessage(
                        id: "srv-late-echo-ios-99",
                        cascadeId: cid,
                        text: "输入框残影是什么问题",
                        deliveryStrategy: .nextInvocation,
                        clientMessageId: nil
                    ),
                ],
                hasPendingAgentMessagesUpdate: true
            )
        )

        XCTAssertTrue(store.queuedMessages.isEmpty)
        XCTAssertTrue((store.serverPendingSteersByCascadeId[cid] ?? []).isEmpty)
        XCTAssertEqual((store.stepsByCascadeId[cid] ?? []).count, 1)

        await fulfillment(of: [deleteExp], timeout: 3.0)
        let deleted = await engine.deletedMessages
        XCTAssertEqual(deleted.map(\.messageId), ["srv-late-echo-ios-99"])
    }

    func testDeliberateIdenticalRequeueAfterUnsendIsNotFalselyDeleted() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("PocketIonRequeueSameTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let engine = RecordingQueueEngine()
        let firstSendExp = expectation(description: "First WHEN_IDLE send")
        let secondSendExp = expectation(description: "Second WHEN_IDLE send")
        await engine.setCallbacks(onSendQueued: { firstSendExp.fulfill() }, onDeleteMessage: nil)

        let cid = "srv-ios-requeue-same-1"
        let host = RemoteHostInstance(
            instanceId: "lan-dev-box",
            hostname: "DevBox",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42101")!
        )
        let store = AntigravitySessionStore(activeHost: host, projectionStore: projectionStore, kmpEngine: engine)
        store.isVerificationMode = false
        store.hasPairedBackend = false
        store.isDeviceNetworkReachable = true
        store.summaries = [
            CascadeSummary(cascadeId: cid, title: "Active", workspaceUri: "file:///Users/dev/demo", status: .inProgress, stepCount: 1)
        ]
        store.activeCascadeId = cid

        store.enqueueFollowUpMessage("Run lint")
        await fulfillment(of: [firstSendExp], timeout: 3.0)
        guard let firstId = store.queuedMessages.first?.id else { return XCTFail("Expected first queued item") }
        store.unsendQueuedMessage(id: firstId)

        // Deliberately queue identical text again
        await engine.setCallbacks(onSendQueued: { secondSendExp.fulfill() }, onDeleteMessage: nil)
        store.enqueueFollowUpMessage("Run lint")
        await fulfillment(of: [secondSendExp], timeout: 3.0)
        guard let secondId = store.queuedMessages.first?.id else { return XCTFail("Expected second queued item") }

        let visible = store.reconcilePendingAgentMessages(
            for: cid,
            serverMessages: [
                PendingAgentMessage(
                    id: "srv-second-ios-1",
                    cascadeId: cid,
                    text: "Run lint",
                    deliveryStrategy: .whenIdle,
                    clientMessageId: nil
                ),
            ]
        )
        XCTAssertEqual(visible.count, 1)
        XCTAssertEqual(store.queuedMessages.count, 1)
        XCTAssertEqual(store.queuedMessages[0].id, secondId)
        XCTAssertEqual(store.queuedMessages[0].serverMessageId, "srv-second-ios-1")
        let deleted = await engine.deletedMessages
        XCTAssertTrue(deleted.isEmpty)
    }
}
