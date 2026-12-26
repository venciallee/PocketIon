import Foundation
import Testing
@testable import AntigravityData

/// The same cases as `PromptCapsuleTest` and `MissingSkillTest` in the shared module.
@Suite("What you add to a message")
struct PromptCapsuleTests {
    @Test("Only the glyph says what a chip is")
    func glyphs() {
        func glyph(_ label: String, scope: ContextScopeKind? = nil) -> PromptCapsuleGlyph {
            PromptCapsule(kind: .slashCommand, label: label, scopeKind: scope).glyph
        }
        #expect(glyph("/automation") == .automation)
        #expect(glyph("/Browser") == .browser)
        #expect(glyph("/plan") == .command)
        #expect(glyph("/release-notes") == .skill)
        #expect(glyph("/release-notes", scope: .slashCommand) == .command, "The computer says it is a command")
        #expect(PromptCapsule(kind: .skill, label: "go-testing").glyph == .skill)
        #expect(PromptCapsule(kind: .plugin, label: "GitHub").glyph == .plugin)
        #expect(PromptCapsule(kind: .browser, label: "Docs").glyph == .browser)
        #expect(PromptCapsule(kind: .file, label: "main.go").glyph == .file)
        #expect(PromptCapsule(kind: .folder, label: "docs").glyph == .file)
        #expect(PromptCapsule(kind: .conversation, label: "Earlier").glyph == .other)
    }

    @Test("A chip says its name, then what it is")
    func spokenNames() {
        let command = PromptCapsule(kind: .slashCommand, label: "/automation")
        #expect(command.spokenName(.english) == "/automation, command")
        #expect(command.spokenName(.zhHans) == "/automation，命令")
        #expect(PocketIonWords.removeWhat("/automation", .english) == "Remove /automation")
        #expect(PocketIonWords.removeWhat("/automation", .zhHans) == "移除 /automation")
        #expect(PromptCapsule(kind: .conversation, label: "Earlier").spokenName(.english) == "Earlier")
    }

    @Test("A picked command is a chip, with or without its slash")
    func pickedCommand() {
        #expect(PromptCapsule.ofCommand("automation")?.label == "/automation")
        #expect(PromptCapsule.ofCommand(" /browser ")?.label == "/browser")
        #expect(PromptCapsule.ofCommand("  ") == nil)
        #expect(PromptCapsule.ofCommand(nil) == nil)

        let sent = PromptCapsule.splitPickedCommand("/automation  Every morning")
        #expect(sent.command == "/automation")
        #expect(sent.text == "Every morning")
        #expect(PromptCapsule.splitPickedCommand("/browser").text.isEmpty)
        #expect(PromptCapsule.splitPickedCommand("/release-notes for two").command == nil)
        #expect(PromptCapsule.splitPickedCommand("/release-notes for two").text == "/release-notes for two")
    }

    @Test(
        "What is typed after / and @ is found",
        arguments: [
            ("/", ["/"]),
            ("/pl", ["/pl"]),
            ("/plan /grill-me go", ["/plan", "/grill-me"]),
            ("ask @", ["@"]),
            ("/plan with @docs/README.md now", ["/plan", "@docs/README.md"]),
            ("see 说明 @main.go，谢谢", ["@main.go"]),
            ("mail me@example.com", []),
            ("either / or", []),
            ("", []),
        ]
    )
    func typedTokens(draft: String, expected: [String]) {
        #expect(UserPromptCapsuleParser.typedTokenRanges(draft).map { String(draft[$0]) } == expected)
    }

    @Test("The name of a skill that is gone comes out of the kept reason")
    func missingSkill() {
        #expect(MissingSkill.name(in: MissingSkill.reason("/release-notes")) == "/release-notes")
        #expect(MissingSkill.name(in: "dev-mac is offline") == nil)
        #expect(MissingSkill.name(in: nil) == nil)
        #expect(PocketIonWords.couldntFind("/release-notes", .zhHans) == "没有找到 /release-notes")
    }
}

@Suite("Edit a message that wasn't sent", .serialized)
@MainActor
struct EditFailedSendTests {
    private let cascadeId = "44444444-5555-6666-7777-888888888888"

    private func store(failed message: String, attachments: [ComposerAttachmentChip] = [], in cid: String) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("edit-failed-\(UUID().uuidString)", isDirectory: true)
            )
        )
        store.activeCascadeId = cid
        store.lastFailedSendByCascadeId[cid] = PersistedFailedSendRecord(
            cascadeId: cid,
            stepIndex: 0,
            message: message,
            attachments: attachments,
            errorMessage: MissingSkill.reason("/release-notes")
        )
        return store
    }

    @Test("Its words, its command and its chips are in the box again")
    func everythingComesBack() {
        let file = ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go")
        let store = store(failed: "/automation Every morning", attachments: [file], in: cascadeId)
        store.composerDraftText = "Typed since"

        store.editFailedSend(for: cascadeId)

        #expect(store.lastFailedSendByCascadeId[cascadeId] == nil)
        #expect(store.composerDraftText == "Typed since\nEvery morning")
        #expect(store.composerWorkflowCommand == "/automation")
        #expect(store.composerAttachments.map(\.label) == ["@main.go"])
    }

    @Test("A message of chips only leaves the text empty")
    func onlyChips() {
        let file = ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go")
        let store = store(failed: AntigravitySessionStore.attachmentsOnlyPrompt([file]), attachments: [file], in: cascadeId)

        store.editFailedSend(for: cascadeId)

        #expect(store.composerDraftText.isEmpty)
        #expect(store.composerAttachments.count == 1)
    }

    @Test("The first message of a new conversation goes back to Home")
    func newConversation() {
        let draftId = "cascade-new-1"
        let store = store(failed: "/release-notes for two", in: draftId)

        store.editFailedSend(for: draftId)

        #expect(store.activeCascadeId.isEmpty)
        #expect(store.homeDraftText == "/release-notes for two")
    }
}
