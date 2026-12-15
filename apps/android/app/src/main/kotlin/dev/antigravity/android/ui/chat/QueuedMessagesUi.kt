package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Board 061 Android Material 3 Expressive Bottom Sheet for inspecting and managing queued messages:
 * - [PocketIonModalSheet] header: `"Queued · N"`, subtitle, destructive `"Clear all"` text action, `×` Close
 * - Borderless `r20` `surfaceElevated` cards (`padding 14dp/12dp`, zero inner dividers)
 * - `#1 · Next` in `slotAmberText`, body in `bodyLarge` (`16sp`), bottom row with two `36dp` circle
 *   Edit/Delete buttons on left and `36dp` neutral elevated `"Steer"` pill with amber Bolt icon on right.
 */
@Composable
fun QueuedMessagesBottomSheet(
    items: List<QueuedMessageItem>,
    isStreaming: Boolean,
    onEditItem: (QueuedMessageItem) -> Unit,
    onSteerItem: (QueuedMessageItem) -> Unit,
    onRemoveItem: (QueuedMessageItem) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    val title = tr("Queued · ${items.size}", "排队 · ${items.size}")
    val subtitle = if (isStreaming) {
        tr(
            "Sent in order after this turn. Steer sends one at the next step.",
            "当前轮结束后按顺序发送。点击引导可在下一步发送。",
        )
    } else {
        tr(
            "Waiting to send in order. Tap Send to dispatch now or edit in composer.",
            "等待按顺序发送。可点击立即发送，或回填到输入框编辑。",
        )
    }

    PocketIonModalSheet(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        showCloseButton = true,
        closeTestTag = "btn-queued-sheet-done",
        sheetModifier = Modifier
            .heightIn(max = 580.dp)
            .testTag("queued-messages-sheet"),
        headerTrailingContent = if (items.size >= 2) {
            {
                PocketIonTextActionButton(
                    text = tr("Clear all", "清空全部"),
                    onClick = onClearAll,
                    tint = colors.destructiveForeground,
                    modifier = Modifier.testTag("btn-queued-clear-all"),
                )
            }
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.s4),
            verticalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            items.forEachIndexed { index, item ->
                val fullText = item.text.trim().ifEmpty {
                    val labels = item.attachments.map { it.label }.filter { it.isNotBlank() }
                    if (labels.isNotEmpty()) {
                        labels.joinToString(", ")
                    } else {
                        val count = item.attachments.size
                        if (count == 1) tr("1 attachment", "1 个附件") else tr("$count attachments", "$count 个附件")
                    }
                }
                val iconCircleBg = colors.inkReading.copy(alpha = if (colors.isDark) 0.06f else 0.05f)
                val editCd = tr("Edit queued message", "编辑排队消息")
                val removeCd = tr("Remove queued message", "删除排队消息")

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sheet-queued-row-${item.id}"),
                    shape = RoundedCornerShape(style.radii.card),
                    color = colors.surfaceElevated,
                    border = null,
                    tonalElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = spacing.s14,
                                end = spacing.s14,
                                top = spacing.s12,
                                bottom = spacing.s12,
                            ),
                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                        ) {
                            if (index == 0) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = colors.slotAmberText,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = if (index == 0) {
                                    tr("#1 · Next", "#1 · 下一条")
                                } else {
                                    "#${index + 1}"
                                },
                                style = style.typography.labelMedium.copy(
                                    fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (index == 0) colors.slotAmberText else colors.inkSecondary,
                            )

                            if (item.attachments.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .height(20.dp)
                                        .clip(CircleShape)
                                        .background(colors.surfaceWell)
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AttachFile,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Text(
                                        text = "${item.attachments.size}",
                                        style = style.typography.labelSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                            }
                        }

                        Text(
                            text = fullText,
                            style = style.typography.bodyLarge,
                            color = colors.inkReading,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(iconCircleBg)
                                    .clickable(role = Role.Button, onClick = { onEditItem(item) })
                                    .semantics { contentDescription = editCd }
                                    .testTag("btn-sheet-edit-queued-${item.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = editCd,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(iconCircleBg)
                                    .clickable(role = Role.Button, onClick = { onRemoveItem(item) })
                                    .semantics { contentDescription = removeCd }
                                    .testTag("btn-sheet-remove-queued-${item.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = removeCd,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }

                            Spacer(modifier = Modifier.weight(1f))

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
                    }
                }
            }
        }
    }
}
