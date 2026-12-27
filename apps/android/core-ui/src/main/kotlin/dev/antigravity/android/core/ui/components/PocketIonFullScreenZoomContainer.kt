package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import kotlinx.coroutines.launch

/**
 * How everything in a [PocketIonFullScreenFrame] comes and goes.
 *
 * Animates scale (`0.92 -> 1.0`) + alpha from [sourceBoundsInRoot] (or the one fade
 * when Reduce Motion is active) and routes system Back through the same shrink-out dismissal.
 */
@Composable
fun PocketIonFullScreenZoomContainer(
    transitionKey: Any,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sourceBoundsInRoot: Rect? = null,
    enableBackHandler: Boolean = true,
    content: @Composable (requestDismiss: () -> Unit) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val scope = rememberCoroutineScope()
    var isClosing by remember(transitionKey) { mutableStateOf(false) }
    val progress = remember(transitionKey) { Animatable(0f) }
    val durationMs = if (style.reducedMotion) {
        AntigravityMotion.Sheet.REDUCED_MOTION_FADE_MS
    } else {
        AntigravityMotion.Sheet.ANDROID_ENTER_MS
    }

    suspend fun animateTo(target: Float) {
        val spec = tween<Float>(durationMillis = durationMs, easing = FastOutSlowInEasing)
        if (style.reducedMotion) {
            withUnscaledMotion { progress.animateTo(target, spec) }
        } else {
            progress.animateTo(target, spec)
        }
    }

    LaunchedEffect(transitionKey) { animateTo(1f) }

    fun dismissWithTransition() {
        if (isClosing) return
        isClosing = true
        scope.launch {
            animateTo(0f)
            onDismiss()
        }
    }

    if (enableBackHandler) {
        BackHandler(enabled = true) { dismissWithTransition() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress.value
                alpha = p
                if (!style.reducedMotion) {
                    val baseScale = AntigravityMotion.Sheet.POPOVER_INITIAL_SCALE
                    val scale = baseScale + (1f - baseScale) * p
                    scaleX = scale
                    scaleY = scale
                    if (sourceBoundsInRoot != null && size.width > 0f && size.height > 0f) {
                        val px = (sourceBoundsInRoot.center.x / size.width).coerceIn(0.15f, 0.85f)
                        val py = (sourceBoundsInRoot.center.y / size.height).coerceIn(0.15f, 0.85f)
                        transformOrigin = TransformOrigin(px, py)
                    } else {
                        transformOrigin = TransformOrigin.Center
                    }
                }
            },
    ) {
        content(::dismissWithTransition)
    }
}
