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
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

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

/**
 * Optional status indicator placed in the upper-right gap of [PocketIonBrandMark] (Board 156):
 * - [NONE]: standard running/idle mark
 * - [NEEDS_YOU]: single amber dot (`#F2B866` / `#C27A0E`) in the ring's gap
 * - [FAILED]: single coral dot (`#F07167` / `#CF372E`) in the ring's gap
 * - [DONE]: single emerald dot (`#6FD8A6` / `#198754`) in the ring's gap
 */
enum class PocketIonBrandMarkStatus {
    NONE,
    NEEDS_YOU,
    FAILED,
    DONE,
}

/**
 * Pure-vector PocketIon v2 open-ring + terminal prompt (`>_`) mark matching Boards 002, 003 & 156.
 * Renders cleanly at any size (14dp status chip → 48dp hero) with zero bitmap scaling.
 *
 * [ringStops] gives the ring its colours (`brandRingStops`), without them all of it is [tint]. [ringRotation], in degrees
 * clockwise, turns the ring with its gradient, never the prompt or the dot. It is only read while drawing, so a ring that
 * turns composes nothing.
 */
@Composable
fun PocketIonBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalAntigravityColors.current.brandRingStroke,
    status: PocketIonBrandMarkStatus = PocketIonBrandMarkStatus.NONE,
    dotKnockoutColor: Color = LocalAntigravityColors.current.canvasObsidian,
    ringStops: List<Pair<Float, Color>>? = null,
    ringRotation: () -> Float = { 0f },
) {
    val colors = LocalAntigravityColors.current
    val ringBrush = remember(ringStops, tint) { ringStops?.let(::BrandRingBrush) ?: SolidColor(tint) }
    val statusDotColor = when (status) {
        PocketIonBrandMarkStatus.NONE -> null
        PocketIonBrandMarkStatus.NEEDS_YOU -> colors.slotAmber
        PocketIonBrandMarkStatus.FAILED -> colors.slotCoral
        PocketIonBrandMarkStatus.DONE -> colors.slotEmerald
    }
    Canvas(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {},
    ) {
        val scale = this.size.minDimension / MARK_GRID
        val ringStroke = Stroke(
            width = BRAND_LINE_WIDTH * scale,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        // Open ring (viewBox 0 0 24 24, radius 8.2 centered at (12, 12), upper-right gap ~55°)
        val radius = BRAND_RING_RADIUS * scale
        val center = Offset(12f * scale, 12f * scale)
        rotate(degrees = ringRotation(), pivot = center) {
            drawArc(
                brush = ringBrush,
                startAngle = -25f,
                sweepAngle = 305f,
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

        // Optional status dot sitting cleanly in the ring's upper-right gap (cx=17.05, cy=5.54)
        if (statusDotColor != null) {
            val dotCenter = Offset(17.05f * scale, 5.54f * scale)
            drawCircle(
                color = dotKnockoutColor,
                radius = 2.5f * scale,
                center = dotCenter,
            )
            drawCircle(
                color = statusDotColor,
                radius = 1.9f * scale,
                center = dotCenter,
            )
        }
    }
}

/** The square the mark is drawn in: `mark.viewBox` in `assets/brand/icon-spec.json`. */
private const val MARK_GRID = 24f

/** The mark's ring, from its middle to the middle of its line, and the line of all of the mark. In steps of its grid. */
const val BRAND_RING_RADIUS: Float = 8.2f
const val BRAND_LINE_WIDTH: Float = 2.2f

/** How much of the square of the mark its ring is across, with its line. */
const val BRAND_MARK_RING_SHARE: Float = (2 * BRAND_RING_RADIUS + BRAND_LINE_WIDTH) / MARK_GRID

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
    val end = (GRADIENT_TO - MARK_GRID / 2f) / BRAND_RING_RADIUS * radius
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

/** The ring's gradient, from bottom left to top right. It is made once for a size, however often the ring is drawn. */
private class BrandRingBrush(private val stops: List<Pair<Float, Color>>) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val scale = size.minDimension / MARK_GRID
        return LinearGradientShader(
            from = Offset(GRADIENT_FROM, GRADIENT_TO) * scale,
            to = Offset(GRADIENT_TO, GRADIENT_FROM) * scale,
            colors = stops.map { it.second },
            colorStops = stops.map { it.first },
        )
    }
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
        PocketIonBrandMark(
            size = size * BRAND_TILE_MARK_SHARE,
            tint = colors.inkReading,
            ringStops = colors.brandRingStops,
            ringRotation = ringRotation,
        )
    }
}
