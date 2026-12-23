package dev.antigravity.shared.markdown

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How a Markdown table is laid out in a reply. Pure numbers in, pure numbers out, so both platforms agree
 * (Swift twin: `AntigravityData/Models/MarkdownTableLayoutPolicy.swift`, same numbers, same test cases).
 *
 * - It fits: a plain grid.
 * - Up to three columns, too wide: a list of records (title, a short column at the right, the rest under it).
 * - Four columns or more, too wide: the first column holds still and the others swipe; the last column in view is
 *   always cut through its text, which is how you can tell there is more.
 */
public object MarkdownTableLayoutPolicy {

    public const val COLUMN_GAP: Double = 16.0
    public const val SWIPE_CELL_AIR: Double = 12.0

    /** The still column never takes more than this share of the viewport. */
    public const val STILL_COLUMN_SHARE: Double = 0.4

    /** So many moving columns are in view at once: two whole ones and most of a third. */
    public const val COLUMNS_IN_VIEW: Double = 2.72

    /** A column edge closer than this to the viewport edge would look like the end of the table. */
    public const val EDGE_TOLERANCE: Double = 14.0

    /** A cell longer than this share of the viewport wraps instead of making its column wider. */
    public const val LONGEST_CELL_SHARE: Double = 0.62

    // MARK: - Shape

    public enum class Shape { GRID, RECORDS, SWIPE }

    /** `naturalWidths[j]` is the widest cell of column j, head included, on one line. */
    public fun shape(naturalWidths: List<Double>, available: Double, gap: Double = COLUMN_GAP): Shape {
        val count = naturalWidths.size
        if (count <= 1) return Shape.GRID
        val needed = naturalWidths.sum() + gap * (count - 1)
        return when {
            needed <= available -> Shape.GRID
            count <= 3 -> Shape.RECORDS
            else -> Shape.SWIPE
        }
    }

    // MARK: - Records

    /**
     * @property side the column at the right of the title, if one is short enough.
     * @property rest the columns under the title, in their own order.
     */
    public data class Records(public val side: Int?, public val rest: List<Int>)

    public fun records(naturalWidths: List<Double>, available: Double): Records {
        if (naturalWidths.size <= 1) return Records(side = null, rest = emptyList())
        var narrowest = 1
        for (column in 2 until naturalWidths.size) {
            if (naturalWidths[column] < naturalWidths[narrowest]) narrowest = column
        }
        val side = narrowest.takeIf { naturalWidths[it] <= available / 3 }
        return Records(side = side, rest = (1 until naturalWidths.size).filter { it != side })
    }

    // MARK: - Swipe

    /**
     * @property first width of the still first column.
     * @property widths widths of the moving columns (table columns 1, 2, 3 ...).
     */
    public data class Swipe(public val first: Double, public val widths: List<Double>) {
        public val contentWidth: Double get() = widths.sum()
    }

    public fun swipe(naturalWidths: List<Double>, viewport: Double): Swipe {
        val title = naturalWidths.firstOrNull()
        if (title == null || viewport <= 0) return Swipe(first = 0.0, widths = emptyList())
        val first = min(title, viewport * STILL_COLUMN_SHARE)
        val track = viewport - first
        val moving = naturalWidths.drop(1)
        fun widths(base: Double): List<Double> = moving.map { max(base, it + SWIPE_CELL_AIR) }

        val base = track / COLUMNS_IN_VIEW
        val plain = widths(base)
        if (!hasEdgeNear(track, plain)) return Swipe(first, plain)
        // Widen point by point until the column at the edge is cut. Forty points move every edge out of the way unless a
        // single long column causes it, and that one can't be moved: then the plain widths stand.
        for (extra in 1..40) {
            val wider = widths(base + extra)
            if (!hasEdgeNear(track, wider)) return Swipe(first, wider)
        }
        return Swipe(first, plain)
    }

    private fun hasEdgeNear(track: Double, widths: List<Double>): Boolean {
        var edge = 0.0
        for (width in widths) {
            edge += width
            if (abs(edge - track) < EDGE_TOLERANCE) return true
            if (edge > track + EDGE_TOLERANCE) return false
        }
        return false
    }

    // MARK: - What is in view

    /**
     * 1-based range of the columns whose text is fully in view. The still first column counts only at the start, so an
     * eight-column table reads "1–3 of 8" there and "6–8 of 8" at the end.
     *
     * @param leadingAir blank points at the left of each moving column's cells. Numbers sit at the right of their
     *   column, so a column slightly under the still one is still readable. Missing values count as 0.
     */
    public fun visibleRange(
        offset: Double,
        first: Double,
        widths: List<Double>,
        viewport: Double,
        leadingAir: List<Double> = emptyList(),
    ): IntRange {
        if (widths.isEmpty()) return 1..1
        val track = viewport - first
        val farthest = max(0.0, widths.sum() - track)
        val start = min(max(0.0, offset), farthest)
        val end = start + track

        var lowest = -1
        var highest = -1
        var nearest = 0
        var nearestOverlap = -1.0
        var left = 0.0
        for (index in widths.indices) {
            val width = widths[index]
            val right = left + width
            val air = min(max(0.0, leadingAir.getOrElse(index) { 0.0 }), width)
            if (left + air >= start - 0.5 && right <= end + 0.5) {
                if (lowest < 0) lowest = index
                highest = index
            }
            val overlap = min(right, end) - max(left, start)
            if (overlap > nearestOverlap) {
                nearestOverlap = overlap
                nearest = index
            }
            left = right
        }

        if (start <= 0.5) return 1..(highest + 2)
        // Moving column 0 is table column 2.
        val from = if (lowest >= 0) lowest else nearest
        val to = if (highest >= 0) highest else nearest
        return (from + 2)..(to + 2)
    }

    /** "1–3 of 8 columns". */
    public fun caption(range: IntRange, count: Int, chinese: Boolean): String = when {
        range.first == range.last && chinese -> "第 ${range.first} 列，共 $count 列"
        range.first == range.last -> "${range.first} of $count columns"
        chinese -> "第 ${range.first}–${range.last} 列，共 $count 列"
        else -> "${range.first}–${range.last} of $count columns"
    }

    // MARK: - Numbers go right

    /**
     * Columns whose every filled body cell is a number or a measure (`1,204`, `38 ms`, `99.95%`, `$3.20`, `2m 14s`).
     * A dash or an empty cell says nothing either way.
     */
    public fun numericColumns(rows: List<List<String>>, count: Int): List<Boolean> =
        List(max(0, count)) { column ->
            var found = false
            for (row in rows) {
                val text = row.getOrNull(column)?.trim() ?: continue
                if (text.isEmpty() || text == "—" || text == "–" || text == "-") continue
                if (!isMetric(text)) return@List false
                found = true
            }
            found
        }

    public fun isMetric(text: String): Boolean {
        // Longer than any measure: a sentence, no need to split it.
        if (text.length > 40) return false
        val tokens = text.split(' ', '\t', '\n', '\u00A0').filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > 3 || !isMetricToken(tokens[0])) return false
        for (index in 1 until tokens.size) {
            if (!isUnit(tokens[index]) && !isMetricToken(tokens[index])) return false
        }
        return true
    }

    private fun isUnit(token: String): Boolean =
        token == "%" || (token.length <= 4 && token.all { it.isLetter() || it == '/' })

    private fun isMetricToken(token: String): Boolean {
        val rest = token.trimStart { it in "+-−±~≈<>≤≥$€£¥" }
        if (rest.isEmpty() || rest[0] !in '0'..'9') return false
        var letters = 0
        for (mark in rest) {
            if (mark in '0'..'9' || mark in ".,:/%_×") continue
            if (!mark.isLetter()) return false
            letters += 1
            if (letters > 4) return false
        }
        return true
    }
}
