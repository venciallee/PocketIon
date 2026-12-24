import Foundation
import XCTest

/// Fails if four times the text takes ten times as long or more. About four times is linear, sixteen would be quadratic.
///
/// The shorter text takes a few milliseconds, so a single pause of a busy machine can break one measurement. A pause only
/// adds time, so up to three tries keep the best time of each text. Quadratic code fails all of them.
func XCTAssertLinearTime(
    _ name: String,
    from count: Int,
    file: StaticString = #filePath,
    line: UInt = #line,
    time: (Int) -> TimeInterval
) {
    _ = time(50)
    var small = TimeInterval.infinity
    var large = TimeInterval.infinity
    for _ in 1...3 {
        small = min(small, time(count))
        large = min(large, time(count * 4))
        if large < max(small, 0.005) * 10 { return }
    }
    XCTFail("\(name): \(count) took \(small) s, \(count * 4) took \(large) s", file: file, line: line)
}
