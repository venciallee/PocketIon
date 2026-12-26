package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.AlertWords
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/** The room beside a dialog button's word (`v2-and-alert`). */
private val DialogButtonSidePadding = 12.dp

/**
 * The app's one alert (`v2-and-alert`): Material's `AlertDialog` with our sizes, colours and type. It is a window of its
 * own, so in a test its nodes hang under `isDialog()`, not under the page's root.
 *
 * [actions] are [PocketIonDialogButton]s, Cancel first. When they don't fit in one line Material stacks them, the last
 * one on top.
 */
@Composable
fun PocketIonModalDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dialogTestTag: String? = null,
    /** Only for a dialog that tells something. A question has none. */
    icon: ImageVector? = null,
    iconSlot: PocketIonAccentSlot = PocketIonAccentSlot.NEUTRAL,
    dismissOnScrimClick: Boolean = true,
    enableBackHandler: Boolean = true,
    actions: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    // It has a surface of its own, also when it was asked for in a sheet.
    CompositionLocalProvider(LocalIsOnSheet provides false) {
        AlertDialog(
            onDismissRequest = onDismiss,
            modifier = modifier
                .widthIn(max = UeSpec.Alert.WIDTH.dp)
                .fillMaxWidth()
                .then(if (dialogTestTag != null) Modifier.testTag(dialogTestTag) else Modifier),
            shape = RoundedCornerShape(UeSpec.Alert.CORNER.dp),
            containerColor = colors.surfacePopover,
            titleContentColor = colors.inkReading,
            textContentColor = colors.inkSecondary,
            tonalElevation = 0.dp,
            properties = DialogProperties(
                dismissOnBackPress = enableBackHandler,
                dismissOnClickOutside = dismissOnScrimClick,
            ),
            icon = icon?.let {
                {
                    Icon(
                        imageVector = it,
                        contentDescription = null,
                        tint = iconSlot.textColor(colors),
                        modifier = Modifier.size(UeSpec.Icon.BAR.dp),
                    )
                }
            },
            title = {
                Text(
                    text = title,
                    style = style.typography.headlineSmall,
                    textAlign = if (icon != null) TextAlign.Center else TextAlign.Start,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(style.spacing.s10),
                    content = body,
                )
            },
            confirmButton = actions,
        )
    }
}

/** The words of a dialog, in its own type and colour. */
@Composable
fun PocketIonDialogText(text: String, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(text = text, style = style.typography.bodyMedium, color = style.colors.inkSecondary, modifier = modifier)
}

/**
 * A button of a [PocketIonModalDialog]: only its word, 48 high to touch. While [isLoading] a ring stands in the word's
 * place and a second tap does nothing.
 */
@Composable
fun PocketIonDialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalPocketIonStyle.current.colors.inkReading,
    enabled: Boolean = true,
    isLoading: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    TextButton(
        onClick = onClick,
        enabled = enabled && !isLoading,
        colors = ButtonDefaults.textButtonColors(
            contentColor = tint,
            disabledContentColor = if (isLoading) tint else style.colors.inkMuted,
        ),
        contentPadding = PaddingValues(horizontal = DialogButtonSidePadding),
        modifier = modifier
            .defaultMinSize(minHeight = UeSpec.Button.BAR.dp)
            .then(if (isLoading) Modifier.semantics { contentDescription = text } else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = style.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(if (isLoading) 0f else 1f),
            )
            if (isLoading) {
                AntigravityThinSpinner(
                    size = UeSpec.Icon.INLINE.dp,
                    strokeWidth = style.metrics.progressRingStrokeWidth,
                    tint = tint,
                )
            }
        }
    }
}

/** A question with Cancel and one verb. [isDestructive] says that it can't be undone: the verb is coral. */
@Composable
fun PocketIonConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    isConfirmLoading: Boolean = false,
    dialogTestTag: String? = null,
    confirmTestTag: String? = null,
    cancelTestTag: String? = null,
) {
    PocketIonModalDialog(
        title = title,
        onDismiss = onDismiss,
        modifier = modifier,
        dialogTestTag = dialogTestTag,
        dismissOnScrimClick = !isConfirmLoading,
        enableBackHandler = !isConfirmLoading,
        actions = {
            PocketIonConfirmActions(
                confirmText = confirmText,
                onConfirm = onConfirm,
                onDismiss = onDismiss,
                isDestructive = isDestructive,
                isConfirmLoading = isConfirmLoading,
                confirmTestTag = confirmTestTag,
                cancelTestTag = cancelTestTag,
            )
        },
        body = { PocketIonDialogText(message) },
    )
}

/** Asks before something that can't be undone, with the app's one wording for it. */
@Composable
fun PocketIonConfirmDialog(
    words: AlertWords,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isConfirmLoading: Boolean = false,
    dialogTestTag: String? = null,
    confirmTestTag: String? = null,
    cancelTestTag: String? = null,
) = PocketIonConfirmDialog(
    title = words.title,
    message = words.message,
    confirmText = words.action,
    onConfirm = onConfirm,
    onDismiss = onDismiss,
    modifier = modifier,
    isDestructive = true,
    isConfirmLoading = isConfirmLoading,
    dialogTestTag = dialogTestTag,
    confirmTestTag = confirmTestTag,
    cancelTestTag = cancelTestTag,
)

/** Cancel and the verb, for the `actions` of a [PocketIonModalDialog]. */
@Composable
fun PocketIonConfirmActions(
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDestructive: Boolean = false,
    isConfirmEnabled: Boolean = true,
    isConfirmLoading: Boolean = false,
    confirmTestTag: String? = null,
    cancelTestTag: String? = null,
) {
    val colors = LocalPocketIonStyle.current.colors
    PocketIonDialogButton(
        text = UeWords.cancel(LocalAppLanguage.current),
        onClick = onDismiss,
        enabled = !isConfirmLoading,
        modifier = if (cancelTestTag != null) Modifier.testTag(cancelTestTag) else Modifier,
    )
    PocketIonDialogButton(
        text = confirmText,
        onClick = onConfirm,
        tint = if (isDestructive) colors.destructiveForeground else colors.slotIonBlueText,
        enabled = isConfirmEnabled,
        isLoading = isConfirmLoading,
        modifier = if (confirmTestTag != null) Modifier.testTag(confirmTestTag) else Modifier,
    )
}
