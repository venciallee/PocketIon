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
        request: Int? = nil,
        status: CortexStepStatus = .unspecified
    ) -> LiveQueueItem {
        LiveQueueItem(
            cascadeId: id,
            title: "Task \(id)",
            group: group,
            status: status,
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

    private func summary(
        _ id: String,
        _ status: CortexStepStatus,
        at seconds: TimeInterval = -60,
        request: Int? = nil,
        isUnread: Bool = true,
        isCloud: Bool = false
    ) -> CascadeSummary {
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
            updatedAt: now.addingTimeInterval(seconds),
            isUnread: isUnread,
            isCloud: isCloud,
            originInstanceUuid: isCloud ? nil : "host-1",
            originHostName: isCloud ? nil : "studio-box",
            pendingWaitingSteps: request.map {
                [CascadeStep(cascadeId: id, stepIndex: $0, type: .runCommand, status: .waiting)]
            } ?? []
        )
    }

    /// The next state of the queue. Without `isOnline` the computer is away, and only the cloud is there.
    private func update(_ queue: LiveQueueState, _ summaries: [CascadeSummary], isOnline: Bool = true) -> LiveQueueState {
        LiveQueue.update(previous: queue, summaries: summaries, isHostOnline: { $0.isCloud || isOnline }, now: now)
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

    @Test("Your Deny and your Stop leave the conversation unread, but bring no reply. What comes after them does")
    func deniedIsNoNews() {
        let denied = item("a", .unread, at: -5, status: .cancelled)
        #expect(count(from: [item("a", .needsYou, request: 5)], to: [denied]) == 7)
        #expect(count(from: [item("a", .running)], to: [denied]) == 7)
        #expect(count(from: [denied], to: [item("a", .unread, at: -1, status: .done)]) == 8)
    }

    @MainActor
    @Test("Deny on the agent's own request and on one of its subagents counts nothing", arguments: [nil, "Reviewer"])
    func denyInTheStore(subagent: String?) throws {
        let id = "cas-rate-limiter"
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = id
        let index = try #require(store.summaries.firstIndex { $0.cascadeId == id })
        let request = CascadeStep(cascadeId: id, stepIndex: 5, type: .runCommand, status: .waiting, subagentRole: subagent)
        store.summaries[index].status = .waiting
        store.summaries[index].isUnread = true
        store.summaries[index].updatedAt = now
        store.summaries[index].pendingWaitingSteps = [request]
        func next(_ queue: LiveQueueState) -> LiveQueueState {
            LiveQueue.update(
                previous: queue, summaries: store.summaries.filter { $0.cascadeId == id }, isHostOnline: { _ in true }, now: Date()
            )
        }
        let asked = next(LiveQueueState())
        #expect(asked.front?.group == .needsYou && asked.noticeCount == 1)

        store.resolveWaitingStep(stepIndex: 5, decision: .reject, stepOverride: request)
        let denied = next(asked)
        #expect(denied.front?.group == .unread, "It stays unread, so only the status says that this is no reply")
        #expect(denied.noticeCount == 1)
    }

    @Test("A request whose number comes later, or is missing for a moment, is still the same one")
    func lateNumberOfARequest() {
        #expect(count(from: [item("a", .needsYou)], to: [item("a", .needsYou, request: 5)]) == 7)
        let missing = LiveQueue.updateFromItems(
            previous: state([item("a", .needsYou, request: 5)]), candidateItems: [item("a", .needsYou)], now: now
        )
        #expect(missing.noticeCount == 7)
        func next(request: Int) -> Int {
            LiveQueue.updateFromItems(previous: missing, candidateItems: [item("a", .needsYou, request: request)], now: now).noticeCount
        }
        #expect(next(request: 5) == 7)
        #expect(next(request: 9) == 8)
    }

    @Test("The computer goes offline and comes back: what waited before counts nothing, another request does")
    func offlineIsNoNews() {
        let summaries = [summary("ask", .waiting, request: 5), summary("run", .inProgress), summary("reply", .done)]
        let online = update(LiveQueueState(), summaries)
        #expect(online.items.map(\.cascadeId) == ["ask", "run", "reply"])
        #expect(online.noticeCount == 1)

        let offline = update(online, summaries, isOnline: false)
        #expect(offline.items.map(\.cascadeId) == ["reply"])
        #expect(offline.noticeCount == 1)

        // Marked as read in the island meanwhile.
        let read = LiveQueue.updateFromItems(previous: offline, candidateItems: [], now: now)
        let back = update(read, summaries.dropLast() + [summary("reply", .done, isUnread: false)])
        #expect(back.items.map(\.cascadeId) == ["ask", "run"])
        #expect(back.noticeCount == 1)
        #expect(update(read, [summary("ask", .waiting, request: 9)]).noticeCount == 2)
    }

    @Test("A request that was answered is forgotten: the next one counts, also with the same number")
    func answeredRequestsAreForgotten() {
        let asked = update(LiveQueueState(), [summary("a", .waiting, request: 5)])
        let running = update(asked, [summary("a", .inProgress)])
        #expect(asked.noticeCount == 1 && running.noticeCount == 1 && running.waits.isEmpty)
        #expect(update(running, [summary("a", .waiting, request: 5)]).noticeCount == 2)
    }

    @Test("The next card and an empty queue keep the number, also through the store on disk")
    func theNumberIsKept() throws {
        let queue = state([item("a", .unread, at: -5), item("b", .unread, at: -60)])
        #expect(LiveQueue.next(state: queue, now: now).noticeCount == 7)

        let empty = LiveQueue.updateFromItems(previous: queue, candidateItems: [], now: now)
        #expect(empty.isEmpty && empty.noticeCount == 7)
        #expect(LiveQueue.updateFromItems(previous: empty, candidateItems: [item("c", .unread)], now: now).noticeCount == 8)

        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        // One request has its number, the other one waits for it.
        let stored = state(queue.items + [item("d", .needsYou, request: 5), item("e", .needsYou)])
        #expect(LiveQueueSnapshotStore.save(stored, storageDirectory: directory))
        #expect(LiveQueueSnapshotStore.load(storageDirectory: directory)?.waits == stored.waits)
        #expect(LiveQueueSnapshotStore.load(storageDirectory: directory)?.noticeCount == 7)
        let next = LiveQueueSnapshotStore.advanceNext(now: now, storageDirectory: directory)
        #expect(next?.noticeCount == 7 && next?.waits == stored.waits)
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

    @Test("What had no place in a full queue is known when it comes up, whatever left. What comes late is new")
    func whatHadNoPlaceIsKnown() {
        let older = summary("older", .done, at: -3_600, isCloud: true)
        func runs(_ count: Int) -> [CascadeSummary] { (0..<count).map { summary("r\($0)", .inProgress) } }
        func failures(_ count: Int) -> [CascadeSummary] { (0..<count).map { summary("f\($0)", .error, at: -60 - Double($0)) } }

        // Another group: a failure is marked as read, and the reply comes up.
        let mixed = update(LiveQueueState(), runs(1) + failures(8) + [older])
        #expect(!mixed.items.contains { $0.cascadeId == "older" } && mixed.noticeCount == 1)
        let read = LiveQueue.updateFromItems(previous: mixed, candidateItems: Array(mixed.items.dropLast()), now: now)
        let filled = update(read, runs(1) + failures(7) + [older])
        #expect(filled.items.last?.cascadeId == "older" && filled.noticeCount == 1)

        // Nine runs leave at once with their computer.
        let busy = update(LiveQueueState(), runs(9) + [older])
        let away = update(busy, runs(9) + [older], isOnline: false)
        #expect(away.items.map(\.cascadeId) == ["older"] && away.noticeCount == busy.noticeCount)

        // One place is free, so nothing was left out: this one is only late.
        let eight = update(LiveQueueState(), failures(8))
        #expect(update(eight, failures(8) + [older]).noticeCount == 2)
    }

    @Test("A queue that an older version stored starts at 0")
    func oldStoredData() throws {
        let stored = try JSONEncoder().encode(state([item("a", .running), item("b", .unread)]))
        var object = try #require(try JSONSerialization.jsonObject(with: stored) as? [String: Any])
        #expect(object.removeValue(forKey: "noticeCount") as? Int == 7)
        #expect(object.removeValue(forKey: "waits") != nil)

        let old = try JSONDecoder().decode(LiveQueueState.self, from: JSONSerialization.data(withJSONObject: object))
        #expect(old.items.map(\.cascadeId) == ["a", "b"])
        #expect(old.noticeCount == 0)
        #expect(LiveQueue.updateFromItems(previous: old, candidateItems: old.items, now: now).noticeCount == 0)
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
