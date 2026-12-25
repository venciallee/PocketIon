package dev.antigravity.android.ui.launch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.toSize
import dev.antigravity.android.R
import dev.antigravity.android.core.ui.components.BRAND_LINE_WIDTH
import dev.antigravity.android.core.ui.components.brandPromptPath
import dev.antigravity.android.core.ui.components.brandRingBrush
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.LaunchPlan
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.flow.first

/** The page under the launch picture. Without a launch it is only [page]. */
@Composable
internal fun LaunchPageHost(motion: LaunchMotion?, isAppDark: Boolean, page: @Composable () -> Unit) {
    val behind = remember(isAppDark) { AntigravityDesignTokens.extendedColors(darkTheme = isAppDark).canvasObsidian }
    Box(modifier = Modifier.fillMaxSize().launchScale(motion, behind)) {
        CompositionLocalProvider(LocalLaunchMotion provides motion, content = page)
    }
}

/**
 * The launch picture on top of the page, from the first frame until the ring has left the screen, and its clock.
 * [isAppDark] is the page's own appearance, which can differ from the phone's.
 */
@Composable
internal fun LaunchCover(motion: LaunchMotion, clock: LaunchClock, isAppDark: Boolean) {
    if (motion.isOver) return
    LaunchedEffect(motion, clock) { clock.run(motion::tick) }
    if (motion.isOverlayShown) LaunchOverlay(motion, isAppDark)
}

/** Says when the stored data is there and Home has its layout, so that nothing of it changes in front of anyone. */
@Composable
internal fun LaunchDataEffect(motion: LaunchMotion, coordinator: AntigravityCoreCoordinator) {
    LaunchedEffect(motion, coordinator) {
        coordinator.isLaunchDataReady.first { it }
        val connection = coordinator.connectionState.value
        val hasHome = connection.hasPairedBackend || connection.isConnected ||
            coordinator.syncState.value.summaries.isNotEmpty()
        // The first page was made without the data: it is Welcome until the root has seen the computer.
        if (hasHome) snapshotFlow { motion.page }.first { it != LaunchPage.WELCOME }
        // The data is composed and laid out in the frame that comes now, and its marks are known in the one after it.
        repeat(2) { withFrameNanos {} }
        motion.dataReady()
    }
}

/**
 * Home, from inside to its size round the ring's middle, in one piece and without composing or measuring anything again.
 * [behind] is Home's own colour: round a Home that is still small there is no edge. Without a launch, and as soon as it is
 * over, there is no layer.
 */
private fun Modifier.launchScale(motion: LaunchMotion?, behind: Color): Modifier = if (motion == null) {
    this
} else {
    drawBehind { if (motion.isHomeMoving) drawRect(behind) }.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            if (motion.isHomeMoving) {
                placeable.placeWithLayer(0, 0) {
                    val middle = motion.picture.middle * density
                    transformOrigin = TransformOrigin(middle.x / size.width, middle.y / size.height)
                    scaleX = motion.homeScale
                    scaleY = motion.homeScale
                }
            } else {
                placeable.place(0, 0)
            }
        }
    }
}

/** What the picture is drawn with. All of it follows the phone, as the system's launch screen does, not the app. */
@Immutable
private class LaunchPaint(
    val background: Color,
    val disc: Color,
    val prompt: Color,
    val words: Painter,
    ringStops: List<Pair<Float, Color>>,
    holeClear: Float,
) {
    // Both are made once, for a radius of 100, and drawn in a scaled canvas.
    val ring: Brush = brandRingBrush(ringStops, RADIUS)
    val hole: Brush = background.copy(alpha = 0f).let { clear ->
        Brush.radialGradient(
            0f to clear,
            holeClear to clear,
            1f to background,
            center = Offset.Zero,
            radius = RADIUS,
        )
    }

    /** `>_` for a grid of 1. */
    val promptPath: Path = brandPromptPath(1f)

    companion object {
        const val RADIUS = 100f
    }
}

/**
 * The first picture is the system's launch screen again: same colour, same mark, same words, same places. Then the ring
 * comes off and opens the page. One canvas; the clock is only read in it, so no frame composes or measures anything.
 */
@Composable
private fun LaunchOverlay(motion: LaunchMotion, isAppDark: Boolean) {
    val isDark = isSystemInDarkTheme()
    val background = colorResource(R.color.launch_background)
    val disc = colorResource(R.color.launch_icon_background)
    val prompt = colorResource(R.color.launch_wordmark_name)
    val words = painterResource(R.drawable.launch_wordmark)
    val paint = remember(isDark, isAppDark, background, disc, prompt, words) {
        LaunchPaint(
            background = background,
            disc = disc,
            prompt = prompt,
            words = words,
            ringStops = AntigravityDesignTokens.extendedColors(darkTheme = isDark).brandRingStops,
            holeClear = LaunchPlan.holeClear(sameAppearance = isDark == isAppDark),
        )
    }
    val density = LocalDensity.current.density
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .testTag("launch-overlay")
            .clearAndSetSemantics {}
            .onSizeChanged { motion.measured(it.toSize() / density) }
            .graphicsLayer { alpha = motion.overlayAlpha }
            .then(if (motion.isCovering) Modifier.takeEveryTouch() else Modifier),
    ) {
        drawLaunch(motion, paint)
    }
}

private fun Modifier.takeEveryTouch(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

/** In dp round the ring's middle. */
private fun DrawScope.drawLaunch(motion: LaunchMotion, paint: LaunchPaint) {
    val ms = motion.drawnMs
    val go = motion.drawnGo
    val sinceGo = if (go == null) 0f else ms - go
    val picture = motion.picture
    val dp = density
    val page = size / dp
    withTransform({
        scale(dp, dp, Offset.Zero)
        translate(picture.middle.x, picture.middle.y)
    }) {
        val corner = -picture.middle
        val ring = motion.drawnRing()
        val ringScale = ring.radius(ms) / LaunchPaint.RADIUS
        if (go == null) {
            drawRect(paint.background, topLeft = corner, size = page)
        } else {
            drawRect(paint.background, topLeft = corner, size = page, alpha = LaunchPlan.colour(sinceGo))
            scale(ringScale, Offset.Zero) {
                drawRect(paint.hole, topLeft = corner / ringScale, size = page / ringScale)
            }
        }
        if (!motion.showsMark) return@withTransform

        drawCircle(
            color = paint.disc,
            radius = picture.disc / 2f * LaunchPlan.discScale(ms, go),
            center = Offset.Zero,
            alpha = LaunchPlan.disc(sinceGo),
        )
        picture.words?.let { place ->
            // A vector is drawn into a bitmap of the size it is asked for: in dp, enlarged, the words would be blurred.
            scale(1f / dp, Offset.Zero) {
                translate((corner.x + place.left) * dp, (corner.y + place.top) * dp) {
                    with(paint.words) { draw(place.size * dp, alpha = LaunchPlan.words(sinceGo)) }
                }
            }
        }
        scale(picture.unit * LaunchPlan.promptScale(ms, go), Offset.Zero) {
            drawPath(
                path = paint.promptPath,
                color = paint.prompt,
                alpha = LaunchPlan.prompt(sinceGo),
                style = Stroke(width = BRAND_LINE_WIDTH, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        rotate(LaunchPlan.turn(ms, go), Offset.Zero) {
            scale(ringScale, Offset.Zero) {
                drawArc(
                    brush = paint.ring,
                    startAngle = LaunchPlan.RING_START,
                    sweepAngle = LaunchPlan.RING_SWEEP,
                    useCenter = false,
                    topLeft = Offset(-LaunchPaint.RADIUS, -LaunchPaint.RADIUS),
                    size = Size(LaunchPaint.RADIUS * 2f, LaunchPaint.RADIUS * 2f),
                    style = Stroke(width = ring.line(ms) / ringScale, cap = StrokeCap.Round),
                )
            }
        }
        motion.forEachIon(ms) { color, place, size ->
            drawCircle(color, radius = UeSpec.Motion.Launch.ION / 2f * size, center = Offset(place.x, place.y))
        }
    }
}
