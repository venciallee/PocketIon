import Foundation
import Testing
@testable import AntigravityData

/// Order and safety of queued messages. The shared Kotlin rules are covered by `OutboxOrderingTest`.
@Suite("Queued messages")
@MainActor
struct OutboxOrderingTests {
    private let cascadeId = "11111111-2222-3333-4444-555555555555"
    private let projection = LocalProjectionStore(
        storageDirectory: FileManager.default.temporaryDirectory
            .appendingPathComponent("outbox-ordering-\(UUID().uuidString)", isDirectory: true)
    )

    private func makeStore() -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        store.outboxBackoffDelaysSecondsForTesting = [0.01, 0.01, 0.01, 0.01]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        return store
    }

    private func entry(
        _ text: String,
        stepIndex: Int,
        ageSeconds: TimeInterval = 60,
        attachments: [ComposerAttachmentChip] = []
    ) -> OutboxEntry {
        OutboxEntry(
            cascadeId: cascadeId,
            kind: .userMessage,
            messageText: text,
            createdAt: Date().addingTimeInterval(-ageSeconds),
            attachments: attachments,
            workspaceUri: "file:///Users/dev/demo",
            stepIndex: stepIndex,
            clientMessageId: "msg-\(stepIndex)"
        )
    }

    private func failed(_ text: String, stepIndex: Int, state: SendDeliveryState = .failed) -> PersistedFailedSendRecord {
        PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            message: text,
            errorMessage: "No internet connection",
            attemptCount: 0,
            clientMessageId: "msg-\(stepIndex)",
            deliveryStateCode: state.rawValue
        )
    }

    private func reply(_ index: Int) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Reply \(index)")
        )
    }

    private func bubble(_ text: String, index: Int, isQueued: Bool) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: index,
            type: .userInput,
            status: .done,
            userInput: text,
            isQueuedInOutbox: isQueued,
            clientMessageId: "msg-\(index)"
        )
    }

    private var expired: TimeInterval { AntigravitySessionStore.staleOutboxTTLSeconds + 5 }

    private func queuedTexts() async -> [String] {
        await projection.loadPendingOutbox().map { $0.messageText ?? "" }
    }

    @Test("Host progress alone does not clear a failed message", arguments: [
        SendDeliveryState.failed,
        SendDeliveryState.unknownPendingReconciliation,
    ])
    func hostProgress(state: SendDeliveryState) async {
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.stepsByCascadeId[cascadeId] = [reply(0)]
        await projection.saveFailedSend(failed("Never arrived", stepIndex: 1, state: state))
        await store.hydratePersistedDeliveryState()
        #expect(store.hasFailedSend(for: cascadeId))

        store.applyKmpLiveChatUpdate(KmpLiveChatUpdate(
            cascadeId: cascadeId,
            steps: (0...5).map(reply),
            totalLength: 6,
            runStatus: "CASCADE_RUN_STATUS_IDLE",
            isSnapshotComplete: true
        ))

        #expect(store.hasFailedSend(for: cascadeId))
    }

    @Test("A never-sent message is still marked as failed after a restart")
    func neverSentSurvivesRestart() async {
        await projection.saveProjectedSteps(
            [reply(0), bubble("Never arrived", index: 1, isQueued: false), reply(2), reply(3)],
            for: cascadeId
        )
        await projection.saveFailedSend(failed("Never arrived", stepIndex: 1))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }

        await store.hydratePersistedDeliveryState()

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "Never arrived")
    }

    @Test("Two expired messages: the first is marked as failed and the second stays queued")
    func expiredMessagesDoNotReplaceEachOther() async {
        await projection.enqueueOutbox(entry("First", stepIndex: 1, ageSeconds: expired + 5))
        await projection.enqueueOutbox(entry("Second", stepIndex: 2, ageSeconds: expired))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }

        await store.hydratePersistedDeliveryState()
        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "First")
        #expect(await queuedTexts() == ["Second"])

        await store.replayPendingOutboxInternal(
            promotePersistentFailureToRetry: false,
            incrementRetryOnSkippedUnreachable: true
        )
        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "First")
        #expect(await queuedTexts() == ["Second"])
    }

    @Test("The bubble of the message that failed is marked, not a later one")
    func failureMarksItsOwnBubble() async {
        await projection.enqueueOutbox(entry("First", stepIndex: 1, ageSeconds: expired))
        await projection.enqueueOutbox(entry("Second", stepIndex: 2))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.stepsByCascadeId[cascadeId] = [
            bubble("First", index: 1, isQueued: true),
            bubble("Second", index: 2, isQueued: true),
        ]

        await store.replayPendingOutboxInternal(
            promotePersistentFailureToRetry: false,
            incrementRetryOnSkippedUnreachable: true
        )

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.stepIndex == 1)
        #expect(store.stepsByCascadeId[cascadeId]?.map(\.isQueuedInOutbox) == [false, true])
    }

    @Test("Deleting a failed message keeps the queued ones")
    func dismissKeepsQueuedMessages() async throws {
        await projection.saveFailedSend(failed("Same text", stepIndex: 1))
        await projection.enqueueOutbox(entry("Same text", stepIndex: 2))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.stepsByCascadeId[cascadeId] = [
            bubble("Same text", index: 1, isQueued: false),
            bubble("Same text", index: 2, isQueued: true),
        ]
        await store.hydratePersistedDeliveryState()

        store.dismissFailedSend(for: cascadeId)
        for _ in 0..<100 where await !projection.loadFailedSends().isEmpty {
            try await Task.sleep(nanoseconds: 10_000_000)
        }

        #expect(!store.hasFailedSend(for: cascadeId))
        #expect(await queuedTexts() == ["Same text"])
        #expect(store.stepsByCascadeId[cascadeId]?.map(\.stepIndex) == [2])
    }

    @Test("A queued message with only an attachment is kept")
    func attachmentOnlyMessageIsKept() async {
        let photo = ComposerAttachmentChip(
            id: "img-1",
            kind: .imageScreenshot,
            label: "photo.jpg",
            targetUri: "attachment://photo/1/photo.jpg",
            mimeType: "image/jpeg",
            byteSize: 4,
            inlineBase64Data: "dGVzdA=="
        )
        await projection.enqueueOutbox(entry("", stepIndex: 1, attachments: [photo]))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }

        await store.hydratePersistedDeliveryState()
        await store.replayPendingOutboxInternal(
            promotePersistentFailureToRetry: false,
            incrementRetryOnSkippedUnreachable: true
        )

        #expect(await projection.loadPendingOutbox().count == 1)
    }

    @Test("The replay loop outlives a long wait and picks up requests made while it runs")
    func replayLoopKeepsRunning() async throws {
        await projection.enqueueOutbox(entry("First", stepIndex: 1))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }

        store.schedulePendingOutboxAutoReplay()
        // Far more looks than the old fixed number of 48.
        try await Task.sleep(nanoseconds: 1_500_000_000)

        #expect(store.outboxAutoReplayTask != nil)
        #expect(await queuedTexts() == ["First"])
        #expect(await projection.loadPendingOutbox().first?.retryCount == 0)
    }

    @Test("Retry now keeps the automatic replay for messages that stay queued")
    func retryNowRestartsTheLoop() async {
        await projection.enqueueOutbox(entry("First", stepIndex: 1))
        await projection.enqueueOutbox(OutboxEntry(
            cascadeId: "66666666-7777-8888-9999-aaaaaaaaaaaa",
            kind: .userMessage,
            messageText: "Added during the replay",
            workspaceUri: "file:///Users/dev/demo"
        ))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.outboxBackoffDelaysSecondsForTesting = [60, 60, 60, 60]
        store.inFlightSwiftOutboxIds = Set(await projection.loadPendingOutbox().map(\.id))

        await store.replayPendingOutboxNow()

        #expect(await projection.loadPendingOutbox().count == 2)
        #expect(store.outboxAutoReplayTask != nil)
    }
}
