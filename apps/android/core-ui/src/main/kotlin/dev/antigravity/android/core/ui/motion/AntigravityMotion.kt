package dev.antigravity.android.core.ui.motion

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import kotlin.math.PI

/**
 * Reactive [CompositionLocal] reporting whether the user has disabled system animations
 * (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`) or explicitly enabled Reduce Motion.
 *
 * Every motion helper in [AntigravityMotion] honors this flag per Boards 153–160.
 */
val LocalReducedMotion = compositionLocalOf { false }

/** Whether the phone has its animations switched off (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`). */
fun prefersReducedMotion(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
} catch (_: Throwable) {
    false
}

/**
 * Safely reads the system Animator Duration Scale so previews, Robolectric, and real Android
 * devices all resolve Reduce Motion without exceptions.
 */
@Composable
fun rememberPrefersReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { prefersReducedMotion(context) }
}

/**
 * Semantic, physics-driven Jetpack Compose motion tokens implementing PocketIon v2 Motion
 * Boards 153–160 across Material 3 Expressive (Android 16+), Material 3 Standard (Android 12–15),
 * and Material 2 fallback (Android 10–11), with full Reduce Motion support.
 */
object AntigravityMotion {

    // -------------------------------------------------------------------------
    // Standard Material 3 & PocketIon v2 Easing Curves
    // -------------------------------------------------------------------------

    /** Material 3 Emphasized easing — shared-axis transitions & primary spatial moves. */
    val EmphasizedEasing: Easing = CubicBezierEasing(0.20f, 0.00f, 0.00f, 1.00f)

    /** Material 3 Emphasized Decelerate — entering sheets, drawers & overlays (Boards 153, 155). */
    val EmphasizedDecelerateEasing: Easing = CubicBezierEasing(0.05f, 0.70f, 0.10f, 1.00f)

    /** Material 3 Emphasized Accelerate — exiting sheets & overlays (Board 153). */
    val EmphasizedAccelerateEasing: Easing = CubicBezierEasing(0.30f, 0.00f, 0.80f, 0.15f)

    /** Standard Ease-Out for opacity fades, row rises & progress fills. */
    val EaseOutEasing: Easing = CubicBezierEasing(0.00f, 0.00f, 0.20f, 1.00f)

    /** Standard Ease-In for dismiss / cancel fades. */
    val EaseInEasing: Easing = CubicBezierEasing(0.40f, 0.00f, 1.00f, 1.00f)

    /** Standard Ease-In-Out for chevrons, pulses & symmetric transitions. */
    val EaseInOutEasing: Easing = FastOutSlowInEasing

    /** Brand ring arc-breathe curve (`cubic-bezier(.45, 0, .25, 1)`, Board 154). */
    val RingBreatheEasing: Easing = CubicBezierEasing(0.45f, 0.00f, 0.25f, 1.00f)

    /**
     * Official Android Material 3 Expressive spring tokens (`v2-ds-standard` · MOTION · ANDROID springs).
     *
     * When Android "Remove animations" (`reducedMotion == true`) is enabled, every spring resolves to
     * [snap] (instant state change) per `v2-ds-standard`.
     */
    object Springs {
        const val SPATIAL_DAMPING: Float = 0.9f
        const val EFFECTS_DAMPING: Float = 1.0f

        const val FAST_SPATIAL_STIFFNESS: Float = 1400f
        const val DEFAULT_SPATIAL_STIFFNESS: Float = 700f
        const val SLOW_SPATIAL_STIFFNESS: Float = 300f

        const val FAST_EFFECTS_STIFFNESS: Float = 3800f
        const val DEFAULT_EFFECTS_STIFFNESS: Float = 1600f
        const val SLOW_EFFECTS_STIFFNESS: Float = 800f

        fun <T> fastSpatial(
            reducedMotion: Boolean = false,
            visibilityThreshold: T? = null,
        ): FiniteAnimationSpec<T> =
            if (reducedMotion) snap() else spring(dampingRatio = SPATIAL_DAMPING, stiffness = FAST_SPATIAL_STIFFNESS, visibilityThreshold = visibilityThreshold)

        fun <T> defaultSpatial(
            reducedMotion: Boolean = false,
            visibilityThreshold: T? = null,
        ): FiniteAnimationSpec<T> =
            if (reducedMotion) snap() else spring(dampingRatio = SPATIAL_DAMPING, stiffness = DEFAULT_SPATIAL_STIFFNESS, visibilityThreshold = visibilityThreshold)

        fun <T> slowSpatial(
            reducedMotion: Boolean = false,
            visibilityThreshold: T? = null,
        ): FiniteAnimationSpec<T> =
            if (reducedMotion) snap() else spring(dampingRatio = SPATIAL_DAMPING, stiffness = SLOW_SPATIAL_STIFFNESS, visibilityThreshold = visibilityThreshold)

        fun <T> fastEffects(
            reducedMotion: Boolean = false,
            visibilityThreshold: T? = null,
        ): FiniteAnimationSpec<T> =
            if (reducedMotion) snap() else spring(dampingRatio = EFFECTS_DAMPING, stiffness = FAST_EFFECTS_STIFFNESS, visibilityThreshold = visibilityThreshold)

        fun <T> defaultEffects(
            reducedMotion: Boolean = false,
            visibilityThreshold: T? = null,
        ): FiniteAnimationSpec<T> =
            if (reducedMotion) snap() else spring(dampingRatio = EFFECTS_DAMPING, stiffness = DEFAULT_EFFECTS_STIFFNESS, visibilityThreshold = visibilityThreshold)

        fun <T> slowEffects(
            reducedMotion: Boolean = false,
            visibilityThreshold: T? = null,
        ): FiniteAnimationSpec<T> =
            if (reducedMotion) snap() else spring(dampingRatio = EFFECTS_DAMPING, stiffness = SLOW_EFFECTS_STIFFNESS, visibilityThreshold = visibilityThreshold)
    }

    /**
     * Converts a cross-platform `(responseSeconds, dampingFraction)` spring specification into
     * a Compose [SpringSpec] using $\text{stiffness} = (2\pi / \text{response})^2$.
     */
    fun <T> responsiveSpring(
        responseSeconds: Float,
        dampingFraction: Float,
        visibilityThreshold: T? = null,
    ): SpringSpec<T> {
        val omega = (2.0 * PI / responseSeconds.coerceAtLeast(0.05f)).toFloat()
        return spring(
            dampingRatio = dampingFraction.coerceAtLeast(0.2f),
            stiffness = omega * omega,
            visibilityThreshold = visibilityThreshold,
        )
    }

    // -------------------------------------------------------------------------
    // Preserved Core Motion APIs (Backward Compatible)
    // -------------------------------------------------------------------------

    fun drawerOpenSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.84f, stiffness = 360f)
        } else {
            spring(dampingRatio = 0.92f, stiffness = 400f)
        }

    fun drawerCloseSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.90f, stiffness = 440f)
        } else {
            spring(dampingRatio = 0.95f, stiffness = 460f)
        }

    fun drawerSettleSpring(
        profile: AntigravityDesignProfile,
        isClosing: Boolean = false,
    ): SpringSpec<Float> =
        if (isClosing) {
            if (profile.usesExpressiveMotion) {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f)
            }
        } else if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.85f, stiffness = 390f)
        } else {
            spring(dampingRatio = 0.93f, stiffness = 420f)
        }

    fun selectionPillSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.78f, stiffness = 480f)
        } else {
            spring(dampingRatio = 0.90f, stiffness = 500f)
        }

    fun pressScaleSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium)
        } else {
            spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessHigh)
        }

    fun routeTransition(
        profile: AntigravityDesignProfile,
        reducedMotion: Boolean = false,
    ): ContentTransform {
        if (reducedMotion) {
            return fadeIn(animationSpec = tween(durationMillis = Navigation.REDUCED_MOTION_FADE_MS)) togetherWith
                fadeOut(animationSpec = tween(durationMillis = Navigation.REDUCED_MOTION_FADE_MS))
        }
        val enterDuration = if (profile.usesExpressiveMotion) 240 else 200
        val exitDuration = if (profile.usesExpressiveMotion) 180 else 150
        return (fadeIn(animationSpec = tween(durationMillis = enterDuration, easing = EmphasizedDecelerateEasing)) +
            scaleIn(
                initialScale = if (profile.usesExpressiveMotion) 0.985f else 0.992f,
                animationSpec = tween(durationMillis = enterDuration, easing = EmphasizedDecelerateEasing),
            )) togetherWith fadeOut(animationSpec = tween(durationMillis = exitDuration, easing = EmphasizedAccelerateEasing))
    }

    // -------------------------------------------------------------------------
    // Motion 01 · Board 153: Sheets & Popovers
    // -------------------------------------------------------------------------
    object Sheet {
        const val ANDROID_ENTER_MS: Int = 300
        const val ANDROID_DISMISS_MS: Int = 200
        const val SCRIM_FADE_MS: Int = 250
        const val ROW_ENTER_MS: Int = 200
        const val ROW_STAGGER_STEP_MS: Int = 30
        const val ROW_STAGGER_MAX_COUNT: Int = 5
        val RowRiseDistance: Dp = 8.dp
        const val SCRIM_DARK_ALPHA: Float = 0.35f
        const val SCRIM_LIGHT_ALPHA: Float = 0.18f
        const val POPOVER_INITIAL_SCALE: Float = 0.92f
        const val PREDICTIVE_BACK_MIN_SCALE: Float = 0.90f
        const val DISMISS_VELOCITY_DP_PER_SEC: Float = 600f
        const val DISMISS_FRACTION_THRESHOLD: Float = 0.40f
        const val REDUCED_MOTION_FADE_MS: Int = 150

        fun scrimAlpha(isDark: Boolean): Float = if (isDark) SCRIM_DARK_ALPHA else SCRIM_LIGHT_ALPHA

        fun rowStaggerDelayMs(index: Int): Int =
            index.coerceIn(0, ROW_STAGGER_MAX_COUNT - 1) * ROW_STAGGER_STEP_MS

        fun enterSpec(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<Float> = when {
            reducedMotion -> tween(durationMillis = REDUCED_MOTION_FADE_MS, easing = EaseOutEasing)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.38f, dampingFraction = 0.86f)
            else -> tween(durationMillis = ANDROID_ENTER_MS, easing = EmphasizedDecelerateEasing)
        }

        fun androidEnterTween(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(
                durationMillis = if (reducedMotion) REDUCED_MOTION_FADE_MS else ANDROID_ENTER_MS,
                easing = if (reducedMotion) EaseOutEasing else EmphasizedDecelerateEasing,
            )

        fun dismissSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(
                durationMillis = if (reducedMotion) REDUCED_MOTION_FADE_MS else ANDROID_DISMISS_MS,
                easing = if (reducedMotion) EaseOutEasing else EmphasizedAccelerateEasing,
            )

        fun scrimSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(
                durationMillis = if (reducedMotion) REDUCED_MOTION_FADE_MS else SCRIM_FADE_MS,
                easing = EaseOutEasing,
            )

        fun popoverSpring(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<Float> = when {
            reducedMotion -> tween(durationMillis = REDUCED_MOTION_FADE_MS, easing = EaseOutEasing)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.82f)
            else -> responsiveSpring(responseSeconds = 0.28f, dampingFraction = 0.92f)
        }

        fun popoverEnter(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): EnterTransition = if (reducedMotion) {
            fadeIn(animationSpec = tween(REDUCED_MOTION_FADE_MS, easing = EaseOutEasing))
        } else {
            fadeIn(animationSpec = tween(160, easing = EaseOutEasing)) +
                scaleIn(initialScale = POPOVER_INITIAL_SCALE, animationSpec = popoverSpring(profile, reducedMotion = false))
        }

        fun popoverExit(reducedMotion: Boolean = false): ExitTransition = if (reducedMotion) {
            fadeOut(animationSpec = tween(REDUCED_MOTION_FADE_MS, easing = EaseInEasing))
        } else {
            fadeOut(animationSpec = tween(140, easing = EaseInEasing)) +
                scaleOut(targetScale = 0.95f, animationSpec = tween(140, easing = EaseInEasing))
        }
    }

    // -------------------------------------------------------------------------
    // Motion 02 · Board 154: Loading & Progress
    // -------------------------------------------------------------------------
    object Loading {
        /** No loader UI shown for operations completing faster than 300ms. */
        const val SHOW_DELAY_MS: Int = 300
        const val SHOW_FADE_IN_MS: Int = 150
        const val MIN_VISIBLE_MS: Int = 500
        const val RING_ROTATE_MS: Int = 1000
        const val RING_BREATHE_MS: Int = 1400
        const val RING_ARC_MIN_FRACTION: Float = 5f / 60f
        const val RING_ARC_MAX_FRACTION: Float = 24f / 60f
        const val SHIMMER_DURATION_MS: Int = 1200
        const val SHIMMER_BAND_ANGLE_DEGREES: Float = 24f
        const val SHIMMER_HIGHLIGHT_ALPHA: Float = 0.06f
        const val SHIMMER_REDUCED_STATIC_ALPHA: Float = 0.04f
        const val SEGMENT_FILL_MS: Int = 450
        const val SEGMENT_PULSE_MS: Int = 1600
        const val SEGMENT_PULSE_MIN_ALPHA: Float = 0.60f
        const val SEGMENT_PULSE_MAX_ALPHA: Float = 1.00f
        const val CARET_BLINK_MS: Int = 1000
        const val DONE_CHECK_DRAW_MS: Int = 220

        fun ringRotateSpec(): InfiniteRepeatableSpec<Float> = infiniteRepeatable(
            animation = tween(durationMillis = RING_ROTATE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        )

        fun ringArcBreatheSpec(): InfiniteRepeatableSpec<Float> = infiniteRepeatable(
            animation = tween(durationMillis = RING_BREATHE_MS, easing = RingBreatheEasing),
            repeatMode = RepeatMode.Reverse,
        )

        fun shimmerSpec(): InfiniteRepeatableSpec<Float> = infiniteRepeatable(
            animation = tween(durationMillis = SHIMMER_DURATION_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        )

        fun activeSegmentPulseSpec(): InfiniteRepeatableSpec<Float> = infiniteRepeatable(
            animation = tween(durationMillis = SEGMENT_PULSE_MS, easing = EaseInOutEasing),
            repeatMode = RepeatMode.Reverse,
        )

        fun segmentFillSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(durationMillis = if (reducedMotion) 120 else SEGMENT_FILL_MS, easing = EaseOutEasing)

        fun doneCheckDrawSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(durationMillis = if (reducedMotion) 100 else DONE_CHECK_DRAW_MS, easing = EaseOutEasing)
    }

    // -------------------------------------------------------------------------
    // Motion 03 · Board 155: Page Transitions & Drawer
    // -------------------------------------------------------------------------
    object Navigation {
        const val SHARED_AXIS_DURATION_MS: Int = 300
        val SharedAxisOffset: Dp = 30.dp
        const val DRAWER_OPEN_MS: Int = 250
        const val DRAWER_SCRIM_ALPHA: Float = 0.32f
        const val REDUCED_MOTION_FADE_MS: Int = 200
        const val PREDICTIVE_BACK_MIN_SCALE: Float = 0.90f
        val PredictiveBackCornerRadius: Dp = 28.dp

        fun sharedAxisXTransition(
            forward: Boolean,
            slideOffsetPx: Int,
            reducedMotion: Boolean = false,
        ): ContentTransform {
            if (reducedMotion) {
                return fadeIn(animationSpec = tween(REDUCED_MOTION_FADE_MS)) togetherWith
                    fadeOut(animationSpec = tween(REDUCED_MOTION_FADE_MS))
            }
            val sign = if (forward) 1 else -1
            val offsetSpec: TweenSpec<IntOffset> = tween(
                durationMillis = SHARED_AXIS_DURATION_MS,
                easing = EmphasizedEasing,
            )
            val enter = slideInHorizontally(animationSpec = offsetSpec) { sign * slideOffsetPx } +
                fadeIn(animationSpec = tween(durationMillis = 210, delayMillis = 90, easing = EmphasizedDecelerateEasing))
            val exit = slideOutHorizontally(animationSpec = offsetSpec) { -sign * slideOffsetPx } +
                fadeOut(animationSpec = tween(durationMillis = 90, easing = EmphasizedAccelerateEasing))
            return enter togetherWith exit
        }

        fun drawerOpenTween(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(
                durationMillis = if (reducedMotion) REDUCED_MOTION_FADE_MS else DRAWER_OPEN_MS,
                easing = if (reducedMotion) EaseOutEasing else EmphasizedDecelerateEasing,
            )
    }

    // -------------------------------------------------------------------------
    // Motion 04 · Board 156: Dynamic Island & Android 16 Live Updates
    // -------------------------------------------------------------------------
    object LiveUpdate {
        const val NUMERIC_ROLL_MS: Int = 250
        const val DOT_APPEAR_MS: Int = 150
        const val DOT_INITIAL_SCALE: Float = 0.60f
        const val CONTENT_FADE_IN_MS: Int = 180
        const val CHIP_PULSE_DURATION_MS: Int = 600
        const val CHIP_PULSE_PEAK_SCALE: Float = 1.06f
        const val ALLOWED_COLLAPSE_DELAY_MS: Long = 4_000L
        const val DONE_END_DELAY_MS: Long = 8_000L
        const val FAILED_FADE_MS: Int = 150
        const val REDUCED_MOTION_FADE_MS: Int = 150

        fun expandSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
            if (reducedMotion) {
                tween(REDUCED_MOTION_FADE_MS, easing = EaseOutEasing)
            } else {
                responsiveSpring(responseSeconds = 0.42f, dampingFraction = 0.78f)
            }

        fun collapseSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
            if (reducedMotion) {
                tween(REDUCED_MOTION_FADE_MS, easing = EaseOutEasing)
            } else {
                responsiveSpring(responseSeconds = 0.35f, dampingFraction = 0.90f)
            }

        /** Single one-shot 1 → 1.06 → 1 attention pulse for Android 16 status-bar chip (never loops). */
        fun oneShotChipPulseSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
            if (reducedMotion) {
                tween(durationMillis = 1, easing = LinearEasing)
            } else {
                keyframes {
                    durationMillis = CHIP_PULSE_DURATION_MS
                    1.00f at 0
                    CHIP_PULSE_PEAK_SCALE at (CHIP_PULSE_DURATION_MS / 2) using EaseOutEasing
                    1.00f at CHIP_PULSE_DURATION_MS using EaseInOutEasing
                }
            }
    }

    // -------------------------------------------------------------------------
    // Motion 05 · Board 157: Expand & Collapse (Commands, Thinking, Tools, Diffs)
    // -------------------------------------------------------------------------
    object Disclosure {
        const val CHEVRON_ROTATE_MS: Int = 200
        const val FADE_MASK_OUT_MS: Int = 120
        const val REVEALED_CONTENT_FADE_MS: Int = 180
        const val REVEALED_CONTENT_DELAY_MS: Int = 60
        const val REDUCED_MOTION_FADE_MS: Int = 120

        fun chevronSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(durationMillis = if (reducedMotion) 0 else CHEVRON_ROTATE_MS, easing = EaseInOutEasing)

        /** Height spring for command dock & diff file expansion (spring .32 / .90). */
        fun expandSizeSpec(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<IntSize> = when {
            reducedMotion -> tween(durationMillis = 0)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.32f, dampingFraction = 0.90f)
            else -> responsiveSpring(responseSeconds = 0.28f, dampingFraction = 0.95f)
        }

        /** Height spring for thinking / tool group expansion (spring .30 / .90). */
        fun groupExpandSizeSpec(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<IntSize> = when {
            reducedMotion -> tween(durationMillis = 0)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.90f)
            else -> responsiveSpring(responseSeconds = 0.26f, dampingFraction = 0.95f)
        }

        /** Snappy no-bounce collapse spring (spring .24 / 1.0). */
        fun collapseSizeSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<IntSize> =
            if (reducedMotion) {
                tween(durationMillis = 0)
            } else {
                responsiveSpring(responseSeconds = 0.24f, dampingFraction = 1.00f)
            }

        fun expandEnterTransition(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): EnterTransition = if (reducedMotion) {
            fadeIn(animationSpec = tween(REDUCED_MOTION_FADE_MS))
        } else {
            expandVertically(
                animationSpec = expandSizeSpec(profile, reducedMotion = false),
                expandFrom = Alignment.Top,
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = REVEALED_CONTENT_FADE_MS,
                    delayMillis = REVEALED_CONTENT_DELAY_MS,
                    easing = EaseOutEasing,
                ),
            )
        }

        fun collapseExitTransition(reducedMotion: Boolean = false): ExitTransition = if (reducedMotion) {
            fadeOut(animationSpec = tween(REDUCED_MOTION_FADE_MS))
        } else {
            shrinkVertically(
                animationSpec = collapseSizeSpec(reducedMotion = false),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(
                animationSpec = tween(durationMillis = FADE_MASK_OUT_MS, easing = LinearEasing),
            )
        }
    }

    // -------------------------------------------------------------------------
    // Motion 06 · Board 158: 3-Stage Composer
    // -------------------------------------------------------------------------
    object Composer {
        const val ACTION_SWAP_MS: Int = 160
        const val ACTION_SWAP_INITIAL_SCALE: Float = 0.70f
        const val SEND_TO_STOP_MORPH_MS: Int = 180
        const val TOOLBAR_FADE_DELAY_MS: Int = 120
        const val TOOLBAR_FADE_DURATION_MS: Int = 150
        const val MODEL_CHIP_LABEL_SWAP_MS: Int = 150
        val AndroidActionIdleRadius: Dp = 16.dp
        val AndroidActionPressedRadius: Dp = 12.dp
        const val REDUCED_MOTION_FADE_MS: Int = 120

        /** Two-state composer expand/collapse & per-line height spring (`fastSpatial 0.9 / 1400`). */
        fun heightSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<IntSize> =
            if (reducedMotion) {
                tween(0)
            } else {
                spring(dampingRatio = 0.9f, stiffness = 1400f)
            }

        /** Expanded bottom toolbar fade-in (`150ms` after `120ms` delay once the field grows). */
        fun toolbarFadeSpec(
            expanding: Boolean,
            reducedMotion: Boolean = false,
        ): TweenSpec<Float> = when {
            reducedMotion -> tween(durationMillis = REDUCED_MOTION_FADE_MS, easing = EaseOutEasing)
            expanding -> tween(
                durationMillis = TOOLBAR_FADE_DURATION_MS,
                delayMillis = TOOLBAR_FADE_DELAY_MS,
                easing = EaseOutEasing,
            )
            else -> tween(durationMillis = 80, easing = EaseInEasing)
        }

        /** Model chip width spring on model/effort switch (`spring 0.30 / 0.82`). */
        fun modelChipWidthSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<IntSize> =
            if (reducedMotion) {
                tween(0)
            } else {
                responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.82f)
            }

        /** Attachment chip spring out of the `+` button (spring .30 / .80). */
        fun chipSpring(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<Float> = when {
            reducedMotion -> tween(REDUCED_MOTION_FADE_MS)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.80f)
            else -> responsiveSpring(responseSeconds = 0.26f, dampingFraction = 0.90f)
        }

        /** Sent user message bubble lift-up spring (spring .35 / .85). */
        fun sendLiftSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
            if (reducedMotion) tween(REDUCED_MOTION_FADE_MS) else responsiveSpring(responseSeconds = 0.35f, dampingFraction = 0.85f)

        /** Queue-while-running shrink into "Queued · N" pill (spring .30 / .90). */
        fun queueShrinkSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
            if (reducedMotion) tween(REDUCED_MOTION_FADE_MS) else responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.90f)

        /** Action slot transition (`mic ↔ send ↔ stop`). */
        fun actionSlotTransition(reducedMotion: Boolean = false): ContentTransform = if (reducedMotion) {
            fadeIn(tween(REDUCED_MOTION_FADE_MS)) togetherWith fadeOut(tween(REDUCED_MOTION_FADE_MS))
        } else {
            (fadeIn(tween(ACTION_SWAP_MS, easing = EaseOutEasing)) +
                scaleIn(
                    initialScale = ACTION_SWAP_INITIAL_SCALE,
                    animationSpec = tween(ACTION_SWAP_MS, easing = EaseOutEasing),
                )) togetherWith
                (fadeOut(tween(110, easing = EaseInEasing)) +
                    scaleOut(targetScale = 0.80f, animationSpec = tween(110, easing = EaseInEasing)))
        }

        /** Android 16 send↔stop rounded-square corner morph spec (180ms). */
        fun shapeMorphSpec(reducedMotion: Boolean = false): TweenSpec<Dp> =
            tween(
                durationMillis = if (reducedMotion) 0 else SEND_TO_STOP_MORPH_MS,
                easing = EmphasizedEasing,
            )
    }

    // -------------------------------------------------------------------------
    // Motion 07 · Board 159: Voice Input
    // -------------------------------------------------------------------------
    object Voice {
        const val WAVEFORM_FPS: Int = 30
        const val WAVEFORM_FRAME_MS: Long = 33L
        val WaveformBarWidth: Dp = 3.dp
        val WaveformBarGap: Dp = 3.dp
        const val WAVEFORM_TRAILING_FADE_BARS: Int = 7
        const val WORD_FADE_IN_MS: Int = 120
        const val CANCEL_FADE_MS: Int = 150
        const val REDUCED_MOTION_FADE_MS: Int = 150

        /** Start morph: mic → stop & bar grows to 2 rows (spring .30 / .85). */
        fun startMorphSpring(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<Float> = when {
            reducedMotion -> tween(REDUCED_MOTION_FADE_MS)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.85f)
            else -> responsiveSpring(responseSeconds = 0.26f, dampingFraction = 0.92f)
        }

        /** Stop morph back to editable composer state (spring .25 / 1.0). */
        fun stopMorphSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<Float> =
            if (reducedMotion) tween(REDUCED_MOTION_FADE_MS) else responsiveSpring(responseSeconds = 0.25f, dampingFraction = 1.00f)

        fun wordFadeSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(durationMillis = if (reducedMotion) 0 else WORD_FADE_IN_MS, easing = EaseOutEasing)

        fun cancelFadeSpec(): TweenSpec<Float> =
            tween(durationMillis = CANCEL_FADE_MS, easing = EaseInEasing)
    }

    // -------------------------------------------------------------------------
    // Motion 08 · Board 160: Model Switch
    // -------------------------------------------------------------------------
    object ModelSwitch {
        const val PRESS_SCALE: Float = 0.98f
        const val PRESS_MS: Int = 90
        const val OLD_CHECK_FADE_MS: Int = 90
        const val CHECK_STROKE_DRAW_MS: Int = 170
        const val SHEET_ROW_VALUE_FADE_MS: Int = 150
        const val QUOTA_BAR_MS: Int = 300
        const val REDUCED_MOTION_FADE_MS: Int = 150

        /** Selected model card frame move & surrounding rows reflow (spring .35 / .86). */
        fun cardMoveSpring(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<Float> = when {
            reducedMotion -> tween(REDUCED_MOTION_FADE_MS)
            profile.usesExpressiveMotion -> responsiveSpring(responseSeconds = 0.35f, dampingFraction = 0.86f)
            else -> responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.94f)
        }

        /** Reasoning effort segmented control reveal (spring .30 / .90). */
        fun effortGrowSizeSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<IntSize> =
            if (reducedMotion) tween(0) else responsiveSpring(responseSeconds = 0.30f, dampingFraction = 0.90f)

        /** Segmented button thumb slide (`spring(stiffness = Medium)`, Board 160 Android 16). */
        fun effortThumbSpring(
            profile: AntigravityDesignProfile,
            reducedMotion: Boolean = false,
        ): FiniteAnimationSpec<Float> = when {
            reducedMotion -> tween(REDUCED_MOTION_FADE_MS)
            profile.usesExpressiveMotion -> spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
            else -> spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessMedium)
        }

        fun checkDrawSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(durationMillis = if (reducedMotion) 0 else CHECK_STROKE_DRAW_MS, easing = EaseOutEasing)

        fun quotaBarSpec(reducedMotion: Boolean = false): TweenSpec<Float> =
            tween(durationMillis = if (reducedMotion) 100 else QUOTA_BAR_MS, easing = EaseOutEasing)
    }
}

/**
 * Adds subtle spring press-scale tactile feedback adapted to the active [AntigravityDesignProfile]
 * and [LocalReducedMotion].
 */
fun Modifier.antigravityTactilePress(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val profile = LocalAntigravityDesignProfile.current
    val reducedMotion = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val targetScale = if (isPressed && !reducedMotion) pressedScale else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (reducedMotion) tween(0) else AntigravityMotion.pressScaleSpring(profile),
        label = "antigravityTactilePressScale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
