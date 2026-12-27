package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.icons.LineGlyphs

/*
 * The one Material menu of UE v5 (`v2-and-menu-chat`, `v2-and-menu-home`): 16dp corners, 48dp rows, 22dp icons with the
 * label 12dp after them, and a line between groups.
 */

private const val MENU_DIVIDER_ALPHA = 0.10f
private const val MENU_ITEM_DISABLED_ALPHA = 0.38f
private val MenuIconSize = 22.dp

/** Material reserves this width for a leading icon. */
private val MenuIconSlot = 24.dp
private val MenuItemStartPadding = 14.dp
private val MenuItemEndPadding = 12.dp
private val MenuElevation = 8.dp


@Composable
fun PocketIonDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    /** `null` lets the longest row decide. */
    width: Dp? = null,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        containerColor = style.colors.surfaceMenu,
        shape = RoundedCornerShape(style.radii.lg16),
        shadowElevation = MenuElevation,
        modifier = modifier.then(if (width != null) Modifier.width(width) else Modifier.widthIn(min = 160.dp)),
        content = content,
    )
}

@Composable
fun PocketIonMenuItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isDestructive: Boolean = false,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val alpha = if (enabled) 1f else MENU_ITEM_DISABLED_ALPHA
    val labelColor = if (isDestructive) colors.destructiveForeground else colors.inkReading
    val iconColor = if (isDestructive) colors.destructiveForeground else colors.inkSecondary
    DropdownMenuItem(
        text = { Text(text = label, style = style.typography.bodyLarge, color = labelColor.copy(alpha = alpha)) },
        leadingIcon = icon?.let {
            {
                Box(modifier = Modifier.size(MenuIconSlot), contentAlignment = Alignment.CenterEnd) {
                    Icon(
                        imageVector = it,
                        contentDescription = null,
                        tint = iconColor.copy(alpha = alpha),
                        modifier = Modifier.size(MenuIconSize),
                    )
                }
            }
        },
        trailingIcon = trailing,
        enabled = enabled,
        onClick = onClick,
        contentPadding = PaddingValues(
            start = if (icon == null) style.spacing.s16 else MenuItemStartPadding,
            end = MenuItemEndPadding,
        ),
        modifier = modifier,
    )
}

/** A value to pick: the current one carries a check. */
@Composable
fun PocketIonChoiceMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()
    PocketIonMenuItem(
        label = label,
        trailing = if (selected) {
            {
                Icon(
                    imageVector = LineGlyphs.Tick,
                    contentDescription = tr("Selected", "已选中"),
                    tint = style.colors.slotIonBlue,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
        } else {
            null
        },
        onClick = {
            if (!selected) haptics.changed()
            onClick()
        },
        modifier = modifier,
    )
}

/** The line between two groups of a menu. */
@Composable
fun PocketIonMenuDivider(modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    HorizontalDivider(
        thickness = style.metrics.dividerThickness,
        color = style.colors.inkReading.copy(alpha = MENU_DIVIDER_ALPHA),
        modifier = modifier.padding(vertical = style.spacing.s8),
    )
}
