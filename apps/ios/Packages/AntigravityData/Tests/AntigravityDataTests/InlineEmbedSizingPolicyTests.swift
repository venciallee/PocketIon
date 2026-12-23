import XCTest
@testable import AntigravityData

final class InlineEmbedSizingPolicyTests: XCTestCase {

    func testMaxInlineHeightScalesToRoughlyOneThirdOfPhoneViewport() {
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 852), 284)
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 874), 291)
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 956), 319)
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 915), 305)
    }

    func testMaxInlineHeightClampsExtremeViewportsAndRespectsLayoutModes() {
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 667), 240)
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 1400), 420)

        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 393, isCompactVertical: true),
            180
        )
        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 660, isCompactVertical: true),
            220
        )
        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 900, isCompactVertical: true),
            260
        )

        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 1194, isExpandedWorkbench: true),
            398
        )
        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 1376, isExpandedWorkbench: true),
            459
        )
        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 1800, isExpandedWorkbench: true),
            480
        )
    }

    func testMaxInlineHeightFallsBackSafelyForInvalidViewport() {
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 0), 284)
        XCTAssertEqual(InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: .nan), 284)
        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: -10, isCompactVertical: true),
            200
        )
        XCTAssertEqual(
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 0, isExpandedWorkbench: true),
            380
        )
    }

    func testResolveDisplayHeightShrinksShortWidgetsAndFlagsTruncationOnlyWhenOverflowing() {
        let unmeasured = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: nil,
            maxInlineHeight: 291
        )
        XCTAssertEqual(
            unmeasured.displayHeight,
            InlineEmbedSizingPolicy.placeholderHeight(maxInlineHeight: 291)
        )
        XCTAssertFalse(unmeasured.isTruncated)

        let compact = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: 175,
            maxInlineHeight: 291
        )
        XCTAssertEqual(compact.displayHeight, 175)
        XCTAssertFalse(compact.isTruncated)

        let tiny = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: 64,
            maxInlineHeight: 291
        )
        XCTAssertEqual(tiny.displayHeight, InlineEmbedSizingPolicy.defaultMinInlineHeight)
        XCTAssertFalse(tiny.isTruncated)

        let withinTolerance = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: 295,
            maxInlineHeight: 291
        )
        XCTAssertEqual(withinTolerance.displayHeight, 291)
        XCTAssertFalse(withinTolerance.isTruncated)

        let truncated = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight: 460,
            maxInlineHeight: 291
        )
        XCTAssertEqual(truncated.displayHeight, 291)
        XCTAssertTrue(truncated.isTruncated)
    }
}
