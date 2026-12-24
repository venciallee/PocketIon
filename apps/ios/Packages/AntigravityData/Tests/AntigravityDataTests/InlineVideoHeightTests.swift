import XCTest
@testable import AntigravityData

/// A video in a reply is as tall as an inline page would be. Same cases as the shared `InlineVideoHeightTest`.
final class InlineVideoHeightTests: XCTestCase {

    private let limit = InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight: 852)

    private func height(width: Double, aspectRatio: Double?) -> Int {
        InlineEmbedSizingPolicy.videoHeight(width: width, aspectRatio: aspectRatio, maxInlineHeight: limit)
    }

    func testFollowsTheProportionsOfTheVideo() {
        XCTAssertEqual(height(width: 361, aspectRatio: 16.0 / 9.0), 204)
        XCTAssertEqual(height(width: 361, aspectRatio: 4.0 / 3.0), 271)
    }

    func testStaysWithinTheLimitsOfAPage() {
        XCTAssertEqual(limit, 284)
        XCTAssertEqual(height(width: 361, aspectRatio: 1), limit)
        XCTAssertEqual(height(width: 361, aspectRatio: 9.0 / 16.0), limit)
        XCTAssertEqual(height(width: 361, aspectRatio: 4), InlineEmbedSizingPolicy.defaultMinInlineHeight)
        XCTAssertEqual(height(width: 361, aspectRatio: 40), InlineEmbedSizingPolicy.defaultMinInlineHeight)
    }

    func testUnknownProportionsHaveOneFixedHeight() {
        for unknown in [nil, 0, -1, .nan, .infinity] as [Double?] {
            XCTAssertEqual(height(width: 361, aspectRatio: unknown), InlineEmbedSizingPolicy.unknownVideoHeight)
        }
        XCTAssertEqual(height(width: 0, aspectRatio: 1.5), InlineEmbedSizingPolicy.unknownVideoHeight)
    }
}
