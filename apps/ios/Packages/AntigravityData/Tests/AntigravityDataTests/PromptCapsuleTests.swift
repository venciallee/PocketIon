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

    @Test("Picked commands are chips in front of the text")
    func pickedCommandsAreChips() {
        func box(_ draft: String) -> ComposerBoxText { ComposerBoxText(draft, picked: ["/plan", "/release-notes"]) }
        #expect(box("/plan the release") == ComposerBoxText(picked: ["/plan"], text: "the release"))
        #expect(box("/plan /release-notes ") == ComposerBoxText(picked: ["/plan", "/release-notes"], text: ""))
        #expect(box("/goal the release") == ComposerBoxText(picked: [], text: "/goal the release"), "It was typed by hand")
        #expect(box("check /plan now") == ComposerBoxText(picked: [], text: "check /plan now"))
        #expect(box("/plan  two blanks") == ComposerBoxText(picked: ["/plan"], text: " two blanks"))
        for draft in ["/plan the release", "/plan /release-notes ", "/plan", "", " /plan a", "/plan\nb"] {
            #expect(box(draft).draft == draft)
        }
        #expect(box("/plan the release").draft("next") == "/plan next")
        #expect(box("/plan /release-notes for two").draftWithout("/plan") == "/release-notes for two")
    }

    @Test("What is picked from the list becomes a chip, at the start only")
    func pickingFromTheList() {
        let skill = Self.item("Release-Notes", .commandCustomSkill, .customSkill)
        func picking(_ draft: String, _ picked: Set<String> = []) -> ComposerBoxText {
            ComposerBoxText(draft, picked: picked).picking(skill)
        }
        #expect(picking("/rel") == ComposerBoxText(picked: ["/Release-Notes"], text: ""))
        #expect(picking("/plan /rel", ["/plan"]) == ComposerBoxText(picked: ["/plan", "/Release-Notes"], text: ""))
        #expect(picking("check /rel") == ComposerBoxText(picked: [], text: "check /Release-Notes "))
        #expect(picking("/plan /rel") == ComposerBoxText(picked: [], text: "/plan /Release-Notes "), "/plan was typed by hand")
    }

    @Test("A message that comes back goes under what is in the box")
    func messageComesBack() {
        let message = "/release-notes for two "
        func restored(_ text: String, _ picked: [String] = []) -> ComposerBoxText {
            ComposerBoxText(picked: picked, text: text).restoring(message, known: Self.known)
        }
        #expect(restored("").draft == "/release-notes for two")
        #expect(restored("Typed since\n").draft == "/release-notes Typed since\nfor two")
        #expect(restored("Typed since").picked == ["/release-notes"])
        #expect(restored("Typed since", ["/plan"]).draft == "/plan Typed since\n/release-notes for two")
        #expect(restored("Typed since", ["/plan"]).picked == ["/plan"], "What was picked since stays")

        for there in ["for two", "for two\nand more"] {
            let box = ComposerBoxText(picked: ["/release-notes"], text: there)
            #expect(box.restoring(message, known: Self.known) == box, "It came back into the box by itself")
        }
        #expect(restored("for twofold", ["/plan"]).text == "for twofold\n/release-notes for two")

        let empty = ComposerBoxText(picked: [], text: "")
        #expect(empty.restoring("/tmp is full", known: Self.known).text == "/tmp is full")
        let gone = empty.restoring("/go-lint now", known: Self.known.including("/go-lint"))
        #expect(gone == ComposerBoxText(picked: ["/go-lint"], text: "now"))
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
        #expect(store.composerDraftText == "/automation Typed since\nEvery morning")
        #expect(store.pickedCommands(onHome: false) == ["/automation"])
        #expect(store.composerAttachments.map(\.label) == ["@main.go"])
    }

    @Test("A message of chips only leaves the text empty")
    func onlyChips() {
        let file = ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go")
        let store = store(failed: AntigravitySessionStore.FailedSendSnapshot.filesOnlyPrompt([file]), attachments: [file], in: cascadeId)

        store.editFailedSend(for: cascadeId)

        #expect(store.composerDraftText.isEmpty)
        #expect(store.composerAttachments.count == 1)
    }

    @Test("A command that was picked since stays in front")
    func pickedSince() {
        let store = store(failed: "/automation Every morning", in: cascadeId)
        store.composerWorkflowCommand = "/browser"
        store.composerDraftText = "Typed since"

        store.editFailedSend(for: cascadeId)

        #expect(store.composerDraftText == "Typed since\n/automation Every morning")
        #expect(store.composerWorkflowCommand == "/browser")
        #expect(store.pickedCommands(onHome: false).isEmpty)
    }

    @Test("A file that was added again since is there once")
    func sameFile() {
        let file = ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go")
        let store = store(failed: "Look at this", attachments: [file], in: cascadeId)
        store.composerAttachments = [
            ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///Users/dev/sample/main.go"),
        ]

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
        #expect(store.composerDraftText == "/plan Typed before\nthe release")
    }

    @Test("The first message of a new conversation goes back to Home, with what was typed since")
    func newConversation() {
        let draftId = "cascade-new-1"
        let store = store(failed: "/plan the release", in: draftId)
        store.homeDraftText = "On Home"
        store.composerDraftText = "Typed since"

        store.editFailedSend(for: draftId)

        #expect(store.activeCascadeId.isEmpty)
        #expect(store.homeDraftText == "/plan On Home\nTyped since\nthe release")
        #expect(store.pickedCommands(onHome: true) == ["/plan"])
        #expect(store.composerDraftText.isEmpty)
    }

    @Test("Each box keeps its own picked commands, also while a waiting message is changed")
    func eachBoxKeepsItsOwn() throws {
        let store = store(failed: "Anything", in: cascadeId)
        let plan = try #require(SlashCommandItem.allCommands.first { $0.command == "/plan" })
        store.composerDraftText = store.pickCommand(plan, forDraft: "/pl", onHome: false) + "the release"
        #expect(store.boxText(of: store.composerDraftText, onHome: false).text == "the release")
        #expect(store.pickedCommands(onHome: true).isEmpty)

        store.queuedMessages = [QueuedMessageItem(id: "waiting-1", cascadeId: cascadeId, text: "/plan typed by hand")]
        store.beginEditingQueuedMessage(id: "waiting-1")
        #expect(store.pickedCommands(onHome: false).isEmpty)
        store.cancelEditingQueuedMessage()
        #expect(store.boxText(of: store.composerDraftText, onHome: false).picked == ["/plan"])
    }
}
