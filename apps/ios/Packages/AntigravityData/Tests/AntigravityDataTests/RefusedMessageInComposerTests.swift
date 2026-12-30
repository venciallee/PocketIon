import Foundation
import Testing
@testable import AntigravityData

/// What was typed is not lost when it could not be sent. The shared Kotlin rules are covered by `FailedSendRetryTest`.
@Suite("A refused message is back in the composer")
@MainActor
struct RefusedMessageInComposerTests {
    private let refusal = AntigravityRPCError.httpError(statusCode: 400, body: "rejected")
    private let file = ComposerAttachmentChip(
        id: "file-1",
        kind: .imageScreenshot,
        label: "First.png",
        targetUri: "attachment://photo/file-1/First.png",
        inlineBase64Data: "AAAA"
    )

    /// A conversation that is open, on a computer that answers every message with `error`.
    private func openConversation(answering error: AntigravityRPCError?) async -> WatchSyncFixture {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.turns(4), loadsStepsOnPhone: true)
        var other = fixture.summary
        other.cascadeId = "demo-other-chat"
        fixture.store.summaries.append(other)
        fixture.store.stepsByCascadeId[other.cascadeId] = WatchSyncFixture.turns(2)(other.cascadeId)
        fixture.store.activeCascadeId = fixture.cascadeId
        await fixture.engine.failSends(with: error)
        return fixture
    }

    private func send(_ text: String, files: [ComposerAttachmentChip] = [], in store: AntigravitySessionStore) {
        store.composerDraftText = text
        store.composerAttachments = files
        #expect(store.sendCurrentDraft(bypassStreamingQueue: true))
        #expect(store.composerDraftText.isEmpty)
    }

    @Test("Sending it unchanged is its retry")
    func sendingItUnchangedIsItsRetry() async throws {
        let fixture = await openConversation(answering: refusal)
        let store = fixture.store
        send("First", files: [file], in: store)
        await store.finishPendingSends()

        #expect(store.composerDraftText == "First")
        #expect(store.composerAttachments == [file])
        let refused = try #require(store.lastFailedSendByCascadeId[fixture.cascadeId])

        await fixture.engine.failSends(with: nil)
        #expect(store.sendCurrentDraft(bypassStreamingQueue: true))
        await store.finishPendingSends()

        #expect(store.lastFailedSendByCascadeId[fixture.cascadeId] == nil)
        #expect(store.composerDraftText.isEmpty)
        #expect(store.composerAttachments.isEmpty)
        let bubbles = (store.stepsByCascadeId[fixture.cascadeId] ?? []).filter { $0.userInput == "First" }
        #expect(bubbles.map(\.clientMessageId) == [refused.clientMessageId])
    }

    @Test("Retry takes it out of the composer until it is refused again")
    func retryTakesItOut() async {
        let fixture = await openConversation(answering: refusal)
        let store = fixture.store
        send("First", files: [file], in: store)
        await store.finishPendingSends()

        store.retryLastFailedSend()
        #expect(store.composerDraftText.isEmpty)
        #expect(store.composerAttachments.isEmpty)
        await store.finishPendingSends()
        #expect(store.composerDraftText == "First")
        #expect(store.composerAttachments == [file])

        await fixture.engine.failSends(with: nil)
        store.retryLastFailedSend()
        await store.finishPendingSends()
        #expect(store.composerDraftText.isEmpty)
        #expect(store.composerAttachments.isEmpty)
    }

    @Test("It does not replace what was typed since, and Retry leaves that alone")
    func newerTextStays() async {
        let fixture = await openConversation(answering: refusal)
        let store = fixture.store
        send("First", in: store)
        store.composerDraftText = "Third"
        await store.finishPendingSends()
        #expect(store.composerDraftText == "Third")

        store.retryLastFailedSend()
        await store.finishPendingSends()
        #expect(store.composerDraftText == "Third")
        #expect(store.lastFailedSendByCascadeId[fixture.cascadeId]?.message == "First")
    }

    @Test("Refused after its conversation was left, it waits there, but not without its files", arguments: [false, true])
    func waitsInItsConversation(hasFile: Bool) async {
        let fixture = await openConversation(answering: refusal)
        let store = fixture.store
        send("First", files: hasFile ? [file] : [], in: store)
        store.activeCascadeId = "demo-other-chat"
        await store.finishPendingSends()

        #expect(store.composerDraftText.isEmpty)
        #expect(store.composerAttachments.isEmpty)
        store.activeCascadeId = fixture.cascadeId
        #expect(store.composerDraftText == (hasFile ? "" : "First"))
        #expect(store.lastFailedSendByCascadeId[fixture.cascadeId]?.message == "First")
    }

    @Test("Files sent without a word come back without the sentence for the agent")
    func filesWithoutAWord() async {
        let fixture = await openConversation(answering: refusal)
        send("", files: [file], in: fixture.store)
        await fixture.store.finishPendingSends()

        #expect(fixture.store.composerDraftText.isEmpty)
        #expect(fixture.store.composerAttachments == [file])
    }

    @Test("Its command is a chip again, and Edit does not add it a second time", arguments: ["/plan the release", "/plan"])
    func commandIsAChip(message: String) async {
        let fixture = await openConversation(answering: refusal)
        let store = fixture.store
        send(message, files: [file], in: store)
        await store.finishPendingSends()

        #expect(store.composerDraft.names.map(\.copyToken) == ["/plan"])
        store.editFailedSend(for: fixture.cascadeId)
        #expect(store.composerDraftText.trimmingCharacters(in: .whitespaces) == message)
        #expect(store.composerAttachments == [file])
        #expect(store.lastFailedSendByCascadeId[fixture.cascadeId] == nil)
    }

    @Test("A message that may have arrived does not come back")
    func mayHaveArrived() async {
        let fixture = await openConversation(answering: nil)
        await fixture.engine.loseAnswersToSends()
        send("First", in: fixture.store)
        await fixture.store.finishPendingSends()

        #expect(fixture.store.lastFailedSendByCascadeId[fixture.cascadeId]?.message == "First")
        #expect(fixture.store.composerDraftText.isEmpty, "sending it again could run it twice")
    }

    @Test("A reply from the Watch leaves the composer of the iPhone alone")
    func replyFromTheWatch() async {
        let fixture = await openConversation(answering: refusal)
        #expect(fixture.store.sendReplyFromWatch("reply", to: fixture.cascadeId, messageId: "cmd-1"))
        await fixture.store.finishPendingSends()

        #expect(fixture.store.lastFailedSendByCascadeId[fixture.cascadeId]?.message == "reply")
        #expect(fixture.store.composerDraftText.isEmpty)
    }
}
