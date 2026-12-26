import Foundation
import Testing
@testable import AntigravityData

/// What makes the mark in the Dynamic Island go round once: `LiveQueueState.noticeCount`.
@Suite("Live Queue: something new waits")
struct LiveQueueNoticeTests {
    private let now = Date(timeIntervalSince1970: 1_750_000_000)

    private func item(
        _ id: String,
        _ group: LiveQueueGroup,
        at seconds: TimeInterval = -600,
        step: Int = 4,
        request: Int? = nil
    ) -> LiveQueueItem {
        LiveQueueItem(
            cascadeId: id,
            title: "Task \(id)",
            group: group,
            updatedAt: now.addingTimeInterval(seconds),
            currentStepIndex: step,
            totalSteps: 12,
            pendingApprovalStepIndex: request
        )
    }

    private func state(_ items: [LiveQueueItem], noticeCount: Int = 7) -> LiveQueueState {
        LiveQueueState(items: items, focusCascadeId: items.first?.cascadeId, shownAt: now, updatedAt: now, noticeCount: noticeCount)
    }

    private func count(from items: [LiveQueueItem], to next: [LiveQueueItem]) -> Int {
        LiveQueue.updateFromItems(previous: state(items), candidateItems: next, now: now).noticeCount
    }

    @Test("A request, a reply and a failure count one, from a run and out of nothing", arguments: [
        LiveQueueGroup.needsYou, .unread, .failed,
    ])
    func newsCountsOne(group: LiveQueueGroup) {
        #expect(count(from: [item("a", .running)], to: [item("a", group, request: 5)]) == 8)
        #expect(count(from: [item("a", .running)], to: [item("a", .running), item("b", group, request: 5)]) == 8)
        #expect(count(from: [], to: [item("a", group, request: 5)]) == 8)
    }

    @Test("A second reply, a second failure and another request in the same conversation count again")
    func secondNewsInTheSameConversation() {
        #expect(count(from: [item("a", .unread, at: -60)], to: [item("a", .unread, at: -5)]) == 8)
        #expect(count(from: [item("a", .failed, at: -60)], to: [item("a", .failed, at: -5)]) == 8)
        #expect(count(from: [item("a", .needsYou, request: 5)], to: [item("a", .needsYou, request: 9)]) == 8)
        #expect(count(from: [item("a", .unread)], to: [item("a", .needsYou, request: 5)]) == 8)
    }

    @Test("Several things in one update count one")
    func severalAtOnce() {
        let before = [item("a", .running), item("b", .running), item("c", .running)]
        let after = [item("a", .needsYou, request: 5), item("b", .unread, at: -5), item("c", .failed, at: -5), item("d", .unread, at: -5)]
        #expect(count(from: before, to: after) == 8)
    }

    @Test("Ten steps of a running conversation count nothing")
    func stepsAreNoNews() {
        var queue = state([item("a", .running, step: 1), item("b", .unread, at: -60)])
        for step in 2...11 {
            queue = LiveQueue.updateFromItems(
                previous: queue,
                candidateItems: [item("a", .running, at: Double(step), step: step), item("b", .unread, at: -60)],
                now: now.addingTimeInterval(Double(step))
            )
        }
        #expect(queue.items.first?.currentStepIndex == 11)
        #expect(queue.noticeCount == 7)
    }

    @Test("A run that starts, a request that was answered, what was read and what leaves count nothing")
    func whatYouDidIsNoNews() {
        #expect(count(from: [item("a", .unread)], to: [item("a", .unread), item("b", .running)]) == 7)
        #expect(count(from: [item("a", .unread)], to: [item("a", .running)]) == 7)
        #expect(count(from: [item("a", .needsYou, request: 5)], to: [item("a", .running)]) == 7)
        #expect(count(from: [item("a", .unread), item("b", .failed)], to: [item("b", .failed)]) == 7)
        #expect(count(from: [item("a", .needsYou, request: 5), item("a2", .unread)], to: [item("a2", .unread)]) == 7)
    }

    @Test("A request whose number comes later, or is missing for a moment, is still the same one")
    func lateNumberOfARequest() {
        #expect(count(from: [item("a", .needsYou)], to: [item("a", .needsYou, request: 5)]) == 7)
        #expect(count(from: [item("a", .needsYou, request: 5)], to: [item("a", .needsYou)]) == 7)
    }

    @Test("The computer goes offline: runs and requests leave, nothing counts")
    func offlineIsNoNews() {
        func summary(_ id: String, _ status: CortexStepStatus, isUnread: Bool = false) -> CascadeSummary {
            CascadeSummary(
                cascadeId: id,
                title: "Task \(id)",
                projectSlug: "sample-repo",
                workspaceUri: "file:///workspace/sample-repo",
                branchName: "main",
                status: status,
                stepCount: 5,
                currentStepIndex: 4,
                totalSteps: 5,
                updatedAt: now.addingTimeInterval(-60),
                isUnread: isUnread,
                originInstanceUuid: "host-1",
                originHostName: "studio-box"
            )
        }
        let summaries = [summary("ask", .waiting), summary("run", .inProgress), summary("reply", .done, isUnread: true)]
        let online = LiveQueue.update(previous: LiveQueueState(), summaries: summaries, isHostOnline: { _ in true }, now: now)
        #expect(online.items.map(\.cascadeId) == ["ask", "run", "reply"])
        #expect(online.noticeCount == 1)

        let offline = LiveQueue.update(previous: online, summaries: summaries, isHostOnline: { _ in false }, now: now)
        #expect(offline.items.map(\.cascadeId) == ["reply"])
        #expect(offline.noticeCount == 1)
    }

    @Test("The next card and an empty queue keep the number, also through the store on disk")
    func theNumberIsKept() throws {
        let queue = state([item("a", .unread, at: -5), item("b", .unread, at: -60)])
        #expect(LiveQueue.next(state: queue, now: now).noticeCount == 7)

        let empty = LiveQueue.updateFromItems(previous: queue, candidateItems: [], now: now)
        #expect(empty.isEmpty && empty.noticeCount == 7)
        #expect(LiveQueue.updateFromItems(previous: empty, candidateItems: [item("a", .unread)], now: now).noticeCount == 8)

        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        #expect(LiveQueueSnapshotStore.save(queue, storageDirectory: directory))
        #expect(LiveQueueSnapshotStore.load(storageDirectory: directory)?.noticeCount == 7)
        #expect(LiveQueueSnapshotStore.advanceNext(now: now, storageDirectory: directory)?.noticeCount == 7)
    }

    @Test("Marking as read in a full queue lets an older conversation up, which is no news. A new one is")
    func olderConversationsThatComeUp() {
        let shown = (0..<LiveQueue.maxItems).map { item("c\($0)", .unread, at: -60 - Double($0)) }
        let older = item("older", .unread, at: -3_600)
        let full = LiveQueue.updateFromItems(previous: state([]), candidateItems: shown + [older], now: now)
        #expect(full.count == LiveQueue.maxItems && full.noticeCount == 8)

        // Read on another device: one goes and the older one comes up in the same update.
        let refilled = LiveQueue.updateFromItems(previous: full, candidateItems: Array(shown.dropFirst()) + [older], now: now)
        #expect(refilled.items.last?.cascadeId == "older" && refilled.noticeCount == 8)

        // Read in the island: it goes first, the older one comes up with the next refresh.
        let read = LiveQueue.updateFromItems(previous: full, candidateItems: Array(shown.dropFirst()), now: now)
        let later = LiveQueue.updateFromItems(previous: read, candidateItems: Array(shown.dropFirst()) + [older], now: now)
        #expect(read.noticeCount == 8)
        #expect(later.items.last?.cascadeId == "older" && later.noticeCount == 8)

        let reply = item("new", .unread, at: -1)
        #expect(LiveQueue.updateFromItems(previous: full, candidateItems: shown + [reply], now: now).noticeCount == 9)
    }

    @Test("A queue that an older version stored starts at 0")
    func oldStoredData() throws {
        let stored = try JSONEncoder().encode(state([item("a", .running)]))
        var object = try #require(try JSONSerialization.jsonObject(with: stored) as? [String: Any])
        #expect(object.removeValue(forKey: "noticeCount") as? Int == 7)

        let old = try JSONDecoder().decode(LiveQueueState.self, from: JSONSerialization.data(withJSONObject: object))
        #expect(old.items.map(\.cascadeId) == ["a"])
        #expect(old.noticeCount == 0)
    }

    @Test("The ring is closed before the dot has settled, and everything ends in time")
    func timesFitTogether() {
        typealias Island = PocketIonSpec.Motion.Island
        let lastPiece = Island.leave + Double(Island.pieces - 1) * Island.step + Island.piece
        #expect(lastPiece <= Island.whole + Island.wholeIn, "The whole ring comes over pieces that are there")
        #expect(Island.whole + Island.wholeIn <= Island.all)
        #expect(Island.dot + Island.rightIn <= Island.all)
        #expect(Island.dot + PocketIonSpec.Motion.Spring.dotResponse <= Island.all)
        #expect(Island.all <= 2, "The system stops an animation in a Live Activity after two seconds")
    }
}
