package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/**
 * The ring on top of a list, while it gets something. It goes on turning when the phone removes animations: it says that
 * something works. That is why it counts frames itself; every other animation stands still then.
 * Swift twin: `PocketIonRingSpinner(lineWidth:)`, which always goes on turning.
 */
@Composable
fun PocketIonListRing(
    size: Dp,
    tint: Color,
    modifier: Modifier = Modifier,
    trackColor: Color = tint.copy(alpha = tint.alpha * 0.16f),
    strokeWidth: Dp = LocalPocketIonStyle.current.metrics.progressRingStrokeWidth,
) {
    var turnedForMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val startMs = withInfiniteAnimationFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { turnedForMs = it - startMs }
    }
    Canvas(modifier.size(size)) {
        val arc = turningArcAt(turnedForMs)
        val strokePx = strokeWidth.toPx()
        drawCircle(trackColor, radius = (this.size.minDimension - strokePx) / 2f, style = Stroke(strokePx))
        drawArc(
            color = tint,
            startAngle = arc.startAngle,
            sweepAngle = arc.sweepAngle,
            useCenter = false,
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(this.size.width - strokePx, this.size.height - strokePx),
            style = Stroke(strokePx, cap = StrokeCap.Round),
        )
    }
}

private class TurningArc(val startAngle: Float, val sweepAngle: Float)

/** One turn a second, while the arc grows and shrinks. */
private fun turningArcAt(turnedForMs: Long): TurningArc = with(AntigravityMotion.Loading) {
    val turn = (turnedForMs % RING_ROTATE_MS) / RING_ROTATE_MS.toFloat()
    val breath = (turnedForMs % (2 * RING_BREATHE_MS)) / RING_BREATHE_MS.toFloat()
    val grown = AntigravityMotion.RingBreatheEasing.transform(if (breath <= 1f) breath else 2f - breath)
    val fraction = RING_ARC_MIN_FRACTION + (RING_ARC_MAX_FRACTION - RING_ARC_MIN_FRACTION) * grown
    TurningArc(startAngle = turn * 360f - 90f, sweepAngle = fraction * 360f)
}
