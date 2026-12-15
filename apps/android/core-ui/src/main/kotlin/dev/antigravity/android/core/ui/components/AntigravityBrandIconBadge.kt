package dev.antigravity.android.core.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors

/**
 * Shared PocketIon rounded brand icon tile used across Welcome hero, Settings About card,
 * and secondary in-app surfaces so all icon badges stay visually consistent with `assets/brand/`.
 */
@Composable
fun AntigravityBrandIconBadge(
    @DrawableRes iconResId: Int,
    size: Dp,
    cornerRadius: Dp,
    surfaceColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 0.dp,
    contentDescription: String = "PocketIon",
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier.size(size),
        shape = shape,
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = shadowElevation,
    ) {
        Image(
            painter = painterResource(id = iconResId),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(shape),
        )
    }
}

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
 */
@Composable
fun PocketIonBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalAntigravityColors.current.brandRingStroke,
    status: PocketIonBrandMarkStatus = PocketIonBrandMarkStatus.NONE,
    dotKnockoutColor: Color = LocalAntigravityColors.current.canvasObsidian,
) {
    val colors = LocalAntigravityColors.current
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
        val scale = this.size.minDimension / 24f
        val strokeWidth = 2.2f * scale
        val ringStroke = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        // Open ring (viewBox 0 0 24 24, radius 8.2 centered at (12, 12), upper-right gap ~55°)
        val radius = 8.2f * scale
        val center = Offset(12f * scale, 12f * scale)
        drawArc(
            color = tint,
            startAngle = -25f,
            sweepAngle = 305f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = ringStroke,
        )

        // Chevron `>`
        val chevron = Path().apply {
            moveTo(8.7f * scale, 9.5f * scale)
            lineTo(11.2f * scale, 12.0f * scale)
            lineTo(8.7f * scale, 14.5f * scale)
        }
        drawPath(path = chevron, color = tint, style = ringStroke)

        // Underscore `_`
        drawLine(
            color = tint,
            start = Offset(12.6f * scale, 14.7f * scale),
            end = Offset(15.6f * scale, 14.7f * scale),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )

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
