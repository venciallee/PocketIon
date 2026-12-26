package dev.antigravity.android.core.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeSpec

/**
 * Shared monochrome brand glyph rendered from the single-source-of-truth `ic_stat_brand`
 * vector drawable (used in notifications, Live Updates cards, and compact badges).
 */
@Composable
fun AntigravityBrandStatusGlyph(
    @DrawableRes iconResId: Int,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Icon(
        painter = painterResource(id = iconResId),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size),
    )
}

/** The dot in the gap of the mark's ring. It says what waits for you; the ring is the same in every state. */
enum class PocketIonBrandMarkStatus {
    /** It is running, or nothing is new. A finished agent has no dot either: nobody has to read it. */
    NONE,
    NEEDS_YOU,
    FAILED,

    /** A reply that nobody has read yet. The dot goes out when the conversation is opened or marked as read. */
    UNREAD,
}

/** The colour of the dot, the same on the mark in the app and on the one in the widget. `null`: no dot. */
fun PocketIonBrandMarkStatus.dotColor(colors: AntigravityExtendedColors): Color? = when (this) {
    PocketIonBrandMarkStatus.NONE -> null
    PocketIonBrandMarkStatus.NEEDS_YOU -> colors.slotAmber
    PocketIonBrandMarkStatus.FAILED -> colors.slotCoral
    PocketIonBrandMarkStatus.UNREAD -> colors.slotEmerald
}

val UeConversationState.brandMarkStatus: PocketIonBrandMarkStatus
    get() = when (this) {
        UeConversationState.NEEDS_YOU -> PocketIonBrandMarkStatus.NEEDS_YOU
        UeConversationState.FAILED -> PocketIonBrandMarkStatus.FAILED
        UeConversationState.UNREAD -> PocketIonBrandMarkStatus.UNREAD
        UeConversationState.RUNNING,
        UeConversationState.READ,
        UeConversationState.NOT_CONNECTED,
        -> PocketIonBrandMarkStatus.NONE
    }

/**
 * PocketIon's mark: a ring with a gap, `>_` in it, and in the gap the dot of [status]. The ring is always blue and gold,
 * in every place and every state. TalkBack passes over it, the words beside it say it all.
 *
 * [ringStops] is `null` in one case only: something that is not connected is all grey, ring and prompt in [tint]. Where
 * Android gives the colour itself, in the status bar and on a themed icon, `ic_stat_brand` and `ic_launcher_monochrome`
 * are used instead.
 *
 * [ringRotation], in degrees clockwise, turns the ring with its gradient, never the prompt or the dot. It is only read
 * while drawing, so a ring that turns composes nothing.
 */
@Composable
fun PocketIonBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalAntigravityColors.current.inkReading,
    status: PocketIonBrandMarkStatus = PocketIonBrandMarkStatus.NONE,
    ringStops: List<Pair<Float, Color>>? = LocalAntigravityColors.current.brandRingStops,
    ringRotation: () -> Float = { 0f },
) {
    val ringBrush = remember(ringStops, tint) { ringStops?.let(::BrandRingBrush) ?: SolidColor(tint) }
    val dotColor = status.dotColor(LocalAntigravityColors.current)
    Canvas(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {},
    ) {
        val scale = this.size.minDimension / UeSpec.Mark.GRID
        val ringStroke = Stroke(
            width = UeSpec.Mark.LINE * scale,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        val radius = UeSpec.Mark.RADIUS * scale
        val center = Offset(UeSpec.Mark.GRID / 2f, UeSpec.Mark.GRID / 2f) * scale
        rotate(degrees = ringRotation(), pivot = center) {
            drawArc(
                brush = ringBrush,
                startAngle = UeSpec.Mark.START,
                sweepAngle = UeSpec.Mark.SWEEP,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = ringStroke,
            )
        }

        // The prompt `>_`
        translate(left = center.x, top = center.y) {
            drawPath(path = brandPromptPath(scale), color = tint, style = ringStroke)
        }

        // It fits in the gap with air on both sides, so nothing is cut out round it and it works on any background.
        if (dotColor != null) {
            drawCircle(
                color = dotColor,
                radius = UeSpec.Mark.DOT / 2f * scale,
                center = Offset(UeSpec.Mark.DOT_X, UeSpec.Mark.DOT_Y) * scale,
            )
        }
    }
}

/** How much of the square of the mark its ring is across. */
const val BRAND_MARK_RING_SHARE: Float = (2f * UeSpec.Mark.RADIUS + UeSpec.Mark.LINE) / UeSpec.Mark.GRID

/** The mark's `>_` round (0, 0), the middle of the ring. One step of the mark's grid is [unit] long. */
fun brandPromptPath(unit: Float): Path = Path().apply {
    moveTo(-3.3f * unit, -2.5f * unit)
    lineTo(-0.8f * unit, 0f)
    lineTo(-3.3f * unit, 2.5f * unit)
    moveTo(0.6f * unit, 2.7f * unit)
    lineTo(3.6f * unit, 2.7f * unit)
}

/**
 * The colours of the mark's ring for a ring of [radius] round (0, 0). Whoever draws the ring at many sizes makes it once
 * and scales the canvas.
 */
fun brandRingBrush(stops: List<Pair<Float, Color>>, radius: Float): Brush {
    val end = (GRADIENT_TO - UeSpec.Mark.GRID / 2f) / UeSpec.Mark.RADIUS * radius
    return Brush.linearGradient(
        colorStops = stops.toTypedArray(),
        start = Offset(-end, end),
        end = Offset(end, -end),
    )
}

/** The ring's gradient goes from ([GRADIENT_FROM], [GRADIENT_TO]) to the opposite corner. */
private const val GRADIENT_FROM = 6.2f
private const val GRADIENT_TO = 17.8f

/** How much of its tile the mark fills, as on the app icon. */
const val BRAND_TILE_MARK_SHARE: Float = 0.75f

/** The ring's gradient for a mark of [size] pixels, from bottom left to top right. */
fun brandRingShader(size: Float, stops: List<Pair<Float, Color>>): Shader {
    val scale = size / UeSpec.Mark.GRID
    return LinearGradientShader(
        from = Offset(GRADIENT_FROM, GRADIENT_TO) * scale,
        to = Offset(GRADIENT_TO, GRADIENT_FROM) * scale,
        colors = stops.map { it.second },
        colorStops = stops.map { it.first },
    )
}

/** Makes the gradient once for a size, however often the ring is drawn. */
private class BrandRingBrush(private val stops: List<Pair<Float, Color>>) : ShaderBrush() {
    override fun createShader(size: Size): Shader = brandRingShader(size.minDimension, stops)
}

/**
 * The mark in its colours on its tile, where it stands for the app: Home, the sidebar, Welcome and About. It follows the
 * appearance. [ringRotation], in degrees, turns the ring. TalkBack passes over it, the words beside it say it all.
 */
@Composable
fun PocketIonBrandTile(
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    ringRotation: () -> Float = { 0f },
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val shape = RoundedCornerShape(cornerRadius)
    val tile = remember(colors) {
        if (colors.isDark) {
            Brush.verticalGradient(listOf(colors.surfaceElevated, colors.surfaceObsidian))
        } else {
            SolidColor(colors.surfacePopover)
        }
    }
    Box(
        modifier = modifier
            .testTag("brand-tile")
            .size(size)
            .clip(shape)
            .background(tile)
            .border(style.metrics.dividerThickness, colors.cardBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        PocketIonBrandMark(size = size * BRAND_TILE_MARK_SHARE, ringRotation = ringRotation)
    }
}
