import Foundation
import Testing
@testable import AntigravityData

/// The same conversation has the same dot on the Watch as in the lists on iPhone, and opening it puts it out on both.
@MainActor
@Suite("Read and unread on the Watch")
struct WatchReadStateTests {
    private func fixture(
        _ status: CortexStepStatus,
        isUnread: Bool = true,
        change: (inout CascadeSummary) -> Void = { _ in }
    ) async -> WatchSyncFixture {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), status: status)
        // Nothing may go out to a computer.
        fixture.store.isLiveBackendConnected = false
        fixture.store.summaries[0].isUnread = isUnread
        change(&fixture.store.summaries[0])
        return fixture
    }

    private func projected(_ fixture: WatchSyncFixture) throws -> WatchSessionSnapshot {
        let snapshot = WatchCompanionProjector.project(from: fixture.store)
        return try #require(snapshot.sessions.first { $0.cascadeId == fixture.cascadeId })
    }

    @Test("How a conversation ended, and whether somebody opened it since", arguments: [
        (.done, true, .done, true),
        (.done, false, .done, false),
        (.error, true, .error, true),
        (.error, false, .error, false),
        (.cancelled, true, .done, true),
        (.cancelled, false, .idle, false),
        // It works or asks again, so there is nothing to read yet.
        (.inProgress, true, .running, false),
        (.waiting, true, .waitingApproval, false)
    ] as [(CortexStepStatus, Bool, WatchSessionStatus, Bool)])
    func endedConversations(status: CortexStepStatus, isUnread: Bool, shown: WatchSessionStatus, dot: Bool) async throws {
        let session = try projected(await fixture(status, isUnread: isUnread))
        #expect(session.status == shown)
        #expect(session.hasUnread == dot)
    }

    @Test("Background tasks and helpers go on after the agent has ended")
    func helpersCount() async throws {
        let background = try projected(await fixture(.done) { $0.backgroundTaskCount = 1 })
        #expect(background.status == .running)
        #expect(!background.hasUnread)

        let helper = try projected(await fixture(.error) { $0.hasRunningSubagents = true })
        #expect(helper.status == .running)

        let asking = await fixture(.error) { $0.pendingInteractionTitle = "Run the tests" }
        #expect(try projected(asking).status == .waitingApproval)
        #expect(WatchCompanionProjector.project(from: asking.store).activeApproval?.cascadeId == asking.cascadeId)
    }

    @Test("The mark is grey without a connection, unless a dot says something that stays true", arguments: [
        (.done, false, true), (.error, false, true), (.idle, false, true), (.running, false, true),
        (.waitingApproval, false, true), (.done, true, false), (.error, true, false)
    ] as [(WatchSessionStatus, Bool, Bool)])
    func greyMark(status: WatchSessionStatus, hasUnread: Bool, isGrey: Bool) {
        let session = WatchSessionSnapshot(cascadeId: "cas-1", title: "Fix flaky test", status: status, hasUnread: hasUnread)
        #expect(session.conversationState(isConnected: false).hasGreyMark(isConnected: false) == isGrey)
        #expect(!session.conversationState(isConnected: true).hasGreyMark(isConnected: true))
    }

    // MARK: - iPhone hears that it was opened on the Watch

    @Test("Opening it on the Watch puts the dot out on iPhone", arguments: [CortexStepStatus.done, .error])
    func readOnTheWatch(status: CortexStepStatus) async throws {
        let fixture = await fixture(status)
        let step = try projected(fixture).lastStepIndex

        #expect(await fixture.store.markReadFromWatch(fixture.cascadeId, upToStep: step))

        #expect(fixture.store.summaries[0].isUnread == false)
        #expect(try projected(fixture).hasUnread == false)
        #expect(fixture.store.pendingMarkReadSnapshot().map(\.cascadeId) == [fixture.cascadeId])
    }

    @Test("A newer reply than the Watch showed stays unread, also when the command arrives late")
    func newerReplyStaysUnread() async throws {
        let fixture = await fixture(.done)
        let step = try projected(fixture).lastStepIndex
        fixture.store.summaries[0].currentStepIndex = step + 2
        fixture.store.summaries[0].totalSteps = step + 2

        #expect(await fixture.store.markReadFromWatch(fixture.cascadeId, upToStep: step) == false)
        #expect(fixture.store.summaries[0].isUnread)
    }

    @Test("Only an ended conversation can be read")
    func runningIsLeftAlone() async {
        let fixture = await fixture(.inProgress)
        #expect(await fixture.store.markReadFromWatch(fixture.cascadeId, upToStep: nil) == false)
        #expect(fixture.store.summaries[0].isUnread)
    }

    @Test("The command waits for the iPhone and needs no unlocked Watch")
    func commandCanWait() throws {
        let command = WatchRemoteCommand(kind: .markRead, cascadeId: "cas-1", stepIndex: 4)
        let data = try #require(WatchConnectivityCodec.encodeCommand(command))
        let received = try #require(WatchConnectivityCodec.decodeCommandPayload([WatchConnectivityCodec.commandKey: data]))
        #expect(received.kind == .markRead)
        #expect(received.cascadeId == "cas-1")
        #expect(received.stepIndex == 4)
        #expect(received.kind.allowsOfflineQueueing)
        #expect(!received.kind.requiresLivePathOnly)
        #expect(!received.kind.requiresWristUnlockApproval)
    }

    // MARK: - The Watch keeps the dot out

    private func session(step: Int = 4, status: WatchSessionStatus = .done, hasUnread: Bool = true) -> WatchSessionSnapshot {
        WatchSessionSnapshot(
            cascadeId: "cas-1", title: "Fix flaky test", status: status,
            currentStepIndex: step, totalSteps: step, hasUnread: hasUnread
        )
    }

    private let now = Date(timeIntervalSince1970: 1_770_000_000)

    @Test("The dot stays out while iPhone has not heard of it yet")
    func dotStaysOut() {
        let marks = WatchReadMarks().reading(session())
        #expect(marks.waiting == ["cas-1": 4])
        #expect(!marks.received(session(), from: now.addingTimeInterval(3600)).session.hasUnread)

        let sent = marks.sent("cas-1", at: now)
        #expect(sent.waiting.isEmpty)
        #expect(!sent.received(session(), from: now.addingTimeInterval(59)).session.hasUnread)
        #expect(!sent.isNews(session()))
    }

    @Test("The dot comes back when the computer refused, and the open chat doesn't ask again")
    func refused() {
        let sent = WatchReadMarks().reading(session()).sent("cas-1", at: now)
        let (marks, shown) = sent.received(session(), from: now.addingTimeInterval(60))
        #expect(shown.hasUnread)
        #expect(!marks.isNews(session()))
    }

    @Test("A newer reply brings the dot back", arguments: [(6, WatchSessionStatus.done), (4, .error)])
    func newerReply(step: Int, status: WatchSessionStatus) {
        let marks = WatchReadMarks().reading(session()).sent("cas-1", at: now)
        let next = session(step: step, status: status)
        #expect(marks.received(next, from: now).session.hasUnread)
        #expect(marks.isNews(next))
    }

    @Test("Marked as unread on iPhone afterwards, it is unread, and the open chat doesn't undo that")
    func markedAsUnreadAgain() {
        let confirmed = WatchReadMarks().reading(session()).sent("cas-1", at: now)
            .received(session(hasUnread: false), from: now).marks
        #expect(confirmed.received(session(), from: now).session.hasUnread)
        #expect(!confirmed.isNews(session()))
        #expect(confirmed.reading(session()).waiting == ["cas-1": 4], "Opened again, it is read again")
    }
}

@Suite("What the watch face says")
struct WatchComplicationFocusTests {
    private let now = Date(timeIntervalSince1970: 1_770_000_000)

    private func session(_ id: String, _ status: WatchSessionStatus, hasUnread: Bool = false) -> WatchSessionSnapshot {
        WatchSessionSnapshot(cascadeId: id, title: id, status: status, hasUnread: hasUnread)
    }

    private func snapshot(
        _ sessions: WatchSessionSnapshot...,
        approval: WatchPendingApproval? = nil,
        isOnline: Bool = true,
        age: TimeInterval = 0
    ) -> WatchCompanionSnapshot {
        var snapshot = WatchVerificationFixtures.makeSnapshot(for: .sessions)
        snapshot.sessions = sessions
        snapshot.activeApproval = approval
        snapshot.activeDeviceOnline = isOnline
        snapshot.generatedAt = now.addingTimeInterval(-age)
        return snapshot
    }

    @Test("The first that is true: needs you, running, failed, new reply, done")
    func order() {
        let approval = WatchVerificationFixtures.makePendingApproval()
        let running = session("running", .running)
        let failed = session("failed", .error, hasUnread: true)
        let unread = session("unread", .done, hasUnread: true)
        let read = session("read", .done)
        let openedFailure = session("opened", .error)

        #expect(snapshot(read, unread, failed, running, approval: approval).complicationFocus(at: now) == .needsApproval(approval))
        #expect(snapshot(read, unread, failed, running).complicationFocus(at: now) == .running(running))
        #expect(snapshot(read, unread, failed).complicationFocus(at: now) == .failed(failed))
        #expect(snapshot(read, unread, openedFailure).complicationFocus(at: now) == .unread(unread))
        #expect(snapshot(openedFailure, read).complicationFocus(at: now) == .done(read))
        #expect(snapshot(openedFailure).complicationFocus(at: now) == .ready)
    }

    @Test("Offline and out of date hide what runs or waits, but not a failure or a new reply")
    func withoutAConnection() {
        let approval = WatchVerificationFixtures.makePendingApproval()
        let running = session("running", .running)
        let failed = session("failed", .error, hasUnread: true)
        let unread = session("unread", .done, hasUnread: true)
        let read = session("read", .done)

        #expect(snapshot(running, read, approval: approval, isOnline: false).complicationFocus(at: now) == .offline)
        #expect(snapshot(read, isOnline: false).complicationFocus(at: now) == .offline)
        #expect(snapshot(running, unread, failed, isOnline: false).complicationFocus(at: now) == .failed(failed))
        #expect(snapshot(running, unread, isOnline: false).complicationFocus(at: now) == .unread(unread))

        let old = WatchComplicationReloadPlan.staleAfter
        #expect(snapshot(running, read, age: old).complicationFocus(at: now) == .stale)
        #expect(snapshot(running, unread, age: old).complicationFocus(at: now) == .unread(unread))
        #expect(snapshot(running, read, age: old - 1).complicationFocus(at: now) == .running(running))
        #expect(snapshot(read, age: old).complicationFocus(at: now) == .done(read), "What has ended can't get old")
    }

    @Test("A failure shows on the watch face at once, and goes out once it is opened")
    func redrawsForAFailure() {
        let soon = now.addingTimeInterval(3)
        let read = session("read", .done)
        let failed = snapshot(read, session("failed", .error, hasUnread: true))
        let opened = snapshot(read, session("failed", .error))
        #expect(WatchComplicationReloadPlan().showing(snapshot(read), at: now).step(for: failed, now: soon) == .now)
        #expect(WatchComplicationReloadPlan().showing(failed, at: now).step(for: opened, now: soon) == .now)
    }
}
