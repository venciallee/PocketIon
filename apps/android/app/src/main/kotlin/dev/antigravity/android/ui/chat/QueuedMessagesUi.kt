package dev.antigravity.android.ui.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.QueuedMessageItem

private const val QUEUED_BUBBLE_DIMMED_ALPHA = 0.58f
private const val QUEUED_BUBBLE_EDITING_ALPHA = 0.85f

/**
 * Placeholder slot left briefly in place when a queued message is unsent (`Unsent · Re-edit`),
 * auto-dismissed after a short grace window (or when the active turn finishes) so the user can
 * pull the text back into the composer without leaving permanent clutter.
 */
@Immutable
data class UnsentQueuedMessageSlot(
    val id: String,
    val item: QueuedMessageItem,
    val originalIndex: Int,
)

private sealed interface QueuedInlineEntry {
    data class Queued(val item: QueuedMessageItem, val queueIndex: Int) : QueuedInlineEntry
    data class Unsent(val slot: UnsentQueuedMessageSlot) : QueuedInlineEntry
}

private fun interleaveQueuedSlots(
    items: List<QueuedMessageItem>,
    unsentSlots: List<UnsentQueuedMessageSlot>,
): List<QueuedInlineEntry> {
    if (unsentSlots.isEmpty()) {
        return items.mapIndexed { idx, item -> QueuedInlineEntry.Queued(item, idx) }
    }
    val result = ArrayList<QueuedInlineEntry>(items.size + unsentSlots.size)
    val remainingUnsent = unsentSlots.sortedBy { it.originalIndex }.toMutableList()
    for (idx in items.indices) {
        val iterator = remainingUnsent.iterator()
        while (iterator.hasNext()) {
            val slot = iterator.next()
            if (slot.originalIndex <= idx) {
                result.add(QueuedInlineEntry.Unsent(slot))
                iterator.remove()
            }
        }
        result.add(QueuedInlineEntry.Queued(items[idx], idx))
    }
    for (slot in remainingUnsent) {
        result.add(QueuedInlineEntry.Unsent(slot))
    }
    return result
}

@Composable
private fun queuedFallbackPreviewText(queued: QueuedMessageItem): String {
    val trimmed = queued.text.trim()
    if (trimmed.isNotEmpty()) {
        return trimmed
    }
    val labels = queued.attachments.map { it.label }.filter { it.isNotBlank() }
    if (labels.isNotEmpty()) {
        return labels.joinToString(", ")
    }
    val count = queued.attachments.size
    return if (count == 1) {
        tr("1 attachment", "1 个附件")
    } else {
        tr("$count attachments", "$count 个附件")
    }
}

/**
 * PocketIon UE v3 Simple inline queued messages section at the end of the chat timeline:
 * - Each queued message renders as your own right-aligned user bubble, dimmed (~0.58 alpha),
 *   in order — never stacked, with zero counters, pills, panels, badges, grips, or Clear all.
 * - Tapping or long-pressing a dimmed bubble opens a clean 2-item `DropdownMenu`:
 *   `Edit` · `Unsend`.
 * - A bubble currently being edited keeps its slot in order with a subtle `1.dp` outline border.
 * - Unsent slots remain briefly in place as `Unsent · Re-edit` (auto-dismissing after a short grace window or when the turn ends).
 * - Under the last dimmed bubble sits one right-aligned 12sp muted caption:
 *   online (`Sends after this turn · Send now`), editing (`Waits for your edit`),
 *   or offline (`Sends when <Host> is back`).
 */
@Composable
fun QueuedInlineBubblesSection(
    items: List<QueuedMessageItem>,
    editingMessageId: String? = null,
    isHostOnline: Boolean = true,
    hostDisplayName: String? = null,
    unsentSlots: List<UnsentQueuedMessageSlot> = emptyList(),
    onEditItem: (QueuedMessageItem) -> Unit,
    onUnsendItem: (QueuedMessageItem, Int) -> Unit,
    onSendAllNow: () -> Unit,
    onReEditUnsent: (UnsentQueuedMessageSlot) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty() && unsentSlots.isEmpty()) return

    val entries = remember(items, unsentSlots) {
        interleaveQueuedSlots(items = items, unsentSlots = unsentSlots)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = tween(durationMillis = 180))
            .testTag("queued-inline-bubbles-section"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            entries.forEach { entry ->
                when (entry) {
                    is QueuedInlineEntry.Queued -> {
                        key("queued-${entry.item.id}") {
                            QueuedInlineMessageBubble(
                                item = entry.item,
                                isEditing = editingMessageId == entry.item.id,
                                onEdit = { onEditItem(entry.item) },
                                onUnsend = { onUnsendItem(entry.item, entry.queueIndex) },
                            )
                        }
                    }

                    is QueuedInlineEntry.Unsent -> {
                        key("unsent-${entry.slot.id}") {
                            QueuedUnsentSlotRow(
                                onReEdit = { onReEditUnsent(entry.slot) },
                                slotId = entry.slot.id,
                            )
                        }
                    }
                }
            }
        }

        if (items.isNotEmpty()) {
            QueuedInlineCaptionRow(
                isEditing = editingMessageId != null,
                isHostOnline = isHostOnline,
                hostDisplayName = hostDisplayName,
                onSendAllNow = onSendAllNow,
            )
        }
    }
}

/**
 * Single right-aligned inline dimmed queued user bubble with tap/long-press 2-item `DropdownMenu`
 * (`Edit` · `Unsend`) and subtle `1.dp` outline border when editing in place.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QueuedInlineMessageBubble(
    item: QueuedMessageItem,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onUnsend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val haptics = LocalHapticFeedback.current
    var menuExpanded by remember(item.id) { mutableStateOf(false) }

    val editLabel = tr("Edit", "编辑")
    val unsendLabel = tr("Unsend", "撤回")
    val actionsLabel = tr("Queued message actions", "排队消息操作")
    val queuedStateDesc = if (isEditing) {
        tr("Editing queued message", "正在编辑排队消息")
    } else {
        tr("Queued message", "排队消息")
    }

    val bubbleAlpha = when {
        menuExpanded -> 1f
        isEditing -> QUEUED_BUBBLE_EDITING_ALPHA
        else -> QUEUED_BUBBLE_DIMMED_ALPHA
    }
    val bubbleBorder = if (isEditing) {
        BorderStroke(1.dp, colors.inkSecondary.copy(alpha = 0.45f))
    } else {
        BorderStroke(1.dp, colors.cardBorder)
    }

    val lineLimit = LongTextDeviceThreshold.rememberLimit()
    val openLongTextViewer = LocalOpenLongTextViewer.current
    val longTextSplit = remember(item.text, lineLimit) {
        LongText.split(promptText = item.text, limit = lineLimit)
    }
    val remainingPromptText = longTextSplit.bubblePromptText.orEmpty()
    val showTextBubble = longTextSplit.cards.isEmpty() ||
        remainingPromptText.isNotBlank() ||
        item.attachments.isNotEmpty()

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(contentAlignment = Alignment.CenterEnd) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (longTextSplit.cards.isNotEmpty()) {
                    longTextSplit.cards.forEachIndexed { idx, card ->
                        val sourceId = "queued-${item.id}-card-$idx"
                        LongTextMessageCard(
                            card = card,
                            sourceId = sourceId,
                            alpha = bubbleAlpha,
                            borderOverride = bubbleBorder,
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuExpanded = true
                            },
                            onClick = { bounds ->
                                openLongTextViewer?.invoke(
                                    LongTextViewerPresentation(
                                        sourceId = sourceId,
                                        card = card,
                                        sourceBoundsInRoot = bounds,
                                    ),
                                )
                            },
                            modifier = Modifier.testTag("queued-long-text-card-${item.id}-$idx"),
                        )
                    }
                }

                if (showTextBubble) {
                    Surface(
                        shape = UserPromptBubbleShape,
                        color = colors.surfaceBubble.copy(alpha = bubbleAlpha),
                        border = bubbleBorder,
                        tonalElevation = 0.dp,
                        shadowElevation = if (menuExpanded) 8.dp else 0.dp,
                        modifier = Modifier
                            .graphicsLayer {
                                if (menuExpanded && !style.reducedMotion) {
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                }
                            }
                            .clip(UserPromptBubbleShape)
                            .combinedClickable(
                                role = Role.Button,
                                onClickLabel = actionsLabel,
                                onLongClickLabel = actionsLabel,
                                onClick = { menuExpanded = true },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menuExpanded = true
                                },
                            )
                            .semantics {
                                stateDescription = queuedStateDesc
                                customActions = listOf(
                                    CustomAccessibilityAction(editLabel) {
                                        onEdit()
                                        true
                                    },
                                    CustomAccessibilityAction(unsendLabel) {
                                        onUnsend()
                                        true
                                    },
                                )
                            }
                            .testTag("queued-inline-bubble-${item.id}"),
                    ) {
                        UserPromptBubbleTextContent(
                            text = if (longTextSplit.cards.isEmpty()) item.text else remainingPromptText,
                            attachments = item.attachments,
                            fallbackLabel = queuedFallbackPreviewText(item),
                            textColor = colors.inkReading.copy(alpha = bubbleAlpha),
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                shape = RoundedCornerShape(style.radii.lg16),
                containerColor = colors.surfacePopover,
                tonalElevation = 0.dp,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.testTag("queued-bubble-menu-${item.id}"),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = editLabel,
                            style = style.typography.rowTitle,
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = colors.inkReading,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onEdit()
                    },
                    modifier = Modifier.testTag("btn-queued-menu-edit-${item.id}"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = unsendLabel,
                            style = style.typography.rowTitle,
                            color = colors.destructiveForeground,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            tint = colors.destructiveForeground,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onUnsend()
                    },
                    modifier = Modifier.testTag("btn-queued-menu-unsend-${item.id}"),
                )
            }
        }
    }
}

/**
 * Single right-aligned 12sp muted caption rendered beneath the last dimmed queued bubble:
 * - Editing in place: `Waits for your edit`
 * - Offline: `Sends when <Host> is back`
 * - Online: `Sends after this turn · ` + bold clickable `Send now`
 */
@Composable
fun QueuedInlineCaptionRow(
    isEditing: Boolean,
    isHostOnline: Boolean,
    hostDisplayName: String?,
    onSendAllNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val captionStyle = style.typography.bodySmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("queued-inline-caption"),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            isEditing -> {
                Text(
                    text = tr("Waits for your edit", "等待你完成编辑"),
                    style = captionStyle,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }

            !isHostOnline -> {
                val cleanHost = hostDisplayName?.trim()?.takeIf { it.isNotEmpty() }
                val offlineCaption = if (cleanHost != null) {
                    tr("Sends when $cleanHost is back", "$cleanHost 恢复连接后发送")
                } else {
                    tr("Sends when host is back", "主机恢复连接后发送")
                }
                Text(
                    text = offlineCaption,
                    style = captionStyle,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }

            else -> {
                Text(
                    text = tr("Sends after this turn · ", "本轮结束后发送 · "),
                    style = captionStyle,
                    color = colors.inkMuted,
                )
                Text(
                    text = tr("Send now", "立即发送"),
                    style = captionStyle.copy(fontWeight = FontWeight.Bold),
                    color = colors.inkReading,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            role = Role.Button,
                            onClick = onSendAllNow,
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("btn-queued-send-now"),
                )
            }
        }
    }
}

/**
 * Right-aligned muted `Unsent · Re-edit` row left briefly in the slot of an unsent queued message
 * before auto-dismissing (or clearing when the active turn ends).
 */
@Composable
fun QueuedUnsentSlotRow(
    onReEdit: () -> Unit,
    modifier: Modifier = Modifier,
    slotId: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val captionStyle = style.typography.bodySmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
    val rowTag = if (slotId != null) "queued-unsent-slot-$slotId" else "queued-unsent-slot"
    val buttonTag = if (slotId != null) "btn-queued-reedit-$slotId" else "btn-queued-reedit"

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(rowTag),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = tr("Unsent · ", "已撤回 · "),
            style = captionStyle,
            color = colors.inkMuted,
        )
        Text(
            text = tr("Re-edit", "重新编辑"),
            style = captionStyle.copy(fontWeight = FontWeight.Bold),
            color = colors.inkReading,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(
                    role = Role.Button,
                    onClick = onReEdit,
                )
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag(buttonTag),
        )
    }
}

/**
 * Compact header rendered at the top of the composer while editing a queued message in place
 * (`Editing queued message` / `正在编辑排队消息` + `✕` cancel button).
 */
@Composable
fun EditingQueuedMessageHeader(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("composer-editing-queued-header"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Edit,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = tr("Editing queued message", "正在编辑排队消息"),
            style = style.typography.bodyMedium,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClick = onCancel,
                )
                .testTag("btn-cancel-editing-queued"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = tr("Cancel editing", "取消编辑"),
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Legacy compatibility bridge for `CascadeChatScreen.kt` until wired directly into the chat timeline
 * via [QueuedInlineBubblesSection]. Renders the v3 inline dimmed bubbles with zero stack/panel chrome.
 */
@Deprecated(
    message = "Replaced by QueuedInlineBubblesSection inside the chat timeline in UE v3 Simple.",
    replaceWith = ReplaceWith("QueuedInlineBubblesSection(items = items, onEditItem = onEditItem, onUnsendItem = { item, _ -> onRemoveItem(item) }, onSendAllNow = { items.firstOrNull()?.let(onSteerItem) }, modifier = modifier)"),
)
@Suppress("UNUSED_PARAMETER")
@Composable
fun QueuedMessagesTray(
    items: List<QueuedMessageItem>,
    isStreaming: Boolean,
    onOpenSheet: () -> Unit,
    onEditItem: (QueuedMessageItem) -> Unit,
    onSteerItem: (QueuedMessageItem) -> Unit,
    onRemoveItem: (QueuedMessageItem) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    Box(modifier = modifier.testTag("composer-queued-messages-strip")) {
        QueuedInlineBubblesSection(
            items = items,
            onEditItem = onEditItem,
            onUnsendItem = { item, _ -> onRemoveItem(item) },
            onSendAllNow = { items.firstOrNull()?.let(onSteerItem) },
        )
    }
}

/**
 * Legacy compatibility stub kept only so existing call sites in `CascadeChatScreen.kt` compile
 * until the sheet state is removed during UE v3 Simple coordinator integration.
 */
@Deprecated(
    message = "Removed in UE v3 Simple; queued messages are edited and unsent inline via QueuedInlineBubblesSection.",
)
@Suppress("UNUSED_PARAMETER")
@Composable
fun QueuedMessagesBottomSheet(
    items: List<QueuedMessageItem>,
    isStreaming: Boolean,
    onEditItem: (QueuedMessageItem) -> Unit,
    onSteerItem: (QueuedMessageItem) -> Unit,
    onRemoveItemWithUndo: (QueuedMessageItem, Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    undoGeneration: Int = 0,
) {
    LaunchedEffect(Unit) {
        onDismiss()
    }
}
