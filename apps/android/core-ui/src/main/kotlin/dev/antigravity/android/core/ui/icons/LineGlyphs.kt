package dev.antigravity.android.core.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The line icons of the design boards, on a 24dp grid with round ends. Tint them with `Icon`. */
object LineGlyphs {
    val ChevronRight: ImageVector by lazy { lineGlyph("ChevronRight", CHEVRON_STROKE, "M9 6l6 6l-6 6", autoMirror = true) }
    val ChevronDown: ImageVector by lazy { lineGlyph("ChevronDown", CHEVRON_STROKE, "M6 9l6 6l6 -6") }
    val ChevronUp: ImageVector by lazy { lineGlyph("ChevronUp", CHEVRON_STROKE, "M6 15l6 -6l6 6") }
    val Plus: ImageVector by lazy { lineGlyph("Plus", 2f, "M12 5v14M5 12h14") }
    val Close: ImageVector by lazy { lineGlyph("Close", 2f, "M6 6l12 12M18 6L6 18") }
    val Search: ImageVector by lazy {
        lineGlyph("Search", LINE_STROKE, "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0", "M20 20l-4 -4")
    }
    val Mic: ImageVector by lazy {
        lineGlyph(
            "Mic", 2f,
            "M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0v-5a3 3 0 0 1 3 -3z",
            "M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5",
        )
    }
    val Edit: ImageVector by lazy { lineGlyph("Edit", LINE_STROKE, "M4 20h4L19 9l-4 -4L4 16z", "M13.5 6.5l4 4") }
    val Check: ImageVector by lazy { lineGlyph("Check", 3f, "M5 12.5l4.5 4.5L19 7.5") }
    /** The check of a picked row or segment. */
    val Tick: ImageVector by lazy { lineGlyph("Tick", 2.5f, "M5 12.5l4.5 4.5L19 7.5") }
    val Play: ImageVector by lazy { lineGlyph("Play", LINE_STROKE, "M7 4.5v15l12.5 -7.5z") }
    val Clock: ImageVector by lazy {
        lineGlyph("Clock", 2f, "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0", "M12 7.5V12l3 2")
    }
    val Filter: ImageVector by lazy { lineGlyph("Filter", LINE_STROKE, "M4 6h16M7 12h10M10 18h4") }
    val Folder: ImageVector by lazy {
        lineGlyph(
            "Folder", LINE_STROKE,
            "M3 7.5A1.5 1.5 0 0 1 4.5 6H9l2 2h8.5A1.5 1.5 0 0 1 21 9.5v8a1.5 1.5 0 0 1 -1.5 1.5h-15A1.5 1.5 0 0 1 3 17.5z",
        )
    }
    /** Open folder for an expanded project in the sidebar; shares outline with [Folder] for 150ms cross-fade. */
    val FolderOpen: ImageVector by lazy {
        lineGlyph(
            "FolderOpen", LINE_STROKE,
            "M3 17.5v-10A1.5 1.5 0 0 1 4.5 6H9l2 2h6.5A1.5 1.5 0 0 1 19 9.5V11",
            "M3.3 18.2L5.7 12.1A1.7 1.7 0 0 1 7.3 11h12.3a1.3 1.3 0 0 1 1.22 1.74l-1.84 5.15A1.7 1.7 0 0 1 17.4 19H4.5a1.5 1.5 0 0 1 -1.5 -1.5",
        )
    }
    /** Line cloud shown inline after a Cloud project's name when grouped by project. */
    val Cloud: ImageVector by lazy {
        lineGlyph(
            "Cloud", LINE_STROKE,
            "M7 19h10.5a4.2 4.2 0 0 0 0.6 -8.35a5.8 5.8 0 0 0 -11.3 -1.45A4.8 4.8 0 0 0 7 19z",
        )
    }

    val Pin: ImageVector by lazy {
        lineGlyph("Pin", LINE_STROKE, "M9 3.5h6l-1 5.4 3.5 3.3v1.3h-4.4V19L12 20.5 10.9 19v-5.5H6.5v-1.3L10 8.9z")
    }
    val Copy: ImageVector by lazy {
        lineGlyph(
            "Copy", LINE_STROKE,
            "M10.5 8H17a2.5 2.5 0 0 1 2.5 2.5V17a2.5 2.5 0 0 1 -2.5 2.5h-6.5A2.5 2.5 0 0 1 8 17v-6.5A2.5 2.5 0 0 1 10.5 8z",
            "M15.5 5.5A1.5 1.5 0 0 0 14 4.5H6A1.5 1.5 0 0 0 4.5 6v8A1.5 1.5 0 0 0 6 15.5",
        )
    }
    val Archive: ImageVector by lazy {
        lineGlyph(
            "Archive", LINE_STROKE,
            "M4.5 4h15A1.5 1.5 0 0 1 21 5.5v2A1.5 1.5 0 0 1 19.5 9h-15A1.5 1.5 0 0 1 3 7.5v-2A1.5 1.5 0 0 1 4.5 4z",
            "M5 9v9.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5 -1.5V9M10 13h4",
        )
    }
    val Trash: ImageVector by lazy {
        lineGlyph("Trash", LINE_STROKE, "M5 7h14M9.5 7V5h5v2M7 7l1 12.5h8L17 7")
    }
    val Stop: ImageVector by lazy {
        lineGlyph(
            "Stop", LINE_STROKE,
            "M8.5 6h7A2.5 2.5 0 0 1 18 8.5v7a2.5 2.5 0 0 1 -2.5 2.5h-7A2.5 2.5 0 0 1 6 15.5v-7A2.5 2.5 0 0 1 8.5 6z",
        )
    }
    /** Changed lines: a plus over a minus. */
    val Changes: ImageVector by lazy { lineGlyph("Changes", LINE_STROKE, "M12 4v8M8 8h8M8 18.5h8") }
    val Terminal: ImageVector by lazy {
        lineGlyph(
            "Terminal", LINE_STROKE,
            "M5.5 4.5h13A2.5 2.5 0 0 1 21 7v10a2.5 2.5 0 0 1 -2.5 2.5h-13A2.5 2.5 0 0 1 3 17V7A2.5 2.5 0 0 1 5.5 4.5z",
            "M7 10l3 2.5L7 15M12.5 15h4.5",
        )
    }
    /** Mark as unread puts the dot into the ring, mark as read leaves the ring empty. */
    val Unread: ImageVector by lazy {
        lineGlyph("Unread", LINE_STROKE, RING, "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0")
    }
    val Read: ImageVector by lazy { lineGlyph("Read", LINE_STROKE, RING) }
    val Undo: ImageVector by lazy { lineGlyph("Undo", LINE_STROKE, "M9 14L4 9l5 -5M4 9h10.5a5.5 5.5 0 0 1 0 11H11") }
    val Redo: ImageVector by lazy {
        lineGlyph("Redo", LINE_STROKE, "M15 6l4.5 4.5L15 15", "M19.5 10.5H9a4.5 4.5 0 0 0 0 9h3")
    }
    val ChevronUpDown: ImageVector by lazy {
        lineGlyph("ChevronUpDown", CHEVRON_STROKE, "M8 9.5l4-4 4 4", "M8 14.5l4 4 4-4")
    }
    val Notebook: ImageVector by lazy {
        lineGlyph(
            "Notebook", LINE_STROKE,
            "M7.5 3.5h9A1.5 1.5 0 0 1 18 5v14a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 6 19V5a1.5 1.5 0 0 1 1.5-1.5z",
            "M4 8h3.5M4 12h3.5M4 16h3.5M11 8h3.5M11 11.5h3.5",
        )
    }
    val KeyboardHide: ImageVector by lazy {
        lineGlyph(
            "KeyboardHide", LINE_STROKE,
            "M5.5 4h13A2.5 2.5 0 0 1 21 6.5v6.5a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 13V6.5A2.5 2.5 0 0 1 5.5 4z",
            "M8 11.8h8M9.5 18.5l2.5 2.5 2.5-2.5",
        )
    }
    val Refresh: ImageVector by lazy {
        lineGlyph("Refresh", 2f, "M4.5 12a7.5 7.5 0 1 0 2.2 -5.3M4.5 4.5v3.7h3.7")
    }
    val Sync: ImageVector by lazy {
        lineGlyph(
            "Sync", LINE_STROKE,
            "M18.8 9.2A7.2 7.2 0 0 0 6.5 6.8M18.8 5.4v3.8h-3.8",
            "M5.2 14.8a7.2 7.2 0 0 0 12.3 2.4M5.2 18.6v-3.8h3.8",
        )
    }
    val QrCode: ImageVector by lazy {
        lineGlyph(
            "QrCode", CHEVRON_STROKE,
            "M5.2 4h3.6A1.2 1.2 0 0 1 10 5.2v3.6A1.2 1.2 0 0 1 8.8 10H5.2A1.2 1.2 0 0 1 4 8.8V5.2A1.2 1.2 0 0 1 5.2 4z",
            "M15.2 4h3.6A1.2 1.2 0 0 1 20 5.2v3.6A1.2 1.2 0 0 1 18.8 10h-3.6A1.2 1.2 0 0 1 14 8.8V5.2A1.2 1.2 0 0 1 15.2 4z",
            "M5.2 14h3.6a1.2 1.2 0 0 1 1.2 1.2v3.6A1.2 1.2 0 0 1 8.8 20H5.2A1.2 1.2 0 0 1 4 18.8v-3.6A1.2 1.2 0 0 1 5.2 14z",
            "M14 14h2.5v2.5M20 14v0.01M14 20h0.01M17.5 20H20v-2.5",
        )
    }
    /** Pull request: open (also used in secondary when state is not yet known). */
    val PrOpen: ImageVector by lazy {
        lineGlyph(
            "PrOpen", PR_STROKE,
            PR_TOP_LEFT_CIRCLE,
            PR_BOTTOM_LEFT_CIRCLE,
            "M6.5 8v8",
            PR_BOTTOM_RIGHT_CIRCLE,
            "M17.5 16V9.2a3 3 0 0 0 -3 -3H12",
            "M14.3 3.5L11.6 6.2l2.7 2.7",
        )
    }
    /** Pull request: draft (dotted incoming branch). */
    val PrDraft: ImageVector by lazy {
        val ink = SolidColor(Color.Black)
        ImageVector.Builder(
            name = "Line.PrDraft",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            for (path in listOf(PR_TOP_LEFT_CIRCLE, PR_BOTTOM_LEFT_CIRCLE, "M6.5 8v8", PR_BOTTOM_RIGHT_CIRCLE)) {
                addPath(
                    pathData = addPathNodes(path),
                    fill = null,
                    stroke = ink,
                    strokeLineWidth = PR_STROKE,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
            addPath(
                pathData = addPathNodes("M17.5 5.6v0.4M17.5 11v0.4"),
                fill = null,
                stroke = ink,
                strokeLineWidth = 2.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
    }
    /** Pull request: merged. */
    val PrMerged: ImageVector by lazy {
        lineGlyph(
            "PrMerged", PR_STROKE,
            PR_TOP_LEFT_CIRCLE,
            PR_BOTTOM_LEFT_CIRCLE,
            "M6.5 8v8",
            "M15.2 13.6a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0 -4.6 0",
            "M6.5 8c0.5 3.4 3.3 5.6 8.7 5.6",
        )
    }
    /** Pull request: closed without merging. */
    val PrClosed: ImageVector by lazy {
        lineGlyph(
            "PrClosed", PR_STROKE,
            PR_TOP_LEFT_CIRCLE,
            PR_BOTTOM_LEFT_CIRCLE,
            "M6.5 8v8",
            PR_BOTTOM_RIGHT_CIRCLE,
            "M17.5 16v-3.6M15 3.7l5 5M20 3.7l-5 5",
        )
    }

    private const val RING = "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0"
    private const val PR_TOP_LEFT_CIRCLE = "M4.2 5.7a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0 -4.6 0"
    private const val PR_BOTTOM_LEFT_CIRCLE = "M4.2 18.3a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0 -4.6 0"
    private const val PR_BOTTOM_RIGHT_CIRCLE = "M15.2 18.3a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0 -4.6 0"
    private const val PR_STROKE = 2f
    private const val CHEVRON_STROKE = 2.2f
    private const val LINE_STROKE = 1.9f
}

/** One line icon on a 24dp grid; [isFilled] also fills its closed shapes. */
fun lineGlyph(
    name: String,
    strokeWidth: Float,
    vararg paths: String,
    isFilled: Boolean = false,
    autoMirror: Boolean = false,
): ImageVector {
    val ink = SolidColor(Color.Black)
    return ImageVector.Builder(
        name = "Line.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    ).apply {
        for (path in paths) {
            addPath(
                pathData = addPathNodes(path),
                fill = if (isFilled) ink else null,
                stroke = ink,
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}
