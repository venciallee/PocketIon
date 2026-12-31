package dev.antigravity.shared.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Shared tests for [ComposerDraft] and [ComposerNameRef], mirrored 1:1 by Swift `ComposerDraftTests`.
 */
class ComposerDraftTest {
    private val skillItem = SlashCommandItem(
        command = "/api-review",
        title = "api-review",
        summary = "Check handlers against API rules",
        icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
        category = SlashCommandCategory.CUSTOM_SKILL,
        definitionPath = "/Users/dev/.agents/skills/api-review/SKILL.md",
    )
    private val known = KnownCommands.of(listOf(skillItem))
    private val planRef = ComposerNameRef.fromCommandToken("/plan", known)!!
    private val skillRef = ComposerNameRef.fromSlashCommand(skillItem)
    private val bucketRef = ComposerNameRef(
        kind = PromptCapsuleKind.FILE,
        label = "bucket.go",
        address = "file:///repo/bucket.go",
        scopeKind = ContextScopeKind.FILE,
    )
    private val storeRef = ComposerNameRef(
        kind = PromptCapsuleKind.FILE,
        label = "store.go",
        address = "file:///repo/store.go",
        scopeKind = ContextScopeKind.FILE,
    )
    private val knownRefs = mapOf(
        "@bucket.go" to bucketRef,
        "@store.go" to storeRef,
    )

    @Test
    fun pickAtStartMiddleEndAndTwoInARow() {
        // Start
        val startTrigger = ComposerDraft.plain("/pl").activeTriggerAtAttachmentCursor(3)
        assertEquals(ActiveComposerTrigger.Slash("pl", 0, 3), startTrigger)
        val pickedStart = ComposerDraft.plain("/pl").pickingAtAttachmentRange(0, 3, planRef)
        assertEquals(listOf(ComposerDraftPart.Name(planRef), ComposerDraftPart.Text(" ")), pickedStart.draft.parts)
        assertEquals(2, pickedStart.cursor)

        // Two in a row
        val secondTyping = ComposerDraft.of(pickedStart.draft.parts + ComposerDraftPart.Text("/api"))
        val secondTrigger = secondTyping.activeTriggerAtAttachmentCursor(6)
        assertEquals(ActiveComposerTrigger.Slash("api", 2, 6), secondTrigger)
        val twoInRow = secondTyping.pickingAtAttachmentRange(2, 6, skillRef)
        assertEquals(
            listOf(
                ComposerDraftPart.Name(planRef),
                ComposerDraftPart.Text(" "),
                ComposerDraftPart.Name(skillRef),
                ComposerDraftPart.Text(" "),
            ),
            twoInRow.draft.parts,
        )
        assertEquals("/plan /api-review ", twoInRow.draft.plainText)

        // Middle of a sentence
        val midDraft = ComposerDraft.plain("Compare @buck with store.go")
        val midTrigger = midDraft.activeTriggerAtAttachmentCursor(13)
        assertEquals(ActiveComposerTrigger.Mention("buck", 8, 13), midTrigger)
        val pickedMid = midDraft.pickingAtAttachmentRange(8, 13, bucketRef)
        assertEquals(
            listOf(
                ComposerDraftPart.Text("Compare "),
                ComposerDraftPart.Name(bucketRef),
                ComposerDraftPart.Text(" with store.go"),
            ),
            pickedMid.draft.parts,
        )
        assertEquals("Compare @bucket.go with store.go", pickedMid.draft.plainText)

        // End of a sentence
        val endDraft = ComposerDraft.plain("Look at @st")
        val endTrigger = endDraft.activeTriggerAtAttachmentCursor(11)
        assertEquals(ActiveComposerTrigger.Mention("st", 8, 11), endTrigger)
        val pickedEnd = endDraft.pickingAtAttachmentRange(8, 11, storeRef)
        assertEquals(
            listOf(
                ComposerDraftPart.Text("Look at "),
                ComposerDraftPart.Name(storeRef),
                ComposerDraftPart.Text(" "),
            ),
            pickedEnd.draft.parts,
        )
    }

    @Test
    fun backspaceRemovesWholeNameAndInlineEditSnapsSelection() {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Text("Compare "),
                ComposerDraftPart.Name(bucketRef),
                ComposerDraftPart.Text(" now"),
            ),
        )
        val snap = draft.toInlineTextSnapshot()
        assertEquals("Compare bucket.go now", snap.text)
        assertEquals(listOf(AnchoredComposerName(8, 17, bucketRef)), snap.spans)

        // Backspace right behind "bucket.go" (deletes 'o' at index 16) takes all of it once
        val afterBackspace = ComposerDraft.applyInlineEdit(
            previous = snap,
            previousSelectionStart = 17,
            previousSelectionEnd = 17,
            nextText = "Compare bucket.g now",
            nextSelectionStart = 16,
            nextSelectionEnd = 16,
            isComposing = false,
            known = known,
            knownRefs = knownRefs,
        )
        assertEquals(ComposerDraft.plain("Compare  now"), afterBackspace.draft)
        assertEquals(8, afterBackspace.selectionStart)
        assertTrue(afterBackspace.snapshot.spans.isEmpty())

        // Tap inside "bucket.go" selects all of it
        val tapped = ComposerDraft.applyInlineEdit(
            previous = snap,
            previousSelectionStart = 0,
            previousSelectionEnd = 0,
            nextText = snap.text,
            nextSelectionStart = 12,
            nextSelectionEnd = 12,
            isComposing = false,
            known = known,
        )
        assertEquals(8, tapped.selectionStart)
        assertEquals(17, tapped.selectionEnd)

        // Cursor moving left from right edge jumps over the name
        val movedLeft = ComposerDraft.applyInlineEdit(
            previous = snap,
            previousSelectionStart = 17,
            previousSelectionEnd = 17,
            nextText = snap.text,
            nextSelectionStart = 16,
            nextSelectionEnd = 16,
            isComposing = false,
            known = known,
        )
        assertEquals(8, movedLeft.selectionStart)
        assertEquals(8, movedLeft.selectionEnd)

        // Partial selection expands to cover the whole name
        val expandedSel = ComposerDraft.applyInlineEdit(
            previous = snap,
            previousSelectionStart = 0,
            previousSelectionEnd = 0,
            nextText = snap.text,
            nextSelectionStart = 4,
            nextSelectionEnd = 12,
            isComposing = false,
            known = known,
        )
        assertEquals(4, expandedSel.selectionStart)
        assertEquals(17, expandedSel.selectionEnd)
    }

    @Test
    fun typedKnownNameCommitsOnSpaceUnknownStaysPlainAndComposingDoesNothing() {
        val beforeSpace = ComposerDraft.plain("/plan").toInlineTextSnapshot()
        val committed = ComposerDraft.applyInlineEdit(
            previous = beforeSpace,
            previousSelectionStart = 5,
            previousSelectionEnd = 5,
            nextText = "/plan ",
            nextSelectionStart = 6,
            nextSelectionEnd = 6,
            isComposing = false,
            known = known,
        )
        assertEquals(listOf(ComposerDraftPart.Name(planRef), ComposerDraftPart.Text(" ")), committed.draft.parts)

        // Unknown command stays plain text
        val unknownBefore = ComposerDraft.plain("/tmp").toInlineTextSnapshot()
        val unknownAfter = ComposerDraft.applyInlineEdit(
            previous = unknownBefore,
            previousSelectionStart = 4,
            previousSelectionEnd = 4,
            nextText = "/tmp ",
            nextSelectionStart = 5,
            nextSelectionEnd = 5,
            isComposing = false,
            known = known,
        )
        assertEquals(ComposerDraft.plain("/tmp "), unknownAfter.draft)
        assertFalse(unknownAfter.draft.hasNames)

        // While composing Pinyin/Chinese IME, nothing turns into a name
        val composing = ComposerDraft.applyInlineEdit(
            previous = beforeSpace,
            previousSelectionStart = 5,
            previousSelectionEnd = 5,
            nextText = "/plan ",
            nextSelectionStart = 6,
            nextSelectionEnd = 6,
            isComposing = true,
            known = known,
        )
        assertFalse(composing.draft.hasNames)
    }

    @Test
    fun copyCutAndPasteRoundTripKnownNames() {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Name(planRef),
                ComposerDraftPart.Text(" Compare "),
                ComposerDraftPart.Name(bucketRef),
                ComposerDraftPart.Text(" with "),
                ComposerDraftPart.Name(storeRef),
            ),
        )
        val snap = draft.toAttachmentSnapshot()
        val copied = draft.copyTextForAttachmentRange(0, snap.text.length)
        assertEquals("/plan Compare @bucket.go with @store.go", copied)

        val inlineSnap = draft.toInlineTextSnapshot()
        assertEquals(copied, ComposerDraft.copyTextInInlineText(inlineSnap, 0, inlineSnap.text.length))

        val pasted = ComposerDraft.EMPTY.pastingAtAttachmentRange(
            pastedText = copied,
            start = 0,
            endExclusive = 0,
            known = known,
            knownRefs = knownRefs,
        )
        assertEquals(draft, pasted.draft)
    }

    @Test
    fun insertFromSheetRespectsUntouchedVsCursor() {
        // Untouched box: command goes in front, behind existing commands; file goes at end
        val base = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Name(planRef),
                ComposerDraftPart.Text(" fix bug"),
            ),
        )
        val withSkill = base.insertingFromSheetAtAttachmentCursor(skillRef, cursor = null, wasTouched = false)
        assertEquals(
            listOf(
                ComposerDraftPart.Name(planRef),
                ComposerDraftPart.Text(" "),
                ComposerDraftPart.Name(skillRef),
                ComposerDraftPart.Text(" fix bug"),
            ),
            withSkill.draft.parts,
        )
        val withFile = withSkill.draft.insertingFromSheetAtAttachmentCursor(bucketRef, cursor = null, wasTouched = false)
        assertEquals("/plan /api-review fix bug @bucket.go ", withFile.draft.plainText)

        // Touched box: inserts right at cursor
        val touched = ComposerDraft.plain("fix bug").insertingFromSheetAtAttachmentCursor(bucketRef, cursor = 3, wasTouched = true)
        assertEquals("fix @bucket.go bug", touched.draft.plainText)
    }

    @Test
    fun draftJsonRoundTripAndLegacyMigration() {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Name(planRef),
                ComposerDraftPart.Text(" Compare "),
                ComposerDraftPart.Name(bucketRef),
                ComposerDraftPart.Text(" with "),
                ComposerDraftPart.Name(storeRef),
            ),
        )
        val encoded = Json.encodeToString(draft)
        val decoded = Json.decodeFromString<ComposerDraft>(encoded)
        assertEquals(draft, decoded)

        // Legacy saved draft: commands at start become names, mention chips go to end, photos stay above
        val mentionChip = ComposerAttachmentChip(
            id = "m1",
            kind = ComposerAttachmentChip.Kind.FILE_MENTION,
            label = "@bucket.go",
            targetUri = "file:///repo/bucket.go",
        )
        val photoChip = ComposerAttachmentChip(
            id = "p1",
            kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo.jpg",
            targetUri = "attachment://photo/p1/photo.jpg",
            inlinePayload = "AAAA",
        )
        val (migrated, above) = ComposerDraft.fromLegacy(
            text = "/plan fix the bug",
            legacyAttachments = listOf(mentionChip, photoChip),
            known = known,
        )
        assertEquals(
            listOf(
                ComposerDraftPart.Name(planRef),
                ComposerDraftPart.Text(" fix the bug "),
                ComposerDraftPart.Name(bucketRef),
                ComposerDraftPart.Text(" "),
            ),
            migrated.parts,
        )
        assertEquals(listOf(photoChip), above)
        assertFalse(photoChip.isInlineName)
        assertTrue(mentionChip.isInlineName)
    }

    @Test
    fun userPromptCapsuleParserMatchesDraftOrder() {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Text("Compare "),
                ComposerDraftPart.Name(bucketRef),
                ComposerDraftPart.Text(" with "),
                ComposerDraftPart.Name(storeRef),
                ComposerDraftPart.Text(", then "),
                ComposerDraftPart.Name(skillRef),
            ),
        )
        val items = draft.toUserInputItems()
        val parsed = UserPromptCapsuleParser.parse(
            promptText = draft.plainText,
            userInputItems = items,
            known = known,
        )
        val capsuleLabels = parsed.segments
            .filterIsInstance<UserPromptInlineSegment.Capsule>()
            .map { it.capsule.label }
        assertEquals(listOf("bucket.go", "store.go", "api-review"), capsuleLabels)
        assertEquals(draft.toParsedUserPrompt().segments.size, parsed.segments.size)
        assertNotNull(draft.accessibilityText(AppLanguage.ENGLISH).takeIf { it.contains("bucket.go, file") })
        assertNull(ComposerNameRef.fromCommandToken("   ", known))
    }

    @Test
    fun plainTextFastPathAndCjkTriggersStayExact() {
        // Plain text without '/' or '@' short-circuits cleanly
        val cjkSnap = ComposerDraft.plain("现在输入很流畅").toInlineTextSnapshot()
        assertNull(ComposerDraft.activeTriggerInInlineText(cjkSnap, cursor = cjkSnap.text.length))

        // IME composition preserves raw text and cursor without turning into names
        val imeRes = ComposerDraft.applyInlineEdit(
            previous = ComposerDraft.plain("你好").toInlineTextSnapshot(),
            previousSelectionStart = 2,
            previousSelectionEnd = 2,
            nextText = "你好/plan ",
            nextSelectionStart = 8,
            nextSelectionEnd = 8,
            isComposing = true,
            known = known,
        )
        assertFalse(imeRes.draft.hasNames)
        assertEquals("你好/plan ", imeRes.draft.plainText)
        assertEquals(8, imeRes.selectionEnd)

        // Single-char non-delimiter typing & backspace fast path
        val typed = ComposerDraft.applyInlineEdit(
            previous = ComposerDraft.plain("hello").toInlineTextSnapshot(),
            previousSelectionStart = 5,
            previousSelectionEnd = 5,
            nextText = "hello!",
            nextSelectionStart = 6,
            nextSelectionEnd = 6,
            isComposing = false,
            known = known,
        )
        assertEquals("hello!", typed.draft.plainText)
        assertEquals(6, typed.selectionEnd)

        val deleted = ComposerDraft.applyInlineEdit(
            previous = typed.snapshot,
            previousSelectionStart = 6,
            previousSelectionEnd = 6,
            nextText = "hello",
            nextSelectionStart = 5,
            nextSelectionEnd = 5,
            isComposing = false,
            known = known,
        )
        assertEquals("hello", deleted.draft.plainText)
        assertEquals(5, deleted.selectionEnd)

        // Trigger detection still works after CJK text and spaces
        val triggerSnap = ComposerDraft.plain("看看 @buck").toInlineTextSnapshot()
        val trigger = ComposerDraft.activeTriggerInInlineText(triggerSnap, cursor = triggerSnap.text.length)
        assertEquals(ActiveComposerTrigger.Mention("buck", start = 3, endExclusive = 8), trigger)
    }
}
