package dev.antigravity.android.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A dot is how the computer is, a halo is connected and catching up, a ring is trying. */
enum class PocketIonHostMark { DOT, HALO, RING }

/**
 * One dot for every state. It fades from one colour to the next, turns into the ring and comes back out of it.
 * Every value that changes with each frame is read while drawing, so nothing around it is laid out again.
 */
@Composable
internal fun PocketIonHostMark(
    mark: PocketIonHostMark,
    slot: PocketIonAccentSlot,
    allowsHalo: Boolean,
    animated: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val moves = animated && !style.reducedMotion
    val shape = remember { MarkShape(mark) }
    // Nobody sees the dot while the ring turns: it keeps its colour on the way out and has the new one when it comes back.
    val dotSlot = remember { HeldSlot(slot) }
    if (mark != PocketIonHostMark.RING) dotSlot.value = slot
    // The halo goes in the colour it was there for, whatever the dot turns into meanwhile.
    val haloSlot = remember { HeldSlot(slot) }
    if (mark == PocketIonHostMark.HALO) haloSlot.value = slot
    // A computer that can't be reached gets its dot at once. Only a connection that was made closes the ring.
    val isConnected = slot != PocketIonAccentSlot.CORAL
    val fade = when {
        !moves -> UeSpec.Motion.Base.FADE
        isConnected -> Motion.COLOUR
        else -> Motion.COLOUR_LOST
    }
    val color = animateColorAsState(
        targetValue = dotSlot.value.fillColor(style.colors),
        animationSpec = if (animated && !shape.isRingDrawn) tween(fade) else snap(),
        label = "hostDotColour",
    )
    val closesRing by rememberUpdatedState(isConnected)
    LaunchedEffect(mark == PocketIonHostMark.RING, moves, animated) {
        shape.become(isRing = mark == PocketIonHostMark.RING, closesRing, moves, animated)
    }

    Box(modifier = modifier.size(UeSpec.Computer.MARK.dp), contentAlignment = Alignment.Center) {
        HostHalo(
            isWanted = mark == PocketIonHostMark.HALO && moves && allowsHalo,
            mayFinish = mark == PocketIonHostMark.DOT && isConnected,
            isDotAway = { shape.isRingDrawn },
            color = haloSlot.value.fillColor(style.colors),
        )
        if (mark == PocketIonHostMark.RING || shape.isRingDrawn) {
            HostRing(shape = shape, connectedColor = color, moves = moves, pulses = animated)
        }
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(color.value, radius = UeSpec.Computer.DOT.dp.toPx() / 2 * shape.dotScale.value, alpha = shape.dot.value)
        }
    }
}

private class HeldSlot(var value: PocketIonAccentSlot)

/** How much of the dot and of the ring is there. An interrupted change goes on from where it is. */
private class MarkShape(mark: PocketIonHostMark) {
    private val startsAsRing = mark == PocketIonHostMark.RING
    val dot = Animatable(if (startsAsRing) 0f else 1f)
    val dotScale = Animatable(1f)
    val ring = Animatable(if (startsAsRing) 1f else 0f)
    val ringScale = Animatable(if (startsAsRing) 1f else DotOfRing)

    /** 0: the arc turns. 1: a full circle in the colour of the dot. */
    val closed = Animatable(0f)
    var isRingDrawn by mutableStateOf(startsAsRing)
        private set

    suspend fun become(isRing: Boolean, isConnected: Boolean, moves: Boolean, animated: Boolean) {
        when {
            !animated -> jump(isRing)
            !moves -> fade(isRing)
            isRing -> openRing()
            isRingDrawn -> closeRing(isConnected)
            else -> jump(isRing = false)
        }
        isRingDrawn = isRing
    }

    private suspend fun openRing() {
        isRingDrawn = true
        coroutineScope {
            val spec = tween<Float>(Motion.DOT_TO_RING)
            launch { dot.animateTo(0f, spec) }
            launch { dotScale.animateTo(Motion.DOT_AWAY, spec) }
            launch { ring.animateTo(1f, spec) }
            launch { ringScale.animateTo(1f, spec) }
            launch { closed.animateTo(0f, spec) }
        }
    }

    private suspend fun closeRing(isConnected: Boolean) {
        if (isConnected) closed.animateTo(1f, tween(Motion.RING_GROW, easing = LinearEasing))
        if (dot.value == 0f) dotScale.snapTo(Motion.DOT_BACK)
        coroutineScope {
            val spec = tween<Float>(Motion.RING_SHRINK)
            launch { ring.animateTo(0f, spec) }
            launch { ringScale.animateTo(DotOfRing, spec) }
            launch { dot.animateTo(1f, spec) }
            launch { dotScale.animateTo(1f, spec) }
        }
        closed.snapTo(0f)
    }

    private suspend fun fade(isRing: Boolean) {
        isRingDrawn = true
        dotScale.snapTo(1f)
        ringScale.snapTo(1f)
        closed.snapTo(0f)
        coroutineScope {
            val spec = tween<Float>(UeSpec.Motion.Base.FADE)
            launch { dot.animateTo(if (isRing) 0f else 1f, spec) }
            launch { ring.animateTo(if (isRing) 1f else 0f, spec) }
        }
    }

    private suspend fun jump(isRing: Boolean) {
        dot.snapTo(if (isRing) 0f else 1f)
        dotScale.snapTo(1f)
        ring.snapTo(if (isRing) 1f else 0f)
        ringScale.snapTo(if (isRing) 1f else DotOfRing)
        closed.snapTo(0f)
    }
}

@Composable
private fun HostRing(shape: MarkShape, connectedColor: State<Color>, moves: Boolean, pulses: Boolean) {
    val colors = LocalPocketIonStyle.current.colors
    val turn: State<Float>? = if (moves) {
        rememberInfiniteTransition(label = "hostRing").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(Motion.RING_ROUND, easing = LinearEasing)),
            label = "hostRingTurn",
        )
    } else {
        null
    }
    // Without motion nothing turns, so a slow pulse says that it is still trying.
    val pulse: State<Float>? = if (!moves && pulses) {
        rememberInfiniteTransition(label = "hostRingStill").animateFloat(
            initialValue = AntigravityMotion.Loading.SEGMENT_PULSE_MIN_ALPHA,
            targetValue = AntigravityMotion.Loading.SEGMENT_PULSE_MAX_ALPHA,
            animationSpec = AntigravityMotion.Loading.activeSegmentPulseSpec(),
            label = "hostRingPulse",
        )
    } else {
        null
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .testTag("host-switcher-loading-indicator")
            .graphicsLayer {
                alpha = shape.ring.value * (pulse?.value ?: 1f)
                scaleX = shape.ringScale.value
                scaleY = shape.ringScale.value
            },
    ) {
        val line = Motion.RING_LINE.dp.toPx()
        val closed = shape.closed.value
        val stroke = Stroke(width = line, cap = StrokeCap.Round)
        val topLeft = Offset(line / 2, line / 2)
        val ring = Size(size.width - line, size.height - line)
        drawArc(colors.brandRingTrack, 0f, 360f, useCenter = false, topLeft, ring, style = stroke)
        rotate(turn?.value ?: 0f) {
            val arc = lerp(colors.brandRingStroke, connectedColor.value, closed)
            drawArc(arc, -90f, 360f * lerp(Motion.RING_ARC, 1f, closed), useCenter = false, topLeft, ring, style = stroke)
        }
    }
}

/**
 * A soft light in the colour of the dot that breathes while a computer catches up. It goes after
 * [UeSpec.Motion.Computer.HALO_MOST] breaths and starts again when the app comes back.
 */
@Composable
private fun HostHalo(isWanted: Boolean, mayFinish: Boolean, isDotAway: () -> Boolean, color: Color) {
    var starts by remember { mutableIntStateOf(0) }
    LifecycleStartEffect(Unit) {
        starts++
        onStopOrDispose { }
    }
    var isOver by remember { mutableStateOf(false) }
    LaunchedEffect(isWanted, starts) {
        isOver = false
        if (isWanted) {
            delay(Motion.HALO_MOST * BreathMs)
            isOver = true
        }
    }
    val presence = remember { Animatable(0f) }
    var shownAtMs by remember { mutableStateOf<Long?>(null) }
    // A computer that is lost or tried again meanwhile doesn't wait for the breath to end.
    LaunchedEffect(isWanted && !isOver, mayFinish) {
        if (isWanted && !isOver) {
            // After a ring it comes with the dot.
            if (shownAtMs == null && isDotAway()) delay(Motion.RING_GROW.toLong())
            shownAtMs = shownAtMs ?: withFrameMillis { it }
            presence.animateTo(1f, tween(Motion.HALO_CLOSE))
        } else {
            shownAtMs?.let { since -> if (mayFinish) delay(since + Motion.HALO_LEAST * BreathMs - withFrameMillis { it }) }
            presence.animateTo(0f, tween(Motion.HALO_CLOSE))
            shownAtMs = null
        }
    }
    if (shownAtMs == null) return

    val breath = rememberInfiniteTransition(label = "hostHalo").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(Motion.HALO_IN), RepeatMode.Reverse),
        label = "hostHaloBreath",
    )
    // Larger than the room for the mark: the light reaches into the padding without moving anything.
    Canvas(
        Modifier
            .requiredSize(Motion.HALO.dp)
            .testTag("host-switcher-halo")
            .graphicsLayer {
                val scale = lerp(Motion.HALO_AWAY, lerp(Motion.HALO_SCALE, 1f, breath.value), presence.value)
                scaleX = scale
                scaleY = scale
                alpha = lerp(Motion.HALO_LOW, Motion.HALO_HIGH, breath.value) * presence.value
            },
    ) {
        drawCircle(
            Brush.radialGradient(
                Motion.HALO_INNER to color.copy(alpha = Motion.HALO_INNER_LIGHT),
                Motion.HALO_MIDDLE to color.copy(alpha = Motion.HALO_MIDDLE_LIGHT),
                1f to color.copy(alpha = 0f),
            ),
        )
    }
}

private val Motion = UeSpec.Motion.Computer
private const val DotOfRing = UeSpec.Computer.DOT.toFloat() / UeSpec.Computer.MARK
private const val BreathMs = (UeSpec.Motion.Computer.HALO_IN + UeSpec.Motion.Computer.HALO_OUT).toLong()
