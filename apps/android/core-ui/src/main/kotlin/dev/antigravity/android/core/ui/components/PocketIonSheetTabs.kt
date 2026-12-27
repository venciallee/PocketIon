package dev.antigravity.android.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec

/**
 * One tab over a sheet's list.
 *
 * @param label "Docs 3", or only "Docs" when it is asked without its number. TalkBack always hears the number.
 */
class SheetTab<T>(val value: T, val tag: String, val label: (showsCount: Boolean) -> String)

/** Tabs over a sheet's list: Material's filter chips (`v2-and-artifacts`). With large text the numbers go first, then they scroll. */
fun <T> SheetListScope.tabs(
    tabs: List<SheetTab<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    tag: String,
) {
    strip(key = tag, modifier = Modifier.testTag(tag)) {
        val showsCount = !isLargeText()
        tabs.forEach { tab ->
            SheetTabChip(
                label = tab.label(showsCount),
                spoken = tab.label(true),
                isSelected = tab.value == selected,
                onClick = { onSelect(tab.value) },
                modifier = Modifier.testTag(tab.tag),
            )
        }
    }
}

@Composable
private fun SheetTabChip(label: String, spoken: String, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        targetValue = if (isSelected) colors.surfaceActiveTab else Color.Transparent,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "sheetTabFill",
    )
    val line by animateColorAsState(
        targetValue = if (isSelected) Color.Transparent else colors.cardBorder,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "sheetTabLine",
    )
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(style.radii.chip),
        color = fill,
        border = BorderStroke(style.metrics.dividerThickness, line),
        modifier = modifier
            .antigravityTactilePress(interactionSource = interactionSource)
            .semantics {
                role = Role.Tab
                selected = isSelected
                if (spoken != label) contentDescription = spoken
            },
    ) {
        Row(
            modifier = Modifier.heightIn(min = UeSpec.Sheet.TABS.dp).padding(horizontal = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            if (isSelected) {
                Icon(LineGlyphs.Tick, null, Modifier.size(style.iconSizes.row), colors.inkReading)
            }
            Text(
                text = label,
                style = style.typography.labelLarge,
                color = if (isSelected) colors.inkReading else colors.inkSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
