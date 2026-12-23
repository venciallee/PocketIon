package dev.antigravity.android.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The line glyphs of a conversation as on `v2-ds-chat-type`: the chevrons of the work line, the actions under a reply,
 * the branch in the title and the mark of a finished plan step. Tint them with `Icon`.
 */
internal object ChatGlyphs {
    val ChevronRight: ImageVector by lazy { glyph("ChevronRight", 2.4f, "M9 6l6 6l-6 6") }
    val ChevronDown: ImageVector by lazy { glyph("ChevronDown", 2.4f, "M6 9l6 6l6 -6") }

    /** Bold, for the 15dp mark of a plan step. */
    val PlanCheck: ImageVector by lazy { glyph("PlanCheck", 3.2f, "M5 12.5l4.5 4.5L19 7.5") }

    val Copy: ImageVector by lazy {
        glyph(
            "Copy", ACTION_STROKE,
            "M10.5 8h6.5a2.5 2.5 0 0 1 2.5 2.5v6.5a2.5 2.5 0 0 1 -2.5 2.5h-6.5a2.5 2.5 0 0 1 -2.5 -2.5v-6.5a2.5 2.5 0 0 1 2.5 -2.5z",
            "M15.5 5.5A1.5 1.5 0 0 0 14 4.5H6A1.5 1.5 0 0 0 4.5 6v8A1.5 1.5 0 0 0 6 15.5",
        )
    }

    /** Fork, under a reply, and a branch in rows and on Home. */
    val Branch: ImageVector by lazy { glyph("Branch", ACTION_STROKE, *BRANCH_PATHS) }

    /** The branch a conversation works on, at 13dp in the title. */
    val TitleBranch: ImageVector by lazy { glyph("TitleBranch", 2.2f, *BRANCH_PATHS) }

    val ThumbUp: ImageVector by lazy { glyph("ThumbUp", ACTION_STROKE, *THUMB_UP_PATHS) }
    val ThumbUpFilled: ImageVector by lazy { glyph("ThumbUpFilled", ACTION_STROKE, *THUMB_UP_PATHS, isFilled = true) }
    val ThumbDown: ImageVector by lazy { glyph("ThumbDown", ACTION_STROKE, *THUMB_DOWN_PATHS) }
    val ThumbDownFilled: ImageVector by lazy { glyph("ThumbDownFilled", ACTION_STROKE, *THUMB_DOWN_PATHS, isFilled = true) }

    private const val ACTION_STROKE = 1.8f

    private val BRANCH_PATHS = arrayOf(
        "M5 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        "M5 18a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        "M15 8a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        "M7 8v8M17 10c0 4 -10 2 -10 6",
    )
    private val THUMB_UP_PATHS = arrayOf(
        "M7.5 10.5v9H4.5v-9z",
        "M7.5 10.5l3.6 -6.3a1.6 1.6 0 0 1 3 0.9l-0.6 4h5a1.8 1.8 0 0 1 1.8 2.1l-1.2 6.6a2 2 0 0 1 -2 1.7H7.5",
    )
    private val THUMB_DOWN_PATHS = arrayOf(
        "M7.5 13.5v-9H4.5v9z",
        "M7.5 13.5l3.6 6.3a1.6 1.6 0 0 0 3 -0.9l-0.6 -4h5a1.8 1.8 0 0 0 1.8 -2.1l-1.2 -6.6a2 2 0 0 0 -2 -1.7H7.5",
    )

    private fun glyph(name: String, strokeWidth: Float, vararg paths: String, isFilled: Boolean = false): ImageVector {
        val ink = SolidColor(Color.Black)
        return ImageVector.Builder(
            name = "Chat.$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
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
}
