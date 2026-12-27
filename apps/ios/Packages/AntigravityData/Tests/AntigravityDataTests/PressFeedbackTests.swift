import AntigravityData
import XCTest

final class PressFeedbackTests: XCTestCase {
    func testAButtonGetsSmallerAndFainter() {
        XCTAssertEqual(PressFeedback.button.scale(isPressed: true, reduceMotion: false), 0.97)
        XCTAssertEqual(PressFeedback.button.opacity(isPressed: true), 0.88)
    }

    func testARowStaysWhereItIsAndGetsFainter() {
        XCTAssertEqual(PressFeedback.row.scale(isPressed: true, reduceMotion: false), 1)
        XCTAssertEqual(PressFeedback.row.opacity(isPressed: true), 0.88)
    }

    func testWithReduceMotionNothingChangesItsSize() {
        for feedback in [PressFeedback.button, .row] {
            XCTAssertEqual(feedback.scale(isPressed: true, reduceMotion: true), 1)
            XCTAssertEqual(feedback.opacity(isPressed: true), 0.88)
        }
    }

    func testWithoutAFingerNothingShows() {
        for feedback in [PressFeedback.button, .row] {
            XCTAssertEqual(feedback.scale(isPressed: false, reduceMotion: false), 1)
            XCTAssertEqual(feedback.opacity(isPressed: false), 1)
        }
    }
}
