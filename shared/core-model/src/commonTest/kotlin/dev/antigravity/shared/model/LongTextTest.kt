package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.measureTime

class LongTextTest {

    @Test
    fun lineLimitMatchesGoldenRatioFormulaAcrossScreenHeights() {
        // iPhone SE (667pt): floor((667 * 0.382 - 20) / 21) = floor(11.18) = 11
        assertEquals(11, LongText.lineLimit(667.0, LongText.IOS_LINE_PITCH))
        // Android 800dp: floor((800 * 0.382 - 20) / 24) = floor(11.9) = 11
        assertEquals(11, LongText.lineLimit(800.0, LongText.ANDROID_LINE_PITCH))
        // iPhone 15/16 (852pt): floor((852 * 0.382 - 20) / 21) = floor(14.54) = 14
        assertEquals(14, LongText.lineLimit(852.0, LongText.IOS_LINE_PITCH))
        // Android 915dp: floor((915 * 0.382 - 20) / 24) = floor(13.73) = 13
        assertEquals(13, LongText.lineLimit(915.0, LongText.ANDROID_LINE_PITCH))
        // iPhone 16 Pro Max (956pt): floor((956 * 0.382 - 20) / 21) = floor(16.43) = 16
        assertEquals(16, LongText.lineLimit(956.0, LongText.IOS_LINE_PITCH))
        // iPad 11" (1194pt): floor((1194 * 0.382 - 20) / 21) = floor(20.76) = 20
        assertEquals(20, LongText.lineLimit(1194.0, LongText.IOS_LINE_PITCH))
        // Tiny viewport clamps to minLines = 8
        assertEquals(8, LongText.lineLimit(320.0, LongText.IOS_LINE_PITCH))
        assertEquals(8, LongText.lineLimit(0.0, LongText.ANDROID_LINE_PITCH))
    }

    @Test
    fun isLongRespectsLimitBoundariesAndColumnWidths() {
        val twentyLines = (1..20).joinToString("\n") { "line $it" }
        val twentyOneLines = (1..21).joinToString("\n") { "line $it" }
        assertFalse(LongText.isLong(twentyLines, columns = 36, limit = 20))
        assertTrue(LongText.isLong(twentyOneLines, columns = 36, limit = 20))

        // Leading and trailing blank lines are ignored
        val paddedTwentyLines = "\n\n   \n$twentyLines\n\n  \n"
        assertFalse(LongText.isLong(paddedTwentyLines, columns = 36, limit = 20))

        // Single line of 36 * limit ASCII vs 36 * limit + 1 ASCII
        val exactAscii = "a".repeat(36 * 20)
        val overAscii = "a".repeat(36 * 20 + 1)
        assertFalse(LongText.isLong(exactAscii, columns = 36, limit = 20))
        assertTrue(LongText.isLong(overAscii, columns = 36, limit = 20))

        // Single line of 18 * limit CJK vs 18 * limit + 1 CJK (2 columns per CJK char)
        val exactCjk = "汉".repeat(18 * 20)
        val overCjk = "汉".repeat(18 * 20 + 1)
        assertFalse(LongText.isLong(exactCjk, columns = 36, limit = 20))
        assertTrue(LongText.isLong(overCjk, columns = 36, limit = 20))

        // Emoji count as 2 columns each (18 emoji = 36 cols = 1 line)
        val exactEmoji = "🚀".repeat(18 * 14)
        val overEmoji = "🚀".repeat(18 * 14 + 1)
        assertFalse(LongText.isLong(exactEmoji, columns = 36, limit = 14))
        assertTrue(LongText.isLong(overEmoji, columns = 36, limit = 14))

        // Watch parameters: columns = 21, limit = 10
        val watchExact = (1..10).joinToString("\n") { "x".repeat(21) }
        val watchOver = (1..11).joinToString("\n") { "x".repeat(21) }
        assertFalse(LongText.isLong(watchExact, columns = 21, limit = 10))
        assertTrue(LongText.isLong(watchOver, columns = 21, limit = 10))
    }

    @Test
    fun isLongEarlyStopsOnOneMegabyteLogWithinFiveMilliseconds() {
        val line = "2026-12-22T10:00:00Z INFO worker=42 Synthetic log payload line for throughput check\n"
        val repeatCount = (1_048_576 / line.length) + 1
        val oneMb = line.repeat(repeatCount)
        assertTrue(oneMb.length >= 1_048_576)

        // Warm up JIT once, then measure
        assertTrue(LongText.isLong(oneMb, columns = 36, limit = 20))
        // The shortest of five: a single one also counts a moment in which something else used the machine.
        val elapsed = (1..5).minOf {
            measureTime { assertTrue(LongText.isLong(oneMb, columns = 36, limit = 20)) }
        }
        assertTrue(
            elapsed.inWholeMilliseconds < 5,
            "Expected 1 MB isLong check < 5 ms, took ${elapsed.inWholeMilliseconds} ms",
        )
    }

    @Test
    fun titleStripsMarkdownPrefixesFormattingLinksAndSkipsPunctuationOnlyLines() {
        assertEquals(
            "Title with bold",
            LongText.title("# Title with **bold**\nSecond line"),
        )
        assertEquals(
            "Release Guide for Build 42",
            LongText.title("---\n\n> - [Release Guide](https://example.com/guide) for `Build 42`"),
        )
        val overlong = "# " + "word ".repeat(40)
        val extracted = LongText.title(overlong)
        assertTrue(extracted.length <= LongText.MAX_TITLE_LENGTH)
        assertTrue(extracted.startsWith("word word"))
    }

    @Test
    fun sizeFormatsLinesAndWordsInEnglishAndChinese() {
        val log214 = (1..214).joinToString("\n") { "line $it" }
        val lineSize = LongText.size(log214)
        assertEquals(LongTextSize(214, LongTextSizeUnit.LINES), lineSize)
        assertEquals("214 lines", lineSize.formatted(isChinese = false))
        assertEquals("214 行", lineSize.formatted(isChinese = true))
        assertEquals("Text · 214 lines", lineSize.subtitle(isChinese = false))
        assertEquals("文本 · 214 行", lineSize.subtitle(isChinese = true))

        val prose = "hello world 你好世界"
        val wordSize = LongText.size(prose)
        assertEquals(LongTextSize(6, LongTextSizeUnit.WORDS), wordSize)
        assertEquals("6 words", wordSize.formatted(isChinese = false))
        assertEquals("6 字", wordSize.formatted(isChinese = true))

        assertEquals("1,240 words", LongTextSize(1240, LongTextSizeUnit.WORDS).formatted(isChinese = false))
        assertEquals("1,240 字", LongTextSize(1240, LongTextSizeUnit.WORDS).formatted(isChinese = true))
    }

    @Test
    fun layoutDistinguishesMarkdownMonoAndProse() {
        // YAML with single `#` comments and `-` list items is NOT Markdown -> MONO
        val yaml = buildString {
            appendLine("# Synthetic deployment config")
            for (i in 1..25) {
                appendLine("- service_$i: enabled")
            }
        }
        assertEquals(LongTextLayout.MONO, LongText.layout(yaml))

        // Markdown with >= 2 distinct signals (`##` heading + `**bold**`)
        val md = "## Overview\n\nThis has **bold** text and [a link](https://example.com)."
        assertEquals(LongTextLayout.MARKDOWN, LongText.layout(md))

        // Single-paragraph long prose (no line breaks, no Markdown signals) -> PROSE
        val prose = "This is a long continuous paragraph without line breaks. ".repeat(20)
        assertEquals(LongTextLayout.PROSE, LongText.layout(prose))
    }

    @Test
    fun splitHandlesStructuredItemsAndPlainPromptText() {
        val longA = (1..30).joinToString("\n") { "Synthetic log A line $it" }
        val longB = (1..30).joinToString("\n") { "Synthetic log B line $it" }

        // 1. One long item -> one card, no bubble
        val oneLong = LongText.split(
            promptText = longA,
            userInputItems = listOf(UserInputItem.text(longA)),
            limit = 14,
        )
        assertEquals(1, oneLong.cards.size)
        assertFalse(oneLong.hasBubbleContent)
        assertNull(oneLong.bubblePromptText)

        // 2. Long then short -> card + bubble with short text
        val longThenShort = LongText.split(
            promptText = "$longA\nPlease inspect",
            userInputItems = listOf(UserInputItem.text(longA), UserInputItem.text("Please inspect")),
            limit = 14,
        )
        assertEquals(1, longThenShort.cards.size)
        assertTrue(longThenShort.hasBubbleContent)
        assertEquals("Please inspect", longThenShort.bubblePromptText)

        // 3. `/plan` + long -> card + bubble with `/plan`
        val planPlusLong = LongText.split(
            promptText = "/plan\n$longA",
            userInputItems = listOf(
                UserInputItem.scope(ContextScopeKind.SLASH_COMMAND, "/plan"),
                UserInputItem.text(longA),
            ),
            limit = 14,
        )
        assertEquals(1, planPlusLong.cards.size)
        assertTrue(planPlusLong.hasBubbleContent)
        assertEquals("/plan", planPlusLong.bubblePromptText)

        // Also works without structured items
        val planPlain = LongText.split(promptText = "/plan\n$longA", limit = 14)
        assertEquals(1, planPlain.cards.size)
        assertEquals("/plan", planPlain.bubblePromptText)

        // 4. Two long items -> two cards in order, no bubble
        val twoLong = LongText.split(
            promptText = "$longA\n$longB",
            userInputItems = listOf(UserInputItem.text(longA), UserInputItem.text(longB)),
            limit = 14,
        )
        assertEquals(2, twoLong.cards.size)
        assertEquals("Synthetic log A line 1", twoLong.cards[0].title)
        assertEquals("Synthetic log B line 1", twoLong.cards[1].title)
        assertFalse(twoLong.hasBubbleContent)

        // 5. No items: short stays bubble, long becomes single card
        val shortPlain = LongText.split(promptText = "Short question", limit = 14)
        assertTrue(shortPlain.cards.isEmpty())
        assertEquals("Short question", shortPlain.bubblePromptText)

        val longPlain = LongText.split(promptText = longA, limit = 14)
        assertEquals(1, longPlain.cards.size)
        assertFalse(longPlain.hasBubbleContent)

        // 6. Dynamic limit propagates into card size and mono layout (e.g. 17-line log at limit = 14)
        val log17 = (1..17).joinToString("\n") { "2026-12-22 INFO worker step $it" }
        val split17 = LongText.split(promptText = log17, limit = 14)
        assertEquals(1, split17.cards.size)
        assertEquals(LongTextSize(17, LongTextSizeUnit.LINES), split17.cards[0].size)
        assertEquals(LongTextLayout.MONO, split17.cards[0].layout)

        // Single-line preview: typed words if present, else card title
        assertEquals(
            "Please inspect",
            LongText.singleLinePreview(
                promptText = "$longA\nPlease inspect",
                userInputItems = listOf(UserInputItem.text(longA), UserInputItem.text("Please inspect")),
                limit = 14,
            ),
        )
        assertEquals(
            "Synthetic log A line 1",
            LongText.singleLinePreview(promptText = longA, limit = 14),
        )
    }

    @Test
    fun extractLongPasteHandlesPositionsSelectionAndIgnoresManualTyping() {
        val longBlock = (1..25).joinToString("\n") { "Synthetic paste line $it" }

        // 1. Empty field -> paste long block
        val intoEmpty = LongText.extractLongPaste(
            previous = "",
            updated = longBlock,
            columns = 36,
            limit = 14,
        )
        assertTrue(intoEmpty != null)
        assertEquals(longBlock, intoEmpty.card.text)
        assertEquals("", intoEmpty.remainingText)
        assertEquals(0, intoEmpty.cursorOffset)
        assertEquals(LongTextSize(25, LongTextSizeUnit.LINES), intoEmpty.card.size)

        // 2. Text before paste
        val withBefore = LongText.extractLongPaste(
            previous = "Check this: ",
            updated = "Check this: $longBlock",
            columns = 36,
            limit = 14,
        )
        assertTrue(withBefore != null)
        assertEquals(longBlock, withBefore.card.text)
        assertEquals("Check this: ", withBefore.remainingText)
        assertEquals("Check this: ".length, withBefore.cursorOffset)

        // 3. Text after paste
        val withAfter = LongText.extractLongPaste(
            previous = " please explain",
            updated = "$longBlock please explain",
            columns = 36,
            limit = 14,
        )
        assertTrue(withAfter != null)
        assertEquals(longBlock, withAfter.card.text)
        assertEquals(" please explain", withAfter.remainingText)
        assertEquals(0, withAfter.cursorOffset)

        // 4. Both before and after
        val withBoth = LongText.extractLongPaste(
            previous = "Before  After",
            updated = "Before $longBlock After",
            columns = 36,
            limit = 14,
        )
        assertTrue(withBoth != null)
        assertEquals(longBlock, withBoth.card.text)
        assertEquals("Before  After", withBoth.remainingText)
        assertEquals("Before ".length, withBoth.cursorOffset)

        // 5. Replacing a selected span
        val replaced = LongText.extractLongPaste(
            previous = "Start [SELECTED] End",
            updated = "Start $longBlock End",
            columns = 36,
            limit = 14,
        )
        assertTrue(replaced != null)
        assertEquals(longBlock, replaced.card.text)
        assertEquals("Start  End", replaced.remainingText)
        assertEquals("Start ".length, replaced.cursorOffset)

        // 6. Typing the (limit + 1)-th newline or single character by hand NEVER triggers a card
        val atLimit = (1..14).joinToString("\n") { "line $it" }
        assertNull(
            LongText.extractLongPaste(
                previous = atLimit,
                updated = "$atLimit\n",
                columns = 36,
                limit = 14,
            ),
        )
        assertNull(
            LongText.extractLongPaste(
                previous = "$atLimit\n",
                updated = "$atLimit\nx",
                columns = 36,
                limit = 14,
            ),
        )

        // 7. Short multi-line paste below limit does NOT trigger a card
        val shortPaste = (1..5).joinToString("\n") { "short $it" }
        assertNull(
            LongText.extractLongPaste(
                previous = "",
                updated = shortPaste,
                columns = 36,
                limit = 14,
            ),
        )
    }

    @Test
    fun assemblePromptOrdersCardsBeforeTypedTextAndPreservesRawSlashText() {
        val cardA = (1..25).joinToString("\n") { "Card A line $it" }
        val cardB = "/plan\n" + (2..25).joinToString("\n") { "Card B line $it" }

        // Card + words
        val cardAndWords = LongText.assemblePrompt(
            typedText = "Summarize this",
            pastedTexts = listOf(cardA),
            limit = 14,
        )
        assertEquals("$cardA\n\nSummarize this", cardAndWords.fullPromptText)
        assertEquals(listOf("$cardA\n\n"), cardAndWords.pastedTextItems)
        assertEquals("Summarize this", cardAndWords.typedText)
        assertEquals(2, cardAndWords.orderedTextItems.size)
        assertEquals(UserInputItem.text("$cardA\n\n"), cardAndWords.orderedTextItems[0])
        assertEquals(UserInputItem.text("Summarize this"), cardAndWords.orderedTextItems[1])

        // Two cards, no typed text
        val twoCards = LongText.assemblePrompt(
            typedText = "",
            pastedTexts = listOf(cardA, cardB),
            limit = 14,
        )
        assertEquals("$cardA\n\n$cardB", twoCards.fullPromptText)
        assertEquals(listOf("$cardA\n\n", cardB), twoCards.pastedTextItems)
        assertEquals("", twoCards.typedText)
        assertEquals(2, twoCards.orderedTextItems.size)
        assertEquals(UserInputItem.text(cardB), twoCards.orderedTextItems[1])

        // Single card only
        val onlyCard = LongText.assemblePrompt(
            typedText = "   ",
            pastedTexts = listOf(cardA),
            limit = 14,
        )
        assertEquals(cardA, onlyCard.fullPromptText)
        assertEquals(listOf(cardA), onlyCard.pastedTextItems)
        assertEquals(1, onlyCard.orderedTextItems.size)
    }

    @Test
    fun pastedTextChipRoundTripsUtf8AndIsExcludedFromStepMediaAttachments() {
        val sample = "Synthetic Header — 中文 🚀\n" + (2..25).joinToString("\n") { "row $it" }
        val chip = ComposerAttachmentChip.pastedText(id = "pasted-1", text = sample)
        assertEquals(ComposerAttachmentChip.Kind.PASTED_TEXT, chip.kind)
        assertTrue(chip.isPastedText)
        assertEquals("text/plain", chip.mimeType)
        assertEquals(LongText.title(sample), chip.label)
        assertEquals(sample, chip.decodedPastedText())
        assertNull(StepMediaAttachment.fromComposerChip(chip))
    }
}
