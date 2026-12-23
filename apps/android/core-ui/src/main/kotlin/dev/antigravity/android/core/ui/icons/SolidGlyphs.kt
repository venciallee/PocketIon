package dev.antigravity.android.core.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The filled icons of the design boards, on a 24dp grid. Tint them with `Icon`. */
object SolidGlyphs {
    val Clock: ImageVector by lazy {
        solidGlyph(
            "Clock",
            "M12 2.5a9.5 9.5 0 1 0 0 19a9.5 9.5 0 0 0 0 -19zM11.1 7.1h1.8v4.6l3.4 2l-0.9 1.5l-4.3 -2.6z",
        )
    }
    val Puzzle: ImageVector by lazy {
        solidGlyph(
            "Puzzle",
            "M9 3h4v2a1.6 1.6 0 0 0 3.2 0V3H20v4.4h-2a1.6 1.6 0 0 0 0 3.2h2V21h-4.4v-2a1.6 1.6 0 0 0 -3.2 0v2" +
                "H4v-8.4h2a1.6 1.6 0 0 0 0 -3.2H4V3z",
        )
    }
    val Sparkle: ImageVector by lazy {
        solidGlyph(
            "Sparkle",
            "M11 2.5c0.7 4.6 2.6 6.6 7.2 7.3c-4.6 0.7 -6.5 2.6 -7.2 7.2c-0.7 -4.6 -2.6 -6.5 -7.2 -7.2" +
                "c4.6 -0.7 6.5 -2.7 7.2 -7.3z",
            "M18.5 14.5c0.3 1.8 1 2.6 2.8 2.9c-1.8 0.3 -2.5 1.1 -2.8 2.9c-0.3 -1.8 -1.1 -2.6 -2.9 -2.9" +
                "c1.8 -0.3 2.6 -1.1 2.9 -2.9z",
        )
    }
    val Gear: ImageVector by lazy {
        solidGlyph(
            "Gear",
            "M10.3 2h3.4l0.5 2.6l1.9 0.8l2.2 -1.5l2.4 2.4l-1.5 2.2l0.8 1.9l2.6 0.5v3.4l-2.6 0.5l-0.8 1.9l1.5 2.2" +
                "l-2.4 2.4l-2.2 -1.5l-1.9 0.8l-0.5 2.6h-3.4l-0.5 -2.6l-1.9 -0.8l-2.2 1.5l-2.4 -2.4l1.5 -2.2" +
                "l-0.8 -1.9L2 13.7v-3.4l2.6 -0.5l0.8 -1.9l-1.5 -2.2l2.4 -2.4l2.2 1.5l1.9 -0.8z" +
                "M12 8.6a3.4 3.4 0 1 0 0 6.8a3.4 3.4 0 0 0 0 -6.8z",
        )
    }
    val Laptop: ImageVector by lazy {
        solidGlyph(
            "Laptop",
            "M4 5.5A1.5 1.5 0 0 1 5.5 4h13A1.5 1.5 0 0 1 20 5.5V15H4z",
            "M1.5 16.5h21l-1.2 3h-18.6z",
        )
    }
    val Cloud: ImageVector by lazy {
        solidGlyph("Cloud", "M7 19.5h10.5a4.5 4.5 0 0 0 0.7 -8.9a6 6 0 0 0 -11.6 -1.5A5.3 5.3 0 0 0 7 19.5z")
    }
    val Folder: ImageVector by lazy {
        solidGlyph(
            "Folder",
            "M2.5 6A1.5 1.5 0 0 1 4 4.5h5.2l2 2.2H20A1.5 1.5 0 0 1 21.5 8.2v10.3A1.5 1.5 0 0 1 20 20H4" +
                "a1.5 1.5 0 0 1 -1.5 -1.5z",
        )
    }
}

private fun solidGlyph(name: String, vararg paths: String): ImageVector = ImageVector.Builder(
    name = "Solid.$name",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    val ink = SolidColor(Color.Black)
    for (path in paths) {
        addPath(pathData = addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = ink)
    }
}.build()
