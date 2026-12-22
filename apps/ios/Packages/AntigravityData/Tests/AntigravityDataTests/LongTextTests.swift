import AntigravityData
import Foundation
import XCTest

final class LongTextTests: XCTestCase {

    func testLineLimitMatchesGoldenRatioFormulaAcrossScreenHeights() {
        // iPhone SE (667pt): floor((667 * 0.382 - 20) / 21) = 11
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 667, linePitch: LongText.iOSLinePitch), 11)
        // Android 800dp: floor((800 * 0.382 - 20) / 24) = 11
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 800, linePitch: LongText.androidLinePitch), 11)
        // iPhone 15/16 (852pt): floor((852 * 0.382 - 20) / 21) = 14
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 852, linePitch: LongText.iOSLinePitch), 14)
        // Android 915dp: floor((915 * 0.382 - 20) / 24) = 13
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 915, linePitch: LongText.androidLinePitch), 13)
        // iPhone 16 Pro Max (956pt): floor((956 * 0.382 - 20) / 21) = 16
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 956, linePitch: LongText.iOSLinePitch), 16)
        // iPad 11" (1194pt): floor((1194 * 0.382 - 20) / 21) = 20
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 1194, linePitch: LongText.iOSLinePitch), 20)
        // Tiny viewport clamps to minLines = 8
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 320, linePitch: LongText.iOSLinePitch), 8)
        XCTAssertEqual(LongText.lineLimit(portraitScreenHeight: 0, linePitch: LongText.androidLinePitch), 8)
    }

    func testIsLongRespectsLimitBoundariesAndColumnWidths() {
        let twentyLines = (1...20).map { "line \($0)" }.joined(separator: "\n")
        let twentyOneLines = (1...21).map { "line \($0)" }.joined(separator: "\n")
        XCTAssertFalse(LongText.isLong(twentyLines, columns: 36, limit: 20))
        XCTAssertTrue(LongText.isLong(twentyOneLines, columns: 36, limit: 20))

        // Leading and trailing blank lines are ignored
        let paddedTwentyLines = "\n\n   \n\(twentyLines)\n\n  \n"
        XCTAssertFalse(LongText.isLong(paddedTwentyLines, columns: 36, limit: 20))

        // Single line of 36 * limit ASCII vs 36 * limit + 1 ASCII
        let exactAscii = String(repeating: "a", count: 36 * 20)
        let overAscii = String(repeating: "a", count: 36 * 20 + 1)
        XCTAssertFalse(LongText.isLong(exactAscii, columns: 36, limit: 20))
        XCTAssertTrue(LongText.isLong(overAscii, columns: 36, limit: 20))

        // Single line of 18 * limit CJK vs 18 * limit + 1 CJK (2 columns per CJK char)
        let exactCjk = String(repeating: "汉", count: 18 * 20)
        let overCjk = String(repeating: "汉", count: 18 * 20 + 1)
        XCTAssertFalse(LongText.isLong(exactCjk, columns: 36, limit: 20))
        XCTAssertTrue(LongText.isLong(overCjk, columns: 36, limit: 20))

        // Emoji count as 2 columns each (18 emoji = 36 cols = 1 line)
        let exactEmoji = String(repeating: "🚀", count: 18 * 14)
        let overEmoji = String(repeating: "🚀", count: 18 * 14 + 1)
        XCTAssertFalse(LongText.isLong(exactEmoji, columns: 36, limit: 14))
        XCTAssertTrue(LongText.isLong(overEmoji, columns: 36, limit: 14))

        // Watch parameters: columns = 21, limit = 10
        let watchExact = (1...10).map { _ in String(repeating: "x", count: 21) }.joined(separator: "\n")
        let watchOver = (1...11).map { _ in String(repeating: "x", count: 21) }.joined(separator: "\n")
        XCTAssertFalse(LongText.isLong(watchExact, columns: 21, limit: 10))
        XCTAssertTrue(LongText.isLong(watchOver, columns: 21, limit: 10))
    }

    func testIsLongEarlyStopsOnOneMegabyteLogWithinFiveMilliseconds() {
        let line = "2026-12-22T10:00:00Z INFO worker=42 Synthetic log payload line for throughput check\n"
        let repeatCount = (1_048_576 / line.utf8.count) + 1
        let oneMb = String(repeating: line, count: repeatCount)
        XCTAssertGreaterThanOrEqual(oneMb.utf8.count, 1_048_576)

        let start = CFAbsoluteTimeGetCurrent()
        XCTAssertTrue(LongText.isLong(oneMb, columns: 36, limit: 20))
        let elapsedMs = (CFAbsoluteTimeGetCurrent() - start) * 1000.0
        XCTAssertLessThan(elapsedMs, 5.0, "Expected 1 MB isLong check < 5 ms, took \(elapsedMs) ms")
    }

    func testTitleStripsMarkdownPrefixesFormattingLinksAndSkipsPunctuationOnlyLines() {
        XCTAssertEqual(
            LongText.title("# Title with **bold**\nSecond line"),
            "Title with bold"
        )
        XCTAssertEqual(
            LongText.title("---\n\n> - [Release Guide](https://example.com/guide) for `Build 42`"),
            "Release Guide for Build 42"
        )
        let overlong = "# " + String(repeating: "word ", count: 40)
        let extracted = LongText.title(overlong)
        XCTAssertLessThanOrEqual(extracted.count, LongText.maxTitleLength)
        XCTAssertTrue(extracted.hasPrefix("word word"))
    }

    func testSizeFormatsLinesAndWordsInEnglishAndChinese() {
        let log214 = (1...214).map { "line \($0)" }.joined(separator: "\n")
        let lineSize = LongText.size(log214)
        XCTAssertEqual(lineSize, LongTextSize(count: 214, unit: .lines))
        XCTAssertEqual(lineSize.formatted(isChinese: false), "214 lines")
        XCTAssertEqual(lineSize.formatted(isChinese: true), "214 行")
        XCTAssertEqual(lineSize.subtitle(isChinese: false), "Text · 214 lines")
        XCTAssertEqual(lineSize.subtitle(isChinese: true), "文本 · 214 行")

        let prose = "hello world 你好世界"
        let wordSize = LongText.size(prose)
        XCTAssertEqual(wordSize, LongTextSize(count: 6, unit: .words))
        XCTAssertEqual(wordSize.formatted(isChinese: false), "6 words")
        XCTAssertEqual(wordSize.formatted(isChinese: true), "6 字")

        XCTAssertEqual(LongTextSize(count: 1240, unit: .words).formatted(isChinese: false), "1,240 words")
        XCTAssertEqual(LongTextSize(count: 1240, unit: .words).formatted(isChinese: true), "1,240 字")
    }

    func testLayoutDistinguishesMarkdownMonoAndProse() {
        // YAML with single `#` comments and `-` list items is NOT Markdown -> .mono
        var yamlLines = ["# Synthetic deployment config"]
        for i in 1...25 {
            yamlLines.append("- service_\(i): enabled")
        }
        let yaml = yamlLines.joined(separator: "\n")
        XCTAssertEqual(LongText.layout(yaml), .mono)

        // Markdown with >= 2 distinct signals (`##` heading + `**bold**`)
        let md = "## Overview\n\nThis has **bold** text and [a link](https://example.com)."
        XCTAssertEqual(LongText.layout(md), .markdown)

        // Single-paragraph long prose -> .prose
        let prose = String(repeating: "This is a long continuous paragraph without line breaks. ", count: 20)
        XCTAssertEqual(LongText.layout(prose), .prose)
    }

    func testSplitHandlesStructuredItemsAndPlainPromptText() {
        let longA = (1...30).map { "Synthetic log A line \($0)" }.joined(separator: "\n")
        let longB = (1...30).map { "Synthetic log B line \($0)" }.joined(separator: "\n")

        // 1. One long item -> one card, no bubble
        let oneLong = LongText.split(
            promptText: longA,
            userInputItems: [.text(longA)],
            limit: 14
        )
        XCTAssertEqual(oneLong.cards.count, 1)
        XCTAssertFalse(oneLong.hasBubbleContent)
        XCTAssertNil(oneLong.bubblePromptText)

        // 2. Long then short -> card + bubble with short text
        let longThenShort = LongText.split(
            promptText: "\(longA)\nPlease inspect",
            userInputItems: [.text(longA), .text("Please inspect")],
            limit: 14
        )
        XCTAssertEqual(longThenShort.cards.count, 1)
        XCTAssertTrue(longThenShort.hasBubbleContent)
        XCTAssertEqual(longThenShort.bubblePromptText, "Please inspect")

        // 3. `/plan` + long -> card + bubble with `/plan`
        let planPlusLong = LongText.split(
            promptText: "/plan\n\(longA)",
            userInputItems: [.scope(.slashCommand, label: "/plan"), .text(longA)],
            limit: 14
        )
        XCTAssertEqual(planPlusLong.cards.count, 1)
        XCTAssertTrue(planPlusLong.hasBubbleContent)
        XCTAssertEqual(planPlusLong.bubblePromptText, "/plan")

        // Also works without structured items
        let planPlain = LongText.split(promptText: "/plan\n\(longA)", limit: 14)
        XCTAssertEqual(planPlain.cards.count, 1)
        XCTAssertEqual(planPlain.bubblePromptText, "/plan")

        // 4. Two long items -> two cards in order, no bubble
        let twoLong = LongText.split(
            promptText: "\(longA)\n\(longB)",
            userInputItems: [.text(longA), .text(longB)],
            limit: 14
        )
        XCTAssertEqual(twoLong.cards.count, 2)
        XCTAssertEqual(twoLong.cards[0].title, "Synthetic log A line 1")
        XCTAssertEqual(twoLong.cards[1].title, "Synthetic log B line 1")
        XCTAssertFalse(twoLong.hasBubbleContent)

        // 5. No items: short stays bubble, long becomes single card
        let shortPlain = LongText.split(promptText: "Short question", limit: 14)
        XCTAssertTrue(shortPlain.cards.isEmpty)
        XCTAssertEqual(shortPlain.bubblePromptText, "Short question")

        let longPlain = LongText.split(promptText: longA, limit: 14)
        XCTAssertEqual(longPlain.cards.count, 1)
        XCTAssertFalse(longPlain.hasBubbleContent)

        // 6. Dynamic limit propagates into card size and mono layout (e.g. 17-line log at limit = 14)
        let log17 = (1...17).map { "2026-12-22 INFO worker step \($0)" }.joined(separator: "\n")
        let split17 = LongText.split(promptText: log17, limit: 14)
        XCTAssertEqual(split17.cards.count, 1)
        XCTAssertEqual(split17.cards[0].size, LongTextSize(count: 17, unit: .lines))
        XCTAssertEqual(split17.cards[0].layout, .mono)

        // Single-line preview: typed words if present, else card title
        XCTAssertEqual(
            LongText.singleLinePreview(
                promptText: "\(longA)\nPlease inspect",
                userInputItems: [.text(longA), .text("Please inspect")],
                limit: 14
            ),
            "Please inspect"
        )
        XCTAssertEqual(
            LongText.singleLinePreview(promptText: longA, limit: 14),
            "Synthetic log A line 1"
        )
    }
}
