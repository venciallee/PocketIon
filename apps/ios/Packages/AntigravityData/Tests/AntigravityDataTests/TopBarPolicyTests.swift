import XCTest
@testable import AntigravityData

/// The page's top bar (`STANDARD.md`, "Top bar"). The twin of Kotlin `TopBarPolicyTest`.
final class TopBarPolicyTests: XCTestCase {
    func testVeryLargeTextPutsTheTitleUnderTheBar() {
        XCTAssertEqual(TopBarPolicy.titlePlace(isAccessibilitySize: false), .inBar)
        XCTAssertEqual(TopBarPolicy.titlePlace(isAccessibilitySize: true), .underBar)
    }

    /// The system decides where the accessibility sizes begin, so the standard can only repeat it.
    func testTheStandardNamesTheFirstAccessibilitySize() {
        let usualBody: CGFloat = 17
        let firstAccessibilityBody: CGFloat = 28
        XCTAssertEqual((firstAccessibilityBody / usualBody * 100).rounded(), PocketIonSpec.Bar.titleUnder)
    }

    func testATitleGets80PercentSmallBeforeItIsCut() {
        XCTAssertEqual(TopBarPolicy.leastTitleScale, 0.8, accuracy: 0.001)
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
