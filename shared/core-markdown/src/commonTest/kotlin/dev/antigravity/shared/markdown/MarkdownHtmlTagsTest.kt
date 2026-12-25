package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * HTML in a reply: a known tag looks like its Markdown twin, an unknown tag stays text.
 * Same behaviours as `MarkdownHTMLTagsTests.swift`.
 */
class MarkdownHtmlTagsTest {
    private fun parse(text: String): List<MarkdownBlock> = AntigravityMarkdownParser.parse(text)

    private fun inlines(text: String): List<MarkdownInline> = assertIs<MarkdownBlock.Paragraph>(parse(text).single()).inlines

    private fun text(value: String) = MarkdownInline.Text(value)

    /** The shape of a document in one line per block, so a case reads at a glance. */
    private fun outline(blocks: List<MarkdownBlock>): List<String> = blocks.map { block ->
        fun List<MarkdownInline>.plain() = joinToString("") { it.plainText }.replace("\n", "⏎")
        when (block) {
            is MarkdownBlock.Paragraph -> "p:" + block.inlines.plain()
            is MarkdownBlock.Heading -> "h${block.level}:" + block.inlines.plain()
            is MarkdownBlock.ListItem -> {
                val marker = when (val m = block.marker) {
                    is MarkdownListMarker.Ordered -> "${m.number}."
                    is MarkdownListMarker.Task -> if (m.checked) "[x]" else "[ ]"
                    MarkdownListMarker.Bullet -> "•"
                }
                "li${block.indentLevel}$marker" + block.inlines.plain()
            }
            is MarkdownBlock.Blockquote -> "quote(${block.alert?.tag ?: "-"}):" + outline(block.blocks)
            is MarkdownBlock.Details -> "details(${block.summary.plain()},${block.isOpenByDefault}):" + outline(block.blocks)
            is MarkdownBlock.CodeBlock -> "code(${block.language}):" + block.code.replace("\n", "⏎")
            is MarkdownBlock.Table -> "table:" + (listOf(block.headers) + block.rows).joinToString("/") { row -> row.joinToString("|") { it.plain() } }
            is MarkdownBlock.Image -> "img:${block.src}(${block.title ?: block.alt})"
            is MarkdownBlock.ThematicBreak -> "hr"
            else -> block::class.simpleName.orEmpty()
        }
    }

    private fun outline(text: String): List<String> = outline(parse(text))

    @Test
    fun tagsInASentenceLookLikeTheirMarkdown() {
        assertEquals(inlines("**a** *b* ~~c~~ `d`"), inlines("<b>a</b> <i>b</i> <s>c</s> <code>d</code>"))
        assertEquals(inlines("**a** *b* ~~c~~ `d`"), inlines("<strong>a</strong> <em>b</em> <del>c</del> <samp>d</samp>"))
        assertEquals(inlines("*a* *b*"), inlines("<cite>a</cite> <var>b</var>"))
        assertEquals(
            listOf(
                MarkdownInline.Underline(listOf(text("a"))), text(" "), MarkdownInline.Highlight(listOf(text("b"))), text(" "),
                MarkdownInline.KeyboardKey("⌘"), text(" x"), MarkdownInline.Superscript("2"), text(" H"),
                MarkdownInline.SubscriptText("2"), text("O"),
            ),
            inlines("<u>a</u> <mark>b</mark> <kbd>⌘</kbd> x<sup>2</sup> H<sub>2</sub>O"),
        )
        assertEquals(inlines("[a **b**](https://example.com)"), inlines("<a href=\"https://example.com\">a <b>b</b></a>"))
        assertEquals(inlines("[a](/docs)"), inlines("<A HREF='/docs'>a</A>"))
        assertEquals(inlines("[a](/docs)"), inlines("<a href=/docs>a</a>"))
        assertEquals(listOf<MarkdownInline>(text("a")), inlines("<a name=\"top\">a</a>"))
    }

    @Test
    fun nestedTagsOfOneNameNest() {
        assertEquals(
            listOf(MarkdownInline.Strong(listOf(text("a "), MarkdownInline.Strong(listOf(text("b"))), text(" c"))), text(" d")),
            inlines("<b>a <b>b</b> c</b> d"),
        )
    }

    @Test
    fun wrappersGoAndTheirContentStays() {
        assertEquals("a b c", inlines("<span style=\"color:red\">a</span> <small>b</small> <abbr title=\"x\">c</abbr>").joinToString("") { it.plainText })
        assertEquals(listOf("p:a", "p:b", "p:c"), outline("<div>a</div><section>b</section>\n<footer>c</footer>"))
        assertEquals(listOf("h1:Title", "p:text"), outline("<div align=\"center\">\n\n# Title\n\ntext\n</div>"))
    }

    @Test
    fun aBreakIsOneBreak() {
        assertEquals(listOf(text("a"), MarkdownInline.SoftBreak, text("b"), MarkdownInline.SoftBreak, text("c")), inlines("a<br>b<br/>\nc"))
        assertEquals(listOf("p:ab"), outline("a<wbr>b"))
    }

    @Test
    fun unknownTagsStayText() {
        for (sample in listOf(
            "Array<String> and Map<K, V>", "<Foo>", "</Foo>", "<my-widget a=\"b\">x</my-widget>", "a < b and c > d",
            "if a<b and c>d", "if (a<b && c>d)", "x <- y", "Promise<Result<Row>>",
        )) {
            assertEquals(sample, inlines(sample).joinToString("") { it.plainText }, sample)
        }
    }

    @Test
    fun codeIsNeverRead() {
        assertEquals(listOf(text("use "), MarkdownInline.Code("<b>x</b>"), text(" here")), inlines("use `<b>x</b>` here"))
        assertEquals(listOf("p:use <div> here"), outline("use `<div>` here"))
        assertEquals(listOf("code(html):<p>a</p>⏎<table>"), outline("```html\n<p>a</p>\n<table>\n```"))
        assertEquals(listOf(MarkdownInline.Code("a <b>x</b>")), inlines("<code>a &lt;b&gt;x&lt;/b&gt;</code>"))
        assertEquals(listOf(MarkdownInline.Code("**a**")), inlines("<code>**a**</code>"))
    }

    @Test
    fun paragraphs() {
        assertEquals(listOf("p:a", "p:b"), outline("<p>a</p><p>b</p>"))
        assertEquals(listOf("p:a b", "p:c"), outline("<p class=\"x\">\na\nb\n</p>\nc"))
        assertEquals(listOf("p:- not a list"), outline("<p>- not a list</p>"))
        assertEquals(listOf("p:before", "p:in", "p:after"), outline("before <p>in</p> after"))
    }

    @Test
    fun headingsOneToSix() {
        assertEquals((1..6).map { "h$it:T$it" }, outline((1..6).joinToString("") { "<h$it>T$it</h$it>" }))
        assertEquals(listOf("h2:Long title", "p:text"), outline("<h2 id=\"x\">\n  Long\n  title\n</h2>\ntext"))
        assertEquals(listOf("h2:Open", "p:text"), outline("<h2>Open\n\ntext"))
    }

    @Test
    fun listsNestAndCount() {
        assertEquals(
            listOf("li0•a", "li1•a1", "li1•a2", "li0•b"),
            outline("<ul><li>a<ul><li>a1</li><li>a2</li></ul></li><li>b</li></ul>"),
        )
        assertEquals(
            listOf("li0•a", "li1•a1", "li0•b", "p:after"),
            outline("<ul>\n  <li>a\n    <ul>\n      <li>a1</li>\n    </ul>\n  </li>\n\n  <li><p>b</p></li>\n</ul>\nafter"),
        )
        assertEquals(listOf("li0" + "3.a", "li1" + "1.x", "li0" + "4.b"), outline("<ol start=\"3\"><li>a<ol><li>x</ol><li>b</ol>"))
        assertEquals(listOf("li0•a b"), outline("<ul><li>a\nb</li></ul>"))
        assertEquals(listOf("li0•a", "code(kt):<li>", "li0•b"), outline("<ul><li>a\n```kt\n<li>\n```\n</li><li>b</li></ul>"))
        assertEquals(listOf("li0•a", "table:x/<1>", "li0•b"), outline("<ul><li>a<table><tr><th>x</th></tr><tr><td>&lt;1&gt;</td></tr></table></li><li>b</li></ul>"))
    }

    @Test
    fun quotesAndRules() {
        assertEquals(listOf("quote(-):[p:a, p:b]", "p:after"), outline("<blockquote><p>a</p><p>b</p></blockquote>after"))
        assertEquals(listOf("quote(-):[p:a, quote(-):[p:b]]"), outline("<blockquote>a<blockquote>b</blockquote></blockquote>"))
        assertEquals(listOf("quote(NOTE):[p:Read this]"), outline("<blockquote>\n[!NOTE]\nRead this\n</blockquote>"))
        assertEquals(listOf("p:a", "hr", "p:b"), outline("a\n<hr>\nb"))
        assertEquals(listOf("p:a", "hr", "p:b"), outline("a<hr/>b"))
    }

    @Test
    fun preIsCode() {
        assertEquals(
            listOf("code(kotlin):val a = 1⏎  <b>", "p:after"),
            outline("<pre><code class=\"hljs language-kotlin\">val a = 1\n  &lt;b&gt;\n</code></pre> after"),
        )
        assertEquals(listOf("code(null):<li>a</li>⏎⏎b"), outline("<pre>\n<li>a</li>\n\nb\n</pre>"))
    }

    @Test
    fun tablesTakeAlignmentFromTheHead() {
        val table = assertIs<MarkdownBlock.Table>(
            parse(
                """
                <table>
                  <thead><tr><th>Name</th><th align="right">p95</th><th style="text-align: center">Ok</th></tr></thead>
                  <tbody>
                    <tr><td>orders<br>api</td><td><b>38</b> ms</td><td>yes</td></tr>
                    <tr><td>users<td>41 ms<td>no
                  </tbody>
                </table>
                """.trimIndent(),
            ).single(),
        )
        assertEquals(listOf("Name", "p95", "Ok"), table.headers.map { cell -> cell.joinToString("") { it.plainText } })
        assertEquals(listOf(null, MarkdownTableAlignment.TRAILING, MarkdownTableAlignment.CENTER), table.alignments)
        assertEquals(listOf("orders\napi", "38 ms", "yes"), table.rows[0].map { cell -> cell.joinToString("") { it.plainText } })
        assertEquals(listOf("users", "41 ms", "no"), table.rows[1].map { cell -> cell.joinToString("") { it.plainText } })
        assertEquals(MarkdownInline.Strong(listOf(text("38"))), table.rows[0][1].first())
    }

    @Test
    fun pipeTablesSayWhichAlignmentIsGiven() {
        val table = assertIs<MarkdownBlock.Table>(parse("| a | b | c | d |\n|---|:--|:-:|--:|\n| <p>1</p> | 2 | 3<br>4 | 5 |").single())
        assertEquals(
            listOf(null, MarkdownTableAlignment.LEADING, MarkdownTableAlignment.CENTER, MarkdownTableAlignment.TRAILING),
            table.alignments,
        )
        assertEquals(listOf("li0•a", "li0•b c"), outline("- <p>a</p>\n- b <span>c</span>"))
        assertEquals(listOf("1", "2", "3\n4", "5"), table.rows.single().map { cell -> cell.joinToString("") { it.plainText } })
    }

    @Test
    fun detailsNestAndOpen() {
        assertEquals(
            listOf("details(Log,false):[p:a, details(Inner,true):[p:b], p:c]", "p:and then"),
            outline("<details><summary><b>Log</b></summary>\n\na\n\n<details open><summary>Inner</summary>b</details>\n\nc\n</details> and then"),
        )
        assertEquals(listOf("details(Details,false):[code(null):</details>]"), outline("<details>\n```\n</details>\n```\n</details>"))
    }

    @Test
    fun picturesAloneAndInASentence() {
        assertEquals(listOf("img:a.png(A)"), outline("<img src=\"a.png\"\n     alt=\"A\"\n     width=\"200\" />"))
        assertEquals(listOf("img:a.png(A)", "img:b.png(B)"), outline("<p align=\"center\">\n  <img src=\"a.png\" alt=\"A\">\n  <img src=\"b.png\" alt=\"B\">\n</p>"))
        assertEquals(listOf(text("see "), MarkdownInline.InlineImage("A", "a.png"), text(" here")), inlines("see <img src=\"a.png\" alt=\"A\"> here"))
        assertEquals(listOf("img:a.png(One two)"), outline("<figure><img src=\"a.png\" alt=\"A\"><figcaption>One <b>two</b></figcaption></figure>"))
    }

    @Test
    fun picturesAndCaptionsOfAFigure() {
        assertEquals(
            listOf("img:a.png(One two)"),
            outline("<figure><img src=\"a.png\" alt=\"A\"><figcaption>One <b>two</b></figcaption></figure>"),
        )
        assertEquals(
            listOf("img:a.png(Cap)"),
            outline("<figure>\n<figcaption>Cap</figcaption>\n<img src=\"a.png\">\n</figure>"),
        )
        assertEquals(
            listOf("img:a.png(One two)"),
            outline("<figure>\n<a href=\"big.png\"><img src=\"a.png\" alt=\"A\"></a>\n<figcaption>\n<p>One</p>\n<p>two</p>\n</figcaption>\n</figure>"),
        )
        assertEquals(
            listOf("img:a.png(A)"),
            outline("<figure><picture><source srcset=\"b.webp\"><img\n  src=\"a.png\"\n  alt=\"A\"></picture></figure>"),
        )
        assertEquals(
            listOf("img:a.png()", "img:b.png(Cap)"),
            outline("<figure><img src=\"a.png\"><img src=\"b.png\"><figcaption>Cap</figcaption></figure>"),
        )
        assertEquals(
            listOf("img:a.png(One)", "img:b.png(Two)"),
            outline("<figure><img src=\"a.png\"><figcaption>One</figcaption><img src=\"b.png\"><figcaption>Two</figcaption></figure>"),
        )
    }

    @Test
    fun aFigureInAFigureKeepsItsCaption() {
        assertEquals(
            listOf("img:a.png(One)", "img:b.png(Two)", "p:Both", "p:after"),
            outline("<figure><figure><img src=\"a.png\"><figcaption>One</figcaption></figure><figure><img src=\"b.png\"><figcaption>Two</figcaption></figure><figcaption>Both</figcaption></figure> after"),
        )
    }

    /** Text that is neither picture nor caption stays, in its place, and reads the same before and after the close. */
    @Test
    fun aFigureKeepsWhatIsNoPicture() {
        assertEquals(
            listOf("img:a.png()", "p:alpha", "p:bravo"),
            outline("<figure><img src=\"a.png\">\n\nalpha\n\nbravo"),
        )
        assertEquals(
            listOf("img:a.png()", "p:alpha", "p:bravo", "p:after"),
            outline("<figure><img src=\"a.png\">\n\nalpha\n\nbravo\n</figure>\nafter"),
        )
        assertEquals(
            listOf("p:alpha", "img:a.png(Cap)", "p:bravo", "p:charlie"),
            outline("<figure>alpha<img src=\"a.png\">bravo<figcaption>Cap</figcaption>charlie</figure>"),
        )
        assertEquals(
            listOf("p:alpha", "img:a.png(A)", "p:bravo"),
            outline("<figure><p>alpha <img src=\"a.png\" alt=\"A\"> bravo</p></figure>"),
        )
        assertEquals(
            listOf("img:a.png()", "h2:Title", "li0•one", "li0•two", "quote(-):[p:quote]"),
            outline("<figure>\n<img src=\"a.png\">\n\n## Title\n\n- one\n- two\n\n> quote"),
        )
        assertEquals(
            listOf("img:a.png(Cap)", "table:A/1"),
            outline("<figure>\n<img src=\"a.png\">\n<table><tr><th>A</th></tr><tr><td>1</td></tr></table>\n<figcaption>Cap</figcaption>\n</figure>"),
        )
        assertEquals(
            listOf("code(null):x = 1", "p:Listing"),
            outline("<figure>\n<pre>x = 1</pre>\n<figcaption>Listing</figcaption>\n</figure>"),
        )
        assertEquals(
            listOf("img:a.png()", "code(html):</figure><img src=\"b.png\">", "p:after"),
            outline("<figure>\n<img src=\"a.png\">\n\n```html\n</figure><img src=\"b.png\">\n```\n</figure>\nafter"),
        )
        assertEquals(
            listOf("p:alpha"),
            outline("<figure>\n\nalpha\n\n</figure>"),
        )
    }

    @Test
    fun anOpenCaptionShowsAndEndsLikeAParagraph() {
        assertEquals(
            listOf("img:a.png(One tw)"),
            outline("<figure><img src=\"a.png\"><figcaption>One tw"),
        )
        assertEquals(
            listOf("img:a.png(One)"),
            outline("<figure>\n<img src=\"a.png\" alt=\"A\">\n<figcaption>\n<p>One"),
        )
        assertEquals(
            listOf("img:a.png(Cap)", "p:alpha", "p:bravo"),
            outline("<figure><img src=\"a.png\"><figcaption>Cap\n\nalpha\n\nbravo"),
        )
        assertEquals(
            listOf("img:a.png(Cap)", "h2:Title", "p:alpha"),
            outline("<figure><img src=\"a.png\"><figcaption>Cap\n<h2>Title</h2>\nalpha"),
        )
        assertEquals(
            listOf("img:a.png(One)", "img:b.png(Two)"),
            outline("<figure><img src=\"a.png\"><figcaption>One\n<img src=\"b.png\">\n<figcaption>Two</figcaption></figure>"),
        )
        assertEquals(
            listOf("p:Cap", "p:alpha"),
            outline("<figure><figcaption>Cap\n\nalpha"),
        )
        assertEquals(
            listOf("p:alpha", "img:a.png(Cap)"),
            outline("<figure><figcaption>Cap\n\nalpha\n\n<img src=\"a.png\">"),
        )
    }

    /** Every word that has arrived is on the screen, no matter where the text ends, and no piece of a tag is (a lone `<` may be text). */
    @Test
    fun aFigureCutAtEveryPosition() {
        for (text in listOf(
            "<figure class=\"wide\">\n<picture><source srcset=\"b.webp\"><img src=\"a.png\"></picture>\nalpha one\n\nbravo two\n\n<p>charlie</p>\n<figcaption>delta echo</figcaption>\n</figure>\n\nafter",
            "<figure><figcaption>delta</figcaption><a href=\"b.png\"><img src=\"a.png\"></a><ul><li>alpha</li></ul>bravo</figure>after",
        )) {
            for (cut in text.indexOf('>') + 1..text.length) {
                val arrived = text.substring(0, cut)
                val blocks = parse(arrived)
                val words = blocks.joinToString(" ") { block ->
                    when (block) {
                        is MarkdownBlock.Image -> block.title.orEmpty()
                        is MarkdownBlock.Paragraph -> block.inlines.joinToString("") { it.plainText }
                        is MarkdownBlock.ListItem -> block.inlines.joinToString("") { it.plainText }
                        else -> error("${outline(listOf(block))} after $arrived")
                    }
                }
                fun sorted(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.sorted()
                assertEquals(sorted(arrived.replace(Regex("<[^>]*>?"), " ")), sorted(words.replace("<", "")), arrived)
                assertEquals(if ("a.png\">" in arrived) 1 else 0, blocks.count { it is MarkdownBlock.Image }, arrived)
            }
        }
    }

    @Test
    fun onlyATagIsHeldBackAtTheEndOfAFigure() {
        for (text in listOf("a <", "Array<S", "a <b", "<Widget", "a</Widget", "x < 3")) {
            assertEquals(listOf("img:a.png()", "p:$text"), outline("<figure><img src=\"a.png\">\n\n$text"))
        }
        assertEquals(listOf("img:a.png()", "code(null):<fig"), outline("<figure><img src=\"a.png\">\n```\n<fig"))
        assertEquals(listOf("p:alpha", "p:bravo"), outline("<figure><img src=\"a.png>\n\nalpha\n\nbravo").takeLast(2))
    }

    @Test
    fun whatFollowsABlockOnTheSameLineIsKept() {
        assertEquals(listOf("table:a/1", "p:text"), outline("<table><tr><th>a</th></tr><tr><td>1</td></tr></table> text"))
        assertEquals(listOf("p:text"), outline("<!-- note --> text"))
        assertEquals(listOf("p:a b"), outline("a <!-- note --> b"))
    }

    @Test
    fun whileItStreams() {
        assertEquals(listOf("p:a bold"), outline("a <b>bold"))
        assertEquals(listOf("p:a "), outline("a <a href=\"https://exam"))
        assertEquals(listOf("li0•a", "li0•b"), outline("<ul><li>a</li><li>b"))
        assertEquals(listOf("table:a|b/1"), outline("<table><tr><th>a</th><th>b</th></tr><tr><td>1"))
        assertEquals(listOf("details(Log,false):[p:a]"), outline("<details><summary>Log</summary>\n\na"))
        assertEquals(emptyList(), outline("<table>"))
        assertEquals(listOf("p:a b"), outline("a</b> b</i>"))
    }

    /** An outer tag that isn't closed yet doesn't end where a tag inside it does. */
    @Test
    fun anInnerCloseLeavesTheOuterTagOpen() {
        val quotes = "quote(-):[quote(-):[p:a], p:b]"
        assertEquals(listOf(quotes), outline("<blockquote>\n<blockquote>\na\n</blockquote>\nb"))
        assertEquals(listOf(quotes), outline("<blockquote><blockquote>a</blockquote>b"))
        assertEquals(listOf(quotes, "p:c"), outline("<blockquote>\n<blockquote>\na\n</blockquote>\nb\n</blockquote >\nc"))
        assertEquals(
            listOf("details(Details,false):[details(Details,false):[p:a], p:b]"),
            outline("<details>\n<details>\na\n</details>\nb"),
        )
        // A `<pre>` inside a `<pre>` is code, so the first close ends both.
        assertEquals(listOf("code(null):a⏎<pre>b", "p:c"), outline("<pre>a\n<pre>b</pre>\nc"))
    }

    @Test
    fun codeKeepsWhatFollowsItsClose() {
        assertEquals(listOf("code(null):a</code>⏎b"), outline("<pre><code>a</code>\nb"))
        assertEquals(listOf("code(null):a</code>⏎b", "p:c"), outline("<pre><code>a</code>\nb</pre>\nc"))
    }

    @Test
    fun aReplyCutAnywhereKeepsTheTextThatArrived() {
        val reply = """
            ALPHA

            <blockquote>
            BRAVO
            <blockquote>
            <p>CHARLIE</p>
            </blockquote>
            DELTA

            ```
            </blockquote> ECHO
            ```

            - FOXTROT
            </blockquote>
            GOLF

            <details><summary>HOTEL</summary>
            <details>
            INDIA
            </details>
            JULIETT
            <blockquote><blockquote>KILO</blockquote>LIMA</blockquote>
            </details>
            <pre><code>MIKE</code>
            NOVEMBER
            </pre>
            OSCAR
        """.trimIndent()
        val tag = Regex("<[^>]*>?")
        val word = Regex("[A-Z]+")
        for (length in 1..reply.length) {
            val cut = reply.take(length)
            val shown = outline(cut).joinToString("\n")
            var from = 0
            for (arrived in word.findAll(cut.replace(tag, " "))) {
                val at = shown.indexOf(arrived.value, from)
                assertTrue(at >= 0, "${arrived.value} is missing after \"${cut.takeLast(20)}\": $shown")
                from = at + arrived.value.length
            }
        }
    }

    @Test
    fun aTagNamedInASentenceKeepsTheRest() {
        assertEquals(listOf("p:Put it in a element", "p:Next"), outline("Put it in a <table> element\n\nNext"))
        assertEquals(listOf("p:The of the page", "p:Next"), outline("The <header> of the page\n\nNext"))
    }

    /** A line that starts with a block tag is that block, even if the line below looks like the rule of a table. */
    @Test
    fun aTagAboveATableRuleKeepsItsLine() {
        assertEquals(listOf("table:a|b/1|2"), outline("<div>| a | b |\n|---|---|\n| 1 | 2 |\n</div>"))
        assertEquals(listOf("img:a.png(a | b)", "hr"), outline("<figure><img src=\"a.png\">\n<figcaption>a | b</figcaption>\n---\n</figure>"))
        assertEquals(listOf("table:{a}|b/1|2"), outline("<figure>\n<img src=\"a.png\" alt=\"{a}\"> | b\n--- | ---\n1 | 2\n</figure>"))
    }

    @Test
    fun entities() {
        assertEquals("a & b < c — d © 中 &lt; &unknown;", inlines("a &amp; b &lt; c &#8212; d &copy; &#x4E2D; &amp;lt; &unknown;").joinToString("") { it.plainText })
    }

    /**
     * Four times the text may take four times as long, not sixteen. A slow machine needs fifty times as long as a fast one,
     * so seconds alone prove nothing: 20,000 quotes take 0.08 s on a JVM and 4.3 s in a debug build on a busy simulator.
     */
    private fun isReadInLinearTime(sample: (Int) -> String, count: Int): Boolean {
        fun time(n: Int): Duration = sample(n).let { text -> measureTime { parse(text) } }
        // Something else may have used the machine, hence the second try.
        return (1..2).any { time(count).let { it < 1.seconds || it < time(count / 4) * 10 } }
    }

    @Test
    fun longAndBrokenHtmlStaysLinear() {
        val pieces = mapOf(
            "<p>a</p>" to 20_000,
            "<b>" to 40_000,
            "<div>" to 40_000,
            "<blockquote>" to 20_000,
            "<blockquote><blockquote>a</blockquote>" to 10_000,
            "text <p>" to 20_000,
            "<a href=\"x" to 20_000,
            "<code>" to 40_000,
            "<ul><li>a" to 10_000,
            "<details>\n" to 10_000,
            "<table><tr><td>" to 10_000,
            "a < b " to 40_000,
            "<a x=" to 20_000,
            "a <!-- c --> " to 20_000,
            "<figure><img src=\"a.png\">" to 5_000,
            "<figure><img src=\"a.png\"></figure>" to 10_000,
            "<figure><img src=\"a.png\"><figcaption>a" to 5_000,
            "<figure\n" to 20_000,
        )
        for ((piece, count) in pieces) {
            assertTrue(isReadInLinearTime({ piece.repeat(it) }, count), "$count times $piece")
        }
        assertTrue(isReadInLinearTime({ ">".repeat(it) + " deep" }, 20_000), "20000 quote marks")

        val piecesOfAFigure = mapOf(
            "text <img src=\"a.png\"> " to 20_000,
            "<img src=\"a.png\">\n\ntext\n\n" to 10_000,
            "<figcaption>a</figcaption>" to 20_000,
            "<figcaption>a" to 20_000,
            "<blockquote>a</blockquote>" to 10_000,
            "a <img " to 20_000,
        )
        for ((piece, count) in piecesOfAFigure) {
            assertTrue(isReadInLinearTime({ "<figure>" + piece.repeat(it) }, count), "$count times $piece in a figure")
        }
    }
}
