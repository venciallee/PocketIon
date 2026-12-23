package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/**
 * Blocks and inline styles nest eight deep. Below that their marks go and their content stays, so no reply can use up the
 * stack. Same cases as `MarkdownNestingLimitTests.swift`, without the tags this parser leaves as text.
 */
class MarkdownNestingLimitTest {

    private fun outline(markdown: String): List<String> = AntigravityMarkdownParser.parse(markdown).map(::line)

    /** A block without its id, short enough to compare. */
    private fun line(block: MarkdownBlock): String = when (block) {
        is MarkdownBlock.Paragraph -> "p ${words(block.inlines)}"
        is MarkdownBlock.CodeBlock -> "code[${block.language.orEmpty()}] ${block.code}"
        is MarkdownBlock.ListItem -> "${block.indentLevel} - ${words(block.inlines)}"
        is MarkdownBlock.Blockquote -> "${block.alert?.name ?: "quote"}(${lines(block.blocks)})"
        is MarkdownBlock.Details -> "fold ${words(block.summary)} (${lines(block.blocks)})"
        is MarkdownBlock.Carousel -> "slides(${block.slides.joinToString(" | ", transform = ::lines)})"
        else -> "other"
    }

    private fun lines(blocks: List<MarkdownBlock>): String = blocks.joinToString("; ", transform = ::line)

    private fun words(nodes: List<MarkdownInline>): String = nodes.joinToString("") { node ->
        when (node) {
            is MarkdownInline.Strong -> "b(${words(node.children)})"
            is MarkdownInline.Emphasis -> "i(${words(node.children)})"
            is MarkdownInline.Strikethrough -> "s(${words(node.children)})"
            is MarkdownInline.Link -> "a(${words(node.label)})"
            else -> node.plainText
        }
    }

    private fun nested(name: String, content: String) = "$name(".repeat(8) + content + ")".repeat(8)

    @Test
    fun ordinaryNestingKeepsEveryLevel() {
        assertEquals(listOf("quote(p a; quote(p b))"), outline("> a\n> > b"))
        assertEquals(listOf("quote(p a; quote(p b; quote(p c; quote(0 - d))))"), outline("> a\n>> b\n>>> c\n>>>> - d"))
        assertEquals(listOf("NOTE(p a; quote(p b))"), outline("> [!NOTE]\n> a\n> > b"))
        assertEquals(listOf("fold A (quote(p b))"), outline("<details><summary>A</summary>\n\n> b\n\n</details>"))
        assertEquals(listOf("slides(quote(p a) | p b)"), outline("````carousel\n> a\n<!-- slide -->\nb\n````"))
        assertEquals(listOf("p b(a i(b s(c a(d))))"), outline("**a _b ~~c [d](u)~~_**"))
    }

    @Test
    fun theDeepestLevelIsStillThere() {
        assertEquals(listOf(nested("quote", "p deep")), outline(">".repeat(8) + " deep"))
        assertEquals(listOf("p " + nested("a", "deep")), outline("[".repeat(8) + "deep" + "](u)".repeat(8)))
    }

    @Test
    fun belowItTheMarksGoAndTheContentStays() {
        assertEquals(listOf(nested("quote", "p deep")), outline(">".repeat(9) + " deep"))
        assertEquals(listOf(nested("quote", "p a\nb")), outline("> ".repeat(9) + "a\n" + ">".repeat(12) + " b"))
        assertEquals(
            listOf(nested("quote", "p S; p a; 0 - b; code[html] <details>x")),
            outline(
                listOf("<details><summary>S</summary>a", "- b", "```html", "<details>x", "```", "</details>")
                    .joinToString("\n") { ">".repeat(8) + it },
            ),
        )
        assertEquals(listOf("p " + nested("a", "deep") + " x"), outline("[".repeat(12) + "deep" + "](u)".repeat(12) + " x"))
        assertEquals(
            listOf("p " + nested("a", "a b c d")),
            outline("[".repeat(8) + "**a** *b* ~~c~~ `d`" + "](u)".repeat(8)),
        )
    }

    @Test
    fun thousandsOfLevelsKeepTheirText() {
        val count = 20_000
        assertEquals(listOf(nested("quote", "p deep")), outline(">".repeat(count) + " deep"))
        assertEquals(listOf(nested("fold Details ", "p deep")), outline("<details>\n".repeat(count) + "deep"))
        assertEquals(listOf("p " + nested("a", "deep")), outline("[".repeat(5_000) + "deep" + "](u)".repeat(5_000)))
    }

    /** A reply that streams passes through `<details`. Its inside was itself, without end. */
    @Test
    fun aTagWithoutItsBracketIsText() {
        assertEquals(listOf("p a", "p <details"), outline("a\n\n<details"))
        assertEquals(listOf("p a", "p <details open"), outline("a\n\n<details open"))
        assertEquals(listOf("fold Details (p b)"), outline("<details\n  open>\nb\n</details>"))
    }

    @Test
    fun cardsInATextKeepTheirOrder() {
        val open = "<agent-embed src=\"a\">"
        val closed = "$open x </AGENT-embed>"
        val short = "<agent-embed src=\"a\"/>"
        assertEquals(listOf("p a", "other", "p b", "other", "p c", "other", "p d"), outline("a $short b $closed c $open d"))
        assertEquals(listOf("p a", "other", "p b"), outline("a $open $short $closed b"))
    }

    @Test
    fun manyCardsInATextStayLinear() {
        for (card in listOf("<agent-embed src=\"a\"/>", "<agent-embed src=\"a\">", "<agent-embed src=\"a\"></agent-embed>")) {
            fun time(count: Int): Duration {
                val markdown = "text " + card.repeat(count)
                return measureTime { assertEquals(count + 1, AntigravityMarkdownParser.parse(markdown).size) }
            }
            time(2_000)
            val small = time(2_000)
            val large = time(8_000)
            // Four times the text: about four times the time. Sixteen would be quadratic.
            assertTrue(large < maxOf(small, 5.milliseconds) * 10, "$card: $small, then $large")
        }
    }
}
