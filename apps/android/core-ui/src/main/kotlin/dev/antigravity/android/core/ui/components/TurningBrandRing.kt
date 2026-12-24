package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec

private val TurnEasing = UeSpec.Motion.Curve.turn.let { (x1, y1, x2, y2) -> CubicBezierEasing(x1, y1, x2, y2) }

/** The app's usual ring under a mark that stands still. */
private val UsualRingSize = 26.dp

/**
 * Turns the ring of a mark or a tile, one round after the other: [content] gives the angle to `ringRotation`. It is only
 * read while drawing, so a ring that turns composes nothing. With reduced motion the ring stands still, then
 * [UsualRingUnderStillMark] says that something works.
 */
@Composable
fun TurningBrandRing(turning: Boolean = true, content: @Composable (angle: () -> Float) -> Unit) {
    val angle: () -> Float = if (turning && !LocalPocketIonStyle.current.reducedMotion) {
        val round = rememberInfiniteTransition(label = "turningBrandRing").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(UeSpec.Motion.SignIn.ROUND, easing = TurnEasing), RepeatMode.Restart),
            label = "turningBrandRingAngle",
        )
        val read: () -> Float = { round.value }
        read
    } else {
        StandsStill
    }
    content(angle)
}

private val StandsStill: () -> Float = { 0f }

/** Nothing, unless motion is reduced and the ring of the mark above stands still. */
@Composable
fun UsualRingUnderStillMark(modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    if (style.reducedMotion) {
        PocketIonBrandRingSpinner(
            modifier = modifier.testTag("ring-under-still-mark"),
            size = UsualRingSize,
            strokeWidth = style.metrics.progressRingStrokeWidth,
        )
    }
}
