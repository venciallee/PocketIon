package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import kotlinx.coroutines.launch

/**
 * Centralized Material 3 Expressive modal dialog shell (Board 117 & Board 153):
 * - Single-source `28dp` corner radius (`radii.xxl28`), `surfacePopover` tonal surface + `1dp`
 *   hairline rim (`shadowElevation = 0.dp` by default for crisp low-overdraw rendering)
 * - Optional centered `24dp` semantic icon tinted by [iconSlot]
 * - Centered `headlineSmall` (`24/32`) title, body / custom content slot, and right-aligned action row
 * - Popover scale (`0.92 → 1f`) + scrim fade motion honoring `LocalReducedMotion` (`150ms` cross-fade)
 * - Built-in [BackHandler] and in-composition scrim so UI tests & Roborazzi observe unified bounds. Composed inside a
 *   sheet it gets a window of its own over it.
 */
@Composable
fun PocketIonModalDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dialogTestTag: String? = null,
    scrimTestTag: String? = null,
    icon: ImageVector? = null,
    iconSlot: PocketIonAccentSlot = PocketIonAccentSlot.NEUTRAL,
    dismissOnScrimClick: Boolean = true,
    enableBackHandler: Boolean = true,
    animated: Boolean = true,
    actions: @Composable RowScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val shown = @Composable {
        ModalDialogContent(
            title, onDismiss, modifier, dialogTestTag, scrimTestTag, icon, iconSlot, dismissOnScrimClick, enableBackHandler, animated,
            actions, body,
        )
    }
    if (LocalIsOnSheet.current) OverSheetWindow(onDismiss, shown) else shown()
}

/** A sheet is a window as high as it is; what stands over it needs one of its own, or it is cut at the sheet's edge. */
@Composable
private fun OverSheetWindow(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        // The dialog draws its own scrim.
        SideEffect { window?.setDimAmount(0f) }
        CompositionLocalProvider(LocalIsOnSheet provides false) {
            Box(modifier = Modifier.imePadding()) { content() }
        }
    }
}

@Composable
private fun ModalDialogContent(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier,
    dialogTestTag: String?,
    scrimTestTag: String?,
    icon: ImageVector?,
    iconSlot: PocketIonAccentSlot,
    dismissOnScrimClick: Boolean,
    enableBackHandler: Boolean,
    animated: Boolean,
    actions: @Composable RowScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val profile = style.profile
    val reducedMotion = style.reducedMotion

    val progress = remember { Animatable(if (animated) 0f else 1f) }
    val scrimAlpha = remember { Animatable(if (animated) 0f else 1f) }

    LaunchedEffect(animated, reducedMotion) {
        if (!animated) {
            progress.snapTo(1f)
            scrimAlpha.snapTo(1f)
        } else {
            launch {
                scrimAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = AntigravityMotion.Sheet.scrimSpec(reducedMotion),
                )
            }
            progress.animateTo(
                targetValue = 1f,
                animationSpec = AntigravityMotion.Sheet.popoverSpring(profile, reducedMotion),
            )
        }
    }

    BackHandler(enabled = enableBackHandler) {
        onDismiss()
    }

    val scrimColor = if (colors.isDark) {
        Color.Black.copy(alpha = 0.55f)
    } else {
        style.glass.sheetScrimColor
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = scrimAlpha.value.coerceIn(0f, 1f) }
                .background(scrimColor)
                .then(if (scrimTestTag != null) Modifier.testTag(scrimTestTag) else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = dismissOnScrimClick,
                    onClick = onDismiss,
                ),
        )

        Surface(
            modifier = Modifier
                .padding(horizontal = spacing.s32)
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1.04f)
                    alpha = p.coerceIn(0f, 1f)
                    if (!reducedMotion) {
                        val scale = AntigravityMotion.Sheet.POPOVER_INITIAL_SCALE +
                            (1f - AntigravityMotion.Sheet.POPOVER_INITIAL_SCALE) * p
                        scaleX = scale
                        scaleY = scale
                    }
                }
                .then(if (dialogTestTag != null) Modifier.testTag(dialogTestTag) else Modifier),
            shape = RoundedCornerShape(style.radii.xxl28),
            color = colors.surfacePopover,
            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.s24),
                verticalArrangement = Arrangement.spacedBy(spacing.s16),
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconSlot.textColor(colors),
                            modifier = Modifier.size(style.iconSizes.androidBar),
                        )
                    }
                }

                Text(
                    text = title,
                    style = style.typography.headlineSmall,
                    color = colors.inkReading,
                    textAlign = if (icon != null) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.s10),
                    content = body,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions,
                )
            }
        }
    }
}

/**
 * Ready-to-use confirmation / destructive-confirmation modal dialog built on [PocketIonModalDialog]
 * (Board 117 Revert File, Delete Session, Clear Queued Messages, Disconnect Host).
 */
@Composable
fun PocketIonConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    cancelText: String = tr("Cancel", "取消"),
    icon: ImageVector? = null,
    isDestructive: Boolean = false,
    isConfirmLoading: Boolean = false,
    dialogTestTag: String? = null,
    confirmTestTag: String? = null,
    cancelTestTag: String? = null,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors

    PocketIonModalDialog(
        title = title,
        onDismiss = onDismiss,
        modifier = modifier,
        dialogTestTag = dialogTestTag,
        icon = icon,
        iconSlot = if (isDestructive) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.ION_BLUE,
        animated = animated,
        actions = {
            PocketIonTextActionButton(
                text = cancelText,
                onClick = onDismiss,
                enabled = !isConfirmLoading,
                modifier = if (cancelTestTag != null) Modifier.testTag(cancelTestTag) else Modifier,
            )
            if (isDestructive) {
                PocketIonDestructiveButton(
                    text = confirmText,
                    onClick = onConfirm,
                    size = PocketIonButtonSize.SMALL_40,
                    textOnly = true,
                    isLoading = isConfirmLoading,
                    modifier = if (confirmTestTag != null) Modifier.testTag(confirmTestTag) else Modifier,
                )
            } else {
                PocketIonPrimaryButton(
                    text = confirmText,
                    onClick = onConfirm,
                    size = PocketIonButtonSize.SMALL_40,
                    isLoading = isConfirmLoading,
                    modifier = if (confirmTestTag != null) Modifier.testTag(confirmTestTag) else Modifier,
                )
            }
        },
        body = {
            Text(
                text = message,
                style = style.typography.bodyMedium,
                color = colors.inkBody,
            )
        },
    )
}
