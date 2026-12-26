package dev.antigravity.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.ConversationMenuDropdown
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationMenuModel
import dev.antigravity.shared.model.ConversationMenuSurface

/**
 * Which row of a list has its long-press menu open, and what Rename and Delete are asking about. A conversation can be
 * on screen twice (on Home and in the sheet over it), so a row is known by its key, not by the conversation.
 */
@Stable
internal class ConversationRowMenuState {
    private var openRowKey by mutableStateOf<String?>(null)
    var renaming by mutableStateOf<CascadeSummary?>(null)
        private set
    var deleting by mutableStateOf<CascadeSummary?>(null)
        private set

    fun isOpen(rowKey: String): Boolean = openRowKey == rowKey

    fun open(rowKey: String) {
        openRowKey = rowKey
    }

    fun close() {
        openRowKey = null
    }

    fun askRename(summary: CascadeSummary) {
        renaming = summary
    }

    fun askDelete(summary: CascadeSummary) {
        deleting = summary
    }

    fun asksAbout(cascadeId: String): Boolean = renaming?.cascadeId == cascadeId || deleting?.cascadeId == cascadeId

    fun closeQuestion() {
        renaming = null
        deleting = null
    }
}

@Composable
internal fun rememberConversationRowMenuState(): ConversationRowMenuState = remember { ConversationRowMenuState() }

/** The long-press menu of a conversation in a list. What is in it comes from the shared model. Goes in the row's box. */
@Composable
internal fun ConversationRowMenu(
    coordinator: AntigravityCoreCoordinator,
    state: ConversationRowMenuState,
    rowKey: String,
    summary: CascadeSummary,
    offset: DpOffset,
) {
    val clipboard = LocalClipboardManager.current
    val id = summary.cascadeId
    val groups = remember(summary) {
        ConversationMenuModel.build(
            surface = ConversationMenuSurface.LIST,
            conversation = summary,
            isRunningOverride = summary.isEffectivelyRunning,
        )
    }
    ConversationMenuDropdown(
        expanded = state.isOpen(rowKey),
        groups = groups,
        isChinese = LocalAppLanguage.current.isChinese,
        onDismissRequest = state::close,
        menuTestTag = "home-row-context-menu",
        offset = offset,
        onStop = { coordinator.stopConversation(id) },
        onPinToggle = { coordinator.toggleConversationPinned(id) },
        onUnreadToggle = { coordinator.toggleConversationUnread(id) },
        onRename = { state.askRename(summary) },
        onCopyId = {
            clipboard.setText(AnnotatedString(id))
            coordinator.notifyConversationIdCopied(id)
        },
        onArchiveToggle = { coordinator.setConversationArchived(id, isArchived = !summary.isArchived) },
        onDelete = { state.askDelete(summary) },
    )
}

/** From the row's box: under the first letters of the title, over the lower edge of the row (`v2-and-menu-home`). */
private val HomeRowMenuOffset = DpOffset(x = 40.dp, y = (-16).dp)
private const val OPEN_ROW_TINT_ALPHA = 0.16f

/**
 * The card of a conversation on Home and in the sheets that list more. While its menu is open it stands out.
 *
 * @param segmentPosition `null` in a sheet: there the box around the rows is the sheet's.
 */
@Composable
internal fun HomeConversationCard(
    coordinator: AntigravityCoreCoordinator,
    menu: ConversationRowMenuState,
    rowKey: String,
    summary: CascadeSummary,
    segmentPosition: PocketIonSegmentedPosition?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isMenuOpen = menu.isOpen(rowKey)
    val shape = when {
        isMenuOpen -> pocketIonSegmentedShape(PocketIonSegmentedPosition.SINGLE)
        segmentPosition != null -> pocketIonSegmentedShape(segmentPosition)
        else -> RectangleShape
    }
    val tint = if (isMenuOpen) colors.slotIonBlue.copy(alpha = OPEN_ROW_TINT_ALPHA) else Color.Transparent
    Box {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = if (segmentPosition != null) HomeRowMinHeight else spacing.androidRowTwoLineHeight)
                .clip(shape)
                .background(if (segmentPosition != null) colors.surfaceElevated else Color.Transparent)
                .background(tint)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = tr("Actions", "更多操作"),
                    onLongClick = { menu.open(rowKey) },
                    onClick = onClick,
                )
                .padding(
                    start = spacing.androidRowLeadingInset,
                    end = spacing.androidRowTrailingInset,
                    top = spacing.s8,
                    bottom = spacing.s8,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
            content = content,
        )
        ConversationRowMenu(coordinator, menu, rowKey, summary, HomeRowMenuOffset)
    }
}

/** What Rename and Delete ask before anything happens. Once per screen, and inside its sheet while one is open. */
@Composable
internal fun ConversationRowMenuDialogs(coordinator: AntigravityCoreCoordinator, state: ConversationRowMenuState) {
    state.renaming?.let { target ->
        RenameConversationDialog(
            currentTitle = coordinator.displayTitleForSummary(target),
            onDismiss = state::closeQuestion,
            onSave = { title ->
                coordinator.renameConversation(target.cascadeId, title)
                state.closeQuestion()
            },
        )
    }
    state.deleting?.let { target ->
        PocketIonConfirmDialog(
            title = tr("Delete conversation?", "删除此会话？"),
            message = tr(
                "This conversation will be permanently deleted.",
                "此会话将被永久删除，无法恢复。",
            ),
            confirmText = tr("Delete", "删除"),
            cancelText = tr("Cancel", "取消"),
            isDestructive = true,
            onDismiss = state::closeQuestion,
            onConfirm = {
                coordinator.deleteConversation(target.cascadeId)
                state.closeQuestion()
            },
            dialogTestTag = "dialog-home-delete-conversation",
            confirmTestTag = "delete-dialog-confirm",
        )
    }
}

@Composable
private fun RenameConversationDialog(currentTitle: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var draft by remember { mutableStateOf(currentTitle) }
    val trimmed = draft.trim()
    PocketIonModalDialog(
        title = tr("Rename conversation", "重命名会话"),
        onDismiss = onDismiss,
        dialogTestTag = "dialog-home-rename-conversation",
        actions = {
            PocketIonTextActionButton(text = tr("Cancel", "取消"), onClick = onDismiss)
            PocketIonPrimaryButton(
                text = tr("Save", "保存"),
                enabled = trimmed.isNotEmpty(),
                size = PocketIonButtonSize.SMALL_40,
                onClick = { onSave(trimmed) },
                modifier = Modifier.testTag("rename-dialog-save"),
            )
        },
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rename-dialog-input"),
        )
    }
}
