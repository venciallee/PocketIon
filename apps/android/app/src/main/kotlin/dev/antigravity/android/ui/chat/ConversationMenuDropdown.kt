package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonMenuDivider
import dev.antigravity.android.core.ui.components.PocketIonMenuItem
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.ConversationMenuGroup
import dev.antigravity.shared.model.ConversationMenuGroupId
import dev.antigravity.shared.model.ConversationMenuIconKey
import dev.antigravity.shared.model.ConversationMenuItem
import dev.antigravity.shared.model.ConversationMenuItemId
import dev.antigravity.shared.model.ForkConversationTarget

private val ChatMenuWidth = 264.dp
private val RowMenuWidth = 250.dp
private val ForkMenuWidth = 236.dp

/**
 * The conversation menu, drawn from [ConversationMenuModel.build]: the chat's `⋮` and a long press on a Home or sidebar
 * row show the same rows in the same order, with a line between the groups.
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
    offset: DpOffset = DpOffset.Zero,
    onStop: () -> Unit = {},
    onOverview: () -> Unit = {},
    onSyncToNotebookLm: () -> Unit = {},
    onPinToggle: () -> Unit = {},
    onUnreadToggle: () -> Unit = {},
    onRename: () -> Unit = {},
    onFork: (ForkConversationTarget) -> Unit = {},
    onBackgroundTasks: () -> Unit = {},
    onCopyId: () -> Unit = {},
    onArchiveToggle: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    val haptics = rememberAntigravityHaptics()
    var isForkSubmenuExpanded by remember(expanded) { mutableStateOf(false) }
    val openGroups = remember(expanded) { groups }
    val isChatMenu = openGroups.any { group -> group.id == ConversationMenuGroupId.LOOK }
    fun dismiss() {
        isForkSubmenuExpanded = false
        onDismissRequest()
    }

    PocketIonDropdownMenu(
        expanded = expanded,
        onDismissRequest = ::dismiss,
        width = if (isChatMenu) ChatMenuWidth else RowMenuWidth,
        offset = offset,
        modifier = Modifier.testTag(menuTestTag),
    ) {
        openGroups.forEachIndexed { groupIndex, group ->
            if (groupIndex > 0) PocketIonMenuDivider(Modifier.testTag("conversation-menu-divider-$groupIndex"))
            group.items.forEach { item ->
                if (item.submenu.isNotEmpty()) {
                    ForkMenuItem(
                        item = item,
                        isChinese = isChinese,
                        isSubmenuExpanded = isForkSubmenuExpanded,
                        onSubmenuExpandedChange = { isForkSubmenuExpanded = it },
                        onFork = { target ->
                            dismiss()
                            onFork(target)
                        },
                    )
                } else {
                    PocketIonMenuItem(
                        label = item.localizedLabel(isChinese),
                        icon = item.iconKey.toGlyph(),
                        isDestructive = item.isDestructive,
                        enabled = item.enabled,
                        trailing = item.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle -> { MenuItemDetail(subtitle) } },
                        onClick = {
                            dismiss()
                            when (item.id) {
                                ConversationMenuItemId.STOP -> if (groups.stillOffer(item)) {
                                    haptics.sent()
                                    onStop()
                                }
                                ConversationMenuItemId.OVERVIEW -> onOverview()
                                ConversationMenuItemId.SYNC_TO_NOTEBOOK_LM -> onSyncToNotebookLm()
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

/** `Fork ›` and the menu it opens. */
@Composable
private fun ForkMenuItem(
    item: ConversationMenuItem,
    isChinese: Boolean,
    isSubmenuExpanded: Boolean,
    onSubmenuExpandedChange: (Boolean) -> Unit,
    onFork: (ForkConversationTarget) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Box {
        PocketIonMenuItem(
            label = item.localizedLabel(isChinese),
            icon = item.iconKey.toGlyph(),
            enabled = item.enabled,
            trailing = {
                Icon(
                    imageVector = LineGlyphs.ChevronRight,
                    contentDescription = null,
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.toolbar),
                )
            },
            onClick = { onSubmenuExpandedChange(true) },
            modifier = Modifier.testTag(item.testTag()),
        )
        PocketIonDropdownMenu(
            expanded = isSubmenuExpanded,
            onDismissRequest = { onSubmenuExpandedChange(false) },
            width = ForkMenuWidth,
            modifier = Modifier.testTag("chat-menu-fork-submenu"),
        ) {
            item.submenu.forEach { subItem ->
                PocketIonMenuItem(
                    label = subItem.localizedLabel(isChinese),
                    icon = subItem.iconKey.toGlyph(),
                    enabled = subItem.enabled,
                    onClick = {
                        onSubmenuExpandedChange(false)
                        subItem.forkTarget?.let(onFork)
                    },
                    modifier = Modifier.testTag("chat-menu-fork-${subItem.id}"),
                )
            }
        }
    }
}

/** `+128 −14`, as plain grey text: the page it opens is where the colours mean something. */
@Composable
private fun MenuItemDetail(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.mono14,
        color = style.colors.inkSecondary,
        maxLines = 1,
    )
}

/**
 * False once a live update already did what [row] says (pinned elsewhere, turn ended). Running it
 * then would reverse the toggle, or mark a finished turn as cancelled.
 */
private fun List<ConversationMenuGroup>.stillOffer(row: ConversationMenuItem): Boolean =
    any { group -> group.items.any { it.id == row.id && it.iconKey == row.iconKey } }

private fun ConversationMenuIconKey.toGlyph(): ImageVector = when (this) {
    ConversationMenuIconKey.STOP -> LineGlyphs.Stop
    ConversationMenuIconKey.OVERVIEW -> LineGlyphs.Changes
    ConversationMenuIconKey.NOTEBOOK -> LineGlyphs.Notebook
    ConversationMenuIconKey.PIN, ConversationMenuIconKey.UNPIN -> LineGlyphs.Pin
    ConversationMenuIconKey.UNREAD -> LineGlyphs.Unread
    ConversationMenuIconKey.READ -> LineGlyphs.Read
    ConversationMenuIconKey.RENAME -> LineGlyphs.Edit
    ConversationMenuIconKey.FORK, ConversationMenuIconKey.FORK_NEW_WORKTREE -> ChatGlyphs.Branch
    ConversationMenuIconKey.FORK_CURRENT_FOLDER -> LineGlyphs.Folder
    ConversationMenuIconKey.BACKGROUND_TASKS -> LineGlyphs.Terminal
    ConversationMenuIconKey.COPY_ID -> LineGlyphs.Copy
    ConversationMenuIconKey.ARCHIVE, ConversationMenuIconKey.UNARCHIVE -> LineGlyphs.Archive
    ConversationMenuIconKey.DELETE -> LineGlyphs.Trash
}

private fun ConversationMenuItem.testTag(): String = when (id) {
    ConversationMenuItemId.STOP -> "chat-menu-stop"
    ConversationMenuItemId.OVERVIEW -> "btn-chat-overview"
    ConversationMenuItemId.SYNC_TO_NOTEBOOK_LM -> "chat-menu-sync-notebooklm"
    ConversationMenuItemId.PIN_TOGGLE -> "chat-menu-pin"
    ConversationMenuItemId.UNREAD_TOGGLE -> "chat-menu-unread"
    ConversationMenuItemId.RENAME -> "chat-menu-rename"
    ConversationMenuItemId.FORK -> "chat-menu-fork"
    ConversationMenuItemId.BACKGROUND_TASKS -> "chat-menu-background-tasks"
    ConversationMenuItemId.COPY_ID -> "chat-menu-copy-id"
    ConversationMenuItemId.ARCHIVE_TOGGLE -> "chat-menu-archive"
    ConversationMenuItemId.DELETE -> "chat-menu-delete"
}
