package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.QueuedMessageItem

@Composable
private fun queuedPreviewText(queued: QueuedMessageItem): String {
    val trimmed = queued.text.trim()
    if (trimmed.isNotEmpty()) {
        return trimmed.replace("\n", " ")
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

@Composable
private fun queuedRelativeTimeLabel(createdAtEpochMs: Long, nowEpochMs: Long): String {
    if (createdAtEpochMs <= 0L) {
        return tr("Queued just now", "刚刚排队")
    }
    val elapsedSec = ((nowEpochMs - createdAtEpochMs) / 1000L).coerceAtLeast(0L)
    if (elapsedSec < 60L) {
        return tr("Queued just now", "刚刚排队")
    }
    val minutes = elapsedSec / 60L
    if (minutes < 60L) {
        return tr("Queued ${minutes}m ago", "${minutes} 分钟前排队")
    }
    val hours = minutes / 60L
    if (hours < 24L) {
        return tr("Queued ${hours}h ago", "${hours} 小时前排队")
    }
    val days = hours / 24L
    return tr("Queued ${days}d ago", "${days} 天前排队")
}

@Composable
private fun queuedRowSubtitle(
    item: QueuedMessageItem,
    index: Int,
    nowEpochMs: Long,
): String {
    val fileCount = item.attachments.size
    val filesLabel = when {
        fileCount == 1 -> tr("1 file", "1 个文件")
        fileCount > 1 -> tr("$fileCount files", "$fileCount 个文件")
        else -> null
    }
    return if (index == 0) {
        if (filesLabel != null) {
            tr("Next · $filesLabel", "下一条 · $filesLabel")
        } else {
            tr("Next", "下一条")
        }
    } else {
        val ago = queuedRelativeTimeLabel(item.createdAtEpochMs, nowEpochMs)
        if (filesLabel != null) "$ago · $filesLabel" else ago
    }
}

/**
 * Dimmed right-aligned queued message bubble anchored cleanly above the chat composer:
 * - Always occupies a single calm row (zero exposed Steer/Delete chrome, matching Claude-style UX).
 * - Multi-item queues display a subtle `+N` badge + stacked pill depth hint.
 * - Tapping opens a native Material 3 floating DropdownMenu (`Show full / View all`, `Send now`,
 *   `Undo send`, `Remove / Clear all`), with full multi-item inspection delegating to the native Bottom Sheet.
 */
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
    val head = items.firstOrNull() ?: return
    val isMultiple = items.size >= 2
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var menuExpanded by remember(items.size, head.id) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("composer-queued-messages-strip"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box {
            Column(
                horizontalAlignment = Alignment.End,
            ) {
                Surface(
                    onClick = { menuExpanded = true },
                    interactionSource = interactionSource,
                    shape = CircleShape,
                    color = colors.surfacePopover.copy(alpha = if (colors.isDark) 0.92f else 0.96f),
                    border = BorderStroke(1.dp, colors.cardBorder),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .widthIn(max = 316.dp)
                        .heightIn(min = 40.dp)
                        .alpha(0.94f)
                        .antigravityTactilePress(interactionSource, pressedScale = 0.97f)
                        .testTag("btn-queued-bubble"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.slotAmberText,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = queuedPreviewText(head),
                            style = style.typography.bodyMedium,
                            color = colors.inkBody,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isMultiple) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.tonalButtonBackground)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "+${items.size - 1}",
                                    style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }

                if (isMultiple) {
                    Surface(
                        shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                        color = colors.surfaceElevated.copy(alpha = 0.65f),
                        border = BorderStroke(0.75.dp, colors.cardBorder.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .padding(end = 18.dp)
                            .width(96.dp)
                            .height(5.dp),
                    ) {}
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
                modifier = Modifier.testTag("queued-bubble-menu"),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                tr("View all ${items.size} queued", "查看全部 ${items.size} 条")
                            } else {
                                tr("Show full message", "查看全文")
                            },
                            style = style.typography.rowTitle,
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onOpenSheet()
                    },
                    modifier = Modifier.testTag("btn-queued-menu-show-all"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                if (isStreaming) tr("Steer next now", "立即引导下一条") else tr("Send next now", "立即发送下一条")
                            } else {
                                if (isStreaming) tr("Steer now", "立即引导") else tr("Send now", "立即发送")
                            },
                            style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isStreaming) Icons.Rounded.Bolt else Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = if (isStreaming) colors.slotAmber else colors.inkReading,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onSteerItem(head)
                    },
                    modifier = Modifier.testTag("btn-queued-menu-send-now"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                tr("Edit last queued", "编辑最近一条")
                            } else {
                                tr("Edit in composer", "回填编辑")
                            },
                            style = style.typography.rowTitle,
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        val target = if (isMultiple) items.last() else head
                        onEditItem(target)
                    },
                    modifier = Modifier.testTag("btn-queued-menu-undo"),
                )

                HorizontalDivider(
                    color = colors.subtleDivider,
                    thickness = 0.75.dp,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                tr("Clear all (${items.size})", "清空全部 (${items.size})")
                            } else {
                                tr("Remove", "删除")
                            },
                            style = style.typography.rowTitle,
                            color = colors.destructiveForeground,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = colors.destructiveForeground,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        if (isMultiple) onClearAll() else onRemoveItem(head)
                    },
                    modifier = Modifier.testTag("btn-queued-menu-delete"),
                )
            }
        }
    }
}

/**
 * Android Material 3 Expressive Bottom Sheet for queued follow-up messages
 * (matching `docs/ue/android/v2-and-queued.png`):
 * - Content-wrapping height (`LazyColumn` capped at `420dp`, zero unused blank space for 1 item).
 * - Header: `Queued · N`, destructive `Clear all` (confirm dialog `Clear N queued messages?` Cancel / Clear), `×` Done.
 * - Full-width guidance line below header.
 * - Single grouped card (`16│40│16`, `72dp` row minHeight): circular index badge (amber `#1`),
 *   2-line message text, subtitle (amber `Next` / `Next · N files` for `#1`, `Queued <relative>` for others),
 *   `Steer` / `Send` capsule on `#1` only, and always-visible `≡` drag handle.
 * - Tap row = restore to composer; swipe left (`SwipeToDismissBox`) = delete + Undo snackbar;
 *   long-press drag = live reorder by key with haptics, `1.03x` lifted scale + elevation;
 *   TalkBack custom actions (`Move up` / `Move down` / `Delete`).
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    var showClearAllConfirm by remember { mutableStateOf(false) }
    var draggingItemId by remember { mutableStateOf<String?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }

    val listState = rememberLazyListState()
    val currentItems by rememberUpdatedState(items)
    val currentOnMoveItem by rememberUpdatedState(onMoveItem)
    val nowEpochMs = remember(items.size) { System.currentTimeMillis() }

    val title = tr("Queued · ${items.size}", "排队 · ${items.size}")
    val guidance = tr(
        "Sent in this order when the turn ends. Steer sends the next one now. Tap to edit, hold to reorder, swipe to delete.",
        "当前轮结束后按此顺序发送。点击引导立即发送下一条。点按编辑，长按拖动排序，左滑删除。",
    )
    val moveUpLabel = tr("Move up", "上移")
    val moveDownLabel = tr("Move down", "下移")
    val deleteLabel = tr("Delete", "删除")

    LaunchedEffect(items.isEmpty()) {
        if (items.isEmpty()) {
            showClearAllConfirm = false
            draggingItemId = null
            draggingOffsetY = 0f
            onDismiss()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PocketIonModalSheet(
            title = title,
            subtitle = null,
            onDismiss = onDismiss,
            showCloseButton = true,
            closeTestTag = "btn-queued-sheet-done",
            sheetModifier = Modifier.testTag("queued-messages-sheet"),
            headerTrailingContent = if (items.isNotEmpty()) {
                {
                    PocketIonTextActionButton(
                        text = tr("Clear all", "清空全部"),
                        onClick = { showClearAllConfirm = true },
                        tint = colors.destructiveForeground,
                        modifier = Modifier.testTag("btn-queued-clear-all"),
                    )
                }
            } else {
                null
            },
        ) {
            Text(
                text = guidance,
                style = style.typography.bodyMedium,
                color = colors.inkSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s12),
            )

            LazyColumn(
                state = listState,
                userScrollEnabled = draggingItemId == null,
                contentPadding = PaddingValues(horizontal = spacing.s4, vertical = spacing.s2),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .graphicsLayer { clip = false }
                    .pointerInput(listState) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startOffset ->
                                if (currentItems.size <= 1) return@detectDragGesturesAfterLongPress
                                val hitY = startOffset.y.toInt() - listState.layoutInfo.beforeContentPadding
                                val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                    hitY in info.offset..(info.offset + info.size)
                                }
                                val hitKey = hit?.key as? String
                                if (hitKey != null) {
                                    draggingItemId = hitKey
                                    draggingOffsetY = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onDragEnd = {
                                draggingItemId = null
                                draggingOffsetY = 0f
                            },
                            onDragCancel = {
                                draggingItemId = null
                                draggingOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                val activeId = draggingItemId ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                draggingOffsetY += dragAmount.y

                                val visibleItems = listState.layoutInfo.visibleItemsInfo
                                val currentInfo = visibleItems.firstOrNull { it.key == activeId }
                                    ?: return@detectDragGesturesAfterLongPress
                                val fromIndex = currentItems.indexOfFirst { it.id == activeId }
                                if (fromIndex < 0) return@detectDragGesturesAfterLongPress

                                val draggedCenterY = currentInfo.offset + currentInfo.size / 2f + draggingOffsetY
                                val targetInfo = if (draggingOffsetY < 0f) {
                                    visibleItems
                                        .filter { it.index < currentInfo.index }
                                        .firstOrNull { candidate ->
                                            draggedCenterY <= candidate.offset + candidate.size / 2f
                                        }
                                } else if (draggingOffsetY > 0f) {
                                    visibleItems
                                        .filter { it.index > currentInfo.index }
                                        .lastOrNull { candidate ->
                                            draggedCenterY >= candidate.offset + candidate.size / 2f
                                        }
                                } else {
                                    null
                                }
                                if (targetInfo != null) {
                                    val toIndex = currentItems.indexOfFirst { it.id == targetInfo.key }
                                    if (toIndex >= 0 && toIndex != fromIndex) {
                                        val deltaOffset = if (toIndex > fromIndex) {
                                            (targetInfo.offset + targetInfo.size - currentInfo.size) - currentInfo.offset
                                        } else {
                                            targetInfo.offset - currentInfo.offset
                                        }
                                        currentOnMoveItem(fromIndex, toIndex)
                                        draggingOffsetY -= deltaOffset.toFloat()
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            },
                        )
                    }
                    .testTag("queued-messages-list"),
            ) {
                itemsIndexed(
                    items = items,
                    key = { _, item -> item.id },
                ) { index, item ->
                    val isFirst = index == 0
                    val isLast = index == items.lastIndex
                    val isDragging = draggingItemId == item.id
                    val cardRadius = style.radii.card
                    val rowShape = when {
                        isDragging || (isFirst && isLast) -> RoundedCornerShape(cardRadius)
                        isFirst -> RoundedCornerShape(topStart = cardRadius, topEnd = cardRadius)
                        isLast -> RoundedCornerShape(bottomStart = cardRadius, bottomEnd = cardRadius)
                        else -> RectangleShape
                    }

                    val currentItem by rememberUpdatedState(item)
                    val currentIndex by rememberUpdatedState(index)
                    val currentRemove by rememberUpdatedState(onRemoveItemWithUndo)

                    val preview = queuedPreviewText(item)
                    val subtitle = queuedRowSubtitle(item = item, index = index, nowEpochMs = nowEpochMs)
                    val dragShadowPx = with(density) { 12.dp.toPx() }

                    val itemModifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 10f else 0f)
                        .then(if (!isDragging) Modifier.animateItem() else Modifier)
                        .graphicsLayer {
                            if (isDragging) {
                                translationY = draggingOffsetY
                                if (!reducedMotion) {
                                    scaleX = 1.03f
                                    scaleY = 1.03f
                                }
                                shadowElevation = dragShadowPx
                                shape = RoundedCornerShape(cardRadius)
                                clip = false
                            }
                        }

                    key(item.id, undoGeneration) {
                        val dismissState = rememberSwipeToDismissBoxState()

                        LaunchedEffect(dismissState.currentValue) {
                            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentRemove(currentItem, currentIndex)
                            }
                        }

                        SwipeToDismissBox(
                            state = dismissState,
                            modifier = itemModifier,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = draggingItemId == null,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(colors.destructiveSurface, shape = rowShape)
                                        .padding(horizontal = spacing.s20),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = deleteLabel,
                                        tint = colors.destructiveForeground,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        val actions = mutableListOf<CustomAccessibilityAction>()
                                        if (index > 0) {
                                            actions.add(
                                                CustomAccessibilityAction(moveUpLabel) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onMoveItem(index, index - 1)
                                                    true
                                                },
                                            )
                                        }
                                        if (index + 1 < items.size) {
                                            actions.add(
                                                CustomAccessibilityAction(moveDownLabel) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onMoveItem(index, index + 1)
                                                    true
                                                },
                                            )
                                        }
                                        actions.add(
                                            CustomAccessibilityAction(deleteLabel) {
                                                onRemoveItemWithUndo(item, index)
                                                true
                                            },
                                        )
                                        customActions = actions
                                    }
                                    .testTag("sheet-queued-row-${item.id}"),
                                shape = rowShape,
                                color = if (isDragging) colors.surfacePopover else colors.surfaceElevated,
                                border = if (isDragging) BorderStroke(1.dp, colors.cardBorder) else null,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
                                            .clickable(
                                                enabled = draggingItemId == null,
                                                role = Role.Button,
                                                onClick = { onEditItem(item) },
                                            )
                                            .padding(
                                                start = spacing.androidRowLeadingInset,
                                                end = spacing.androidRowTrailingInset,
                                                top = spacing.s12,
                                                bottom = spacing.s12,
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        // 40dp leading slot with centered 28dp circular index badge
                                        Box(
                                            modifier = Modifier.width(spacing.androidRowLeadSlotWidth),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isFirst) {
                                                            colors.slotAmber.copy(alpha = if (colors.isDark) 0.20f else 0.14f)
                                                        } else {
                                                            colors.inkReading.copy(alpha = if (colors.isDark) 0.08f else 0.06f)
                                                        },
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = "${index + 1}",
                                                    style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isFirst) colors.slotAmberText else colors.inkSecondary,
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(spacing.androidRowLeadToTextGap))

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                        ) {
                                            Text(
                                                text = preview,
                                                style = style.typography.bodyLarge,
                                                color = colors.inkReading,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = subtitle,
                                                style = style.typography.bodyMedium,
                                                color = if (isFirst) colors.slotAmberText else colors.inkSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("sheet-queued-subtitle-${item.id}"),
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(spacing.s10))

                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                                        ) {
                                            if (isFirst) {
                                                Surface(
                                                    onClick = { onSteerItem(item) },
                                                    shape = CircleShape,
                                                    color = colors.tonalButtonBackground,
                                                    tonalElevation = 0.dp,
                                                    modifier = Modifier
                                                        .height(36.dp)
                                                        .testTag("btn-sheet-steer-queued-${item.id}"),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = spacing.s14),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isStreaming) Icons.Rounded.Bolt else Icons.Rounded.ArrowUpward,
                                                            contentDescription = null,
                                                            tint = if (isStreaming) colors.slotAmber else colors.inkReading,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                        Text(
                                                            text = if (isStreaming) tr("Steer", "引导") else tr("Send", "发送"),
                                                            style = MaterialTheme.typography.labelLarge.copy(
                                                                fontSize = 13.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = colors.inkReading,
                                                        )
                                                    }
                                                }
                                            }

                                            Icon(
                                                imageVector = Icons.Rounded.Menu,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .testTag("queued-drag-handle-${item.id}"),
                                            )
                                        }
                                    }

                                    if (!isLast && !isDragging) {
                                        HorizontalDivider(
                                            color = colors.subtleDivider,
                                            thickness = style.metrics.dividerThickness,
                                            modifier = Modifier.padding(start = spacing.androidRowTextStartX),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showClearAllConfirm && items.isNotEmpty()) {
            val confirmTitle = if (items.size == 1) {
                tr("Clear 1 queued message?", "清空 1 条排队消息？")
            } else {
                tr("Clear ${items.size} queued messages?", "清空 ${items.size} 条排队消息？")
            }
            PocketIonConfirmDialog(
                title = confirmTitle,
                message = tr(
                    "Queued follow-up messages for this conversation will be removed.",
                    "此会话的排队消息将被清除。",
                ),
                confirmText = tr("Clear", "清空"),
                cancelText = tr("Cancel", "取消"),
                isDestructive = true,
                dialogTestTag = "dialog-queued-clear-all",
                confirmTestTag = "btn-queued-clear-all-confirm",
                cancelTestTag = "btn-queued-clear-all-cancel",
                onConfirm = {
                    showClearAllConfirm = false
                    onClearAll()
                },
                onDismiss = { showClearAllConfirm = false },
            )
        }
    }
}
