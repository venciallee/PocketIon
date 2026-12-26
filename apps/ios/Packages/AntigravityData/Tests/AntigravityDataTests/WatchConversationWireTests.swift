import Foundation
import Testing
@testable import AntigravityData

/// The fields of a conversation survive the trip, and an app of another version still reads the rest.
@Suite("Conversation on the wire")
struct WatchConversationWireTests {
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()

    private var work: WatchWorkLine {
        WatchWorkLine(
            seconds: 39, failedCount: 1, most: WatchWorkCount(kind: .commands, count: 4),
            lastStep: WatchStepLine(text: "Ran go test ./ratelimit", glyph: .command, isFailed: true)
        )
    }

    @Test("Everything a conversation carries comes back the same")
    func roundTrip() throws {
        let session = WatchSessionSnapshot(
            cascadeId: "c", title: "Add rate limiter", status: .running,
            recentMessages: [WatchChatBubbleItem(
                id: "a-3", isUser: false, text: "Done.\n\n\(WatchReplyRow.placeholder)", stepIndex: 3,
                work: work, rows: [
                    WatchReplyRow(kind: .code, name: "Go", lineCount: 24),
                    WatchReplyRow(kind: .file, file: WatchFileCard(path: "/a.png", name: "a.png", kind: .image)),
                ], wordCount: 1_240, lineCount: 9
            )],
            updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
            need: WatchNeed(kind: .subagents, count: 2),
            question: WatchQuestion(
                requestId: "r", stepIndex: 4, text: "Which?",
                options: [WatchQuestionOption(answer: "A (Recommended)", title: "A", isRecommended: true)]
            ),
            liveStep: WatchStepLine(text: "Running load test", glyph: .command),
            trailingWork: work,
            files: WatchFileList(
                cards: [WatchFileCard(path: "/w", name: "Walkthrough", kind: .markdown)], moreCount: 2
            )
        )
        let decoded = try decoder.decode(WatchSessionSnapshot.self, from: encoder.encode(session))
        #expect(decoded == session)
    }

    @Test("An iPhone that sends none of it is still read")
    func readsOlderPhone() throws {
        let old = Data(#"{"cascadeId":"c","title":"t","status":"running","recentMessages":[{"id":"1","isUser":true,"text":"Hi"}]}"#.utf8)
        let session = try decoder.decode(WatchSessionSnapshot.self, from: old)
        #expect(session.recentMessages.first?.work == nil)
        #expect(session.need == nil)
        #expect(session.files == nil)
        #expect(session.updatedAt == nil)
    }

    @Test("Names a newer iPhone made up fall back to something harmless")
    func readsNewerPhone() throws {
        let need = try decoder.decode(WatchNeed.self, from: Data(#"{"kind":"faceScan"}"#.utf8))
        #expect(need.kind == .onComputer)
        let count = try decoder.decode(WatchWorkCount.self, from: Data(#"{"kind":"dances","count":3}"#.utf8))
        #expect(count.kind == .unknown)
        let line = try decoder.decode(WatchStepLine.self, from: Data(#"{"text":"Did it","glyph":"wand"}"#.utf8))
        #expect(line.glyph == .other)
    }

    @Test("Work cut in two by a page adds up again")
    func joinsWork() {
        let earlier = WatchWorkLine(seconds: 20, failedCount: 1, most: WatchWorkCount(kind: .edits, count: 2),
                                    lastStep: WatchStepLine(text: "Edited a.go", glyph: .edit))
        let later = WatchWorkLine(seconds: 19, most: WatchWorkCount(kind: .edits, count: 1),
                                  lastStep: WatchStepLine(text: "Ran go test", glyph: .command))
        let whole = earlier.joined(with: later)
        #expect(whole.seconds == 39)
        #expect(whole.failedCount == 1)
        #expect(whole.most == WatchWorkCount(kind: .edits, count: 3))
        #expect(whole.lastStep?.text == "Ran go test")
        #expect(WatchWorkLine().joined(with: WatchWorkLine()).seconds == nil)
    }

    @Test("The three newest files are named, the others counted")
    func countsFiles() {
        let cards = (0..<5).map { WatchFileCard(path: "/\($0)", name: "\($0)", kind: .markdown) }
        let list = WatchFileList.newest(of: cards)
        #expect(list.cards.map(\.name) == ["0", "1", "2"])
        #expect(list.moreCount == 2)
        #expect(WatchFileList.newest(of: Array(cards.prefix(2))).moreCount == 0)
    }

    @Test("A recording carries what to do with its words, and an older Watch still sends one without")
    func soundCarriesCommand() throws {
        let command = WatchRemoteCommand(id: "1", kind: .sendVoiceReply, cascadeId: "c", createdAt: Date(timeIntervalSince1970: 0))
        let request = WatchVoiceAudioRequest(sessionId: "s", pcm16MonoData: Data([1, 2]), command: command, format: .aac)
        #expect(try decoder.decode(WatchVoiceAudioRequest.self, from: encoder.encode(request)) == request)

        let plain = WatchVoiceAudioRequest(sessionId: "s", pcm16MonoData: Data([1, 2]))
        let decoded = try decoder.decode(WatchVoiceAudioRequest.self, from: encoder.encode(plain))
        #expect(decoded.command == nil)
        #expect(decoded.format == nil)
    }
}
