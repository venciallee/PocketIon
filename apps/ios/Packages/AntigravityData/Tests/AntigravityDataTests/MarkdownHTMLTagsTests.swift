import XCTest
@testable import AntigravityData

/// HTML inside a reply: a known tag looks like its Markdown twin, an unknown tag stays text.
/// Same cases as `MarkdownHtmlTagsTest.kt`.
final class MarkdownHTMLTagsTests: XCTestCase {

    private func inlines(_ text: String) -> [MarkdownInline] {
        AntigravityMarkdownParser.parseInlines(text)
    }

    /// Blocks without their ids, short enough to compare.
    private func outline(_ markdown: String) -> [String] {
        AntigravityMarkdownParser.parse(markdown).map(line)
    }

    private func line(_ block: MarkdownBlock) -> String {
        func words(_ nodes: [MarkdownInline]) -> String { nodes.map(\.plainText).joined() }
        switch block {
        case .heading(_, let level, let nodes): return "h\(level) \(words(nodes))"
        case .paragraph(_, let nodes): return "p \(words(nodes))"
        case .codeBlock(_, let language, let code): return "code[\(language ?? "")] \(code)"
        case .listItem(_, let indent, let marker, let nodes): return "\(indent) \(name(marker)) \(words(nodes))"
        case .blockquote(_, _, let blocks): return "quote(\(blocks.map(line).joined(separator: "; ")))"
        case .table(_, let headers, _, let rows):
            return "table \(headers.map(words).joined(separator: "|")) / "
                + rows.map { $0.map(words).joined(separator: "|") }.joined(separator: " / ")
        case .thematicBreak: return "rule"
        case .image(_, let alt, let src, let title): return "image \(title ?? alt) \(src)"
        case .details(_, let summary, let blocks, let isOpen):
            return "fold\(isOpen ? "+" : "") \(words(summary)) (\(blocks.map(line).joined(separator: "; ")))"
        case .agentEmbed(_, let src, _, _, _, _): return "embed \(src)"
        default: return "other"
        }
    }

    private func name(_ marker: MarkdownListMarker) -> String {
        switch marker {
        case .bullet: return "-"
        case .ordered(let number): return "\(number)."
        case .task(let checked): return checked ? "[x]" : "[ ]"
        case .taskInProgress: return "[/]"
        }
    }

    // MARK: - In a sentence

    func testTagsInASentenceLookLikeTheirMarkdown() {
        XCTAssertEqual(inlines("<b>a</b><strong>b</strong>"), inlines("**a**") + inlines("**b**"))
        XCTAssertEqual(inlines("<i>a</i> <em>b</em>"), inlines("*a* *b*"))
        XCTAssertEqual(inlines("<s>a</s> <del>b</del>"), inlines("~~a~~ ~~b~~"))
        XCTAssertEqual(inlines("<code>a.b</code>"), [.code("a.b")])
        XCTAssertEqual(inlines("<u>a</u>"), [.underline([.text("a")])])
        XCTAssertEqual(inlines("<mark>a</mark>"), [.highlight([.text("a")])])
        XCTAssertEqual(inlines("<kbd>⌘K</kbd>"), [.keyboardKey("⌘K")])
        XCTAssertEqual(inlines("H<sub>2</sub>O"), [.text("H"), .subscriptText("2"), .text("O")])
        XCTAssertEqual(inlines("x<sup>2</sup>"), [.text("x"), .superscript("2")])
        XCTAssertEqual(inlines("a<br>b<br/>c"), [.text("a"), .softBreak, .text("b"), .softBreak, .text("c")])
        XCTAssertEqual(
            inlines("<a href=\"https://example.com\">docs</a>"),
            [.link(label: [.text("docs")], destination: "https://example.com")]
        )
        XCTAssertEqual(inlines("<b>a <i>b</i></b>"), [.strong([.text("a "), .emphasis([.text("b")])])])
    }

    func testSuperscriptKeepsOnlyTheWordsOfATagInside() {
        XCTAssertEqual(inlines("x<sup><a href=\"#n\">1</a></sup>"), [.text("x"), .superscript("1")])
    }

    func testUnknownTagsStayText() {
        for text in [
            "Array<String>", "<Foo>", "a <my-widget size=\"2\">b</my-widget> c", "</my-widget>", "<unknown>x</unknown>",
            "Result<Int, Error>"
        ] {
            XCTAssertEqual(inlines(text), [.text(text)], text)
            XCTAssertEqual(outline(text), ["p \(text)"], text)
        }
    }

    func testTagsInCodeAreNotRead() {
        XCTAssertEqual(inlines("`<b>x</b>`"), [.code("<b>x</b>")])
        XCTAssertEqual(outline("```html\n<h1>Hi</h1>\n<p>x</p>\n```"), ["code[html] <h1>Hi</h1>\n<p>x</p>"])
    }

    func testAnOpenTagWhileItStreams() {
        XCTAssertEqual(inlines("so <b>far"), [.text("so far")])
        XCTAssertEqual(outline("<details><summary>Log"), ["fold Log ()"])
        XCTAssertEqual(outline("<ul><li>one</li><li>tw"), ["0 - one", "0 - tw"])
        XCTAssertEqual(outline("<table><tr><th>A</th><th>B"), [])
        XCTAssertEqual(outline("<table><tr><th>A</th></tr><tr><td>1"), ["table A / "])
    }

    // MARK: - Blocks

    func testHeadings() {
        XCTAssertEqual(outline("<h1>One</h1>\n<h2 id=\"x\">Two</h2>\n<h3>Three</h3>"), ["h1 One", "h2 Two", "h3 Three"])
        XCTAssertEqual(outline("<h2>\n  Two\n  words\n</h2>\ntext"), ["h2 Two words", "p text"])
        XCTAssertEqual(outline("<h2>Two</h2> text"), ["h2 Two", "p text"])
    }

    func testParagraphs() {
        XCTAssertEqual(outline("<p>one</p><p>two</p>"), ["p one", "p two"])
        XCTAssertEqual(outline("<p>\n  one\n  line\n</p>\n<p>two</p>"), ["p one line", "p two"])
        XCTAssertEqual(outline("above\n<p>one</p>\nbelow"), ["p above", "p one", "p below"])
        XCTAssertEqual(outline("<p>one\n\ntwo</p>"), ["p one", "p two"])
        XCTAssertEqual(outline("<p align=\"center\"><img src=\"a.png\" alt=\"A\"></p>"), ["image A a.png"])
    }

    func testWrappersGoAndTheirContentStays() {
        XCTAssertEqual(outline("<div align=\"center\">\n\n## Title\n\ntext\n\n</div>"), ["h2 Title", "p text"])
        XCTAssertEqual(outline("<div>\ntext\n</div>"), ["p text"])
        XCTAssertEqual(outline("<div>text</div>"), ["p text"])
        XCTAssertEqual(outline("<section><p>a</p></section>"), ["p a"])
        XCTAssertEqual(outline("<br>"), [])
    }

    func testLists() {
        XCTAssertEqual(outline("<ul><li>a</li><li>b</li></ul>"), ["0 - a", "0 - b"])
        XCTAssertEqual(outline("<ol start=\"3\">\n<li>a</li>\n<li>b</li>\n</ol>\nafter"), ["0 3. a", "0 4. b", "p after"])
        XCTAssertEqual(
            outline("<ul>\n  <li>a\n    <ol><li>x</li><li>y</li></ol>\n  </li>\n  <li>b</li>\n</ul>"),
            ["0 - a", "1 1. x", "1 2. y", "0 - b"]
        )
        XCTAssertEqual(outline("<ul><li>a<li>b</ul> c"), ["0 - a", "0 - b", "p c"])
        XCTAssertEqual(
            outline("<ul><li><input type=\"checkbox\" checked> a</li><li><input type=\"checkbox\"> b</li></ul>"),
            ["0 [x] a", "0 [ ] b"]
        )
        XCTAssertEqual(outline("<ul><li><p>a</p><p>b</p></li></ul>"), ["0 - a\nb"])
        XCTAssertEqual(outline("<ul><li><b>a</b> <code>x</code></li></ul>"), ["0 - a x"])
    }

    func testQuoteAndRule() {
        XCTAssertEqual(outline("<blockquote>a</blockquote> b"), ["quote(p a)", "p b"])
        XCTAssertEqual(outline("<blockquote>\n<p>a</p>\n<p>b</p>\n</blockquote>"), ["quote(p a; p b)"])
        XCTAssertEqual(outline("a\n<hr class=\"x\">\nb"), ["p a", "rule", "p b"])
    }

    func testTables() {
        XCTAssertEqual(
            outline("<table>\n<thead><tr><th>A</th><th>B</th></tr></thead>\n<tbody><tr><th>r</th><td>1</td></tr></tbody>\n</table> after"),
            ["table A|B / r|1", "p after"]
        )
        XCTAssertEqual(outline("<table><tr><td>A</td><td>B</td></tr><tr><td>1</td></tr></table>"), ["table A|B / 1|"])
    }

    func testTableAlignment() {
        func alignments(_ markdown: String) -> [MarkdownTableAlignment] {
            guard case .table(_, _, let alignments, _)? = AntigravityMarkdownParser.parse(markdown).first else { return [] }
            return alignments
        }
        XCTAssertEqual(
            alignments("<table><tr><th>A</th><th align=\"right\">B</th><th style=\"color: red; text-align: center\">C</th><th align=left>D</th></tr><tr><td>1</td></tr></table>"),
            [.automatic, .trailing, .center, .leading]
        )
        XCTAssertEqual(alignments("| a | b | c | d |\n| --- | :-- | :-: | --: |\n| 1 | 2 | 3 | 4 |"), [.automatic, .leading, .center, .trailing])
    }

    func testFolds() {
        XCTAssertEqual(outline("<details><summary>S</summary>body</details> after"), ["fold S (p body)", "p after"])
        XCTAssertEqual(outline("<details open>\n<summary><b>S</b></summary>\n\n- a\n\n</details>"), ["fold+ S (0 - a)"])
        XCTAssertEqual(
            outline("<details><summary>A</summary>\n<details><summary>B</summary>b</details>\na\n</details>\nafter"),
            ["fold A (fold B (p b); p a)", "p after"]
        )
        XCTAssertEqual(
            outline("<details><summary>S</summary>\n\n```html\n</details>\n```\n\nend\n</details>\nafter"),
            ["fold S (code[html] </details>; p end)", "p after"]
        )
    }

    /// An outer tag that isn't closed yet doesn't end where a tag inside it does.
    func testAnInnerCloseLeavesTheOuterTagOpen() {
        XCTAssertEqual(outline("<blockquote>\n<blockquote>\na\n</blockquote>\nb"), ["quote(quote(p a); p b)"])
        XCTAssertEqual(outline("<blockquote><blockquote>a</blockquote>b"), ["quote(quote(p a); p b)"])
        XCTAssertEqual(outline("<blockquote>\n<blockquote>\na\n</blockquote>\nb\n</blockquote"), ["quote(quote(p a); p b)"])
        XCTAssertEqual(outline("<blockquote>\n<blockquote>\na\n</blockquote>\nb\n</blockquote >\nc"), ["quote(quote(p a); p b)", "p c"])
        XCTAssertEqual(outline("<details>\n<details>\na\n</details>\nb"), ["fold Details (fold Details (p a); p b)"])
        XCTAssertEqual(outline("<details>\n<details>\na\n</details>\nb\n</details"), ["fold Details (fold Details (p a); p b)"])
        XCTAssertEqual(outline("<pre>a\n<pre>b</pre>\nc"), ["code[] a\n<pre>b</pre>\nc"])
    }

    func testCodeKeepsWhatFollowsItsClose() {
        XCTAssertEqual(outline("<pre><code>a</code>\nb"), ["code[] a</code>\nb"])
        XCTAssertEqual(outline("<pre><code>a</code>\nb</pre>\nc"), ["code[] a</code>\nb", "p c"])
        // The closing tags themselves don't show while they arrive.
        for cut in ["</code", "</code>", "</code><", "</code></pr", "</code></pre", "</code></pre>", "</code>\n</p"] {
            XCTAssertEqual(outline("<pre><code>a" + cut), ["code[] a"], cut)
        }
    }

    func testAReplyCutAnywhereKeepsTheTextThatArrived() {
        let reply = """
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
        """
        for length in 1...reply.count {
            let cut = String(reply.prefix(length))
            let shown = outline(cut).joined(separator: "\n")
            let words = cut.replacingOccurrences(of: "<[^>]*>?", with: " ", options: .regularExpression)
                .split { !$0.isLetter }
            var from = shown.startIndex
            for word in words {
                guard let found = shown.range(of: word, range: from..<shown.endIndex) else {
                    XCTFail("\(word) is missing after \(cut.suffix(20).debugDescription): \(shown)")
                    return
                }
                from = found.upperBound
            }
        }
    }

    // MARK: - Figures

    func testPicturesAndCaptionsOfAFigure() {
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\" alt=\"A\"><figcaption>One <b>two</b></figcaption></figure>"),
            ["image One two a.png"]
        )
        XCTAssertEqual(
            outline("<figure>\n<figcaption>Cap</figcaption>\n<img src=\"a.png\">\n</figure>"),
            ["image Cap a.png"]
        )
        XCTAssertEqual(
            outline("<figure>\n<a href=\"big.png\"><img src=\"a.png\" alt=\"A\"></a>\n<figcaption>\n<p>One</p>\n<p>two</p>\n</figcaption>\n</figure>"),
            ["image One two a.png"]
        )
        XCTAssertEqual(
            outline("<figure><picture><source srcset=\"b.webp\"><img\n  src=\"a.png\"\n  alt=\"A\"></picture></figure>"),
            ["image A a.png"]
        )
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\"><img src=\"b.png\"><figcaption>Cap</figcaption></figure>"),
            ["image  a.png", "image Cap b.png"]
        )
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\"><figcaption>One</figcaption><img src=\"b.png\"><figcaption>Two</figcaption></figure>"),
            ["image One a.png", "image Two b.png"]
        )
    }

    func testAFigureInAFigureKeepsItsCaption() {
        XCTAssertEqual(
            outline("<figure><figure><img src=\"a.png\"><figcaption>One</figcaption></figure><figure><img src=\"b.png\"><figcaption>Two</figcaption></figure><figcaption>Both</figcaption></figure> after"),
            ["image One a.png", "image Two b.png", "p Both", "p after"]
        )
    }

    /// Text that is neither picture nor caption stays, in its place, and reads the same before and after the close.
    func testAFigureKeepsWhatIsNoPicture() {
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\">\n\nalpha\n\nbravo"),
            ["image  a.png", "p alpha", "p bravo"]
        )
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\">\n\nalpha\n\nbravo\n</figure>\nafter"),
            ["image  a.png", "p alpha", "p bravo", "p after"]
        )
        XCTAssertEqual(
            outline("<figure>alpha<img src=\"a.png\">bravo<figcaption>Cap</figcaption>charlie</figure>"),
            ["p alpha", "image Cap a.png", "p bravo", "p charlie"]
        )
        XCTAssertEqual(
            outline("<figure><p>alpha <img src=\"a.png\" alt=\"A\"> bravo</p></figure>"),
            ["p alpha", "image A a.png", "p bravo"]
        )
        XCTAssertEqual(
            outline("<figure>\n<img src=\"a.png\">\n\n## Title\n\n- one\n- two\n\n> quote"),
            ["image  a.png", "h2 Title", "0 - one", "0 - two", "quote(p quote)"]
        )
        XCTAssertEqual(
            outline("<figure>\n<img src=\"a.png\">\n<table><tr><th>A</th></tr><tr><td>1</td></tr></table>\n<figcaption>Cap</figcaption>\n</figure>"),
            ["image Cap a.png", "table A / 1"]
        )
        XCTAssertEqual(
            outline("<figure>\n<pre>x = 1</pre>\n<figcaption>Listing</figcaption>\n</figure>"),
            ["code[] x = 1", "p Listing"]
        )
        XCTAssertEqual(
            outline("<figure>\n<img src=\"a.png\">\n\n```html\n</figure><img src=\"b.png\">\n```\n</figure>\nafter"),
            ["image  a.png", "code[html] </figure><img src=\"b.png\">", "p after"]
        )
        XCTAssertEqual(
            outline("<figure>\n\nalpha\n\n</figure>"),
            ["p alpha"]
        )
    }

    func testAnOpenCaptionShowsAndEndsLikeAParagraph() {
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\"><figcaption>One tw"),
            ["image One tw a.png"]
        )
        XCTAssertEqual(
            outline("<figure>\n<img src=\"a.png\" alt=\"A\">\n<figcaption>\n<p>One"),
            ["image One a.png"]
        )
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\"><figcaption>Cap\n\nalpha\n\nbravo"),
            ["image Cap a.png", "p alpha", "p bravo"]
        )
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\"><figcaption>Cap\n<h2>Title</h2>\nalpha"),
            ["image Cap a.png", "h2 Title", "p alpha"]
        )
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\"><figcaption>One\n<img src=\"b.png\">\n<figcaption>Two</figcaption></figure>"),
            ["image One a.png", "image Two b.png"]
        )
        XCTAssertEqual(
            outline("<figure><figcaption>Cap\n\nalpha"),
            ["p Cap", "p alpha"]
        )
        XCTAssertEqual(
            outline("<figure><figcaption>Cap\n\nalpha\n\n<img src=\"a.png\">"),
            ["p alpha", "image Cap a.png"]
        )
    }

    /// Every word that has arrived is on the screen, no matter where the text ends, and no piece of a tag is (a lone `<` may be text).
    func testAFigureCutAtEveryPosition() {
        for text in [
            "<figure class=\"wide\">\n<picture><source srcset=\"b.webp\"><img src=\"a.png\"></picture>\nalpha one\n\nbravo two\n\n<p>charlie</p>\n<figcaption>delta echo</figcaption>\n</figure>\n\nafter",
            "<figure><figcaption>delta</figcaption><a href=\"b.png\"><img src=\"a.png\"></a><ul><li>alpha</li></ul>bravo</figure>after"
        ] {
            let open = text.range(of: ">")!.upperBound
            for cut in text[open...].indices + [text.endIndex] {
                let arrived = String(text[..<cut])
                var words: [String] = []
                var pictures = 0
                for block in AntigravityMarkdownParser.parse(arrived) {
                    switch block {
                    case .image(_, _, _, let title):
                        pictures += 1
                        words.append(title ?? "")
                    case .paragraph(_, let nodes), .listItem(_, _, _, let nodes): words.append(nodes.map(\.plainText).joined())
                    default: XCTFail("\(line(block)) after \(arrived)")
                    }
                }
                let expected = arrived.replacingOccurrences(of: "<[^>]*>?", with: " ", options: .regularExpression)
                func sorted(_ text: String) -> [Substring] { text.split(whereSeparator: \.isWhitespace).sorted() }
                XCTAssertEqual(sorted(words.joined(separator: " ").replacingOccurrences(of: "<", with: "")), sorted(expected), arrived)
                XCTAssertEqual(pictures, arrived.contains("a.png\">") ? 1 : 0, arrived)
            }
        }
    }

    func testOnlyATagIsHeldBackAtTheEndOfAFigure() {
        for text in ["a <", "Array<S", "a <b", "<Widget", "a</Widget", "x < 3"] {
            XCTAssertEqual(outline("<figure><img src=\"a.png\">\n\n\(text)"), ["image  a.png", "p \(text)"])
        }
        XCTAssertEqual(outline("<figure><img src=\"a.png\">\n```\n<fig"), ["image  a.png", "code[] <fig"])
        XCTAssertEqual(outline("<figure><img src=\"a.png>\n\nalpha\n\nbravo").suffix(2), ["p alpha", "p bravo"])
    }

    /// A line that starts with a block tag is that block, even if the line below looks like the rule of a table.
    func testATagAboveATableRuleKeepsItsLine() {
        XCTAssertEqual(outline("<div>| a | b |\n|---|---|\n| 1 | 2 |\n</div>"), ["table a|b / 1|2"])
        XCTAssertEqual(
            outline("<figure><img src=\"a.png\">\n<figcaption>a | b</figcaption>\n---\n</figure>"),
            ["image a | b a.png", "rule"]
        )
        XCTAssertEqual(
            outline("<figure>\n<img src=\"a.png\" alt=\"{a}\"> | b\n--- | ---\n1 | 2\n</figure>"),
            ["table {a}|b / 1|2"]
        )
    }

    // MARK: - Pages

    func testAPageStaysAPage() {
        XCTAssertEqual(outline("text\n<agent-embed src=\"file:///tmp/report.html\"></agent-embed>"), ["p text", "embed file:///tmp/report.html"])
    }

    func testALongReplyWithTagsStaysLinear() {
        func time(_ count: Int) -> TimeInterval {
            let markdown = (0..<count).map { "<p>row \($0) <b>bold</b> and <code>x</code></p>\n<ul><li>a</li></ul>\n" }.joined()
            let start = Date()
            XCTAssertEqual(AntigravityMarkdownParser.parse(markdown).count, count * 2)
            return Date().timeIntervalSince(start)
        }
        XCTAssertLinearTime("a reply with tags", from: 400, time: time)
    }

    func testAPageOnOneLineAndTagsWithoutACloseStayLinear() {
        let picture = "<img src=\"a.png\">"
        for (start, sample) in [
            ("", "<p>a</p>"), ("", "<div><p>a</p></div>"), ("", "<h2>t</h2><p>a</p>"), ("", "text <p>"), ("", "<b>"), ("", "<code>"),
            ("", "<blockquote><blockquote>a</blockquote>"),
            ("", "<figure>\(picture)"), ("", "<figure>\(picture)</figure>"), ("", "<figure>\(picture)<figcaption>a"), ("", "<figure\n"),
            ("<figure>", "text \(picture) "), ("<figure>", "\(picture)\n\ntext\n\n"), ("<figure>", "<figcaption>a</figcaption>"),
            ("<figure>", "<figcaption>a"), ("<figure>", "<blockquote>a</blockquote>"), ("<figure>", "a <img ")
        ] {
            func time(_ count: Int) -> TimeInterval {
                let markdown = start + String(repeating: sample, count: count) + " end"
                let start = Date()
                XCTAssertFalse(AntigravityMarkdownParser.parse(markdown).isEmpty)
                return Date().timeIntervalSince(start)
            }
            XCTAssertLinearTime(start + sample, from: 500, time: time)
        }
    }

    func testBareHTTPURLStopsBeforeFullwidthPunctuationAndCJKText() {
        let blocks = AntigravityMarkdownParser.parse(
            "- **PR**：https://github.com/acme/demo-app/pull/913（squash merge commit `b4770b6`）"
        )
        XCTAssertEqual(blocks.count, 1)
        guard case .listItem(_, _, _, let inlines) = blocks[0] else {
            XCTFail("Expected list item")
            return
        }
        XCTAssertEqual(
            inlines,
            [
                .strong([.text("PR")]),
                .text("："),
                .link(
                    label: [.text("https://github.com/acme/demo-app/pull/913")],
                    destination: "https://github.com/acme/demo-app/pull/913"
                ),
                .text("（squash merge commit "),
                .code("b4770b6"),
                .text("）"),
            ]
        )

        XCTAssertEqual(
            self.inlines("查看https://github.com/acme/demo-app/pull/913、https://github.com/acme/demo-app/pull/914，已合并。"),
            [
                .text("查看"),
                .link(
                    label: [.text("https://github.com/acme/demo-app/pull/913")],
                    destination: "https://github.com/acme/demo-app/pull/913"
                ),
                .text("、"),
                .link(
                    label: [.text("https://github.com/acme/demo-app/pull/914")],
                    destination: "https://github.com/acme/demo-app/pull/914"
                ),
                .text("，已合并。"),
            ]
        )
    }

    func testBareHTTPURLBalancesParenthesesBracketsAndRejectsInvalidHosts() {
        XCTAssertEqual(
            inlines("See https://en.wikipedia.org/wiki/Swift_(programming_language)."),
            [
                .text("See "),
                .link(
                    label: [.text("https://en.wikipedia.org/wiki/Swift_(programming_language)")],
                    destination: "https://en.wikipedia.org/wiki/Swift_(programming_language)"
                ),
                .text("."),
            ]
        )
        XCTAssertEqual(
            inlines("PR: https://github.com/acme/demo-app/pull/913(squash merge)"),
            [
                .text("PR: "),
                .link(
                    label: [.text("https://github.com/acme/demo-app/pull/913")],
                    destination: "https://github.com/acme/demo-app/pull/913"
                ),
                .text("(squash merge)"),
            ]
        )
        XCTAssertEqual(
            inlines("Health http://[::1]:8080/health!"),
            [
                .text("Health "),
                .link(
                    label: [.text("http://[::1]:8080/health")],
                    destination: "http://[::1]:8080/health"
                ),
                .text("!"),
            ]
        )
        XCTAssertEqual(
            inlines("Skip https://... and foohttps://example.com."),
            [.text("Skip https://... and foohttps://example.com.")]
        )
    }
}

