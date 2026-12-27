import XCTest
@testable import AntigravityData

/// The same cases as `LoadingPhaseTest.kt`.
final class LoadingPhaseTests: XCTestCase {
    func testEachPhaseStartsAtItsTime() {
        let phases: [(TimeInterval, LoadingPhase)] = [
            (0, .nothing), (0.299, .nothing),
            (0.3, .shows), (1.999, .shows),
            (2, .says), (9.999, .says),
            (10, .wayOut), (60, .wayOut),
        ]
        for (waited, phase) in phases {
            XCTAssertEqual(LoadingPhase.at(waited: waited), phase, "\(waited) s")
        }
    }

    func testInASheetTheBarsAreThereAtOnceAndTheRestIsTheSame() {
        XCTAssertEqual(LoadingPhase.at(waited: 0, atOnce: true), .shows)
        XCTAssertEqual(LoadingPhase.at(waited: 1.999, atOnce: true), .shows)
        XCTAssertEqual(LoadingPhase.at(waited: 2, atOnce: true), .says)
        XCTAssertEqual(LoadingPhase.at(waited: 10, atOnce: true), .wayOut)
    }

    func testTheEndOfAPhaseIsTheStartOfTheNext() {
        let all = LoadingPhase.allCases
        for (index, phase) in all.enumerated() {
            guard let end = phase.endsAt else {
                XCTAssertEqual(phase, .wayOut)
                continue
            }
            XCTAssertEqual(LoadingPhase.at(waited: end - 0.001), phase)
            XCTAssertEqual(LoadingPhase.at(waited: end), all[index + 1])
        }
        XCTAssertNil(LoadingPhase.wayOut.endsAt)
    }

    func testWhatShowsStaysForHalfASecond() {
        XCTAssertEqual(LoadingPhase.hold(shown: nil), 0)
        XCTAssertEqual(LoadingPhase.hold(shown: 0), 0.5, accuracy: 0.0001)
        XCTAssertEqual(LoadingPhase.hold(shown: 0.12), 0.38, accuracy: 0.0001)
        XCTAssertEqual(LoadingPhase.hold(shown: 0.5), 0)
        XCTAssertEqual(LoadingPhase.hold(shown: 4), 0)
        // A clock that was set back must not hold it for longer.
        XCTAssertEqual(LoadingPhase.hold(shown: -60), 0.5, accuracy: 0.0001)
    }
}
