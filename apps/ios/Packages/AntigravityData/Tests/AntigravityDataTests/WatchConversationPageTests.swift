import Foundation
import Testing
@testable import AntigravityData

@Suite("Watch conversation page")
struct WatchConversationPageTests {
    private let own = WatchChatBubbleItem(id: "u", isUser: true, text: "Run it", stepIndex: 1)
    private let reply = WatchChatBubbleItem(
        id: "a", isUser: false, text: "Done.", stepIndex: 5, work: WatchWorkLine(seconds: 39)
    )
    private let waiting = WatchChatBubbleItem(
        id: "queued-1", isUser: true, text: "And then?", deliveryState: .queued, commandId: "1"
    )

    private func session(_ status: WatchSessionStatus) -> WatchSessionSnapshot {
        WatchSessionSnapshot(cascadeId: "c", title: "Add rate limiter", status: status)
    }

    private func question(options: Int = 3, several: Bool = false) -> WatchQuestion {
        WatchQuestion(
            requestId: "r1", stepIndex: 8, text: "Which limit?",
            options: (0..<options).map { WatchQuestionOption(answer: "\($0)", title: "\($0)") },
            isMultiSelect: several
        )
    }

    private func asking(_ need: WatchNeedKind) -> WatchSessionSnapshot {
        var waiting = session(.waitingApproval)
        waiting.need = WatchNeed(kind: need)
        return waiting
    }

    @Test("A page opens on the latest turn, its work first")
    func opensOnLatestTurn() {
        let page = WatchConversationPage(session: session(.done), messages: [own, reply], link: .ok)
        #expect(page.openingId == "a")
        #expect(page.items.map(\.id) == ["u", "a"])
        #expect(page.items.last?.content == .reply(reply, head: .work(WatchWorkLine(seconds: 39))))
        #expect(page.live == nil)
    }

    @Test("After your own message it opens at the end")
    func opensAtEnd() {
        let page = WatchConversationPage(session: session(.running), messages: [reply, own], link: .ok)
        #expect(page.openingId == nil)
        #expect(page.live == .working)
    }

    @Test("What it waits for takes the place of the work", arguments: [WatchNeedKind.approval, .plan, .subagents])
    func needOverReply(kind: WatchNeedKind) {
        let page = WatchConversationPage(session: asking(kind), messages: [own, reply], link: .ok)
        #expect(page.items.last?.content == .reply(reply, head: .need(WatchNeed(kind: kind))))
        #expect(page.live == nil)
    }

    @Test("A request right after your own message has its own line")
    func needWithoutReply() {
        var asks = asking(.approval)
        asks.pendingApproval = WatchVerificationFixtures.makePendingApproval()
        let page = WatchConversationPage(session: asks, messages: [reply, own, waiting], link: .ok)
        #expect(page.items.map(\.id) == ["a", "u", "status", "queued-1"])
        #expect(page.openingId == "status")
        #expect(page.control == .review(WatchVerificationFixtures.makePendingApproval()))
    }

    @Test("Without a connection the page says so and nothing seems to run")
    func cut() {
        let page = WatchConversationPage(session: session(.running), messages: [own, reply, waiting], link: .phoneUnreachable)
        #expect(page.items[1].content == .reply(reply, head: .cut(.phoneUnreachable)))
        #expect(page.live == nil)
        #expect(page.control == .reply)
        #expect(page.openingId == nil)
    }

    @Test("One question with few answers is answered here, the rest on the iPhone")
    func questionControl() {
        var asks = asking(.question)
        asks.question = question()
        #expect(WatchConversationPage(session: asks, messages: [own], link: .ok).control == .answer(requestId: "r1"))
        #expect(WatchConversationPage(session: asks, messages: [own], link: .phoneUnreachable).control == .cut)
        asks.question = question(options: 0)
        #expect(WatchConversationPage(session: asks, messages: [own], link: .ok).control == .answer(requestId: "r1"))
        asks.question = question(options: 5)
        #expect(WatchConversationPage(session: asks, messages: [own], link: .ok).control == .onIPhone)
        asks.question = question(several: true)
        #expect(WatchConversationPage(session: asks, messages: [own], link: .ok).control == .onIPhone)
    }

    @Test("Answered is shown only once the iPhone said so, until the agent goes on")
    func answered() {
        var asks = asking(.question)
        asks.question = question()
        var answer = WatchQuestionAnswer(question: question(), option: question().options[1])
        var page = WatchConversationPage(session: asks, messages: [own], link: .ok, answer: answer)
        #expect(page.items.last?.content == .question(question(), sending: answer.option))
        #expect(page.live == nil)

        answer.isAnswered = true
        page = WatchConversationPage(session: asks, messages: [own], link: .ok, answer: answer)
        #expect(page.items.last?.content == .answered(answer))
        #expect(page.live == .working)
        #expect(page.control == .reply)

        let next = WatchChatBubbleItem(id: "b", isUser: false, text: "One thousand it is.", stepIndex: 12)
        page = WatchConversationPage(session: session(.running), messages: [own, next], link: .ok, answer: answer)
        #expect(page.items.map(\.id) == ["u", "b"])
    }

    @Test("The question stays until its answer is confirmed, also when the iPhone's lists are faster")
    func unconfirmed() {
        let answer = WatchQuestionAnswer(question: question(), option: question().options[1])
        let page = WatchConversationPage(session: session(.running), messages: [own], link: .ok, answer: answer)
        #expect(page.items.last?.content == .question(question(), sending: answer.option))
        #expect(page.control == .answer(requestId: "r1"))
        #expect(page.live == nil)

        var asks = asking(.approval)
        asks.pendingApproval = WatchVerificationFixtures.makePendingApproval()
        let next = WatchConversationPage(session: asks, messages: [own], link: .ok, answer: answer)
        #expect(next.control == .review(WatchVerificationFixtures.makePendingApproval()))
    }

    @Test("Until the iPhone knows what waits, the page says only that something does")
    func unnamed() {
        let page = WatchConversationPage(session: asking(.unnamed), messages: [own, reply], link: .ok)
        #expect(page.items.last?.content == .reply(reply, head: .need(WatchNeed(kind: .unnamed))))
        #expect(WatchNeed(kind: .unnamed).words(.english) == "Needs you")
    }

    @Test("An answer to one question never shows on another")
    func answerOfAnotherQuestion() {
        var asks = asking(.question)
        asks.question = question()
        var other = question()
        other.requestId = "r0"
        let answer = WatchQuestionAnswer(question: other, option: other.options[0])
        let page = WatchConversationPage(session: asks, messages: [own], link: .ok, answer: answer)
        #expect(page.items.last?.content == .question(question(), sending: nil))
    }

    @Test("Files are under the latest reply, once the work is done")
    func files() {
        var done = session(.done)
        done.files = WatchFileList(cards: [WatchFileCard(path: "/w/a.md", name: "a.md", kind: .markdown)])
        #expect(WatchConversationPage(session: done, messages: [own, reply], link: .ok).files == done.files)
        #expect(WatchConversationPage(session: done, messages: [reply, own], link: .ok).files == nil)
        done.status = .running
        #expect(WatchConversationPage(session: done, messages: [own, reply], link: .ok).files == nil)
        done.status = .done
        done.files = WatchFileList(cards: [], failure: .signInRequired)
        #expect(WatchConversationPage(session: done, messages: [own, reply], link: .ok).files?.failure == .signInRequired)
    }

    @Test("A message the iPhone doesn't have yet is being sent")
    func sending() {
        let echo = WatchChatBubbleItem(id: "sent-1", isUser: true, text: "Go on")
        #expect(WatchConversationPage(session: session(.running), messages: [reply, echo], link: .ok).live == .sending)
        #expect(WatchConversationPage(session: session(.running), messages: [reply, waiting], link: .ok).live == nil)
    }

    @Test("A turn that ended with an error says it")
    func problem() {
        var failed = session(.error)
        failed.trailingWork = WatchWorkLine(outcome: .failed, problem: "The model is busy.")
        let page = WatchConversationPage(session: failed, messages: [own], link: .ok)
        #expect(page.items.last?.content == .problem("The model is busy.", retry: "Run it"))

        failed.trailingWork?.lastStep = WatchStepLine(text: "Ran go build", glyph: .command)
        let begun = WatchConversationPage(session: failed, messages: [own], link: .ok)
        #expect(begun.items.last?.content == .problem("The model is busy.", retry: "Continue"))
    }

    @Test("A new turn begins lower, what is on its way doesn't")
    func turns() {
        let page = WatchConversationPage(session: session(.done), messages: [own, reply, own, reply, reply, waiting], link: .ok)
        #expect(page.items.indices.map(page.beginsTurn) == [false, false, true, false, true, false])
        let allowed = WatchChatBubbleItem(
            id: "b", isUser: false, text: "48 tests pass.", stepIndex: 9,
            work: WatchWorkLine(ask: WatchSettledAsk(isAllowed: true, what: "go test"))
        )
        #expect(!WatchConversationPage(session: session(.done), messages: [reply, allowed], link: .ok).beginsTurn(at: 1))
    }

    @Test("A row of the list doesn't take away what is open")
    func keepsDetails() {
        var loaded = session(.done)
        loaded.recentMessages = [own, reply]
        loaded.files = WatchFileList(cards: [], moreCount: 0, failure: .temporary)
        var row = session(.done)
        row.hasHydratedDetails = false
        #expect(row.keepingDetails(of: loaded).recentMessages == loaded.recentMessages)
        #expect(row.keepingDetails(of: loaded).files == loaded.files)
        #expect(!row.keepingDetails(of: loaded).hasHydratedDetails)
    }

    @Test("Every board of a conversation has its scene", arguments: [
        "chat", "chat-latest", "chat-told", "chat-history", "chat-loading", "chat-new", "chat-motion", "chat-done", "chat-plan",
        "chat-queued", "chat-missing", "chat-ask", "question", "question-answered",
    ])
    func scenes(name: String) throws {
        let scene = try #require(WatchVerificationFixtures.scene(named: name))
        #expect(WatchVerificationFixtures.sampleConversation(named: name) != nil)
        guard case .chat(let id) = scene.page else { return #expect(Bool(false)) }
        #expect((scene.snapshot.sessions.contains { $0.cascadeId == id }) == (name != "chat-missing"))
    }

    @Test("The board of the way in starts on Home, with the conversation behind the first row")
    func flowScene() throws {
        let scene = try #require(WatchVerificationFixtures.scene(named: "flow-motion"))
        #expect(scene.page == .home)
        let first = try #require(scene.snapshot.sessions.first)
        #expect(first.pendingApproval != nil)
        #expect(first.recentMessages.last?.text == "Tests pass. The load test needs your OK.")
    }
}

@Suite("Watch reply parts")
struct WatchReplyPartTests {
    private func parts(_ text: String, _ rows: [WatchReplyRow] = []) -> [WatchReplyPart] {
        WatchReplyPart.parts(of: text, rows: rows)
    }

    @Test("A heading stands right over what follows, a list has no gaps")
    func groups() {
        let shown = parts("Merged.\n\n### What changed\n\n- `limiter.go` works\n- Bursts\n\nNext.")
        #expect(shown == [
            .words([WatchReplyRun("Merged.")]),
            .words([
                WatchReplyRun("What changed", isBold: true), WatchReplyRun("\n"), WatchReplyRun("•", isSoft: true), WatchReplyRun(" "),
                WatchReplyRun("limiter.go", isCode: true), WatchReplyRun(" works\n"), WatchReplyRun("•", isSoft: true),
                WatchReplyRun(" Bursts"),
            ]),
            .words([WatchReplyRun("Next.")]),
        ])
    }

    @Test("A bold line is a heading")
    func boldLine() {
        #expect(parts("**How it works**\n\nEach request takes one.").count == 1)
        #expect(parts("**Merged.** Nothing else.\n\nNext.").count == 2)
    }

    @Test("A row stands where the thing was")
    func rows() {
        let code = WatchReplyRow(kind: .code, name: "Go", lineCount: 24)
        #expect(parts("Before\n\n\u{FFFC}\n\nAfter", [code]) == [
            .words([WatchReplyRun("Before")]), .row(code), .words([WatchReplyRun("After")]),
        ])
    }

    @Test("Marks an older iPhone still sends don't show")
    func olderIPhone() {
        let message = WatchChatBubbleItem(isUser: false, text: "See\n\n```go\na := 1\n```\n\n- [x] Done")
        #expect(message.replyParts == [
            .words([WatchReplyRun("See")]),
            .row(WatchReplyRow(kind: .code, name: "Go", lineCount: 1)),
            .words([WatchReplyRun("", sign: .done), WatchReplyRun(" Done")]),
        ])
    }

    @Test("Ten lines, then the card")
    func cut() {
        let long = WatchReplyPart.words([WatchReplyRun("1\n2\n3\n4")])
        let row = WatchReplyPart.row(WatchReplyRow(kind: .table))
        func cut(_ parts: [WatchReplyPart]) -> WatchReplyCut {
            WatchReplyCut(parts) { $0.plainText.split(separator: "\n").count }
        }
        let ten = cut([long, row, long, .words([WatchReplyRun("1\n2")])])
        #expect(!ten.isCut)
        #expect(ten.pieces.map(\.lineLimit) == [nil, nil, nil, nil])
        let twelve = cut([long, long, long, row])
        #expect(twelve.isCut)
        #expect(twelve.pieces.map(\.lineLimit) == [nil, nil, 2])
        #expect(cut([long, long, .words([WatchReplyRun("1\n2")]), row]).isCut)
    }
}
