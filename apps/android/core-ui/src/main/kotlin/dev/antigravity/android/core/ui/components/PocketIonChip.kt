package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle

/**
 * The boards' chip: 32dp high, 8dp corners, a thin border, or a fill when [selected].
 * It lays out at 32dp; Compose still answers a touch in the 48dp around it.
 */
@Composable
fun PocketIonChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = LocalPocketIonStyle.current.metrics.filterPillHorizontalPadding),
    content: @Composable RowScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = style.metrics.filterPillHeight),
        shape = RoundedCornerShape(style.radii.sm8),
        color = if (selected) colors.tonalButtonBackground else Color.Transparent,
        contentColor = colors.inkReading,
        border = if (selected) null else BorderStroke(style.metrics.dividerThickness, colors.outlineControl),
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
            content = content,
        )
    }
}
