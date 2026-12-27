import Foundation
import Testing
@testable import AntigravityData

/// The transcript the Watch keeps while a conversation is open.
@Suite("Watch transcript")
struct WatchTranscriptTests {
    private func message(_ index: Int, _ text: String? = nil, isUser: Bool = false) -> WatchChatBubbleItem {
        WatchChatBubbleItem(id: "\(isUser ? "u" : "a")-\(index)", isUser: isUser, text: text ?? "m\(index)", stepIndex: index)
    }

    private func detail(_ range: Range<Int>, text: ((Int) -> String)? = nil) -> WatchSessionSnapshot {
        WatchSessionSnapshot(
            cascadeId: "c", title: "t", status: .running,
            recentMessages: range.map { message($0, text?($0)) },
            historyWindow: WatchHistoryWindow(startStepIndex: range.lowerBound, endStepIndexExclusive: range.upperBound)
        )
    }

    private func indices(_ transcript: WatchTranscript) -> [Int] {
        transcript.messages.compactMap(\.stepIndex)
    }

    @Test("A refresh of the latest page keeps the earlier messages already read")
    func latestKeepsEarlier() {
        let loaded = WatchTranscript()
            .applyingLatest(detail(20..<30))
            .applyingEarlier(detail(10..<20), requestedBefore: 20)
        let refreshed = loaded.applyingLatest(detail(22..<32) { "new \($0)" })

        #expect(indices(refreshed) == Array(10..<32))
        #expect(refreshed.messages.last?.text == "new 31")
        #expect(refreshed.earlierCursor == 10)
    }

    @Test("After a gap, what is being read stays until the reader goes to the latest messages")
    func gapWaitsForReader() {
        let reading = WatchTranscript().applyingLatest(detail(0..<10)).applyingLatest(detail(40..<50))
        #expect(indices(reading) == Array(0..<10))
        #expect(reading.hasNewerPage)
        #expect(reading.displayMessages(preview: [message(49)]).compactMap(\.stepIndex) == Array(0..<10))

        let latest = reading.applyingLatest(detail(41..<51)).movingToLatest()
        #expect(indices(latest) == Array(41..<51))
        #expect(latest.earlierCursor == 41)
        #expect(!latest.hasNewerPage)
    }

    @Test("A reply without a history range does not throw away loaded messages")
    func failedReloadKeepsMessages() {
        let loaded = WatchTranscript().applyingLatest(detail(5..<10))
        var failed = detail(9..<10)
        failed.historyWindow = nil
        #expect(loaded.applyingLatest(failed) == loaded)
    }

    @Test("A page with nothing to read does not count as text added above")
    func emptyPageDoesNotHoldPosition() {
        var empty = detail(10..<20)
        empty.recentMessages = []
        let transcript = WatchTranscript().applyingLatest(detail(20..<30)).applyingEarlier(empty, requestedBefore: 20)
        #expect(transcript.earlierCursor == 10)
        #expect(transcript.lastChange == .latest)
    }

    @Test("A page for an older place in the conversation is ignored")
    func stalePageIgnored() {
        let transcript = WatchTranscript().applyingLatest(detail(20..<30))
        #expect(transcript.applyingEarlier(detail(0..<10), requestedBefore: 10) == transcript)
    }

    @Test("New messages in the list snapshot show at the end until the full page arrives")
    func previewFillsTheEnd() {
        let transcript = WatchTranscript().applyingLatest(detail(5..<10))
        let shown = transcript.displayMessages(preview: [message(9, "cut"), message(12, "just in")])
        #expect(shown.map(\.text) == ["m5", "m6", "m7", "m8", "m9", "just in"])
    }

    @Test("A message just sent from the Watch shows once, before and after it is confirmed")
    func echoIsReplaced() {
        let echo = WatchChatBubbleItem(id: "local", isUser: true, isVoiceInput: true, text: "use staging")
        let sent = WatchTranscript().applyingLatest(detail(0..<3)).appendingEcho(echo, at: Date())
        #expect(sent.displayMessages(preview: []).last?.text == "use staging")

        var confirmed = detail(0..<4)
        confirmed.recentMessages[3] = message(3, "use staging", isUser: true)
        let shown = sent.applyingLatest(confirmed).displayMessages(preview: [])
        #expect(shown.filter { $0.text == "use staging" }.count == 1)
    }

    @Test("An iPhone build that sends no history range still shows its messages")
    func worksWithoutWindow() {
        var older = detail(0..<4)
        older.historyWindow = nil
        let transcript = WatchTranscript().applyingLatest(older)
        #expect(transcript.messages.count == 4)
        #expect(transcript.earlierCursor == nil)
    }

    @Test("Messages keep their line breaks and say when they were cut")
    func fullTextProjection() throws {
        let long = String(repeating: "word ", count: 400)
        let steps = [
            CascadeStep(cascadeId: "c", stepIndex: 0, type: .plannerResponse, status: .done,
                        plannerResponse: PlannerResponsePayload(response: "First line\nSecond line")),
            CascadeStep(cascadeId: "c", stepIndex: 1, type: .plannerResponse, status: .done,
                        plannerResponse: PlannerResponsePayload(response: long)),
        ]
        let page = try #require(WatchTranscriptProjector.page(in: steps, before: nil))

        #expect(page.messages.first?.text == "First line\nSecond line")
        #expect(page.messages.first?.isTruncated == false)
        let cut = try #require(page.messages.last)
        #expect(cut.isTruncated)
        #expect(cut.text.count <= WatchTranscriptProjector.maxMessageCharacters + 1)
    }

    @Test("A page stops at a hole in the steps the iPhone has")
    func pageStopsAtHole() throws {
        let steps = WatchSyncFixture.turns(10)("c").filter { $0.stepIndex != 5 }
        let page = try #require(WatchTranscriptProjector.page(in: steps, before: nil))
        #expect(page.window == WatchHistoryWindow(startStepIndex: 6, endStepIndexExclusive: 10))
        #expect(WatchTranscriptProjector.page(in: steps, before: 6) == nil)
    }

    @Test("A reply that is too big drops its oldest messages and says where to continue")
    func trimsFromTheOldEnd() throws {
        let big = detail(0..<10) { _ in String(repeating: "字", count: 800) }
        let packed = WatchConnectivityCodec.compactSessionDetailForWire(big, maxBytes: 12 * 1024)

        let kept = try #require(packed.recentMessages.first?.stepIndex)
        #expect(kept > 0)
        #expect(packed.recentMessages.last?.stepIndex == 9)
        #expect(packed.historyWindow == WatchHistoryWindow(startStepIndex: kept, endStepIndexExclusive: 10))
        #expect(try JSONEncoder().encode(packed).count <= 12 * 1024)
    }

    @Test("New fields survive the trip and older payloads still decode")
    func wireCompatibility() throws {
        let ack = WatchCommandAck(accepted: false, sessionDetail: detail(3..<5), detailFailure: .hostOffline, detailStamp: 7)
        let decoded = WatchConnectivityCodec.decodeCommandAckPayload(WatchConnectivityCodec.encodeCommandAckPayload(ack))
        #expect(decoded.detailFailure == .hostOffline)
        #expect(decoded.detailStamp == 7)
        #expect(decoded.sessionDetail?.historyWindow?.startStepIndex == 3)

        let command = WatchRemoteCommand(kind: .fetchSessionDetail, cascadeId: "c", beforeStepIndex: 20)
        let data = try #require(WatchConnectivityCodec.encodeCommand(command))
        #expect(WatchConnectivityCodec.decodeCommand(from: data)?.beforeStepIndex == 20)

        let legacy = Data(#"{"id":"1","kind":"fetchSessionDetail","cascadeId":"c","createdAt":"2026-12-01T00:00:00Z"}"#.utf8)
        #expect(WatchConnectivityCodec.decodeCommand(from: legacy)?.beforeStepIndex == nil)
    }

    @Test("The preview of a long conversation reads only the last messages, in their order")
    func previewReadsFromTheEnd() {
        let steps = (0..<500).map { index in
            CascadeStep(
                cascadeId: "c", stepIndex: index, type: index.isMultiple(of: 2) ? .userInput : .runCommand, status: .done,
                userInput: index.isMultiple(of: 2) ? "m\(index)" : nil
            )
        }
        var read = 0
        let newest = WatchTranscriptProjector.newest(8, of: steps) { step in
            read += 1
            return WatchTranscriptProjector.bubble(for: step, limit: .preview, delivery: .init())
        }
        #expect(newest.compactMap(\.stepIndex) == Array(stride(from: 484, through: 498, by: 2)))
        #expect(read == 16)
    }

    @Test("The preview takes the last version of a step that came twice, wherever it stands")
    func previewMergesSteps() {
        func reply(_ index: Int, _ text: String) -> CascadeStep {
            CascadeStep(
                cascadeId: "c", stepIndex: index, type: .plannerResponse, status: .done,
                plannerResponse: PlannerResponsePayload(response: text)
            )
        }
        let steps = [reply(2, "two"), reply(1, "one"), reply(2, "two, longer"), reply(0, "zero")]
        let texts = WatchTranscriptProjector.newest(2, of: steps) { $0.plannerResponse?.response }
        #expect(texts == ["one", "two, longer"])
    }
}
