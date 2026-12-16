package dev.antigravity.android.ui.home

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ApprovalRiskLevel
import dev.antigravity.shared.domain.BatchApprovalItem
import dev.antigravity.shared.domain.BatchApprovalItemOutcome
import dev.antigravity.shared.model.CascadeSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface ApproveAllRowState {
    data object Idle : ApproveAllRowState
    data object Running : ApproveAllRowState
    data object Approved : ApproveAllRowState
    data object Changed : ApproveAllRowState
    data class Failed(val message: String) : ApproveAllRowState
}

/**
 * Batch approval review sheet (`v2-and-review-asks`):
 * - Lists pending approvals oldest-first with M3 checkboxes, title, and full command preview.
 * - Pre-checks low/standard risk items; leaves HIGH risk items unchecked with coral reason.
 * - Renders question-only rows disabled with "Needs your answer — open it" opening the chat on tap.
 * - Authenticates once via [onBatchBiometricPrompt] for the whole batch and resolves sequentially
 *   by `(cascadeId, stepIndex)` without modifying `activeCascadeId`.
 */
@Composable
internal fun ApproveAllSheet(
    coordinator: AntigravityCoreCoordinator,
    summaries: List<CascadeSummary>,
    onOpenConversation: (String) -> Unit,
    onBatchBiometricPrompt: (title: String, onSuccess: () -> Unit, onCancel: () -> Unit) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val items = remember(summaries) {
        coordinator.buildBatchApprovalItems(summaries)
    }
    val selectedIds = remember(items) {
        mutableStateMapOf<String, Boolean>().apply {
            items.forEach { item ->
                put(item.cascadeId, item.isPreselected)
            }
        }
    }
    val rowStates = remember(items) {
        mutableStateMapOf<String, ApproveAllRowState>()
    }
    var isRunningBatch by remember { mutableStateOf(false) }
    var completedAllowedCount by remember { mutableStateOf<Int?>(null) }

    val selectedItems = items.filter { item ->
        !item.isQuestionOnly &&
            selectedIds[item.cascadeId] == true &&
            rowStates[item.cascadeId] != ApproveAllRowState.Approved
    }
    val selectedCount = selectedItems.size
    val allowLabel = tr("Allow $selectedCount", "允许 $selectedCount 项")
    val biometricTitle = tr(
        "Approve $selectedCount pending actions",
        "批准 $selectedCount 项待处理操作",
    )
    val allowAccessibilityLabel = tr(
        "Allow $selectedCount, confirms with fingerprint or screen lock",
        "允许 $selectedCount 项，使用指纹或锁屏验证",
    )

    fun runBatchFor(targets: List<BatchApprovalItem>) {
        if (targets.isEmpty() || isRunningBatch) return
        scope.launch {
            isRunningBatch = true
            var anyIncomplete = false
            for (item in targets) {
                rowStates[item.cascadeId] = ApproveAllRowState.Running
                when (val outcome = coordinator.resolveBatchApprovalItem(item.toTarget())) {
                    BatchApprovalItemOutcome.Approved -> {
                        rowStates[item.cascadeId] = ApproveAllRowState.Approved
                    }
                    BatchApprovalItemOutcome.Changed -> {
                        selectedIds[item.cascadeId] = false
                        rowStates[item.cascadeId] = ApproveAllRowState.Changed
                        anyIncomplete = true
                    }
                    BatchApprovalItemOutcome.SkippedQuestion -> {
                        selectedIds[item.cascadeId] = false
                        anyIncomplete = true
                    }
                    is BatchApprovalItemOutcome.Failed -> {
                        rowStates[item.cascadeId] = ApproveAllRowState.Failed(outcome.message)
                        anyIncomplete = true
                    }
                }
            }
            isRunningBatch = false
            if (!anyIncomplete) {
                completedAllowedCount = targets.size
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                delay(800L)
                onDismiss()
            }
        }
    }

    fun retrySingle(item: BatchApprovalItem) {
        if (isRunningBatch) return
        scope.launch {
            isRunningBatch = true
            rowStates[item.cascadeId] = ApproveAllRowState.Running
            when (val outcome = coordinator.resolveBatchApprovalItem(item.toTarget())) {
                BatchApprovalItemOutcome.Approved -> {
                    rowStates[item.cascadeId] = ApproveAllRowState.Approved
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                BatchApprovalItemOutcome.Changed -> {
                    selectedIds[item.cascadeId] = false
                    rowStates[item.cascadeId] = ApproveAllRowState.Changed
                }
                BatchApprovalItemOutcome.SkippedQuestion -> {
                    selectedIds[item.cascadeId] = false
                }
                is BatchApprovalItemOutcome.Failed -> {
                    rowStates[item.cascadeId] = ApproveAllRowState.Failed(outcome.message)
                }
            }
            isRunningBatch = false
        }
    }

    PocketIonModalSheet(
        title = tr("Approve all", "全部批准"),
        onDismiss = { if (!isRunningBatch) onDismiss() },
        showCloseButton = true,
        closeTestTag = "btn-close-approve-all-sheet",
        modifier = modifier,
        sheetModifier = Modifier
            .heightIn(max = 640.dp)
            .testTag("approve-all-sheet"),
        scrimTestTag = "approve-all-sheet-scrim",
        contentPadding = PaddingValues(
            start = spacing.s16,
            end = spacing.s16,
            bottom = spacing.s16,
        ),
        footer = {
            val allowedDoneCount = completedAllowedCount
            val isCompleted = allowedDoneCount != null
            val enabled = !isRunningBatch && !isCompleted && selectedCount > 0
            val footerText = if (allowedDoneCount != null) {
                tr("Allowed $allowedDoneCount", "已允许 $allowedDoneCount 项")
            } else {
                allowLabel
            }
            val footerCd = if (allowedDoneCount != null) {
                footerText
            } else {
                allowAccessibilityLabel
            }
            Surface(
                shape = CircleShape,
                color = colors.monochromeCtaBackground.copy(alpha = if (enabled || isCompleted) 1f else 0.35f),
                contentColor = colors.monochromeCtaForeground,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = footerCd
                    }
                    .clickable(enabled = enabled, role = Role.Button) {
                        val snapshot = selectedItems.toList()
                        if (snapshot.isEmpty()) return@clickable
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onBatchBiometricPrompt(
                            biometricTitle,
                            { runBatchFor(snapshot) },
                            {},
                        )
                    }
                    .testTag("btn-approve-all-submit"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.monochromeCtaForeground,
                        )
                    } else if (isRunningBatch) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = colors.monochromeCtaForeground,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.monochromeCtaForeground,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = footerText,
                        style = style.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.monochromeCtaForeground,
                    )
                }
            }
        },
    ) {
        Text(
            text = tr(
                "Check what will run. Risky asks stay off until you turn them on; questions need an answer.",
                "先核对将要执行的内容。高风险操作默认关闭，需手动勾选；问题类需要进入会话回复。",
            ),
            style = style.typography.bodySmall,
            color = colors.inkSecondary,
            modifier = Modifier
                .padding(horizontal = spacing.s4, vertical = spacing.s4)
                .testTag("approve-all-sheet-subtitle"),
        )
        Spacer(modifier = Modifier.height(spacing.s8))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.surfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
        ) {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(items, key = { _, item -> item.cascadeId }) { index, item ->
                    val state = rowStates[item.cascadeId] ?: ApproveAllRowState.Idle
                    val checked = selectedIds[item.cascadeId] == true
                    ApproveAllSheetRow(
                        item = item,
                        state = state,
                        checked = checked,
                        isRunningBatch = isRunningBatch,
                        onToggle = {
                            if (!item.isQuestionOnly && !isRunningBatch && state != ApproveAllRowState.Approved) {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                val next = !checked
                                selectedIds[item.cascadeId] = next
                                if (next && state == ApproveAllRowState.Changed) {
                                    rowStates[item.cascadeId] = ApproveAllRowState.Idle
                                }
                            }
                        },
                        onOpenConversation = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onOpenConversation(item.cascadeId)
                        },
                        onRetry = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            retrySingle(item)
                        },
                    )
                    if (index < items.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 54.dp),
                            thickness = 1.dp,
                            color = colors.subtleDivider,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApproveAllSheetRow(
    item: BatchApprovalItem,
    state: ApproveAllRowState,
    checked: Boolean,
    isRunningBatch: Boolean,
    onToggle: () -> Unit,
    onOpenConversation: () -> Unit,
    onRetry: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors

    val localizedReason = item.riskReason?.let { raw ->
        when (raw) {
            "Merges into main · deletes the branch" -> tr(
                "Merges into main · deletes the branch",
                "合并到 main · 删除分支",
            )
            "Merges a pull request" -> tr("Merges a pull request", "合并 Pull Request")
            "Destructive, privileged, or external mutation" -> tr(
                "Destructive, privileged, or external mutation",
                "破坏性、提权或外部变更命令",
            )
            else -> raw
        }
    }

    if (item.isQuestionOnly) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenConversation)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("approve-all-question-${item.cascadeId}"),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChatBubble,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = item.title,
                    style = style.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.commandPreview.isNotEmpty()) {
                    Text(
                        text = item.commandPreview,
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                    )
                }
                Text(
                    text = tr("Needs your answer — open it", "需要你回复 — 点此打开"),
                    style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkSecondary,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                enabled = !isRunningBatch && state != ApproveAllRowState.Approved && state != ApproveAllRowState.Running,
                onClick = onToggle,
            )
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
            .testTag("approve-all-row-${item.cascadeId}"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (state) {
                ApproveAllRowState.Running -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.inkReading,
                    )
                }
                ApproveAllRowState.Approved -> {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.slotEmerald),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.monochromeCtaForeground,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                is ApproveAllRowState.Failed -> {
                    Icon(
                        imageVector = Icons.Rounded.Error,
                        contentDescription = null,
                        tint = colors.slotCoral,
                        modifier = Modifier.size(20.dp),
                    )
                }
                ApproveAllRowState.Idle, ApproveAllRowState.Changed -> {
                    if (checked) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.monochromeCtaBackground),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.monochromeCtaForeground,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(2.dp, colors.inkMuted, RoundedCornerShape(6.dp)),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = item.title,
                style = style.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.commandPreview.isNotEmpty()) {
                Text(
                    text = item.commandPreview,
                    style = if (item.isCommandPreview) {
                        style.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 17.sp,
                        )
                    } else {
                        style.typography.bodySmall
                    },
                    color = if (item.isCommandPreview) colors.inkBody else colors.inkSecondary,
                )
            }
            if (!localizedReason.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.testTag("approve-all-risk-${item.cascadeId}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = colors.slotCoral,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(13.dp),
                    )
                    Text(
                        text = localizedReason,
                        style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.slotCoralText,
                    )
                }
            }
            if (state == ApproveAllRowState.Changed) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.testTag("approve-all-changed-${item.cascadeId}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = colors.slotCoral,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(13.dp),
                    )
                    Text(
                        text = tr("Changed — review", "内容已变化 — 请核对"),
                        style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.slotCoralText,
                    )
                }
            } else if (state is ApproveAllRowState.Failed) {
                Text(
                    text = state.message,
                    style = style.typography.labelSmall,
                    color = colors.slotCoralText,
                    modifier = Modifier.testTag("approve-all-error-${item.cascadeId}"),
                )
            }
        }

        when (state) {
            ApproveAllRowState.Approved -> {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.slotEmeraldText,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp)
                        .testTag("approve-all-approved-${item.cascadeId}"),
                )
            }
            is ApproveAllRowState.Failed -> {
                Surface(
                    shape = CircleShape,
                    color = colors.tonalButtonBackground,
                    border = BorderStroke(1.dp, colors.subtleDivider),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !isRunningBatch, onClick = onRetry)
                        .testTag("approve-all-retry-${item.cascadeId}"),
                ) {
                    Text(
                        text = tr("Retry", "重试"),
                        style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.tonalButtonForeground,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            ApproveAllRowState.Changed -> {
                IconButton(
                    onClick = onOpenConversation,
                    modifier = Modifier
                        .size(28.dp)
                        .testTag("approve-all-inspect-${item.cascadeId}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            ApproveAllRowState.Idle, ApproveAllRowState.Running -> {
                if (item.riskLevel == ApprovalRiskLevel.HIGH) {
                    IconButton(
                        onClick = onOpenConversation,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("approve-all-inspect-${item.cascadeId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
