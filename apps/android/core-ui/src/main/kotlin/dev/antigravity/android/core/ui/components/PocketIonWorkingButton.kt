package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.WorkingButton
import kotlinx.coroutines.delay

const val WORKING_RING_TEST_TAG: String = "button-working-ring"

private const val RING_TRACK_ALPHA = 0.16f

/** Too little to be seen. At 0 Compose hides the words from TalkBack too, and the button would lose its name. */
private const val UNSEEN_ALPHA = 0.001f

/** Whether a button shows its ring now, after the waits of [WorkingButton]. One that appears already working has it at once. */
@Composable
fun rememberWorkingRing(isWorking: Boolean): Boolean {
    var showsRing by remember { mutableStateOf(isWorking) }
    // Frame time, so that the waits follow the clock that draws, also in tests. No composition reads it.
    var shownSince by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(isWorking) {
        if (isWorking && showsRing && shownSince == null) withFrameMillis { shownSince = it }
        val since = shownSince.takeIf { !isWorking }
        val shownFor = if (since == null) 0L else withFrameMillis { it - since }
        WorkingButton.changeAfter(isWorking, showsRing, shownFor)?.let { wait ->
            delay(wait)
            withFrameMillis {
                showsRing = isWorking
                shownSince = if (isWorking) it else null
            }
        }
    }
    return showsRing
}

/**
 * The inside of a button. While it works the ring lies over [content], which keeps its room, so the button keeps its size,
 * and its name for TalkBack. The two fade into each other.
 */
@Composable
fun PocketIonWorkingContent(
    showsRing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val metrics = style.metrics
    val ringAlpha = animateFloatAsState(
        targetValue = if (showsRing) 1f else 0f,
        animationSpec = AntigravityMotion.Loading.showFadeSpec(style.reducedMotion),
        label = "workingRingAlpha",
    )
    val isFading by remember { derivedStateOf { ringAlpha.value > 0f } }
    val hasRing = showsRing || isFading
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        content(
            if (hasRing) {
                Modifier.graphicsLayer { alpha = (1f - ringAlpha.value).coerceAtLeast(UNSEEN_ALPHA) }
            } else {
                Modifier
            },
        )
        if (hasRing) {
            PocketIonBrandRingSpinner(
                size = metrics.progressRingInlineSize,
                strokeWidth = metrics.progressRingStrokeWidth,
                tint = color,
                trackColor = color.copy(alpha = RING_TRACK_ALPHA),
                respectShowDelay = false,
                modifier = Modifier
                    .graphicsLayer { alpha = ringAlpha.value }
                    .testTag(WORKING_RING_TEST_TAG),
            )
        }
    }
}

/**
 * TalkBack says that the button works: its name stays the act, [saying] or "Working" is its state.
 * It also keeps the tap, which a button that is turned off would let through to a row behind it. Scrolling still passes.
 */
@Composable
fun Modifier.pocketIonWorking(isWorking: Boolean, saying: String? = null): Modifier {
    val state = WorkingButton.spokenState(isWorking, LocalAppLanguage.current, saying) ?: return this
    return semantics { stateDescription = state }
        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
}
