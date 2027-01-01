import XCTest
@testable import AntigravityData

final class ChatMessageContextPreviewFormatterTests: XCTestCase {
    func testShortAssistantMarkdownPreservedCleanlyWithoutEllipsis() {
        let input = "Done! Updated `StepCellViews.swift` and verified [all checks](https://example.com)."
        let excerpt = ChatMessageContextPreviewFormatter.assistantExcerpt(from: input)

        XCTAssertEqual(excerpt, "Done! Updated StepCellViews.swift and verified all checks.")
        XCTAssertFalse(excerpt.hasSuffix("…"))
    }

    func testLongAssistantMarkdownCapsLinesAndStripsSyntaxAndEmbeds() {
        let input = """
        **Summary**: Keep the outer `iframe` fixed height and animate inner content smoothly.

        ### Why animating outer height flickers
        1. The host controls `postMessage` resize cadence.
        2. Sending `size-changed` every frame causes repeated reflows.

        <agent-embed src="file:///Users/dev/demo.html"></agent-embed>

        ### Recommended approach
        - Lock outer `<iframe height>` to `680px`
          - Smooth inner `opacity` transition
          - Zero layout jumps across tabs
        - Keep animations GPU-composited
        - Line 11 should be truncated
        - Line 12 should be truncated
        """

        let excerpt = ChatMessageContextPreviewFormatter.assistantExcerpt(
            from: input,
            maxCharacters: 420,
            maxLines: 8
        )

        XCTAssertFalse(excerpt.contains("<agent-embed"))
        XCTAssertFalse(excerpt.contains("###"))
        XCTAssertFalse(excerpt.contains("**"))
        XCTAssertFalse(excerpt.contains("`"))
        XCTAssertTrue(excerpt.contains("• Lock outer <iframe height> to 680px"))
        XCTAssertTrue(excerpt.hasSuffix("…"))
        XCTAssertLessThanOrEqual(excerpt.split(separator: "\n", omittingEmptySubsequences: false).count, 8)
        XCTAssertLessThanOrEqual(excerpt.count, 421)
    }

    func testAssistantExcerptStripsCodeFencesAndHorizontalRules() {
        let input = """
        First paragraph.

        ---

        ```swift
        let x = 1
        ```
        """

        let excerpt = ChatMessageContextPreviewFormatter.assistantExcerpt(from: input)
        XCTAssertFalse(excerpt.contains("```"))
        XCTAssertFalse(excerpt.contains("---"))
        XCTAssertTrue(excerpt.contains("First paragraph."))
        XCTAssertTrue(excerpt.contains("let x = 1"))
    }

    func testUserExcerptUsesAttachmentFallbackWhenTextEmpty() {
        XCTAssertEqual(
            ChatMessageContextPreviewFormatter.userExcerpt(
                promptText: "   ",
                attachmentCount: 1,
                isChinese: false
            ),
            "1 attachment"
        )
        XCTAssertEqual(
            ChatMessageContextPreviewFormatter.userExcerpt(
                promptText: nil,
                attachmentCount: 3,
                isChinese: true
            ),
            "3 个附件"
        )
    }

    func testUserExcerptTruncatesLongPrompt() {
        let longPrompt = String(repeating: "hello world ", count: 40)
        let excerpt = ChatMessageContextPreviewFormatter.userExcerpt(
            promptText: longPrompt,
            maxCharacters: 80,
            maxLines: 4
        )

        XCTAssertTrue(excerpt.hasSuffix("…"))
        XCTAssertLessThanOrEqual(excerpt.count, 81)
    }

    func testContextMenuEligibilityMatchesConversationalStepsOnly() {
        let userStep = CascadeStep(
            cascadeId: "c1",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Check tests"
        )
        let assistantStep = CascadeStep(
            cascadeId: "c1",
            stepIndex: 1,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "All green.")
        )
        let emptyAssistantStep = CascadeStep(
            cascadeId: "c1",
            stepIndex: 2,
            type: .plannerResponse,
            status: .inProgress,
            plannerResponse: PlannerResponsePayload(response: "")
        )
        let commandStep = CascadeStep(
            cascadeId: "c1",
            stepIndex: 3,
            type: .runCommand,
            status: .done
        )

        XCTAssertTrue(ChatMessageContextPreviewFormatter.isConversationalContextMenuStepType(userStep.type))
        XCTAssertTrue(ChatMessageContextPreviewFormatter.hasContextMenuActions(for: userStep, isRevertible: false))

        XCTAssertTrue(ChatMessageContextPreviewFormatter.isConversationalContextMenuStepType(assistantStep.type))
        XCTAssertTrue(ChatMessageContextPreviewFormatter.hasContextMenuActions(for: assistantStep, isRevertible: false))

        XCTAssertTrue(ChatMessageContextPreviewFormatter.isConversationalContextMenuStepType(emptyAssistantStep.type))
        XCTAssertFalse(ChatMessageContextPreviewFormatter.hasContextMenuActions(for: emptyAssistantStep, isRevertible: false))

        XCTAssertFalse(ChatMessageContextPreviewFormatter.isConversationalContextMenuStepType(commandStep.type))
        XCTAssertFalse(ChatMessageContextPreviewFormatter.hasContextMenuActions(for: commandStep, isRevertible: false))
    }

    func testSelectTextWordMatchesBilingualSpec() {
        XCTAssertEqual(PocketIonWords.selectText(.english), "Select text")
        XCTAssertEqual(PocketIonWords.selectText(.zhHans), "选择文本")
    }
}
