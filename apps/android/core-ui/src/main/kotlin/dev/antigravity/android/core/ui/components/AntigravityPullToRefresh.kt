package dev.antigravity.android.core.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AndroidDesignLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr

/**
 * Pure geometry and motion helpers for [AntigravityPullToRefreshIndicator],
 * mirroring iOS `AntigravityPullToRefreshMetrics`.
 */
object AntigravityPullToRefreshMetrics {
    const val MaxDistanceFraction: Float = 1.35f

    fun indicatorAlpha(distanceFraction: Float, isRefreshing: Boolean): Float {
        if (isRefreshing) return 1f
        return ((distanceFraction - 0.08f) / 0.34f).coerceIn(0f, 1f)
    }

    fun indicatorScale(
        distanceFraction: Float,
        isRefreshing: Boolean,
        isExpressive: Boolean,
    ): Float {
        if (isRefreshing) return 1f
        val clamped = distanceFraction.coerceIn(0f, MaxDistanceFraction)
        return if (clamped < 1f) {
            0.72f + 0.28f * clamped
        } else {
            val overPull = ((clamped - 1f) / 0.35f).coerceIn(0f, 1f)
            val peakBoost = if (isExpressive) 0.09f else 0.04f
            1f + peakBoost * overPull
        }
    }

    fun pullArcSweepDegrees(distanceFraction: Float): Float {
        val clamped = distanceFraction.coerceIn(0f, 1f)
        return 36f + 244f * clamped
    }

    fun pullStartAngleDegrees(distanceFraction: Float): Float {
        val clamped = distanceFraction.coerceIn(0f, MaxDistanceFraction)
        return -90f + clamped * 210f
    }
}

/**
 * Version-adaptive Android pull-to-refresh indicator aligned with Board 154 (unified brand ring,
 * scrubbed by pull distance) and `v2-ds-standard` M3 Expressive springs:
 * - **Android 16+ (API 36+ · Material 3 Expressive)**: Expressive spring physics with subtle
 *   threshold bounce, soft squircle-to-circle container morphing, tinted tonal container, and
 *   Board 154 breathing-sweep rotating brand ring.
 * - **Android 12–15 (API 31–35 · Material 3 / Material You)**: Circular M3 tonal surface,
 *   crisp hairline border, standard spring settling, and smooth brand ring.
 * - **Android 10–11 (API 29–30 · Material 2 Fallback)**: Elevated circular container with crisp
 *   border, zero blur, and non-oscillating motion.
 * - **Reduce Motion**: Stops rotation and pulses opacity cleanly without bounce.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntigravityPullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    threshold: Dp = PullToRefreshDefaults.PositionalThreshold,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val profile = style.profile
    val spacing = style.spacing
    val metrics = style.metrics
    val radii = style.radii
    val reducedMotion = style.reducedMotion
    val view = LocalView.current
    val density = LocalDensity.current

    val rawFraction = state.distanceFraction
    val isVisible = isRefreshing || rawFraction > 0.02f
    if (!isVisible) return

    val isExpressive = profile.designLanguage == AndroidDesignLanguage.ANDROID_16_EXPRESSIVE
    val isThresholdReached = isRefreshing || rawFraction >= 1f
    val allowMotion = animated && !reducedMotion

    var hasFiredThresholdHaptic by remember { mutableStateOf(false) }
    LaunchedEffect(rawFraction >= 1f, isRefreshing, rawFraction <= 0.05f) {
        if (!isRefreshing && rawFraction >= 1f && !hasFiredThresholdHaptic) {
            hasFiredThresholdHaptic = true
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else if (!isRefreshing && rawFraction <= 0.05f) {
            hasFiredThresholdHaptic = false
        }
    }

    val containerSize = when (profile.designLanguage) {
        AndroidDesignLanguage.ANDROID_16_EXPRESSIVE -> metrics.glassCircleButtonSize
        AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU -> metrics.androidIconBoxSize + spacing.s2
        AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> metrics.androidIconBoxSize
    }

    val targetScale = if (reducedMotion) {
        1f
    } else {
        AntigravityPullToRefreshMetrics.indicatorScale(
            distanceFraction = rawFraction,
            isRefreshing = isRefreshing,
            isExpressive = isExpressive,
        )
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = reducedMotion),
        label = "pullRefreshScale",
    )

    val cornerRadius by animateDpAsState(
        targetValue = when {
            isExpressive && !reducedMotion && !isRefreshing && rawFraction < 1f -> radii.lg16
            else -> containerSize / 2
        },
        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = reducedMotion),
        label = "pullRefreshCornerRadius",
    )
    val shape = if (isExpressive) RoundedCornerShape(cornerRadius) else CircleShape

    val baseContainerColor = colors.surfacePopover
    val targetContainerColor = if (isExpressive && isThresholdReached) {
        colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.16f else 0.12f)
            .compositeOver(baseContainerColor)
    } else {
        baseContainerColor
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "pullRefreshContainerColor",
    )

    val borderColor by animateColorAsState(
        targetValue = if (isThresholdReached) {
            colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.42f else 0.34f)
        } else {
            colors.cardBorder
        },
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "pullRefreshBorderColor",
    )

    val arcColor by animateColorAsState(
        targetValue = if (isThresholdReached) colors.brandRingStroke else colors.inkSecondary,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "pullRefreshArcColor",
    )

    val shadowElevation = when (profile.designLanguage) {
        AndroidDesignLanguage.ANDROID_16_EXPRESSIVE -> spacing.s4
        AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU -> spacing.s2
        AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> spacing.s4
    }

    val effectiveAlpha = AntigravityPullToRefreshMetrics.indicatorAlpha(rawFraction, isRefreshing)
    val thresholdPx = with(density) { threshold.toPx() }
    val sizePx = with(density) { containerSize.toPx() }
    val topMarginPx = with(density) { spacing.s12.toPx() }
    val effectiveFraction = if (isRefreshing) 1f else rawFraction.coerceIn(0f, 1.25f)
    val translationYPx = (effectiveFraction * thresholdPx - sizePx * 0.5f).coerceAtLeast(topMarginPx * effectiveFraction)

    val description = if (isRefreshing) {
        tr("Refreshing", "正在刷新")
    } else {
        tr("Pull to refresh", "下拉刷新")
    }

    Surface(
        modifier = modifier
            .graphicsLayer {
                translationY = translationYPx
                scaleX = animatedScale
                scaleY = animatedScale
                alpha = effectiveAlpha
            }
            .size(containerSize)
            .semantics { contentDescription = description },
        shape = shape,
        color = containerColor,
        border = BorderStroke(metrics.dividerThickness, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = shadowElevation,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isRefreshing) {
                ExpressiveRefreshingArc(
                    arcColor = colors.brandRingStroke,
                    trackColor = colors.brandRingTrack,
                    animated = allowMotion,
                    reducedMotion = reducedMotion,
                )
            } else {
                val sweep = AntigravityPullToRefreshMetrics.pullArcSweepDegrees(rawFraction)
                val startAngle = AntigravityPullToRefreshMetrics.pullStartAngleDegrees(rawFraction)
                val ringSize = style.iconSizes.toolbar
                val ringStroke = style.iconSizes.strokeWidth
                Canvas(modifier = Modifier.size(ringSize)) {
                    val strokeWidth = ringStroke.toPx()
                    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    drawCircle(color = colors.brandRingTrack, style = stroke)
                    drawArc(
                        color = arcColor,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        style = stroke,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveRefreshingArc(
    arcColor: Color,
    trackColor: Color,
    animated: Boolean,
    reducedMotion: Boolean,
) {
    val style = LocalPocketIonStyle.current
    val ringSize = style.iconSizes.toolbar
    val ringStroke = style.iconSizes.strokeWidth

    if (animated) {
        val transition = rememberInfiniteTransition(label = "antigravityPullRefreshSpin")
        val rotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = AntigravityMotion.Loading.ringRotateSpec(),
            label = "pullRefreshRotation",
        )
        val arcFraction by transition.animateFloat(
            initialValue = AntigravityMotion.Loading.RING_ARC_MIN_FRACTION,
            targetValue = AntigravityMotion.Loading.RING_ARC_MAX_FRACTION,
            animationSpec = AntigravityMotion.Loading.ringArcBreatheSpec(),
            label = "pullRefreshSweepBreath",
        )

        Canvas(modifier = Modifier.size(ringSize)) {
            val strokeWidth = ringStroke.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            val sweep = (arcFraction * 360f).coerceIn(30f, 240f)
            drawCircle(color = trackColor, style = stroke)
            drawArc(
                color = arcColor,
                startAngle = rotation - 90f,
                sweepAngle = sweep,
                useCenter = false,
                style = stroke,
            )
        }
    } else {
        val pulseAlpha = if (reducedMotion) {
            val transition = rememberInfiniteTransition(label = "antigravityPullRefreshPulse")
            val value by transition.animateFloat(
                initialValue = AntigravityMotion.Loading.SEGMENT_PULSE_MIN_ALPHA,
                targetValue = AntigravityMotion.Loading.SEGMENT_PULSE_MAX_ALPHA,
                animationSpec = AntigravityMotion.Loading.activeSegmentPulseSpec(),
                label = "pullRefreshPulseAlpha",
            )
            value
        } else {
            1f
        }
        Canvas(modifier = Modifier.size(ringSize)) {
            val strokeWidth = ringStroke.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            drawCircle(color = trackColor, style = stroke)
            drawArc(
                color = arcColor.copy(alpha = pulseAlpha),
                startAngle = -90f,
                sweepAngle = 210f,
                useCenter = false,
                style = stroke,
            )
        }
    }
}
