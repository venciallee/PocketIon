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

    func testIfOnlyTheFirstColumnIsTooWideItWraps() {
        XCTAssertEqual(Policy.shape(naturalWidths: [240, 58, 58, 48], available: 370), .grid)
        XCTAssertEqual(Policy.shape(naturalWidths: [900, 60], available: 358), .grid, "for any number of columns")
        // The rest takes 214.8 of 358 at most: 0.4 stays for the names.
        XCTAssertEqual(Policy.shape(naturalWidths: [300, 198], available: 358), .grid)
        XCTAssertEqual(Policy.shape(naturalWidths: [300, 199], available: 358), .records)
        XCTAssertEqual(Policy.shape(naturalWidths: [300, 60, 60, 60], available: 358), .swipe)
    }

    /// Its second row may take the first column away. Then it would begin to move with the first row and stop again.
    func testATableWithOneRowIsAGridIfItIsOneWithoutItsNames() {
        let one: [Double] = [38, 188, 45, 38, 45]
        XCTAssertEqual(Policy.shape(naturalWidths: one, available: 358), .swipe)
        XCTAssertEqual(Policy.shape(naturalWidths: one, available: 358, rows: 0), .grid)
        XCTAssertEqual(Policy.shape(naturalWidths: one, available: 358, rows: 1), .grid)
        XCTAssertEqual(Policy.shape(naturalWidths: one, available: 358, rows: 2), .swipe)
        XCTAssertEqual(Policy.gridWidths(naturalWidths: one, available: 358), [38, 128, 45, 38, 45], "the widest wraps")
        XCTAssertEqual(Policy.shape(naturalWidths: [75, 45, 290], available: 358, rows: 1), .grid)
        // Too wide without its names as well, or the widest column would get less than a quarter.
        XCTAssertEqual(Policy.shape(naturalWidths: [75, 60, 285, 45], available: 358, rows: 1), .swipe)
        XCTAssertEqual(Policy.shape(naturalWidths: [80, 80, 80, 80, 60], available: 358, rows: 1), .swipe)
        XCTAssertEqual(Policy.shape(naturalWidths: [300, 199], available: 358, rows: 1), .records, "two columns have no names")
    }

    func testAGridIsAsWideAsTheReply() {
        XCTAssertEqual(Policy.gridWidths(naturalWidths: [240, 58, 58, 48], available: 322), [110, 58, 58, 48])
        XCTAssertEqual(Policy.gridWidths(naturalWidths: [240, 58, 58, 48], available: 370), [158, 58, 58, 48])
        // 100 left over, by size.
        XCTAssertEqual(Policy.gridWidths(naturalWidths: [100, 60, 40], available: 332), [150, 90, 60])
        XCTAssertEqual(Policy.gridWidths(naturalWidths: [900], available: 358), [358])
        XCTAssertEqual(Policy.gridWidths(naturalWidths: [0, 0], available: 358), [171, 171])
        XCTAssertEqual(Policy.gridWidths(naturalWidths: [], available: 358), [])
    }

    func testOneNameForSeveralRows() {
        XCTAssertEqual(Policy.groupStarts(firstColumn: ["Build", "", "Load", "", "Code", ""], columns: 5), [0, 2, 4])
        XCTAssertEqual(Policy.groupStarts(firstColumn: ["All", "Build", "", ""], columns: 5), [0, 1])
        XCTAssertNil(Policy.groupStarts(firstColumn: ["a", "b", "c", "", "d"], columns: 5))
        XCTAssertNil(Policy.groupStarts(firstColumn: ["", "Build", "", ""], columns: 5), "the first cell is empty")
        XCTAssertNil(Policy.groupStarts(firstColumn: ["Build", "", "Load", ""], columns: 2), "two columns")
        XCTAssertNil(Policy.groupStarts(firstColumn: [], columns: 5), "no rows")
    }

    func testAddingRowsNeverUngroupsATable() {
        // Every order of names and empty cells in ten rows.
        for order in 0..<1024 {
            let names = (0..<10).map { order >> $0 & 1 == 1 ? "name" : "" }
            let isGrouped = names.indices.map { Policy.groupStarts(firstColumn: Array(names[...$0]), columns: 4) != nil }
            let first = isGrouped.firstIndex(of: true) ?? isGrouped.endIndex
            XCTAssertTrue(isGrouped[first...].allSatisfy { $0 }, "\(names)")
        }
    }

    func testARowWithoutAWordSaysNothingYet() {
        let first = ["Build", "1", "2"]
        XCTAssertNil(Policy.groupStarts(rows: [first, [""]], columns: 3), "its name may still come")
        XCTAssertNil(Policy.groupStarts(rows: [first, ["", "", ""]], columns: 3))
        XCTAssertNil(Policy.groupStarts(rows: [first, ["Lo"]], columns: 3))
        XCTAssertEqual(Policy.groupStarts(rows: [first, ["", "3"]], columns: 3), [0])
        XCTAssertNil(Policy.groupStarts(rows: [], columns: 3))
        XCTAssertEqual(Policy.writtenRows([first, ["", " "]]), 1)
        XCTAssertEqual(Policy.writtenRows([first, ["", "3"]]), 2)
        XCTAssertEqual(Policy.writtenRows([]), 0)
    }

    /// Every state of the text while it is written, character by character, as the reply shows it. Nobody can know what comes:
    /// a table whose head fits, whose first row moves and whose second takes the names out still changes twice.
    func testATableThatIsBeingWrittenChangesItsShapeOnceAtMost() {
        struct State: Equatable {
            let isGrouped: Bool
            let shape: Policy.Shape
        }
        let texts = [
            """
            | Area | What | Before | After | Change |
            |---|---|---|---|---|
            | Build | Binary size | 48.2 MB | 31.6 MB | −34% |
            | | Cold build | 4m 10s | 2m 35s | −38% |
            | Load | p99 | 12 ms | 3.1 ms | −74% |
            | | Errors | 31 | 0 | −100% |
            """,
            // Its first row alone is too wide with the names beside it.
            """
            | Area | Check | Before | Now | Change |
            |---|---|---|---|---|
            | Build | Cold start, first request | 1.9 s | 0.9 s | −53% |
            | | Image size | 412 MB | 286 MB | −31% |
            """,
            """
            | Check | Result | Detail | Time |
            |---|---|---|---|
            | Unit tests | Passed | 214 tests, 6 new ones for the limiter | 38 s |
            | Dependency scan | Skipped | No dependency changed | 0 s |
            """,
        ]
        for text in texts {
            var states: [State] = []
            for end in 1...text.count {
                for case .table(_, let headers, _, let rows) in AntigravityMarkdownParser.parse(String(text.prefix(end))) {
                    let heads = headers.map { $0.map(\.plainText).joined() }
                    let words = rows.map { row in row.map { $0.map(\.plainText).joined() } }
                    let isGrouped = Policy.groupStarts(rows: words, columns: heads.count) != nil
                    let widths = ((isGrouped ? 1 : 0)..<heads.count).map { column in
                        ([heads] + words).map { Double($0[column].count) * 7.5 }.max() ?? 0
                    }
                    let shape = Policy.shape(naturalWidths: widths, available: 358, rows: Policy.writtenRows(words))
                    let state = State(isGrouped: isGrouped, shape: shape)
                    if states.last != state { states.append(state) }
                }
            }
            XCTAssertTrue((1...2).contains(states.count), "\(states)")
        }
    }

    func testANameIsReadWithTheHeadOfItsColumn() {
        XCTAssertEqual(Policy.groupLabel(head: "Area", name: "Build", chinese: false), "Area: Build")
        XCTAssertEqual(Policy.groupLabel(head: "区域", name: "构建", chinese: true), "区域：构建")
        XCTAssertEqual(Policy.groupLabel(head: " ", name: "Build", chinese: false), "Build", "a column without a head")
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
        XCTAssertEqual(layout.widths.count, 8)
        XCTAssertEqual(layout.widths[0], 92)
        for width in layout.widths.dropFirst() { XCTAssertEqual(width, 266 / 2.72, accuracy: 0.001) }
        XCTAssertEqual(layout.contentWidth, 92 + 7 * 266 / 2.72, accuracy: 0.001)
    }

    func testTheFirstColumnIsNeverWiderThanHalf() {
        let layout = Policy.swipe(naturalWidths: [400, 40, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[0], 179, accuracy: 0.001)
    }

    func testShortNamesLeaveFourColumnsInViewAtTheEnd() {
        for viewport in [358.0, 380.0] {
            let texts: [Double] = [45, 47, 35, 41, 41, 41, 31, 41]
            let layout = Policy.swipe(naturalWidths: texts, viewport: viewport)
            XCTAssertEqual(layout.widths[0], viewport / 4, accuracy: 0.001)
            let air = layout.widths.indices.map { $0 == 0 ? 0 : layout.widths[$0] - texts[$0] }
            func range(_ offset: Double) -> ClosedRange<Int> {
                Policy.visibleRange(offset: offset, widths: layout.widths, viewport: viewport, leadingAir: air)
            }
            XCTAssertEqual(range(0), 1...3)
            XCTAssertEqual(range(layout.contentWidth - viewport), 5...8)
        }
    }

    func testANumberInTheFirstColumnLeavesNoEmptySpaceAtTheLeft() {
        let natural: [Double] = [20, 150, 40, 40, 40]
        XCTAssertEqual(Policy.swipe(naturalWidths: natural, viewport: 370, widensFirst: false).widths[0], 20)
        XCTAssertEqual(Policy.swipe(naturalWidths: natural, viewport: 370).widths[0], 92.5)
        let long = Policy.swipe(naturalWidths: [300, 150, 40, 40, 40], viewport: 370, widensFirst: false)
        XCTAssertEqual(long.widths[0], 185, "half of the width at most")
    }

    func testALongCellMakesItsColumnWider() {
        let layout = Policy.swipe(naturalWidths: [92, 150, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[1], 166, accuracy: 0.001)
        XCTAssertGreaterThan(layout.widths[2], 97)
    }

    func testAnEdgeAtTheViewportEdgeIsMovedAway() {
        // 92 + 158 + 97.79 = 347.8, ten short of the 358 edge: the base grows until the third column is cut by 14.
        let layout = Policy.swipe(naturalWidths: [92, 142, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[1], 158, accuracy: 0.001)
        XCTAssertEqual(layout.widths[2], 266 / 2.72 + 25, accuracy: 0.001)
        var edge = 0.0
        for width in layout.widths {
            edge += width
            XCTAssertGreaterThanOrEqual(abs(edge - 358), Policy.edgeTolerance)
        }
    }

    func testAnEdgeOfOneLongColumnStays() {
        let layout = Policy.swipe(naturalWidths: [92, 250, 40, 40, 40], viewport: 358)
        XCTAssertEqual(layout.widths[1], 266, accuracy: 0.001)
        XCTAssertEqual(layout.widths[2], 266 / 2.72, accuracy: 0.001)
    }

    func testWhatIsInViewCountsEveryColumnTheSameWay() {
        let column = 266 / 2.72
        let widths = [92] + Array(repeating: column, count: 7)
        let air = [0] + Array(repeating: column - 40, count: 7)
        let end = widths.reduce(0, +) - 358
        func range(_ offset: Double) -> ClosedRange<Int> {
            Policy.visibleRange(offset: offset, widths: widths, viewport: 358, leadingAir: air)
        }
        XCTAssertEqual(range(0), 1...3)
        XCTAssertEqual(range(-30), 1...3)
        XCTAssertEqual(range(column), 2...4)
        XCTAssertEqual(range(92 + column), 3...5)
        XCTAssertEqual(range(end), 5...8)
        XCTAssertEqual(range(end + 50), 5...8)
    }

    func testAColumnWiderThanTheViewStillCounts() {
        let widths: [Double] = [92, 400, 100, 100, 100]
        XCTAssertEqual(Policy.visibleRange(offset: 0, widths: widths, viewport: 358), 1...1)
        XCTAssertEqual(Policy.visibleRange(offset: 60, widths: widths, viewport: 358), 2...2)
        XCTAssertEqual(Policy.visibleRange(offset: 0, widths: [], viewport: 358), 1...1)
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
