package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

private const val LARGE_TEXT_SCALE = 1.5f

/** Text at 150 % or more: a button leaves the text's line, and a toast has a third one. */
val isLargeText: Boolean
    @Composable
    @ReadOnlyComposable
    get() = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE

/** How much a [PocketIonStatusBanner] asks for. Only its icon and a light wash say it, the text stays in ink. */
enum class PocketIonBannerTone {
    /** Something is on its way: a ring. */
    SYNCING,

    /** A plain state of the computer. */
    OFFLINE,

    /** Good to know. */
    INFO,

    /** Works, but should be looked at. */
    WARNING,

    /** Doesn't work. */
    ERROR,
}

/** What else a banner can do. It is behind a long press, and one of TalkBack's actions. */
class PocketIonBannerAction(val label: String, val testTag: String, val onClick: () -> Unit)

/**
 * A state of the page, in the page: an icon, what is the case, and one button. With [onDismiss] it has a ×, and then the
 * button stands below the text, as it does with large text.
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
    /** What the button does is on its way: a ring in the button, and no second tap. */
    isActionWorking: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    dismissTestTag: String? = null,
    dismissLabel: String = UeWords.close(LocalAppLanguage.current),
    holdAction: PocketIonBannerAction? = null,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val action: (@Composable () -> Unit)? = if (!actionText.isNullOrBlank() && onActionClick != null) {
        {
            PocketIonSecondaryButton(
                text = actionText,
                onClick = onActionClick,
                isLoading = isActionWorking,
                size = PocketIonButtonSize.SMALL_40,
                modifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier,
            )
        }
    } else {
        null
    }
    val isActionBelow = isLargeText || onDismiss != null

    BannerSurface(tone = tone, animated = animated, holdAction = holdAction, modifier = modifier) {
        Row(
            verticalAlignment = if (isActionBelow || action == null) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s12),
        ) {
            BannerIcon(tone = tone, animated = animated)
            BannerText(
                title = title,
                subtitle = subtitle,
                isUrgent = tone == PocketIonBannerTone.ERROR,
                holdAction = holdAction,
                modifier = Modifier.weight(1f),
            )
            if (!isActionBelow) action?.invoke()
            if (onDismiss != null) {
                BannerCloseButton(
                    onClick = onDismiss,
                    label = dismissLabel,
                    modifier = if (dismissTestTag != null) Modifier.testTag(dismissTestTag) else Modifier,
                )
            }
        }
        if (isActionBelow && action != null) {
            Box(modifier = Modifier.align(Alignment.End)) { action() }
        }
    }
}

/** The box of a banner. It fades in once, not again each time a list brings it back. */
@Composable
private fun BannerSurface(
    tone: PocketIonBannerTone,
    animated: Boolean,
    holdAction: PocketIonBannerAction?,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val background = when (tone) {
        PocketIonBannerTone.SYNCING,
        PocketIonBannerTone.OFFLINE,
        PocketIonBannerTone.INFO,
        -> colors.surfaceElevated
        PocketIonBannerTone.WARNING -> colors.slotAmber.copy(alpha = if (colors.isDark) 0.12f else 0.10f)
        PocketIonBannerTone.ERROR -> colors.surfaceErrorCardTint
    }
    val outline = when (tone) {
        PocketIonBannerTone.WARNING -> colors.slotAmber.copy(alpha = 0.28f)
        PocketIonBannerTone.ERROR -> colors.borderErrorCard
        else -> colors.cardBorder
    }
    var hasAppeared by rememberSaveable { mutableStateOf(!animated) }
    val shown = remember { Animatable(if (hasAppeared) 1f else 0f) }
    LaunchedEffect(Unit) {
        hasAppeared = true
        shown.animateTo(1f, tween(UeSpec.Motion.Base.FADE))
    }
    val haptics = LocalHapticFeedback.current
    var isMenuOpen by remember { mutableStateOf(false) }
    val hold = if (holdAction != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    isMenuOpen = true
                },
            )
        }
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = shown.value },
        shape = RoundedCornerShape(UeSpec.Corner.BOX.dp),
        color = background,
        border = BorderStroke(style.metrics.dividerThickness, outline),
    ) {
        Box(modifier = hold) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(UeSpec.Distance.INSET.dp),
                verticalArrangement = Arrangement.spacedBy(style.spacing.s12),
                content = content,
            )
            if (holdAction != null) {
                PocketIonDropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                    PocketIonMenuItem(
                        label = holdAction.label,
                        icon = LineGlyphs.Copy,
                        onClick = {
                            isMenuOpen = false
                            holdAction.onClick()
                        },
                        modifier = Modifier.testTag(holdAction.testTag),
                    )
                }
            }
        }
    }
}

@Composable
private fun BannerIcon(tone: PocketIonBannerTone, animated: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Box(modifier = Modifier.size(UeSpec.Icon.BADGE.dp), contentAlignment = Alignment.Center) {
        if (tone == PocketIonBannerTone.SYNCING) {
            PocketIonBrandRingSpinner(size = UeSpec.Icon.INLINE.dp, animated = animated)
            return@Box
        }
        val (icon: ImageVector, tint) = when (tone) {
            PocketIonBannerTone.WARNING -> Icons.Rounded.Warning to colors.slotAmber
            PocketIonBannerTone.ERROR -> Icons.Rounded.ErrorOutline to colors.slotCoral
            PocketIonBannerTone.INFO -> Icons.Rounded.Info to PocketIonAccentSlot.ION_BLUE.textColor(colors)
            else -> Icons.Rounded.Info to colors.inkSecondary
        }
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(UeSpec.Icon.BADGE.dp))
    }
}

/** Title and second line, read as one. */
@Composable
private fun BannerText(
    title: String,
    subtitle: String?,
    isUrgent: Boolean,
    holdAction: PocketIonBannerAction?,
    modifier: Modifier,
) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = modifier
            .heightIn(min = UeSpec.Icon.BADGE.dp)
            .semantics(mergeDescendants = true) {
                if (isUrgent) liveRegion = LiveRegionMode.Polite
                if (holdAction != null) {
                    customActions = listOf(
                        CustomAccessibilityAction(holdAction.label) {
                            holdAction.onClick()
                            true
                        },
                    )
                }
            },
    ) {
        Text(text = title, style = style.typography.titleSmall, color = style.colors.inkReading)
        if (!subtitle.isNullOrBlank()) {
            Text(text = subtitle, style = style.typography.bodyMedium, color = style.colors.inkSecondary)
        }
    }
}

/** × in the corner: as big as the icon to look at, 48 to touch. */
@Composable
private fun BannerCloseButton(onClick: () -> Unit, label: String, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    Box(modifier = Modifier.size(UeSpec.Icon.BADGE.dp), contentAlignment = Alignment.Center) {
        IconButton(onClick = onClick, modifier = modifier.requiredSize(style.metrics.minTouchTarget)) {
            Icon(
                imageVector = LineGlyphs.Close,
                contentDescription = label,
                tint = style.colors.inkSecondary,
                modifier = Modifier.size(UeSpec.Icon.BADGE.dp),
            )
        }
    }
}
