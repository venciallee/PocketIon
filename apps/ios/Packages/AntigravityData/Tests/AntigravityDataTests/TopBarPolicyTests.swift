import XCTest
@testable import AntigravityData

/// The page's top bar (`STANDARD.md`, "Top bar"). Mirrors Kotlin `TopBarPolicyTest` case for case.
final class TopBarPolicyTests: XCTestCase {
    /// Body is 17 at the normal size and 28 at the first accessibility size.
    private let firstAccessibilityScale: CGFloat = 28.0 / 17.0

    func testTheTitleStaysInTheBarBelowTheAccessibilitySizes() {
        for scale: CGFloat in [1, 1.12, 1.24, 1.35] {
            XCTAssertEqual(TopBarPolicy.titlePlace(textScale: scale), .inBar, "\(scale)")
        }
        XCTAssertEqual(TopBarPolicy.titlePlace(isAccessibilitySize: false), .inBar)
    }

    func testVeryLargeTextPutsTheTitleUnderTheBar() {
        for scale: CGFloat in [firstAccessibilityScale, 1.94, 3.12] {
            XCTAssertEqual(TopBarPolicy.titlePlace(textScale: scale), .underBar, "\(scale)")
        }
        XCTAssertEqual(TopBarPolicy.titlePlace(isAccessibilitySize: true), .underBar)
    }

    func testThePlaceChangesExactlyAtTheNumberOfTheStandard() {
        let limit = PocketIonSpec.Bar.titleUnder / 100
        XCTAssertEqual(TopBarPolicy.titlePlace(textScale: limit), .underBar)
        XCTAssertEqual(TopBarPolicy.titlePlace(textScale: limit - 0.01), .inBar)
    }

    func testATitleGets80PercentSmallBeforeItIsCut() {
        XCTAssertEqual(TopBarPolicy.leastTitleSize(28), 22.4, accuracy: 0.001)
        XCTAssertEqual(TopBarPolicy.leastTitleSize(22), 17.6, accuracy: 0.001)
    }

    func testThePageStarts16UnderTheButtonsAndTheBarHas6OfIt() {
        XCTAssertEqual(TopBarPolicy.contentTop(), 10)
        XCTAssertEqual(TopBarPolicy.contentTop(underButtons: 0), PocketIonSpec.Bar.under)
        XCTAssertEqual(TopBarPolicy.contentTop(underButtons: 8), 8)
    }

    func testABarWithMoreRoomUnderItsButtonsNeverPullsThePageUp() {
        XCTAssertEqual(TopBarPolicy.contentTop(underButtons: 24), 0)
    }
}
