import XCTest
@testable import AntigravityData

final class ComposerModelChipTests: XCTestCase {
    func testTwoStateComposerExpansionRules() {
        XCTAssertFalse(
            ComposerModelChipFormatting.isComposerExpanded(
                isInputFocused: false,
                draftText: "",
                hasAttachmentsOrWorkflow: false,
                isVoiceActive: false
            )
        )
        XCTAssertFalse(
            ComposerModelChipFormatting.isComposerExpanded(
                isInputFocused: false,
                draftText: "   \n ",
                hasAttachmentsOrWorkflow: false,
                isVoiceActive: false
            )
        )
        XCTAssertTrue(
            ComposerModelChipFormatting.isComposerExpanded(
                isInputFocused: true,
                draftText: "",
                hasAttachmentsOrWorkflow: false,
                isVoiceActive: false
            )
        )
        XCTAssertTrue(
            ComposerModelChipFormatting.isComposerExpanded(
                isInputFocused: false,
                draftText: "Now add a retry budget",
                hasAttachmentsOrWorkflow: false,
                isVoiceActive: false
            )
        )
        XCTAssertTrue(
            ComposerModelChipFormatting.isComposerExpanded(
                isInputFocused: false,
                draftText: "",
                hasAttachmentsOrWorkflow: true,
                isVoiceActive: false
            )
        )
        XCTAssertTrue(
            ComposerModelChipFormatting.isComposerExpanded(
                isInputFocused: false,
                draftText: "",
                hasAttachmentsOrWorkflow: false,
                isVoiceActive: true
            )
        )
    }

    func testPlaceholderHidesDuringIMEMarkedTextComposition() {
        // Empty input with no IME composition shows placeholder.
        XCTAssertTrue(
            ComposerModelChipFormatting.shouldShowPlaceholder(
                isDraftEmpty: true,
                hasMarkedText: false,
                isVoiceActive: false
            )
        )
        // Active IME pre-edit (e.g. Chinese Pinyin markedTextRange) must hide placeholder even while draft is still empty.
        XCTAssertFalse(
            ComposerModelChipFormatting.shouldShowPlaceholder(
                isDraftEmpty: true,
                hasMarkedText: true,
                isVoiceActive: false
            )
        )
        // Committed draft hides placeholder even after marked text clears.
        XCTAssertFalse(
            ComposerModelChipFormatting.shouldShowPlaceholder(
                isDraftEmpty: false,
                hasMarkedText: false,
                isVoiceActive: false
            )
        )
        // Active voice dictation always hides placeholder.
        XCTAssertFalse(
            ComposerModelChipFormatting.shouldShowPlaceholder(
                isDraftEmpty: true,
                hasMarkedText: false,
                isVoiceActive: true
            )
        )
    }

    func testModelChipFormattingAndAccessibilityLabel() {
        let neon = CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            displayName: "Gemini 4 Neon",
            effort: .high,
            supportedEfforts: [.low, .medium, .high, .extra]
        )
        let partsEn = ComposerModelChipFormatting.formatParts(for: neon, language: .english)
        XCTAssertEqual(partsEn, ComposerModelChipParts(modelName: "Gemini 4 Neon", effortLabel: "High"))
        XCTAssertEqual(
            ComposerModelChipFormatting.accessibilityLabel(for: partsEn, language: .english),
            "Model: Gemini 4 Neon, thinking High. Change model"
        )

        let partsZh = ComposerModelChipFormatting.formatParts(for: neon, language: .zhHans)
        XCTAssertEqual(partsZh, ComposerModelChipParts(modelName: "Gemini 4 Neon", effortLabel: "高"))
        XCTAssertEqual(
            ComposerModelChipFormatting.accessibilityLabel(for: partsZh, language: .zhHans),
            "模型：Gemini 4 Neon，思考强度 高。切换模型"
        )

        let noEffort = CascadeModelConfig(
            modelId: "MODEL_SIMPLE",
            displayName: "Gemini 4 Carbon",
            effort: .medium,
            supportedEfforts: []
        )
        let noEffortParts = ComposerModelChipFormatting.formatParts(for: noEffort, language: .english)
        XCTAssertEqual(noEffortParts, ComposerModelChipParts(modelName: "Gemini 4 Carbon", effortLabel: nil))
        XCTAssertEqual(
            ComposerModelChipFormatting.accessibilityLabel(for: noEffortParts, language: .english),
            "Model: Gemini 4 Carbon. Change model"
        )
    }

    func testLongModelNamePreservesFullNameAndEffortParts() {
        let longModel = CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_4_ULTRA_EXTENDED",
            displayName: "Gemini 4 Ultra Preview Extended",
            effort: .high,
            supportedEfforts: [.low, .medium, .high]
        )
        let partsEn = ComposerModelChipFormatting.formatParts(for: longModel, language: .english)
        XCTAssertEqual(
            partsEn,
            ComposerModelChipParts(modelName: "Gemini 4 Ultra Preview Extended", effortLabel: "High")
        )
        XCTAssertEqual(
            ComposerModelChipFormatting.accessibilityLabel(for: partsEn, language: .english),
            "Model: Gemini 4 Ultra Preview Extended, thinking High. Change model"
        )

        let partsZh = ComposerModelChipFormatting.formatParts(for: longModel, language: .zhHans)
        XCTAssertEqual(
            partsZh,
            ComposerModelChipParts(modelName: "Gemini 4 Ultra Preview Extended", effortLabel: "高")
        )
    }

    func testInlineSizingPolicyProposalWidthGuardsNonFiniteAndZeroProbes() {
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(nil))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(0))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(1))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(-24))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(.infinity))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(-.infinity))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedProposalWidth(.nan))

        XCTAssertEqual(ComposerInlineSizingPolicy.resolvedProposalWidth(268), 268)
        XCTAssertEqual(ComposerInlineSizingPolicy.resolvedProposalWidth(338), 338)
    }

    func testInlineSizingPolicyContainerWidthSyncAndSpeculativeProbes() {
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedContainerWidth(boundsWidth: 0, horizontalInsets: 0))
        XCTAssertNil(ComposerInlineSizingPolicy.resolvedContainerWidth(boundsWidth: 12, horizontalInsets: 12))
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolvedContainerWidth(boundsWidth: 338, horizontalInsets: 0),
            338
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolvedContainerWidth(boundsWidth: 338, horizontalInsets: 8),
            330
        )

        // Drifted/narrow container widths (e.g. 0, 92, or pre-expansion 268) must resync to 338.
        XCTAssertTrue(
            ComposerInlineSizingPolicy.needsContainerWidthSync(
                currentContainerWidth: 0,
                targetContainerWidth: 338
            )
        )
        XCTAssertTrue(
            ComposerInlineSizingPolicy.needsContainerWidthSync(
                currentContainerWidth: 92,
                targetContainerWidth: 338
            )
        )
        XCTAssertTrue(
            ComposerInlineSizingPolicy.needsContainerWidthSync(
                currentContainerWidth: 268,
                targetContainerWidth: 338
            )
        )
        XCTAssertTrue(
            ComposerInlineSizingPolicy.needsContainerWidthSync(
                currentContainerWidth: .nan,
                targetContainerWidth: 338
            )
        )
        // Matching width within 0.5pt skips redundant TextKit 2 invalidation on keystrokes.
        XCTAssertFalse(
            ComposerInlineSizingPolicy.needsContainerWidthSync(
                currentContainerWidth: 337.7,
                targetContainerWidth: 338
            )
        )

        // Before initial layout (boundsWidth == 0), concrete proposals are not speculative.
        XCTAssertFalse(
            ComposerInlineSizingPolicy.isSpeculativeWidthProbe(probeWidth: 268, boundsWidth: 0)
        )
        // Matching bounds width is not speculative.
        XCTAssertFalse(
            ComposerInlineSizingPolicy.isSpeculativeWidthProbe(probeWidth: 338, boundsWidth: 338)
        )
        // Different probe width while already laid out is speculative and must restore textContainer.
        XCTAssertTrue(
            ComposerInlineSizingPolicy.isSpeculativeWidthProbe(probeWidth: 92, boundsWidth: 338)
        )
        XCTAssertTrue(
            ComposerInlineSizingPolicy.isSpeculativeWidthProbe(probeWidth: 338, boundsWidth: 268)
        )

        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(boundsWidth: 338, fallbackWindowWidth: 402),
            338
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(boundsWidth: 0, fallbackWindowWidth: 402),
            306
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(boundsWidth: 0, fallbackWindowWidth: nil),
            224
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(boundsWidth: 0, fallbackWindowWidth: 200),
            180
        )
    }

    func testInlineSizingPolicyResolveProposalNeverFallsBackToNil() {
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: 338,
                boundsWidth: 268,
                fallbackWindowWidth: 402
            ),
            .concrete(338)
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: 0,
                boundsWidth: 338,
                fallbackWindowWidth: 402
            ),
            .collapsedMinimum
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: 1,
                boundsWidth: 338,
                fallbackWindowWidth: 402
            ),
            .collapsedMinimum
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: -12,
                boundsWidth: 338,
                fallbackWindowWidth: 402
            ),
            .collapsedMinimum
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: nil,
                boundsWidth: 338,
                fallbackWindowWidth: 402
            ),
            .fallbackFullWidth(338)
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: .infinity,
                boundsWidth: 0,
                fallbackWindowWidth: 402
            ),
            .fallbackFullWidth(306)
        )
        XCTAssertEqual(
            ComposerInlineSizingPolicy.resolveProposal(
                proposalWidth: .nan,
                boundsWidth: 0,
                fallbackWindowWidth: nil
            ),
            .fallbackFullWidth(224)
        )
    }

    func testInlineSizingPolicyClampedHeightHandlesTrailingNewlinesAndOverflow() {
        XCTAssertEqual(ComposerInlineSizingPolicy.unconstrainedContainerHeight, 10_000_000)

        let singleLine = ComposerInlineSizingPolicy.resolvedClampedHeight(
            measuredTextHeight: 21.004,
            hasTrailingNewline: false,
            lineHeight: 21,
            verticalInsets: 0,
            maxVisibleLines: 6
        )
        XCTAssertEqual(singleLine.clampedHeight, 21)
        XCTAssertFalse(singleLine.shouldScroll)

        let withTrailingNewline = ComposerInlineSizingPolicy.resolvedClampedHeight(
            measuredTextHeight: 21,
            hasTrailingNewline: true,
            lineHeight: 21,
            verticalInsets: 0,
            maxVisibleLines: 6
        )
        XCTAssertEqual(withTrailingNewline.clampedHeight, 42)
        XCTAssertFalse(withTrailingNewline.shouldScroll)

        let sixLines = ComposerInlineSizingPolicy.resolvedClampedHeight(
            measuredTextHeight: 126,
            hasTrailingNewline: false,
            lineHeight: 21,
            verticalInsets: 0,
            maxVisibleLines: 6
        )
        XCTAssertEqual(sixLines.clampedHeight, 126)
        XCTAssertFalse(sixLines.shouldScroll)

        let sixLinesPlusTrailingNewline = ComposerInlineSizingPolicy.resolvedClampedHeight(
            measuredTextHeight: 126,
            hasTrailingNewline: true,
            lineHeight: 21,
            verticalInsets: 0,
            maxVisibleLines: 6
        )
        XCTAssertEqual(sixLinesPlusTrailingNewline.clampedHeight, 126)
        XCTAssertTrue(sixLinesPlusTrailingNewline.shouldScroll)

        let nonFiniteMeasured = ComposerInlineSizingPolicy.resolvedClampedHeight(
            measuredTextHeight: .nan,
            hasTrailingNewline: false,
            lineHeight: 21,
            verticalInsets: 4,
            maxVisibleLines: 6
        )
        XCTAssertEqual(nonFiniteMeasured.clampedHeight, 25)
        XCTAssertFalse(nonFiniteMeasured.shouldScroll)
    }
}

