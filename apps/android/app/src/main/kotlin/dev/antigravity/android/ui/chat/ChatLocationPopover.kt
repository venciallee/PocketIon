package dev.antigravity.android.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonFloatingMenu
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.ApprovalDisplayFormatter

private const val VALUE_MAX_LINES = 3
private val PopoverWidth = 304.dp
private val RowMinHeight = 60.dp
private val RowIconSize = 20.dp
private val CopyGlyphSize = 18.dp
private val HostDotSize = 7.dp

/** What one conversation runs on, already in words. */
internal data class ChatLocation(
    val hostName: String,
    val hostStatus: String,
    val hostSlot: PocketIonAccentSlot,
    val isCloud: Boolean,
    val projectLabel: String,
    /** What a tap copies. The row shows it with the home folder shortened to `~`. */
    val workspacePath: String,
    val branchLabel: String,
)

private enum class CopiedValue { PATH, BRANCH }

/**
 * Where this conversation runs: the computer, the project's folder and the branch as three even rows. The folder and the
 * branch show in full; a tap copies them and the copy mark becomes a check. Reconnect joins them while the computer
 * cannot be reached.
 */
@Composable
internal fun ChatLocationPopover(
    location: ChatLocation,
    /** `null` while the computer can be reached. */
    onReconnect: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf<CopiedValue?>(null) }
    PocketIonFloatingMenu(
        cornerRadius = style.radii.lg16,
        modifier = modifier
            .width(PopoverWidth)
            .testTag("chat-host-info-popover"),
    ) {
        LocationHostRow(location)
        LocationDivider()
        if (location.workspacePath.isBlank()) {
            LocationRow(icon = SolidGlyphs.Folder) { LocationTitle(location.projectLabel) }
        } else {
            LocationCopyRow(
                icon = SolidGlyphs.Folder,
                title = location.projectLabel,
                value = ApprovalDisplayFormatter.abbreviateHomePath(location.workspacePath),
                valueTestTag = "chat-host-popover-path",
                actionLabel = tr("Copy path", "复制路径"),
                isCopied = copied == CopiedValue.PATH,
                onClick = {
                    clipboard.setText(AnnotatedString(location.workspacePath))
                    copied = CopiedValue.PATH
                },
                modifier = Modifier.testTag("btn-host-popover-copy-path"),
            )
        }
        if (location.branchLabel.isNotBlank()) {
            LocationDivider()
            LocationCopyRow(
                icon = ChatGlyphs.Branch,
                title = tr("Branch", "分支"),
                value = location.branchLabel,
                valueTestTag = "chat-host-popover-branch",
                actionLabel = tr("Copy branch", "复制分支名"),
                isCopied = copied == CopiedValue.BRANCH,
                onClick = {
                    clipboard.setText(AnnotatedString(location.branchLabel))
                    copied = CopiedValue.BRANCH
                },
                modifier = Modifier.testTag("btn-host-popover-copy-branch"),
            )
        }
        if (onReconnect != null) {
            LocationDivider()
            LocationReconnectRow(onReconnect)
        }
    }
}

@Composable
private fun LocationHostRow(location: ChatLocation) {
    val style = LocalPocketIonStyle.current
    LocationRow(icon = if (location.isCloud) SolidGlyphs.Cloud else SolidGlyphs.Laptop) {
        LocationTitle(location.hostName, maxLines = 2, modifier = Modifier.testTag("chat-host-popover-hostname"))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
        ) {
            StatusDot(color = location.hostSlot.fillColor(style.colors), size = HostDotSize, glow = false)
            Text(
                text = location.hostStatus,
                style = style.typography.bodySmall,
                color = location.hostSlot.textColor(style.colors),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LocationReconnectRow(onReconnect: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val coral = PocketIonAccentSlot.CORAL.textColor(style.colors)
    LocationRow(
        icon = LineGlyphs.Refresh,
        iconTint = coral,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onReconnect)
            .testTag("btn-host-popover-reconnect"),
    ) {
        LocationTitle(tr("Reconnect", "重新连接"), color = coral)
    }
}

@Composable
private fun LocationCopyRow(
    icon: ImageVector,
    title: String,
    value: String,
    valueTestTag: String,
    actionLabel: String,
    isCopied: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val copiedLabel = tr("Copied", "已复制")
    LocationRow(
        icon = icon,
        modifier = Modifier
            .clickable(role = Role.Button, onClickLabel = actionLabel, onClick = onClick)
            .semantics { if (isCopied) stateDescription = copiedLabel }
            .then(modifier),
        trailing = {
            Icon(
                imageVector = if (isCopied) LineGlyphs.Tick else LineGlyphs.Copy,
                contentDescription = null,
                tint = if (isCopied) PocketIonAccentSlot.EMERALD.fillColor(colors) else colors.inkMuted,
                modifier = Modifier.size(CopyGlyphSize),
            )
        },
    ) {
        LocationTitle(title)
        Text(
            text = value,
            style = style.typography.mono12,
            color = colors.inkSecondary,
            maxLines = VALUE_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(valueTestTag),
        )
    }
}

@Composable
private fun LocationTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalPocketIonStyle.current.colors.inkReading,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        style = LocalPocketIonStyle.current.typography.titleSmall,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun LocationRow(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    iconTint: Color = LocalPocketIonStyle.current.colors.inkSecondary,
    trailing: (@Composable () -> Unit)? = null,
    lines: @Composable ColumnScope.() -> Unit,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .heightIn(min = RowMinHeight)
            .padding(horizontal = spacing.s16, vertical = spacing.s10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(RowIconSize))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
            content = lines,
        )
        trailing?.invoke()
    }
}

/** From the text on, so the icons read as one column. */
@Composable
private fun LocationDivider() {
    val style = LocalPocketIonStyle.current
    HorizontalDivider(
        thickness = style.metrics.dividerThickness,
        color = style.colors.subtleDivider,
        modifier = Modifier.padding(start = style.spacing.s16 + RowIconSize + style.spacing.s12),
    )
}
