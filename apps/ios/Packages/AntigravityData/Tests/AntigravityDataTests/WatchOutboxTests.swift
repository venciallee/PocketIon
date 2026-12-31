import Foundation
import Testing
@testable import AntigravityData

@Suite("Messages that wait on the Watch")
struct WatchOutboxTests {
    private let now = Date(timeIntervalSince1970: 1_790_000_000)

    private func task(_ id: String = "a", text: String = "Health check", stage: WatchOutgoingStage = .queued, age: TimeInterval = 0)
        -> WatchLocalQueuedMessage {
        WatchLocalQueuedMessage(
            commandId: id, cascadeId: "cas-watch-\(id)", isNewTask: true, title: text, text: text,
            createdAt: now.addingTimeInterval(-age), stage: stage
        )
    }

    private func reply(_ id: String = "r", text: String = "Go on") -> WatchLocalQueuedMessage {
        WatchLocalQueuedMessage(
            commandId: id, cascadeId: "cas-1", isNewTask: false, title: "Dark mode", text: text, createdAt: now
        )
    }

    private func snapshot(
        _ statuses: [WatchQueuedMessageStatus] = [], sessions: [WatchSessionSnapshot] = [], phoneOnline: Bool = true
    ) -> WatchCompanionSnapshot {
        var snapshot = WatchCompanionSnapshot.emptyAwaitingSync
        snapshot.activeDeviceName = "MacBook Pro"
        snapshot.phoneOnline = phoneOnline
        snapshot.sessions = sessions
        snapshot.queuedMessageStatuses = statuses
        return snapshot
    }

    private func session(_ id: String = "cas-1", title: String = "Dark mode", messages: [WatchChatBubbleItem] = []) -> WatchSessionSnapshot {
        WatchSessionSnapshot(
            cascadeId: id, title: title, status: .running, isCloud: false, currentStepIndex: 1, totalSteps: 1,
            statusSubtitle: "", hostId: "macbook", hostName: "MacBook Pro", hostOnline: true, recentMessages: messages
        )
    }

    @Test("After 15 minutes it turns into Not sent and has to be called back")
    func expires() {
        let result = [task("old", age: 900), task("young", age: 899)].expiring(at: now)
        #expect(result.messages.map(\.stage) == [.notSent, .queued])
        #expect(result.expired == ["old"])
    }

    @Test("Sound without an answer is lost after two minutes, a task that was taken leaves quietly")
    func shortStages() {
        let result = [task("sound", stage: .transcribing, age: 121), task("taken", stage: .starting, age: 61)].expiring(at: now)
        #expect(result.messages.map(\.id) == ["sound"] && result.messages[0].stage == .notSent)
        #expect(result.expired == ["sound"])
        #expect([task("n", stage: .notSent, age: 9_000)].expiring(at: now).messages.count == 1)
    }

    @Test("The next one to run out")
    func nextEnd() {
        #expect([task(stage: .transcribing), task("q")].nextEnd == now.addingTimeInterval(120))
        #expect([task(stage: .notSent)].nextEnd == nil)
    }

    @Test("What the iPhone says about it counts")
    func reports() {
        let messages = [task("a"), task("b", text: "Two"), task("c", text: "Three"), task("d", text: "Four")]
        let settled = messages.settled(with: snapshot([
            WatchQueuedMessageStatus(commandId: "a", state: .delivered),
            WatchQueuedMessageStatus(commandId: "b", state: .failed),
            WatchQueuedMessageStatus(commandId: "c", state: .queued),
        ], phoneOnline: false), .english)
        #expect(settled.map(\.id) == ["a", "b", "c", "d"])
        #expect(settled.map(\.stage) == [.starting, .notSent, .queued, .queued])
        #expect(settled[2].rowReason == "No Network")
        let delivered = [WatchQueuedMessageStatus(commandId: "r", state: .delivered)]
        #expect([reply()].settled(with: snapshot(delivered), .english).isEmpty)
    }

    @Test("Waiting on the iPhone for a computer names it")
    func waitsForComputer() {
        let status = [WatchQueuedMessageStatus(commandId: "a", state: .queued)]
        #expect([task()].settled(with: snapshot(status), .english)[0].rowReason == "MacBook Pro offline")
        #expect([task()].settled(with: snapshot(status), .zhHans)[0].rowReason == "MacBook Pro 离线")
    }

    @Test("A new task leaves when its conversation is here, a reply when it is in it")
    func arrives() {
        #expect([task()].settled(with: snapshot(sessions: [session("x", title: "health check")]), .english).isEmpty)
        let said = WatchChatBubbleItem(id: "m", isUser: true, text: " Go on ")
        #expect([reply()].settled(with: snapshot(sessions: [session(messages: [said])]), .english).isEmpty)
        let failed = WatchChatBubbleItem(id: "m", isUser: true, text: "Go on", deliveryState: .failed)
        #expect([reply()].settled(with: snapshot(sessions: [session(messages: [failed])]), .english)[0].stage == .notSent)
        #expect([reply()].settled(with: snapshot(sessions: [session()]), .english).count == 1)
    }

    @Test("The same words from before are another message, and another conversation with the title is not the new task")
    func olderOnesDontCount() {
        var again = reply(text: "Continue")
        again.lastStepIndex = 7
        func said(_ index: Int?) -> WatchChatBubbleItem {
            WatchChatBubbleItem(id: "m", isUser: true, text: "Continue", stepIndex: index)
        }
        #expect([again].settled(with: snapshot(sessions: [session(messages: [said(3)])]), .english) == [again])
        #expect([again].settled(with: snapshot(sessions: [session(messages: [said(8)])]), .english).isEmpty)
        #expect([again].settled(with: snapshot(sessions: [session(messages: [said(nil)])]), .english).isEmpty)

        var old = session("x", title: "Health check")
        old.updatedAt = now.addingTimeInterval(-3_600)
        #expect([task()].settled(with: snapshot(sessions: [old]), .english).count == 1)
        old.updatedAt = now.addingTimeInterval(2)
        #expect([task()].settled(with: snapshot(sessions: [old]), .english).isEmpty)
    }

    @Test("Didn't catch that is not kept when the app ends")
    func notUnderstoodIsNotKept() {
        let messages = [task("a", stage: .notUnderstood), task("b"), task("c", stage: .notSent)]
        #expect(messages.worthKeeping.map(\.id) == ["b", "c"])
    }

    @Test("Sound without words never matches a conversation")
    func soundStays() {
        let sound = task(text: "", stage: .transcribing)
        #expect([sound].settled(with: snapshot(sessions: [session("x", title: "")]), .english) == [sound])
    }

    @Test("A transcribing reply is not dropped by a racing delivered snapshot before its words arrive")
    func transcribingReplySurvivesRacingSnapshot() {
        var transcribing = WatchLocalQueuedMessage(
            commandId: "v1", cascadeId: "cas-1", isNewTask: false, title: "Diagnose input",
            text: "", createdAt: now, stage: .transcribing, lastStepIndex: 4
        )
        let delivered = [WatchQueuedMessageStatus(commandId: "v1", cascadeId: "cas-1", state: .delivered)]
        // Wire-compacted snapshot without the new message yet must keep the transcribing entry
        // so WatchAppStore.receive(_:) can still echo the transcribed words when replyHandler lands.
        let olderMsg = WatchChatBubbleItem(id: "u-4", isUser: true, text: "Old message", stepIndex: 4)
        #expect([transcribing].settled(with: snapshot(delivered, sessions: [session(messages: [olderMsg])]), .english) == [transcribing])
        #expect([transcribing].settled(with: snapshot(delivered, sessions: [session(messages: [])]), .english) == [transcribing])
        // Once the snapshot actually carries a newer confirmed user message, it settles cleanly.
        let newerMsg = WatchChatBubbleItem(id: "u-5", isUser: true, text: "New voice reply", stepIndex: 5)
        #expect([transcribing].settled(with: snapshot(delivered, sessions: [session(messages: [olderMsg, newerMsg])]), .english).isEmpty)
        // A transcribing reply whose words are already known settles immediately on delivered.
        transcribing = transcribing.saying("New voice reply", stage: .starting)
        #expect([transcribing].settled(with: snapshot(delivered), .english).isEmpty)
    }

    @Test("The words give a new task its title, and a second try gets a new id")
    func wordsAndAgain() {
        var sound = task(text: "", stage: .transcribing)
        sound.soundName = "a.m4a"
        let known = sound.saying("Check the health of staging now", stage: .starting)
        #expect(known.title == "Check the health of" && known.stage == .starting)
        let again = sound.moved(to: .notSent).again(at: now, commandId: "b")
        #expect(again.commandId == "b" && again.stage == .transcribing && again.soundName == "a.m4a")
        #expect(task().moved(to: .notSent).again(at: now, commandId: "b").stage == .queued)
    }

    @Test("An answer that is sent again still goes to its question")
    func answerKeepsItsQuestion() throws {
        var answer = reply()
        answer.questionId = "req-1"
        #expect(answer.again().target == .answer(cascadeId: "cas-1", requestId: "req-1"))
        let kept = try JSONDecoder().decode(WatchLocalQueuedMessage.self, from: JSONEncoder().encode(answer))
        #expect(kept.target == answer.target)
        answer.lastStepIndex = 4
        #expect(try JSONDecoder().decode(WatchLocalQueuedMessage.self, from: JSONEncoder().encode(answer)).lastStepIndex == 4)
        #expect(reply().target == .reply(cascadeId: "cas-1") && task().target == .newTask(deviceId: nil))
    }

    @Test("Messages an older app kept still read")
    func olderSave() throws {
        let json = """
        [{"commandId":"a","cascadeId":"c","isNewTask":true,"title":"T","text":"T","createdAt":"2026-12-27T10:00:00Z",
          "state":"failed","rowReason":"for iPhone","bubbleReason":"Waiting for iPhone"}]
        """
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let messages = try decoder.decode([WatchLocalQueuedMessage].self, from: Data(json.utf8))
        #expect(messages[0].stage == .notSent && messages[0].soundName == nil)
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        #expect(try decoder.decode([WatchLocalQueuedMessage].self, from: encoder.encode(messages)) == messages)
    }
}

@Suite("What the Watch says about the way to the agent")
struct WatchLinkWordsTests {
    @Test("One word for each broken link, in both languages")
    func words() {
        #expect(WatchLinkState.phoneUnreachable.shortWords(.english) == "No iPhone")
        #expect(WatchLinkState.phoneNoNetwork.shortWords(.english) == "No Network")
        #expect(WatchLinkState.phoneNoNetwork.shortWords(.zhHans) == "无网络")
        #expect(WatchLinkState.hostOffline(hostName: "MacBook Pro").shortWords(.english) == nil)
        #expect(WatchLinkState.phoneUnreachable.blockedWords(.english) == "Needs iPhone to approve")
        #expect(WatchLinkState.phoneUnreachable.blockedAnswerWords(.english) == "Needs iPhone to answer")
        #expect(WatchLinkState.hostOffline(hostName: "MacBook").blockedWords(.english) == "MacBook is offline")
        #expect(WatchLinkState.ok.blockedWords(.english) == nil)
        #expect(WatchLinkState.phoneUnreachable.queuedReason(.english) == "for iPhone")
        #expect(WatchLinkState.hostOffline(hostName: "MacBook").queuedReason(.zhHans) == "MacBook 离线")
    }

    @Test("Every broken link that locks an approval says why")
    func everyLockHasAReason() {
        for link in [WatchLinkState.phoneUnreachable, .phoneNoNetwork, .hostOffline(hostName: "Mac mini"), .signInNeeded] {
            #expect(link.isBlockedForApproval)
            #expect(link.blockedWords(.english)?.isEmpty == false && link.blockedWords(.zhHans)?.isEmpty == false)
        }
    }
}
