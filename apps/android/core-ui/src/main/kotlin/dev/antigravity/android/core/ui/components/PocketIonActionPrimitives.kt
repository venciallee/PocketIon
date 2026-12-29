package dev.antigravity.android.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.WorkingButton

/**
 * Standardized Android Material 3 Expressive button sizes (`v2-ds-standard`: S 40 / M 56 + 48dp regular).
 * All interactive buttons preserve accessible touch targets (`>= 48dp` via [PocketIonComponentMetrics.minTouchTarget]
 * or enclosing M3 interactive padding).
 */
enum class PocketIonButtonSize {
    /** M 56 (`56dp` visual height, `r28`, `titleMedium 16sp Medium`) — primary / approval CTAs. */
    MEDIUM_56,

    /** Regular (`48dp` visual height, full capsule, `labelLarge 14sp Medium`) — sheet & modal CTAs. */
    REGULAR_48,

    /** S 40 (`40dp` visual height, `r20`, `labelLarge 14sp Medium`) — inline card, header & dialog actions. */
    SMALL_40,
}

/** What TalkBack says after the name of a button that shows a ring in place of its words. */
fun UeWords.whileItWorks(text: String, language: AppLanguage): String =
    if (text == retry(language)) retrying(language) else working(language)

/**
 * Primary monochrome capsule CTA (`monochromeCtaBackground` / `monochromeCtaForeground` — Porcelain White
 * on Dark, Obsidian Ink on Light, 18:1 contrast, Board 002 + `v2-ds-standard`).
 */
@Composable
fun PocketIonPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    /** Read aloud while it works. Null: [whileItWorks]. */
    workingLabel: String? = null,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
    /** The room beside the label when a board asks for more than [size] gives. */
    horizontalPadding: Dp? = null,
    /** The label when a board asks for another than [size] gives. */
    labelStyle: TextStyle? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = colors.monochromeCtaBackground,
        contentColor = colors.monochromeCtaForeground,
        disabledContainerColor = colors.surfaceWell,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled,
        isLoading = isLoading,
        workingLabel = workingLabel,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
        horizontalPadding = horizontalPadding,
        labelStyle = labelStyle,
    )
}

/**
 * Tonal secondary capsule CTA (`tonalButtonBackground` / `tonalButtonForeground`, Board 002 + `v2-ds-standard`).
 */
@Composable
fun PocketIonSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    /** Read aloud while it works. Null: [whileItWorks]. */
    workingLabel: String? = null,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
    containerColor: Color = LocalPocketIonStyle.current.colors.tonalButtonBackground,
    borderColor: Color = Color.Transparent,
    /** The room beside the label when a board asks for more than [size] gives. */
    horizontalPadding: Dp? = null,
    /** The label when a board asks for another than [size] gives. */
    labelStyle: TextStyle? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = containerColor,
        contentColor = colors.tonalButtonForeground,
        borderColor = borderColor,
        modifier = modifier,
        size = size,
        enabled = enabled,
        isLoading = isLoading,
        workingLabel = workingLabel,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
        horizontalPadding = horizontalPadding,
        labelStyle = labelStyle,
    )
}

/**
 * Destructive coral capsule CTA (`destructiveSurface` 12% coral wash + `destructiveForeground` WCAG AA
 * `#F48A81` / `#C2352C`, Board 002) or text-only coral action for dialog footers (Board 117).
 */
@Composable
fun PocketIonDestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    textOnly: Boolean = false,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    /** Read aloud while it works. Null: [whileItWorks]. */
    workingLabel: String? = null,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = if (textOnly) Color.Transparent else colors.destructiveSurface,
        contentColor = colors.destructiveForeground,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled,
        isLoading = isLoading,
        workingLabel = workingLabel,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
    )
}

/**
 * Transparent capsule text button (`S 40` default, `Cancel` / `Done` / `Details` / `Retry`, `v2-ds-standard`).
 */
@Composable
fun PocketIonTextActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.SMALL_40,
    enabled: Boolean = true,
    tint: Color = LocalPocketIonStyle.current.colors.inkReading,
    isLoading: Boolean = false,
    /** Read aloud while it works. Null: [whileItWorks]. */
    workingLabel: String? = null,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
    /** The room beside the label when a board asks for another than [size] gives. */
    horizontalPadding: Dp? = null,
) {
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = Color.Transparent,
        contentColor = tint,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled,
        isLoading = isLoading,
        workingLabel = workingLabel,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
        horizontalPadding = horizontalPadding,
    )
}

/** A quiet button in a wash of the text's own colour: Retry, and what is pinned to a sheet. */
@Composable
fun PocketIonInkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    isLoading: Boolean = false,
    /** Read aloud while it works. Null: [whileItWorks]. */
    workingLabel: String? = null,
) {
    val style = LocalPocketIonStyle.current
    PocketIonSecondaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        size = size,
        enabled = enabled,
        leadingIcon = leadingIcon,
        isLoading = isLoading,
        containerColor = style.colors.buttonOnSheet,
        horizontalPadding = if (size == PocketIonButtonSize.SMALL_40) style.spacing.s16 else style.spacing.s24,
        workingLabel = workingLabel,
    )
}

@Composable
private fun PocketIonCapsuleButtonCore(
    text: String,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    modifier: Modifier,
    size: PocketIonButtonSize,
    enabled: Boolean,
    isLoading: Boolean,
    workingLabel: String?,
    leadingIcon: ImageVector?,
    contentDescription: String?,
    horizontalPadding: Dp? = null,
    labelStyle: TextStyle? = null,
    disabledContainerColor: Color = containerColor,
) {
    val style = LocalPocketIonStyle.current
    val metrics = style.metrics
    val spacing = style.spacing
    val showsRing = rememberWorkingRing(isLoading)
    // A caller turns the button off while it works. That alone doesn't grey it out.
    val looksDisabled = WorkingButton.looksDisabled(enabled, isLoading || showsRing)
    val inkColor = if (looksDisabled) style.colors.inkMuted else contentColor
    val allowsTwoLines = isLargeText()

    val visualHeight = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> metrics.buttonMediumHeight
        PocketIonButtonSize.REGULAR_48 -> metrics.minTouchTarget
        PocketIonButtonSize.SMALL_40 -> metrics.buttonSmallHeight
    }
    val sidePadding = horizontalPadding ?: when (size) {
        PocketIonButtonSize.MEDIUM_56 -> metrics.buttonMediumHorizontalPadding
        PocketIonButtonSize.REGULAR_48 -> metrics.ctaHorizontalPadding
        PocketIonButtonSize.SMALL_40 -> metrics.buttonSmallHorizontalPadding
    }
    val textStyle = labelStyle ?: when (size) {
        PocketIonButtonSize.MEDIUM_56 -> style.typography.titleMedium
        PocketIonButtonSize.REGULAR_48,
        PocketIonButtonSize.SMALL_40 -> style.typography.labelLarge
    }
    val iconSize = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> style.iconSizes.toolbar
        PocketIonButtonSize.REGULAR_48 -> style.iconSizes.row
        PocketIonButtonSize.SMALL_40 -> style.iconSizes.row
    }
    // Half as high as one line, so that a second line doesn't make the corners rounder.
    val cornerRadius = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> style.radii.buttonMedium
        PocketIonButtonSize.REGULAR_48 -> metrics.minTouchTarget / 2
        PocketIonButtonSize.SMALL_40 -> style.radii.buttonSmall
    }

    Surface(
        onClick = onClick,
        enabled = WorkingButton.takesTaps(enabled, isLoading),
        modifier = modifier
            .defaultMinSize(minHeight = visualHeight)
            .pocketIonWorking(isLoading, workingLabel ?: UeWords.whileItWorks(text, LocalAppLanguage.current))
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(cornerRadius),
        color = if (looksDisabled) disabledContainerColor else containerColor,
        contentColor = inkColor,
        border = if (borderColor.alpha > 0f) BorderStroke(metrics.dividerThickness, borderColor) else null,
    ) {
        PocketIonWorkingContent(showsRing = showsRing, color = inkColor) { contentModifier ->
            Row(
                modifier = contentModifier
                    .defaultMinSize(minHeight = visualHeight)
                    .padding(horizontal = sidePadding, vertical = if (allowsTwoLines) spacing.s8 else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8, Alignment.CenterHorizontally),
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = inkColor,
                        modifier = Modifier.size(iconSize),
                    )
                }
                Text(
                    text = text,
                    style = textStyle,
                    color = inkColor,
                    textAlign = TextAlign.Center,
                    maxLines = if (allowsTwoLines) 2 else 1,
                    softWrap = allowsTwoLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Compact 7-slot semantic status pill / badge (e.g. `"High risk"`, `"Online"`, `"Queued · 2"`, Board 100).
 */
@Composable
fun PocketIonStatusPill(
    text: String,
    slot: PocketIonAccentSlot,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    showLeadingDot: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val bgColor = if (slot == PocketIonAccentSlot.NEUTRAL) {
        colors.surfaceWell
    } else {
        slot.fillColor(colors).copy(alpha = if (colors.isDark) 0.15f else 0.12f)
    }
    val fgColor = slot.textColor(colors)
    val shape = RoundedCornerShape(style.radii.capsule)

    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = spacing.s12, vertical = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (showLeadingDot) {
                StatusDot(color = slot.fillColor(colors), size = spacing.s6)
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
            }
            Text(
                text = text,
                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = bgColor,
        ) {
            pillContent()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = bgColor,
        ) {
            pillContent()
        }
    }
}

/**
 * Filter pill (`v2-ds-standard`: `32dp` visual height, `r16`, `padH 13dp`, active monochrome fill vs
 * inactive `surfaceWell`, e.g. `"All 8"`, `"Docs 3"`).
 */
@Composable
fun PocketIonFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
) {
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()
    val colors = style.colors
    val metrics = style.metrics

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.monochromeCtaBackground else colors.surfaceWell,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "filterPillBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) colors.monochromeCtaForeground else colors.inkReading,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "filterPillFg",
    )
    val displayText = if (count != null) "$label $count" else label

    Surface(
        onClick = {
            if (!selected) haptics.changed()
            onClick()
        },
        modifier = modifier
            .defaultMinSize(minHeight = metrics.filterPillHeight),
        shape = RoundedCornerShape(style.radii.filterPill),
        color = bgColor,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = metrics.filterPillHeight)
                .padding(horizontal = metrics.filterPillHorizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = displayText,
                style = style.typography.labelLarge,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Android M3 outlined inline chip (`32dp` visual height, `r8` corner radius, 1dp hairline border)
 * used for Host switcher, Project/Branch selectors, and Chat diff badge (Boards 027, 051).
 */
@Composable
fun PocketIonOutlinedChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingDotSlot: PocketIonAccentSlot? = null,
    leadingIcon: ImageVector? = null,
    showDropdownChevron: Boolean = false,
    contentDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Surface(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = style.metrics.filterPillHeight)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(style.radii.chip),
        color = Color.Transparent,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = style.metrics.filterPillHeight)
                .padding(start = spacing.s8, end = if (showDropdownChevron) spacing.s8 else spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (leadingDotSlot != null) {
                StatusDot(
                    color = leadingDotSlot.fillColor(colors),
                    size = style.metrics.statusDotSize,
                )
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
            Text(
                text = label,
                style = style.typography.labelLarge,
                color = colors.inkReading,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (showDropdownChevron) {
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
        }
    }
}

/**
 * Attachment chip inside the composer (Board 002 `30dp` glass-on-glass / Board 057 Android `32dp r8`
 * with leading MIT file icon or custom icon, monospace filename, and remove `×` action).
 */
@Composable
fun PocketIonAttachmentChip(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    filePath: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    useCapsuleShape: Boolean = false,
    removeContentDescription: String = tr("Remove attachment", "移除附件"),
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val metrics = style.metrics
    val shape = RoundedCornerShape(
        if (useCapsuleShape) style.radii.attachmentChip else style.radii.chip,
    )
    val bgColor = if (useCapsuleShape) style.glass.nestedChipFill else colors.tonalButtonBackground
    val borderColor = if (useCapsuleShape) style.glass.nestedChipBorder else colors.cardBorder
    val height = if (useCapsuleShape) metrics.attachmentChipHeight else metrics.filterPillHeight

    Surface(
        modifier = modifier.defaultMinSize(minHeight = height),
        shape = shape,
        color = bgColor,
        border = BorderStroke(metrics.dividerThickness, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(start = spacing.s8, end = spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            when {
                leadingIcon != null -> leadingIcon()
                filePath != null -> AntigravityFileIcon(
                    path = filePath,
                    size = style.iconSizes.row,
                    container = AntigravityFileIconContainer.BARE,
                )
            }
            Text(
                text = label,
                style = style.typography.mono12.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(metrics.attachmentChipCloseSize)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClick = onRemove,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = removeContentDescription,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
            }
        }
    }
}
