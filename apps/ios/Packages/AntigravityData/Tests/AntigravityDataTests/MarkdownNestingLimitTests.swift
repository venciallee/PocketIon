import XCTest
@testable import AntigravityData

/// Blocks and inline styles nest eight deep. Below that their marks go and their content stays, so no reply can use up
/// the stack. Same cases as `MarkdownNestingLimitTest.kt`.
final class MarkdownNestingLimitTests: XCTestCase {

    private static let deepest = 8

    /// Parses on a thread with the 512 KB stack that iOS gives every thread but the main one. An overflow ends the test run.
    private func outline(_ markdown: String) -> [String] {
        let result = Box<[String]>([])
        let done = expectation(description: "parsed")
        let thread = Thread {
            result.value = AntigravityMarkdownParser.parse(markdown).map(Self.line)
            done.fulfill()
        }
        thread.stackSize = 512 * 1024
        thread.start()
        wait(for: [done], timeout: 60)
        return result.value
    }

    private final class Box<Value>: @unchecked Sendable {
        var value: Value
        init(_ value: Value) { self.value = value }
    }

    /// A block without its id, short enough to compare.
    private static func line(_ block: MarkdownBlock) -> String {
        func lines(_ blocks: [MarkdownBlock]) -> String { blocks.map(line).joined(separator: "; ") }
        switch block {
        case .paragraph(_, let nodes): return "p \(words(nodes))"
        case .codeBlock(_, let language, let code): return "code[\(language ?? "")] \(code)"
        case .listItem(_, let indent, _, let nodes): return "\(indent) - \(words(nodes))"
        case .blockquote(_, let alert, let blocks): return "\(alert?.rawValue ?? "quote")(\(lines(blocks)))"
        case .details(_, let summary, let blocks, _): return "fold \(words(summary)) (\(lines(blocks)))"
        case .carousel(_, let slides): return "slides(\(slides.map(lines).joined(separator: " | ")))"
        case .pluginCard(_, let id, _): return "card \(id)"
        default: return "other"
        }
    }

    private static func words(_ nodes: [MarkdownInline]) -> String {
        nodes.map { node in
            switch node {
            case .strong(let inner): return "b(\(words(inner)))"
            case .emphasis(let inner): return "i(\(words(inner)))"
            case .strikethrough(let inner): return "s(\(words(inner)))"
            case .link(let label, _): return "a(\(words(label)))"
            default: return node.plainText
            }
        }.joined()
    }

    private func nested(_ name: String, _ content: String) -> String {
        String(repeating: "\(name)(", count: Self.deepest) + content + String(repeating: ")", count: Self.deepest)
    }

    private func times(_ count: Int, _ text: String) -> String { String(repeating: text, count: count) }

    // MARK: - Ordinary nesting

    func testOrdinaryNestingKeepsEveryLevel() {
        XCTAssertEqual(outline("> a\n> > b"), ["quote(p a; quote(p b))"])
        XCTAssertEqual(outline("> a\n>> b\n>>> c\n>>>> - d"), ["quote(p a; quote(p b; quote(p c; quote(0 - d))))"])
        XCTAssertEqual(outline("> [!NOTE]\n> a\n> > b"), ["NOTE(p a; quote(p b))"])
        XCTAssertEqual(
            outline("<blockquote>\na\n<blockquote>\nb\n</blockquote>\nc\n</blockquote>\nd"),
            ["quote(p a; quote(p b); p c)", "p d"]
        )
        XCTAssertEqual(
            outline("<details><summary>A</summary>\n\n<details><summary>B</summary>\n\n> b\n\n</details>\n</details>"),
            ["fold A (fold B (quote(p b)))"]
        )
        XCTAssertEqual(outline("````carousel\n> a\n<!-- slide -->\nb\n````"), ["slides(quote(p a) | p b)"])
        XCTAssertEqual(outline("**a _b ~~c [d](u)~~_**"), ["p b(a i(b s(c a(d))))"])
    }

    func testTheDeepestLevelIsStillThere() {
        XCTAssertEqual(outline(times(8, ">") + " deep"), [nested("quote", "p deep")])
        XCTAssertEqual(outline(times(8, "<blockquote>") + "deep" + times(8, "</blockquote>")), [nested("quote", "p deep")])
        XCTAssertEqual(outline(times(8, "<b>") + "deep" + times(8, "</b>")), ["p " + nested("b", "deep")])
        XCTAssertEqual(outline(times(8, "[") + "deep" + times(8, "](u)")), ["p " + nested("a", "deep")])
    }

    // MARK: - Below the deepest level

    func testBelowItQuoteMarksGoAndTheTextStays() {
        XCTAssertEqual(outline(times(9, ">") + " deep"), [nested("quote", "p deep")])
        XCTAssertEqual(outline(times(9, "> ") + "a\n" + times(12, ">") + " b"), [nested("quote", "p a\nb")])
        XCTAssertEqual(outline(times(20, "> <blockquote>") + "deep"), [nested("quote", "p deep")])
    }

    func testBelowItTagsGoAndTheBlocksStay() {
        XCTAssertEqual(
            outline(times(9, "<blockquote>\n") + "a\n\n- b\n" + times(9, "</blockquote>\n") + "after"),
            [nested("quote", "p a; 0 - b"), "p after"]
        )
        XCTAssertEqual(
            outline(times(8, "<blockquote>\n") + "<details><summary>S</summary>a</details>\nb\n" + times(8, "</blockquote>\n")),
            [nested("quote", "p S; p a; p b")]
        )
        XCTAssertEqual(
            outline(times(9, "<blockquote>\n") + "```html\n<blockquote>x\n```\n" + times(9, "</blockquote>\n")),
            [nested("quote", "code[html] <blockquote>x")]
        )
    }

    func testBelowItInlineMarksGoAndTheTextStays() {
        XCTAssertEqual(outline(times(12, "<b>") + "deep" + times(12, "</b>") + " x"), ["p " + nested("b", "deep") + " x"])
        XCTAssertEqual(outline(times(12, "[") + "deep" + times(12, "](u)") + " x"), ["p " + nested("a", "deep") + " x"])
        XCTAssertEqual(
            outline(times(8, "[") + "**a** *b* ~~c~~ `d` ***e***" + times(8, "](u)")),
            ["p " + nested("a", "a b c d e")]
        )
    }

    /// What follows a wrapper, a paragraph or a comment on its line goes the same way.
    func testBelowItTheRestOfALineIsReadToo() {
        let fold = "<details><summary>S</summary>a</details>"
        for opening in ["<div>", "<p></p>", "<!-- c -->", "<hr>"] {
            let rule = opening == "<hr>" ? "other; " : ""
            XCTAssertEqual(
                outline(times(8, "<blockquote>\n") + opening + fold),
                [nested("quote", rule + "p S; p a")],
                opening
            )
        }
        XCTAssertEqual(outline(times(8, "<blockquote>\n") + "<p>a</p><p><b>b</b></p>"), [nested("quote", "p a; p b(b)")])
    }

    /// Tags that are never closed are no levels: nine of them don't take a link's address away.
    func testATagWithoutItsCloseIsNoLevel() {
        XCTAssertEqual(outline(times(9, "<b>") + "x [y](u)"), ["p x a(y)"])
    }

    // MARK: - Thousands

    func testThousandsOfNestedQuotesKeepTheirText() {
        let count = 3_000
        for markdown in [
            times(count, ">") + " deep",
            times(count, "<blockquote>") + " deep",
            times(count, "<blockquote>") + "deep" + times(count, "</blockquote>"),
            times(count, "<blockquote>\n") + "deep\n" + times(count, "</blockquote>\n"),
            times(count, "> <blockquote>") + " deep"
        ] {
            XCTAssertEqual(outline(markdown), [nested("quote", "p deep")], String(markdown.prefix(16)))
        }
    }

    func testThousandsOfNestedFoldsKeepTheirText() {
        let folds = outline(times(3_000, "<details>\n") + "deep\n" + times(3_000, "</details>\n"))
        XCTAssertEqual(folds, [nested("fold Details ", "p deep")])
    }

    func testThousandsOfNestedParagraphsAndPicturesKeepTheirText() {
        for tag in ["p", "div", "figure"] {
            let text = outline(times(3_000, "<\(tag)>") + "deep" + times(3_000, "</\(tag)>"))
            XCTAssertEqual(text, ["p deep"], tag)
        }
        for tag in ["blockquote", "details", "figure"] {
            XCTAssertEqual(outline(times(3_000, "<ul><li><\(tag)>") + "deep").last?.hasSuffix("deep"), true, tag)
        }
    }

    func testThousandsOfNestedFiguresKeepTheirPictures() {
        let figure = "<figure><img src=\"a.png\">"
        let expected = Array(repeating: "other", count: 3_000) + ["p deep"]
        XCTAssertEqual(outline(times(3_000, figure) + "deep"), expected)
        XCTAssertEqual(outline(times(3_000, figure) + "deep" + times(3_000, "</figure>")), expected)
        XCTAssertEqual(outline(times(3_000, "<figure><figcaption>") + "deep"), ["p deep"])
    }

    func testThousandsOfNestedInlineMarksKeepTheirText() {
        let count = 3_000
        XCTAssertEqual(outline(times(count, "<sup>") + "deep" + times(count, "</sup>")), ["p deep"])
        XCTAssertEqual(outline(times(count, "<b>[") + "deep" + times(count, "](u)</b>")), ["p " + times(4, "b(a(") + "deep" + times(4, "))")])
        XCTAssertEqual(outline(times(count, "<b>") + "deep" + times(count, "</b>")), ["p " + nested("b", "deep")])
        XCTAssertEqual(outline(times(count, "<span>") + "deep" + times(count, "</span>")), ["p deep"])
        XCTAssertEqual(outline(times(count, "[") + "deep" + times(count, "](u)")), ["p " + nested("a", "deep")])
        XCTAssertEqual(outline(times(count, "<ul><li>") + "deep" + times(count, "</li></ul>")), ["4 - deep"])
        XCTAssertEqual(
            outline(times(count, ">") + times(count, "<b>") + "deep" + times(count, "</b>")),
            [nested("quote", "p " + nested("b", "deep"))]
        )
    }

    // MARK: - Not nested, but read again and again

    /// A reply that streams passes through `<blockquote`. Its inside was itself, without end.
    func testATagWithoutItsBracketIsText() {
        XCTAssertEqual(outline("a\n\n<blockquote"), ["p a", "p <blockquote"])
        XCTAssertEqual(outline("a\n\n<details"), ["p a", "p <details"])
        XCTAssertEqual(outline("a\n\n<details open"), ["p a", "p <details open"])
        XCTAssertEqual(outline("<details\n  open>\nb\n</details>"), ["fold Details (p b)"])
    }

    func testManyCommentsAndCardsOnOneLine() {
        XCTAssertEqual(outline(times(1_000, "<!-- c -->") + " a\nb"), ["p a", "p b"])
        let cards = outline(times(500, "<plugin-card catalog-id=\"x\"/>") + " a\nb")
        XCTAssertEqual(cards, Array(repeating: "card x", count: 500) + ["p a", "p b"])
    }

    /// What follows a card on its line is read on its own: an open fence there doesn't take the lines below.
    func testARestOfALineIsReadOnItsOwn() {
        XCTAssertEqual(outline("<plugin-card catalog-id=\"x\"/> ```\n> a"), ["card x", "code[] ", "quote(p a)"])
    }

    func testARunOfCardsAndCommentsKeepsItsOrder() {
        let x = "<plugin-card catalog-id=\"x\"/>"
        let y = "<Plugin-Card catalog-id=\"y\"> </PLUGIN-card>"
        XCTAssertEqual(outline("\(x)<!-- a -->\(y) <!-- b --> \(x) - c\n- d"), ["card x", "card y", "card x", "0 - c", "0 - d"])
        XCTAssertEqual(outline("- a \(x)\(y) b \(x)"), ["0 - a", "card x", "card y", "p b", "card x"])
        // A comment or a card that isn't closed takes the rest of its line. Inside a text a card takes only its tag.
        XCTAssertEqual(outline("\(x) <!-- a \(y)\nb"), ["card x", "p b"])
        XCTAssertEqual(outline("\(x) <plugin-card catalog-id=\"z\"> a \(x)\nb"), ["card x", "card z", "p b"])
        XCTAssertEqual(outline("a <plugin-card catalog-id=\"z\"> b \(x)"), ["p a", "card z", "p b", "card x"])
    }

    func testManyCommentsAndCardsOnOneLineStayLinear() {
        let samples = [
            "<!-- c -->", "<agent-embed src=\"a.html\"/>", "<plugin-card catalog-id=\"x\"></plugin-card>",
            "<!-- c --> <credential-card kind=\"k\"/>", "a <agent-embed src=\"a.html\"/>", "a <agent-embed src=\"a.html\">"
        ]
        for sample in samples {
            for start in ["", "- ", "text "] {
                func time(_ count: Int) -> TimeInterval {
                    let markdown = start + String(repeating: sample, count: count) + " end"
                    let begin = Date()
                    XCTAssertFalse(AntigravityMarkdownParser.parse(markdown).isEmpty)
                    return Date().timeIntervalSince(begin)
                }
                _ = time(50)
                let small = time(500)
                let large = time(2_000)
                // Four times the text: about four times the time. Sixteen would be quadratic.
                XCTAssertLessThan(large, max(small, 0.005) * 10, start + sample)
            }
        }
    }
}
