import Foundation
import Testing
@testable import AntigravityData

/// The same cases as `PromptCapsuleTest` and `MissingSkillTest` in the shared module.
@Suite("What you add to a message")
struct PromptCapsuleTests {
    private static func item(_ name: String, _ icon: SemanticIcon, _ category: SlashCommandCategory) -> SlashCommandItem {
        SlashCommandItem(command: "/\(name)", title: name, summary: "From the computer", icon: icon, category: category)
    }

    /// A skill, a workflow and a prompt of a server, as the computer lists them.
    private static let known = KnownCommands([
        item("release-notes", .commandCustomSkill, .customSkill),
        item("deploy-steps", .commandWorkflow, .appAndCLI),
        item("tracker:triage", .commandPlugin, .appAndCLI),
    ])

    @Test("Only the glyph says what a chip is")
    func glyphs() {
        func glyph(_ label: String, scope: ContextScopeKind? = nil) -> PromptCapsuleGlyph {
            PromptCapsule(kind: .slashCommand, label: label, scopeKind: scope).glyph
        }
        #expect(glyph("/automation") == .automation)
        #expect(glyph("/Browser") == .browser)
        #expect(glyph("/plan") == .command)
        #expect(glyph("/antigravity-guide") == .skill, "A skill of Antigravity")
        #expect(glyph("/release-notes") == .command, "Nobody said that it is a skill")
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

        #expect(PromptCapsule.messageOf("/automation", text: "Every morning") == "/automation Every morning")
        #expect(PromptCapsule.messageOf("/automation", text: "/automation Every morning") == "/automation Every morning")
        #expect(PromptCapsule.messageOf("/browser ", text: "") == "/browser")
        #expect(PromptCapsule.messageOf(nil, text: "Every morning") == "Every morning")
    }

    @Test("Only what is known as a skill looks like one")
    func onlySkillsLookLikeSkills() {
        func chip(_ name: String) -> PromptCapsule? { PromptCapsule.ofCommand(name, known: Self.known) }
        #expect(chip("/release-notes")?.glyph == .skill)
        #expect(chip("/release-notes")?.label == "release-notes")
        #expect(chip("/release-notes")?.spokenName(.english) == "release-notes, skill")
        for name in ["/deploy-steps", "/tracker:triage", "/nobody-knows", "/plan"] {
            #expect(chip(name)?.glyph == .command, "\(name)")
            #expect(chip(name)?.spokenName(.english) == "\(name), command")
        }
    }

    @Test("A command looks the same before and after the computer has the message")
    func sameBeforeAndAfter() {
        struct Shown: Equatable { let label: String, glyph: PromptCapsuleGlyph }
        func shown(_ parsed: ParsedUserPrompt) -> [Shown] {
            parsed.segments.compactMap {
                guard case .capsule(let capsule) = $0 else { return nil }
                return Shown(label: capsule.label, glyph: capsule.glyph)
            }
        }
        func sentBack(_ kind: ContextScopeKind, _ name: String) -> [Shown] {
            shown(UserPromptCapsuleParser.parse(
                promptText: "/\(name) for two",
                userInputItems: [.scope(kind, label: name), .text(" for two")],
                known: Self.known
            ))
        }
        func typed(_ name: String) -> [Shown] {
            shown(UserPromptCapsuleParser.parse(promptText: "/\(name) for two", known: Self.known))
        }
        let skill = [Shown(label: "release-notes", glyph: .skill)]
        #expect(typed("release-notes") == skill)
        #expect(sentBack(.skill, "release-notes") == skill)
        #expect(sentBack(.slashCommand, "release-notes") == skill)
        for name in ["deploy-steps", "tracker:triage", "nobody-knows"] {
            #expect(typed(name) == [Shown(label: "/\(name)", glyph: .command)])
            #expect(sentBack(.slashCommand, name) == typed(name))
        }
    }

    @Test("A command further on is part of the message")
    func commandInASentence() {
        func shown(_ message: String) -> [String] {
            UserPromptCapsuleParser.parse(promptText: message, known: Self.known).segments.compactMap {
                guard case .capsule(let capsule) = $0 else { return nil }
                return capsule.label
            }
        }
        #expect(shown("check /release-notes") == ["release-notes"])
        #expect(shown("/plan the release, then /release-notes.") == ["/plan", "release-notes"])
        #expect(shown("look in /tmp").isEmpty, "Nobody knows it, so it is a path")
        #expect(shown("look in /docs/release-notes and docs/plan").isEmpty)
        #expect(shown("open the list with /model").isEmpty, "The app does this by itself and never sends it")

        let sent = UserPromptCapsuleParser.parse(promptText: "check /release-notes, then @file:main.go", known: Self.known)
        #expect(sent.accessibilityText == "check release-notes, then main.go")
        #expect(sent.copyText == "check /release-notes, then @main.go")
    }

    @Test("Picked commands become inline names anywhere in the sentence")
    func pickingFromTheList() {
        let skill = Self.item("Release-Notes", .commandCustomSkill, .customSkill)
        let ref = ComposerNameRef.fromSlashCommand(skill)
        let draft1 = ComposerDraft(parts: [.text("/rel")]).picking(ref, replacingAttachmentRange: 0, endExclusive: 4).draft
        #expect(draft1.names.map(\.label) == ["Release-Notes"])
        #expect(draft1.plainText == "/Release-Notes ")

        let draft2 = ComposerDraft(parts: [.text("check /rel")]).picking(ref, replacingAttachmentRange: 6, endExclusive: 10).draft
        #expect(draft2.names.map(\.label) == ["Release-Notes"])
        #expect(draft2.plainText == "check /Release-Notes ")
    }

    @Test("A message that comes back goes under what is in the box")
    func messageComesBack() {
        let message = "/release-notes for two "
        let resEmpty = ComposerDraft.empty.restoring(message: message, known: Self.known).draft
        #expect(resEmpty.plainText == "/release-notes for two")
        #expect(resEmpty.names.map(\.label) == ["release-notes"])

        let typed = ComposerDraft(parts: [.text("Typed since\n")])
        let resTyped = typed.restoring(message: message, known: Self.known).draft
        #expect(resTyped.plainText == "Typed since\n/release-notes for two")
        #expect(resTyped.names.map(\.label) == ["release-notes"])

        let plan = ComposerNameRef.command(label: "/plan")
        let withPlan = ComposerDraft(parts: [.name(plan), .text(" Typed since")])
        let resWithPlan = withPlan.restoring(message: message, known: Self.known).draft
        #expect(resWithPlan.plainText == "/plan Typed since\n/release-notes for two")
        #expect(resWithPlan.names.map(\.label) == ["/plan", "release-notes"])

        let same = ComposerDraft(parts: [.name(ComposerNameRef.command(label: "/release-notes", kind: .skill)), .text(" for two")])
        #expect(same.restoring(message: message, known: Self.known).draft == same, "It came back into the box by itself")

        #expect(ComposerDraft.empty.restoring(message: "/tmp is full", known: Self.known).draft.names.isEmpty)
        let gone = ComposerDraft.empty.restoring(message: "/go-lint now", known: Self.known.including("/go-lint")).draft
        #expect(gone.names.map(\.label) == ["/go-lint"])
        #expect(gone.plainText == "/go-lint now")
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
            ("either /", ["/"]),
            ("check /rel", ["/rel"]),
            ("check /release-notes now", ["/release-notes"]),
            ("look in /tmp now", []),
            ("look in /docs/plan", []),
            ("/docs/plan", []),
            ("", []),
        ]
    )
    func typedTokens(draft: String, expected: [String]) {
        let found = UserPromptCapsuleParser.typedTokenRanges(draft, known: Self.known)
        #expect(found.map { String(draft[$0]) } == expected)
    }

    @Test("The name of a skill that is gone comes out of the kept reason")
    func missingSkill() {
        #expect(MissingSkill.name(in: MissingSkill.reason("/release-notes")) == "/release-notes")
        #expect(MissingSkill.name(in: "dev-mac is offline") == nil)
        #expect(MissingSkill.name(in: nil) == nil)
        #expect(PocketIonWords.couldntFind("/release-notes", .zhHans) == "没有找到 /release-notes")

        let reason = MissingSkill.reason("/release-notes")
        #expect(AntigravitySessionStore.failedSendSubtitle(for: reason) == reason, "Retry alone would not help")
        #expect(AntigravitySessionStore.failedSendSubtitle(for: "dev-mac is offline") == "Couldn’t send · Tap to retry")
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
        store.homeDraft = .empty
        store.composerDraft = .empty
        store.lastFailedSendByCascadeId[cid] = PersistedFailedSendRecord(
            cascadeId: cid,
            stepIndex: 0,
            message: message,
            attachments: attachments,
            errorMessage: MissingSkill.reason("/release-notes")
        )
        return store
    }

    @Test("Its words, its command and its inline names are in the box again")
    func everythingComesBack() {
        let file = ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go")
        let store = store(failed: "/automation Every morning", attachments: [file], in: cascadeId)
        store.composerDraftText = "Typed since"

        store.editFailedSend(for: cascadeId)

        #expect(store.lastFailedSendByCascadeId[cascadeId] == nil)
        #expect(store.composerDraftText == "Typed since\n/automation Every morning @main.go")
        #expect(store.composerDraft.names.map(\.copyToken) == ["/automation", "@main.go"])
        #expect(store.composerAttachments.isEmpty)
    }

    @Test("A message of file mentions only puts the inline name in the box")
    func onlyChips() {
        let file = ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go")
        let store = store(failed: AntigravitySessionStore.FailedSendSnapshot.filesOnlyPrompt([file]), attachments: [file], in: cascadeId)

        store.editFailedSend(for: cascadeId)

        #expect(store.composerDraft.names.map(\.label) == ["main.go"])
        #expect(store.composerAttachments.isEmpty)
    }

    @Test("A command that was picked since stays in front")
    func pickedSince() {
        let store = store(failed: "/automation Every morning", in: cascadeId)
        store.composerDraft = ComposerDraft(parts: [.name(.command(label: "/browser")), .text(" Typed since")])

        store.editFailedSend(for: cascadeId)

        #expect(store.composerDraftText == "/browser Typed since\n/automation Every morning")
        #expect(store.composerDraft.names.map(\.label) == ["/browser", "/automation"])
    }

    @Test("A picture that was added again since is there once")
    func sameFile() {
        let pic = ComposerAttachmentChip(kind: .imageScreenshot, label: "photo.png", targetUri: "attachment://photo/photo.png", inlineBase64Data: "abc")
        let store = store(failed: "Look at this", attachments: [pic], in: cascadeId)
        store.composerAttachments = [pic]

        store.editFailedSend(for: cascadeId)

        #expect(store.composerAttachments.count == 1)
    }

    @Test("A waiting message that is being changed keeps its own words")
    func whileAQueuedMessageIsChanged() throws {
        let store = store(failed: "/plan the release", in: cascadeId)
        store.queuedMessages = [QueuedMessageItem(id: "waiting-1", cascadeId: cascadeId, text: "Then deploy")]
        store.composerDraftText = "Typed before"
        store.beginEditingQueuedMessage(id: "waiting-1")
        #expect(store.composerDraftText == "Then deploy")

        store.editFailedSend(for: cascadeId)

        #expect(!store.isEditingQueuedMessage)
        #expect(store.queuedMessages.map(\.text) == ["Then deploy"])
        #expect(store.composerDraftText == "Typed before\n/plan the release")
    }

    @Test("The first message of a new conversation goes back to Home, with what was typed since")
    func newConversation() {
        let draftId = "cascade-new-1"
        let store = store(failed: "/plan the release", in: draftId)
        store.homeDraftText = "On Home"
        store.composerDraftText = "Typed since"

        store.editFailedSend(for: draftId)

        #expect(store.activeCascadeId.isEmpty)
        #expect(store.homeDraftText == "On Home\nTyped since\n/plan the release")
        #expect(store.homeDraft.names.map(\.label) == ["/plan"])
        #expect(store.composerDraftText.isEmpty)
    }

    @Test("Each box keeps its own inline names, also while a waiting message is changed")
    func eachBoxKeepsItsOwn() throws {
        let store = store(failed: "Anything", in: cascadeId)
        let plan = try #require(SlashCommandItem.allCommands.first { $0.command == "/plan" })
        let picked = ComposerDraft(parts: [.text("/pl")]).picking(ComposerNameRef.fromSlashCommand(plan), replacingAttachmentRange: 0, endExclusive: 3).draft
        store.composerDraft = ComposerDraft(parts: picked.parts + [.text("the release")])
        #expect(store.composerDraft.names.map(\.label) == ["/plan"])
        #expect(store.homeDraft.names.isEmpty)

        store.queuedMessages = [QueuedMessageItem(id: "waiting-1", cascadeId: cascadeId, text: "/plan typed by hand")]
        store.beginEditingQueuedMessage(id: "waiting-1")
        #expect(store.composerDraft.names.map(\.label) == ["/plan"])
        store.cancelEditingQueuedMessage()
        #expect(store.composerDraft.plainText == "/plan the release")
        #expect(store.composerDraft.names.map(\.label) == ["/plan"])
    }
}
