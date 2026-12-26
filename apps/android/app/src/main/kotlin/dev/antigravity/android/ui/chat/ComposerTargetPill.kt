package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr

/** What a new message goes to, above the composer: project and branch on Home, project and computer on a new page. */
@Composable
internal fun ComposerTargetPill(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mark: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(style.radii.chip),
        color = Color.Transparent,
        border = BorderStroke(style.metrics.dividerThickness, style.colors.cardBorder),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .testTag("composer-target-pill")
                .heightIn(min = style.metrics.filterPillHeight)
                .padding(start = spacing.s8, end = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            mark()
            Text(
                text = title,
                style = style.typography.labelLarge,
                color = style.colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = LineGlyphs.ChevronDown,
                contentDescription = null,
                tint = style.colors.inkSecondary,
                modifier = Modifier.size(spacing.s16),
            )
        }
    }
}

@Composable
internal fun ComposerProjectMark(hasProject: Boolean, isCloud: Boolean = false) {
    val style = LocalPocketIonStyle.current
    Icon(
        imageVector = when {
            !hasProject -> Icons.Rounded.FolderOff
            isCloud -> SolidGlyphs.Cloud
            else -> LineGlyphs.Folder
        },
        contentDescription = when {
            // The title says it.
            !hasProject -> null
            isCloud -> tr("Cloud project", "云端项目")
            else -> tr("Local project", "本地项目")
        },
        tint = if (hasProject && isCloud) style.colors.slotIonBlue else style.colors.inkSecondary,
        modifier = Modifier.size(style.iconSizes.row),
    )
}
