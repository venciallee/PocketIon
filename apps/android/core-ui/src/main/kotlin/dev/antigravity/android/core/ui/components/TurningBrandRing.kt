package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.flow.first

private val TurnEasing = UeSpec.Motion.Curve.turn.let { (x1, y1, x2, y2) -> CubicBezierEasing(x1, y1, x2, y2) }

/**
 * Turns the ring of a mark or a tile, one round after the other: [content] gives the angle to `ringRotation`. It is only
 * read while drawing, so a ring that turns composes nothing. When [turning] ends, the ring goes on to the end of its
 * round. With reduced motion it stands still, then [UsualRingUnderStillMark] says that something works.
 */
@Composable
fun TurningBrandRing(turning: Boolean = true, content: @Composable (angle: () -> Float) -> Unit) {
    val standsStill = LocalPocketIonStyle.current.reducedMotion
    val isTurning by rememberUpdatedState(turning)
    var inRoundMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(standsStill) {
        inRoundMs = 0L
        while (!standsStill) {
            snapshotFlow { isTurning }.first { it }
            var before = withInfiniteAnimationFrameMillis { it }
            while (isTurning || inRoundMs > 0L) {
                withInfiniteAnimationFrameMillis { now ->
                    val next = inRoundMs + now - before
                    inRoundMs = if (isTurning || next < UeSpec.Motion.SignIn.ROUND) next % UeSpec.Motion.SignIn.ROUND else 0L
                    before = now
                }
            }
        }
    }
    content(remember { { 360f * TurnEasing.transform(inRoundMs / UeSpec.Motion.SignIn.ROUND.toFloat()) } })
}

/** Nothing, unless motion is reduced and the ring of the mark above stands still. */
@Composable
fun UsualRingUnderStillMark(modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    if (style.reducedMotion) {
        PocketIonBrandRingSpinner(
            modifier = modifier.testTag("ring-under-still-mark"),
            size = UeSpec.SignIn.RING.dp,
            strokeWidth = style.metrics.progressRingStrokeWidth,
        )
    }
}
