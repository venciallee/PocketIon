import XCTest
@testable import AntigravityData

/// The same cases as `PageContentTest.kt`.
final class PageContentTests: XCTestCase {
    func testWhatIsThereStaysWhateverElseHappens() {
        XCTAssertEqual(
            PageContent.of(hasContent: true, answered: false, isSearching: true, refused: true, offline: true, failed: true),
            .content
        )
        XCTAssertEqual(PageContent.of(hasContent: true, answered: true), .content)
    }

    func testASearchWithoutResultsSaysSoAlsoWhenTheComputerIsAway() {
        XCTAssertEqual(PageContent.of(hasContent: false, answered: true, isSearching: true), .noMatches)
        XCTAssertEqual(
            PageContent.of(hasContent: false, answered: true, isSearching: true, offline: true, failed: true),
            .noMatches
        )
    }

    func testRefusedAccessIsNeverAnEmptyPage() {
        XCTAssertEqual(PageContent.of(hasContent: false, answered: true, refused: true), .refused)
        XCTAssertEqual(
            PageContent.of(hasContent: false, answered: false, refused: true, offline: true, failed: true),
            .refused
        )
    }

    func testOfflineIsSaidBeforeFailed() {
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false, offline: true, failed: true), .offline)
        // One computer answered with nothing, the other can't be asked: nobody knows that there is nothing.
        XCTAssertEqual(PageContent.of(hasContent: false, answered: true, offline: true), .offline)
    }

    func testAFailedTryIsNeverAnEmptyPage() {
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false, failed: true), .failed)
        XCTAssertEqual(PageContent.of(hasContent: false, answered: true, failed: true), .failed)
    }

    func testEmptyOnlyOnceEveryComputerHasAnswered() {
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false), .bars)
        XCTAssertEqual(PageContent.of(hasContent: false, answered: true), .empty)
    }

    func testAnExpiredSignInIsSaidBeforeOfflineAndIsNoRefusalOfTheComputer() {
        let google = SheetListFailure(kind: .signIn, isHostRefusal: false)
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false, offline: true, failure: google), .failed)
        let host = SheetListFailure(kind: .signIn)
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false, offline: true, failure: host), .refused)
        let silent = SheetListFailure(kind: .noAnswer)
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false, offline: true, failure: silent), .offline)
        XCTAssertEqual(PageContent.of(hasContent: false, answered: false, failure: silent), .failed)
        XCTAssertEqual(PageContent.of(hasContent: true, answered: true, failure: silent), .content)
    }

    func testACardThatIsTriedAgainStaysUntilThereIsAnAnswer() {
        XCTAssertEqual(PageContent.bars.orStays(.failed), .failed)
        XCTAssertEqual(PageContent.bars.orStays(nil), .bars)
        XCTAssertEqual(PageContent.empty.orStays(.failed), .empty)
        XCTAssertEqual(PageContent.refused.orStays(.failed), .refused)
    }
}
