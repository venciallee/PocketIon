package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** How far to the side a toast has to be pushed to leave. */
private val SwipeAwayDistance = 48.dp

/**
 * Draws the app's one toast ([PocketIonToast]) at the bottom of whatever it is placed on. It comes up by 8 and fades;
 * with animations off it only fades. The time is kept by the app, not here.
 */
@Composable
fun PocketIonSnackbarHost(modifier: Modifier = Modifier) {
    val toast = LocalPocketIonToast.current
    val host = remember { Any() }
    DisposableEffect(toast, host) {
        toast.hostOpened(host)
        onDispose { toast.layerClosed(host) }
    }
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val rise = with(LocalDensity.current) { UeSpec.Motion.Base.RISE.dp.roundToPx() }
    AnimatedContent(
        targetState = toast.current?.takeIf { toast.isInFront(host) },
        contentKey = { it?.id },
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            val fade = tween<Float>(UeSpec.Motion.Base.FADE)
            val enter = if (reducedMotion) {
                fadeIn(fade)
            } else {
                fadeIn(fade) + slideInVertically(tween(UeSpec.Motion.Base.FADE)) { rise }
            }
            enter togetherWith fadeOut(fade) using SizeTransform(clip = false) { _, _ -> snap() }
        },
        label = "toast",
        modifier = modifier,
    ) { feedback ->
        if (feedback != null) {
            PocketIonSnackbar(
                feedback = feedback,
                onAction = { toast.performAction(feedback.id) },
                onDismiss = { toast.dismiss(feedback.id) },
            )
        }
    }
}

@Composable
private fun PocketIonSnackbar(feedback: ActionFeedback, onAction: () -> Unit, onDismiss: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val language = LocalAppLanguage.current
    val shape = RoundedCornerShape(UeSpec.Corner.BOX.dp)
    val action: (@Composable () -> Unit)? = feedback.action?.let {
        {
            TextButton(
                onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.slotIonBlueText),
                modifier = Modifier.testTag("action-feedback-snackbar-action"),
            ) {
                Text(text = it.localizedLabel(language.isChinese), style = style.typography.labelLarge)
            }
        }
    }
    // Without a clock there has to be another way out than a swipe.
    val close: (@Composable () -> Unit)? = if (action != null && rememberIsScreenReaderOn()) {
        {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(style.metrics.minTouchTarget)
                    .testTag("action-feedback-snackbar-close"),
            ) {
                Icon(
                    imageVector = LineGlyphs.Close,
                    contentDescription = UeWords.close(language),
                    modifier = Modifier.size(UeSpec.Icon.ROW.dp),
                )
            }
        }
    } else {
        null
    }
    SwipeAwayBox(onSwipedAway = onDismiss) {
        Snackbar(
            action = action,
            dismissAction = close,
            actionOnNewLine = action != null && isAccessibilityTextSize(),
            shape = shape,
            containerColor = colors.surfacePopover,
            contentColor = colors.inkReading,
            actionContentColor = colors.slotIonBlueText,
            dismissActionContentColor = colors.inkSecondary,
            modifier = Modifier
                .border(style.metrics.dividerThickness, colors.cardBorder, shape)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    dismiss {
                        onDismiss()
                        true
                    }
                }
                .testTag("action-feedback-snackbar"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s12),
            ) {
                ToastIcon(feedback)
                Text(
                    text = feedback.localizedText(language.isChinese),
                    style = style.typography.bodyMedium,
                    maxLines = if (isAccessibilityTextSize()) UeSpec.Limit.TOAST_LINES_LARGE_TEXT else UeSpec.Limit.TOAST_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A ring while it is on its way, else what it is about. */
@Composable
private fun ToastIcon(feedback: ActionFeedback) {
    val colors = LocalPocketIonStyle.current.colors
    if (feedback.tone == ActionFeedbackTone.PROGRESS) {
        PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp, tint = colors.inkReading)
        return
    }
    val (icon, tint) = when {
        feedback.kind == ActionFeedbackKind.NOTICE -> Icons.Rounded.WarningAmber to colors.slotAmber
        feedback.tone == ActionFeedbackTone.ERROR -> Icons.Rounded.ErrorOutline to colors.destructiveForeground
        else -> doneIcon(feedback.kind) to colors.inkReading
    }
    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(UeSpec.Icon.ROW.dp))
}

private fun doneIcon(kind: ActionFeedbackKind): ImageVector = when (kind) {
    ActionFeedbackKind.PIN, ActionFeedbackKind.UNPIN -> Icons.Rounded.PushPin
    ActionFeedbackKind.ARCHIVE -> Icons.Rounded.Archive
    ActionFeedbackKind.UNARCHIVE -> Icons.Rounded.Unarchive
    ActionFeedbackKind.COPY_ID -> Icons.Rounded.ContentCopy
    else -> Icons.Rounded.CheckCircle
}

/** Follows the finger to either side, and calls [onSwipedAway] when it was pushed far enough. */
@Composable
private fun SwipeAwayBox(onSwipedAway: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalPocketIonStyle.current.reducedMotion
    val offsetX = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { SwipeAwayDistance.toPx() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .absoluteOffset { IntOffset(offsetX.value.roundToInt(), 0) }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta -> scope.launch { offsetX.snapTo(offsetX.value + delta) } },
                onDragStopped = {
                    if (abs(offsetX.value) > threshold) {
                        onSwipedAway()
                    } else {
                        offsetX.animateTo(0f, AntigravityMotion.Springs.defaultSpatial(reducedMotion = reducedMotion))
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
