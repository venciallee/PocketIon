import XCTest
@testable import AntigravityData

final class SafeTextChunkerTests: XCTestCase {
    func testShortPlainTextUsesSingleChunkFastPath() {
        let short = "Hello PocketIon\nSecond line"
        let chunks = SafeTextChunker.splitPlainText(short)
        XCTAssertEqual(chunks, [short])
    }

    func testLongMultilineLogSplitsBelowCoreAnimationHeightLimit() {
        let lines = (0..<260).map { idx in
            "2026-12-22 07:54:00.000 sample-app[1234:\(idx)] non-launching port is incompatible with service identifier \"com.example.demo.service\""
        }
        let logText = lines.joined(separator: "\n")

        let chunks = SafeTextChunker.splitPlainText(logText)

        XCTAssertGreaterThan(chunks.count, 10)
        for chunk in chunks {
            let chunkLines = chunk.split(separator: "\n", omittingEmptySubsequences: false)
            XCTAssertLessThanOrEqual(chunkLines.count, SafeTextChunker.defaultMaxLines)
            XCTAssertLessThanOrEqual(chunk.count, SafeTextChunker.defaultMaxCharacters)
        }
        XCTAssertEqual(chunks.joined(separator: "\n"), logText)
    }

    func testSingleLongUnbrokenLineSplitsCleanlyWithoutLosingCharacters() {
        let longLine = String(repeating: "token_alpha_beta_gamma ", count: 140)
        let chunks = SafeTextChunker.splitPlainText(longLine)

        XCTAssertGreaterThan(chunks.count, 3)
        for chunk in chunks {
            XCTAssertLessThanOrEqual(chunk.count, SafeTextChunker.defaultMaxCharacters)
        }
        XCTAssertEqual(chunks.joined(), longLine)
    }

    func testMarkdownParagraphLogSplitsIntoBoundedInlineChunksPreservingContent() {
        let logLines = (0..<220).map { idx in
            "[line-\(idx)] client_check_path: `/Users/dev/sample/Service\(idx).swift` status=timeout err=request_timed_out"
        }
        let markdown = logLines.joined(separator: "\n")
        let blocks = AntigravityMarkdownParser.parse(markdown)

        // Consecutive non-blank log lines collapse into a single paragraph block in GFM.
        XCTAssertEqual(blocks.count, 1)
        guard case .paragraph(_, let inlines) = blocks[0] else {
            XCTFail("Expected single paragraph block for consecutive log lines")
            return
        }

        let chunks = SafeTextChunker.splitInlineNodes(inlines)
        XCTAssertGreaterThan(chunks.count, 8)
        for chunk in chunks {
            let plain = chunk.map(\.plainText).joined()
            XCTAssertLessThanOrEqual(plain.count, SafeTextChunker.defaultMaxCharacters)
            let lineCount = plain.split(separator: "\n", omittingEmptySubsequences: false).count
            XCTAssertLessThanOrEqual(lineCount, SafeTextChunker.defaultMaxLines)
        }

        let reconstructed = chunks.map { $0.map(\.plainText).joined() }.joined(separator: "\n")
        XCTAssertEqual(reconstructed, inlines.map(\.plainText).joined())
    }

    func testStyledMultilineInlineContainerSplitsPreservingStyle() {
        var children: [MarkdownInline] = []
        for idx in 0..<45 {
            if idx > 0 { children.append(.softBreak) }
            children.append(.text("bold line \(idx) with sample diagnostic payload"))
        }
        let chunks = SafeTextChunker.splitInlineNodes([.strong(children)])

        XCTAssertGreaterThan(chunks.count, 2)
        for chunk in chunks {
            XCTAssertTrue(
                chunk.contains(where: {
                    if case .strong = $0 { return true }
                    return false
                }),
                "Each chunk from a styled container should preserve its .strong wrapper"
            )
            XCTAssertLessThanOrEqual(chunk.map(\.plainText).joined().count, SafeTextChunker.defaultMaxCharacters)
        }
    }

    func testPromptSegmentsWithInlineCapsulesSplitSafely() {
        let logLines = (0..<180).map { idx in
            "trace[\(idx)]: reconnect probe timed out after 8004ms on target=sample-host"
        }
        let prompt = "/debug @sample-svc " + logLines.joined(separator: "\n")
        let parsed = UserPromptCapsuleParser.parse(
            promptText: prompt,
            attachedMentions: ["sample-svc"]
        )
        XCTAssertTrue(parsed.hasInlineCapsules)

        let chunks = SafeTextChunker.splitPromptSegments(parsed.segments)
        XCTAssertGreaterThan(chunks.count, 8)
        XCTAssertTrue(
            chunks[0].contains(where: {
                if case .capsule = $0 { return true }
                return false
            }),
            "Leading inline capsules must stay attached to the first chunk"
        )
        for chunk in chunks {
            let textLen = chunk.reduce(0) { acc, seg in
                switch seg {
                case .text(let s): return acc + s.count
                case .capsule(let c): return acc + c.label.count + 4
                }
            }
            XCTAssertLessThanOrEqual(textLen, SafeTextChunker.defaultMaxCharacters)
        }
    }

    func testCodeBlockChunkingBoundsLinesAndCharacters() {
        let codeLines = (0..<240).map { idx in
            "func sampleHandler\(idx)(input: String) -> Int { return input.count + \(idx) }"
        }
        let code = codeLines.joined(separator: "\n")
        let chunks = SafeTextChunker.splitPlainText(
            code,
            maxLines: SafeTextChunker.codeBlockMaxLines,
            maxCharacters: SafeTextChunker.codeBlockMaxCharacters
        )

        XCTAssertGreaterThanOrEqual(chunks.count, 6)
        for chunk in chunks {
            XCTAssertLessThanOrEqual(
                chunk.split(separator: "\n", omittingEmptySubsequences: false).count,
                SafeTextChunker.codeBlockMaxLines
            )
            XCTAssertLessThanOrEqual(chunk.count, SafeTextChunker.codeBlockMaxCharacters)
        }
        XCTAssertEqual(chunks.joined(separator: "\n"), code)
    }
}
