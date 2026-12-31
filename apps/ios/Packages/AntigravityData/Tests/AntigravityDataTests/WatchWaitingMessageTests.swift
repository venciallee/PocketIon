import Foundation
import Testing
@testable import AntigravityData

/// The iPhone numbers what it still has to send after whatever it knows of the conversation. That can be nothing.
@Suite("Own words that have not reached the computer")
struct WatchWaitingMessageTests {
    private let start = Date(timeIntervalSince1970: 1_790_000_000)

    private func own(_ index: Int, _ text: String, at minutes: Double, waits: Bool = false) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: index, type: .userInput, status: waits ? .pending : .done,
            createdAt: start.addingTimeInterval(minutes * 60), userInput: text, isQueuedInOutbox: waits
        )
    }

    private func reply(_ index: Int, _ text: String, at minutes: Double) -> CascadeStep {
        CascadeStep(
            cascadeId: "c", stepIndex: index, type: .plannerResponse, status: .done,
            createdAt: start.addingTimeInterval(minutes * 60), plannerResponse: PlannerResponsePayload(response: text)
        )
    }

    private var conversation: [CascadeStep] {
        [own(40, "Continue", at: 0), reply(41, "Done.", at: 1), own(42, "And the docs?", at: 2), reply(43, "Written.", at: 3)]
    }

    private func texts(_ messages: [WatchChatBubbleItem]) -> [String] { messages.map(\.text) }

    @Test("They stay last, also with a number from the start of the conversation")
    func staysLast() throws {
        let steps = [own(0, "Ship it", at: 5, waits: true)] + conversation
        let page = try #require(WatchTranscriptProjector().page(in: steps, before: nil))
        #expect(texts(page.messages) == ["Continue", "Done.", "And the docs?", "Written.", "Ship it"])
        #expect(page.window == WatchHistoryWindow(startStepIndex: 40, endStepIndexExclusive: 44))
        let waiting = try #require(page.messages.last)
        #expect(waiting.deliveryState == .queued && waiting.stepIndex == nil && waiting.isWaitingToBeSent)
        #expect(texts(WatchTranscriptProjector().preview(of: steps, count: 2)) == ["Written.", "Ship it"])
    }

    @Test("An earlier page has nothing that waits")
    func notInEarlierPages() throws {
        let page = try #require(WatchTranscriptProjector().page(in: conversation + [own(44, "Ship it", at: 5, waits: true)], before: 42))
        #expect(texts(page.messages) == ["Continue", "Done."])
    }

    @Test("Once the computer has sent it back, only that copy is left. The same words said before are another message")
    func copyLeaves() throws {
        let waiting = own(0, "Continue", at: 5, waits: true)
        let before = try #require(WatchTranscriptProjector().page(in: [waiting] + conversation, before: nil))
        #expect(before.messages.filter { $0.text == "Continue" }.map(\.deliveryState) == [nil, .queued])
        let arrived = [waiting] + conversation + [own(44, "Continue ", at: 5.1)]
        let after = try #require(WatchTranscriptProjector().page(in: arrived, before: nil))
        #expect(after.messages.filter { $0.isUser && $0.text == "Continue" }.map(\.stepIndex) == [40, 44])
    }

    @Test("Only the latest of the same words is the one that failed")
    func failed() throws {
        var projector = WatchTranscriptProjector()
        projector.delivery.failedSendText = "Continue"
        let page = try #require(projector.page(in: conversation + [own(44, "Continue", at: 5)], before: nil))
        #expect(page.messages.map(\.deliveryState) == [nil, nil, nil, nil, .failed])
        #expect(page.messages.last?.stepIndex == nil)
    }

    @Test("Without anything else the list shows it, and there is no page to load from")
    func alone() {
        let steps = [own(0, "Ship it", at: 0, waits: true)]
        #expect(WatchTranscriptProjector().page(in: steps, before: nil) == nil)
        #expect(texts(WatchTranscriptProjector().preview(of: steps, count: 3)) == ["Ship it"])
    }

    // MARK: - On the Watch

    private func message(_ index: Int, _ text: String, isUser: Bool = false) -> WatchChatBubbleItem {
        WatchChatBubbleItem(id: "m\(index)", isUser: isUser, text: text, stepIndex: index)
    }

    private let waits = WatchChatBubbleItem(id: "waiting-9", isUser: true, text: "Ship it", deliveryState: .queued)

    private func detail(_ messages: [WatchChatBubbleItem]) -> WatchSessionSnapshot {
        WatchSessionSnapshot(
            cascadeId: "c", title: "t", status: .running, recentMessages: messages,
            historyWindow: WatchHistoryWindow(startStepIndex: 0, endStepIndexExclusive: 2)
        )
    }

    @Test("What the agent says meanwhile comes before it, and it is there once")
    func order() {
        let open = WatchTranscript().applyingLatest(detail([message(0, "Hi", isUser: true), message(1, "Hello"), waits]))
        #expect(texts(open.displayMessages(preview: [message(5, "News"), waits])) == ["Hi", "Hello", "News", "Ship it"])
        let sent = open.displayMessages(preview: [message(6, "Ship it", isUser: true)])
        #expect(texts(sent) == ["Hi", "Hello", "Ship it"])
        #expect(sent.last?.stepIndex == 6)
        let next = open.applyingLatest(detail([message(0, "Hi", isUser: true), message(1, "Hello")]))
        #expect(texts(next.displayMessages(preview: [])) == ["Hi", "Hello"])
    }

    @Test("The copy the iPhone took over replaces the one the Watch showed at once")
    func replacesEcho() {
        let echo = WatchChatBubbleItem(id: "sent-1", isUser: true, isVoiceInput: true, text: "Ship it")
        let open = WatchTranscript().applyingLatest(detail([message(0, "Hi", isUser: true), message(1, "Hello")]))
            .appendingEcho(echo, at: start)
        #expect(open.displayMessages(preview: [], now: start).last?.id == "sent-1")
        let taken = open.displayMessages(preview: [waits], now: start)
        #expect(taken.filter { $0.text == "Ship it" }.map(\.id) == ["waiting-9"])
    }

    @Test("Files belong to the reply above it, and a page opens at what was not sent")
    func page() {
        var done = detail([])
        done.status = .done
        done.files = WatchFileList(cards: [WatchFileCard(path: "/w/a.md", name: "a.md", kind: .markdown)])
        var failed = waits
        failed.deliveryState = .failed
        let page = WatchConversationPage(session: done, messages: [message(0, "Hi", isUser: true), message(1, "Hello"), failed], link: .ok)
        #expect(page.files == done.files)
        #expect(page.firstWaitingId == "waiting-9")
        #expect(page.openingId == nil)
        let nothingWaits = WatchConversationPage(session: done, messages: [message(1, "Hello")], link: .ok)
        #expect(nothingWaits.firstWaitingId == nil && nothingWaits.openingId == "m1")
    }

    // MARK: - Follow-up queue ("Sends after this turn")

    @Test("Mid-turn follow-up messages appear last in page and preview, ordered by slot, and drop once sent")
    func followUpMessages() throws {
        var projector = WatchTranscriptProjector()
        projector.delivery.followUpQueuedReason = "after this turn"
        projector.delivery.followUpMessages = [
            QueuedMessageItem(
                id: "q2", cascadeId: "c", text: "Second follow-up",
                createdAt: start.addingTimeInterval(360), slotOrder: 2, clientMessageId: "watch-cmd-2"
            ),
            QueuedMessageItem(
                id: "q1", cascadeId: "c", text: "First follow-up",
                createdAt: start.addingTimeInterval(300), slotOrder: 1, clientMessageId: "watch-cmd-1"
            ),
        ]

        let page = try #require(projector.page(in: conversation, before: nil))
        #expect(texts(page.messages) == ["Continue", "Done.", "And the docs?", "Written.", "First follow-up", "Second follow-up"])
        let firstQueued = page.messages[4]
        #expect(firstQueued.id == "followup-q1")
        #expect(firstQueued.deliveryState == .queued)
        #expect(firstQueued.queuedReason == "after this turn")
        #expect(firstQueued.stepIndex == nil)

        #expect(texts(projector.preview(of: conversation, count: 3)) == ["Written.", "First follow-up", "Second follow-up"])

        // Earlier pages never include follow-up queued messages.
        let earlier = try #require(projector.page(in: conversation, before: 42))
        #expect(texts(earlier.messages) == ["Continue", "Done."])

        // Once the server confirms the first follow-up as a real userInput step, only the remaining queued one stays.
        var confirmed = own(44, "First follow-up", at: 6.5)
        confirmed.clientMessageId = "watch-cmd-1"
        let after = try #require(projector.page(in: conversation + [confirmed], before: nil))
        #expect(texts(after.messages) == ["Continue", "Done.", "And the docs?", "Written.", "First follow-up", "Second follow-up"])
        #expect(after.messages[4].stepIndex == 44 && after.messages[4].deliveryState == nil)
        #expect(after.messages[5].id == "followup-q2" && after.messages[5].deliveryState == .queued)
    }

    @Test("Attachment-only follow-up message projects using files-only fallback label")
    func followUpAttachmentOnlyMessage() throws {
        var projector = WatchTranscriptProjector()
        let attachment = ComposerAttachmentChip(kind: .fileMention, label: "@notes.md", targetUri: "file:///workspace/notes.md")
        projector.delivery.followUpMessages = [
            QueuedMessageItem(
                id: "q-file", cascadeId: "c", text: "", attachments: [attachment],
                createdAt: start.addingTimeInterval(320), slotOrder: 1, clientMessageId: "watch-file-1"
            ),
        ]

        let page = try #require(projector.page(in: conversation, before: nil))
        let last = try #require(page.messages.last)
        #expect(last.id == "followup-q-file")
        #expect(last.deliveryState == .queued)
        #expect(!last.text.isEmpty)
    }

    @Test("A follow-up bubble from iPhone replaces the Watch's temporary sent echo without duplicating")
    func followUpReplacesEcho() {
        let echo = WatchChatBubbleItem(id: "sent-cmd-1", isUser: true, isVoiceInput: true, text: "太卡了吧")
        let followUp = WatchChatBubbleItem(
            id: "followup-q1", isUser: true, text: "太卡了吧",
            deliveryState: .queued, queuedReason: "本轮结束后"
        )
        let open = WatchTranscript().applyingLatest(detail([message(0, "Hi", isUser: true), message(1, "Hello")]))
            .appendingEcho(echo, at: start)
        let merged = open.displayMessages(preview: [followUp], now: start)
        #expect(merged.filter { $0.text == "太卡了吧" }.map(\.id) == ["followup-q1"])
    }

    // MARK: - Too late

    @Test("Words that are 15 minutes old are not delivered anymore", arguments: [WatchRemoteCommandKind.sendVoiceReply, .createVoiceTask])
    func expired(kind: WatchRemoteCommandKind) {
        let command = WatchRemoteCommand(kind: kind, text: "Go on", createdAt: start)
        #expect(!command.isMessageExpired(now: start.addingTimeInterval(899)))
        #expect(command.isMessageExpired(now: start.addingTimeInterval(900)))
        let other = WatchRemoteCommand(kind: .requestRefresh, createdAt: start)
        #expect(!other.isMessageExpired(now: start.addingTimeInterval(9_000)))
    }
}
