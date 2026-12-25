package dev.antigravity.shared.markdown

import dev.antigravity.shared.model.UeSpec
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How a Markdown table is laid out in a reply. Pure numbers in, pure numbers out, so both platforms agree
 * (Swift twin: `AntigravityData/Models/MarkdownTableLayoutPolicy.swift`, same numbers, same test cases).
 *
 * - It fits, or only its first column has to wrap: a plain grid.
 * - Up to three columns, too wide: a list of records (title, a short column at the right, the rest under it).
 * - Four columns or more, too wide: the whole table swipes as one; the last column in view is always cut through its
 *   text, which is how you can tell there is more.
 * - One name for several rows: the name goes above them, and the rest is laid out without that column.
 */
public object MarkdownTableLayoutPolicy {

    public const val COLUMN_GAP: Double = UeSpec.Table.COLUMN.toDouble()

    /** In a table that swipes, the first column wraps in at most this share of the viewport. */
    public const val FIRST_COLUMN_SHARE: Double = 0.5

    /** In a grid, a first column that has to wrap keeps at least this share of the width. */
    public const val WRAPPED_FIRST_SHARE: Double = 0.4

    /** The widest column of a table with one row keeps at least this share, if it wraps so that the table is a grid. */
    public const val WRAPPED_WIDEST_SHARE: Double = 0.25

    /** Short names get this much of a table that moves: then the columns beside them are narrow enough for four at its end. */
    public const val SHORT_FIRST_SHARE: Double = 0.25

    /** So many columns are in view beside the first one: two whole ones and most of a third. */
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
        val rest = naturalWidths.drop(1).sum() + gap * (count - 1)
        return when {
            naturalWidths[0] + rest <= available -> Shape.GRID
            // Only the first column is too wide: it wraps in what is left.
            rest <= available * (1 - WRAPPED_FIRST_SHARE) -> Shape.GRID
            count <= 3 -> Shape.RECORDS
            else -> Shape.SWIPE
        }
    }

    /**
     * [shape] of a table with this many [rows] written. One row doesn't tell whether its name is for several rows, and then
     * its column goes. If that leaves a grid, the table is one already and its widest column wraps, or it would begin to
     * move with the first row and stop with the second.
     */
    public fun shape(naturalWidths: List<Double>, available: Double, rows: Int, gap: Double = COLUMN_GAP): Shape {
        val plain = shape(naturalWidths, available, gap)
        if (plain == Shape.GRID || rows > 1 || naturalWidths.size < 3) return plain
        val widest = naturalWidths.max()
        val left = available - gap * (naturalWidths.size - 1) - (naturalWidths.sum() - widest)
        val isGridWithoutNames = shape(naturalWidths.drop(1), available, gap) == Shape.GRID
        return if (isGridWithoutNames && left >= available * WRAPPED_WIDEST_SHARE) Shape.GRID else plain
    }

    // MARK: - Grid

    /**
     * Widths of the columns of a grid, without the gaps between them. With those they are as wide as [available]: what is
     * left over goes to the columns by their size, as on the web. If they are too wide, one wraps in what the others leave:
     * the first, or in a table with one row the widest.
     */
    public fun gridWidths(naturalWidths: List<Double>, available: Double, gap: Double = COLUMN_GAP): List<Double> {
        val count = naturalWidths.size
        if (count <= 1) return List(count) { available }
        val gaps = gap * (count - 1)
        val text = naturalWidths.sum()
        if (text <= 0) return List(count) { max(0.0, available - gaps) / count }
        val free = available - gaps - text
        if (free >= 0) return naturalWidths.map { it + free * it / text }
        val rest = text - naturalWidths[0] + gaps
        val wraps = if (rest <= available * (1 - WRAPPED_FIRST_SHARE)) 0 else naturalWidths.indexOf(naturalWidths.max())
        return naturalWidths.mapIndexed { column, width -> if (column == wraps) max(0.0, width + free) else width }
    }

    // MARK: - One name for several rows

    /** The rows where a new name starts, or null. Once there it stays while rows are added: the names go up once at most. */
    public fun groupStarts(firstColumn: List<String>, columns: Int): List<Int>? {
        if (columns < 3 || firstColumn.firstOrNull().isNullOrBlank()) return null
        var names = 0
        var empty = 0
        val isGrouped = firstColumn.any {
            if (it.isBlank()) empty++ else names++
            empty >= names
        }
        return if (isGrouped) firstColumn.indices.filter { firstColumn[it].isNotBlank() } else null
    }

    /** [groupStarts] for whole rows. */
    public fun groupStartsInRows(rows: List<List<String>>, columns: Int): List<Int>? =
        groupStarts(rows.take(writtenRows(rows)).map { it.firstOrNull().orEmpty() }, columns)

    /** How many rows say something. A last row without a word in it is still being written, and doesn't yet. */
    public fun writtenRows(rows: List<List<String>>): Int =
        if (rows.lastOrNull()?.all { it.isBlank() } == true) rows.size - 1 else rows.size

    /** What VoiceOver and TalkBack say for a name above its rows, with the head its column had: "Area: Build". */
    public fun groupLabel(head: String, name: String, chinese: Boolean): String = when {
        head.isBlank() -> name
        chinese -> "$head：$name"
        else -> "$head: $name"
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

    /** @property widths of all columns. The text of every column but the first starts [COLUMN_GAP] into it. */
    public data class Swipe(public val widths: List<Double>) {
        public val contentWidth: Double get() = widths.sum()
    }

    /**
     * @param widensFirst whether short cells of the first column get [SHORT_FIRST_SHARE]. Not if they are numbers or stand at
     *   the right of their column: that would be empty space at the left.
     */
    public fun swipe(naturalWidths: List<Double>, viewport: Double, widensFirst: Boolean = true): Swipe {
        val title = naturalWidths.firstOrNull()
        if (title == null || viewport <= 0) return Swipe(emptyList())
        val least = if (widensFirst) viewport * SHORT_FIRST_SHARE else 0.0
        val first = min(max(title, least), viewport * FIRST_COLUMN_SHARE)
        val room = viewport - first
        val others = naturalWidths.drop(1)
        fun widths(base: Double): List<Double> = others.map { max(base, it + COLUMN_GAP) }

        val base = room / COLUMNS_IN_VIEW
        val plain = widths(base)
        if (!hasEdgeNear(room, plain)) return Swipe(listOf(first) + plain)
        // Widen point by point until the column at the edge is cut. Forty points move every edge out of the way unless a
        // single long column causes it, and that one can't be moved: then the plain widths stand.
        for (extra in 1..40) {
            val wider = widths(base + extra)
            if (!hasEdgeNear(room, wider)) return Swipe(listOf(first) + wider)
        }
        return Swipe(listOf(first) + plain)
    }

    private fun hasEdgeNear(room: Double, widths: List<Double>): Boolean {
        var edge = 0.0
        for (width in widths) {
            edge += width
            if (abs(edge - room) < EDGE_TOLERANCE) return true
            if (edge > room + EDGE_TOLERANCE) return false
        }
        return false
    }

    // MARK: - What is in view

    /**
     * 1-based range of the columns whose text is fully in view, the first one counted like the others: an eight-column
     * table reads "1–3 of 8" at the start and "5–8 of 8" at the end.
     *
     * @param leadingAir blank points at the left of each column's cells. Numbers sit at the right of their column, so a
     *   column that is slightly out of view is still readable. Missing values count as 0.
     */
    public fun visibleRange(
        offset: Double,
        widths: List<Double>,
        viewport: Double,
        leadingAir: List<Double> = emptyList(),
    ): IntRange {
        if (widths.isEmpty()) return 1..1
        val farthest = max(0.0, widths.sum() - viewport)
        val start = min(max(0.0, offset), farthest)
        val end = start + viewport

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

        // No column fits in the view: the one that fills most of it.
        return if (lowest < 0) (nearest + 1)..(nearest + 1) else (lowest + 1)..(highest + 1)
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
