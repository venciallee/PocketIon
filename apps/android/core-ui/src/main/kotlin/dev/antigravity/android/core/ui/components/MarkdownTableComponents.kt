package dev.antigravity.android.core.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.markdown.MarkdownInline
import dev.antigravity.shared.markdown.MarkdownTableAlignment
import dev.antigravity.shared.markdown.MarkdownTableLayoutPolicy
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/*
 * Tables in a reply have no frame and no fill (`v2-ds-chat-render`). They fit: a grid. Up to three columns that don't fit:
 * a list of records. More: the whole table swipes as one. One name for several rows goes above them.
 * [MarkdownTableLayoutPolicy] decides; this file measures and draws.
 */

private val COLUMN_GAP = MarkdownTableLayoutPolicy.COLUMN_GAP.dp
private val ROW_AIR = UeSpec.Table.ROW.dp
private val NAME_ABOVE = UeSpec.Table.NAME_ABOVE.dp
private val NAME_BELOW = UeSpec.Table.NAME_BELOW.dp
private val HEAD_AIR = 8.dp
private val HAIRLINE = 1.dp
private val FADE_MORE = 34.dp
private val FADE_BEFORE = 14.dp
private val INDICATOR = 3.dp
private const val INDICATOR_SHOWN_MS = 1_000L
private const val INDICATOR_FADE_MS = 300

/** Only the cells that look widest are measured, so a long table costs as much as a short one. */
private const val MEASURED_CELLS_PER_COLUMN = 6

private val NO_CELL = emptyList<MarkdownInline>()
private val NO_LINK: (String, String?) -> Unit = { _, _ -> }

/**
 * What a table says, read once per table. If the first column has one name for several rows, it is taken out: [name] gives
 * the name above a row, and the columns count from the next one.
 */
internal class ReplyTable(val table: MarkdownBlock.Table) {
    private val writtenColumns: Int = max(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    private val texts: List<List<String>> = table.rows.map { row -> row.map { cell -> cell.joinToString("") { it.plainText } } }
    private val headTexts: List<String> = table.headers.map { cell -> cell.joinToString("") { it.plainText } }
    private val nameRows: Set<Int>? = MarkdownTableLayoutPolicy.groupStartsInRows(texts, writtenColumns)?.toSet()
    private val firstColumn: Int = if (nameRows == null) 0 else 1

    val isGrouped: Boolean get() = nameRows != null
    val columnCount: Int = writtenColumns - firstColumn
    val rowCount: Int get() = table.rows.size
    val writtenRows: Int = MarkdownTableLayoutPolicy.writtenRows(texts)
    val isNumeric: List<Boolean> = MarkdownTableLayoutPolicy.numericColumns(texts, writtenColumns).drop(firstColumn)

    /** What the Markdown says, or by what is in the column: numbers go right. */
    val aligns: List<TextAlign> = List(columnCount) { column ->
        when (table.alignments.getOrNull(column + firstColumn)) {
            MarkdownTableAlignment.LEADING -> TextAlign.Start
            MarkdownTableAlignment.CENTER -> TextAlign.Center
            MarkdownTableAlignment.TRAILING -> TextAlign.End
            null -> if (isNumeric[column]) TextAlign.End else TextAlign.Start
        }
    }

    fun head(column: Int): List<MarkdownInline> = table.headers.getOrElse(column + firstColumn) { NO_CELL }

    fun cell(row: Int, column: Int): List<MarkdownInline> = table.rows[row].getOrElse(column + firstColumn) { NO_CELL }

    /** The name above [row], for it and the rows under it. */
    fun name(row: Int): List<MarkdownInline>? = if (isNamed(row)) table.rows[row].first() else null

    /** "Area: Build": out of its column, a name is read with the head it had there. */
    fun nameLabel(row: Int, isChinese: Boolean): String =
        MarkdownTableLayoutPolicy.groupLabel(headTexts.firstOrNull().orEmpty().trim(), texts[row].first().trim(), isChinese)

    /** Some tables give a name a row of its own. Without the name nothing is left of it. */
    fun hasCells(row: Int): Boolean = !isNamed(row) || texts[row].drop(1).any { it.isNotBlank() }

    /** Lines are between rows, and with names only between the rows of one name. */
    fun hasLineBelow(row: Int): Boolean = row < rowCount - 1 && !isNamed(row + 1)

    private fun isNamed(row: Int): Boolean = nameRows?.contains(row) == true

    /** The table as it was written, tabs between the cells: what a sheet, a note or a message takes as a table. */
    fun plainText(): String = buildString {
        fun line(cells: List<String>) {
            if (isNotEmpty()) append('\n')
            cells.forEachIndexed { index, cell ->
                if (index > 0) append('\t')
                append(cell.replace('\n', ' '))
            }
        }
        if (headTexts.isNotEmpty()) line(headTexts)
        texts.forEach(::line)
    }

    /** Everything the column widths depend on besides the text size. */
    private val widthKey: String by lazy(LazyThreadSafetyMode.NONE) {
        buildString {
            fun cell(inlines: List<MarkdownInline>, text: String) {
                append(text).append('\u001F').append(inlines.hashCode()).append('\u001F')
            }
            append(writtenColumns).append('|')
            headTexts.forEachIndexed { column, text -> cell(table.headers[column], text) }
            texts.forEachIndexed { row, cells ->
                append('\u001E')
                cells.forEachIndexed { column, text -> cell(table.rows[row][column], text) }
            }
        }
    }

    /** The widest cell of each column, head included, on one line, in dp. */
    fun naturalWidths(measure: ReplyTableMeasure, cell: TextStyle, head: TextStyle): List<Float> {
        val density = measure.density
        val key = "${cell.lineHeight.value}|${density.density}|${density.fontScale}|$widthKey"
        return AndroidMarkdownTableWidthCache.getOrCompute(key) {
            List(columnCount) { column ->
                val widest = widestCandidates(column).maxOfOrNull { row -> measure.width(cell(row, column), cell) } ?: 0f
                // Half a point of air: rounding to whole pixels must never make the widest cell wrap.
                max(widest, measure.width(head(column), head)) + 0.5f
            }
        }
    }

    private fun widestCandidates(column: Int): List<Int> {
        if (texts.size <= MEASURED_CELLS_PER_COLUMN) return texts.indices.toList()
        val best = ArrayList<Pair<Int, Int>>(MEASURED_CELLS_PER_COLUMN + 1)
        texts.forEachIndexed { row, cells ->
            val weight = weight(cells.getOrNull(column + firstColumn).orEmpty())
            if (best.size < MEASURED_CELLS_PER_COLUMN || weight > best.last().second) {
                val at = best.indexOfFirst { it.second < weight }.let { if (it < 0) best.size else it }
                best.add(at, row to weight)
                if (best.size > MEASURED_CELLS_PER_COLUMN) best.removeAt(best.lastIndex)
            }
        }
        return best.map { it.first }
    }

    /** Of the longest line: a full-width character is an em, any other about 0.55. */
    private fun weight(text: String): Int {
        var longest = 0
        var line = 0
        for (mark in text) {
            when {
                mark == '\n' -> {
                    longest = max(longest, line)
                    line = 0
                }
                mark.code >= 0x2E80 -> line += 20
                mark in "iljtfrI.,:;|'! " -> line += 6
                mark in "mwMW@%" -> line += 17
                else -> line += 11
            }
        }
        return max(longest, line)
    }
}

/** Measures one cell on one line. Each cell once: it keeps its width while the rest of its table still streams in. */
internal class ReplyTableMeasure(resolver: FontFamily.Resolver, val density: Density, direction: LayoutDirection) {
    private data class Key(
        val cell: List<MarkdownInline>,
        val size: Float,
        val weight: FontWeight?,
        val density: Float,
        val fontScale: Float,
    )

    private val measurer by lazy(LazyThreadSafetyMode.NONE) { TextMeasurer(resolver, density, direction, cacheSize = 0) }
    private val edges = ReplyEdgeCharacters(resolver, density, direction)

    fun width(cell: List<MarkdownInline>, style: TextStyle): Float {
        if (cell.isEmpty()) return 0f
        val key = Key(cell, style.fontSize.value, style.fontWeight, density.density, density.fontScale)
        synchronized(cache) { cache[key] }?.let { return it }
        val content = buildReplyText(cell, style, NO_COLORS, density, edges, NO_LINK, wordRoom = Dp.Infinity, keepWhole = Dp.Infinity)
        val made = measureReplyTextWidthPx(measurer, content, style) / density.density
        synchronized(cache) { cache[key] = made }
        return made
    }

    companion object {
        private const val MAX_ENTRIES = 1024
        private val NO_COLORS = ReplyTextColors(Color.Unspecified, Color.Unspecified, Color.Unspecified)
        private val cache = object : LinkedHashMap<Key, Float>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Float>?): Boolean = size > MAX_ENTRIES
        }

        fun clearAll() = synchronized(cache) { cache.clear() }
    }
}

@Composable
private fun rememberReplyTableMeasure(): ReplyTableMeasure {
    val resolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember(resolver, density, direction) { ReplyTableMeasure(resolver, density, direction) }
}

/** A table in a reply. Hold it to copy it. */
@Composable
fun PocketIonMarkdownTableCard(
    table: MarkdownBlock.Table,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    title: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val clipboard = LocalClipboardManager.current
    val model = remember(table) { ReplyTable(table) }
    val measure = rememberReplyTableMeasure()
    val type = style.reply
    val natural = remember(model, measure, type) { model.naturalWidths(measure, type.cell, type.tableHead) }
    var showsWholeTable by rememberSaveable { mutableStateOf(false) }
    val copyLabel = tr("Copy table", "复制表格")
    val holdActions = remember(model, clipboard, copyLabel) {
        listOf(
            ReplyHoldAction(copyLabel, tag = "markdown-table-copy") {
                clipboard.setText(AnnotatedString(model.plainText()))
            },
        )
    }

    // Holding a table copies all of it, so its words are not selected one by one.
    DisableSelection {
        ReplyHoldMenu(
            actions = holdActions,
            modifier = modifier
                .fillMaxWidth()
                .testTag("markdown-table-card")
                .semantics { collectionInfo = CollectionInfo(rowCount = model.rowCount + 1, columnCount = model.columnCount) },
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val available = maxWidth.value.toDouble()
                val naturals = remember(natural) { natural.map { it.toDouble() } }
                when (remember(naturals, available, model) { MarkdownTableLayoutPolicy.shape(naturals, available, model.writtenRows) }) {
                    MarkdownTableLayoutPolicy.Shape.GRID -> GridTable(model, naturals, available, onLinkClick)
                    MarkdownTableLayoutPolicy.Shape.RECORDS -> RecordsTable(model, naturals, available, onLinkClick)
                    MarkdownTableLayoutPolicy.Shape.SWIPE -> SwipeTable(model, naturals, available, onLinkClick) {
                        showsWholeTable = true
                    }
                }
            }
        }
    }

    if (showsWholeTable) {
        ReplyTableFullScreen(
            model = model,
            title = title?.takeIf { it.isNotBlank() } ?: UeWords.table(LocalAppLanguage.current),
            onLinkClick = onLinkClick,
            onDismiss = { showsWholeTable = false },
        )
    }
}

private fun Modifier.lineBelow(color: Color): Modifier = drawBehind {
    val height = HAIRLINE.toPx()
    drawRect(color, Offset(0f, size.height - height), Size(size.width, height))
}

/** @param room how wide its text can be. Code that fits in it stays whole, on the next line if it has to. */
@Composable
private fun TableCell(
    inlines: List<MarkdownInline>,
    isHead: Boolean,
    align: TextAlign,
    color: Color,
    room: Dp,
    onLinkClick: (String, String?) -> Unit,
    modifier: Modifier,
    style: TextStyle = LocalPocketIonStyle.current.reply.let { if (isHead) it.tableHead else it.cell },
) {
    val wordRoom = room - CHIP_PADDING_X * 2
    ReplyText(
        content = rememberReplyText(
            inlines = inlines,
            style = style,
            onLinkClick = onLinkClick,
            strong = if (isHead) color else LocalPocketIonStyle.current.colors.inkReading,
            wordRoom = wordRoom,
            keepWhole = wordRoom,
        ),
        style = style,
        color = color,
        textAlign = align,
        modifier = modifier,
    )
}

/** The name above [row], if one starts there: a heading, read with the head its column had. */
@Composable
private fun GroupName(
    model: ReplyTable,
    row: Int,
    room: Dp,
    onLinkClick: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalPocketIonStyle.current.reply.tableName,
    tag: String = "markdown-table-name-$row",
) {
    val name = model.name(row) ?: return
    val label = model.nameLabel(row, LocalAppLanguage.current.isChinese)
    TableCell(
        inlines = name,
        isHead = false,
        align = TextAlign.Start,
        color = LocalPocketIonStyle.current.colors.inkReading,
        room = room,
        onLinkClick = onLinkClick,
        modifier = modifier
            .testTag(tag)
            .semantics {
                heading()
                contentDescription = label
            }
            .padding(top = NAME_ABOVE, bottom = NAME_BELOW),
        style = style,
    )
}

/** Every row under the name it has, with the lines between them. [lastAir]: under the last row. */
@Composable
private fun TableRows(
    model: ReplyTable,
    lastAir: Dp,
    name: @Composable (row: Int) -> Unit,
    cells: @Composable (row: Int, modifier: Modifier) -> Unit,
) {
    val line = LocalPocketIonStyle.current.colors.cardBorder
    for (row in 0 until model.rowCount) {
        name(row)
        if (!model.hasCells(row)) continue
        cells(
            row,
            Modifier
                .testTag("markdown-table-row-$row")
                .then(if (model.hasLineBelow(row)) Modifier.lineBelow(line) else Modifier)
                .padding(top = ROW_AIR, bottom = if (row == model.rowCount - 1) lastAir else ROW_AIR),
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// It fits
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun GridTable(
    model: ReplyTable,
    naturals: List<Double>,
    available: Double,
    onLinkClick: (String, String?) -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val widths = remember(naturals, available) { MarkdownTableLayoutPolicy.gridWidths(naturals, available) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("markdown-table-header")
                .lineBelow(colors.hairlineStrong)
                .padding(bottom = HEAD_AIR),
            horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        ) {
            for (column in 0 until model.columnCount) {
                TableCell(
                    inlines = model.head(column),
                    isHead = true,
                    align = model.aligns[column],
                    color = colors.inkSecondary,
                    room = widths[column].dp,
                    onLinkClick = onLinkClick,
                    modifier = Modifier.width(widths[column].dp).testTag("markdown-table-header-cell-$column"),
                )
            }
        }
        TableRows(model, lastAir = 0.dp, name = { GroupName(model, it, available.dp, onLinkClick) }) { row, modifier ->
            Row(modifier = Modifier.fillMaxWidth().then(modifier), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
                for (column in 0 until model.columnCount) {
                    TableCell(
                        inlines = model.cell(row, column),
                        isHead = false,
                        align = model.aligns[column],
                        color = if (column == 0) colors.inkReading else colors.inkBody,
                        room = widths[column].dp,
                        onLinkClick = onLinkClick,
                        modifier = Modifier.width(widths[column].dp).testTag("markdown-table-cell-$row-$column"),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Up to three columns that don't fit
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun RecordsTable(
    model: ReplyTable,
    naturals: List<Double>,
    available: Double,
    onLinkClick: (String, String?) -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val records = remember(naturals, available) { MarkdownTableLayoutPolicy.records(naturals, available) }
    val sideRoom = records.side?.let { naturals[it].dp } ?: 0.dp
    val titleRoom = available.dp - if (records.side == null) 0.dp else sideRoom + COLUMN_GAP
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("markdown-table-header")
                .lineBelow(colors.hairlineStrong)
                .padding(bottom = HEAD_AIR),
            horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        ) {
            TableCell(
                inlines = model.head(0),
                isHead = true,
                align = TextAlign.Start,
                color = colors.inkSecondary,
                room = titleRoom,
                onLinkClick = onLinkClick,
                modifier = Modifier.weight(1f).testTag("markdown-table-header-cell-0"),
            )
            records.side?.let { side ->
                TableCell(
                    inlines = model.head(side),
                    isHead = true,
                    align = TextAlign.End,
                    color = colors.inkSecondary,
                    room = sideRoom,
                    onLinkClick = onLinkClick,
                    modifier = Modifier.testTag("markdown-table-header-cell-$side"),
                )
            }
        }
        TableRows(model, lastAir = 0.dp, name = { GroupName(model, it, available.dp, onLinkClick) }) { row, modifier ->
            Column(modifier = Modifier.fillMaxWidth().then(modifier), verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s2)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
                    TableCell(
                        inlines = model.cell(row, 0),
                        isHead = false,
                        align = TextAlign.Start,
                        color = colors.inkReading,
                        room = titleRoom,
                        onLinkClick = onLinkClick,
                        modifier = Modifier.weight(1f).testTag("markdown-table-cell-$row-0"),
                    )
                    records.side?.let { side ->
                        TableCell(
                            inlines = model.cell(row, side),
                            isHead = false,
                            align = TextAlign.End,
                            color = colors.inkBody,
                            room = sideRoom,
                            onLinkClick = onLinkClick,
                            modifier = Modifier.testTag("markdown-table-cell-$row-$side"),
                        )
                    }
                }
                for (column in records.rest) {
                    val inlines = model.cell(row, column)
                    if (inlines.isEmpty()) continue
                    TableCell(
                        inlines = inlines,
                        isHead = false,
                        align = TextAlign.Start,
                        color = colors.inkSecondary,
                        room = available.dp,
                        onLinkClick = onLinkClick,
                        modifier = Modifier.fillMaxWidth().testTag("markdown-table-cell-$row-$column"),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Four columns or more that don't fit
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun SwipeTable(
    model: ReplyTable,
    naturals: List<Double>,
    viewport: Double,
    onLinkClick: (String, String?) -> Unit,
    onExpand: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val scroll = rememberScrollState()
    val nameBands = remember { mutableStateMapOf<Int, NameBand>() }

    // A long cell wraps instead of making its column wider than most of the screen.
    val clamped = remember(naturals, viewport) {
        naturals.map { min(it, viewport * MarkdownTableLayoutPolicy.LONGEST_CELL_SHARE) }
    }
    val plan = remember(clamped, viewport, model) {
        MarkdownTableLayoutPolicy.swipe(clamped, viewport, widensFirst = !model.isNumeric[0] && model.aligns[0] == TextAlign.Start)
    }
    val leadingAir = remember(clamped, plan, model) {
        plan.widths.mapIndexed { column, width ->
            val gap = if (column == 0) 0.0 else MarkdownTableLayoutPolicy.COLUMN_GAP
            when (model.aligns[column]) {
                TextAlign.End -> width - clamped[column]
                TextAlign.Center -> max(gap, (width - clamped[column]) / 2)
                else -> gap
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("markdown-table-track")
                .scrollIndicator(scroll, colors.scrollIndicator, style.reducedMotion)
                .edgeFades(scroll, nameBands)
                .horizontalScroll(scroll),
        ) {
            Row(
                modifier = Modifier
                    .testTag("markdown-table-header")
                    .lineBelow(colors.hairlineStrong)
                    .padding(bottom = HEAD_AIR),
            ) {
                for (column in 0 until model.columnCount) {
                    TableCell(
                        inlines = model.head(column),
                        isHead = true,
                        align = model.aligns[column],
                        color = colors.inkSecondary,
                        room = plan.cellWidth(column),
                        onLinkClick = onLinkClick,
                        modifier = Modifier.swipeCell(plan, column).testTag("markdown-table-header-cell-$column"),
                    )
                }
            }
            TableRows(
                model = model,
                lastAir = ROW_AIR,
                name = { row -> if (model.name(row) != null) StillName(model, row, viewport, scroll, nameBands, onLinkClick) },
            ) { row, modifier ->
                Row(modifier = modifier) {
                    for (column in 0 until model.columnCount) {
                        TableCell(
                            inlines = model.cell(row, column),
                            isHead = false,
                            align = model.aligns[column],
                            color = if (column == 0) colors.inkReading else colors.inkBody,
                            room = plan.cellWidth(column),
                            onLinkClick = onLinkClick,
                            modifier = Modifier.swipeCell(plan, column).testTag("markdown-table-cell-$row-$column"),
                        )
                    }
                }
            }
        }
        ReplyFootLine(
            onExpand = onExpand,
            expandLabel = tr("Open the whole table", "打开完整表格"),
            expandTag = "markdown-table-expand",
        ) {
            ColumnsInView(scroll, plan, leadingAir, viewport, model.columnCount)
        }
    }
}

private fun Modifier.swipeCell(plan: MarkdownTableLayoutPolicy.Swipe, column: Int): Modifier =
    width(plan.widths[column].dp).padding(start = if (column == 0) 0.dp else COLUMN_GAP)

private fun MarkdownTableLayoutPolicy.Swipe.cellWidth(column: Int): Dp =
    widths[column].dp - if (column == 0) 0.dp else COLUMN_GAP

/** Top and bottom of a name in its table, in pixels. */
private data class NameBand(val top: Float, val bottom: Float)

/** While its table moves sideways, a name holds still at the left edge of what is in view. */
@Composable
private fun StillName(
    model: ReplyTable,
    row: Int,
    viewport: Double,
    scroll: ScrollState,
    bands: MutableMap<Int, NameBand>,
    onLinkClick: (String, String?) -> Unit,
) {
    DisposableEffect(bands, row) {
        onDispose { bands.remove(row) }
    }
    // Right to left, a table scrolls the other way.
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    GroupName(
        model = model,
        row = row,
        room = viewport.dp,
        onLinkClick = onLinkClick,
        modifier = Modifier
            .width(viewport.dp)
            .onPlaced { place ->
                val top = place.positionInParent().y
                bands[row] = NameBand(top, top + place.size.height)
            }
            .graphicsLayer { translationX = scroll.value.toFloat() * direction },
    )
}

/** "1–3 of 8 columns". On its own, so scrolling composes this line and only when its words change. */
@Composable
private fun ColumnsInView(
    scroll: ScrollState,
    plan: MarkdownTableLayoutPolicy.Swipe,
    leadingAir: List<Double>,
    viewport: Double,
    columnCount: Int,
) {
    val style = LocalPocketIonStyle.current
    val density = LocalDensity.current.density
    val isChinese = LocalAppLanguage.current.isChinese
    fun caption(range: IntRange) = MarkdownTableLayoutPolicy.caption(range, columnCount, isChinese)
    val shown by remember(scroll, plan, leadingAir, viewport, columnCount, density, isChinese) {
        derivedStateOf {
            caption(
                MarkdownTableLayoutPolicy.visibleRange(
                    // The columns are drawn on whole pixels, so the end of the scroll can be a little before the plan's end.
                    offset = if (scroll.canScrollForward) (scroll.value / density).toDouble() else plan.contentWidth,
                    widths = plan.widths,
                    viewport = viewport,
                    leadingAir = leadingAir,
                ),
            )
        }
    }
    Box {
        // The longest it gets keeps its room, so nothing moves when large text wraps one count and not the next.
        Text(
            text = caption(max(1, columnCount - 1)..columnCount),
            style = style.reply.cell,
            modifier = Modifier.alpha(0f).clearAndSetSemantics {},
        )
        Text(
            text = shown,
            style = style.reply.cell,
            color = style.colors.inkMuted,
            modifier = Modifier.testTag("markdown-table-range"),
        )
    }
}

/**
 * The right edge fades over 34 until the end is reached, the left one over 14 once scrolled; the [names] don't move, so
 * nothing of them fades. Two still brushes on one layer; they are read as two booleans, so scrolling itself invalidates
 * nothing here.
 */
private fun Modifier.edgeFades(scroll: ScrollState, names: Map<Int, NameBand>): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithCache {
        val hasMore = derivedStateOf { scroll.value < scroll.maxValue }
        val isMoved = derivedStateOf { scroll.value > 0 }
        val more = min(FADE_MORE.toPx(), size.width)
        val before = min(FADE_BEFORE.toPx(), size.width)
        val moreBrush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - more, endX = size.width)
        val beforeBrush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = before)
        onDrawWithContent {
            drawContent()
            if (!hasMore.value && !isMoved.value) return@onDrawWithContent
            var top = 0f
            fun fadeDownTo(bottom: Float) {
                val height = bottom - top
                if (height <= 0f) return
                if (hasMore.value) {
                    drawRect(moreBrush, Offset(size.width - more, top), Size(more, height), blendMode = BlendMode.DstIn)
                }
                if (isMoved.value) {
                    drawRect(beforeBrush, Offset(0f, top), Size(before, height), blendMode = BlendMode.DstIn)
                }
            }
            for (name in names.values.sortedBy { it.top }) {
                fadeDownTo(name.top)
                top = name.bottom
            }
            fadeDownTo(size.height)
        }
    }

/** Shows for about a second when the table comes into view and after each swipe. Drawn only, nothing is composed. */
@Composable
private fun Modifier.scrollIndicator(scroll: ScrollState, color: Color, reducedMotion: Boolean): Modifier {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(scroll, reducedMotion) {
        snapshotFlow { scroll.isScrollInProgress }.collectLatest { isMoving ->
            if (isMoving) {
                alpha.snapTo(1f)
            } else {
                delay(INDICATOR_SHOWN_MS)
                if (reducedMotion) alpha.snapTo(0f) else alpha.animateTo(0f, tween(INDICATOR_FADE_MS))
            }
        }
    }
    return drawWithContent {
        drawContent()
        val shown = alpha.value
        if (shown > 0f && scroll.maxValue in 1 until Int.MAX_VALUE) {
            val content = size.width + scroll.maxValue
            val width = size.width * size.width / content
            val left = (size.width - width) * scroll.value / scroll.maxValue
            val height = INDICATOR.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(left, size.height - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(height / 2),
                alpha = shown,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// All of it
// ---------------------------------------------------------------------------------------------------------------------

private val WIDE_AIR = 13.dp
private val WIDE_ROW_AIR = 11.dp
private val WIDE_MARGIN = 16.dp

/** Widths of the columns full screen, in dp: as wide as the longest cell, except where a paragraph would leave no room. */
internal fun fullScreenColumnWidths(natural: List<Float>, viewport: Float, air: Float): List<Float> {
    val longestFirst = max(120f, viewport * 0.45f)
    val longest = max(160f, viewport * 0.8f)
    val widths = natural.mapIndexed { column, width ->
        if (column == 0) min(width, longestFirst) else min(width, longest) + air
    }
    val free = viewport - widths.sum()
    if (free <= 0f || widths.size < 2) return widths
    val share = free / (widths.size - 1)
    return widths.mapIndexed { column, width -> if (column == 0) width else width + share }
}

/** Both ways to scroll; all columns swipe together, while the head and group names hold still. Only the rows in view exist. */
@Composable
internal fun ReplyTableFullScreen(
    model: ReplyTable,
    title: String,
    onLinkClick: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val columns = model.columnCount
    val rows = model.rowCount
    val toast = LocalPocketIonToast.current
    val chooser = tr("Share table", "分享表格")
    PocketIonFullScreenFrame(
        title = title,
        subtitle = tr("$columns columns, $rows ${if (rows == 1) "row" else "rows"}", "$columns 列，$rows 行"),
        titleOverflow = TextOverflow.MiddleEllipsis,
        onClose = onDismiss,
        closeTag = "markdown-table-close",
        containerTag = "markdown-table-full-screen",
        onShare = {
            toast.attempt(whatEn = "share this table", whatZh = "分享这个表格") {
                shareText(context, model.plainText(), chooser)
            }
        },
        shareTag = "markdown-table-share",
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding() + TopBarPolicy.contentTop().dp),
        ) {
            WideTable(model, maxWidth, onLinkClick)
        }
    }
}

/** Hands text to another app. False when there is none to hand it to. */
fun shareText(context: Context, text: String, chooserTitle: String, subject: String? = null): Boolean {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
    return runCatching { context.startFromPage(Intent.createChooser(send, chooserTitle)) }.isSuccess
}

@Composable
private fun WideTable(model: ReplyTable, viewport: Dp, onLinkClick: (String, String?) -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val density = LocalDensity.current
    val measure = rememberReplyTableMeasure()
    val cell = style.reply.wideCell
    val head = style.reply.wideHead
    val widths = remember(model, measure, cell, head, viewport) {
        fullScreenColumnWidths(
            natural = model.naturalWidths(measure, cell, head),
            viewport = (viewport - WIDE_MARGIN * 2).value,
            air = WIDE_AIR.value,
        )
    }
    // One offset for the head and every row in view, read while drawing their layers.
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val farthest = with(density) { (widths.sum().dp + WIDE_MARGIN * 2 - viewport).toPx().coerceAtLeast(0f) }
    var offset by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(farthest) {
        if (offset > farthest) offset = farthest
    }
    val clampedOffset = { offset.coerceIn(0f, farthest) }
    val sideways = rememberScrollableState { delta ->
        val before = offset
        val signedDelta = if (isRtl) -delta else delta
        offset = (before - signedDelta).coerceIn(0f, farthest)
        val moved = before - offset
        if (isRtl) -moved else moved
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .scrollable(sideways, Orientation.Horizontal, enabled = farthest > 0f),
    ) {
        WideRow(
            widths = widths,
            offset = clampedOffset,
            farthest = farthest,
            line = colors.hairlineStrong,
            tag = "markdown-table-full-header",
            cellTagPrefix = "markdown-table-full-header-cell",
            top = 0.dp,
            bottom = 10.dp,
        ) { column, modifier ->
            TableCell(
                inlines = model.head(column),
                isHead = true,
                align = model.aligns[column],
                color = colors.inkSecondary,
                room = wideCellWidth(widths, column),
                onLinkClick = onLinkClick,
                modifier = modifier,
                style = head,
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = LocalPocketIonStyle.current.spacing.s24),
        ) {
            items(count = model.rowCount) { row ->
                Column(modifier = if (row == model.rowCount - 1) Modifier.navigationBarsPadding() else Modifier) {
                    GroupName(
                        model = model,
                        row = row,
                        room = viewport - WIDE_MARGIN * 2 - FADE_MORE,
                        onLinkClick = onLinkClick,
                        modifier = Modifier.padding(start = WIDE_MARGIN, end = WIDE_MARGIN + FADE_MORE),
                        style = head,
                        tag = "markdown-table-full-name-$row",
                    )
                    if (model.hasCells(row)) {
                        WideRow(
                            widths = widths,
                            offset = clampedOffset,
                            farthest = farthest,
                            line = colors.cardBorder.takeIf { !model.isGrouped || model.hasLineBelow(row) },
                            tag = "markdown-table-full-row-$row",
                            cellTagPrefix = "markdown-table-full-cell-$row",
                            top = WIDE_ROW_AIR,
                            bottom = WIDE_ROW_AIR,
                        ) { column, modifier ->
                            TableCell(
                                inlines = model.cell(row, column),
                                isHead = false,
                                align = model.aligns[column],
                                color = if (column == 0) colors.inkReading else colors.inkBody,
                                room = wideCellWidth(widths, column),
                                onLinkClick = onLinkClick,
                                modifier = modifier,
                                style = cell,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun wideCellWidth(widths: List<Float>, column: Int): Dp = widths[column].dp - if (column == 0) 0.dp else WIDE_AIR

/**
 * Rows end at the margins of the page, so both the right fade (34 dp while more exists) and the left fade (14 dp once
 * scrolled) finish at the margin. Drawn on each row so fixed group names never fade.
 */
private fun Modifier.wideRowEdgeFades(
    offset: () -> Float,
    farthest: Float,
    fade: Color,
): Modifier = drawWithCache {
    val margin = WIDE_MARGIN.toPx()
    val room = max(0f, size.width - margin * 2)
    val more = min(FADE_MORE.toPx(), room)
    val before = min(FADE_BEFORE.toPx(), room)
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val rightStart = size.width - margin - if (isRtl) before else more
    val rightEnd = size.width - margin
    val rightBrush = Brush.horizontalGradient(listOf(fade.copy(alpha = 0f), fade), startX = rightStart, endX = rightEnd)
    val leftStart = margin
    val leftEnd = margin + if (isRtl) more else before
    val leftBrush = Brush.horizontalGradient(listOf(fade, fade.copy(alpha = 0f)), startX = leftStart, endX = leftEnd)
    val hasMore = derivedStateOf { offset() < farthest - 0.5f }
    val hasBefore = derivedStateOf { offset() > 0.5f }
    onDrawWithContent {
        drawContent()
        val fadeRight = if (isRtl) hasBefore.value else hasMore.value
        val fadeLeft = if (isRtl) hasMore.value else hasBefore.value
        if (fadeRight) drawRect(rightBrush, Offset(rightStart, 0f), Size(size.width - rightStart, size.height))
        if (fadeLeft) drawRect(leftBrush, Offset(0f, 0f), Size(leftEnd, size.height))
    }
}

@Composable
private fun WideRow(
    widths: List<Float>,
    offset: () -> Float,
    farthest: Float,
    line: Color?,
    tag: String,
    cellTagPrefix: String,
    top: Dp,
    bottom: Dp,
    cell: @Composable (column: Int, modifier: Modifier) -> Unit,
) {
    val fade = LocalPocketIonStyle.current.colors.canvasObsidian
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .wideRowEdgeFades(offset = offset, farthest = farthest, fade = fade)
            .padding(horizontal = WIDE_MARGIN)
            .testTag(tag)
            .then(if (line != null) Modifier.lineBelow(line) else Modifier)
            .padding(top = top, bottom = bottom)
            .clipToBounds(),
    ) {
        Row(
            modifier = Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer { translationX = offset().roundToInt().toFloat() * direction },
        ) {
            for (column in widths.indices) {
                cell(
                    column,
                    Modifier
                        .width(widths[column].dp)
                        .padding(start = if (column == 0) 0.dp else WIDE_AIR)
                        .testTag("$cellTagPrefix-$column"),
                )
            }
        }
    }
}
