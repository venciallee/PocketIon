package dev.antigravity.shared.markdown

import dev.antigravity.shared.markdown.MarkdownTableLayoutPolicy.Records
import dev.antigravity.shared.markdown.MarkdownTableLayoutPolicy.Shape
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Same cases as `MarkdownTableLayoutPolicyTests.swift`. */
class MarkdownTableLayoutPolicyTest {
    private val policy = MarkdownTableLayoutPolicy

    private fun natural(vararg widths: Int): List<Double> = widths.map { it.toDouble() }

    @Test
    fun aTableThatFitsIsAGrid() {
        assertEquals(Shape.GRID, policy.shape(natural(100, 60, 60), available = 252.0))
        assertEquals(Shape.RECORDS, policy.shape(natural(100, 60, 60), available = 251.0))
        assertEquals(Shape.GRID, policy.shape(natural(900), available = 358.0), "one column wraps")
    }

    @Test
    fun threeColumnsBecomeRecordsAndFourSwipe() {
        assertEquals(Shape.RECORDS, policy.shape(natural(160, 160, 160), available = 358.0))
        assertEquals(Shape.SWIPE, policy.shape(natural(120, 80, 80, 80), available = 358.0))
    }

    @Test
    fun ifOnlyTheFirstColumnIsTooWideItWraps() {
        assertEquals(Shape.GRID, policy.shape(natural(240, 58, 58, 48), available = 370.0))
        assertEquals(Shape.GRID, policy.shape(natural(900, 60), available = 358.0), "for any number of columns")
        // The rest takes 214.8 of 358 at most: 0.4 stays for the names.
        assertEquals(Shape.GRID, policy.shape(natural(300, 198), available = 358.0))
        assertEquals(Shape.RECORDS, policy.shape(natural(300, 199), available = 358.0))
        assertEquals(Shape.SWIPE, policy.shape(natural(300, 60, 60, 60), available = 358.0))
    }

    /** Its second row may take the first column away. Then it would begin to move with the first row and stop again. */
    @Test
    fun aTableWithOneRowIsAGridIfItIsOneWithoutItsNames() {
        val one = natural(38, 188, 45, 38, 45)
        assertEquals(Shape.SWIPE, policy.shape(one, available = 358.0))
        assertEquals(Shape.GRID, policy.shape(one, available = 358.0, rows = 0))
        assertEquals(Shape.GRID, policy.shape(one, available = 358.0, rows = 1))
        assertEquals(Shape.SWIPE, policy.shape(one, available = 358.0, rows = 2))
        assertEquals(listOf(38.0, 128.0, 45.0, 38.0, 45.0), policy.gridWidths(one, available = 358.0), "the widest wraps")
        assertEquals(Shape.GRID, policy.shape(natural(75, 45, 290), available = 358.0, rows = 1))
        // Too wide without its names as well, or the widest column would get less than a quarter.
        assertEquals(Shape.SWIPE, policy.shape(natural(75, 60, 285, 45), available = 358.0, rows = 1))
        assertEquals(Shape.SWIPE, policy.shape(natural(80, 80, 80, 80, 60), available = 358.0, rows = 1))
        assertEquals(Shape.RECORDS, policy.shape(natural(300, 199), available = 358.0, rows = 1), "two columns have no names")
    }

    @Test
    fun aGridIsAsWideAsTheReply() {
        assertEquals(listOf(110.0, 58.0, 58.0, 48.0), policy.gridWidths(natural(240, 58, 58, 48), available = 322.0))
        assertEquals(listOf(158.0, 58.0, 58.0, 48.0), policy.gridWidths(natural(240, 58, 58, 48), available = 370.0))
        // 100 left over, by size.
        assertEquals(listOf(150.0, 90.0, 60.0), policy.gridWidths(natural(100, 60, 40), available = 332.0))
        assertEquals(listOf(358.0), policy.gridWidths(natural(900), available = 358.0))
        assertEquals(listOf(171.0, 171.0), policy.gridWidths(natural(0, 0), available = 358.0))
        assertEquals(emptyList(), policy.gridWidths(emptyList(), available = 358.0))
    }

    @Test
    fun oneNameForSeveralRows() {
        assertEquals(listOf(0, 2, 4), policy.groupStarts(listOf("Build", "", "Load", "", "Code", ""), columns = 5))
        assertEquals(listOf(0, 1), policy.groupStarts(listOf("All", "Build", "", ""), columns = 5))
        assertNull(policy.groupStarts(listOf("a", "b", "c", "", "d"), columns = 5))
        assertNull(policy.groupStarts(listOf("", "Build", "", ""), columns = 5), "the first cell is empty")
        assertNull(policy.groupStarts(listOf("Build", "", "Load", ""), columns = 2), "two columns")
        assertNull(policy.groupStarts(emptyList(), columns = 5), "no rows")
    }

    @Test
    fun addingRowsNeverUngroupsATable() {
        // Every order of names and empty cells in ten rows.
        for (order in 0 until 1024) {
            val names = List(10) { if (order shr it and 1 == 1) "name" else "" }
            val isGrouped = names.indices.map { policy.groupStarts(names.take(it + 1), columns = 4) != null }
            assertEquals(isGrouped.sorted(), isGrouped, names.toString())
        }
    }

    @Test
    fun aRowWithoutAWordSaysNothingYet() {
        val first = listOf("Build", "1", "2")
        assertNull(policy.groupStartsInRows(listOf(first, listOf("")), columns = 3), "its name may still come")
        assertNull(policy.groupStartsInRows(listOf(first, listOf("", "", "")), columns = 3))
        assertNull(policy.groupStartsInRows(listOf(first, listOf("Lo")), columns = 3))
        assertEquals(listOf(0), policy.groupStartsInRows(listOf(first, listOf("", "3")), columns = 3))
        assertNull(policy.groupStartsInRows(emptyList(), columns = 3))
        assertEquals(1, policy.writtenRows(listOf(first, listOf("", " "))))
        assertEquals(2, policy.writtenRows(listOf(first, listOf("", "3"))))
        assertEquals(0, policy.writtenRows(emptyList()))
    }

    /**
     * Every state of the text while it is written, character by character, as the reply shows it. Nobody can know what comes:
     * a table whose head fits, whose first row moves and whose second takes the names out still changes twice.
     */
    @Test
    fun aTableThatIsBeingWrittenChangesItsShapeOnceAtMost() {
        listOf(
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
        ).map { it.trimIndent() }.forEach { text ->
            val shapes = ArrayList<Pair<Boolean, Shape>>()
            for (end in 1..text.length) {
                val table = AntigravityMarkdownParser.parse(text.take(end)).filterIsInstance<MarkdownBlock.Table>().firstOrNull() ?: continue
                fun words(cells: List<List<MarkdownInline>>) = cells.map { cell -> cell.joinToString("") { it.plainText } }
                val columns = table.headers.size
                val rows = table.rows.map { words(it) }
                val isGrouped = policy.groupStartsInRows(rows, columns) != null
                val shown = (if (isGrouped) 1 else 0) until columns
                val widths = shown.map { column ->
                    (listOf(words(table.headers)) + rows).maxOf { it.getOrElse(column) { "" }.length * 7.5 }
                }
                val shape = isGrouped to policy.shape(widths, available = 358.0, rows = policy.writtenRows(rows))
                if (shapes.lastOrNull() != shape) shapes += shape
            }
            assertTrue(shapes.size in 1..2, shapes.joinToString())
        }
    }

    @Test
    fun aNameIsReadWithTheHeadOfItsColumn() {
        assertEquals("Area: Build", policy.groupLabel("Area", "Build", chinese = false))
        assertEquals("区域：构建", policy.groupLabel("区域", "构建", chinese = true))
        assertEquals("Build", policy.groupLabel(" ", "Build", chinese = false), "a column without a head")
    }

    @Test
    fun recordsPutTheNarrowestShortColumnAtTheRight() {
        assertEquals(Records(2, listOf(1)), policy.records(natural(120, 300, 60), available = 358.0))
        assertEquals(Records(1, listOf(2)), policy.records(natural(120, 60, 300), available = 358.0))
        assertEquals(Records(2, listOf(1)), policy.records(natural(120, 300, 119), available = 358.0))
        assertEquals(Records(null, listOf(1, 2)), policy.records(natural(120, 300, 120), available = 358.0))
        assertEquals(Records(null, listOf(1, 2)), policy.records(natural(120, 40, 40), available = 100.0))
        assertEquals(Records(1, listOf(2)), policy.records(natural(120, 30, 30), available = 100.0), "first of equals")
    }

    @Test
    fun swipeCutsAColumnAtTheEdge() {
        val layout = policy.swipe(natural(92, 40, 40, 40, 40, 40, 40, 40), viewport = 358.0)
        assertEquals(8, layout.widths.size)
        assertEquals(92.0, layout.widths[0])
        layout.widths.drop(1).forEach { assertEquals(266 / 2.72, it, absoluteTolerance = 0.001) }
        assertEquals(92 + 7 * 266 / 2.72, layout.contentWidth, absoluteTolerance = 0.001)
    }

    @Test
    fun theFirstColumnIsNeverWiderThanHalf() {
        val layout = policy.swipe(natural(400, 40, 40, 40, 40), viewport = 358.0)
        assertEquals(179.0, layout.widths[0], absoluteTolerance = 0.001)
    }

    @Test
    fun shortNamesLeaveFourColumnsInViewAtTheEnd() {
        for (viewport in listOf(358.0, 380.0)) {
            val texts = natural(45, 47, 35, 41, 41, 41, 31, 41)
            val layout = policy.swipe(texts, viewport)
            assertEquals(viewport / 4, layout.widths[0], absoluteTolerance = 0.001)
            val air = layout.widths.mapIndexed { column, width -> if (column == 0) 0.0 else width - texts[column] }
            assertEquals(1..3, policy.visibleRange(0.0, layout.widths, viewport, air))
            assertEquals(5..8, policy.visibleRange(layout.contentWidth - viewport, layout.widths, viewport, air))
        }
    }

    @Test
    fun aNumberInTheFirstColumnLeavesNoEmptySpaceAtTheLeft() {
        val layout = policy.swipe(natural(20, 150, 40, 40, 40), viewport = 370.0, widensFirst = false)
        assertEquals(20.0, layout.widths[0])
        assertEquals(92.5, policy.swipe(natural(20, 150, 40, 40, 40), viewport = 370.0).widths[0])
        val long = policy.swipe(natural(300, 150, 40, 40, 40), viewport = 370.0, widensFirst = false)
        assertEquals(185.0, long.widths[0], "half of the width at most")
    }

    @Test
    fun aLongCellMakesItsColumnWider() {
        val layout = policy.swipe(natural(92, 150, 40, 40, 40), viewport = 358.0)
        assertEquals(166.0, layout.widths[1], absoluteTolerance = 0.001)
        assertTrue(layout.widths[2] > 97)
    }

    @Test
    fun anEdgeAtTheViewportEdgeIsMovedAway() {
        // 92 + 158 + 97.79 = 347.8, ten short of the 358 edge: the base grows until the third column is cut by 14.
        val layout = policy.swipe(natural(92, 142, 40, 40, 40), viewport = 358.0)
        assertEquals(158.0, layout.widths[1], absoluteTolerance = 0.001)
        assertEquals(266 / 2.72 + 25, layout.widths[2], absoluteTolerance = 0.001)
        var edge = 0.0
        for (width in layout.widths) {
            edge += width
            assertTrue(abs(edge - 358) >= policy.EDGE_TOLERANCE)
        }
    }

    @Test
    fun anEdgeOfOneLongColumnStays() {
        val layout = policy.swipe(natural(92, 250, 40, 40, 40), viewport = 358.0)
        assertEquals(266.0, layout.widths[1], absoluteTolerance = 0.001)
        assertEquals(266 / 2.72, layout.widths[2], absoluteTolerance = 0.001)
    }

    @Test
    fun whatIsInViewCountsEveryColumnTheSameWay() {
        val column = 266 / 2.72
        val widths = listOf(92.0) + List(7) { column }
        val air = listOf(0.0) + List(7) { column - 40 }
        val end = widths.sum() - 358
        fun range(offset: Double) = policy.visibleRange(offset, widths, viewport = 358.0, leadingAir = air)
        assertEquals(1..3, range(0.0))
        assertEquals(1..3, range(-30.0))
        assertEquals(2..4, range(column))
        assertEquals(3..5, range(92 + column))
        assertEquals(5..8, range(end))
        assertEquals(5..8, range(end + 50))
    }

    @Test
    fun aColumnWiderThanTheViewStillCounts() {
        val widths = listOf(92.0, 400.0, 100.0, 100.0, 100.0)
        assertEquals(1..1, policy.visibleRange(0.0, widths, viewport = 358.0))
        assertEquals(2..2, policy.visibleRange(60.0, widths, viewport = 358.0))
        assertEquals(1..1, policy.visibleRange(0.0, emptyList(), viewport = 358.0))
    }

    @Test
    fun caption() {
        assertEquals("1–3 of 8 columns", policy.caption(1..3, count = 8, chinese = false))
        assertEquals("第 1–3 列，共 8 列", policy.caption(1..3, count = 8, chinese = true))
        assertEquals("2 of 5 columns", policy.caption(2..2, count = 5, chinese = false))
        assertEquals("第 2 列，共 5 列", policy.caption(2..2, count = 5, chinese = true))
    }

    @Test
    fun numbersAndMeasures() {
        listOf(
            "1204", "1,204", "38 ms", "99.95%", "+12%", "−3.1", "$3.20", "1.2k", "3/5", "2m 14s", "12:30", "~40", "1.4 GB",
        ).forEach { assertTrue(policy.isMetric(it), it) }
        listOf("Pass", "v1.2", "/api/orders", "2 retries left today", "3 requests", "", "10 (max)")
            .forEach { assertFalse(policy.isMetric(it), it) }
        assertEquals(
            listOf(false, true, false, false, false),
            policy.numericColumns(listOf(listOf("orders", "38 ms", "—", ""), listOf("users", "—", "ok", "")), count = 5),
        )
    }
}
