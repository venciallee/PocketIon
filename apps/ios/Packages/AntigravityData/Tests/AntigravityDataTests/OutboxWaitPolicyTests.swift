import XCTest
@testable import AntigravityData

/// Queued messages and approvals must survive a short loss of the phone's connection.
/// The shared Kotlin rules are covered by `NetworkRecoveryDomainTest`.
@MainActor
final class OutboxWaitPolicyTests: XCTestCase {
    private let cascadeId = "demo-recovery-chat"
    private let notSent = AntigravityRPCError.httpError(
        statusCode: 504,
        body: "Not sent: no answer on the phone network path"
    )

    func testWaitGrowsWithTheAgeOfTheMessage() {
        let delays: [TimeInterval] = [2, 5, 12, 25]
        let waits = [0, 3, 10, 60, 500].map { OutboxWaitPolicy.waitDelay(age: $0, delays: delays) }
        XCTAssertEqual(waits, [2, 5, 12, 25, 25])
        XCTAssertEqual(OutboxWaitPolicy.waitDelay(age: 0, delays: []), 0)
    }

    func testOnlyMessagesOlderThanTheLimitHaveWaitedTooLong() {
        let now = Date()
        let limit = AntigravitySessionStore.staleOutboxTTLSeconds
        XCTAssertFalse(OutboxWaitPolicy.hasWaitedTooLong(createdAt: now.addingTimeInterval(-limit + 1), now: now))
        XCTAssertTrue(OutboxWaitPolicy.hasWaitedTooLong(createdAt: now.addingTimeInterval(-limit - 1), now: now))
    }

    func testOnlyProvenLocalRefusalsCountAsNotSent() {
        XCTAssertTrue(OutboxWaitPolicy.isNotSent(notSent))
        XCTAssertTrue(OutboxWaitPolicy.isRefusedBeforeSending(notSent))
        let circuitOpen = AntigravityRPCError.httpError(statusCode: 503, body: "CIRCUIT_OPEN: retry later")
        XCTAssertTrue(OutboxWaitPolicy.isRefusedBeforeSending(circuitOpen))

        let timedOut = AntigravityRPCError.httpError(statusCode: 504, body: "Gateway timeout")
        XCTAssertFalse(OutboxWaitPolicy.isNotSent(timedOut))
        XCTAssertFalse(OutboxWaitPolicy.isRefusedBeforeSending(timedOut))
    }

    func testAnUnsentApprovalStaysAvailableButATimeoutMustBeChecked() {
        XCTAssertFalse(AntigravitySessionStore.isUncertainApproval(notSent))
        XCTAssertTrue(AntigravitySessionStore.isUncertainApproval(
            AntigravityRPCError.httpError(statusCode: 504, body: "Gateway timeout")
        ))
    }

    func testWaitingForAConnectionDoesNotUseUpSendAttempts() async throws {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("outbox-wait-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let projection = LocalProjectionStore(storageDirectory: directory)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        defer { store.suspendNetworkingForBackground() }
        store.outboxBackoffDelaysSecondsForTesting = [0.005, 0.005, 0.005, 0.005]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        await projection.enqueueOutbox(OutboxEntry(
            cascadeId: cascadeId,
            kind: .userMessage,
            messageText: "Hello",
            createdAt: Date().addingTimeInterval(-60),
            workspaceUri: "file:///Users/dev/demo"
        ))
        store.pendingOutboxCount = 1

        store.schedulePendingOutboxAutoReplay()
        try await Task.sleep(nanoseconds: 300_000_000)
        store.outboxAutoReplayTask?.cancel()

        let entries = await projection.loadPendingOutbox()
        XCTAssertEqual(entries.count, 1, "The message must still be queued")
        XCTAssertEqual(entries.first?.retryCount, 0)
        XCTAssertNil(store.lastFailedSendByCascadeId[cascadeId])
    }
}
