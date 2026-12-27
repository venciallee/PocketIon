import XCTest
@testable import AntigravityData

/// Kotlin twin: `UeWordsTest`.
final class PocketIonWordsTests: XCTestCase {
    func testASpaceStandsBetweenChineseAndLatin() {
        XCTAssertEqual(PocketIonWords.copied("路径", .zhHans), "已复制路径")
        XCTAssertEqual(PocketIonWords.copied("1.2.3 (45)", .zhHans), "已复制 1.2.3 (45)")
        XCTAssertEqual(PocketIonWords.couldnt("刷新云端", .zhHans), "无法刷新云端")
        XCTAssertEqual(PocketIonWords.noneYet("Swarm", .zhHans), "还没有 Swarm")
        XCTAssertEqual(PocketIonWords.noneYet(" Swarm", .zhHans), "还没有 Swarm")
        XCTAssertEqual(PocketIonWords.lastSeen("14:05", .zhHans), "14:05 在线")
        XCTAssertEqual(PocketIonWords.lastSeen("2 小时前", .zhHans), "2 小时前在线")
    }

    func testEnglishStaysAsItIs() {
        XCTAssertEqual(PocketIonWords.copied("1.2.3 (45)", .english), "1.2.3 (45) copied")
        XCTAssertEqual(PocketIonWords.noneYet("Swarm", .english), "No Swarm yet")
    }
}
