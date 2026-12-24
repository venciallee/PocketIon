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

        // The shortest of five: a single one also counts a moment in which something else used the machine.
        var elapsedMs = Double.infinity
        for _ in 1...5 {
            let start = CFAbsoluteTimeGetCurrent()
            XCTAssertTrue(LongText.isLong(oneMb, columns: 36, limit: 20))
            elapsedMs = min(elapsedMs, (CFAbsoluteTimeGetCurrent() - start) * 1000.0)
        }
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

    func testExtractLongPasteHandlesPositionsSelectionAndIgnoresManualTyping() {
        let longBlock = (1...25).map { "Synthetic paste line \($0)" }.joined(separator: "\n")

        let intoEmpty = LongText.extractLongPaste(
            previous: "",
            updated: longBlock,
            columns: 36,
            limit: 14
        )
        XCTAssertNotNil(intoEmpty)
        XCTAssertEqual(intoEmpty?.card.text, longBlock)
        XCTAssertEqual(intoEmpty?.remainingText, "")
        XCTAssertEqual(intoEmpty?.cursorOffset, 0)
        XCTAssertEqual(intoEmpty?.card.size, LongTextSize(count: 25, unit: .lines))

        let withBefore = LongText.extractLongPaste(
            previous: "Check this: ",
            updated: "Check this: \(longBlock)",
            columns: 36,
            limit: 14
        )
        XCTAssertNotNil(withBefore)
        XCTAssertEqual(withBefore?.card.text, longBlock)
        XCTAssertEqual(withBefore?.remainingText, "Check this: ")
        XCTAssertEqual(withBefore?.cursorOffset, "Check this: ".utf16.count)

        let withAfter = LongText.extractLongPaste(
            previous: " please explain",
            updated: "\(longBlock) please explain",
            columns: 36,
            limit: 14
        )
        XCTAssertNotNil(withAfter)
        XCTAssertEqual(withAfter?.card.text, longBlock)
        XCTAssertEqual(withAfter?.remainingText, " please explain")
        XCTAssertEqual(withAfter?.cursorOffset, 0)

        let withBoth = LongText.extractLongPaste(
            previous: "Before  After",
            updated: "Before \(longBlock) After",
            columns: 36,
            limit: 14
        )
        XCTAssertNotNil(withBoth)
        XCTAssertEqual(withBoth?.card.text, longBlock)
        XCTAssertEqual(withBoth?.remainingText, "Before  After")
        XCTAssertEqual(withBoth?.cursorOffset, "Before ".utf16.count)

        let replaced = LongText.extractLongPaste(
            previous: "Start [SELECTED] End",
            updated: "Start \(longBlock) End",
            columns: 36,
            limit: 14
        )
        XCTAssertNotNil(replaced)
        XCTAssertEqual(replaced?.card.text, longBlock)
        XCTAssertEqual(replaced?.remainingText, "Start  End")
        XCTAssertEqual(replaced?.cursorOffset, "Start ".utf16.count)

        let atLimit = (1...14).map { "line \($0)" }.joined(separator: "\n")
        XCTAssertNil(
            LongText.extractLongPaste(
                previous: atLimit,
                updated: "\(atLimit)\n",
                columns: 36,
                limit: 14
            )
        )
        XCTAssertNil(
            LongText.extractLongPaste(
                previous: "\(atLimit)\n",
                updated: "\(atLimit)\nx",
                columns: 36,
                limit: 14
            )
        )

        let shortPaste = (1...5).map { "short \($0)" }.joined(separator: "\n")
        XCTAssertNil(
            LongText.extractLongPaste(
                previous: "",
                updated: shortPaste,
                columns: 36,
                limit: 14
            )
        )
    }

    func testAssemblePromptAndPastedTextChipRoundTrip() {
        let cardA = (1...25).map { "Card A line \($0)" }.joined(separator: "\n")
        let cardB = "/plan\n" + (2...25).map { "Card B line \($0)" }.joined(separator: "\n")

        let cardAndWords = LongText.assemblePrompt(
            typedText: "Summarize this",
            pastedTexts: [cardA],
            limit: 14
        )
        XCTAssertEqual(cardAndWords.fullPromptText, "\(cardA)\n\nSummarize this")
        XCTAssertEqual(cardAndWords.pastedTextItems, ["\(cardA)\n\n"])
        XCTAssertEqual(cardAndWords.typedText, "Summarize this")
        XCTAssertEqual(cardAndWords.orderedTextItems, [.text("\(cardA)\n\n"), .text("Summarize this")])

        let twoCards = LongText.assemblePrompt(
            typedText: "",
            pastedTexts: [cardA, cardB],
            limit: 14
        )
        XCTAssertEqual(twoCards.fullPromptText, "\(cardA)\n\n\(cardB)")
        XCTAssertEqual(twoCards.pastedTextItems, ["\(cardA)\n\n", cardB])
        XCTAssertEqual(twoCards.orderedTextItems, [.text("\(cardA)\n\n"), .text(cardB)])

        let sample = "Synthetic Header — 中文 🚀\n" + (2...25).map { "row \($0)" }.joined(separator: "\n")
        let chip = ComposerAttachmentChip.pastedText(id: "pasted-1", text: sample)
        XCTAssertEqual(chip.kind, .pastedText)
        XCTAssertTrue(chip.isPastedText)
        XCTAssertEqual(chip.mimeType, "text/plain")
        XCTAssertEqual(chip.label, LongText.title(sample))
        XCTAssertEqual(chip.decodedPastedText, sample)
        XCTAssertNil(StepMediaAttachment.fromComposerChip(chip))
    }

    func testRpcAndDirectOnePlatformEncodersTreatPastedTextAsTextNeverMedia() {
        let cardA = (1...25).map { "Synthetic log A line \($0)" }.joined(separator: "\n")
        let cardB = (1...25).map { "Synthetic log B line \($0)" }.joined(separator: "\n")
        let slashCard = "/plan\n" + (2...25).map { "Do not run slash line \($0)" }.joined(separator: "\n")
        let chipA = ComposerAttachmentChip.pastedText(id: "p-a", text: cardA)
        let chipB = ComposerAttachmentChip.pastedText(id: "p-b", text: cardB)
        let slashChip = ComposerAttachmentChip.pastedText(id: "p-slash", text: slashCard)
        let img = ComposerAttachmentChip(
            id: "img-1",
            kind: .imageScreenshot,
            label: "sample.png",
            targetUri: "file:///tmp/sample.png",
            mimeType: "image/png",
            inlineBase64Data: "iVBORw0KGgo="
        )

        let cardAndWords = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: "Please summarize",
            attachments: [chipA]
        )
        XCTAssertEqual(cardAndWords.items.count, 2)
        XCTAssertEqual(cardAndWords.items[0].objectValue?["text"]?.stringValue, "\(cardA)\n\n")
        XCTAssertEqual(cardAndWords.items[1].objectValue?["text"]?.stringValue, "Please summarize")
        XCTAssertTrue(cardAndWords.mediaItems.isEmpty)

        let twoCards = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: "",
            attachments: [chipA, chipB]
        )
        XCTAssertEqual(twoCards.items.count, 2)
        XCTAssertEqual(twoCards.items[0].objectValue?["text"]?.stringValue, "\(cardA)\n\n")
        XCTAssertEqual(twoCards.items[1].objectValue?["text"]?.stringValue, cardB)
        XCTAssertTrue(twoCards.mediaItems.isEmpty)

        let onlyCard = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: "",
            attachments: [chipA]
        )
        XCTAssertEqual(onlyCard.items.count, 1)
        XCTAssertEqual(onlyCard.items[0].objectValue?["text"]?.stringValue, cardA)
        XCTAssertFalse(onlyCard.items.contains { ($0.objectValue?["text"]?.stringValue ?? "").localizedCaseInsensitiveContains("Inspect attached context") })
        XCTAssertTrue(onlyCard.mediaItems.isEmpty)

        let slashEncoded = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: "",
            attachments: [slashChip]
        )
        XCTAssertEqual(slashEncoded.items.count, 1)
        XCTAssertEqual(slashEncoded.items[0].objectValue?["text"]?.stringValue, slashCard)
        XCTAssertNil(slashEncoded.items[0].objectValue?["item"])
        XCTAssertTrue(slashEncoded.mediaItems.isEmpty)

        let cardAndPicture = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: "Compare",
            attachments: [chipA, img]
        )
        XCTAssertEqual(cardAndPicture.items.count, 2)
        XCTAssertEqual(cardAndPicture.mediaItems.count, 1)
        XCTAssertEqual(cardAndPicture.mediaItems[0].objectValue?["mimeType"]?.stringValue, "image/png")

        let directData = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId: "cas-1",
            messageText: "Compare",
            attachments: [chipA, img]
        )
        let directText = String(decoding: directData, as: UTF8.self)
        XCTAssertTrue(directText.contains("Synthetic log A line 1"))
        XCTAssertTrue(directText.contains("Compare"))
        XCTAssertTrue(directText.contains("image/png"))
        XCTAssertFalse(directText.contains("text/plain"))
        XCTAssertFalse(directText.contains("Inspect attached context"))
    }

    func testEchoReconciliationMatchesItemsHostJoinedTextHostQueueAndOfflineRestart() {
        let longLog = (1...25).map { "2026-12-22T10:00:\(String(format: "%02d", $0))Z synthetic worker event \($0)" }.joined(separator: "\n")
        let typedWords = "Find the root cause"
        let chip = ComposerAttachmentChip.pastedText(id: "p-1", text: longLog)
        let assembled = LongText.assemblePrompt(typedText: typedWords, pastedTexts: [longLog])
        let nonPastedMedia = [chip].compactMap { StepMediaAttachment.fromComposerChip($0) }
        XCTAssertTrue(nonPastedMedia.isEmpty)

        let optimistic = CascadeStep(
            cascadeId: "cas-echo-1",
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: assembled.fullPromptText,
            userInputItems: assembled.orderedTextItems,
            attachedMedia: nonPastedMedia,
            clientMessageId: "client-long-1",
            isOptimisticLocal: true
        )
        let pending = PendingMessageRecord(
            identity: MessageIdentity(
                clientMessageId: "client-long-1",
                cascadeId: "cas-echo-1",
                createdAtMs: 1_000,
                sendSequence: 1,
                localDisplayId: "local-long-1"
            ),
            baselineMaxStepIndex: 1,
            normalizedPrompt: MessageEchoReconciler.normalizePrompt(assembled.fullPromptText),
            attachmentSignature: AttachmentMatchSignature.fromStep(optimistic),
            isBrandNewSession: false,
            deliveryState: .sending,
            step: optimistic,
            expiresAt: Date(timeIntervalSince1970: 60)
        )

        let serverWithItems = CascadeStep(
            cascadeId: "cas-echo-1",
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: assembled.fullPromptText,
            userInputItems: [.text("\(longLog)\n\n"), .text(typedWords)]
        )
        let resItems = MessageEchoReconciler.reconcile(
            cascadeId: "cas-echo-1",
            confirmedServerSteps: [serverWithItems],
            pendingMessages: [pending],
            confirmedMappings: [:],
            source: .streamDelta,
            now: Date(timeIntervalSince1970: 2)
        )
        XCTAssertEqual(resItems.presentationSteps.count, 1)
        XCTAssertTrue(resItems.remainingPending.isEmpty)
        XCTAssertTrue(resItems.newlyConfirmedClientMessageIds.contains("client-long-1"))

        let serverJoinedOnly = CascadeStep(
            cascadeId: "cas-echo-1",
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: "\(longLog)\n\(typedWords)",
            userInputItems: []
        )
        let resJoined = MessageEchoReconciler.reconcile(
            cascadeId: "cas-echo-1",
            confirmedServerSteps: [serverJoinedOnly],
            pendingMessages: [pending],
            confirmedMappings: [:],
            source: .streamDelta,
            now: Date(timeIntervalSince1970: 2)
        )
        XCTAssertEqual(resJoined.presentationSteps.count, 1)
        XCTAssertTrue(resJoined.remainingPending.isEmpty)
        XCTAssertTrue(resJoined.newlyConfirmedClientMessageIds.contains("client-long-1"))

        let cardOnly = LongText.assemblePrompt(typedText: "", pastedTexts: [longLog])
        let queuedOptimistic = CascadeStep(
            cascadeId: "cas-queue-1",
            stepIndex: 4,
            type: .userInput,
            status: .pending,
            userInput: cardOnly.fullPromptText,
            userInputItems: cardOnly.orderedTextItems,
            isQueuedInOutbox: true,
            clientMessageId: "client-queued-card",
            isOptimisticLocal: true
        )
        let queuedPending = PendingMessageRecord(
            identity: MessageIdentity(
                clientMessageId: "client-queued-card",
                cascadeId: "cas-queue-1",
                createdAtMs: 5_000,
                sendSequence: 2,
                localDisplayId: "local-queued-card"
            ),
            baselineMaxStepIndex: 3,
            normalizedPrompt: MessageEchoReconciler.normalizePrompt(cardOnly.fullPromptText),
            attachmentSignature: AttachmentMatchSignature.fromStep(queuedOptimistic),
            isBrandNewSession: false,
            deliveryState: .pending,
            step: queuedOptimistic,
            expiresAt: Date(timeIntervalSince1970: 120)
        )
        let serverCardOnly = CascadeStep(
            cascadeId: "cas-queue-1",
            stepIndex: 4,
            type: .userInput,
            status: .done,
            userInput: longLog,
            userInputItems: [.text(longLog)]
        )
        let resQueued = MessageEchoReconciler.reconcile(
            cascadeId: "cas-queue-1",
            confirmedServerSteps: [serverCardOnly],
            pendingMessages: [queuedPending],
            confirmedMappings: [:],
            source: .streamDelta,
            now: Date(timeIntervalSince1970: 15)
        )
        XCTAssertEqual(resQueued.presentationSteps.count, 1)
        XCTAssertTrue(resQueued.remainingPending.isEmpty)
        XCTAssertTrue(resQueued.newlyConfirmedClientMessageIds.contains("client-queued-card"))
    }
}
