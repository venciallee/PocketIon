package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr

/**
 * Standardized PocketIon v2 bottom sheet header (Boards 030, 061, 098, 099, 100):
 * - Left-aligned `headlineSmall` (`24/32`) title + optional `bodyMedium` subtitle
 * - Optional trailing text action (e.g. `"Done"` or `"Clear all"`) and/or `48×48dp` Close button
 * - Optional custom trailing slot.
 */
@Composable
fun PocketIonSheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailingActionText: String? = null,
    trailingActionDestructive: Boolean = false,
    onTrailingActionClick: (() -> Unit)? = null,
    showCloseButton: Boolean = true,
    onClose: (() -> Unit)? = null,
    closeTestTag: String? = null,
    closeContentDescription: String = tr("Close", "关闭"),
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    /** Puts the title and the close glyph on the same lines as the cards below. */
    alignToContentEdge: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val closeGlyphInset = (style.metrics.minTouchTarget - style.iconSizes.composer) / 2

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (alignToContentEdge) {
                    Modifier.defaultMinSize(minHeight = style.metrics.minTouchTarget)
                } else {
                    Modifier.padding(start = spacing.s12)
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = spacing.s8),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = title,
                style = style.typography.headlineSmall,
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (trailingContent != null) {
            trailingContent()
        }

        if (!trailingActionText.isNullOrBlank() && onTrailingActionClick != null) {
            PocketIonTextActionButton(
                text = trailingActionText,
                onClick = onTrailingActionClick,
                tint = if (trailingActionDestructive) colors.destructiveForeground else colors.inkReading,
            )
        }

        if (showCloseButton && onClose != null) {
            PocketIonTopBarIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = closeContentDescription,
                onClick = onClose,
                iconSize = style.iconSizes.composer,
                modifier = Modifier
                    .then(if (alignToContentEdge) Modifier.overhangEnd(closeGlyphInset) else Modifier)
                    .then(if (closeTestTag != null) Modifier.testTag(closeTestTag) else Modifier),
            )
        }
    }
}

/** The small title above a group of rows or a field on a sheet or a settings page. */
@Composable
fun PocketIonGroupCaption(
    text: String,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = style.colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        trailingContent?.invoke(this)
    }
}

/**
 * Full PocketIon v2 modal bottom sheet primitive built on [AntigravityMaterialSheetContainer]
 * (`shadowElevation = 0.dp`, single-source `28dp` top corners, `32×4dp` drag handle, hairline rim,
 * Board 153 spring/scrim motion, and standardized [PocketIonSheetHeader]).
 *
 * Feature screens should prefer this wrapper over hand-rolling sheet headers, padding, or scrims.
 */
@Composable
fun PocketIonModalSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetModifier: Modifier = Modifier,
    subtitle: String? = null,
    trailingActionText: String? = null,
    trailingActionDestructive: Boolean = false,
    onTrailingActionClick: (() -> Unit)? = null,
    showCloseButton: Boolean = true,
    showDragHandle: Boolean = true,
    enableBackHandler: Boolean = true,
    scrimTestTag: String? = null,
    closeTestTag: String? = null,
    containerColor: Color = LocalAntigravityColors.current.surfaceSheetContainer,
    contentPadding: PaddingValues = PaddingValues(
        start = LocalPocketIonStyle.current.spacing.s12,
        end = LocalPocketIonStyle.current.spacing.s12,
        bottom = LocalPocketIonStyle.current.spacing.s24,
    ),
    animated: Boolean = true,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    headerTrailingContent: (@Composable RowScope.() -> Unit)? = null,
    alignHeaderToContentEdge: Boolean = false,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier,
        sheetModifier = sheetModifier,
        scrimTestTag = scrimTestTag,
        enableBackHandler = enableBackHandler,
        showDragHandle = showDragHandle,
        containerColor = containerColor,
        shadowElevation = 0.dp,
        backdrop = backdrop,
        animated = animated,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.s14),
        ) {
            PocketIonSheetHeader(
                title = title,
                subtitle = subtitle,
                trailingActionText = trailingActionText,
                trailingActionDestructive = trailingActionDestructive,
                onTrailingActionClick = onTrailingActionClick,
                showCloseButton = showCloseButton,
                onClose = onDismiss,
                closeTestTag = closeTestTag,
                trailingContent = headerTrailingContent,
                alignToContentEdge = alignHeaderToContentEdge,
            )

            content()

            if (footer != null) {
                footer()
            }
        }
    }
}

/**
 * Reusable floating popup menu surface (Board 057 Running Send Menu, overflow & sort menus)
 * rendered on [AntigravityMaterialElevatedPopupSurface] with optional section caption header.
 */
@Composable
fun PocketIonFloatingMenu(
    modifier: Modifier = Modifier,
    headerTitle: String? = null,
    cornerRadius: Dp = LocalPocketIonStyle.current.radii.lg16,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    AntigravityMaterialElevatedPopupSurface(
        modifier = modifier,
        cornerRadius = cornerRadius,
        containerColor = colors.surfaceMenu,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.s8),
        ) {
            if (!headerTitle.isNullOrBlank()) {
                Text(
                    text = headerTitle,
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        start = spacing.s16,
                        end = spacing.s16,
                        top = spacing.s4,
                        bottom = spacing.s8,
                    ),
                )
            }
            content()
        }
    }
}

/**
 * Standardized `56dp` row inside [PocketIonFloatingMenu] (Board 057: leading `22dp` icon, title +
 * optional subtitle, active selection highlight, trailing checkmark, or destructive coral styling).
 */
@Composable
fun PocketIonFloatingMenuRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    selected: Boolean = false,
    isDestructive: Boolean = false,
    enabled: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    val rowBg = if (selected) {
        colors.inkReading.copy(alpha = if (colors.isDark) 0.08f else 0.06f)
    } else {
        Color.Transparent
    }
    val fgColor = when {
        !enabled -> colors.inkMuted
        isDestructive -> colors.destructiveForeground
        else -> colors.inkReading
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
            .background(rowBg)
            .antigravityTactilePress(
                interactionSource = interactionSource,
                pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = spacing.s16, vertical = spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s14),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(style.iconSizes.composer),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = title,
                style = style.typography.rowTitle.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = fgColor,
                maxLines = 1,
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
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = colors.inkReading,
                modifier = Modifier.size(style.iconSizes.toolbar),
            )
        }
    }
}
