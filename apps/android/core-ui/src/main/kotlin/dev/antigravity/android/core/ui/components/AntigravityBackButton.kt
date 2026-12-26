package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines

/**
 * Reusable native Material 3 navigation back button for pushed secondary screens.
 *
 * Follows Material 3 Top App Bar guidelines (`v2-ds-standard`):
 * - Guaranteed `48dp × 48dp` minimum touch target (`metrics.minTouchTarget`)
 * - Native circular Material 3 [IconButton] state layer and ripple with tactile press feedback
 * - RTL-mirrored `24dp` (`iconSizes.androidBar`) [Icons.AutoMirrored.Rounded.ArrowBack] tinted in `inkReading`
 */
@Composable
fun AntigravityBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = tr("Back", "返回"),
    tint: Color = LocalAntigravityColors.current.inkReading,
) {
    val style = LocalPocketIonStyle.current
    PocketIonTopBarIconButton(
        icon = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        tint = tint,
        iconSize = style.iconSizes.androidBar,
    )
}

/**
 * Standardized `48×48dp` circular Material 3 Top App Bar icon button (`v2-ds-standard` + Android boards)
 * with tactile press feedback honoring `LocalReducedMotion`.
 */
@Composable
fun PocketIonTopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalAntigravityColors.current.inkReading,
    iconSize: Dp = LocalPocketIonStyle.current.iconSizes.composer,
    enabled: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .defaultMinSize(
                minWidth = style.metrics.minTouchTarget,
                minHeight = style.metrics.minTouchTarget,
            )
            .antigravityTactilePress(interactionSource = interactionSource),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Standardized Material 3 Top App Bar (`64dp` height, `titleLarge 22/28`, optional subtitle,
 * `48dp` navigation icon and trailing actions) aligned with `v2-ds-standard` and Android Boards 027/051/133.
 */
@Composable
fun PocketIonTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    onNavigateBack: (() -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    /** More than one where the title may not be cut with large text. */
    titleMaxLines: Int = 1,
    /** In the place of [subtitle] when the second line is more than words. */
    subtitleContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = style.metrics.minTouchTarget + spacing.s16)
            .padding(horizontal = spacing.s4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s4),
    ) {
        when {
            navigationIcon != null -> navigationIcon()
            onNavigateBack != null -> AntigravityBackButton(onClick = onNavigateBack)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(
                    start = if (navigationIcon == null && onNavigateBack == null) spacing.s12 else 0.dp,
                    end = spacing.s4,
                ),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = style.typography.titleLarge.copy(lineHeight = TITLE_LINE).wholeLines(),
                color = colors.inkReading,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitleContent != null) {
                subtitleContent()
            } else if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = style.typography.bodyMedium.wholeLines(),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        actions()
    }
}

private val TITLE_LINE = 30.sp
