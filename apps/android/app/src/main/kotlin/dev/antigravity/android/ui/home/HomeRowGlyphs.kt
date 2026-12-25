package dev.antigravity.android.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The glyphs of Home's rows as on `v2-and-home-many`: what a waiting row asks for, and the chevron. */
internal object HomeRowGlyphs {
    val Command: ImageVector by lazy {
        glyph(
            "Command",
            "M3.5 4.5h17A1.5 1.5 0 0 1 22 6v12a1.5 1.5 0 0 1 -1.5 1.5h-17A1.5 1.5 0 0 1 2 18V6a1.5 1.5 0 0 1 1.5 -1.5z" +
                "m3.3 4.2l-1.1 1.1l2.4 2.2l-2.4 2.2l1.1 1.1l3.6 -3.3zm5.2 5.4v1.5h5.5v-1.5z",
        )
    }

    val Page: ImageVector by lazy {
        glyph(
            "Page",
            "M12 2.5a9.5 9.5 0 1 0 0 19a9.5 9.5 0 0 0 0 -19z" +
                "M9.6 4.7A12.6 12.6 0 0 0 8 11h-3.7a7.8 7.8 0 0 1 5.3 -6.3z" +
                "m4.8 0A7.8 7.8 0 0 1 19.7 11H16a12.6 12.6 0 0 0 -1.6 -6.3z" +
                "M12 4.4c1 1.4 1.9 3.8 2.1 6.6H9.9c0.2 -2.8 1.1 -5.2 2.1 -6.6z" +
                "M4.3 13H8a12.6 12.6 0 0 0 1.6 6.3A7.8 7.8 0 0 1 4.3 13z" +
                "m5.6 0h4.2c-0.2 2.8 -1.1 5.2 -2.1 6.6c-1 -1.4 -1.9 -3.8 -2.1 -6.6z" +
                "m6.1 0h3.7a7.8 7.8 0 0 1 -5.3 6.3A12.6 12.6 0 0 0 16 13z",
        )
    }

    val Question: ImageVector by lazy {
        glyph(
            "Question",
            "M4 4h16a1.5 1.5 0 0 1 1.5 1.5v10A1.5 1.5 0 0 1 20 17h-9.5L5 21v-4H4a1.5 1.5 0 0 1 -1.5 -1.5v-10" +
                "A1.5 1.5 0 0 1 4 4z",
        )
    }

    val Chevron: ImageVector by lazy {
        builder("Chevron")
            .addPath(
                pathData = addPathNodes("M9 6l6 6l-6 6"),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
    }

    private fun builder(name: String) =
        ImageVector.Builder(name = "Home.$name", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)

    private fun glyph(name: String, path: String): ImageVector =
        builder(name)
            .addPath(
                pathData = addPathNodes(path),
                pathFillType = PathFillType.EvenOdd,
                fill = SolidColor(Color.Black),
            )
            .build()
}
