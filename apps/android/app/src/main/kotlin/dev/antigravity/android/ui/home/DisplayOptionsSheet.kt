package dev.antigravity.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSheetHeader
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.DisplayGroupBy

/**
 * Board 029 (`v2-and-display-options.png`): Android 16 Material 3 Expressive Display Options
 * modal bottom sheet over dimmed Sidebar Drawer backdrop, featuring `Group by` and `Sort by`
 * M3 segmented pill controls (`PocketIonSegmentedControl`) and segmented switch cards with
 * Emerald active tracks (`switchActiveTrack`).
 */
@Composable
fun DisplayOptionsOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialSortMenuExpanded: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    PocketIonModalSheet(
        title = tr("Display options", "显示选项"),
        onDismiss = onDismiss,
        trailingActionText = tr("Done", "完成"),
        onTrailingActionClick = onDismiss,
        showCloseButton = false,
        modifier = modifier.background(colors.canvasObsidian),
        sheetModifier = Modifier.testTag("display-options-sheet"),
        scrimTestTag = "display-options-scrim",
        contentPadding = PaddingValues(
            start = spacing.s16,
            end = spacing.s16,
            bottom = spacing.s24,
        ),
        backdrop = {
            AgentsSidebarDrawerOverlay(
                coordinator = coordinator,
                onDismiss = {},
                onNewConversation = {},
                onOpenAutomations = {},
                onOpenCustomizations = {},
                onOpenDisplayOptions = {},
                onOpenNewProject = {},
                onOpenConversation = {},
                onLongPressConversation = {},
                onOpenSettings = {},
                modifier = Modifier.fillMaxSize(),
            )
        },
    ) {
        DisplayOptionsSheetBody(
            coordinator = coordinator,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Backward-compatible sheet content entry point used by both [DisplayOptionsOverlayScreen]
 * and embedded drawer modal sheets in [AntigravityAppRoot].
 */
@Composable
fun DisplayOptionsSheetContent(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    sortMenuExpanded: Boolean = false,
    onSortMenuExpandedChange: (Boolean) -> Unit = {},
    defaultAutoPinChecked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = spacing.s16,
                end = spacing.s16,
                bottom = spacing.s24,
            ),
        verticalArrangement = Arrangement.spacedBy(spacing.s16),
    ) {
        PocketIonSheetHeader(
            title = tr("Display options", "显示选项"),
            trailingActionText = tr("Done", "完成"),
            onTrailingActionClick = onDismiss,
            showCloseButton = false,
            onClose = onDismiss,
        )
        DisplayOptionsSheetBody(
            coordinator = coordinator,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun DisplayOptionsSheetBody(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val options = workspaceState.displayOptions
    val unreadCount = remember(syncState.summaries) {
        syncState.summaries.count { it.isUnread }
    }

    val labelProject = tr("Project", "项目")
    val labelHost = tr("Host", "主机")
    val labelNone = tr("None", "不分组")
    val labelUpdated = tr("Updated", "最近更新")
    val labelCreated = tr("Created", "创建时间")
    val labelTitle = tr("Title", "标题")

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = colors.monochromeCtaForeground,
        checkedTrackColor = colors.switchActiveTrack,
        checkedBorderColor = colors.switchActiveTrack,
        uncheckedThumbColor = colors.inkSecondary,
        uncheckedTrackColor = colors.surfaceWell,
        uncheckedBorderColor = colors.cardBorder,
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.s16),
    ) {
        // Section 1: Group by (`Project` | `Host` | `None`)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Text(
                text = tr("Group by", "分组方式"),
                style = style.typography.titleSmall,
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = spacing.s4),
            )
            PocketIonSegmentedControl(
                options = listOf(
                    DisplayGroupBy.PROJECT,
                    DisplayGroupBy.HOST,
                    DisplayGroupBy.NONE,
                ),
                selectedOption = options.groupBy,
                labelFor = { groupBy ->
                    when (groupBy) {
                        DisplayGroupBy.PROJECT -> labelProject
                        DisplayGroupBy.HOST -> labelHost
                        DisplayGroupBy.NONE -> labelNone
                    }
                },
                onSelect = { next ->
                    coordinator.workspaceStore.updateDisplayOptions { it.copy(groupBy = next) }
                },
                modifier = Modifier.testTag("option-group-by"),
                optionTestTag = { groupBy -> "option-group-by-${groupBy.name.lowercase()}" },
            )
        }

        // Section 2: Sort by (`Updated` | `Created` | `Title`)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Text(
                text = tr("Sort by", "排序方式"),
                style = style.typography.titleSmall,
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = spacing.s4),
            )
            PocketIonSegmentedControl(
                options = listOf(
                    ConversationSortField.LAST_UPDATED,
                    ConversationSortField.DATE_CREATED,
                    ConversationSortField.TITLE,
                ),
                selectedOption = options.sortBy,
                labelFor = { sortField ->
                    when (sortField) {
                        ConversationSortField.LAST_UPDATED -> labelUpdated
                        ConversationSortField.DATE_CREATED -> labelCreated
                        ConversationSortField.TITLE -> labelTitle
                    }
                },
                onSelect = { next ->
                    coordinator.workspaceStore.updateDisplayOptions { it.copy(sortBy = next) }
                },
                modifier = Modifier.testTag("option-sort-by"),
                optionTestTag = { sortField -> "option-sort-by-${sortField.name.lowercase()}" },
            )
        }

        // Section 3: Segmented 2-row M3 Expressive toggle stack (`2dp` gap, `20dp/4dp` corners)
        PocketIonSegmentedGroup {
            PocketIonListRow(
                title = tr("Auto pin", "自动置顶"),
                subtitle = tr("Pin a conversation when you message it", "发送消息后自动置顶该会话"),
                rhythm = PocketIonRowRhythm.ANDROID_M3,
                segmentPosition = PocketIonSegmentedPosition.TOP,
                onClick = {
                    coordinator.workspaceStore.updateDisplayOptions {
                        it.copy(autoPinOnMessage = !it.autoPinOnMessage)
                    }
                },
                trailingContent = {
                    Switch(
                        checked = options.autoPinOnMessage,
                        onCheckedChange = { checked ->
                            coordinator.workspaceStore.updateDisplayOptions {
                                it.copy(autoPinOnMessage = checked)
                            }
                        },
                        modifier = Modifier.testTag("switch-auto-pin"),
                        colors = switchColors,
                    )
                },
            )
            PocketIonListRow(
                title = tr("Show archived", "仅看已归档"),
                rhythm = PocketIonRowRhythm.ANDROID_M3,
                segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                onClick = {
                    coordinator.workspaceStore.updateDisplayOptions {
                        it.copy(archivedOnly = !it.archivedOnly)
                    }
                },
                trailingContent = {
                    Switch(
                        checked = options.archivedOnly,
                        onCheckedChange = { checked ->
                            coordinator.workspaceStore.updateDisplayOptions {
                                it.copy(archivedOnly = checked)
                            }
                        },
                        modifier = Modifier.testTag("switch-archived-only"),
                        colors = switchColors,
                    )
                },
            )
        }

        // Unread footer utility when unread conversations exist (preserves Mark all as read)
        if (unreadCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                Text(
                    text = tr("$unreadCount unread", "$unreadCount 条未读"),
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                PocketIonSecondaryButton(
                    text = tr("Mark all as read", "全部标为已读"),
                    onClick = {
                        coordinator.markAllConversationsRead()
                        onDismiss()
                    },
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier.testTag("btn-mark-all-read"),
                )
            }
        }
    }
}
