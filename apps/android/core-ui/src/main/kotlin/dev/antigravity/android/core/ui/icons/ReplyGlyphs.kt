package dev.antigravity.android.core.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The glyphs of what a reply holds, drawn as in `v2-ds-chat-render`. Tint them with `Icon`. */
object ReplyGlyphs {
    /** Expand: always full screen. */
    val Grow: ImageVector by lazy { stroked("Grow", 2.4f, "M14 4h6v6M20 4l-7 7M10 20H4v-6M4 20l7-7") }

    val Copy: ImageVector by lazy {
        stroked(
            "Copy", 1.8f,
            "M10.5 8h6.5a2.5 2.5 0 0 1 2.5 2.5v6.5a2.5 2.5 0 0 1 -2.5 2.5h-6.5a2.5 2.5 0 0 1 -2.5 -2.5v-6.5a2.5 2.5 0 0 1 2.5 -2.5z",
            "M15.5 5.5A1.5 1.5 0 0 0 14 4.5H6A1.5 1.5 0 0 0 4.5 6v8A1.5 1.5 0 0 0 6 15.5",
        )
    }

    val Check: ImageVector by lazy { stroked("Check", 2.8f, "M5 12.5l4.5 4.5L19 7.5") }

    val ChevronRight: ImageVector by lazy { stroked("ChevronRight", 2.4f, "M9 6l6 6l-6 6") }

    val Close: ImageVector by lazy { stroked("Close", 2f, "M6 6l12 12M18 6L6 18") }

    val Share: ImageVector by lazy {
        stroked(
            "Share", 2f,
            "M15.5 5.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0",
            "M3.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0",
            "M15.5 18.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0",
            "M8.2 10.8l7.6 -4.1M8.2 13.2l7.6 4.1",
        )
    }

    val More: ImageVector by lazy {
        filled(
            "More",
            "M10.2 5.5a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0z" +
                "M10.2 12a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0z" +
                "M10.2 18.5a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0z",
        )
    }

    val Play: ImageVector by lazy { filled("Play", "M7 4.5v15l12.5 -7.5z") }

    val Pause: ImageVector by lazy { stroked("Pause", 3f, "M9 5v14M15 5v14") }

    val Puzzle: ImageVector by lazy {
        filled(
            "Puzzle",
            "M9 3h4v2a1.6 1.6 0 0 0 3.2 0V3H20v4.4h-2a1.6 1.6 0 0 0 0 3.2h2V21h-4.4v-2a1.6 1.6 0 0 0 -3.2 0v2H4v-8.4h2" +
                "a1.6 1.6 0 0 0 0 -3.2H4V3z",
        )
    }

    val Shield: ImageVector by lazy {
        filled("Shield", "M12 2L20 5.2v6.3c0 5 -3.4 8.9 -8 10.5c-4.6 -1.6 -8 -5.5 -8 -10.5V5.2z")
    }

    val Note: ImageVector by lazy {
        filled("Note", "M12 2.5a9.5 9.5 0 1 0 0 19a9.5 9.5 0 0 0 0 -19zM11 10h2v7h-2zM11 6.5h2v2h-2z")
    }

    val Tip: ImageVector by lazy {
        filled(
            "Tip",
            "M11 2.5c0.7 4.6 2.6 6.6 7.2 7.3c-4.6 0.7 -6.5 2.6 -7.2 7.2c-0.7 -4.6 -2.6 -6.5 -7.2 -7.2c4.6 -0.7 6.5 -2.7 7.2 -7.3z" +
                "M18.5 14.5c0.3 1.8 1 2.6 2.8 2.9c-1.8 0.3 -2.5 1.1 -2.8 2.9c-0.3 -1.8 -1.1 -2.6 -2.9 -2.9" +
                "c1.8 -0.3 2.6 -1.1 2.9 -2.9z",
        )
    }

    /** Important, and any document. */
    val Document: ImageVector by lazy {
        filled(
            "Document",
            "M6.5 2.5h7.8l5.2 5.2v13.8h-13zM13.5 3.6v4.9h4.9zM9 12.5v1.6h6v-1.6zM9 15.8v1.6h4.5v-1.6z",
        )
    }

    val Warning: ImageVector by lazy {
        filled("Warning", "M12 2.8L22.5 20.5h-21zM11 9v5.5h2V9zM11 16v2h2v-2z")
    }

    val Caution: ImageVector by lazy {
        filled(
            "Caution",
            "M6.3 4.9l5.7 5.7l5.7 -5.7l1.4 1.4l-5.7 5.7l5.7 5.7l-1.4 1.4l-5.7 -5.7l-5.7 5.7l-1.4 -1.4l5.7 -5.7l-5.7 -5.7z",
        )
    }

    private fun stroked(name: String, width: Float, vararg paths: String): ImageVector =
        builder(name).apply {
            for (path in paths) {
                addPath(
                    pathData = addPathNodes(path),
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun filled(name: String, path: String): ImageVector =
        builder(name).addPath(
            pathData = addPathNodes(path),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black),
        ).build()

    private fun builder(name: String) = ImageVector.Builder(
        name = "Reply$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
}
