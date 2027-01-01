import XCTest
@testable import AntigravityData

/// How high a sheet opens (`v2-ds-sheets`).
final class PocketIonSheetRestTests: XCTestCase {
    private func rest(
        _ kind: PocketIonSheetKind,
        room: CGFloat? = 812,
        strip: CGFloat = 34,
        _ fits: PocketIonSheetRest.Fit...
    ) -> PocketIonSheetRest.Height {
        var rest = PocketIonSheetRest(kind: kind)
        rest.room = room
        rest.homeIndicatorInset = strip
        for fit in fits { rest.fit(to: fit) }
        return rest.height
    }

    func testAListAlwaysOpensAndStaysAtHalf() {
        XCTAssertEqual(rest(.list), .half)
        XCTAssertEqual(rest(.list, .loading), .half)
        XCTAssertEqual(rest(.list, .keep), .half)
        XCTAssertEqual(rest(.list, .content(140)), .half, "Few rows or a collapsed section still opens half")
        XCTAssertEqual(rest(.list, .content(300)), .half)
        XCTAssertEqual(rest(.list, strip: 0, .content(300)), .half)
        XCTAssertEqual(rest(.list, room: 1_000, .content(439)), .half)
        XCTAssertEqual(rest(.list, room: 1_000, .content(440)), .half)
        XCTAssertEqual(rest(.list, room: 647, .content(323)), .half, "A small phone")
        XCTAssertEqual(rest(.list, room: nil, .content(200)), .half, "Not in its window yet")
    }

    func testAListNeverShrinksWhenSectionsCollapseOrRowsChange() {
        XCTAssertEqual(rest(.list, .content(600), .content(140)), .half, "Collapsing a section keeps half")
        XCTAssertEqual(rest(.list, .loading, .content(200)), .half, "Two rows came")
        XCTAssertEqual(rest(.list, .loading, .keep), .half, "None came, or it failed")
        XCTAssertEqual(rest(.list, .loading, .content(200), .content(180)), .half)
        XCTAssertEqual(rest(.list, .content(300), .keep), .half, "Empty search keeps half")
    }

    func testAShortSheetIsAsTallAsItsContent() {
        XCTAssertEqual(rest(.short, .content(500)), .points(466))
        XCTAssertEqual(rest(.short, .content(730)), .points(696))
        XCTAssertEqual(rest(.short, .content(740)), .full, "Almost the whole screen: the whole page")
        XCTAssertEqual(rest(.short, .content(500), .content(300)), .points(266), "It follows its content")
        XCTAssertEqual(rest(.short, strip: 34, .content(20)), .points(1))
    }

    func testAPageOpenedInAShortSheetMakesItFull() {
        var rest = PocketIonSheetRest(kind: .short)
        rest.fit(to: .content(300))
        rest.openUp()
        XCTAssertEqual(rest.height, .full)
    }

    func testAFormIsFullFromTheStart() {
        XCTAssertEqual(rest(.form), .full)
        XCTAssertEqual(rest(.form, .content(200)), .full)
    }
}
