package dev.antigravity.android.ui.projects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec

/** Where we are in the folders, from the top down. A tap on one above goes there; the last one is where we are. */
internal fun SheetListScope.folderCrumbs(labels: List<String>, tag: String, itemTag: (Int) -> String, onOpen: (Int) -> Unit) {
    if (labels.isEmpty()) return
    strip(key = "crumbs", modifier = Modifier.testTag(tag)) {
        labels.forEachIndexed { index, label ->
            if (index > 0) {
                val style = LocalPocketIonStyle.current
                Icon(LineGlyphs.ChevronRight, null, Modifier.size(style.iconSizes.badge), style.colors.inkMuted)
            }
            if (index == labels.lastIndex) {
                CurrentCrumb(label, Modifier.testTag(itemTag(index)))
            } else {
                CrumbButton(label, { onOpen(index) }, Modifier.testTag(itemTag(index)))
            }
        }
    }
}

@Composable
private fun CrumbButton(label: String, onClick: () -> Unit, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(style.radii.chip),
        color = Color.Transparent,
        border = BorderStroke(style.metrics.dividerThickness, style.colors.cardBorder),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.heightIn(min = UeSpec.Sheet.TABS.dp).padding(horizontal = style.spacing.s12),
            contentAlignment = Alignment.Center,
        ) { CrumbText(label, style.colors.inkSecondary) }
    }
}

/** Only a text: there is nothing to tap where we are already. */
@Composable
private fun CurrentCrumb(label: String, modifier: Modifier) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(label) { requester.bringIntoView() }
    CrumbText(
        label = label,
        color = LocalPocketIonStyle.current.colors.inkReading,
        modifier = modifier.bringIntoViewRequester(requester),
        weight = FontWeight.SemiBold,
    )
}

@Composable
private fun CrumbText(label: String, color: Color, modifier: Modifier = Modifier, weight: FontWeight? = null) {
    Text(
        text = label,
        style = LocalPocketIonStyle.current.typography.mono12.let { if (weight == null) it else it.copy(fontWeight = weight) },
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
