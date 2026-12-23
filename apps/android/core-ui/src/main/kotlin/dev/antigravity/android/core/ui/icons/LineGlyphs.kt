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
    val Search: ImageVector by lazy {
        lineGlyph("Search", LINE_STROKE, "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0", "M20 20l-4 -4")
    }
    val Mic: ImageVector by lazy {
        lineGlyph(
            "Mic", LINE_STROKE,
            "M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0v-5a3 3 0 0 1 3 -3z",
            "M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5",
        )
    }
    val Edit: ImageVector by lazy { lineGlyph("Edit", LINE_STROKE, "M4 20h4L19 9l-4 -4L4 16z", "M13.5 6.5l4 4") }
    val Check: ImageVector by lazy { lineGlyph("Check", 3f, "M5 12.5l4.5 4.5L19 7.5") }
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
