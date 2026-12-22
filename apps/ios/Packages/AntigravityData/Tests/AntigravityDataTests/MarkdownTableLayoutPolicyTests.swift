import XCTest
@testable import AntigravityData

/// Same cases as `MarkdownTableLayoutPolicyTest.kt`.
final class MarkdownTableLayoutPolicyTests: XCTestCase {
    private typealias Policy = MarkdownTableLayoutPolicy

    func testATableThatFitsIsAGrid() {
        XCTAssertEqual(Policy.shape(naturalWidths: [100, 60, 60], available: 252), .grid)
        XCTAssertEqual(Policy.shape(naturalWidths: [100, 60, 60], available: 251), .records)
        XCTAssertEqual(Policy.shape(naturalWidths: [900], available: 358), .grid, "one column wraps")
    }

    func testThreeColumnsBecomeRecordsAndFourSwipe() {
        XCTAssertEqual(Policy.shape(naturalWidths: [160, 160, 160], available: 358), .records)
        XCTAssertEqual(Policy.shape(naturalWidths: [120, 80, 80, 80], available: 358), .swipe)
    }

    func testRecordsPutTheNarrowestShortColumnAtTheRight() {
        XCTAssertEqual(Policy.records(naturalWidths: [120, 300, 60], available: 358), .init(side: 2, rest: [1]))
        XCTAssertEqual(Policy.records(naturalWidths: [120, 60, 300], available: 358), .init(side: 1, rest: [2]))
        XCTAssertEqual(Policy.records(naturalWidths: [120, 300, 119], available: 358), .init(side: 2, rest: [1]))
        XCTAssertEqual(Policy.records(naturalWidths: [120, 300, 120], available: 358), .init(side: nil, rest: [1, 2]))
        XCTAssertEqual(Policy.records(naturalWidths: [120, 40, 40], available: 100), .init(side: nil, rest: [1, 2]))
        XCTAssertEqual(Policy.records(naturalWidths: [120, 30, 30], available: 100), .init(side: 1, rest: [2]), "first of equals")
    }

    func testSwipeCutsAColumnAtTheEdge() {
        let layout = Policy.swipe(naturalWidths: [92, 40, 40, 40, 40, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.first, 92)
        XCTAssertEqual(layout.widths.count, 7)
        for width in layout.widths { XCTAssertEqual(width, 266 / 2.72, accuracy: 0.001) }
    }

    func testTheStillColumnIsNeverWiderThanFourTenths() {
        let layout = Policy.swipe(naturalWidths: [400, 40, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.first, 143.2, accuracy: 0.001)
    }

    func testALongCellMakesItsColumnWider() {
        let layout = Policy.swipe(naturalWidths: [92, 150, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[0], 162, accuracy: 0.001)
        XCTAssertGreaterThan(layout.widths[1], 97)
    }

    func testAnEdgeAtTheViewportEdgeIsMovedAway() {
        // 158 + 97.79 = 255.8, ten short of the 266 edge: the base grows until the second column is cut by 14.
        let layout = Policy.swipe(naturalWidths: [92, 146, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[0], 158, accuracy: 0.001)
        XCTAssertEqual(layout.widths[1], 266 / 2.72 + 25, accuracy: 0.001)
        var edge = 0.0
        for width in layout.widths {
            edge += width
            XCTAssertGreaterThanOrEqual(abs(edge - 266), Policy.edgeTolerance)
        }
    }

    func testAnEdgeOfOneLongColumnStays() {
        let layout = Policy.swipe(naturalWidths: [92, 254, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[0], 266, accuracy: 0.001)
        XCTAssertEqual(layout.widths[1], 266 / 2.72, accuracy: 0.001)
    }

    func testWhatIsInViewAtTheStartAndAtTheEnd() {
        let widths = Array(repeating: 266 / 2.72, count: 7)
        let air = widths.map { $0 - 40 }
        let end = widths.reduce(0, +) - 266
        XCTAssertEqual(Policy.visibleRange(offset: 0, first: 92, widths: widths, viewport: 358, leadingAir: air), 1...3)
        XCTAssertEqual(Policy.visibleRange(offset: -30, first: 92, widths: widths, viewport: 358, leadingAir: air), 1...3)
        XCTAssertEqual(Policy.visibleRange(offset: end, first: 92, widths: widths, viewport: 358, leadingAir: air), 6...8)
        XCTAssertEqual(Policy.visibleRange(offset: end + 50, first: 92, widths: widths, viewport: 358, leadingAir: air), 6...8)
        XCTAssertEqual(Policy.visibleRange(offset: widths[0], first: 92, widths: widths, viewport: 358, leadingAir: air), 3...4)
    }

    func testAColumnWiderThanTheViewStillCounts() {
        let widths: [Double] = [400, 100, 100, 100]
        XCTAssertEqual(Policy.visibleRange(offset: 0, first: 92, widths: widths, viewport: 358), 1...1)
        XCTAssertEqual(Policy.visibleRange(offset: 60, first: 92, widths: widths, viewport: 358), 2...2)
    }

    func testCaption() {
        XCTAssertEqual(Policy.caption(1...3, count: 8, chinese: false), "1–3 of 8 columns")
        XCTAssertEqual(Policy.caption(1...3, count: 8, chinese: true), "第 1–3 列，共 8 列")
        XCTAssertEqual(Policy.caption(2...2, count: 5, chinese: false), "2 of 5 columns")
        XCTAssertEqual(Policy.caption(2...2, count: 5, chinese: true), "第 2 列，共 5 列")
    }

    func testNumbersAndMeasures() {
        for text in ["1204", "1,204", "38 ms", "99.95%", "+12%", "−3.1", "$3.20", "1.2k", "3/5", "2m 14s", "12:30", "~40", "1.4 GB"] {
            XCTAssertTrue(Policy.isMetric(text), text)
        }
        for text in ["Pass", "v1.2", "/api/orders", "2 retries left today", "3 requests", "", "10 (max)"] {
            XCTAssertFalse(Policy.isMetric(text), text)
        }
        XCTAssertEqual(
            Policy.numericColumns(rows: [["orders", "38 ms", "—", ""], ["users", "—", "ok", ""]], count: 5),
            [false, true, false, false, false]
        )
    }
}
