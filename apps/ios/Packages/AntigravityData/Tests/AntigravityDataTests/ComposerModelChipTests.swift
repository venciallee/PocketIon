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
}
