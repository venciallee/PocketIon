package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.ConversationMenuGroup
import dev.antigravity.shared.model.ConversationMenuIconKey
import dev.antigravity.shared.model.ConversationMenuItem
import dev.antigravity.shared.model.ConversationMenuItemId
import dev.antigravity.shared.model.ForkConversationTarget

/**
 * Unified Material 3 [DropdownMenu] rendered directly from [ConversationMenuModel.build].
 * Used for both Chat `⋮` overflow and Home row long-press.
 *
 * Rows are fixed while the menu is open. Live updates add and remove rows (Stop when a turn ends,
 * Fork once a reply finishes), and a row that moves under a pressed finger loses the tap.
 */
@Composable
fun ConversationMenuDropdown(
    expanded: Boolean,
    groups: List<ConversationMenuGroup>,
    isChinese: Boolean,
    onDismissRequest: () -> Unit,
    menuTestTag: String = "chat-more-menu",
    onStop: () -> Unit = {},
    onOverview: () -> Unit = {},
    onPinToggle: () -> Unit = {},
    onUnreadToggle: () -> Unit = {},
    onRename: () -> Unit = {},
    onFork: (ForkConversationTarget) -> Unit = {},
    onBackgroundTasks: () -> Unit = {},
    onCopyId: () -> Unit = {},
    onArchiveToggle: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var isForkSubmenuExpanded by remember(expanded) { mutableStateOf(false) }
    val openGroups = remember(expanded) { groups }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = {
            isForkSubmenuExpanded = false
            onDismissRequest()
        },
        containerColor = colors.surfacePopover,
        shape = RoundedCornerShape(style.radii.lg16),
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 8.dp,
        modifier = Modifier
            .widthIn(min = 236.dp)
            .testTag(menuTestTag),
    ) {
        openGroups.forEachIndexed { groupIndex, group ->
            if (groupIndex > 0) {
                HorizontalDivider(
                    color = colors.subtleDivider,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            group.items.forEach { item ->
                val label = item.localizedLabel(isChinese)
                val contentColor = if (item.isDestructive) colors.destructiveForeground else colors.inkReading
                val iconTint = if (item.isDestructive) colors.destructiveForeground else colors.inkSecondary

                if (item.submenu.isNotEmpty()) {
                    Box {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    style = style.typography.rowTitle,
                                    color = contentColor,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = item.iconKey.toMaterialIcon(),
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            enabled = item.enabled,
                            onClick = { isForkSubmenuExpanded = true },
                            modifier = Modifier.testTag(item.testTag()),
                        )

                        DropdownMenu(
                            expanded = isForkSubmenuExpanded,
                            onDismissRequest = { isForkSubmenuExpanded = false },
                            containerColor = colors.surfacePopover,
                            shape = RoundedCornerShape(style.radii.lg16),
                            border = BorderStroke(1.dp, colors.cardBorder),
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .widthIn(min = 212.dp)
                                .testTag("chat-menu-fork-submenu"),
                        ) {
                            item.submenu.forEach { subItem ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = subItem.localizedLabel(isChinese),
                                            style = style.typography.rowTitle,
                                            color = colors.inkReading,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = subItem.iconKey.toMaterialIcon(),
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    },
                                    enabled = subItem.enabled,
                                    onClick = {
                                        isForkSubmenuExpanded = false
                                        onDismissRequest()
                                        subItem.forkTarget?.let(onFork)
                                    },
                                    modifier = Modifier.testTag("chat-menu-fork-${subItem.id}"),
                                )
                            }
                        }
                    }
                } else {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = label,
                                style = style.typography.rowTitle,
                                color = contentColor,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = item.iconKey.toMaterialIcon(),
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(22.dp),
                            )
                        },
                        trailingIcon = item.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                            {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    subtitle.split(" ").forEach { part ->
                                        val partColor = when {
                                            part.startsWith("+") -> colors.diffAdditionText
                                            part.startsWith("\u2212") || part.startsWith("-") -> colors.diffDeletionText
                                            else -> colors.inkSecondary
                                        }
                                        Text(
                                            text = part,
                                            style = style.typography.mono.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = partColor,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        },
                        enabled = item.enabled,
                        onClick = {
                            isForkSubmenuExpanded = false
                            onDismissRequest()
                            when (item.id) {
                                ConversationMenuItemId.STOP -> if (groups.stillOffer(item)) onStop()
                                ConversationMenuItemId.OVERVIEW -> onOverview()
                                ConversationMenuItemId.PIN_TOGGLE -> if (groups.stillOffer(item)) onPinToggle()
                                ConversationMenuItemId.UNREAD_TOGGLE -> if (groups.stillOffer(item)) onUnreadToggle()
                                ConversationMenuItemId.RENAME -> onRename()
                                ConversationMenuItemId.FORK -> Unit
                                ConversationMenuItemId.BACKGROUND_TASKS -> onBackgroundTasks()
                                ConversationMenuItemId.COPY_ID -> onCopyId()
                                ConversationMenuItemId.ARCHIVE_TOGGLE -> if (groups.stillOffer(item)) onArchiveToggle()
                                ConversationMenuItemId.DELETE -> onDelete()
                            }
                        },
                        modifier = Modifier.testTag(item.testTag()),
                    )
                }
            }
        }
    }
}

/**
 * False once a live update already did what [row] says (pinned elsewhere, turn ended). Running it
 * then would reverse the toggle, or mark a finished turn as cancelled.
 */
private fun List<ConversationMenuGroup>.stillOffer(row: ConversationMenuItem): Boolean =
    any { group -> group.items.any { it.id == row.id && it.iconKey == row.iconKey } }

private fun ConversationMenuIconKey.toMaterialIcon(): ImageVector = when (this) {
    ConversationMenuIconKey.STOP -> Icons.Rounded.StopCircle
    ConversationMenuIconKey.OVERVIEW -> Icons.Rounded.Difference
    ConversationMenuIconKey.PIN, ConversationMenuIconKey.UNPIN -> Icons.Rounded.PushPin
    ConversationMenuIconKey.UNREAD -> Icons.Rounded.MarkChatUnread
    ConversationMenuIconKey.READ -> Icons.Rounded.MarkChatRead
    ConversationMenuIconKey.RENAME -> Icons.Rounded.Edit
    ConversationMenuIconKey.FORK, ConversationMenuIconKey.FORK_NEW_WORKTREE -> Icons.Rounded.ForkLeft
    ConversationMenuIconKey.FORK_CURRENT_FOLDER -> Icons.Rounded.FolderOpen
    ConversationMenuIconKey.BACKGROUND_TASKS -> Icons.Rounded.Terminal
    ConversationMenuIconKey.COPY_ID -> Icons.Rounded.ContentCopy
    ConversationMenuIconKey.ARCHIVE -> Icons.Rounded.Archive
    ConversationMenuIconKey.UNARCHIVE -> Icons.Rounded.Unarchive
    ConversationMenuIconKey.DELETE -> Icons.Rounded.DeleteOutline
}

private fun ConversationMenuItem.testTag(): String = when (id) {
    ConversationMenuItemId.STOP -> "chat-menu-stop"
    ConversationMenuItemId.OVERVIEW -> "btn-chat-overview"
    ConversationMenuItemId.PIN_TOGGLE -> "chat-menu-pin"
    ConversationMenuItemId.UNREAD_TOGGLE -> "chat-menu-unread"
    ConversationMenuItemId.RENAME -> "chat-menu-rename"
    ConversationMenuItemId.FORK -> "chat-menu-fork"
    ConversationMenuItemId.BACKGROUND_TASKS -> "chat-menu-background-tasks"
    ConversationMenuItemId.COPY_ID -> "chat-menu-copy-id"
    ConversationMenuItemId.ARCHIVE_TOGGLE -> "chat-menu-archive"
    ConversationMenuItemId.DELETE -> "chat-menu-delete"
}
