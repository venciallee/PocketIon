import Foundation
import Testing
@testable import AntigravityData

/// The shared Kotlin rules are covered by `StoredOutboxTest`.
@Suite("Stored send queue")
struct StoredOutboxTests {
    private let directory = FileManager.default.temporaryDirectory
        .appendingPathComponent("stored-outbox-\(UUID().uuidString)", isDirectory: true)
    /// The folder that the store creates inside the given one.
    private var files: URL { directory.appendingPathComponent("AntigravityProjections", isDirectory: true) }

    private func entry(_ text: String) -> OutboxEntry {
        OutboxEntry(cascadeId: "demo-chat", kind: .userMessage, messageText: text)
    }

    /// Stores two messages and makes the first one unreadable, as after going back to an older app version.
    private func storeWithDamagedFirstEntry() async throws -> Data {
        let store = LocalProjectionStore(storageDirectory: directory)
        await store.enqueueOutbox(entry("damaged"))
        await store.enqueueOutbox(entry("intact"))
        let file = files.appendingPathComponent("outbox_queue.json")
        var items = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [[String: Any]])
        items[0]["kind"] = "fromTheFuture"
        let damaged = try JSONSerialization.data(withJSONObject: items)
        try damaged.write(to: file)
        return damaged
    }

    @Test("One unreadable message does not take the others with it")
    func oneUnreadableMessageKeepsTheOthers() async throws {
        let damaged = try await storeWithDamagedFirstEntry()

        await LocalProjectionStore(storageDirectory: directory).enqueueOutbox(entry("new"))

        let reloaded = await LocalProjectionStore(storageDirectory: directory).loadPendingOutbox()
        #expect(reloaded.map(\.messageText) == ["intact", "new"])
        let stored = try FileManager.default.contentsOfDirectory(at: files, includingPropertiesForKeys: nil)
        #expect(stored.contains { (try? Data(contentsOf: $0)) == damaged }, "what could not be read is kept in a copy")
    }

    @Test("Clearing the queue also clears the copy")
    func clearingRemovesTheCopy() async throws {
        _ = try await storeWithDamagedFirstEntry()
        let store = LocalProjectionStore(storageDirectory: directory)
        _ = await store.loadPendingOutbox()

        await store.clearCachedProjections(includeOutbox: true)

        let names = try FileManager.default.contentsOfDirectory(atPath: files.path)
        #expect(!names.contains { $0.hasPrefix("outbox_queue") })
    }
}
