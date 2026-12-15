package dev.antigravity.android.ui.home

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.StopCircle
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.ProjectRuntimeTarget

/**
 * Board 030 (`v2-and-context-menu.png`): Android 16 Material 3 Expressive Conversation Context
 * bottom sheet over dimmed Sidebar Drawer with title-only `24sp` header and segmented `56dp`
 * action rows (`40×40 r12` lead icon boxes, `2dp` vertical gap, zero dividers).
 */
@Composable
fun ConversationContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    targetCascadeId: String = "cas-flaky-settlement",
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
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
    val isActive = targetSummary?.status == CortexStepStatus.IN_PROGRESS ||
        targetSummary?.status == CortexStepStatus.PENDING ||
        targetSummary?.status == CortexStepStatus.WAITING
    val showProjectPinSplit = resolvedProject != null &&
        workspaceState.displayOptions.groupBy == DisplayGroupBy.PROJECT
    val isProjectPinned = resolvedProject != null && resolvedProject.id in workspaceState.pinnedProjectIds
    val copyableProjectName = resolvedProject?.name
        ?: targetSummary?.projectSlug?.takeUnless { AntigravityCloudDetector.isNoProjectSlug(it) }
            ?.let { AntigravityCloudDetector.stripProjectScopePrefix(it) }
            ?.takeIf { it.isNotBlank() }

    var isCopyExpanded by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember(title) { mutableStateOf(title) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val pinLabel = when {
        showProjectPinSplit && isPinned -> tr("Unpin This Conversation", "取消置顶此会话")
        showProjectPinSplit -> tr("Pin This Conversation", "置顶此会话")
        isPinned -> tr("Unpin", "取消置顶")
        else -> tr("Pin", "置顶")
    }
    val pinProjectLabel = if (isProjectPinned) {
        tr("Unpin Project", "取消置顶项目")
    } else {
        tr("Pin Entire Project", "置顶整个项目")
    }
    val renameLabel = tr("Rename", "重命名")
    val unreadLabel = if (isUnread) tr("Mark as read", "标为已读") else tr("Mark as unread", "标为未读")
    val exportLabel = tr("Export summary", "导出摘要")
    val copyLabel = tr("Copy", "复制")
    val copyNameLabel = tr("Conversation Name", "会话名称")
    val copyIdLabel = tr("Conversation ID", "会话 ID")
    val copyProjectLabel = tr("Project Name", "项目名称")
    val stopLabel = tr("Stop", "停止")
    val archiveLabel = if (isArchived) tr("Unarchive", "取消归档") else tr("Archive", "归档")
    val deleteLabel = tr("Delete", "删除")
    val shareChooserTitle = tr("Export conversation summary", "导出会话摘要")

    val rows = buildList {
        add(
            ContextMenuActionItem(
                key = "pin",
                label = pinLabel,
                testTag = "action-pin",
                icon = Icons.Rounded.PushPin,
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
                    icon = Icons.Rounded.PushPin,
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
                icon = Icons.Rounded.Edit,
                onClick = {
                    renameDraft = title
                    showRenameDialog = true
                },
            ),
        )
        add(
            ContextMenuActionItem(
                key = "unread",
                label = unreadLabel,
                testTag = "action-unread",
                usesUnreadDot = true,
                onClick = {
                    coordinator.toggleConversationUnread(targetCascadeId)
                    onDismiss()
                },
            ),
        )
        add(
            ContextMenuActionItem(
                key = "export-summary",
                label = exportLabel,
                testTag = "action-export-summary",
                icon = Icons.Rounded.ArrowUpward,
                onClick = {
                    val loadedSteps = coordinator.chatState.value.stepsByCascadeId[targetCascadeId].orEmpty()
                    val markdown = buildConversationSummaryMarkdown(
                        title = title,
                        cascadeId = targetCascadeId,
                        summary = targetSummary,
                        steps = loadedSteps,
                    )
                    shareConversationSummary(
                        context = context,
                        title = title,
                        chooserTitle = shareChooserTitle,
                        markdown = markdown,
                    )
                    onDismiss()
                },
            ),
        )
        add(
            ContextMenuActionItem(
                key = "copy",
                label = copyLabel,
                testTag = "action-copy",
                icon = Icons.Rounded.ContentCopy,
                trailingIcon = if (isCopyExpanded) {
                    Icons.Rounded.KeyboardArrowDown
                } else {
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                },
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
                        icon = Icons.Rounded.Folder,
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
                    icon = Icons.Rounded.StopCircle,
                    slot = PocketIonAccentSlot.AMBER,
                    onClick = {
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
                icon = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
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
                icon = Icons.Rounded.DeleteOutline,
                slot = PocketIonAccentSlot.CORAL,
                isDestructive = true,
                onClick = { showDeleteConfirmDialog = true },
            ),
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        PocketIonModalSheet(
            title = title,
            onDismiss = onDismiss,
            showCloseButton = false,
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvasObsidian),
            sheetModifier = Modifier.testTag("context-menu-sheet"),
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                PocketIonSegmentedGroup {
                    rows.forEachIndexed { index, item ->
                        val segmentPosition = PocketIonSegmentedPosition.forIndex(index, rows.size)
                        PocketIonListRow(
                            title = item.label,
                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                            segmentPosition = segmentPosition,
                            isDestructive = item.isDestructive,
                            onClick = item.onClick,
                            modifier = Modifier.testTag(item.testTag),
                            leadingContent = {
                                if (item.usesUnreadDot) {
                                    PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                                        StatusDot(
                                            color = colors.slotIonBlue,
                                            size = style.metrics.statusDotSize,
                                            glow = false,
                                        )
                                    }
                                } else if (item.icon != null) {
                                    PocketIonLeadingIconBox(
                                        icon = item.icon,
                                        slot = item.slot,
                                        iconTint = if (item.slot == PocketIonAccentSlot.NEUTRAL) {
                                            colors.inkReading
                                        } else {
                                            null
                                        },
                                    )
                                }
                            },
                            trailingContent = item.trailingIcon?.let { trailing ->
                                {
                                    Icon(
                                        imageVector = trailing,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.toolbar),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }

        if (showRenameDialog) {
            val trimmedDraft = renameDraft.trim()
            PocketIonModalDialog(
                title = tr("Rename conversation", "重命名会话"),
                onDismiss = { showRenameDialog = false },
                dialogTestTag = "rename-conversation-dialog",
                actions = {
                    PocketIonTextActionButton(
                        text = tr("Cancel", "取消"),
                        onClick = { showRenameDialog = false },
                        modifier = Modifier.testTag("rename-dialog-cancel"),
                    )
                    PocketIonPrimaryButton(
                        text = tr("Save", "保存"),
                        enabled = trimmedDraft.isNotEmpty(),
                        onClick = {
                            coordinator.renameConversation(targetCascadeId, trimmedDraft)
                            showRenameDialog = false
                            onDismiss()
                        },
                        size = PocketIonButtonSize.SMALL_40,
                        modifier = Modifier.testTag("rename-dialog-save"),
                    )
                },
                body = {
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = tr("Conversation name", "会话名称"),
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

        if (showDeleteConfirmDialog) {
            PocketIonConfirmDialog(
                title = tr("Delete conversation?", "删除此会话？"),
                message = tr(
                    "\"$title\" will be permanently deleted.",
                    "“$title”将被永久删除，无法恢复。",
                ),
                confirmText = tr("Delete", "删除"),
                onConfirm = {
                    showDeleteConfirmDialog = false
                    coordinator.deleteConversation(targetCascadeId)
                    onDismiss()
                },
                onDismiss = { showDeleteConfirmDialog = false },
                icon = Icons.Rounded.DeleteOutline,
                isDestructive = true,
                dialogTestTag = "delete-conversation-dialog",
                cancelTestTag = "delete-dialog-cancel",
                confirmTestTag = "delete-dialog-confirm",
            )
        }
    }
}

private data class ContextMenuActionItem(
    val key: String,
    val label: String,
    val testTag: String,
    val icon: ImageVector? = null,
    val usesUnreadDot: Boolean = false,
    val slot: PocketIonAccentSlot = PocketIonAccentSlot.NEUTRAL,
    val isDestructive: Boolean = false,
    val trailingIcon: ImageVector? = null,
    val onClick: () -> Unit,
)

private fun buildConversationSummaryMarkdown(
    title: String,
    cascadeId: String,
    summary: CascadeSummary?,
    steps: List<CascadeStep>,
): String = buildString {
    appendLine("# $title")
    appendLine()
    if (summary != null) {
        val projectLabel = AntigravityCloudDetector.displayProjectLabel(
            rawSlug = summary.projectSlug,
            fallback = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
        )
        appendLine("- Project: $projectLabel")
        if (summary.modelLabel.isNotBlank()) {
            appendLine("- Model: ${summary.modelLabel}")
        }
        appendLine("- Status: ${summary.status.name}")
    }
    appendLine("- Conversation ID: `$cascadeId`")
    if (steps.isNotEmpty()) {
        appendLine()
        appendLine("## Transcript")
        steps.takeLast(24).forEach { step ->
            val userText = step.userInput?.trim().orEmpty()
            val plannerText = step.plannerResponse?.response?.trim().orEmpty()
            val commandText = step.runCommand?.commandLine?.trim().orEmpty()
            when {
                userText.isNotEmpty() -> {
                    appendLine()
                    appendLine("**User:** $userText")
                }
                plannerText.isNotEmpty() -> {
                    appendLine()
                    appendLine("**Agent:** $plannerText")
                }
                commandText.isNotEmpty() -> {
                    appendLine()
                    appendLine("- Command: `$commandText`")
                }
            }
        }
    } else if (!summary?.lastMessagePreview.isNullOrBlank()) {
        appendLine()
        appendLine(summary?.lastMessagePreview.orEmpty())
    }
}.trim()

private fun shareConversationSummary(
    context: Context,
    title: String,
    chooserTitle: String,
    markdown: String,
) {
    runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, markdown)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
