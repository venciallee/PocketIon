@testable import AntigravityData
import XCTest

/// The same cases as `WorkingButtonTest.kt`.
final class WorkingButtonTests: XCTestCase {
    func testTheRingWaitsUntilTheWorkIsNotQuick() {
        XCTAssertEqual(WorkingButton.changeAfter(isWorking: true, showsRing: false), 0.3)
        XCTAssertNil(WorkingButton.changeAfter(isWorking: true, showsRing: true))
    }

    func testWorkThatEndsBeforeTheRingShowsNothing() {
        XCTAssertNil(WorkingButton.changeAfter(isWorking: false, showsRing: false))
    }

    func testARingThatShowsStaysLongEnoughToBeSeen() throws {
        XCTAssertEqual(WorkingButton.changeAfter(isWorking: false, showsRing: true, ringShownFor: 0), 0.5)
        let rest = try XCTUnwrap(WorkingButton.changeAfter(isWorking: false, showsRing: true, ringShownFor: 0.12))
        XCTAssertEqual(rest, 0.38, accuracy: 0.0001)
        XCTAssertEqual(WorkingButton.changeAfter(isWorking: false, showsRing: true, ringShownFor: 0.5), 0)
        XCTAssertEqual(WorkingButton.changeAfter(isWorking: false, showsRing: true, ringShownFor: 60), 0)
    }

    func testAClockThatWasSetBackNeverHoldsTheRingLonger() {
        XCTAssertEqual(WorkingButton.changeAfter(isWorking: false, showsRing: true, ringShownFor: -5), 0.5)
    }

    func testItTakesOneTapAndKeepsItsColours() {
        XCTAssertTrue(WorkingButton.takesTaps(isEnabled: true, isWorking: false))
        XCTAssertFalse(WorkingButton.takesTaps(isEnabled: true, isWorking: true))
        XCTAssertFalse(WorkingButton.takesTaps(isEnabled: false, isWorking: false))
        XCTAssertTrue(WorkingButton.looksDisabled(isEnabled: false, isWorking: false))
        XCTAssertFalse(WorkingButton.looksDisabled(isEnabled: false, isWorking: true))
        XCTAssertFalse(WorkingButton.looksDisabled(isEnabled: true, isWorking: true))
    }

    func testItsStateIsReadAloudAndItsNameStays() {
        XCTAssertNil(WorkingButton.spokenState(isWorking: false, language: .english, saying: "Posting"))
        XCTAssertEqual(WorkingButton.spokenState(isWorking: true, language: .english), "Working")
        XCTAssertEqual(WorkingButton.spokenState(isWorking: true, language: .zhHans), "正在处理")
        XCTAssertEqual(WorkingButton.spokenState(isWorking: true, language: .english, saying: "Posting"), "Posting")
    }
}
