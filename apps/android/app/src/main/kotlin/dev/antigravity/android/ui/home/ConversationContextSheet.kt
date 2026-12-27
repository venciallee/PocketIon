package dev.antigravity.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonConfirmActions
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AlertWords
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.UeWords

/** What can be done with a conversation, on a long press in the drawer (`v2-and-context-menu`). */
@Composable
fun ConversationContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    targetCascadeId: String = "cas-flaky-settlement",
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val clipboardManager = LocalClipboardManager.current
    val haptics = rememberAntigravityHaptics()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()

    val targetSummary = remember(syncState.summaries, targetCascadeId) {
        syncState.summaries.firstOrNull {
            it.cascadeId == targetCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCascadeId)
        }
    }
    val allProjects = remember(workspaceState.projects, syncState.projects) {
        (workspaceState.projects + syncState.projects).distinctBy { it.id }
    }
    val resolvedProject = remember(allProjects, targetSummary) {
        val summary = targetSummary ?: return@remember null
        val summaryIsCloud = coordinator.isSummaryCloudRuntime(summary.cascadeId, summary)
        allProjects.firstOrNull { proj ->
            if (proj.isNoProject || AntigravityCloudDetector.isNoProjectSlug(proj.id)) return@firstOrNull false
            val projIsCloud = proj.runtime == ProjectRuntimeTarget.CLOUD
            if (projIsCloud != summaryIsCloud) return@firstOrNull false
            proj.id == summary.projectSlug ||
                proj.name == summary.projectSlug ||
                (!summary.cloudProjectId.isNullOrBlank() && (proj.cloudProjectId == summary.cloudProjectId || proj.id == summary.cloudProjectId)) ||
                (!summary.localProjectId.isNullOrBlank() && (proj.localProjectId == summary.localProjectId || proj.id == summary.localProjectId))
        }
    }

    val title = targetSummary?.let { coordinator.displayTitleForSummary(it) } ?: "Fix flaky TestSettlementBatch"
    val isPinned = targetSummary?.isPinned == true
    val isUnread = targetSummary?.isUnread == true
    val isArchived = targetSummary?.isArchived == true
    val isActive = targetSummary?.isEffectivelyRunning == true ||
        targetSummary?.status == CortexStepStatus.WAITING ||
        targetSummary?.status == CortexStepStatus.BLOCKED
    val showProjectPinSplit = resolvedProject != null &&
        workspaceState.displayOptions.groupBy == DisplayGroupBy.PROJECT
    val isProjectPinned = resolvedProject != null && resolvedProject.id in workspaceState.pinnedProjectIds
    val copyableProjectName = resolvedProject?.name
        ?: targetSummary?.projectSlug?.takeUnless { AntigravityCloudDetector.isNoProjectSlug(it) }
            ?.let { AntigravityCloudDetector.stripProjectScopePrefix(it) }
            ?.takeIf { it.isNotBlank() }

    var isCopyExpanded by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val pinLabel = when {
        showProjectPinSplit && isPinned -> tr("Unpin this conversation", "取消置顶此对话")
        showProjectPinSplit -> tr("Pin this conversation", "置顶此对话")
        isPinned -> tr("Unpin", "取消置顶")
        else -> tr("Pin", "置顶")
    }
    val pinProjectLabel = if (isProjectPinned) {
        tr("Unpin project", "取消置顶项目")
    } else {
        tr("Pin project", "置顶项目")
    }
    val renameLabel = tr("Rename", "重命名")
    val unreadLabel = if (isUnread) tr("Mark as read", "标为已读") else tr("Mark as unread", "标为未读")
    val copyLabel = tr("Copy", "复制")
    val copyNameLabel = UeWords.conversationName(LocalAppLanguage.current)
    val copyIdLabel = tr("Conversation ID", "对话 ID")
    val copyProjectLabel = tr("Project name", "项目名称")
    val stopLabel = UeWords.stop(LocalAppLanguage.current)
    val archiveLabel = if (isArchived) tr("Unarchive", "取消归档") else tr("Archive", "归档")
    val deleteLabel = UeWords.delete(LocalAppLanguage.current)

    val rows = buildList {
        add(
            ContextMenuActionItem(
                key = "pin",
                label = pinLabel,
                testTag = "action-pin",
                icon = LineGlyphs.Pin,
                onClick = {
                    coordinator.toggleConversationPinned(targetCascadeId)
                    onDismiss()
                },
            ),
        )
        if (showProjectPinSplit && resolvedProject != null) {
            add(
                ContextMenuActionItem(
                    key = "pin-project",
                    label = pinProjectLabel,
                    testTag = "action-pin-project",
                    icon = LineGlyphs.Pin,
                    onClick = {
                        coordinator.toggleProjectPinned(resolvedProject.id)
                        onDismiss()
                    },
                ),
            )
        }
        add(
            ContextMenuActionItem(
                key = "rename",
                label = renameLabel,
                testTag = "action-rename",
                icon = LineGlyphs.Edit,
                onClick = { showRenameDialog = true },
            ),
        )
        add(
            ContextMenuActionItem(
                key = "unread",
                label = unreadLabel,
                testTag = "action-unread",
                onClick = {
                    coordinator.toggleConversationUnread(targetCascadeId)
                    onDismiss()
                },
            ),
        )
        add(
            ContextMenuActionItem(
                key = "copy",
                label = copyLabel,
                testTag = "action-copy",
                icon = LineGlyphs.Copy,
                trailingIcon = if (isCopyExpanded) LineGlyphs.ChevronUp else LineGlyphs.ChevronDown,
                onClick = { isCopyExpanded = !isCopyExpanded },
            ),
        )
        if (isCopyExpanded) {
            add(
                ContextMenuActionItem(
                    key = "copy-name",
                    label = copyNameLabel,
                    testTag = "action-copy-name",
                    icon = Icons.Rounded.Title,
                    onClick = {
                        clipboardManager.setText(AnnotatedString(title))
                        onDismiss()
                    },
                ),
            )
            add(
                ContextMenuActionItem(
                    key = "copy-id",
                    label = copyIdLabel,
                    testTag = "action-copy-id",
                    icon = Icons.Rounded.Tag,
                    onClick = {
                        clipboardManager.setText(AnnotatedString(targetCascadeId))
                        onDismiss()
                    },
                ),
            )
            if (!copyableProjectName.isNullOrBlank()) {
                add(
                    ContextMenuActionItem(
                        key = "copy-project",
                        label = copyProjectLabel,
                        testTag = "action-copy-project",
                        icon = SolidGlyphs.Folder,
                        onClick = {
                            clipboardManager.setText(AnnotatedString(copyableProjectName))
                            onDismiss()
                        },
                    ),
                )
            }
        }
        if (isActive) {
            add(
                ContextMenuActionItem(
                    key = "stop",
                    label = stopLabel,
                    testTag = "action-stop",
                    icon = LineGlyphs.Stop,
                    slot = PocketIonAccentSlot.AMBER,
                    onClick = {
                        haptics.sent()
                        coordinator.stopConversation(targetCascadeId)
                        onDismiss()
                    },
                ),
            )
        }
        add(
            ContextMenuActionItem(
                key = "archive",
                label = archiveLabel,
                testTag = "action-archive",
                icon = LineGlyphs.Archive,
                onClick = {
                    coordinator.setConversationArchived(targetCascadeId, isArchived = !isArchived)
                    onDismiss()
                },
            ),
        )
        add(
            ContextMenuActionItem(
                key = "delete",
                label = deleteLabel,
                testTag = "action-delete",
                icon = LineGlyphs.Trash,
                slot = PocketIonAccentSlot.CORAL,
                isDestructive = true,
                onClick = { showDeleteConfirmDialog = true },
            ),
        )
    }

    Box(modifier = modifier.fillMaxSize().background(colors.canvasObsidian)) {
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
        PocketIonModalSheet(
            kind = SheetKind.Short,
            header = SheetHeader.Title(title),
            onDismiss = onDismiss,
            modifier = Modifier.testTag("context-menu-sheet"),
            dialogs = {
                if (showRenameDialog) {
                    RenameConversationDialog(
                        name = title,
                        onSave = { name ->
                            coordinator.renameConversation(targetCascadeId, name)
                            onDismiss()
                        },
                        onDismiss = { showRenameDialog = false },
                    )
                }
                if (showDeleteConfirmDialog) {
                    PocketIonConfirmDialog(
                        words = AlertWords.deleteConversation(LocalAppLanguage.current),
                        onConfirm = {
                            coordinator.deleteConversation(targetCascadeId)
                            onDismiss()
                        },
                        onDismiss = { showDeleteConfirmDialog = false },
                        dialogTestTag = "delete-conversation-dialog",
                        cancelTestTag = "delete-dialog-cancel",
                        confirmTestTag = "delete-dialog-confirm",
                    )
                }
            },
        ) {
            section(key = "actions") {
                items(rows, key = { it.key }) { ContextMenuRow(it) }
            }
        }
    }
}

@Composable
private fun ContextMenuRow(row: ContextMenuActionItem) {
    val style = LocalPocketIonStyle.current
    PocketIonListRow(
        title = row.label,
        isDestructive = row.isDestructive,
        onClick = row.onClick,
        modifier = Modifier.testTag(row.testTag),
        leadingContent = {
            if (row.icon == null) {
                PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                    StatusDot(color = style.colors.slotEmerald, size = style.metrics.statusDotSize, glow = false)
                }
            } else {
                PocketIonLeadingIconBox(icon = row.icon, slot = row.slot)
            }
        },
        trailingContent = row.trailingIcon?.let { icon ->
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = style.colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.toolbar),
                )
            }
        },
    )
}

@Composable
private fun RenameConversationDialog(name: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var renameDraft by remember(name) { mutableStateOf(name) }
    val trimmedDraft = renameDraft.trim()
    PocketIonModalDialog(
        title = UeWords.renameConversation(LocalAppLanguage.current),
        onDismiss = onDismiss,
        dialogTestTag = "rename-conversation-dialog",
        actions = {
            PocketIonConfirmActions(
                confirmText = tr("Save", "保存"),
                isConfirmEnabled = trimmedDraft.isNotEmpty(),
                onConfirm = { onSave(trimmedDraft) },
                onDismiss = onDismiss,
                cancelTestTag = "rename-dialog-cancel",
                confirmTestTag = "rename-dialog-save",
            )
        },
        body = {
            OutlinedTextField(
                value = renameDraft,
                onValueChange = { renameDraft = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = UeWords.conversationName(LocalAppLanguage.current),
                        style = style.typography.bodyLarge,
                        color = colors.inkMuted,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename-dialog-input"),
                shape = RoundedCornerShape(style.radii.md12),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceSheetContainer,
                    unfocusedContainerColor = colors.surfaceSheetContainer,
                    focusedBorderColor = colors.slotIonBlue,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedTextColor = colors.inkReading,
                    unfocusedTextColor = colors.inkReading,
                    cursorColor = colors.slotIonBlue,
                ),
            )
        },
    )
}

private data class ContextMenuActionItem(
    val key: String,
    val label: String,
    val testTag: String,
    /** Without one it has the green dot of an unread conversation. */
    val icon: ImageVector? = null,
    val slot: PocketIonAccentSlot = PocketIonAccentSlot.NEUTRAL,
    val isDestructive: Boolean = false,
    val trailingIcon: ImageVector? = null,
    val onClick: () -> Unit,
)
