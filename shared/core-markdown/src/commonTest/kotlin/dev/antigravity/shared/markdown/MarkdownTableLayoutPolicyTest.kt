package dev.antigravity.shared.markdown

import dev.antigravity.shared.markdown.MarkdownTableLayoutPolicy.Records
import dev.antigravity.shared.markdown.MarkdownTableLayoutPolicy.Shape
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        assertEquals(92.0, layout.first)
        assertEquals(7, layout.widths.size)
        layout.widths.forEach { assertEquals(266 / 2.72, it, absoluteTolerance = 0.001) }
    }

    @Test
    fun theStillColumnIsNeverWiderThanFourTenths() {
        val layout = policy.swipe(natural(400, 40, 40, 40, 40), viewport = 358.0)
        assertEquals(143.2, layout.first, absoluteTolerance = 0.001)
    }

    @Test
    fun aLongCellMakesItsColumnWider() {
        val layout = policy.swipe(natural(92, 150, 40, 40, 40), viewport = 358.0)
        assertEquals(162.0, layout.widths[0], absoluteTolerance = 0.001)
        assertTrue(layout.widths[1] > 97)
    }

    @Test
    fun anEdgeAtTheViewportEdgeIsMovedAway() {
        // 158 + 97.79 = 255.8, ten short of the 266 edge: the base grows until the second column is cut by 14.
        val layout = policy.swipe(natural(92, 146, 40, 40, 40), viewport = 358.0)
        assertEquals(158.0, layout.widths[0], absoluteTolerance = 0.001)
        assertEquals(266 / 2.72 + 25, layout.widths[1], absoluteTolerance = 0.001)
        var edge = 0.0
        for (width in layout.widths) {
            edge += width
            assertTrue(abs(edge - 266) >= policy.EDGE_TOLERANCE)
        }
    }

    @Test
    fun anEdgeOfOneLongColumnStays() {
        val layout = policy.swipe(natural(92, 254, 40, 40, 40), viewport = 358.0)
        assertEquals(266.0, layout.widths[0], absoluteTolerance = 0.001)
        assertEquals(266 / 2.72, layout.widths[1], absoluteTolerance = 0.001)
    }

    @Test
    fun whatIsInViewAtTheStartAndAtTheEnd() {
        val widths = List(7) { 266 / 2.72 }
        val air = widths.map { it - 40 }
        val end = widths.sum() - 266
        fun range(offset: Double) = policy.visibleRange(offset, first = 92.0, widths, viewport = 358.0, leadingAir = air)
        assertEquals(1..3, range(0.0))
        assertEquals(1..3, range(-30.0))
        assertEquals(6..8, range(end))
        assertEquals(6..8, range(end + 50))
        assertEquals(3..4, range(widths[0]))
    }

    @Test
    fun aColumnWiderThanTheViewStillCounts() {
        val widths = listOf(400.0, 100.0, 100.0, 100.0)
        assertEquals(1..1, policy.visibleRange(0.0, first = 92.0, widths, viewport = 358.0))
        assertEquals(2..2, policy.visibleRange(60.0, first = 92.0, widths, viewport = 358.0))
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
