package dev.antigravity.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPageSectionHeader
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentDisplayOptions
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.UeWords

/** How the list of conversations is grouped and sorted, over the drawer that shows it. Every choice applies when it is tapped. */
@Composable
fun DisplayOptionsOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialSortMenuExpanded: Boolean = false,
) {
    Box(modifier = modifier.background(LocalPocketIonStyle.current.colors.canvasObsidian)) {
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
        DisplayOptionsSheet(coordinator = coordinator, onDismiss = onDismiss)
    }
}

@Composable
internal fun DisplayOptionsSheet(coordinator: AntigravityCoreCoordinator, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    val workspace by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val options = workspace.displayOptions
    val unread = remember(sync.summaries) { sync.summaries.count { it.isUnread } }
    fun change(next: (AgentDisplayOptions) -> AgentDisplayOptions) = coordinator.workspaceStore.updateDisplayOptions(next)

    PocketIonModalSheet(
        kind = SheetKind.Short,
        header = SheetHeader.Title(language.t("Display options", "显示选项")),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("display-options-sheet"),
        action = SheetAction(
            text = language.t("Reset", "重置"),
            onClick = coordinator.workspaceStore::resetDisplayOptions,
        ),
        tags = SheetTags(action = "sheet-reset-btn"),
    ) {
        item(key = "group-by") {
            Choice(
                title = tr("Group by", "分组方式"),
                options = DisplayGroupBy.entries,
                selected = options.groupBy,
                labelFor = { it.label(language) },
                onSelect = { picked -> change { it.copy(groupBy = picked) } },
                tag = "option-group-by",
            )
        }
        item(key = "sort-by") {
            Choice(
                title = tr("Sort by", "排序方式"),
                options = ConversationSortField.entries,
                selected = options.sortBy,
                labelFor = { it.label(language) },
                onSelect = { picked -> change { it.copy(sortBy = picked) } },
                tag = "option-sort-by",
            )
        }
        section(key = "options") {
            item(key = "auto-pin") {
                SwitchRow(
                    title = tr("Auto pin", "自动置顶"),
                    subtitle = UeWords.autoPinLine(LocalAppLanguage.current),
                    isOn = options.autoPinOnMessage,
                    onChange = { isOn -> change { it.copy(autoPinOnMessage = isOn) } },
                    tag = "switch-auto-pin",
                )
            }
            item(key = "archived") {
                SwitchRow(
                    title = UeWords.archivedOnly(LocalAppLanguage.current),
                    isOn = options.archivedOnly,
                    onChange = { isOn -> change { it.copy(archivedOnly = isOn) } },
                    tag = "switch-archived-only",
                )
            }
        }
        if (unread > 0) {
            section(key = "unread") {
                item(key = "mark-read") {
                    PocketIonListRow(
                        title = tr("Mark all as read", "全部标为已读"),
                        trailingValue = tr("$unread unread", "$unread 条未读"),
                        onClick = {
                            coordinator.markAllConversationsRead()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("btn-mark-all-read"),
                    )
                }
            }
        }
    }
}

private fun DisplayGroupBy.label(language: AppLanguage): String = when (this) {
    DisplayGroupBy.PROJECT -> language.t("Project", "项目")
    DisplayGroupBy.HOST -> language.t("Computer", "电脑")
    DisplayGroupBy.NONE -> language.t("None", "不分组")
}

private fun ConversationSortField.label(language: AppLanguage): String = when (this) {
    ConversationSortField.LAST_UPDATED -> language.t("Updated", "最近更新")
    ConversationSortField.DATE_CREATED -> language.t("Created", "创建时间")
    ConversationSortField.TITLE -> language.t("Title", "标题")
}

@Composable
private fun <T : Enum<T>> Choice(
    title: String,
    options: List<T>,
    selected: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    tag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s8)) {
        PocketIonPageSectionHeader(title = title)
        PocketIonSegmentedControl(
            options = options,
            selectedOption = selected,
            labelFor = labelFor,
            onSelect = onSelect,
            modifier = Modifier.testTag(tag),
            optionTestTag = { option -> "$tag-${option.name.lowercase()}" },
        )
    }
}

@Composable
private fun SwitchRow(title: String, isOn: Boolean, onChange: (Boolean) -> Unit, tag: String, subtitle: String? = null) {
    val haptics = rememberAntigravityHaptics()
    PocketIonListRow(
        title = title,
        subtitle = subtitle,
        onClick = {
            haptics.changed(!isOn)
            onChange(!isOn)
        },
        trailingContent = { PocketIonSwitch(checked = isOn, onCheckedChange = onChange, modifier = Modifier.testTag(tag)) },
    )
}
