import XCTest
@testable import AntigravityData

final class DrawerStatusFlowLayoutMathTests: XCTestCase {
    func testEmptyInputReturnsZeroBounds() {
        let result = DrawerStatusFlowLayoutMath.layout(items: [], maxWidth: 300)
        XCTAssertEqual(result.totalWidth, 0)
        XCTAssertEqual(result.totalHeight, 0)
        XCTAssertEqual(result.rowCount, 0)
        XCTAssertTrue(result.placements.isEmpty)
    }

    func testFourCompactChineseChipsFitSingleLineWithinStandardDrawerWidth() {
        // Simulates 1 发送失败 (81pt), 1 运行中 (73pt), 1 待确认 (69pt), 2 新完成 (69pt)
        // inside a 324pt drawer with 12pt leading + 12pt trailing padding (300pt inner width).
        let items = [
            DrawerStatusFlowItemSize(width: 81, height: 24),
            DrawerStatusFlowItemSize(width: 73, height: 24),
            DrawerStatusFlowItemSize(width: 69, height: 24),
            DrawerStatusFlowItemSize(width: 69, height: 24),
        ]
        let result = DrawerStatusFlowLayoutMath.layout(
            items: items,
            maxWidth: 300,
            horizontalSpacing: 2,
            verticalSpacing: 4
        )

        XCTAssertEqual(result.rowCount, 1)
        XCTAssertEqual(result.totalWidth, 298, accuracy: 0.01)
        XCTAssertEqual(result.totalHeight, 24, accuracy: 0.01)
        for placement in result.placements {
            XCTAssertLessThanOrEqual(placement.maxX, 300.01)
            XCTAssertEqual(placement.y, 0, accuracy: 0.01)
        }
    }

    func testOverflowChipsAndClearButtonWrapToSecondRowWithoutClipping() {
        // Narrow drawer (270pt inner) with 4 chips + "All" clear button.
        let items = [
            DrawerStatusFlowItemSize(width: 81, height: 24),
            DrawerStatusFlowItemSize(width: 73, height: 24),
            DrawerStatusFlowItemSize(width: 86, height: 24),
            DrawerStatusFlowItemSize(width: 69, height: 24),
            DrawerStatusFlowItemSize(width: 36, height: 22),
        ]
        let result = DrawerStatusFlowLayoutMath.layout(
            items: items,
            maxWidth: 270,
            horizontalSpacing: 2,
            verticalSpacing: 4
        )

        XCTAssertEqual(result.rowCount, 2)
        XCTAssertEqual(result.placements.count, 5)
        XCTAssertLessThanOrEqual(result.totalWidth, 270.01)
        XCTAssertEqual(result.totalHeight, 52, accuracy: 0.01) // 24 + 4 + 24

        // First 3 chips fit on row 0 (81 + 2 + 73 + 2 + 86 = 244 <= 270)
        XCTAssertEqual(result.placements[0].y, 0, accuracy: 0.01)
        XCTAssertEqual(result.placements[1].y, 0, accuracy: 0.01)
        XCTAssertEqual(result.placements[2].y, 0, accuracy: 0.01)

        // 4th chip + vertically centered clear button wrap cleanly to row 1 (y = 28)
        XCTAssertEqual(result.placements[3].x, 0, accuracy: 0.01)
        XCTAssertEqual(result.placements[3].y, 28, accuracy: 0.01)
        XCTAssertEqual(result.placements[4].x, 71, accuracy: 0.01)
        XCTAssertEqual(result.placements[4].y, 29, accuracy: 0.01) // vertically centered in 24pt row

        for placement in result.placements {
            XCTAssertGreaterThanOrEqual(placement.x, 0)
            XCTAssertLessThanOrEqual(placement.maxX, 270.01)
        }
    }

    func testSingleOversizedChipClampsToMaxWidthInsteadOfOverflowing() {
        let items = [
            DrawerStatusFlowItemSize(width: 340, height: 32),
            DrawerStatusFlowItemSize(width: 80, height: 32),
        ]
        let result = DrawerStatusFlowLayoutMath.layout(
            items: items,
            maxWidth: 260,
            horizontalSpacing: 2,
            verticalSpacing: 4
        )

        XCTAssertEqual(result.rowCount, 2)
        XCTAssertEqual(result.placements[0].width, 260, accuracy: 0.01)
        XCTAssertLessThanOrEqual(result.placements[0].maxX, 260.01)
        XCTAssertEqual(result.placements[1].y, 36, accuracy: 0.01)
        XCTAssertLessThanOrEqual(result.placements[1].maxX, 260.01)
    }
}
