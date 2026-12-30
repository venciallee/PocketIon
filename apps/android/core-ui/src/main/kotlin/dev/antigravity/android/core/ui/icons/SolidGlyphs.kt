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
    val Eye: ImageVector by lazy {
        solidGlyph(
            "Eye",
            "M12 5C6.5 5 2.7 9.4 1.5 12c1.2 2.6 5 7 10.5 7s9.3-4.4 10.5-7C21.3 9.4 17.5 5 12 5zm0 3.5" +
                "a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7z",
        )
    }
    val ShieldCheck: ImageVector by lazy {
        solidGlyph(
            "ShieldCheck",
            "M12 2 20 5.2v6.3c0 5-3.4 8.9-8 10.5-4.6-1.6-8-5.5-8-10.5V5.2z" +
                "m3.6 6.6-4.6 4.6-2.4-2.4-1.3 1.3 3.7 3.7 5.9-5.9z",
        )
    }
    val ShieldAlert: ImageVector by lazy {
        solidGlyph(
            "ShieldAlert",
            "M12 2 20 5.2v6.3c0 5-3.4 8.9-8 10.5-4.6-1.6-8-5.5-8-10.5V5.2zm-1 5.3v6h2v-6zm0 7.5v2h2v-2z",
        )
    }
    val Photo: ImageVector by lazy {
        solidGlyph(
            "Photo",
            "M4.5 5h15A2.5 2.5 0 0 1 22 7.5v9a2.5 2.5 0 0 1-2.5 2.5h-15A2.5 2.5 0 0 1 2 16.5v-9" +
                "A2.5 2.5 0 0 1 4.5 5zm4 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM4 16.6l5-4.6 3.4 3 3-2.5L20 16.6V17H4z",
        )
    }
    val File: ImageVector by lazy {
        solidGlyph(
            "File",
            "M6.5 2.5h7.8l5.2 5.2v13.8h-13zM13.5 3.6v4.9h4.9zM9 12.5v1.6h6v-1.6zm0 3.3v1.6h4.5v-1.6z",
        )
    }
    val At: ImageVector by lazy {
        solidGlyph(
            "At",
            "M12 2.5a9.5 9.5 0 1 0 5.3 17.4l-1-1.6A7.6 7.6 0 1 1 19.6 12v1a1.8 1.8 0 0 1-3.6 0V7.6h-1.8v.9" +
                "A4.6 4.6 0 1 0 15.6 16a3.7 3.7 0 0 0 5.9-3v-1A9.5 9.5 0 0 0 12 2.5zm0 6.6" +
                "a2.9 2.9 0 1 1 0 5.8 2.9 2.9 0 0 1 0-5.8z",
        )
    }
    val Globe: ImageVector by lazy {
        solidGlyph(
            "Globe",
            "M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zM9.6 4.7A12.6 12.6 0 0 0 8 11h-3.7" +
                "a7.8 7.8 0 0 1 5.3-6.3zm4.8 0A7.8 7.8 0 0 1 19.7 11H16a12.6 12.6 0 0 0-1.6-6.3zM12 4.4" +
                "c1 1.4 1.9 3.8 2.1 6.6H9.9c.2-2.8 1.1-5.2 2.1-6.6zM4.3 13H8a12.6 12.6 0 0 0 1.6 6.3" +
                "A7.8 7.8 0 0 1 4.3 13zm5.6 0h4.2c-.2 2.8-1.1 5.2-2.1 6.6-1-1.4-1.9-3.8-2.1-6.6zm6.1 0h3.7" +
                "a7.8 7.8 0 0 1-5.3 6.3A12.6 12.6 0 0 0 16 13z",
        )
    }
    val Drive: ImageVector by lazy {
        solidGlyph(
            "Drive",
            "M6 4.5h12l3.3 8H2.7zM4.5 14h15a2 2 0 0 1 2 2v1.5a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2V16" +
                "a2 2 0 0 1 2-2zM17 15.8a1 1 0 1 0 0 2 1 1 0 0 0 0-2z",
        )
    }
    val Info: ImageVector by lazy {
        solidGlyph(
            "Info",
            "M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm-1 7.5h2v7h-2zm0-3.5h2v2h-2z",
        )
    }
    val Bolt: ImageVector by lazy {
        solidGlyph(
            "Bolt",
            "M13.5 2 4.5 13.5h6.5l-1 8.5 9-11.5h-6.5z",
        )
    }
    val Map: ImageVector by lazy {
        solidGlyph(
            "Map",
            "M9 3.8 15 6l6-2.2v14.4L15 20.4 9 18.2l-6 2.2V6zm.9 2.3v10.4l4.2 1.5V7.6z",
        )
    }
    val Flag: ImageVector by lazy {
        solidGlyph(
            "Flag",
            "M5 3h1.8v1H18l-2.4 4.2L18 12.4H6.8V21H5z",
        )
    }
    val Chat: ImageVector by lazy {
        solidGlyph(
            "Chat",
            "M4 4h16a1.5 1.5 0 0 1 1.5 1.5v10A1.5 1.5 0 0 1 20 17h-9.5L5 21v-4H4a1.5 1.5 0 0 1-1.5-1.5v-10" +
                "A1.5 1.5 0 0 1 4 4z",
        )
    }
    val Contrast: ImageVector by lazy {
        solidGlyph(
            "Contrast",
            "M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm0 2v15a7.5 7.5 0 0 0 0-15z",
        )
    }
    val Bell: ImageVector by lazy {
        solidGlyph(
            "Bell",
            "M12 2.5a6.5 6.5 0 0 1 6.5 6.5v4.7l1.8 3.3H3.7l1.8-3.3V9A6.5 6.5 0 0 1 12 2.5z",
            "M9.5 18.5h5a2.5 2.5 0 0 1-5 0z",
        )
    }
    val History: ImageVector by lazy {
        solidGlyph(
            "History",
            "M12 2.5a9.5 9.5 0 1 1-8.9 12.7l1.9-.7A7.5 7.5 0 1 0 6.7 6.7L9 9H3V3l2.3 2.3A9.5 9.5 0 0 1 12 2.5" +
                "zM11 7h2v4.6l3.2 2.2-1.1 1.6L11 12.6z",
        )
    }
    val Feedback: ImageVector by lazy {
        solidGlyph(
            "Feedback",
            "M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zm3 6.2" +
                "a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6zm4 0a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6zm4 0" +
                "a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6z",
        )
    }
    val Star: ImageVector by lazy {
        solidGlyph(
            "Star",
            "m12 2.8 2.8 5.9 6.4.8-4.7 4.5 1.2 6.4L12 17.3l-5.7 3.1 1.2-6.4-4.7-4.5 6.4-.8z",
        )
    }
    val Lock: ImageVector by lazy {
        solidGlyph(
            "Lock",
            "M7 10V7.5a5 5 0 0 1 10 0V10h1a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2h1zm2 0h6V7.5a3 3 0 0 0-6 0V10z",
        )
    }
    val People: ImageVector by lazy {
        solidGlyph(
            "People",
            "M9 5.5a3.2 3.2 0 1 0 0 6.4a3.2 3.2 0 1 0 0-6.4zM3 18.8c0-2.7 2.6-4.6 6-4.6s6 1.9 6 4.6a.9.9 0 0 1-.9.9H3.9a.9.9 0 0 1-.9-.9z",
            "M16.2 6.6a2.6 2.6 0 1 0 0 5.2a2.6 2.6 0 1 0 0-5.2zM15.4 14.5c.3 0 .6-.1.9-.1c2.6 0 4.7 1.4 4.7 3.7a.8.8 0 0 1-.8.8h-3.6c.1-.4.1-.7.1-1.1c0-1.3-.5-2.5-1.3-3.3z",
        )
    }
    val Wave: ImageVector by lazy {
        solidGlyph(
            "Wave",
            "M3 10.6a1.1 1.1 0 0 1 2.2 0v2.8a1.1 1.1 0 0 1-2.2 0v-2.8z",
            "M7 7.1a1.1 1.1 0 0 1 2.2 0v9.8a1.1 1.1 0 0 1-2.2 0V7.1z",
            "M11 4.1a1.1 1.1 0 0 1 2.2 0v15.8a1.1 1.1 0 0 1-2.2 0V4.1z",
            "M15 8.1a1.1 1.1 0 0 1 2.2 0v7.8a1.1 1.1 0 0 1-2.2 0V8.1z",
            "M19 11.1a1.1 1.1 0 0 1 2.2 0v1.8a1.1 1.1 0 0 1-2.2 0v-1.8z",
        )
    }
    val Notebook: ImageVector by lazy {
        solidGlyph(
            "Notebook",
            "M7.5 3h9A2 2 0 0 1 18.5 5v14a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-1.8H4v-2h1.5v-2.2H4v-2h1.5V8.8H4v-2h1.5V5a2 2 0 0 1 2-2zM10.5 7v2h5V7zm0 3.6v2h5v-2z",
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
