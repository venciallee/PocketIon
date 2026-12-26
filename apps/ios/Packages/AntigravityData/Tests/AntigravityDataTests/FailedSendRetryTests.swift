import Foundation
import Testing
@testable import AntigravityData

/// What happens to a failed message, and to the messages around it, once the user acts.
/// The shared Kotlin rules are covered by `FailedSendRetryTest`.
@Suite("Failed messages")
@MainActor
struct FailedSendRetryTests {
    private let cascadeId = "11111111-2222-3333-4444-555555555555"
    private let projection = LocalProjectionStore(
        storageDirectory: FileManager.default.temporaryDirectory
            .appendingPathComponent("failed-send-retry-\(UUID().uuidString)", isDirectory: true)
    )

    private func makeStore() -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        store.outboxBackoffDelaysSecondsForTesting = [60, 60, 60, 60]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isDeviceNetworkReachable = false
        store.rpcClient = AntigravityRPCClient(host: store.activeHost, csrfToken: "demo-csrf")
        store.activeCascadeId = cascadeId
        return store
    }

    private func entry(_ text: String, stepIndex: Int, ageSeconds: TimeInterval) -> OutboxEntry {
        OutboxEntry(
            cascadeId: cascadeId,
            kind: .userMessage,
            messageText: text,
            createdAt: Date().addingTimeInterval(-ageSeconds),
            workspaceUri: "file:///Users/dev/demo",
            stepIndex: stepIndex,
            clientMessageId: "msg-\(stepIndex)"
        )
    }

    /// Failed a minute ago.
    private func failed(_ text: String, stepIndex: Int, state: SendDeliveryState = .failed) -> PersistedFailedSendRecord {
        PersistedFailedSendRecord(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            message: text,
            errorMessage: "No internet connection",
            attemptCount: 0,
            failedAt: Date().addingTimeInterval(-60),
            clientMessageId: "msg-\(stepIndex)",
            deliveryStateCode: state.rawValue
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
            clientMessageId: "msg-\(index)",
            isOptimisticLocal: true
        )
    }

    private func queuedTexts() async -> [String] {
        await projection.loadPendingOutbox().map { $0.messageText ?? "" }
    }

    private func waitUntil(_ condition: () async -> Bool) async throws {
        for _ in 0..<200 where await !condition() {
            try await Task.sleep(nanoseconds: 10_000_000)
        }
    }

    @Test("A retried message goes ahead of the ones that waited for it")
    func retryKeepsOrder() async throws {
        await projection.saveFailedSend(failed("Same text", stepIndex: 1))
        await projection.enqueueOutbox(entry("Same text", stepIndex: 2, ageSeconds: 120))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.stepsByCascadeId[cascadeId] = [
            bubble("Same text", index: 1, isQueued: false),
            bubble("Same text", index: 2, isQueued: true),
        ]
        await store.hydratePersistedDeliveryState()

        store.retryLastFailedSend(for: cascadeId)
        try await waitUntil { await projection.loadPendingOutbox().count == 2 }

        #expect(await projection.loadPendingOutbox().map(\.clientMessageId) == ["msg-1", "msg-2"])
        #expect(store.stepsByCascadeId[cascadeId]?.first?.clientMessageId == "msg-2", "only its own bubble moves")
    }

    @Test("A new message leaves the failed one for the user")
    func newMessageKeepsTheFailedOne() async throws {
        await projection.saveFailedSend(failed("First", stepIndex: 1))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.stepsByCascadeId[cascadeId] = [bubble("First", index: 1, isQueued: false)]
        await store.hydratePersistedDeliveryState()

        store.composerDraftText = "Third"
        #expect(store.sendCurrentDraft(bypassStreamingQueue: true))
        try await waitUntil { await queuedTexts() == ["Third"] }

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "First")
        #expect(await projection.loadFailedSends().map(\.message) == ["First"])
    }

    @Test("Only messages that were queued before the failure wait for it")
    func holdRule() {
        let first = failed("First", stepIndex: 1)
        #expect(OutboxQueuePolicy.isHeld(entry("Second", stepIndex: 2, ageSeconds: 120), by: first))
        #expect(!OutboxQueuePolicy.isHeld(entry("Third", stepIndex: 3, ageSeconds: 0), by: first))
        #expect(!OutboxQueuePolicy.isHeld(entry("First", stepIndex: 1, ageSeconds: 120), by: first))
    }

    @Test("A second failure stays in the queue instead of replacing the first")
    func secondFailureWaits() async {
        await projection.saveFailedSend(failed("First", stepIndex: 1))
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        await store.hydratePersistedDeliveryState()
        await projection.enqueueOutbox(entry("Third", stepIndex: 3, ageSeconds: 0))

        await store.replayPendingOutboxInternal(
            promotePersistentFailureToRetry: true,
            incrementRetryOnSkippedUnreachable: true
        )

        #expect(store.lastFailedSendByCascadeId[cascadeId]?.message == "First")
        #expect(await queuedTexts() == ["Third"])
        let waiting = await projection.loadPendingOutbox()
        #expect(OutboxQueuePolicy.isHeld(waiting[0], by: store.lastFailedSendByCascadeId[cascadeId]))
    }

    @Test("Opening a chat does not take the bubble of a queued message for progress on the host")
    func openingAChatKeepsTheFailure() async throws {
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: "demo-mac",
            hostname: "demo-mac",
            version: "1.0.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:19991")!,
            isOnline: true,
            latencyMs: 0
        )
        store.rpcClient = AntigravityRPCClient(host: store.activeHost, csrfToken: "demo-csrf")
        store.lastFailedSendByCascadeId[cascadeId] = failed("First", stepIndex: 1, state: .unknownPendingReconciliation)
        store.stepsByCascadeId[cascadeId] = [
            bubble("First", index: 1, isQueued: false),
            bubble("Second", index: 2, isQueued: true),
        ]

        store.syncStepsForCascade(cascadeId, pollUntilIdle: false, forceRefresh: false)
        try await Task.sleep(nanoseconds: 300_000_000)

        #expect(store.hasFailedSend(for: cascadeId))
    }

    @Test("A failed message does not change the bubble of a queued one with the same text")
    func sameTextKeepsItsQueuedBubble() {
        let store = makeStore()
        defer { store.suspendNetworkingForBackground() }
        store.stepsByCascadeId[cascadeId] = [
            bubble("Continue", index: 1, isQueued: true),
            bubble("Continue", index: 2, isQueued: true),
        ]

        store.applyKmpChatDeliveryState(KmpChatDeliveryStateSnapshot(
            pendingOutboxCount: 1,
            failedSendsByCascadeId: [cascadeId: failed("Continue", stepIndex: 1)]
        ))

        #expect(store.stepsByCascadeId[cascadeId]?.map(\.isQueuedInOutbox) == [false, true])
    }
}
