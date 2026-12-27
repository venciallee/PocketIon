package dev.antigravity.android.core.ui.components

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.PocketIonStyleConfig
import dev.antigravity.android.core.ui.theme.PocketIonTypographyScale

/**
 * The type a reply is set in: Material's scale (`v2-ds-chat-type`), all in sp so the system's text size applies.
 *
 * Every line keeps its whole height, also the first and the last one. The space between two blocks is then the space the
 * design says, not that plus what Compose trims off a line.
 */
internal class ReplyType(scale: PocketIonTypographyScale) {
    val body = scale.bodyLarge.wholeLines()
    val cell = scale.bodyMedium.copy(fontFeatureSettings = "tnum").wholeLines()
    val note = scale.bodySmall.wholeLines()
    val noteNumber = note.copy(fontFeatureSettings = "tnum")
    val number = body.copy(fontFeatureSettings = "tnum")
    val code = scale.mono14.wholeLines()
    val button = scale.labelLarge.copy(lineHeight = 18.sp).wholeLines()
    val calloutTitle = scale.bodyMedium.copy(fontWeight = FontWeight.SemiBold).wholeLines()
    val rowTitle = scale.bodyLarge.copy(lineHeight = 22.sp).wholeLines()
    val barSubtitle = scale.bodyMedium.wholeLines()

    /** Heads of a table's columns, and a name that stands above several of its rows. */
    val tableHead = note.copy(fontWeight = FontWeight.Medium)
    val tableName = cell.copy(fontWeight = FontWeight.Medium)

    /** Cells of a table opened full screen; its heads and names. */
    val wideCell = scale.bodyMedium.copy(lineHeight = 19.sp, fontFeatureSettings = "tnum").wholeLines()
    val wideHead = wideCell.copy(fontWeight = FontWeight.Medium)

    /** Words that open something in place. */
    val fold = body.copy(fontWeight = FontWeight.Medium)

    /** A formula on its own line. */
    val formula = scale.bodyLarge.copy(
        fontFamily = FontFamily.Serif,
        fontStyle = FontStyle.Italic,
        fontSize = 20.sp,
        lineHeight = 32.sp,
    ).wholeLines()

    /** Set smaller than a reply, as a note between two steps is: the same steps, tighter, and no large titles. */
    val isCompact = scale.bodyLarge.fontSize.value < 16f
    val blockGap = if (isCompact) 10.dp else 16.dp
    val itemGap = if (isCompact) 6.dp else 8.dp
    val aboveHeading = if (isCompact) 14.dp else 28.dp
    val belowHeading = if (isCompact) 4.dp else 8.dp

    private val compactTitle = body.copy(fontWeight = FontWeight.SemiBold)
    private val title1 = scale.headlineSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em).wholeLines()
    private val title2 = scale.titleLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em).wholeLines()
    private val title3 = scale.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em).wholeLines()

    /** Headline small, title large, title medium. A fourth level is a third one. */
    fun heading(level: Int): TextStyle = when {
        isCompact -> compactTitle
        level <= 1 -> title1
        level == 2 -> title2
        else -> title3
    }

    private fun TextStyle.wholeLines(): TextStyle = copy(
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )

    companion object {
        /** A screen uses one scale, or two where notes are set smaller. */
        private const val MAX_KNOWN = 4

        @Volatile
        private var known: List<Pair<PocketIonTypographyScale, ReplyType>> = emptyList()

        fun of(scale: PocketIonTypographyScale): ReplyType {
            known.firstOrNull { it.first === scale }?.let { return it.second }
            val made = ReplyType(scale)
            known = (known + (scale to made)).takeLast(MAX_KNOWN)
            return made
        }
    }
}

internal val PocketIonStyleConfig.reply: ReplyType get() = ReplyType.of(typography)

/** The room above a heading, for a page that draws a text in parts and spaces them itself. */
val PocketIonStyleConfig.roomAboveHeading: Dp get() = reply.aboveHeading
