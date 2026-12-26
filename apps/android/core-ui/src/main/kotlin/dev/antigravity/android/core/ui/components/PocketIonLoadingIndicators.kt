package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tan

/**
 * Unified PocketIon v2 Brand Ring Spinner (Board 002 & Board 154):
 * - Rotating open ring (`1000ms` linear) with breathing arc length (`5/60 → 24/60 → 5/60` over `1400ms`)
 * - Built-in anti-flash guard when [respectShowDelay] is true: waits [AntigravityMotion.Loading.SHOW_DELAY_MS]
 *   before fading in (`150ms`), and holds visible for at least [AntigravityMotion.Loading.MIN_VISIBLE_MS]
 * - Under `LocalReducedMotion`, stops rotating and gently pulses opacity.
 */
@Composable
fun PocketIonBrandRingSpinner(
    modifier: Modifier = Modifier,
    isLoading: Boolean = true,
    size: Dp = LocalPocketIonStyle.current.metrics.progressRingInlineSize,
    strokeWidth: Dp = LocalPocketIonStyle.current.metrics.progressRingStrokeWidth,
    tint: Color = LocalPocketIonStyle.current.colors.brandRingStroke,
    trackColor: Color = LocalPocketIonStyle.current.colors.brandRingTrack,
    respectShowDelay: Boolean = false,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val reducedMotion = style.reducedMotion

    val isShown = rememberRingShown(isLoading, respectShowDelay)

    val visibilityAlpha by animateFloatAsState(
        targetValue = if (isShown) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else AntigravityMotion.Loading.SHOW_FADE_IN_MS,
            easing = AntigravityMotion.EaseOutEasing,
        ),
        label = "brandRingVisibilityAlpha",
    )

    if (!isShown && visibilityAlpha <= 0.01f) return

    val allowMotion = animated && !reducedMotion
    val startAngle: Float
    val sweepAngle: Float
    val pulseAlpha: Float

    if (allowMotion) {
        val transition = rememberInfiniteTransition(label = "pocketIonBrandRing")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = AntigravityMotion.Loading.ringRotateSpec(),
            label = "pocketIonBrandRingRotate",
        )
        val arcFraction by transition.animateFloat(
            initialValue = AntigravityMotion.Loading.RING_ARC_MIN_FRACTION,
            targetValue = AntigravityMotion.Loading.RING_ARC_MAX_FRACTION,
            animationSpec = AntigravityMotion.Loading.ringArcBreatheSpec(),
            label = "pocketIonBrandRingArc",
        )
        startAngle = angle - 90f
        sweepAngle = (arcFraction * 360f).coerceIn(30f, 220f)
        pulseAlpha = 1f
    } else if (animated && reducedMotion) {
        val transition = rememberInfiniteTransition(label = "pocketIonBrandRingReduced")
        val pulse by transition.animateFloat(
            initialValue = AntigravityMotion.Loading.SEGMENT_PULSE_MIN_ALPHA,
            targetValue = AntigravityMotion.Loading.SEGMENT_PULSE_MAX_ALPHA,
            animationSpec = AntigravityMotion.Loading.activeSegmentPulseSpec(),
            label = "pocketIonBrandRingPulse",
        )
        startAngle = -90f
        sweepAngle = 144f
        pulseAlpha = pulse
    } else {
        startAngle = -90f
        sweepAngle = 144f
        pulseAlpha = 1f
    }

    Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer { alpha = visibilityAlpha },
    ) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        drawCircle(
            color = trackColor,
            radius = (this.size.minDimension - strokePx) / 2f,
            style = Stroke(width = strokePx),
        )
        drawArc(
            color = tint.copy(alpha = tint.alpha * pulseAlpha),
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(this.size.width - strokePx, this.size.height - strokePx),
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}

/** Whether a ring shows: nothing in the first 300 ms, and once it is there it stays for at least 500 ms (Board 154). */
@Composable
internal fun rememberRingShown(isLoading: Boolean, respectShowDelay: Boolean = true): Boolean {
    var isShown by remember { mutableStateOf(isLoading && !respectShowDelay) }
    var shownSinceMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isLoading, respectShowDelay) {
        if (!respectShowDelay) {
            isShown = isLoading
            return@LaunchedEffect
        }
        if (isLoading) {
            if (!isShown) {
                delay(AntigravityMotion.Loading.SHOW_DELAY_MS.toLong())
                shownSinceMs = System.currentTimeMillis()
                isShown = true
            }
        } else if (isShown) {
            val elapsed = System.currentTimeMillis() - shownSinceMs
            val remaining = AntigravityMotion.Loading.MIN_VISIBLE_MS.toLong() - elapsed
            if (remaining > 0L) {
                delay(remaining)
            }
            isShown = false
        }
    }
    return isShown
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

/**
 * Board 154 Skeleton shimmer modifier: sweeps a `+6%` highlight band left → right at `24°` over
 * `1200ms` linear; falls back to a static `+4%` tint when `LocalReducedMotion` is enabled.
 */
fun Modifier.pocketIonShimmer(
    enabled: Boolean = true,
): Modifier = composed {
    if (!enabled) return@composed this
    val style = LocalPocketIonStyle.current
    val isDark = style.colors.isDark
    val reducedMotion = style.reducedMotion
    val highlightBase = if (isDark) Color.White else style.colors.inkReading

    if (reducedMotion) {
        this.drawWithContent {
            drawContent()
            drawRect(color = highlightBase.copy(alpha = AntigravityMotion.Loading.SHIMMER_REDUCED_STATIC_ALPHA))
        }
    } else {
        val transition = rememberInfiniteTransition(label = "pocketIonSkeletonShimmer")
        val progress by transition.animateFloat(
            initialValue = -0.5f,
            targetValue = 1.5f,
            animationSpec = AntigravityMotion.Loading.shimmerSpec(),
            label = "pocketIonSkeletonShimmerProgress",
        )
        val tanAngle = remember { tan(AntigravityMotion.Loading.SHIMMER_BAND_ANGLE_DEGREES * PI / 180.0).toFloat() }
        val peakAlpha = AntigravityMotion.Loading.SHIMMER_HIGHLIGHT_ALPHA

        this.drawWithContent {
            drawContent()
            val bandWidth = (size.width * 0.45f).coerceAtLeast(48f)
            val centerX = progress * size.width
            val yOffset = bandWidth * tanAngle
            val brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    highlightBase.copy(alpha = peakAlpha),
                    Color.Transparent,
                ),
                start = Offset(centerX - bandWidth / 2f, 0f),
                end = Offset(centerX + bandWidth / 2f, yOffset),
            )
            drawRect(brush = brush)
        }
    }
}

/**
 * Single shimmering skeleton placeholder block (Board 154 & Board 116).
 */
@Composable
fun PocketIonSkeletonBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LocalPocketIonStyle.current.radii.sm8,
    baseColor: Color = LocalPocketIonStyle.current.colors.surfaceWell,
    animated: Boolean = true,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(baseColor)
            .pocketIonShimmer(enabled = animated),
    )
}

/**
 * Reusable shimmering list skeleton card (Board 116 LOADING card & Board 154 List skeleton).
 */
@Composable
fun PocketIonSkeletonListCard(
    modifier: Modifier = Modifier,
    headerLabel: String? = null,
    rowCount: Int = 3,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.s10),
            verticalArrangement = Arrangement.spacedBy(spacing.s4),
        ) {
            if (!headerLabel.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s14, vertical = spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    PocketIonBrandRingSpinner(
                        size = style.iconSizes.inline,
                        animated = animated,
                    )
                    Text(
                        text = headerLabel,
                        style = style.typography.secondary,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            for (index in 0 until rowCount.coerceAtLeast(1)) {
                val primaryFraction = when (index % 3) {
                    0 -> 0.70f
                    1 -> 0.55f
                    else -> 0.64f
                }
                val secondaryFraction = when (index % 3) {
                    0 -> 0.45f
                    1 -> 0.30f
                    else -> 0.38f
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(spacing.streamCardMinHeight)
                        .padding(horizontal = spacing.s14),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                ) {
                    PocketIonSkeletonBox(
                        modifier = Modifier.size(
                            width = style.metrics.iconBadgeWidth,
                            height = style.metrics.iconBadgeHeight,
                        ),
                        cornerRadius = style.radii.iconCapsule,
                        animated = animated,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(spacing.s6),
                    ) {
                        PocketIonSkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth(primaryFraction)
                                .height(spacing.s10),
                            cornerRadius = style.radii.xs4,
                            animated = animated,
                        )
                        PocketIonSkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth(secondaryFraction)
                                .height(spacing.s8),
                            cornerRadius = style.radii.xs4,
                            animated = animated,
                        )
                    }
                }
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
                        size = style.metrics.progressRingInlineSize,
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

/**
 * Centered full-width Empty / Auth-Rejected (401/403) / Error State Card (Board 116):
 * - Solid elevated card (`radii.card` corners, `1dp` hairline rim)
 * - Centered `40×40dp r12` tinted [PocketIonLeadingIconBox], if there is an [icon]
 * - Centered semibold title + secondary description + optional monochrome primary CTA pill.
 *
 * [isPlain] is how a sheet shows it (`v2-ds-sheets`): the same words and button, straight on the sheet, without card and icon.
 */
@Composable
fun PocketIonStateCard(
    title: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    iconSlot: PocketIonAccentSlot = PocketIonAccentSlot.NEUTRAL,
    actionText: String? = null,
    actionIcon: ImageVector? = null,
    onActionClick: (() -> Unit)? = null,
    isPlain: Boolean = false,
    actionTestTag: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val actionModifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier

    if (isPlain) {
        PlainStateMessage(title, modifier, subtitle, actionText, actionModifier, onActionClick)
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s20),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            if (icon != null) {
                PocketIonLeadingIconBox(
                    icon = icon,
                    slot = iconSlot,
                )
            }
            Text(
                text = title,
                style = style.typography.bodyEmphasis,
                color = colors.inkReading,
                textAlign = TextAlign.Center,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            if (!actionText.isNullOrBlank() && onActionClick != null) {
                PocketIonPrimaryButton(
                    text = actionText,
                    onClick = onActionClick,
                    size = PocketIonButtonSize.SMALL_40,
                    leadingIcon = actionIcon,
                    modifier = Modifier.padding(top = spacing.s4).then(actionModifier),
                )
            }
        }
    }
}

private const val BONE_DARK = 0.10f
private const val BONE_LIGHT = 0.08f

/** The grey of a bar that stands for text, seen on a row and on the sheet itself. */
@Composable
internal fun boneColor(): Color {
    val colors = LocalPocketIonStyle.current.colors
    return colors.inkReading.copy(alpha = if (colors.isDark) BONE_DARK else BONE_LIGHT)
}

private data class BoneRow(val title: Float, val second: Float)

private val TwoLineBones = listOf(BoneRow(0.62f, 0.38f), BoneRow(0.48f, 0.52f), BoneRow(0.70f, 0.30f))
private val OneLineBones = listOf(0.24f, 0.46f, 0.58f, 0.40f, 0.66f)

/**
 * One grey row while a list loads, exactly as high as the [PocketIonListRow] that takes its place: 72, or 56 with one line.
 * It draws no box of its own.
 *
 * @param index which row it is, so that not all bars are equally long.
 */
@Composable
fun PocketIonSkeletonRow(
    modifier: Modifier = Modifier,
    showsIcon: Boolean = true,
    showsSecondLine: Boolean = true,
    index: Int = 0,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val bone = boneColor()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(if (showsSecondLine) spacing.androidRowTwoLineHeight else spacing.androidRowSingleLineHeight)
            .padding(horizontal = spacing.androidRowLeadingInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
    ) {
        if (showsIcon) {
            PocketIonSkeletonBox(
                modifier = Modifier.size(style.metrics.androidIconBoxSize),
                cornerRadius = style.radii.androidIconBox,
                baseColor = bone,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s10)) {
            val widths = TwoLineBones[index % TwoLineBones.size]
            PocketIonSkeletonBox(
                modifier = Modifier
                    .fillMaxWidth(if (showsSecondLine) widths.title else OneLineBones[index % OneLineBones.size])
                    .height(spacing.s12),
                cornerRadius = spacing.s12 / 2,
                baseColor = bone,
            )
            if (showsSecondLine) {
                PocketIonSkeletonBox(
                    modifier = Modifier.fillMaxWidth(widths.second).height(spacing.s10),
                    cornerRadius = spacing.s10 / 2,
                    baseColor = bone,
                )
            }
        }
    }
}
