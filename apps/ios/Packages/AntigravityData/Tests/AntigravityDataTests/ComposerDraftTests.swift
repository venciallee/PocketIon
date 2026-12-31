import AntigravityData
import Foundation
import Testing

/// Shared tests for `ComposerDraft` and ordered payload encoding, mirroring KMP `ComposerDraftTest`
/// and `OrderedDraftPayloadEncoderTest` 1:1.
struct ComposerDraftTests {
    private let skillItem = SlashCommandItem(
        command: "/api-review",
        title: "api-review",
        summary: "Check handlers against API rules",
        icon: .commandCustomSkill,
        category: .customSkill,
        definitionPath: "/Users/dev/.agents/skills/api-review/SKILL.md"
    )

    private var known: KnownCommands { KnownCommands([skillItem]) }
    private var planRef: ComposerNameRef { ComposerNameRef.fromCommandToken("/plan", known: known)! }
    private var skillRef: ComposerNameRef { ComposerNameRef.fromSlashCommand(skillItem) }
    private let bucketRef = ComposerNameRef(
        kind: .file,
        label: "bucket.go",
        address: "file:///repo/bucket.go",
        scopeKind: .file
    )
    private let storeRef = ComposerNameRef(
        kind: .file,
        label: "store.go",
        address: "file:///repo/store.go",
        scopeKind: .file
    )
    private var knownRefs: [String: ComposerNameRef] {
        ["@bucket.go": bucketRef, "@store.go": storeRef]
    }

    @Test func pickAtStartMiddleEndAndTwoInARow() {
        let startTrigger = ComposerDraft.plain("/pl").activeTrigger(atAttachmentCursor: 3)
        #expect(startTrigger == .slash(query: "pl", start: 0, endExclusive: 3))
        let pickedStart = ComposerDraft.plain("/pl").picking(planRef, replacingAttachmentRange: 0, endExclusive: 3)
        #expect(pickedStart.draft.parts == [.name(planRef), .text(" ")])
        #expect(pickedStart.cursor == 2)

        let secondTyping = ComposerDraft(parts: pickedStart.draft.parts + [.text("/api")])
        let secondTrigger = secondTyping.activeTrigger(atAttachmentCursor: 6)
        #expect(secondTrigger == .slash(query: "api", start: 2, endExclusive: 6))
        let twoInRow = secondTyping.picking(skillRef, replacingAttachmentRange: 2, endExclusive: 6)
        #expect(twoInRow.draft.parts == [.name(planRef), .text(" "), .name(skillRef), .text(" ")])
        #expect(twoInRow.draft.plainText == "/plan /api-review ")

        let midDraft = ComposerDraft.plain("Compare @buck with store.go")
        let midTrigger = midDraft.activeTrigger(atAttachmentCursor: 13)
        #expect(midTrigger == .mention(query: "buck", start: 8, endExclusive: 13))
        let pickedMid = midDraft.picking(bucketRef, replacingAttachmentRange: 8, endExclusive: 13)
        #expect(pickedMid.draft.parts == [.text("Compare "), .name(bucketRef), .text(" with store.go")])
        #expect(pickedMid.draft.plainText == "Compare @bucket.go with store.go")

        let endDraft = ComposerDraft.plain("Look at @st")
        let endTrigger = endDraft.activeTrigger(atAttachmentCursor: 11)
        #expect(endTrigger == .mention(query: "st", start: 8, endExclusive: 11))
        let pickedEnd = endDraft.picking(storeRef, replacingAttachmentRange: 8, endExclusive: 11)
        #expect(pickedEnd.draft.parts == [.text("Look at "), .name(storeRef), .text(" ")])
    }

    @Test func typedKnownNameCommitsOnSpaceAndUnknownStaysPlain() {
        let committed = ComposerDraft.plain("/plan ").committingTypedToken(atAttachmentCursor: 6, known: known)
        #expect(committed?.draft.parts == [.name(planRef), .text(" ")])

        let unknown = ComposerDraft.plain("/tmp ").committingTypedToken(atAttachmentCursor: 5, known: known)
        #expect(unknown == nil)
    }

    @Test func copyCutPasteAndRemoveRoundTrip() {
        let draft = ComposerDraft(parts: [
            .name(planRef),
            .text(" Compare "),
            .name(bucketRef),
            .text(" with "),
            .name(storeRef),
        ])
        let snap = draft.toAttachmentSnapshot()
        let copied = draft.copyText(forAttachmentRange: 0, endExclusive: (snap.text as NSString).length)
        #expect(copied == "/plan Compare @bucket.go with @store.go")

        let pasted = ComposerDraft.empty.pasting(
            copied,
            replacingAttachmentRange: 0,
            endExclusive: 0,
            known: known,
            knownRefs: knownRefs
        )
        #expect(pasted.draft == draft)

        let removed = draft.removingName(atAttachmentOffset: 0)
        #expect(removed.plainText == "Compare @bucket.go with @store.go")
    }

    @Test func insertFromSheetRespectsUntouchedVsCursor() {
        let base = ComposerDraft(parts: [.name(planRef), .text(" fix bug")])
        let withSkill = base.insertingFromSheet(skillRef, atAttachmentCursor: nil, wasTouched: false)
        #expect(withSkill.draft.parts == [.name(planRef), .text(" "), .name(skillRef), .text(" fix bug")])

        let withFile = withSkill.draft.insertingFromSheet(bucketRef, atAttachmentCursor: nil, wasTouched: false)
        #expect(withFile.draft.plainText == "/plan /api-review fix bug @bucket.go ")

        let touched = ComposerDraft.plain("fix bug").insertingFromSheet(bucketRef, atAttachmentCursor: 3, wasTouched: true)
        #expect(touched.draft.plainText == "fix @bucket.go bug")
    }

    @Test func jsonRoundTripAndLegacyMigration() throws {
        let draft = ComposerDraft(parts: [
            .name(planRef),
            .text(" Compare "),
            .name(bucketRef),
            .text(" with "),
            .name(storeRef),
        ])
        let data = try JSONEncoder().encode(draft)
        let decoded = try JSONDecoder().decode(ComposerDraft.self, from: data)
        #expect(decoded == draft)

        let mentionChip = ComposerAttachmentChip(
            id: "m1",
            kind: .fileMention,
            label: "@bucket.go",
            targetUri: "file:///repo/bucket.go"
        )
        let photoChip = ComposerAttachmentChip(
            id: "p1",
            kind: .imageScreenshot,
            label: "photo.jpg",
            targetUri: "attachment://photo/p1/photo.jpg",
            inlineBase64Data: "AAAA"
        )
        let (migrated, above) = ComposerDraft.fromLegacy(
            text: "/plan fix the bug",
            legacyAttachments: [mentionChip, photoChip],
            known: known
        )
        #expect(migrated.parts == [
            .name(planRef),
            .text(" fix the bug "),
            .name(bucketRef),
            .text(" "),
        ])
        #expect(above == [photoChip])
        #expect(mentionChip.isInlineName)
        #expect(!photoChip.isInlineName)
    }

    @Test func compareAWithBThenXEmitsExactOrderAndParserParity() {
        let fileA = ComposerNameRef(kind: .file, label: "a", address: "file:///repo/a", scopeKind: .file)
        let fileB = ComposerNameRef(kind: .file, label: "b", address: "file:///repo/b", scopeKind: .file)
        let cmdX = ComposerNameRef(kind: .slashCommand, label: "/x", address: "x", scopeKind: .slashCommand)
        let xItem = SlashCommandItem(
            command: "/x",
            title: "x",
            summary: "Run x",
            icon: .commandWorkflow,
            category: .appAndCLI,
            wireName: "x"
        )
        let draft = ComposerDraft(parts: [
            .text("Compare "),
            .name(fileA),
            .text(" with "),
            .name(fileB),
            .text(", then "),
            .name(cmdX),
        ])
        let photo = ComposerAttachmentChip(
            id: "img-1",
            kind: .imageScreenshot,
            label: "photo.jpg",
            targetUri: "attachment://photo/img-1/photo.jpg",
            mimeType: "image/jpeg",
            inlineBase64Data: "AAAA"
        )

        let encoded = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: draft.plainText,
            attachments: [photo],
            knownSlashCommands: [xItem],
            draftParts: draft.parts
        )
        #expect(encoded.items.count == 6)
        #expect(encoded.items[0].objectValue?["text"]?.stringValue == "Compare ")
        #expect(encoded.items[1].objectValue?["item"]?.objectValue?["file"]?.objectValue?["absoluteUri"]?.stringValue == "file:///repo/a")
        #expect(encoded.items[2].objectValue?["text"]?.stringValue == " with ")
        #expect(encoded.items[3].objectValue?["item"]?.objectValue?["file"]?.objectValue?["absoluteUri"]?.stringValue == "file:///repo/b")
        #expect(encoded.items[4].objectValue?["text"]?.stringValue == ", then ")
        #expect(encoded.items[5].objectValue?["item"]?.objectValue?["slashCommand"]?.objectValue?["info"]?.objectValue?["name"]?.stringValue == "x")
        #expect(encoded.mediaItems.count == 1)

        // UserPromptCapsuleParser parity
        let parsed = UserPromptCapsuleParser.parse(
            promptText: draft.plainText,
            userInputItems: draft.toUserInputItems(),
            known: known
        )
        let labels = parsed.segments.compactMap { seg -> String? in
            if case .capsule(let c) = seg { return c.label }
            return nil
        }
        #expect(labels == ["a", "b", "/x"])
    }

    @Test func activeTriggerFastPathHandlesCjkAndInlineNames() {
        let plainCjk = ComposerDraft.plain("现在输入很流畅")
        #expect(plainCjk.activeTrigger(atAttachmentCursor: (plainCjk.plainText as NSString).length) == nil)
        #expect(ComposerDraft.empty.activeTrigger(atAttachmentCursor: 0) == nil)

        let cjkMention = ComposerDraft.plain("看看 @buck")
        let trigger = cjkMention.activeTrigger(atAttachmentCursor: (cjkMention.plainText as NSString).length)
        #expect(trigger == .mention(query: "buck", start: 3, endExclusive: 8))

        let withChipNoTrigger = ComposerDraft(parts: [.name(planRef), .text(" 现在继续输入")])
        let chipSnap = withChipNoTrigger.toAttachmentSnapshot()
        #expect(withChipNoTrigger.activeTrigger(atAttachmentCursor: (chipSnap.text as NSString).length) == nil)

        let withChipTrigger = ComposerDraft(parts: [.name(planRef), .text(" /rev")])
        let chipTriggerSnap = withChipTrigger.toAttachmentSnapshot()
        #expect(
            withChipTrigger.activeTrigger(atAttachmentCursor: (chipTriggerSnap.text as NSString).length)
                == .slash(query: "rev", start: 2, endExclusive: 6)
        )
    }
}
