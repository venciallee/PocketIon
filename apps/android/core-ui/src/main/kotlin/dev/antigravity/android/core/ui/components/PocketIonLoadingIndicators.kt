package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tan

/** The line of a ring is never thinner than this, however small the ring is. */
private val RING_MIN_STROKE: Dp = 1.4.dp

/** The arc of a ring that stands still, and under Reduce Motion the one that goes round. */
private const val RING_STILL_SWEEP: Float = 144f

/** What is left of the ring under its arc, as a part of the arc's own colour (Board 154). */
private const val RING_TRACK_SHARE: Float = 0.16f

/**
 * The one ring of the app (Boards 002 and 154): something works, and nobody knows how long it takes.
 *
 * - It goes round once in [UeSpec.Motion.Ring.TURN], and its arc grows and shrinks while it does. Under Reduce
 *   Motion it goes on turning, because that is what says that something works; only the arc keeps its length.
 * - [size] is `UeSpec.Ring.INLINE` in a line of text, `ROW` in a button, in a row and at the end of a list, and
 *   `ALONE` alone on a page or in a box. The line gets thicker with it.
 * - The angle is read while drawing, so a ring never recomposes anything.
 *
 * @param label what TalkBack reads: `UeWords.loading(what, language)` for a ring that stands alone. null where the
 *   words beside the ring say it already
 * @param respectShowDelay waits 300 ms before it shows, and then stays for at least 500 ms
 * @param animated false draws a ring that stands still, for pictures and for verification pages
 */
@Composable
fun PocketIonBrandRingSpinner(
    modifier: Modifier = Modifier,
    isLoading: Boolean = true,
    size: Dp = UeSpec.Ring.ROW.dp,
    tint: Color = LocalPocketIonStyle.current.colors.brandRingStroke,
    trackColor: Color = tint.copy(alpha = tint.alpha * RING_TRACK_SHARE),
    label: String? = null,
    respectShowDelay: Boolean = false,
    animated: Boolean = true,
) {
    val metrics = LocalPocketIonStyle.current.metrics
    val isShown = if (respectShowDelay) rememberPocketIonLoadingState(isLoading).isShowing else isLoading
    val visibility = animateFloatAsState(
        targetValue = if (isShown) 1f else 0f,
        animationSpec = tween(
            durationMillis = AntigravityMotion.Loading.SHOW_FADE_IN_MS,
            easing = AntigravityMotion.EaseOutEasing,
        ),
        label = "brandRingVisibility",
    )
    val isGone by remember(visibility) { derivedStateOf { visibility.value <= 0.01f } }
    if (!isShown && isGone) return

    val isReduced = LocalPocketIonStyle.current.reducedMotion
    val turningMs = rememberTurningMs(isTurning = animated)
    val strokeWidth = maxOf(
        size * (metrics.progressRingStrokeWidth / metrics.progressRingInlineSize),
        RING_MIN_STROKE,
    )

    Canvas(
        modifier = modifier
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
            .size(size)
            .graphicsLayer { alpha = visibility.value },
    ) {
        val timeMs = turningMs.longValue
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        drawCircle(
            color = trackColor,
            radius = (this.size.minDimension - strokePx) / 2f,
            style = Stroke(width = strokePx),
        )
        drawArc(
            color = tint,
            startAngle = ringAngle(timeMs) - 90f,
            sweepAngle = if (animated && !isReduced) ringSweep(timeMs) else RING_STILL_SWEEP,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(this.size.width - strokePx, this.size.height - strokePx),
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}

/**
 * The time of the frame, for as long as something turns.
 *
 * Not an `InfiniteTransition`: that one stops when animations are off in the system's settings, and this ring has to
 * go on. Tests that let the clock run by itself stop it all the same, so they still come to rest.
 */
@Composable
private fun rememberTurningMs(isTurning: Boolean): LongState {
    val timeMs = remember { mutableLongStateOf(0L) }
    LaunchedEffect(isTurning) {
        while (isTurning) {
            withInfiniteAnimationFrameMillis { timeMs.longValue = it }
        }
    }
    return timeMs
}

/** Where the arc starts, in degrees from the top. */
private fun ringAngle(timeMs: Long): Float =
    (timeMs % UeSpec.Motion.Ring.TURN) * 360f / UeSpec.Motion.Ring.TURN

/** How long the arc is, in degrees: it grows for one breath and shrinks for the next. */
private fun ringSweep(timeMs: Long): Float {
    val breath = AntigravityMotion.Loading.RING_BREATHE_MS
    val inTwo = (timeMs % (2L * breath)).toFloat() / breath
    val share = AntigravityMotion.RingBreatheEasing.transform(if (inTwo <= 1f) inTwo else 2f - inTwo)
    val shortest = AntigravityMotion.Loading.RING_ARC_MIN_FRACTION
    val longest = AntigravityMotion.Loading.RING_ARC_MAX_FRACTION
    return (shortest + (longest - shortest) * share) * 360f
}

/**
 * Animated done checkmark stroke draw (`220ms` ease-out, Board 154: ring closes into a check).
 */
@Composable
fun PocketIonDoneCheckMorph(
    completed: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = LocalPocketIonStyle.current.iconSizes.row,
    strokeWidth: Dp = LocalPocketIonStyle.current.iconSizes.strokeWidth,
    tint: Color = LocalPocketIonStyle.current.colors.slotEmerald,
) {
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val trimEnd by animateFloatAsState(
        targetValue = if (completed) 1f else 0f,
        animationSpec = AntigravityMotion.Loading.doneCheckDrawSpec(reducedMotion),
        label = "doneCheckStrokeTrim",
    )

    Canvas(modifier = modifier.size(size)) {
        if (trimEnd <= 0.01f) return@Canvas
        val w = this.size.width
        val h = this.size.height
        val fullPath = Path().apply {
            moveTo(w * 0.21f, h * 0.52f)
            lineTo(w * 0.41f, h * 0.72f)
            lineTo(w * 0.79f, h * 0.31f)
        }
        val segmentPath = Path()
        val measure = PathMeasure()
        measure.setPath(fullPath, forceClosed = false)
        measure.getSegment(0f, measure.length * trimEnd.coerceIn(0f, 1f), segmentPath, true)
        drawPath(
            path = segmentPath,
            color = tint,
            style = Stroke(
                width = strokeWidth.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

private val SHIMMER_BAND_SLOPE: Float =
    tan(AntigravityMotion.Loading.SHIMMER_BAND_ANGLE_DEGREES * PI / 180.0).toFloat()

/** How far the light over grey bars is. null: they stand still, as they do under Reduce Motion. */
@Composable
private fun rememberShimmer(enabled: Boolean): State<Float>? {
    if (!enabled || LocalPocketIonStyle.current.reducedMotion) return null
    return rememberInfiniteTransition(label = "pocketIonShimmer").animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = AntigravityMotion.Loading.shimmerSpec(),
        label = "pocketIonShimmerProgress",
    )
}

/** A band of light that goes over what is drawn, from left to right (Board 154). */
private fun Modifier.shimmer(progress: State<Float>?, light: Color): Modifier {
    if (progress == null) return this
    return drawWithContent {
        drawContent()
        val bandWidth = (size.width * 0.45f).coerceAtLeast(48f)
        val centerX = progress.value * size.width
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    light.copy(alpha = AntigravityMotion.Loading.SHIMMER_HIGHLIGHT_ALPHA),
                    Color.Transparent,
                ),
                start = Offset(centerX - bandWidth / 2f, 0f),
                end = Offset(centerX + bandWidth / 2f, bandWidth * SHIMMER_BAND_SLOPE),
            ),
        )
    }
}

/** One grey shape in the place of something that is still on its way (Boards 116 and 154). */
@Composable
fun PocketIonSkeletonBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LocalPocketIonStyle.current.radii.sm8,
    animated: Boolean = true,
) {
    SkeletonShape(modifier = modifier, cornerRadius = cornerRadius, shimmer = rememberShimmer(animated))
}

@Composable
private fun SkeletonShape(modifier: Modifier, cornerRadius: Dp, shimmer: State<Float>?) {
    val colors = LocalPocketIonStyle.current.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                colors.inkReading.copy(alpha = if (colors.isDark) UeSpec.Bars.DARK else UeSpec.Bars.LIGHT),
            )
            .shimmer(progress = shimmer, light = if (colors.isDark) Color.White else colors.inkReading),
    )
}

/** One grey bar in the place of a line of text: [height] high, [share] of the room wide, round at both ends. */
@Composable
fun PocketIonSkeletonBar(
    share: Float,
    modifier: Modifier = Modifier,
    height: Dp = UeSpec.Bars.TITLE.dp,
    animated: Boolean = true,
) {
    PocketIonSkeletonBox(
        modifier = modifier.fillMaxWidth(share).height(height),
        cornerRadius = height / 2,
        animated = animated,
    )
}

/**
 * Grey bars in the place of a list that is still on its way (Boards 116 and 154). Each row is as high as the one it
 * stands for, also with large text, and the rows sit where the real ones will: with [inBox] in the same segmented
 * card, without it on the bare ground.
 *
 * TalkBack reads the block as one thing: "Loading artifacts".
 *
 * @param label what is loading, in the app's language: `tr("artifacts", "产物")`
 * @param lines 1 or 2: how many lines a real row has
 * @param hasLead a real row has an icon or a picture at its left
 * @param rowHeight for rows that aren't a [PocketIonListRow]: at least this high, and higher with large text
 * @param textStart where the text of such a row begins, from the edge of this block
 */
@Composable
fun PocketIonSkeletonListCard(
    label: String,
    lines: Int,
    hasLead: Boolean,
    modifier: Modifier = Modifier,
    inBox: Boolean = true,
    rowCount: Int = UeSpec.Limit.SKELETON_ROWS,
    rowHeight: Dp? = null,
    textStart: Dp? = null,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val spokenLabel = UeWords.loading(label, LocalAppLanguage.current)
    val shimmer = rememberShimmer(animated)
    val boxColor = if (LocalIsOnSheet.current) style.colors.surfacePopover else style.colors.surfaceElevated

    PocketIonSegmentedGroup(
        modifier = modifier
            .testTag("loading-bars")
            .clearAndSetSemantics { contentDescription = spokenLabel },
    ) {
        repeat(rowCount) { index ->
            val inBoxModifier = if (inBox) {
                Modifier
                    .clip(pocketIonSegmentedShape(PocketIonSegmentedPosition.forIndex(index, rowCount)))
                    .background(boxColor)
            } else {
                Modifier
            }
            SkeletonListRow(
                index = index,
                lines = lines,
                hasLead = hasLead,
                shimmer = shimmer,
                rowHeight = rowHeight,
                textStart = textStart,
                modifier = inBoxModifier,
            )
        }
    }
}

/**
 * One grey row while a list loads, exactly as high as the [PocketIonListRow] that takes its place: 72, or 56 with one
 * line, and higher with large text. It draws no box of its own and says nothing: whoever holds the rows does.
 *
 * @param index which row it is, so that not all bars are equally long.
 */
@Composable
fun PocketIonSkeletonRow(
    modifier: Modifier = Modifier,
    showsIcon: Boolean = true,
    showsSecondLine: Boolean = true,
    index: Int = 0,
    animated: Boolean = true,
) {
    SkeletonListRow(
        index = index,
        lines = if (showsSecondLine) 2 else 1,
        hasLead = showsIcon,
        shimmer = rememberShimmer(animated),
        modifier = modifier,
    )
}

/** As high as a real row: from the tokens, or from its text once that is larger than they allow for. */
@Composable
private fun skeletonRowHeight(lines: Int, atLeast: Dp?): Dp {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    return with(LocalDensity.current) {
        val title = style.typography.rowTitle.lineHeight.toDp()
        if (lines > 1) {
            val subtitle = style.typography.rowSubtitle.lineHeight.toDp()
            maxOf(atLeast ?: spacing.androidRowTwoLineHeight, title + subtitle + spacing.s12 * 2)
        } else {
            maxOf(atLeast ?: spacing.androidRowSingleLineHeight, title + spacing.s8 * 2)
        }
    }
}

@Composable
private fun SkeletonListRow(
    index: Int,
    lines: Int,
    hasLead: Boolean,
    shimmer: State<Float>?,
    modifier: Modifier,
    rowHeight: Dp? = null,
    textStart: Dp? = null,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val bars = UeSpec.Bars
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = skeletonRowHeight(lines, atLeast = rowHeight))
            .padding(start = textStart ?: spacing.androidRowLeadingInset, end = spacing.androidRowTrailingInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
    ) {
        if (hasLead) {
            SkeletonShape(
                modifier = Modifier.size(spacing.androidRowLeadSlotWidth),
                cornerRadius = style.radii.androidIconBox,
                shimmer = shimmer,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(bars.GAP.dp),
        ) {
            val titleShare = if (lines > 1) {
                bars.titleWidths[index % bars.titleWidths.size]
            } else {
                bars.oneWidths[index % bars.oneWidths.size]
            }
            SkeletonShape(
                modifier = Modifier.fillMaxWidth(titleShare).height(bars.TITLE.dp),
                cornerRadius = bars.TITLE.dp / 2,
                shimmer = shimmer,
            )
            if (lines > 1) {
                SkeletonShape(
                    modifier = Modifier
                        .fillMaxWidth(bars.lineWidths[index % bars.lineWidths.size])
                        .height(bars.LINE.dp),
                    cornerRadius = bars.LINE.dp / 2,
                    shimmer = shimmer,
                )
            }
        }
    }
}

/**
 * Android 16 Material 3 Expressive wavy progress strip (Boards 057, 061, 154):
 * - `amplitude = 2dp`, `wavelength = 20dp`, `3dp` stroke, primary `slotIonBlue` active wave,
 *   muted `ringTrack` remaining track, and trailing endpoint dot
 * - Automatically renders a crisp straight linear progress strip on Android 10–15 or under
 *   `LocalReducedMotion` (zero animation waste).
 */
@Composable
fun PocketIonWavyProgressStrip(
    progress: Float,
    modifier: Modifier = Modifier,
    activeColor: Color = LocalPocketIonStyle.current.colors.slotIonBlue,
    trackColor: Color = LocalPocketIonStyle.current.colors.tonalButtonBackground,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val profile = style.profile
    val reducedMotion = style.reducedMotion
    val clampedTarget = progress.coerceIn(0f, 1f)

    val animatedProgress by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = AntigravityMotion.Loading.segmentFillSpec(reducedMotion),
        label = "wavyProgressFraction",
    )

    val useWave = profile.usesWavyProgressIndicator && !reducedMotion
    val wavePhase = if (useWave && animated) {
        val transition = rememberInfiniteTransition(label = "pocketIonWavyStrip")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = AntigravityMotion.Loading.ringRotateSpec(),
            label = "pocketIonWavyStripPhase",
        )
        phase
    } else {
        0f
    }

    val amplitude = style.metrics.wavyProgressAmplitude
    val wavelength = style.metrics.wavyProgressWavelength

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(style.spacing.s10),
    ) {
        val strokePx = 3.dp.toPx()
        val midY = size.height / 2f
        val endX = (size.width - strokePx).coerceAtLeast(strokePx)
        val activeEndX = (endX * animatedProgress).coerceIn(0f, endX)
        val gapPx = 6.dp.toPx()

        if (activeEndX > 0f) {
            if (useWave) {
                val ampPx = amplitude.toPx()
                val wlPx = wavelength.toPx().coerceAtLeast(8f)
                val path = Path()
                val stepPx = 2.dp.toPx().coerceAtLeast(2f)
                var x = 0f
                var first = true
                while (x <= activeEndX) {
                    val y = midY + ampPx * sin((2.0 * PI * x / wlPx) - wavePhase).toFloat()
                    if (first) {
                        path.moveTo(x, y)
                        first = false
                    } else {
                        path.lineTo(x, y)
                    }
                    x += stepPx
                }
                val finalY = midY + ampPx * sin((2.0 * PI * activeEndX / wlPx) - wavePhase).toFloat()
                path.lineTo(activeEndX, finalY)
                drawPath(
                    path = path,
                    color = activeColor,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            } else {
                drawLine(
                    color = activeColor,
                    start = Offset(0f, midY),
                    end = Offset(activeEndX, midY),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
        }

        val trackStartX = if (activeEndX > 0f) activeEndX + gapPx else 0f
        if (trackStartX < endX) {
            drawLine(
                color = trackColor,
                start = Offset(trackStartX, midY),
                end = Offset(endX, midY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = activeColor,
                radius = 2.dp.toPx(),
                center = Offset(endX, midY),
            )
        }
    }
}

/**
 * Streaming text caret (`7×14dp`, `1000ms` steps(2) blink, stays solid under Reduce Motion, Board 154).
 */
@Composable
fun PocketIonStreamingCaret(
    modifier: Modifier = Modifier,
    color: Color = LocalPocketIonStyle.current.colors.inkReading,
    animated: Boolean = true,
) {
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val visible = if (animated && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "pocketIonStreamingCaret")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = AntigravityMotion.Loading.ringRotateSpec(),
            label = "pocketIonStreamingCaretPhase",
        )
        phase < 0.5f
    } else {
        true
    }

    Box(
        modifier = modifier
            .width(7.dp)
            .height(14.dp)
            .graphicsLayer { alpha = if (visible) 1f else 0f }
            .background(color),
    )
}

/**
 * Semantic tone for [PocketIonStatusBanner] (Boards 065 & 116).
 */
enum class PocketIonBannerTone {
    /** Reconnecting / syncing with brand ring spinner on tonal elevated surface. */
    SYNCING,

    /** Offline host banner with brand ring spinner + Retry action (Board 065). */
    OFFLINE,

    /** Fallback / informational inline notice (Board 116 FALLBACK). */
    INFO,

    /** Stale / warning notice with 10% amber tint + amber warning icon (Board 116 STALE). */
    WARNING,

    /** Error / auth-rejected notice with coral tint + error icon. */
    ERROR,
}

/**
 * Centralized inline status / offline / syncing / stale / fallback / error banner (Boards 065 & 116):
 * - `radii.card` corners, single-source padding, leading brand ring spinner or semantic icon
 * - Primary message + optional subtitle, optional trailing `"Retry"` pill CTA (`S 40` / compact).
 */
@Composable
fun PocketIonStatusBanner(
    title: String,
    tone: PocketIonBannerTone,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionText: String? = null,
    actionTestTag: String? = null,
    onActionClick: (() -> Unit)? = null,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    val bgColor = when (tone) {
        PocketIonBannerTone.SYNCING,
        PocketIonBannerTone.INFO -> colors.surfaceElevated
        PocketIonBannerTone.OFFLINE -> colors.surfacePopover
        PocketIonBannerTone.WARNING -> colors.slotAmber.copy(alpha = if (colors.isDark) 0.12f else 0.10f)
        PocketIonBannerTone.ERROR -> colors.surfaceErrorCardTint
    }
    val borderColor = when (tone) {
        PocketIonBannerTone.WARNING -> colors.slotAmber.copy(alpha = 0.28f)
        PocketIonBannerTone.ERROR -> colors.borderErrorCard
        else -> colors.cardBorder
    }
    val titleColor = when (tone) {
        PocketIonBannerTone.WARNING -> colors.slotAmberText
        PocketIonBannerTone.ERROR -> colors.slotCoralText
        else -> colors.inkReading
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = bgColor,
        border = BorderStroke(style.metrics.dividerThickness, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.s16,
                    end = if (actionText != null) spacing.s10 else spacing.s16,
                    top = spacing.s12,
                    bottom = spacing.s12,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            when (tone) {
                PocketIonBannerTone.SYNCING,
                PocketIonBannerTone.OFFLINE -> {
                    PocketIonBrandRingSpinner(
                        size = UeSpec.Ring.INLINE.dp,
                        animated = animated,
                    )
                }

                PocketIonBannerTone.INFO -> {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.badge),
                    )
                }

                PocketIonBannerTone.WARNING -> {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = colors.slotAmber,
                        modifier = Modifier.size(style.iconSizes.badge),
                    )
                }

                PocketIonBannerTone.ERROR -> {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = colors.slotCoral,
                        modifier = Modifier.size(style.iconSizes.badge),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = title,
                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = style.typography.secondary,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!actionText.isNullOrBlank() && onActionClick != null) {
                val actionModifier = if (actionTestTag != null) {
                    Modifier.testTag(actionTestTag)
                } else {
                    Modifier
                }
                if (tone == PocketIonBannerTone.OFFLINE) {
                    PocketIonTextActionButton(
                        text = actionText,
                        onClick = onActionClick,
                        modifier = actionModifier,
                    )
                } else {
                    PocketIonSecondaryButton(
                        text = actionText,
                        onClick = onActionClick,
                        modifier = actionModifier,
                        size = PocketIonButtonSize.SMALL_40,
                    )
                }
            }
        }
    }
}
