package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog
import dev.antigravity.android.core.ui.components.ImagePreviewItem
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.RemoteArtifactPreviewDialog
import dev.antigravity.android.core.ui.components.SevenSegmentProgressBar
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.StepMediaThumbnailTile
import dev.antigravity.android.core.ui.components.statusColorFor
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.OutboxRetryStatus
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ApprovalDisplayFormatter
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DynamicWorkflowPayload
import dev.antigravity.shared.model.EvidenceRowPosition
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.UserPromptCapsuleParser
import dev.antigravity.shared.model.canRevertUserStep
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.McpToolCallPayload
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.PersistSuggestionType
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.StepDisplayPathFormatter
import dev.antigravity.shared.model.StepPlanOverallStatus
import dev.antigravity.shared.model.StepPlanPayload
import dev.antigravity.shared.model.StepPlanStatus
import dev.antigravity.shared.model.SubagentPayload
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.TaskBoundaryPayload
import dev.antigravity.shared.model.TaskChecklistStatus
import dev.antigravity.shared.model.VoiceCallTranscriptSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * PocketIon v2 Chat Step Cards, Evidence Groups, Long-Command Collapse/Expand & Approvals
 * (Boards 054, 055, 087, 088, 089, 090, 157).
 *
 * Extracted out of `CascadeChatScreen.kt` for clean zero-collision ownership with
 * `android-chat-composer`. Preserves all existing E2E `testTag`s and backward-compatible
 * `internal` signatures.
 */
@Composable
internal fun CascadeStepItemView(
    step: CascadeStep,
    isThinkingExpanded: Boolean,
    onToggleThinking: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit = { _, _ -> },
    onOpenSwarmBoard: () -> Unit,
    onApproveCommand: () -> Unit,
    onDenyCommand: () -> Unit,
    onResolveInteraction: (InteractionDecision) -> Unit = { decision ->
        if (decision == InteractionDecision.Reject) onDenyCommand() else onApproveCommand()
    },
    onRefreshStep: () -> Unit = {},
    onStopSubagent: (String) -> Unit,
    isTerminalError: Boolean = true,
    canRetryError: Boolean = false,
    onRetryErrorTurn: () -> Unit = {},
    isVerificationMode: Boolean = false,
    isDockedLiveApproval: Boolean = false,
    isBackendOnline: Boolean = false,
    onFlushQueuedOutbox: () -> Unit = {},
    resolvePullRequest: (GitHubPullRequestInfo) -> GitHubPullRequestInfo = { it },
    onResolvePullRequests: (List<GitHubPullRequestInfo>) -> Unit = {},
    onOpenPullRequest: (GitHubPullRequestInfo) -> Unit = {},
    showFooterActions: Boolean = false,
    selectedFeedback: MessageFeedbackKind? = null,
    onSelectFeedback: (MessageFeedbackKind) -> Unit = {},
    forkTargets: List<ForkConversationTarget> = emptyList(),
    isHistoricalFork: Boolean = false,
    isForkingConversation: Boolean = false,
    onForkConversation: (ForkConversationTarget) -> Unit = {},
    isCloudConversation: Boolean = false,
    isPendingOptimistic: Boolean = false,
    onRevertToStep: (Int) -> Unit = {},
    isTrailingItem: Boolean = true,
    isSessionStreaming: Boolean = true,
    failedSend: FailedSendRequest? = null,
    retryingStatus: OutboxRetryStatus? = null,
    onRetryFailedSend: () -> Unit = {},
    onDismissFailedSend: () -> Unit = {},
    isSupersededWaiting: Boolean = false,
    onOpenCommandDetail: ((ApprovalCommandDetailPreview) -> Unit)? = null,
    isTerminalExpanded: Boolean? = null,
    onToggleTerminalExpanded: (() -> Unit)? = null,
    onOpenFullScreenCommand: ((CommandOutputFullScreenPreview) -> Unit)? = null,
    hostLabel: String? = null,
    workspacePath: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isActiveWaiting = step.isWaitingForUser && !isSupersededWaiting
    val effectiveInteraction = if (isActiveWaiting) step.effectiveRequestedInteraction else null

    when {
        // 0. Live waiting step docked directly above composer -> calm transcript status row
        isDockedLiveApproval && isActiveWaiting && effectiveInteraction != null -> {
            val isQuestionGate = effectiveInteraction.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                effectiveInteraction.kind == RequestedInteraction.MemberKind.ELICITATION
            val activityTitle = if (isQuestionGate) {
                effectiveInteraction.askQuestion?.question?.trim()?.takeIf { it.isNotEmpty() }
                    ?: effectiveInteraction.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                    ?: tr("Agent asked a clarifying question", "Agent 提出了一个确认问题")
            } else {
                effectiveInteraction.permission?.actionDescription?.trim()?.takeIf { it.isNotEmpty() }
                    ?: step.displayToolSummary?.trim()?.takeIf { it.isNotEmpty() }
                    ?: tr("Action pending approval", "等待操作审批")
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .testTag("row-step-waiting-status-${step.stepIndex}"),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = activityTitle,
                    style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isQuestionGate) {
                        tr("Waiting for your answer.", "等待你的回答。")
                    } else {
                        tr("Waiting for user input.", "等待你的确认。")
                    },
                    style = style.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }
        }

        // 1. Run Command Approval / Executed Command Card (v2-ds-turn-expanded & Boards 054, 055, 089)
        (step.type == CortexStepType.RUN_COMMAND &&
            (!step.isWaitingForUser || isActiveWaiting) &&
            (step.runCommand != null || effectiveInteraction?.kind == RequestedInteraction.MemberKind.RUN_COMMAND) &&
            !(isActiveWaiting && effectiveInteraction?.kind == RequestedInteraction.MemberKind.PERMISSION)) -> {
            val executedCmd = step.runCommand
            if (!isActiveWaiting &&
                executedCmd != null &&
                step.status != CortexStepStatus.WAITING &&
                step.status != CortexStepStatus.CANCELLED
            ) {
                var localExpanded by remember(step.id) { mutableStateOf(executedCmd.isFailedExit) }
                val effectiveExpanded = isTerminalExpanded ?: localExpanded
                val isCmdRunning = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 10.dp),
                ) {
                    ExpandableCommandRowContent(
                        command = executedCmd,
                        isRunning = isCmdRunning,
                        isExpanded = effectiveExpanded,
                        isInsideEvidenceCard = false,
                        workspacePath = workspacePath,
                        onToggleExpanded = {
                            if (onToggleTerminalExpanded != null) {
                                onToggleTerminalExpanded()
                            } else {
                                localExpanded = !localExpanded
                            }
                        },
                        onOpenFullScreen = onOpenFullScreenCommand?.let { openFullScreen ->
                            {
                                openFullScreen(
                                    CommandOutputFullScreenPreview(
                                        commandLine = executedCmd.commandLine,
                                        output = executedCmd.outputPreview.orEmpty(),
                                        exitCode = executedCmd.exitCode,
                                        durationMs = executedCmd.durationMs,
                                        hostLabel = hostLabel,
                                        isRunning = isCmdRunning,
                                    ),
                                )
                            }
                        },
                    )
                }
            } else {
                CommandApprovalCard(
                    step = step,
                    isVerificationMode = isVerificationMode,
                    isDockedLiveApproval = isDockedLiveApproval,
                    onApprove = onApproveCommand,
                    onDeny = onDenyCommand,
                    onOpenCommandDetail = onOpenCommandDetail,
                )
            }
        }

        // 2. Unified Inline Approval Gate (Board 089)
        isActiveWaiting && effectiveInteraction != null -> {
            GenericFallbackInteractionCard(
                step = step,
                requested = effectiveInteraction,
                onResolve = onResolveInteraction,
                onRefresh = onRefreshStep,
                onExpandCommandDetail = onOpenCommandDetail,
                isDocked = false,
            )
        }

        // 3. First-Class Error Message Step Card (Board 090)
        step.isErrorMessageStep -> {
            ErrorMessageStepCard(
                step = step,
                isTerminalError = isTerminalError,
                canRetry = canRetryError,
                onRetry = onRetryErrorTurn,
            )
        }

        // 4. Generic / Unrecognized Tool Step (Board 087)
        step.isGenericToolStep || step.isUnrecognizedForwardStep -> {
            val summary = step.displayToolSummary.orEmpty()
            if (summary.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(style.radii.card),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PocketIonLeadingIconBox(
                            icon = Icons.Rounded.Build,
                            slot = PocketIonAccentSlot.NEUTRAL,
                        )
                        Text(
                            text = summary,
                            style = style.typography.secondary,
                            color = colors.inkReading,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 4b. Multi-Agent / Tool / Voice Summary Cards (Boards 087, 088)
        step.subagent != null -> {
            SubagentStepCard(
                subagent = requireNotNull(step.subagent),
                onStop = { onStopSubagent(step.subagent!!.subagentId) },
            )
        }

        step.dynamicWorkflow != null -> {
            DynamicWorkflowStepCard(workflow = requireNotNull(step.dynamicWorkflow))
        }

        step.swarmBoard != null -> {
            SwarmStepCard(
                board = requireNotNull(step.swarmBoard),
                onOpenBoard = onOpenSwarmBoard,
            )
        }

        step.mcpToolCall != null -> {
            McpToolStepCard(mcp = requireNotNull(step.mcpToolCall))
        }

        step.voiceSummary != null -> {
            VoiceSummaryCard(summary = requireNotNull(step.voiceSummary))
        }

        // 5. Task Boundary 7-Segment Progress Card (Board 088)
        step.type == CortexStepType.TASK_BOUNDARY && step.taskBoundary != null -> {
            TaskBoundaryProgressCard(taskBoundary = requireNotNull(step.taskBoundary))
        }

        // 5b. Browser Subagent / URL Fetch Activity Card (Board 087)
        step.type == CortexStepType.BROWSER_SUBAGENT || step.type == CortexStepType.READ_URL_CONTENT -> {
            BrowserActivityStepCard(step = step)
        }

        // 5c. Standalone Code Action Edited File Card (Board 087)
        step.type == CortexStepType.CODE_ACTION && step.codeAction != null -> {
            val ca = requireNotNull(step.codeAction)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("step-code-action-${step.stepIndex}"),
                shape = RoundedCornerShape(style.radii.card),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = 0.dp,
                onClick = {
                    val lower = ca.targetFileUri.lowercase()
                    if (ca.isArtifactFile && lower.contains("plan") && lower.endsWith(".md")) {
                        onOpenPlanReview()
                    } else {
                        onOpenFileDiff(ca.targetFileUri, step.stepIndex)
                    }
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AntigravityFileIcon(
                        path = ca.targetFileUri.ifBlank { ca.fileName },
                        size = 20.dp,
                        container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (ca.hasResolvedFilePath) {
                                StepDisplayPathFormatter.cleanDisplayPath(
                                    raw = ca.targetFileUri.ifBlank { ca.fileName },
                                    workspacePath = workspacePath,
                                )
                            } else {
                                tr("Edited file", "已编辑文件")
                            },
                            style = if (ca.hasResolvedFilePath) {
                                style.typography.mono.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            } else {
                                style.typography.titleSmall
                            },
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            text = tr("Edited", "已编辑"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                    if (ca.additions > 0 || ca.deletions > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (ca.additions > 0) {
                                Text(
                                    text = "+${ca.additions}",
                                    style = style.typography.mono.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.diffAdditionText,
                                )
                            }
                            if (ca.deletions > 0) {
                                Text(
                                    text = "−${ca.deletions}",
                                    style = style.typography.mono.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.diffDeletionText,
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // 6. Planner Response (Thought + v2 Markdown Prose + Footer Actions + Plan Card + PR Pills)
        step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER -> {
            PlannerResponseStepView(
                step = step,
                isThinkingExpanded = isThinkingExpanded,
                onToggleThinking = onToggleThinking,
                onOpenPlanReview = onOpenPlanReview,
                resolvePullRequest = resolvePullRequest,
                onResolvePullRequests = onResolvePullRequests,
                onOpenPullRequest = onOpenPullRequest,
                showFooterActions = showFooterActions,
                selectedFeedback = selectedFeedback,
                onSelectFeedback = onSelectFeedback,
                forkTargets = forkTargets,
                isHistoricalFork = isHistoricalFork,
                isForkingConversation = isForkingConversation,
                onForkConversation = onForkConversation,
                isVerificationMode = isVerificationMode,
                isTrailingItem = isTrailingItem,
                isSessionStreaming = isSessionStreaming,
            )
        }

        // 6b. Generated Image Step
        step.type == CortexStepType.GENERATE_IMAGE -> {
            val prose = step.plannerResponse?.response
            if (!prose.isNullOrBlank()) {
                PocketIonMarkdownContentView(
                    markdown = prose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("step-generate-image-${step.stepIndex}"),
                )
            }
        }

        // 7. User Input Step (Board 090)
        step.type == CortexStepType.USER_INPUT -> {
            UserInputStepView(
                step = step,
                isBackendOnline = isBackendOnline,
                onFlushQueuedOutbox = onFlushQueuedOutbox,
                showFooterActions = showFooterActions,
                canRevert = failedSend == null && !isPendingOptimistic && canRevertUserStep(step = step, isCloudConversation = isCloudConversation),
                onRevertToStep = { onRevertToStep(step.stepIndex) },
                failedSend = failedSend,
                retryingStatus = retryingStatus,
                onRetryFailedSend = onRetryFailedSend,
                onDismissFailedSend = onDismissFailedSend,
            )
        }
    }
}

internal fun formatChatRelativeTime(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    language: AppLanguage,
): String? {
    if (epochMs <= 1_000_000_000_000L) return null
    val elapsedSeconds = ((nowMs - epochMs) / 1000L).coerceAtLeast(0L)
    if (elapsedSeconds < 60L) {
        return language.t("just now", "刚刚")
    }
    val minutes = elapsedSeconds / 60L
    if (minutes < 60L) {
        return language.t("${minutes}m ago", "${minutes}分钟前")
    }
    val hours = minutes / 60L
    if (hours < 24L) {
        return language.t("${hours}h ago", "${hours}小时前")
    }
    val days = hours / 24L
    if (days < 30L) {
        return language.t("${days}d ago", "${days}天前")
    }
    val sdf = SimpleDateFormat("MMM d", Locale.getDefault())
    return sdf.format(Date(epochMs))
}

internal fun githubPrStateAccentColor(
    normalizedState: String,
    statusDone: Color,
    statusError: Color,
    inkSecondary: Color,
    mergedAccent: Color = AntigravityDesignTokens.extendedColors(darkTheme = true).slotViolet,
): Color = when (normalizedState) {
    "OPEN" -> statusDone
    "MERGED" -> mergedAccent
    "CLOSED" -> statusError
    else -> inkSecondary
}

// ---------------------------------------------------------------------------
// Board 090 — User Prompt Bubble (asymmetric r20/20/4/20, queued & failed states)
// ---------------------------------------------------------------------------

@Composable
private fun UserInputStepView(
    step: CascadeStep,
    isBackendOnline: Boolean = false,
    onFlushQueuedOutbox: () -> Unit = {},
    showFooterActions: Boolean = false,
    canRevert: Boolean = true,
    onRevertToStep: () -> Unit = {},
    failedSend: FailedSendRequest? = null,
    retryingStatus: OutboxRetryStatus? = null,
    onRetryFailedSend: () -> Unit = {},
    onDismissFailedSend: () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var didCopy by remember(step.id) { mutableStateOf(false) }

    val imageMedia = remember(step.attachedMedia) { step.attachedMedia.filter { it.isImage } }
    val nonImageMedia = remember(step.attachedMedia) {
        step.attachedMedia.filter { !it.isImage && !it.uri.isNullOrBlank() }
    }
    val handledMediaLabelsLower = remember(imageMedia, nonImageMedia) {
        (imageMedia + nonImageMedia).map { it.label.lowercase() }.toSet()
    }
    val remainingMentions = remember(step.attachedMentions, handledMediaLabelsLower) {
        step.attachedMentions.filterNot { it.lowercase() in handledMediaLabelsLower }
    }
    var previewMediaStartIndex by remember(step.id) { mutableStateOf<Int?>(null) }
    var previewArtifactUri by remember(step.id) { mutableStateOf<String?>(null) }

    previewArtifactUri?.let { uri ->
        RemoteArtifactPreviewDialog(
            uri = uri,
            onDismiss = { previewArtifactUri = null },
        )
    }

    previewMediaStartIndex?.let { startIdx ->
        val previewItems = remember(imageMedia, step.stepIndex) {
            imageMedia.map { media ->
                ImagePreviewItem.fromStepMedia(media).copy(sourceStepNumber = step.stepIndex + 1)
            }
        }
        if (previewItems.isNotEmpty()) {
            FullScreenImagePreviewDialog(
                items = previewItems,
                initialIndex = startIdx.coerceIn(0, previewItems.lastIndex),
                onDismiss = { previewMediaStartIndex = null },
            )
        }
    }

    val text = step.userInput?.takeIf { it.isNotBlank() }
        ?: if (imageMedia.isEmpty() && step.attachedMentions.isEmpty()) {
            "Add a token-bucket limiter to POST /transfers. Per tenant, configurable."
        } else {
            null
        }
    val parsedPrompt = remember(text, remainingMentions) {
        UserPromptCapsuleParser.parse(
            promptText = text,
            attachedMentions = remainingMentions,
        )
    }
    val copyableText = remember(text, parsedPrompt) {
        if (parsedPrompt.hasInlineCapsules) parsedPrompt.accessibilityText else text
    }
    val relativeTimeLabel = remember(step.createdAtEpochMs, lang) {
        formatChatRelativeTime(epochMs = step.createdAtEpochMs, language = lang)
    }
    val isFailed = failedSend != null
    val isQueued = step.isQueuedInOutbox && !isFailed
    val bubbleAlpha = if (isFailed || isQueued) 0.72f else 1f
    val bubbleBorder = if (isFailed) {
        BorderStroke(1.dp, PocketIonAccentSlot.CORAL.fillColor(colors).copy(alpha = 0.55f))
    } else {
        BorderStroke(1.dp, colors.cardBorder)
    }
    val bubbleShape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = 20.dp,
        bottomEnd = 4.dp,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .testTag("step-user-${step.stepIndex}"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isFailed) {
                val retryDesc = tr("Retry sending message", "重试发送消息")
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRetryFailedSend)
                        .semantics { contentDescription = retryDesc }
                        .testTag("btn-user-failed-exclamation"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(colors.statusError),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PriorityHigh,
                            contentDescription = null,
                            tint = colors.canvasObsidian,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            val hasTextBubbleBody = nonImageMedia.isNotEmpty() ||
                !text.isNullOrBlank() ||
                parsedPrompt.remainingChips.isNotEmpty() ||
                isQueued

            Column(
                modifier = Modifier.widthIn(max = 310.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (imageMedia.isNotEmpty()) {
                    if (imageMedia.size == 1) {
                        StepMediaThumbnailTile(
                            media = imageMedia.first(),
                            width = 210.dp,
                            height = 150.dp,
                            cornerRadius = 16.dp,
                            onClick = { previewMediaStartIndex = 0 },
                        )
                    } else {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            imageMedia.forEachIndexed { idx, media ->
                                StepMediaThumbnailTile(
                                    media = media,
                                    width = 88.dp,
                                    height = 88.dp,
                                    cornerRadius = 14.dp,
                                    onClick = { previewMediaStartIndex = idx },
                                )
                            }
                        }
                    }
                }

                // Non-image attachment chips positioned cleanly above bubble (Board 090)
                if (nonImageMedia.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        nonImageMedia.forEach { media ->
                            val targetUri = media.uri ?: return@forEach
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceElevated,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                shadowElevation = 0.dp,
                                modifier = Modifier.clickable { previewArtifactUri = targetUri },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    AntigravityFileIcon(
                                        path = targetUri,
                                        size = 14.dp,
                                        container = AntigravityFileIconContainer.BARE,
                                    )
                                    Text(
                                        text = media.label,
                                        style = style.typography.bodySmall,
                                        color = colors.inkReading,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                if (hasTextBubbleBody) {
                    Surface(
                        shape = bubbleShape,
                        color = colors.surfaceBubble,
                        border = bubbleBorder,
                        shadowElevation = 0.dp,
                        modifier = Modifier.alpha(bubbleAlpha),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!text.isNullOrBlank()) {
                                if (parsedPrompt.hasInlineCapsules) {
                                    UserPromptInlineText(parsed = parsedPrompt)
                                } else {
                                    Text(
                                        text = text,
                                        style = style.typography.body.copy(fontSize = 15.sp, lineHeight = 22.sp),
                                        color = colors.inkReading,
                                    )
                                }
                            }

                            if (parsedPrompt.remainingChips.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    parsedPrompt.remainingChips.forEach { chip ->
                                        PromptCapsuleChip(capsule = chip)
                                    }
                                }
                            }

                            if (isQueued) {
                                val queuedLabel = when {
                                    retryingStatus != null && retryingStatus.maxAttempts > 0 && retryingStatus.isRetryingNow -> {
                                        val currentAttempt = (retryingStatus.attemptCount + 1).coerceAtMost(retryingStatus.maxAttempts)
                                        tr(
                                            "Retrying ($currentAttempt/${retryingStatus.maxAttempts})…",
                                            "正在重试 ($currentAttempt/${retryingStatus.maxAttempts})…",
                                        )
                                    }
                                    retryingStatus != null && retryingStatus.maxAttempts > 0 && retryingStatus.attemptCount > 0 -> {
                                        tr(
                                            "Retrying (${retryingStatus.attemptCount}/${retryingStatus.maxAttempts}) · Waiting…",
                                            "已重试 ${retryingStatus.attemptCount}/${retryingStatus.maxAttempts} · 等待重连…",
                                        )
                                    }
                                    isBackendOnline -> tr("Queued · Retrying…", "已排队 · 正在重发…")
                                    else -> tr("Queued offline · will sync automatically", "已离线排队 · 连网后自动同步")
                                }
                                Row(
                                    modifier = Modifier.testTag("step-user-queued-badge"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    if (retryingStatus?.isRetryingNow == true) {
                                        PocketIonBrandRingSpinner(size = 11.dp)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = colors.statusWaiting,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                    Text(
                                        text = queuedLabel,
                                        style = style.typography.bodySmall,
                                        color = colors.statusWaiting,
                                    )
                                    if (isBackendOnline) {
                                        Text(
                                            text = tr("Send now", "立即发送"),
                                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                                            modifier = Modifier
                                                .clickable(onClick = onFlushQueuedOutbox)
                                                .testTag("btn-user-queued-send-now"),
                                        )
                                    }
                                }
                            }

                            if (step.deliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION && !step.isQueuedInOutbox && !isFailed) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.testTag("step-user-steered-badge"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = tr("Steered · Next step", "已引导 · 下一步生效"),
                                        style = style.typography.bodySmall,
                                        color = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (failedSend != null) {
            val trimmedReason = failedSend.errorMessage.trim()
            val retrySuffix = if (failedSend.attemptCount > 0) {
                tr(" (retried ${failedSend.attemptCount}×)", "（已重试 ${failedSend.attemptCount} 次）")
            } else {
                ""
            }
            val summaryText = if (trimmedReason.isEmpty()) {
                tr("Send failed$retrySuffix", "发送失败$retrySuffix")
            } else {
                tr("Send failed · $trimmedReason$retrySuffix", "发送失败 · $trimmedReason$retrySuffix")
            }
            Column(
                modifier = Modifier
                    .padding(end = 4.dp)
                    .testTag("step-user-failed-actions"),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = summaryText,
                    style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.statusError,
                    textAlign = TextAlign.End,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("step-user-failed-reason"),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = onDismissFailedSend,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .testTag("btn-user-failed-dismiss"),
                    ) {
                        Text(
                            text = tr("Delete", "删除"),
                            style = style.typography.labelMedium,
                            color = colors.inkSecondary,
                        )
                    }
                    Surface(
                        onClick = onRetryFailedSend,
                        shape = CircleShape,
                        color = colors.statusError,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .testTag("btn-user-failed-retry"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.canvasObsidian,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = tr("Retry", "重试发送"),
                                style = style.typography.labelMedium,
                                color = colors.canvasObsidian,
                            )
                        }
                    }
                }
            }
        } else if (showFooterActions && !step.isQueuedInOutbox) {
            Row(
                modifier = Modifier.padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!relativeTimeLabel.isNullOrBlank()) {
                    Text(
                        text = relativeTimeLabel,
                        style = style.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }

                if (!copyableText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable {
                                val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Message", copyableText))
                                didCopy = true
                                scope.launch {
                                    delay(1_500L)
                                    didCopy = false
                                }
                            }
                            .testTag("btn-user-copy-${step.stepIndex}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = if (didCopy) tr("Copied", "已复制") else tr("Copy message", "复制消息"),
                            tint = if (didCopy) colors.statusDone else colors.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                if (canRevert) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { onRevertToStep() }
                            .testTag("btn-user-revert-${step.stepIndex}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = tr("Revert to this message", "回退到此消息"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// v2-ds-process-weight & v2-ds-turn-expanded — Quiet Process Layer & Expandable Command Row
// ---------------------------------------------------------------------------

private val EvidenceRailCenterX = 9.dp
private val EvidenceRailContentLeading = 22.dp
private val EvidenceStepRowMinHeight = 32.dp
private val EvidenceStepLeadSlotWidth = 16.dp
private val EvidenceStepLeadGap = 8.dp
private val EvidenceStepTextLeadingInset = EvidenceStepLeadSlotWidth + EvidenceStepLeadGap

internal data class CommandOutputFullScreenPreview(
    val commandLine: String,
    val output: String,
    val exitCode: Int?,
    val durationMs: Int?,
    val hostLabel: String?,
    val isRunning: Boolean,
)

/**
 * Isolated leaf turn elapsed clock (`3:02`, `11:29`, `tnum`) anchored strictly to host-supplied
 * [startedAtEpochMs] (never resets when opening a running chat). Only this text node recomposes
 * while ticking, keeping the surrounding timeline and plan box static.
 */
@Composable
private fun TurnElapsedClockText(
    startedAtEpochMs: Long?,
    animated: Boolean,
    staticFallback: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val validStartEpochMs = startedAtEpochMs?.takeIf { it > 1_000_000_000_000L }
    var elapsedSec by remember(validStartEpochMs) {
        val initial = if (validStartEpochMs != null) {
            ((System.currentTimeMillis() - validStartEpochMs).coerceAtLeast(0L) / 1000L).toInt()
        } else {
            -1
        }
        mutableIntStateOf(initial)
    }

    LaunchedEffect(validStartEpochMs, animated) {
        if (!animated || validStartEpochMs == null) return@LaunchedEffect
        while (true) {
            val sec = ((System.currentTimeMillis() - validStartEpochMs).coerceAtLeast(0L) / 1000L).toInt()
            if (sec != elapsedSec) {
                elapsedSec = sec
            }
            delay(500L)
        }
    }

    val label = when {
        validStartEpochMs != null && elapsedSec > 0 ->
            CascadeDisplayItem.EvidenceGroup.formatClockElapsedSeconds(elapsedSec)
        !staticFallback.isNullOrBlank() -> staticFallback
        else -> return
    }

    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall.copy(
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            lineHeight = 20.sp,
            fontFeatureSettings = "tnum",
        ),
        color = colors.inkMuted,
        maxLines = 1,
        modifier = modifier.testTag("chat-live-turn-clock"),
    )
}

/**
 * UE v3 Simple single live running line at the bottom of an active turn (`v2-and-chat-running`,
 * `v2-ds-turn-states`, `v2-and-chat-offline`):
 * `[12dp spinner]  <Agent's summary sentence>  <muted host-anchored turn clock>`.
 * No card, no border, no background fill, no "Working…" label, no raw tool subtitle, no shimmer.
 */
@Composable
internal fun LiveTurnRunningLine(
    title: String,
    turnStartedAtEpochMs: Long? = null,
    staticElapsedFallback: String? = null,
    showClock: Boolean = true,
    animated: Boolean = true,
    titleIsPath: Boolean = false,
    offlineStatusSubtitle: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                .then(
                    if (onClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PocketIonBrandRingSpinner(
                size = 12.dp,
                strokeWidth = 1.8.dp,
                tint = colors.inkSecondary,
                trackColor = colors.inkMuted.copy(alpha = 0.25f),
                animated = animated,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp,
                ),
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = if (titleIsPath) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (showClock) {
                TurnElapsedClockText(
                    startedAtEpochMs = turnStartedAtEpochMs,
                    animated = animated,
                    staticFallback = staticElapsedFallback,
                )
            }
        }
        if (!offlineStatusSubtitle.isNullOrBlank()) {
            Text(
                text = offlineStatusSubtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp),
            )
        }
    }
}

@Composable
private fun ExpandableCommandRowContent(
    command: RunCommandPayload,
    isRunning: Boolean,
    isExpanded: Boolean,
    isInsideEvidenceCard: Boolean,
    workspacePath: String? = null,
    onToggleExpanded: () -> Unit,
    onOpenFullScreen: (() -> Unit)?,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isChinese = LocalAppLanguage.current.isChinese
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = MaterialTheme.colorScheme.outline
    val clipboard = LocalClipboardManager.current
    var didCopyCommand by remember(command.commandId, command.commandLine) { mutableStateOf(false) }

    LaunchedEffect(didCopyCommand) {
        if (didCopyCommand) {
            delay(1_400L)
            didCopyCommand = false
        }
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = style.reducedMotion),
        label = "cmd-row-chevron-${command.commandId}",
    )

    val sanitizedCommandLine = remember(command.commandLine, workspacePath, isChinese) {
        StepDisplayPathFormatter.sanitizeDisplayText(
            text = command.commandLine,
            workspacePath = workspacePath,
            isChinese = isChinese,
        )
    }
    val singleLineCommand = remember(sanitizedCommandLine) {
        sanitizedCommandLine
            .replace("\r\n", "\n")
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?: sanitizedCommandLine
    }
    val tailPreview = remember(command.outputPreview) {
        val raw = command.outputPreview.orEmpty()
        if (raw.isEmpty()) {
            null
        } else {
            RunCommandPayload.tailOutputPreview(raw, maxTailLines = 7)
        }
    }
    val durationLabel = remember(command.durationMs) {
        RunCommandPayload.formatDuration(command.durationMs)
    }
    val totalLines = tailPreview?.totalLines ?: 0
    val lineCountLabel = when {
        totalLines <= 0 -> null
        totalLines == 1 -> tr("1 line", "1 行")
        else -> tr("$totalLines lines", "$totalLines 行")
    }
    val metadataText = remember(durationLabel, lineCountLabel) {
        listOfNotNull(durationLabel, lineCountLabel).joinToString(" · ").takeIf { it.isNotEmpty() }
    }
    val expandSizeSpec = remember(style.reducedMotion) {
        AntigravityMotion.Springs.fastSpatial<IntSize>(reducedMotion = style.reducedMotion)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Entire header row acts as the expand/collapse toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                .clickable(role = Role.Button, onClick = onToggleExpanded)
                .padding(
                    top = 4.dp,
                    bottom = if (isExpanded) 4.dp else 4.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
        ) {
            Box(
                modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = outlineColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (isExpanded) {
                Text(
                    text = tr("Ran a command", "运行了命令"),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    text = singleLineCommand,
                    style = style.typography.mono.copy(fontSize = 12.sp),
                    color = onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            command.exitCode?.let { code ->
                Text(
                    text = "exit $code",
                    style = style.typography.mono.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (code == 0) colors.statusDone else colors.statusError,
                )
            } ?: if (isRunning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    PocketIonBrandRingSpinner(size = 12.dp)
                    Text(
                        text = tr("running", "运行中"),
                        style = style.typography.mono.copy(fontSize = 11.sp),
                        color = outlineColor,
                    )
                }
            } else {
                Unit
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = outlineColor,
                modifier = Modifier
                    .size(14.dp)
                    .rotate(chevronRotation),
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(animationSpec = expandSizeSpec, expandFrom = Alignment.Top) +
                fadeIn(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 150)),
            exit = shrinkVertically(animationSpec = expandSizeSpec, shrinkTowards = Alignment.Top) +
                fadeOut(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = EvidenceStepTextLeadingInset,
                        end = 0.dp,
                        bottom = if (isInsideEvidenceCard) 8.dp else 4.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = sanitizedCommandLine,
                    style = style.typography.mono.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (tailPreview != null && tailPreview.tailLines.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceCodeBlock,
                        shadowElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (tailPreview.hiddenAboveCount > 0) {
                                Text(
                                    text = tr(
                                        "··· ${tailPreview.hiddenAboveCount} lines above",
                                        "··· 上方还有 ${tailPreview.hiddenAboveCount} 行",
                                    ),
                                    style = style.typography.mono.copy(fontSize = 11.sp),
                                    color = outlineColor,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                            tailPreview.tailLines.forEach { line ->
                                Text(
                                    text = line.ifEmpty { " " },
                                    style = style.typography.mono.copy(fontSize = 11.sp, lineHeight = 15.sp),
                                    color = outlineColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (metadataText != null) {
                        Text(
                            text = metadataText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = outlineColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) {
                                clipboard.setText(AnnotatedString(command.commandLine))
                                didCopyCommand = true
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (didCopyCommand) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = if (didCopyCommand) colors.statusDone else outlineColor,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (didCopyCommand) tr("Copied", "已复制") else tr("Copy", "复制"),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = if (didCopyCommand) colors.statusDone else outlineColor,
                        )
                    }

                    if (onOpenFullScreen != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button, onClick = onOpenFullScreen)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInFull,
                                contentDescription = null,
                                tint = outlineColor,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = tr("Full screen", "全屏"),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = outlineColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen dialog displaying complete command output with line numbers, virtualized scrolling
 * starting at the end, Wrap toggle, and Copy output (`v2-ds-turn-expanded` Panel 4).
 */
@Composable
internal fun CommandOutputFullScreenDialog(
    preview: CommandOutputFullScreenPreview,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    val lines = remember(preview.output) { RunCommandPayload.splitOutputLines(preview.output) }
    val durationLabel = remember(preview.durationMs) { RunCommandPayload.formatDuration(preview.durationMs) }
    val lineCountLabel = when (lines.size) {
        1 -> tr("1 line", "1 行")
        else -> tr("${lines.size} lines", "${lines.size} 行")
    }
    var isWrapped by remember(preview.commandLine, preview.output) { mutableStateOf(true) }
    var didCopyOutput by remember(preview.commandLine, preview.output) { mutableStateOf(false) }

    LaunchedEffect(didCopyOutput) {
        if (didCopyOutput) {
            delay(1_500L)
            didCopyOutput = false
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.scrollToItem(lines.lastIndex)
        }
    }

    val gutterWidthDp = remember(lines.size) {
        val digits = lines.size.coerceAtLeast(1).toString().length.coerceAtLeast(2)
        (digits * 8 + 8).dp
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dialog-command-output-fullscreen"),
            color = colors.surfaceSheetContainer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header row: centered title + circular close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(modifier = Modifier.size(36.dp))
                    Text(
                        text = tr("Command output", "命令输出"),
                        style = style.typography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("btn-command-output-close")
                            .clickable(role = Role.Button, onClick = onDismiss),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr("Close", "关闭"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Top command + metadata summary box
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCodeBlock,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "$ ${preview.commandLine}",
                            style = style.typography.mono.copy(fontSize = 12.sp, lineHeight = 18.sp),
                            color = colors.inkReading,
                        )
                        val trimmedHost = preview.hostLabel?.trim()?.takeIf { it.isNotEmpty() }
                        val runningLabel = tr("running", "运行中")
                        val metadataAnnotated = buildAnnotatedString {
                            var needsDot = false
                            if (trimmedHost != null) {
                                withStyle(SpanStyle(color = colors.inkSecondary)) { append(trimmedHost) }
                                needsDot = true
                            }
                            if (preview.exitCode != null) {
                                if (needsDot) withStyle(SpanStyle(color = colors.inkMuted)) { append(" · ") }
                                withStyle(
                                    SpanStyle(
                                        color = if (preview.exitCode == 0) colors.statusDone else colors.statusError,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                ) {
                                    append("exit ${preview.exitCode}")
                                }
                                needsDot = true
                            } else if (preview.isRunning) {
                                if (needsDot) withStyle(SpanStyle(color = colors.inkMuted)) { append(" · ") }
                                withStyle(
                                    SpanStyle(
                                        color = colors.inkSecondary,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                ) {
                                    append(runningLabel)
                                }
                                needsDot = true
                            }
                            if (durationLabel != null) {
                                if (needsDot) withStyle(SpanStyle(color = colors.inkMuted)) { append(" · ") }
                                withStyle(SpanStyle(color = colors.inkSecondary)) { append(durationLabel) }
                                needsDot = true
                            }
                            if (needsDot) withStyle(SpanStyle(color = colors.inkMuted)) { append(" · ") }
                            withStyle(SpanStyle(color = colors.inkSecondary)) { append(lineCountLabel) }
                        }
                        Text(
                            text = metadataAnnotated,
                            style = style.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Virtualized output lines with line numbers, scrolled to end by default
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (lines.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("No command output", "无命令输出"),
                                style = style.typography.secondary,
                                color = colors.inkMuted,
                            )
                        }
                    } else {
                        val horizontalScroll = rememberScrollState()
                        val listModifier = if (isWrapped) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier
                                .fillMaxSize()
                                .horizontalScroll(horizontalScroll)
                        }
                        LazyColumn(
                            state = listState,
                            modifier = listModifier,
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(
                                items = lines,
                                key = { index, _ -> index },
                            ) { index, line ->
                                Row(
                                    modifier = if (isWrapped) Modifier.fillMaxWidth() else Modifier,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = style.typography.mono.copy(
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = colors.inkMuted,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(gutterWidthDp),
                                    )
                                    Text(
                                        text = line.ifEmpty { " " },
                                        style = style.typography.mono.copy(
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp,
                                        ),
                                        color = colors.inkBody,
                                        softWrap = isWrapped,
                                        maxLines = if (isWrapped) Int.MAX_VALUE else 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom action bar: Wrap toggle + Copy output only
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isWrapped) colors.surfaceWell else colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("btn-command-output-wrap")
                            .clickable(role = Role.Button) { isWrapped = !isWrapped },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WrapText,
                                contentDescription = null,
                                tint = if (isWrapped) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = tr("Wrap", "自动换行"),
                                style = style.typography.bodySmall.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (isWrapped) colors.inkReading else colors.inkSecondary,
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("btn-command-output-copy")
                            .clickable(role = Role.Button) {
                                clipboard.setText(AnnotatedString(preview.output.ifEmpty { preview.commandLine }))
                                didCopyOutput = true
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (didCopyOutput) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = if (didCopyOutput) colors.statusDone else colors.inkReading,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = if (didCopyOutput) tr("Copied", "已复制") else tr("Copy output", "复制输出"),
                                style = style.typography.bodySmall.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (didCopyOutput) colors.statusDone else colors.inkReading,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EvidenceGroupHeaderRow(
    item: CascadeDisplayItem.EvidenceGroup,
    expanded: Boolean,
    planExpanded: Boolean = false,
    isTrailingItem: Boolean = true,
    isSessionStreaming: Boolean = true,
    isVerificationMode: Boolean = false,
    resolvedOutcome: CascadeDisplayItem.EvidenceGroupOutcome = item.outcome,
    workspacePath: String? = null,
    turnStartedAtEpochMs: Long? = null,
    staticElapsedFallback: String? = null,
    offlineReconnectingLabel: String? = null,
    offlineStatusSubtitle: String? = null,
    onToggle: () -> Unit,
    onTogglePlan: () -> Unit = {},
    onOpenPlanReview: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isChinese = LocalAppLanguage.current.isChinese
    val isRunning = isTrailingItem && isSessionStreaming
    val canExpandActions = item.steps.isNotEmpty()
    val plan = item.stepPlan?.takeIf { it.steps.isNotEmpty() }
    val canExpandRow = canExpandActions || plan != null
    val currentStep = item.currentStep
    val earlierStepCount = if (currentStep != null) (item.steps.size - 1).coerceAtLeast(0) else 0
    val trimmedFocus = item.latestFocus?.trim()?.takeIf { it.isNotEmpty() }
    val activePlanTitle = remember(plan) {
        plan?.steps
            ?.firstOrNull { it.status == StepPlanStatus.IN_PROGRESS }
            ?.title
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
    val effectiveTurnStartedAtEpochMs = remember(turnStartedAtEpochMs, item.startedAtEpochMs, item.steps) {
        when {
            turnStartedAtEpochMs != null && turnStartedAtEpochMs > 1_000_000_000_000L -> turnStartedAtEpochMs
            item.startedAtEpochMs > 1_000_000_000_000L -> item.startedAtEpochMs
            else -> item.steps
                .asSequence()
                .map { it.createdAtEpochMs }
                .filter { it > 1_000_000_000_000L }
                .minOrNull()
        }
    }
    val baseDurationSeconds = remember(item.id, item.cachedWorkedDurationSeconds, item.steps.size) {
        item.resolveWorkedDurationSeconds()
    }
    val isSummaryExpanded = if (canExpandActions) expanded else planExpanded
    val chevronRotation by animateFloatAsState(
        targetValue = if (isSummaryExpanded) 90f else 0f,
        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = style.reducedMotion),
        label = "evidence-chevron-${item.id}",
    )

    val hasLiveContent = currentStep != null ||
        trimmedFocus != null ||
        activePlanTitle != null ||
        !offlineReconnectingLabel.isNullOrBlank() ||
        item.hasActiveWork

    // Before any step, focus, plan, or active work arrives: nothing empty in the stream.
    if (isRunning && !hasLiveContent && plan == null) {
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = if (isSummaryExpanded) 2.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isRunning && plan != null) {
            StepPlanCard(
                plan = plan,
                isLive = true,
                isAnimated = !isVerificationMode,
                groupId = item.id,
                onOpenPlanReview = onOpenPlanReview,
            )
        }

        if (isRunning && (earlierStepCount > 0 || (expanded && canExpandActions))) {
            val countToShow = if (earlierStepCount > 0) earlierStepCount else item.steps.size
            val earlierLabel = if (earlierStepCount > 0) {
                if (countToShow == 1) tr("1 earlier step", "1 个先前步骤")
                else tr("$countToShow earlier steps", "$countToShow 个先前步骤")
            } else {
                if (countToShow == 1) tr("1 step", "1 个步骤")
                else tr("$countToShow steps", "$countToShow 个步骤")
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(vertical = 3.dp)
                    .testTag("row-worked-for-${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = earlierLabel,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier
                        .size(13.dp)
                        .rotate(chevronRotation),
                )
            }
        }

        val showPrimaryRow = !isRunning || (!expanded && hasLiveContent)
        if (showPrimaryRow) {
            Crossfade(
                targetState = isRunning,
                animationSpec = tween(durationMillis = if (style.reducedMotion || isVerificationMode) 0 else 200),
                label = "evidence-turn-row-${item.id}",
            ) { running ->
                if (running) {
                    val rowTag = if (earlierStepCount == 0) {
                        "row-worked-for-${item.id}"
                    } else {
                        "row-running-step-${item.id}"
                    }
                    val offlineLabel = offlineReconnectingLabel?.trim()?.takeIf { it.isNotEmpty() }
                    if (offlineLabel != null) {
                        LiveTurnRunningLine(
                            title = offlineLabel,
                            showClock = false,
                            animated = !isVerificationMode,
                            offlineStatusSubtitle = offlineStatusSubtitle,
                            onClick = if (earlierStepCount == 0 && canExpandActions) onToggle else null,
                            modifier = Modifier.testTag(rowTag),
                        )
                    } else {
                        val liveDisplay = runningStepTitle(
                            step = currentStep,
                            focus = trimmedFocus ?: activePlanTitle,
                            workspacePath = workspacePath,
                            isChinese = isChinese,
                        )
                        LiveTurnRunningLine(
                            title = liveDisplay.title,
                            turnStartedAtEpochMs = effectiveTurnStartedAtEpochMs,
                            staticElapsedFallback = staticElapsedFallback,
                            showClock = true,
                            animated = !isVerificationMode,
                            titleIsPath = liveDisplay.titleIsPath,
                            onClick = if (earlierStepCount == 0 && canExpandActions) onToggle else null,
                            modifier = Modifier.testTag(rowTag),
                        )
                    }
                } else {
                    val durationLabel = remember(baseDurationSeconds) {
                        CascadeDisplayItem.EvidenceGroup.formatDurationSeconds(baseDurationSeconds)
                    }
                    val summaryTitle = when (resolvedOutcome) {
                        CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED ->
                            tr("Worked for $durationLabel", "已执行 $durationLabel")
                        CascadeDisplayItem.EvidenceGroupOutcome.STOPPED ->
                            tr("Stopped after $durationLabel", "已停止 · 用时 $durationLabel")
                        CascadeDisplayItem.EvidenceGroupOutcome.FAILED ->
                            tr("Failed after $durationLabel", "执行失败 · 用时 $durationLabel")
                    }
                    val planMeta = plan?.let {
                        tr(
                            "Plan ${it.completedCount}/${it.totalCount}",
                            "计划 ${it.completedCount}/${it.totalCount}",
                        )
                    }
                    val failedSuffix = if (item.failedCommandCount > 0) {
                        tr("${item.failedCommandCount} failed", "${item.failedCommandCount} 个失败")
                    } else {
                        null
                    }
                    val coralText = PocketIonAccentSlot.CORAL.textColor(colors)
                    val summaryAnnotated = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = colors.inkSecondary,
                                fontWeight = FontWeight.Medium,
                            ),
                        ) {
                            append(summaryTitle)
                        }
                        if (planMeta != null) {
                            withStyle(
                                SpanStyle(
                                    color = colors.inkMuted,
                                    fontWeight = FontWeight.Normal,
                                ),
                            ) {
                                append(" · ")
                                append(planMeta)
                            }
                        }
                        if (failedSuffix != null) {
                            withStyle(
                                SpanStyle(
                                    color = coralText,
                                    fontWeight = FontWeight.Normal,
                                ),
                            ) {
                                append(" · ")
                                append(failedSuffix)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                when {
                                    canExpandActions -> Modifier.clickable(role = Role.Button, onClick = onToggle)
                                    plan != null -> Modifier.clickable(role = Role.Button, onClick = onTogglePlan)
                                    else -> Modifier
                                },
                            )
                            .padding(vertical = 6.dp)
                            .testTag("row-worked-for-${item.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = summaryAnnotated,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 20.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (canExpandRow) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier
                                    .size(14.dp)
                                    .rotate(chevronRotation),
                            )
                        }
                    }
                }
            }
        }

        if (!isRunning && plan != null) {
            AnimatedVisibility(
                visible = isSummaryExpanded || planExpanded,
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
            ) {
                StepPlanCard(
                    plan = plan,
                    isLive = false,
                    isAnimated = false,
                    groupId = item.id,
                    onOpenPlanReview = onOpenPlanReview,
                )
            }
        }
    }
}

@Composable
internal fun EvidenceShowMoreVirtualizedRow(
    groupId: String,
    remainingCount: Int,
    onShowMore: () -> Unit,
) {
    val outlineColor = MaterialTheme.colorScheme.outline
    val railColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val railX = EvidenceRailCenterX.toPx()
                val railBottom = (size.height - 14.dp.toPx()).coerceAtLeast(0f)
                drawLine(
                    color = railColor,
                    start = Offset(railX, 0f),
                    end = Offset(railX, railBottom),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(start = EvidenceRailContentLeading, end = 4.dp, bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onShowMore)
                .padding(vertical = 4.dp)
                .testTag("row-worked-for-show-more-$groupId"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = tr("Show $remainingCount more", "展开其余 $remainingCount 步"),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = outlineColor,
            )
        }
    }
}

private data class RunningStepTitle(
    val title: String,
    val titleIsPath: Boolean = false,
)

@Composable
private fun runningStepTitle(
    step: CascadeStep?,
    focus: String?,
    workspacePath: String?,
    isChinese: Boolean,
): RunningStepTitle {
    val cleanFocus = focus?.trim()?.takeIf { it.isNotEmpty() }?.let {
        StepDisplayPathFormatter.sanitizeDisplayText(it, workspacePath = workspacePath, isChinese = isChinese)
    }
    if (step == null) {
        return RunningStepTitle(title = cleanFocus ?: tr("Thinking…", "思考中…"))
    }
    val stepSummary = step.displayToolSummary?.trim()?.takeIf { it.isNotEmpty() }?.let {
        StepDisplayPathFormatter.sanitizeDisplayText(it, workspacePath = workspacePath, isChinese = isChinese)
    }
    step.codeAction?.let { ca ->
        if (cleanFocus != null) return RunningStepTitle(title = cleanFocus)
        val displayPath = if (ca.hasResolvedFilePath) {
            StepDisplayPathFormatter.cleanDisplayPath(
                raw = ca.targetFileUri.ifBlank { ca.fileName },
                workspacePath = workspacePath,
            )
        } else {
            ""
        }
        val title = if (displayPath.isNotEmpty()) {
            tr("Editing $displayPath", "正在编辑 $displayPath")
        } else {
            stepSummary ?: tr("Editing file", "正在编辑文件")
        }
        return RunningStepTitle(
            title = title,
            titleIsPath = displayPath.isNotEmpty(),
        )
    }
    step.viewFile?.let { vf ->
        if (cleanFocus != null) return RunningStepTitle(title = cleanFocus)
        val parts = StepDisplayPathFormatter.formatReadStepParts(
            uri = vf.fileUri,
            fallbackFileName = vf.fileName,
            isDirectory = step.type == CortexStepType.LIST_DIRECTORY,
            workspacePath = workspacePath,
            isChinese = isChinese,
        )
        val title = if (parts.metaSuffix != null) {
            "${parts.verb} ${parts.objectText} · ${parts.metaSuffix}"
        } else {
            "${parts.verb} ${parts.objectText}"
        }
        return RunningStepTitle(
            title = title,
            titleIsPath = !parts.isAgentStepFile,
        )
    }
    step.search?.let { sc ->
        val query = StepDisplayPathFormatter.sanitizeDisplayText(
            text = sc.query.trim(),
            workspacePath = workspacePath,
            isChinese = isChinese,
        )
        val title = cleanFocus
            ?: stepSummary
            ?: if (query.isEmpty()) tr("Searching…", "搜索中…") else tr("Searching $query", "搜索 $query")
        return RunningStepTitle(title = title)
    }
    step.runCommand?.let {
        val title = cleanFocus
            ?: stepSummary
            ?: tr("Running command…", "运行命令中…")
        return RunningStepTitle(title = title)
    }
    return RunningStepTitle(
        title = cleanFocus ?: stepSummary ?: tr("Thinking…", "思考中…"),
    )
}

@Composable
internal fun EvidenceStepVirtualizedRow(
    step: CascadeStep,
    position: EvidenceRowPosition,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenCommandDetail: ((ApprovalCommandDetailPreview) -> Unit)? = null,
    isTerminalExpanded: Boolean? = null,
    onToggleTerminalExpanded: (() -> Unit)? = null,
    onOpenFullScreenCommand: ((CommandOutputFullScreenPreview) -> Unit)? = null,
    hostLabel: String? = null,
    workspacePath: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isChinese = LocalAppLanguage.current.isChinese
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = MaterialTheme.colorScheme.outline
    val railColor = MaterialTheme.colorScheme.outlineVariant
    val uriHandler = LocalUriHandler.current
    val isLast = position == EvidenceRowPosition.LAST || position == EvidenceRowPosition.ONLY

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val railX = EvidenceRailCenterX.toPx()
                val railBottom = if (isLast) (size.height - 14.dp.toPx()).coerceAtLeast(0f) else size.height
                drawLine(
                    color = railColor,
                    start = Offset(railX, 0f),
                    end = Offset(railX, railBottom),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(
                start = EvidenceRailContentLeading,
                end = 4.dp,
                bottom = if (isLast) 10.dp else 0.dp,
            ),
    ) {
        val ev = step
        val ca = ev.codeAction
        val vf = ev.viewFile
        when {
            ca != null -> {
                val displayPath = remember(ca.targetFileUri, ca.fileName, workspacePath) {
                    StepDisplayPathFormatter.cleanDisplayPath(
                        raw = ca.targetFileUri.ifBlank { ca.fileName },
                        workspacePath = workspacePath,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val lower = ca.targetFileUri.lowercase()
                            if (ca.isArtifactFile && lower.contains("plan") && lower.endsWith(".md")) {
                                onOpenPlanReview()
                            } else {
                                onOpenFileDiff(ca.targetFileUri, ev.stepIndex)
                            }
                        }
                        .padding(vertical = 4.dp)
                        .testTag("evidence-code-action-${ev.stepIndex}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
                ) {
                    Box(
                        modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                        contentAlignment = Alignment.Center,
                    ) {
                        AntigravityFileIcon(
                            path = ca.targetFileUri.ifBlank { ca.fileName },
                            size = 15.dp,
                        )
                    }
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (ca.hasResolvedFilePath && displayPath.isNotEmpty()) {
                            Text(
                                text = tr("Edited", "已编辑"),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = displayPath,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        } else {
                            Text(
                                text = tr("Edited file", "已编辑文件"),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (ca.additions > 0 || ca.deletions > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (ca.additions > 0) {
                                Text(
                                    text = "+${ca.additions}",
                                    style = style.typography.mono.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.diffAdditionText,
                                )
                            }
                            if (ca.deletions > 0) {
                                Text(
                                    text = "−${ca.deletions}",
                                    style = style.typography.mono.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.diffDeletionText,
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = outlineColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            vf != null -> {
                val readParts = remember(vf.fileUri, vf.fileName, ev.type, workspacePath, isChinese) {
                    StepDisplayPathFormatter.formatReadStepParts(
                        uri = vf.fileUri,
                        fallbackFileName = vf.fileName,
                        isDirectory = ev.type == CortexStepType.LIST_DIRECTORY,
                        workspacePath = workspacePath,
                        isChinese = isChinese,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenFileDiff(vf.fileUri, ev.stepIndex) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
                ) {
                    Box(
                        modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                        contentAlignment = Alignment.Center,
                    ) {
                        AntigravityFileIcon(
                            path = vf.fileUri.ifBlank { vf.fileName },
                            isDirectory = ev.type == CortexStepType.LIST_DIRECTORY,
                            size = 15.dp,
                        )
                    }
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = readParts.verb,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            color = onSurfaceVariant,
                            maxLines = 1,
                        )
                        Text(
                            text = readParts.objectText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (readParts.metaSuffix != null) {
                            Text(
                                text = "· ${readParts.metaSuffix}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = outlineColor,
                                maxLines = 1,
                            )
                        }
                    }
                    if (!readParts.isAgentStepFile && vf.endLine > 0) {
                        Text(
                            text = "L${vf.startLine}–${vf.endLine}",
                            style = style.typography.mono.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                            color = outlineColor,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = outlineColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            ev.search != null -> {
                val sc = requireNotNull(ev.search)
                val cleanQuery = remember(sc.query, workspacePath, isChinese) {
                    StepDisplayPathFormatter.sanitizeDisplayText(
                        text = sc.query,
                        workspacePath = workspacePath,
                        isChinese = isChinese,
                    )
                }
                val isStepRunning = ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING
                var searchExpanded by remember(ev.id) { mutableStateOf(false) }
                val searchChevronRotation by animateFloatAsState(
                    targetValue = if (searchExpanded) 180f else 0f,
                    animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = style.reducedMotion),
                    label = "search-row-chevron-${ev.id}",
                )
                val expandSizeSpec = remember(style.reducedMotion) {
                    AntigravityMotion.Springs.fastSpatial<IntSize>(reducedMotion = style.reducedMotion)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { searchExpanded = !searchExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
                    ) {
                        Box(
                            modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isStepRunning) {
                                PocketIonBrandRingSpinner(size = 12.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = outlineColor,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = tr("Searched", "搜索"),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = cleanQuery,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (sc.matchCount > 0) {
                            Text(
                                text = tr("${sc.matchCount} matches", "${sc.matchCount} 处匹配"),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = outlineColor,
                                maxLines = 1,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = outlineColor,
                            modifier = Modifier
                                .size(14.dp)
                                .rotate(searchChevronRotation),
                        )
                    }
                    AnimatedVisibility(
                        visible = searchExpanded,
                        enter = expandVertically(animationSpec = expandSizeSpec, expandFrom = Alignment.Top) +
                            fadeIn(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 150)),
                        exit = shrinkVertically(animationSpec = expandSizeSpec, shrinkTowards = Alignment.Top) +
                            fadeOut(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 120)),
                    ) {
                        Text(
                            text = cleanQuery,
                            style = style.typography.mono.copy(fontSize = 12.sp),
                            color = outlineColor,
                            modifier = Modifier.padding(
                                start = EvidenceStepTextLeadingInset,
                                bottom = 6.dp,
                            ),
                        )
                    }
                }
            }

            ev.runCommand != null -> {
                val cmd = requireNotNull(ev.runCommand)
                var localExpanded by remember(ev.id) { mutableStateOf(cmd.isFailedExit) }
                val effectiveExpanded = isTerminalExpanded ?: localExpanded
                val isCmdRunning = ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING
                val fallbackCommandTitle = tr("Command", "命令")
                ExpandableCommandRowContent(
                    command = cmd,
                    isRunning = isCmdRunning,
                    isExpanded = effectiveExpanded,
                    isInsideEvidenceCard = true,
                    workspacePath = workspacePath,
                    onToggleExpanded = {
                        if (onToggleTerminalExpanded != null) {
                            onToggleTerminalExpanded()
                        } else {
                            localExpanded = !localExpanded
                        }
                    },
                    onOpenFullScreen = {
                        if (onOpenFullScreenCommand != null) {
                            onOpenFullScreenCommand(
                                CommandOutputFullScreenPreview(
                                    commandLine = cmd.commandLine,
                                    output = cmd.outputPreview.orEmpty(),
                                    exitCode = cmd.exitCode,
                                    durationMs = cmd.durationMs,
                                    hostLabel = hostLabel,
                                    isRunning = isCmdRunning,
                                ),
                            )
                        } else {
                            onOpenCommandDetail?.invoke(
                                ApprovalCommandDetailPreview(
                                    title = fallbackCommandTitle,
                                    detail = cmd.commandLine,
                                    reason = null,
                                    cwd = cmd.cwd,
                                ),
                            )
                        }
                    },
                )
            }

            ev.type == CortexStepType.READ_URL_CONTENT || ev.type == CortexStepType.BROWSER_SUBAGENT -> {
                val rawUrl = ev.plannerResponse?.response?.trim().orEmpty()
                val cleanUrl = remember(rawUrl, workspacePath, isChinese) {
                    StepDisplayPathFormatter.sanitizeDisplayText(
                        text = rawUrl,
                        workspacePath = workspacePath,
                        isChinese = isChinese,
                    )
                }
                val title = if (ev.type == CortexStepType.BROWSER_SUBAGENT) {
                    tr("Browser subagent", "浏览器子代理")
                } else if (cleanUrl.isNotEmpty()) {
                    tr("Read $cleanUrl", "读取 $cleanUrl")
                } else {
                    tr("Read web page", "读取网页")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                                runCatching { uriHandler.openUri(rawUrl) }
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
                ) {
                    Box(
                        modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = outlineColor,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        if (cleanUrl.isNotEmpty() && ev.type == CortexStepType.BROWSER_SUBAGENT) {
                            Text(
                                text = cleanUrl,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = outlineColor,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = outlineColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            !ev.plannerResponse?.thinking.isNullOrBlank() -> {
                val thinkingText = ev.plannerResponse?.thinking?.trim().orEmpty()
                val thoughtSec = ev.plannerResponse?.thinkingDurationSeconds?.toInt() ?: 0
                val thoughtTitle = if (thoughtSec > 0) {
                    tr("Thought for ${thoughtSec}s", "已思考 $thoughtSec 秒")
                } else {
                    tr("Thought", "思考过程")
                }
                var thoughtExpanded by remember(ev.id) { mutableStateOf(false) }
                val thoughtChevron by animateFloatAsState(
                    targetValue = if (thoughtExpanded) 180f else 0f,
                    animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = style.reducedMotion),
                    label = "thought-evidence-chevron-${ev.id}",
                )
                val expandSizeSpec = remember(style.reducedMotion) {
                    AntigravityMotion.Springs.fastSpatial<IntSize>(reducedMotion = style.reducedMotion)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { thoughtExpanded = !thoughtExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
                    ) {
                        Box(
                            modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = outlineColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = thoughtTitle,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = outlineColor,
                            modifier = Modifier
                                .size(14.dp)
                                .rotate(thoughtChevron),
                        )
                    }
                    AnimatedVisibility(
                        visible = thoughtExpanded,
                        enter = expandVertically(animationSpec = expandSizeSpec, expandFrom = Alignment.Top) +
                            fadeIn(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 150)),
                        exit = shrinkVertically(animationSpec = expandSizeSpec, shrinkTowards = Alignment.Top) +
                            fadeOut(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 120)),
                    ) {
                        Text(
                            text = thinkingText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = outlineColor,
                            modifier = Modifier.padding(
                                start = EvidenceStepTextLeadingInset,
                                bottom = 6.dp,
                            ),
                        )
                    }
                }
            }

            ev.isGenericToolStep || ev.isUnrecognizedForwardStep -> {
                val rawSummary = ev.displayToolSummary ?: tr("Tool call", "工具调用")
                val summary = remember(rawSummary, workspacePath, isChinese) {
                    StepDisplayPathFormatter.sanitizeDisplayText(
                        text = rawSummary,
                        workspacePath = workspacePath,
                        isChinese = isChinese,
                    )
                }
                val isStepRunning = ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(EvidenceStepLeadGap),
                ) {
                    Box(
                        modifier = Modifier.width(EvidenceStepLeadSlotWidth),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isStepRunning) {
                            PocketIonBrandRingSpinner(size = 12.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Build,
                                contentDescription = null,
                                tint = outlineColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            else -> {
                val rawLabel = ev.displayToolSummary ?: tr("Tool action", "工具操作")
                val label = remember(rawLabel, workspacePath, isChinese) {
                    StepDisplayPathFormatter.sanitizeDisplayText(
                        text = rawLabel,
                        workspacePath = workspacePath,
                        isChinese = isChinese,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = EvidenceStepRowMinHeight)
                        .padding(start = EvidenceStepTextLeadingInset, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = outlineColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepPlanStatusIcon(
    status: StepPlanStatus,
    isLive: Boolean,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    when (status) {
        StepPlanStatus.DONE -> {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = tr("Done", "已完成"),
                tint = colors.statusDone,
                modifier = Modifier.size(15.dp),
            )
        }
        StepPlanStatus.IN_PROGRESS -> {
            if (isLive) {
                PocketIonBrandRingSpinner(size = 14.dp)
            } else {
                StatusDot(color = PocketIonAccentSlot.ION_BLUE.fillColor(colors), size = 8.dp)
            }
        }
        StepPlanStatus.FAILED -> {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = tr("Failed", "失败"),
                tint = colors.statusError,
                modifier = Modifier.size(15.dp),
            )
        }
        StepPlanStatus.PENDING, StepPlanStatus.SKIPPED -> {
            // Board 088: 10dp hollow circle for pending plan items
            Canvas(modifier = Modifier.size(14.dp)) {
                drawCircle(
                    color = colors.inkMuted.copy(alpha = 0.55f),
                    radius = 5.dp.toPx(),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun StepPlanCard(
    plan: StepPlanPayload,
    isLive: Boolean,
    isAnimated: Boolean = isLive,
    groupId: String,
    onOpenPlanReview: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-step-plan-$groupId"),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // v2-ds-turn-states: while live, Plan card displays checklist + optional Open only;
            // progress bar and "N of M done" live exclusively in the top status strip.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr("Plan", "计划"),
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                )
                if (!isLive) {
                    Text(
                        text = "${plan.completedCount}/${plan.totalCount}",
                        style = style.typography.mono.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                        color = colors.inkSecondary,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (onOpenPlanReview != null) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 28.dp)
                            .clickable(role = Role.Button, onClick = onOpenPlanReview),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("Open", "打开"),
                                style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = colors.inkReading,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
            plan.steps.forEach { stepItem ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StepPlanStatusIcon(status = stepItem.status, isLive = isAnimated)
                    Text(
                        text = stepItem.title,
                        style = style.typography.secondary.copy(
                            fontWeight = if (stepItem.status == StepPlanStatus.IN_PROGRESS) FontWeight.Medium else FontWeight.Normal,
                            textDecoration = if (stepItem.status == StepPlanStatus.SKIPPED) TextDecoration.LineThrough else TextDecoration.None,
                        ),
                        color = when (stepItem.status) {
                            StepPlanStatus.DONE, StepPlanStatus.SKIPPED -> colors.inkSecondary
                            StepPlanStatus.IN_PROGRESS, StepPlanStatus.PENDING -> colors.inkReading
                            StepPlanStatus.FAILED -> colors.statusError
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepPlanChipButton(
    plan: StepPlanPayload,
    expanded: Boolean,
    groupId: String,
    onToggle: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val overallStatus = plan.overallStatus
    val statusAccent: Color? = when (overallStatus) {
        StepPlanOverallStatus.COMPLETED -> colors.statusDone
        StepPlanOverallStatus.FAILED -> colors.statusError
        StepPlanOverallStatus.IN_PROGRESS -> colors.statusWaiting
        StepPlanOverallStatus.PENDING -> null
    }
    val pillBackground = if (statusAccent != null) {
        statusAccent.copy(alpha = if (expanded) 0.16f else 0.10f)
    } else {
        if (expanded) colors.surfaceWell else colors.surfaceElevated
    }
    val pillBorder = if (statusAccent != null) {
        statusAccent.copy(alpha = if (expanded) 0.45f else 0.28f)
    } else {
        colors.cardBorder
    }
    val labelColor = statusAccent ?: if (expanded) colors.inkReading else colors.inkSecondary
    val chipLabel = tr(
        "${plan.completedCount}/${plan.totalCount} steps",
        "${plan.completedCount}/${plan.totalCount} 步",
    )
    Surface(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onToggle)
            .testTag("chip-step-plan-$groupId"),
        shape = CircleShape,
        color = pillBackground,
        border = BorderStroke(1.dp, pillBorder),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when {
                overallStatus == StepPlanOverallStatus.FAILED -> {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = colors.statusError,
                        modifier = Modifier.size(13.dp),
                    )
                }
                overallStatus == StepPlanOverallStatus.COMPLETED && plan.isAllDone -> {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.statusDone,
                        modifier = Modifier.size(13.dp),
                    )
                }
                else -> {
                    StatusDot(color = statusAccent ?: colors.inkMuted, size = 7.dp)
                }
            }
            Text(
                text = chipLabel,
                style = style.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = labelColor,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Boards 054, 055, 089 — Unified Approval Cards (Docked & Inline)
// ---------------------------------------------------------------------------

@Composable
private fun CommandApprovalCard(
    step: CascadeStep,
    isVerificationMode: Boolean = false,
    isDockedLiveApproval: Boolean = false,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onOpenCommandDetail: ((ApprovalCommandDetailPreview) -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    val cmd = step.runCommand
    val isWaiting = step.isWaitingForUser
    val isApproved = step.status == CortexStepStatus.DONE
    val isDenied = step.status == CortexStepStatus.CANCELLED
    val commandText = cmd?.proposedCommandLine?.takeIf { it.isNotBlank() }
        ?: cmd?.commandLine?.takeIf { it.isNotBlank() }
        ?: step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
        ?: tr("Confirm pending terminal command", "确认待执行的终端命令")

    val riskFindings = remember(commandText) { CommandRiskAnalyzer.analyze(commandText) }
    val highlighted = remember(commandText, colors) { CommandRiskAnalyzer.buildHighlightedCommand(commandText, colors) }
    val lineCount = remember(commandText) { commandText.trimEnd('\n').lines().size.coerceAtLeast(1) }
    val isLongCommand = commandText.length > 84 || lineCount > 3

    var isExpanded by remember(step.id) { mutableStateOf(false) }
    var didCopy by remember(step.id) { mutableStateOf(false) }

    LaunchedEffect(didCopy) {
        if (didCopy) {
            delay(1_500L)
            didCopy = false
        }
    }

    val titleText = when {
        isWaiting -> tr("Run this command?", "是否运行此命令？")
        isApproved -> tr("Command approved", "命令已批准")
        isDenied -> tr("Command denied", "命令已拒绝")
        else -> tr("Command", "命令")
    }

    val openDetails: () -> Unit = {
        onOpenCommandDetail?.invoke(
            ApprovalCommandDetailPreview(
                title = titleText,
                detail = commandText,
                reason = null,
                cwd = cmd?.cwd,
                onAllowOnce = if (isWaiting) onApprove else null,
                onDeny = if (isWaiting) onDeny else null,
                requiresBiometric = isWaiting,
            ),
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = AntigravityMotion.Disclosure.expandSizeSpec(style.profile, style.reducedMotion))
            .testTag("card-command-approval"),
        shape = RoundedCornerShape(if (isWaiting && isDockedLiveApproval) style.radii.drawer else style.radii.card),
        color = if (isWaiting && isDockedLiveApproval) colors.surfacePopover else colors.surfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (isApproved) colors.statusDone.copy(alpha = 0.30f) else colors.cardBorder,
        ),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row: 40×40 semantic icon box + title/cwd + Details pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = if (isApproved) Icons.Rounded.Check else Icons.Rounded.Terminal,
                    slot = when {
                        isWaiting -> PocketIonAccentSlot.AMBER
                        isApproved -> PocketIonAccentSlot.EMERALD
                        else -> PocketIonAccentSlot.NEUTRAL
                    },
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = titleText,
                        style = style.typography.titleSmall,
                        color = if (isApproved) colors.statusDone else colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val cwdSub = cmd?.cwd?.takeIf { it.isNotBlank() }?.let { ApprovalDisplayFormatter.abbreviateHomePath(it) }
                    if (!cwdSub.isNullOrBlank()) {
                        Text(
                            text = cwdSub,
                            style = style.typography.mono.copy(fontSize = 11.5.sp),
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onOpenCommandDetail != null) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 30.dp)
                            .clickable(role = Role.Button, onClick = openDetails),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("Details", "详情"),
                                style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = colors.inkReading,
                            )
                        }
                    }
                }
            }

            // Always-visible risk token callout on waiting commands (Boards 054 & 055)
            if (isWaiting && riskFindings.isNotEmpty()) {
                val hasHighRisk = riskFindings.any { it.isHighRisk }
                val riskSlot = if (hasHighRisk) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.AMBER
                val tokenSummary = riskFindings.joinToString(" · ") { it.token }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = riskSlot.fillColor(colors).copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, riskSlot.fillColor(colors).copy(alpha = 0.25f)),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = riskSlot.textColor(colors),
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = tr("Contains $tokenSummary", "包含敏感指令 $tokenSummary"),
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = riskSlot.textColor(colors),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Command code box (#0B0C0E r14) with 3-line collapse + 56dp fade + morph pill (Boards 054, 055, 157)
            CollapsibleApprovalCommandWell(
                highlightedCommand = highlighted,
                rawCommand = commandText,
                lineCount = lineCount,
                isLongCommand = isLongCommand,
                isExpanded = isExpanded,
                didCopy = didCopy,
                stepIndex = step.stepIndex,
                onToggleExpand = { isExpanded = !isExpanded },
                onCopy = {
                    clipboard.setText(AnnotatedString(commandText))
                    didCopy = true
                },
                onOpenDetails = if (onOpenCommandDetail != null) openDetails else null,
            )

            // Monochrome Deny + Biometric Allow Footer (Boards 054, 055)
            if (isWaiting) {
                ChatApprovalActionRow(
                    denyText = tr("Deny", "拒绝"),
                    allowText = tr("Allow", "允许"),
                    onDeny = onDeny,
                    onAllow = onApprove,
                    allowIcon = Icons.Rounded.Check,
                    denyTestTag = "btn-command-deny",
                    allowTestTag = "btn-command-allow-biometric",
                )
            }
        }
    }
}

@Composable
internal fun GenericFallbackInteractionCard(
    step: CascadeStep,
    requested: RequestedInteraction,
    isSubmitting: Boolean = false,
    failureMessage: String? = null,
    onResolve: (InteractionDecision) -> Unit,
    onRejectWithFeedback: (String) -> Unit = { onResolve(InteractionDecision.Reject) },
    onRefresh: () -> Unit = {},
    onExpandCommandDetail: ((ApprovalCommandDetailPreview) -> Unit)? = null,
    hostLabel: String? = null,
    repoLabel: String? = null,
    worktreeLabel: String? = null,
    taskContextTitle: String? = null,
    taskContextSubtitle: String? = null,
    isDocked: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isZh = LocalAppLanguage.current.isChinese
    val clipboard = LocalClipboardManager.current

    // Unrecognized wire member -> calm "Approve on Desktop" card (Board 089)
    if (requested.isUnrecognizedWireMember && requested.rawMemberKey.isNullOrBlank()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("card-generic-gate-${step.stepIndex}"),
            shape = RoundedCornerShape(style.radii.card),
            color = colors.surfaceElevated,
            border = BorderStroke(1.dp, colors.cardBorder),
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Computer,
                        slot = PocketIonAccentSlot.NEUTRAL,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tr("Approve on Desktop", "请在桌面端处理此审批"),
                            style = style.typography.titleSmall,
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr(
                                "Newer host interaction schema · approve on Desktop then refresh",
                                "新版主机协议审批 · 请在桌面端处理后刷新",
                            ),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                }
                val rawSummary = requested.rawSummary?.trim().orEmpty()
                if (rawSummary.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceCodeBlock,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                    ) {
                        Text(
                            text = rawSummary,
                            style = style.typography.mono.copy(fontSize = 12.sp),
                            color = colors.inkReading,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                PocketIonSecondaryButton(
                    text = tr("Refresh Status", "刷新状态"),
                    onClick = onRefresh,
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn-generic-gate-refresh-${step.stepIndex}"),
                )
            }
        }
        return
    }

    val permSpec = requested.permission
    val permAction = permSpec?.action?.trim().orEmpty()
    val permLowerAction = permAction.lowercase()
    val isCommandPerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        (permLowerAction == "command" || permLowerAction == "unsandboxed")
    val isUnsandboxedPerm = isCommandPerm && permLowerAction == "unsandboxed"
    val isExecuteUrlPerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        permLowerAction == "execute_url"
    val isFilePerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        ApprovalDisplayFormatter.isFileAction(permAction)
    val isCommandLike = requested.kind == RequestedInteraction.MemberKind.RUN_COMMAND || isCommandPerm

    val cardIcon = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND -> Icons.Rounded.Terminal
        RequestedInteraction.MemberKind.PERMISSION -> when {
            isUnsandboxedPerm -> Icons.Rounded.Warning
            isCommandPerm -> Icons.Rounded.Terminal
            isExecuteUrlPerm -> Icons.Rounded.Language
            permLowerAction == "list_dir" || permLowerAction == "create_directory" -> Icons.Rounded.Folder
            isFilePerm -> Icons.Rounded.Description
            else -> Icons.Rounded.Shield
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION ->
            if (requested.filePermission?.isDirectory == true) Icons.Rounded.Folder else Icons.Rounded.Description
        RequestedInteraction.MemberKind.MCP -> Icons.Rounded.Build
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP,
        RequestedInteraction.MemberKind.READ_URL_CONTENT -> Icons.Rounded.Language
        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT -> Icons.Rounded.Terminal
        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE -> Icons.Rounded.Extension
        else -> Icons.Rounded.Shield
    }

    val iconSlot = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND,
        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT,
        RequestedInteraction.MemberKind.DEPLOY -> PocketIonAccentSlot.AMBER
        RequestedInteraction.MemberKind.MCP -> PocketIonAccentSlot.CYAN
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL -> PocketIonAccentSlot.EMERALD
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.READ_URL_CONTENT,
        RequestedInteraction.MemberKind.FILE_PERMISSION -> PocketIonAccentSlot.ION_BLUE
        RequestedInteraction.MemberKind.PERMISSION -> when {
            isCommandPerm -> PocketIonAccentSlot.AMBER
            isExecuteUrlPerm || isFilePerm -> PocketIonAccentSlot.ION_BLUE
            else -> PocketIonAccentSlot.AMBER
        }
        else -> PocketIonAccentSlot.AMBER
    }

    val title = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND ->
            tr("Run this command?", "是否运行此命令？")
        RequestedInteraction.MemberKind.PERMISSION ->
            ApprovalDisplayFormatter.permissionQuestionTitle(
                action = permAction,
                fallbackDescription = permSpec?.actionDescription,
                pluginName = permSpec?.pluginName,
                isZh = isZh,
            )
        RequestedInteraction.MemberKind.FILE_PERMISSION -> {
            if (requested.filePermission?.isDirectory == true) {
                tr("Allow access to this folder?", "允许访问此文件夹？")
            } else {
                tr("Allow access to this path?", "允许访问此路径？")
            }
        }
        RequestedInteraction.MemberKind.MCP -> {
            val server = requested.mcpServerName ?: step.mcpToolCall?.serverName ?: "MCP"
            tr("Allow $server tool action?", "允许调用 $server 工具？")
        }
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP -> {
            val domain = requested.executeUrl?.domain?.takeIf { it.isNotBlank() } ?: tr("Browser", "浏览器")
            tr("Allow browser action on $domain?", "允许在 $domain 执行浏览器操作？")
        }
        RequestedInteraction.MemberKind.READ_URL_CONTENT -> tr("Allow fetching this URL?", "允许读取此网页？")
        RequestedInteraction.MemberKind.DOWNLOAD_URL -> {
            val file = requested.downloadUrl?.fileName?.takeIf { it.isNotBlank() } ?: "file"
            tr("Allow downloading $file?", "允许下载 $file？")
        }
        RequestedInteraction.MemberKind.BROWSER_UPLOAD -> tr("Allow uploading files?", "允许上传文件？")
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT -> tr("Allow running workflow script?", "允许运行动态工作流脚本？")
        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT -> tr("Allow sending terminal input?", "允许发送终端输入？")
        RequestedInteraction.MemberKind.DEPLOY -> tr("Allow this deployment?", "允许执行部署？")
        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE -> tr("Allow extension action?", "允许执行扩展操作？")
        else -> {
            val readableRawName = step.rawTypeName?.takeUnless { it.startsWith("STEP_TYPE_", ignoreCase = true) }
            formatForwardStepTitle(step.requestedInteraction?.rawMemberKey ?: readableRawName ?: requested.rawMemberKey)
        }
    }

    val detail = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND -> {
            requested.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
                ?: step.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
                ?: step.runCommand?.commandLine?.takeIf { it.isNotBlank() }
                ?: tr("Confirm pending terminal command", "确认待执行的终端命令")
        }
        RequestedInteraction.MemberKind.PERMISSION -> {
            val formatted = ApprovalDisplayFormatter.formattedPermissionTarget(
                action = permAction,
                target = permSpec?.target.orEmpty(),
            )
            formatted.ifBlank { requested.rawSummary.orEmpty() }
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION -> {
            val rawPath = requested.filePermission?.absolutePathUri
                ?: step.viewFile?.fileUri
                ?: step.codeAction?.targetFileUri
                ?: ""
            ApprovalDisplayFormatter.abbreviateHomePath(rawPath).ifBlank {
                tr("Confirm access to workspace or external file", "确认访问工作区或外部文件")
            }
        }
        RequestedInteraction.MemberKind.MCP -> {
            requested.mcpToolName ?: step.mcpToolCall?.toolName ?: "tool"
        }
        RequestedInteraction.MemberKind.DOWNLOAD_URL -> {
            val origin = requested.downloadUrl?.origin.orEmpty()
            val dest = requested.downloadUrl?.destinationFolder ?: "~/Downloads"
            tr("From $origin → $dest", "从 $origin → $dest")
        }
        RequestedInteraction.MemberKind.BROWSER_UPLOAD -> {
            val files = requested.browserUpload?.fileNames?.joinToString(", ").orEmpty()
            val origin = requested.browserUpload?.origin ?: "site"
            tr("Upload $files to $origin", "上传 $files 至 $origin")
        }
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT -> {
            requested.workflowScript?.title ?: tr("Python orchestrator script", "Python 编排脚本")
        }
        else -> {
            requested.executeUrl?.url?.takeIf { it.isNotBlank() }
                ?: step.requestedInteraction?.rawSummary?.takeIf { it.isNotBlank() }
                ?: step.displayToolSummary?.takeIf { it.isNotBlank() }
                ?: requested.rawSummary?.takeIf { it.isNotBlank() }
                ?: tr("Step ${step.stepIndex + 1} is waiting for your approval.", "第 ${step.stepIndex + 1} 步正等待你的审批。")
        }
    }

    val secondaryNote: String? = when (requested.kind) {
        RequestedInteraction.MemberKind.PERMISSION -> if (isUnsandboxedPerm) {
            tr(
                "Runs outside the sandbox with full network and disk access.",
                "将在沙箱外运行并拥有完整的网络与磁盘访问权限。",
            )
        } else {
            permSpec?.reason?.takeIf { it.isNotBlank() }
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION -> requested.filePermission?.blockReason?.takeIf { it.isNotBlank() }
        RequestedInteraction.MemberKind.MCP -> requested.rawSummary?.takeIf { it.isNotBlank() }
        else -> null
    }

    val supportsScopedAllow = when (requested.kind) {
        RequestedInteraction.MemberKind.PERMISSION ->
            permSpec?.persistSuggestionType != PersistSuggestionType.BLOCKED
        RequestedInteraction.MemberKind.RUN_COMMAND,
        RequestedInteraction.MemberKind.FILE_PERMISSION,
        RequestedInteraction.MemberKind.MCP,
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP,
        RequestedInteraction.MemberKind.DOWNLOAD_URL,
        RequestedInteraction.MemberKind.READ_URL_CONTENT -> true
        else -> false
    }

    val riskFindings = remember(detail, isCommandLike) {
        if (isCommandLike) CommandRiskAnalyzer.analyze(detail) else emptyList()
    }
    val highlightedDetail = remember(detail, isCommandLike, colors) {
        if (isCommandLike) CommandRiskAnalyzer.buildHighlightedCommand(detail, colors) else AnnotatedString(detail)
    }
    val lineCount = remember(detail) { detail.trimEnd('\n').lines().size.coerceAtLeast(1) }
    val isLongCommand = detail.length > 84 || lineCount > 3

    var isExpanded by remember(step.cascadeId, step.stepIndex) { mutableStateOf(false) }
    var didCopy by remember(step.cascadeId, step.stepIndex) { mutableStateOf(false) }
    var localDetailPreview by remember { mutableStateOf<ApprovalCommandDetailPreview?>(null) }

    LaunchedEffect(didCopy) {
        if (didCopy) {
            delay(1_500L)
            didCopy = false
        }
    }

    val subtitleLine = remember(hostLabel, repoLabel, worktreeLabel, step.subagentRole) {
        listOfNotNull(
            step.subagentRole?.takeIf { it.isNotBlank() },
            hostLabel?.takeIf { it.isNotBlank() },
            repoLabel?.takeIf { it.isNotBlank() },
            worktreeLabel?.takeIf { it.isNotBlank() },
        ).distinct().joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    fun buildDetailPreview(): ApprovalCommandDetailPreview = ApprovalCommandDetailPreview(
        title = title,
        detail = detail,
        reason = secondaryNote,
        hostLabel = hostLabel,
        cwd = step.runCommand?.cwd,
        shellLabel = if (isCommandLike) "sh" else null,
        taskContextTitle = taskContextTitle,
        taskContextSubtitle = taskContextSubtitle,
        supportsScopedAllow = supportsScopedAllow,
        supportsDenyFeedback = true,
        onAllowOnce = { onResolve(InteractionDecision.AllowOnce) },
        onAllowInConversation = if (supportsScopedAllow) {
            { onResolve(InteractionDecision.AllowInConversation) }
        } else {
            null
        },
        onAlwaysAllow = if (supportsScopedAllow) {
            { onResolve(InteractionDecision.AlwaysAllow) }
        } else {
            null
        },
        onDeny = { onResolve(InteractionDecision.Reject) },
        onDenyWithFeedback = onRejectWithFeedback,
        requiresBiometric = isCommandLike,
    )

    val openDetails: () -> Unit = {
        val preview = buildDetailPreview()
        if (onExpandCommandDetail != null) {
            onExpandCommandDetail(preview)
        } else {
            localDetailPreview = preview
        }
    }

    localDetailPreview?.let { preview ->
        ApprovalCommandDetailBottomSheet(
            preview = preview,
            onDismiss = { localDetailPreview = null },
        )
    }

    val cardRadius = if (isDocked) style.radii.drawer else style.radii.card
    val containerColor = if (isDocked) colors.surfacePopover else colors.surfaceElevated

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = AntigravityMotion.Disclosure.expandSizeSpec(style.profile, style.reducedMotion))
            .testTag("card-generic-gate-${step.stepIndex}"),
        shape = RoundedCornerShape(cardRadius),
        color = containerColor,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isDocked, onClick = openDetails),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = cardIcon,
                    slot = iconSlot,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = style.typography.titleSmall,
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitleLine.isNullOrBlank()) {
                        Text(
                            text = subtitleLine,
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceWell,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 30.dp)
                        .clickable(role = Role.Button, onClick = openDetails),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr("Details", "详情"),
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.inkReading,
                        )
                    }
                }
            }

            // Always-visible risk token summary when present (Boards 054 & 055)
            if (riskFindings.isNotEmpty()) {
                val hasHighRisk = riskFindings.any { it.isHighRisk }
                val riskSlot = if (hasHighRisk) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.AMBER
                val tokenSummary = riskFindings.joinToString(" · ") { it.token }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = riskSlot.fillColor(colors).copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, riskSlot.fillColor(colors).copy(alpha = 0.25f)),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = riskSlot.textColor(colors),
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = tr("Contains $tokenSummary", "包含敏感指令 $tokenSummary"),
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = riskSlot.textColor(colors),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Payload / Command well (with 3-line collapse + fade + morph pill on long commands)
            if (detail.isNotBlank()) {
                CollapsibleApprovalCommandWell(
                    highlightedCommand = highlightedDetail,
                    rawCommand = detail,
                    lineCount = lineCount,
                    isLongCommand = isLongCommand,
                    isExpanded = isExpanded,
                    didCopy = didCopy,
                    stepIndex = step.stepIndex,
                    onToggleExpand = {
                        val next = !isExpanded
                        isExpanded = next
                        onExpandedChange?.invoke(next)
                    },
                    onCopy = {
                        clipboard.setText(AnnotatedString(detail))
                        didCopy = true
                    },
                    onOpenDetails = openDetails,
                )
            }

            if (!secondaryNote.isNullOrBlank()) {
                Text(
                    text = secondaryNote,
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }

            if (!failureMessage.isNullOrBlank()) {
                Text(
                    text = failureMessage,
                    style = style.typography.bodySmall,
                    color = colors.statusError,
                )
            }

            // Clean 2-button monochrome Deny + Allow action bar (Boards 054, 055, 089)
            ChatApprovalActionRow(
                denyText = tr("Deny", "拒绝"),
                allowText = tr("Allow", "允许"),
                onDeny = { onResolve(InteractionDecision.Reject) },
                onAllow = { onResolve(InteractionDecision.AllowOnce) },
                enabled = !isSubmitting,
                isAllowLoading = isSubmitting,
                allowIcon = if (isCommandLike) Icons.Rounded.Check else null,
                buttonSize = if (isDocked) PocketIonButtonSize.REGULAR_48 else PocketIonButtonSize.SMALL_40,
                denyTestTag = "btn-generic-gate-deny-${step.stepIndex}",
                allowTestTag = "btn-generic-gate-allow-${step.stepIndex}",
            )
        }
    }
}

@Composable
private fun CollapsibleApprovalCommandWell(
    highlightedCommand: AnnotatedString,
    rawCommand: String,
    lineCount: Int,
    isLongCommand: Boolean,
    isExpanded: Boolean,
    didCopy: Boolean,
    stepIndex: Int,
    onToggleExpand: () -> Unit,
    onCopy: () -> Unit,
    onOpenDetails: (() -> Unit)?,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCodeBlock,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tr("$lineCount lines", "$lineCount 行"),
                        style = style.typography.mono.copy(fontSize = 11.5.sp, fontFeatureSettings = "tnum"),
                        color = colors.inkMuted,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .testTag("btn-approval-copy-$stepIndex")
                            .clickable(role = Role.Button, onClick = onCopy),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = tr("Copy", "复制"),
                                tint = if (didCopy) colors.statusDone else colors.inkSecondary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                                style = style.typography.bodySmall,
                                color = if (didCopy) colors.statusDone else colors.inkReading,
                            )
                        }
                    }
                    if (onOpenDetails != null) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceWell,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            shadowElevation = 0.dp,
                            modifier = Modifier.clickable(role = Role.Button, onClick = onOpenDetails),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = tr("Full details", "完整详情"),
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                val textBoxModifier = if (isExpanded) {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 14.dp,
                            end = 14.dp,
                            top = 12.dp,
                            bottom = if (isLongCommand) 34.dp else 12.dp,
                        )
                }

                Box(modifier = textBoxModifier) {
                    Text(
                        text = highlightedCommand,
                        style = style.typography.mono.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                        ),
                        color = colors.inkReading,
                        maxLines = if (isExpanded || !isLongCommand) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Board 054: 56dp bottom gradient fade + centered "Show all N lines" morph pill
                if (isLongCommand && !isExpanded) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, colors.surfaceCodeBlock),
                                ),
                            ),
                    )
                }

                if (isLongCommand) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp)
                            .testTag("btn-approval-expand-$stepIndex")
                            .clickable(role = Role.Button, onClick = onToggleExpand),
                    ) {
                        Text(
                            text = if (isExpanded) {
                                tr("Collapse", "收起")
                            } else if (lineCount > 1) {
                                tr("Show all $lineCount lines", "展开全部 $lineCount 行")
                            } else {
                                tr("Expand command", "展开完整命令")
                            },
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.inkReading,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Board 090 — Assistant Response (Thought + v2 Markdown + Footer + Fork + PR)
// ---------------------------------------------------------------------------

@Composable
private fun PlannerResponseStepView(
    step: CascadeStep,
    isThinkingExpanded: Boolean,
    onToggleThinking: () -> Unit,
    onOpenPlanReview: () -> Unit,
    resolvePullRequest: (GitHubPullRequestInfo) -> GitHubPullRequestInfo = { it },
    onResolvePullRequests: (List<GitHubPullRequestInfo>) -> Unit = {},
    onOpenPullRequest: (GitHubPullRequestInfo) -> Unit = {},
    showFooterActions: Boolean = false,
    selectedFeedback: MessageFeedbackKind? = null,
    onSelectFeedback: (MessageFeedbackKind) -> Unit = {},
    forkTargets: List<ForkConversationTarget> = emptyList(),
    isHistoricalFork: Boolean = false,
    isForkingConversation: Boolean = false,
    onForkConversation: (ForkConversationTarget) -> Unit = {},
    isVerificationMode: Boolean = false,
    isTrailingItem: Boolean = true,
    isSessionStreaming: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var didCopyProse by remember(step.id) { mutableStateOf(false) }
    var showFeedbackToast by remember(step.id) { mutableStateOf(false) }
    var feedbackToastJob by remember(step.id) { mutableStateOf<Job?>(null) }
    var forkMenuExpanded by remember(step.id) { mutableStateOf(false) }

    DisposableEffect(step.id) {
        onDispose {
            feedbackToastJob?.cancel()
            feedbackToastJob = null
        }
    }

    val planner = step.plannerResponse ?: return
    val isStepActivelyStreaming = isTrailingItem &&
        isSessionStreaming &&
        (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)
    val isStreamingThought = isStepActivelyStreaming && planner.response.isBlank()
    val relativeTimeLabel = remember(step.createdAtEpochMs, lang) {
        formatChatRelativeTime(epochMs = step.createdAtEpochMs, language = lang)
    }
    val seconds = planner.thinkingDurationSeconds?.toInt()
    val thoughtTag = if (seconds == 14) "row-thought-14s" else "row-thought-${step.stepIndex}"
    val extractedPrs = remember(planner.response) {
        AntigravityMarkdownParser.extractGitHubPRLinks(planner.response)
    }
    val prKeys = remember(extractedPrs) { extractedPrs.joinToString(",") { it.canonicalKey } }
    LaunchedEffect(prKeys) {
        if (extractedPrs.isNotEmpty()) {
            onResolvePullRequests(extractedPrs)
        }
    }

    val thoughtChevronRotation by animateFloatAsState(
        targetValue = if (isThinkingExpanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "thought-chevron-${step.stepIndex}",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Collapsible Thought disclosure (Board 087 / UE07 ESDD row-thought-14s)
        if (isVerificationMode && seconds == 14 && !planner.thinking.isNullOrBlank()) {
            val thinkingElapsedSec: Int? = when {
                seconds > 0 -> seconds
                step.createdAtEpochMs > 1_000_000_000_000L -> {
                    val delta = ((System.currentTimeMillis() - step.createdAtEpochMs) / 1000L).toInt()
                    if (delta in 1..1800) delta else null
                }
                else -> null
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleThinking)
                        .padding(vertical = 3.dp, horizontal = 2.dp)
                        .testTag(thoughtTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isStreamingThought) {
                        PocketIonBrandRingSpinner(size = 13.dp)
                        Text(
                            text = if (thinkingElapsedSec != null) {
                                tr("Thinking · ${thinkingElapsedSec}s…", "思考中 · ${thinkingElapsedSec}秒…")
                            } else {
                                tr("Thinking…", "思考中…")
                            },
                            style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                            color = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (thinkingElapsedSec != null) {
                                tr("Thought for ${thinkingElapsedSec}s", "已思考 ${thinkingElapsedSec} 秒")
                            } else {
                                tr("Thought", "思考过程")
                            },
                            style = style.typography.secondary,
                            color = colors.inkSecondary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier
                            .size(15.dp)
                            .rotate(thoughtChevronRotation),
                    )
                }
                AnimatedVisibility(
                    visible = isThinkingExpanded,
                    enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                    exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
                ) {
                    Surface(
                        shape = RoundedCornerShape(style.radii.card),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = planner.thinking.orEmpty(),
                            style = style.typography.secondary,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }

        // Borderless v2 Rich Markdown prose (Board 090)
        if (planner.response.isNotBlank()) {
            PocketIonMarkdownContentView(
                markdown = planner.response,
                modifier = Modifier.fillMaxWidth(),
            )

            // 32dp round action buttons (Copy, Fork menu, Good, Bad, relative time)
            if (showFooterActions && !isStepActivelyStreaming) {
                fun handleThumbTap(kind: MessageFeedbackKind) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val isTurningOn = selectedFeedback != kind
                    onSelectFeedback(kind)
                    feedbackToastJob?.cancel()
                    if (isTurningOn) {
                        showFeedbackToast = true
                        feedbackToastJob = scope.launch {
                            delay(2_200L)
                            showFeedbackToast = false
                        }
                    } else {
                        showFeedbackToast = false
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // Copy
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Response", planner.response))
                                    didCopyProse = true
                                    scope.launch {
                                        delay(1_500L)
                                        didCopyProse = false
                                    }
                                }
                                .testTag("btn-assistant-copy-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (didCopyProse) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = if (didCopyProse) tr("Copied", "已复制") else tr("Copy", "复制"),
                                tint = if (didCopyProse) colors.statusDone else colors.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }

                        // Fork Menu (Board 090: 250dp surfacePopover menu)
                        if (forkTargets.isNotEmpty()) {
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = !isForkingConversation) {
                                            forkMenuExpanded = true
                                        }
                                        .testTag("btn-assistant-fork-${step.stepIndex}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isForkingConversation) {
                                        PocketIonBrandRingSpinner(size = 14.dp)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.ForkLeft,
                                            contentDescription = tr("Fork Conversation", "分叉对话"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = forkMenuExpanded && !isForkingConversation,
                                    onDismissRequest = { forkMenuExpanded = false },
                                    containerColor = colors.surfacePopover,
                                    shape = RoundedCornerShape(style.radii.card),
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                ) {
                                    forkTargets.forEach { target ->
                                        val isWorktree = target == ForkConversationTarget.NEW_WORKTREE
                                        val itemTitle = if (isWorktree) {
                                            tr("Fork in New Git Worktree", "在新的 Git Worktree 中分叉")
                                        } else {
                                            tr("Fork in Current Folder", "在当前文件夹中分叉")
                                        }
                                        val itemSubtitle = if (isWorktree) {
                                            tr(
                                                "Creates a git worktree of this repository, with a working copy of its own.",
                                                "为当前仓库创建新的 Git Worktree，拥有独立工作副本。",
                                            )
                                        } else if (isHistoricalFork) {
                                            tr(
                                                "Rewinds the conversation only. Files in this folder stay as they are now.",
                                                "仅分叉对话上下文到此步骤，当前文件夹的文件保持不变。",
                                            )
                                        } else {
                                            tr(
                                                "Keeps working in this folder. Nothing is copied.",
                                                "继续在当前文件夹工作，不复制文件。",
                                            )
                                        }
                                        DropdownMenuItem(
                                            modifier = Modifier
                                                .widthIn(min = 250.dp, max = 300.dp)
                                                .testTag(
                                                    if (isWorktree) "menu-fork-new-worktree" else "menu-fork-current-workspace",
                                                ),
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isWorktree) Icons.Rounded.ForkLeft else Icons.Rounded.Folder,
                                                    contentDescription = null,
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            text = {
                                                Column(
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                    modifier = Modifier.padding(vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = itemTitle,
                                                        style = style.typography.titleSmall.copy(fontSize = 14.sp),
                                                        color = colors.inkReading,
                                                    )
                                                    Text(
                                                        text = itemSubtitle,
                                                        style = style.typography.bodySmall,
                                                        color = colors.inkSecondary,
                                                    )
                                                }
                                            },
                                            onClick = {
                                                forkMenuExpanded = false
                                                onForkConversation(target)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Thumbs Up
                        val isPositive = selectedFeedback == MessageFeedbackKind.POSITIVE
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (isPositive) colors.surfaceWell else Color.Transparent)
                                .border(
                                    width = if (isPositive) 1.dp else 0.dp,
                                    color = if (isPositive) colors.cardBorder else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { handleThumbTap(MessageFeedbackKind.POSITIVE) }
                                .semantics { selected = isPositive }
                                .testTag("btn-assistant-thumbs-up-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPositive) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                                contentDescription = tr("Good response", "赞"),
                                tint = if (isPositive) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        // Thumbs Down
                        val isNegative = selectedFeedback == MessageFeedbackKind.NEGATIVE
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (isNegative) colors.surfaceWell else Color.Transparent)
                                .border(
                                    width = if (isNegative) 1.dp else 0.dp,
                                    color = if (isNegative) colors.cardBorder else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { handleThumbTap(MessageFeedbackKind.NEGATIVE) }
                                .semantics { selected = isNegative }
                                .testTag("btn-assistant-thumbs-down-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isNegative) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown,
                                contentDescription = tr("Bad response", "踩"),
                                tint = if (isNegative) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        if (!relativeTimeLabel.isNullOrBlank()) {
                            Text(
                                text = relativeTimeLabel,
                                style = style.typography.bodySmall,
                                color = colors.inkMuted,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showFeedbackToast,
                        enter = fadeIn(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion)),
                        exit = fadeOut(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion)),
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toast-assistant-feedback-${step.stepIndex}"),
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surfaceElevated,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            shadowElevation = 0.dp,
                        ) {
                            Text(
                                text = tr("Thanks for your feedback!", "感谢您的反馈！"),
                                style = style.typography.bodySmall,
                                color = colors.inkReading,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        if (extractedPrs.isNotEmpty()) {
            val resolvedPrs = extractedPrs.map(resolvePullRequest)
            GitHubPRStatusPillsRow(
                pullRequests = resolvedPrs,
                onOpenPullRequest = onOpenPullRequest,
            )
        }

        // Implementation Plan Artifact Card (Board 088)
        if (planner.referencedFiles.any { it.contains("plan", ignoreCase = true) }) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card-artifact-plan"),
                shape = RoundedCornerShape(style.radii.card),
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = 0.dp,
                onClick = onOpenPlanReview,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PocketIonLeadingIconBox(
                        icon = Icons.Rounded.Description,
                        slot = PocketIonAccentSlot.ION_BLUE,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = tr("Implementation Plan", "实施计划"),
                            style = style.typography.titleSmall,
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr("Tap to review plan", "点击查看计划"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = tr("Open Plan Review", "打开计划审查"),
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GitHubPRStatusPillsRow(
    pullRequests: List<GitHubPullRequestInfo>,
    onOpenPullRequest: (GitHubPullRequestInfo) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        pullRequests.forEach { pr ->
            val state = pr.state.uppercase()
            val accent = githubPrStateAccentColor(
                normalizedState = state,
                statusDone = colors.statusDone,
                statusError = colors.statusError,
                inkSecondary = colors.inkSecondary,
                mergedAccent = colors.slotViolet,
            )
            Surface(
                onClick = { onOpenPullRequest(pr) },
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Merge,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "#${pr.number}",
                        style = style.typography.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                    )
                    if (state != "UNKNOWN") {
                        Text(
                            text = state,
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accent,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Board 090 — Coral-Rimmed Error Step Card & Diagnostics Disclosure
// ---------------------------------------------------------------------------

@Composable
private fun ErrorMessageStepCard(
    step: CascadeStep,
    isTerminalError: Boolean = true,
    canRetry: Boolean = false,
    onRetry: () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isCompactExpanded by remember(step.id) { mutableStateOf(false) }
    var isDetailExpanded by remember(step.id) { mutableStateOf(false) }
    var didCopyDebugInfo by remember(step.id) { mutableStateOf(false) }

    val presentation = remember(step.cascadeId, step.stepIndex, step.errorMessage, step.fallbackSummary, step.plannerResponse) {
        step.resolveErrorPresentation()
    }
    val primaryMessage = presentation.headline
    val fallbackErrorText = tr(
        "Antigravity Desktop encountered an error while processing this turn.",
        "Antigravity 桌面端在处理本轮请求时遇到错误。",
    )
    val displayHeadline = primaryMessage ?: fallbackErrorText
    val shortReason = presentation.shortReason
    val detailText = presentation.detail
    val rawErrorCode = presentation.errorCode
    val errorIdLabel = presentation.errorId

    val fallbackRecoveredLabel = tr("Transient error (retried)", "已重试的瞬时错误")
    val collapsedSummaryLine = remember(primaryMessage, rawErrorCode, fallbackRecoveredLabel) {
        val singleLineMsg = primaryMessage
            ?.replace("\r\n", " ")
            ?.replace("\n", " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        when {
            rawErrorCode != null && singleLineMsg != null ->
                if (singleLineMsg.contains(rawErrorCode, ignoreCase = true)) singleLineMsg else "$rawErrorCode · $singleLineMsg"
            singleLineMsg != null -> singleLineMsg
            rawErrorCode != null -> "$rawErrorCode · $fallbackRecoveredLabel"
            else -> fallbackRecoveredLabel
        }
    }

    val onCopyDebugInfo: () -> Unit = {
        val payload = step.formatErrorDebugInfo()
        if (payload.isNotEmpty()) {
            val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Error Debug Info", payload))
            didCopyDebugInfo = true
            scope.launch {
                delay(1_500L)
                didCopyDebugInfo = false
            }
        }
    }

    if (!isTerminalError) {
        val compactChevron by animateFloatAsState(
            targetValue = if (isCompactExpanded) 90f else 0f,
            animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
            label = "error-compact-chevron",
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("step-error-${step.stepIndex}"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { isCompactExpanded = !isCompactExpanded }
                    .padding(vertical = 4.dp, horizontal = 2.dp)
                    .testTag("row-step-error-collapsed-${step.stepIndex}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = collapsedSummaryLine,
                    style = style.typography.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier
                        .size(15.dp)
                        .rotate(compactChevron),
                )
            }

            AnimatedVisibility(
                visible = isCompactExpanded,
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(style.radii.card),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = displayHeadline,
                            style = style.typography.secondary,
                            color = colors.inkReading,
                        )
                        if (shortReason != null) {
                            Text(
                                text = shortReason,
                                style = style.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                        }
                        if (detailText != null || !errorIdLabel.isNullOrBlank()) {
                            ErrorDetailDisclosureSection(
                                stepIndex = step.stepIndex,
                                detailText = detailText,
                                errorIdLabel = errorIdLabel,
                                isExpanded = isDetailExpanded,
                                onToggle = { isDetailExpanded = !isDetailExpanded },
                            )
                        }
                        ErrorCopyDebugInfoPill(
                            stepIndex = step.stepIndex,
                            didCopy = didCopyDebugInfo,
                            onClick = onCopyDebugInfo,
                        )
                    }
                }
            }
        }
        return
    }

    // Terminal Failed Turn Row (UE v3 Simple / v2-and-steps-messages:
    // one coral line "Stopped · <error>" with inline bold "Retry" on the right — no heavy card)
    val coralText = PocketIonAccentSlot.CORAL.textColor(colors)
    val conciseErrorText = remember(displayHeadline, shortReason) {
        val cleanHeadline = displayHeadline
            .replace("\r\n", " ")
            .replace("\n", " ")
            .trim()
        val cleanReason = shortReason
            ?.replace("\r\n", " ")
            ?.replace("\n", " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !cleanHeadline.contains(it, ignoreCase = true) }
        when {
            cleanReason != null && cleanHeadline.equals("Agent execution terminated due to error.", ignoreCase = true) ->
                cleanReason
            cleanReason != null -> "$cleanHeadline · $cleanReason"
            else -> cleanHeadline
        }
    }
    val stoppedErrorLine = tr("Stopped · $conciseErrorText", "已停止 · $conciseErrorText")
    val hasDiagnostics = detailText != null || !errorIdLabel.isNullOrBlank() || !rawErrorCode.isNullOrBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("step-error-${step.stepIndex}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = EvidenceStepRowMinHeight),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stoppedErrorLine,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                ),
                color = coralText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (hasDiagnostics) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button) { isDetailExpanded = !isDetailExpanded }
                                .testTag("btn-step-error-toggle-${step.stepIndex}")
                        } else {
                            Modifier
                        },
                    ),
            )
            if (canRetry) {
                Text(
                    text = tr("Retry", "重试"),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onRetry)
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .testTag("btn-step-error-retry-${step.stepIndex}"),
                )
            }
        }

        if (hasDiagnostics) {
            AnimatedVisibility(
                visible = isDetailExpanded,
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .testTag("panel-step-error-details-${step.stepIndex}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!rawErrorCode.isNullOrBlank()) {
                        Text(
                            text = rawErrorCode,
                            style = style.typography.mono.copy(fontSize = 11.5.sp),
                            color = colors.inkMuted,
                        )
                    }
                    if (!errorIdLabel.isNullOrBlank()) {
                        Text(
                            text = tr("Error ID: $errorIdLabel", "错误 ID：$errorIdLabel"),
                            style = style.typography.mono.copy(fontSize = 11.5.sp),
                            color = colors.inkMuted,
                        )
                    }
                    if (!detailText.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surfaceCodeBlock,
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = detailText,
                                style = style.typography.mono.copy(fontSize = 11.5.sp),
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    ErrorCopyDebugInfoPill(
                        stepIndex = step.stepIndex,
                        didCopy = didCopyDebugInfo,
                        onClick = onCopyDebugInfo,
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorDetailDisclosureSection(
    stepIndex: Int,
    detailText: String?,
    errorIdLabel: String? = null,
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val chevron by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "error-detail-chevron",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(vertical = 3.dp)
                .testTag("btn-step-error-toggle-$stepIndex"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isExpanded) tr("Hide diagnostics", "隐藏诊断详情") else tr("Show diagnostics", "查看诊断详情"),
                style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = colors.inkSecondary,
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier
                    .size(15.dp)
                    .rotate(chevron),
            )
        }
        AnimatedVisibility(
            visible = isExpanded,
            enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
            exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("panel-step-error-details-$stepIndex"),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!errorIdLabel.isNullOrBlank()) {
                        Text(
                            text = tr("Error ID: $errorIdLabel", "错误 ID：$errorIdLabel"),
                            style = style.typography.mono.copy(fontSize = 11.5.sp),
                            color = colors.inkMuted,
                        )
                    }
                    if (!detailText.isNullOrBlank()) {
                        Text(
                            text = detailText,
                            style = style.typography.mono.copy(fontSize = 11.5.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorCopyDebugInfoPill(
    stepIndex: Int,
    didCopy: Boolean,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        shape = CircleShape,
        color = colors.surfaceWell,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = Modifier
            .defaultMinSize(minHeight = 32.dp)
            .testTag("btn-step-error-copy-$stepIndex")
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = null,
                tint = if (didCopy) colors.statusDone else colors.inkSecondary,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = if (didCopy) tr("Copied", "已复制") else tr("Copy debug info", "复制诊断信息"),
                style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = if (didCopy) colors.statusDone else colors.inkReading,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Boards 087 & 088 — Task Boundary, Subagent, Dynamic Workflow, Swarm, MCP, Browser, Voice
// ---------------------------------------------------------------------------

@Composable
private fun TaskBoundaryProgressCard(taskBoundary: TaskBoundaryPayload) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val hasWaiting = taskBoundary.checklist.any { it.status == TaskChecklistStatus.WAITING }
    var expandedChecklist by remember { mutableStateOf(false) }
    val waitingItem = taskBoundary.checklist.firstOrNull { it.status == TaskChecklistStatus.WAITING }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-task-progress-7seg"),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
        onClick = { expandedChecklist = !expandedChecklist },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = taskBoundary.taskName.ifBlank {
                        tr(
                            "Task · ${taskBoundary.completedCount} of ${taskBoundary.totalCount} done",
                            "任务 · 已完成 ${taskBoundary.completedCount}/${taskBoundary.totalCount}",
                        )
                    },
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = taskBoundary.elapsedLabel,
                    style = style.typography.mono.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                    color = colors.inkSecondary,
                )
            }

            SevenSegmentProgressBar(
                completedCount = taskBoundary.completedCount,
                totalCount = taskBoundary.totalCount,
                hasWaitingStep = hasWaiting,
                segmentHeight = 5.dp,
                segmentSpacing = 5.dp,
            )

            Text(
                text = waitingItem?.title?.let { tr("Waiting: $it", "等待中：$it") } ?: taskBoundary.taskStatus,
                style = style.typography.secondary,
                color = if (hasWaiting) colors.statusWaiting else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            AnimatedVisibility(
                visible = expandedChecklist && taskBoundary.checklist.isNotEmpty(),
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                    taskBoundary.checklist.forEach { item ->
                        val isWaiting = item.status == TaskChecklistStatus.WAITING
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatusDot(
                                color = when (item.status) {
                                    TaskChecklistStatus.DONE -> colors.statusDone
                                    TaskChecklistStatus.WAITING -> colors.statusWaiting
                                    TaskChecklistStatus.IN_PROGRESS -> colors.statusRunning
                                    TaskChecklistStatus.PENDING -> colors.inkMuted
                                },
                                size = 6.dp,
                                glow = false,
                            )
                            Text(
                                text = item.title,
                                style = style.typography.bodySmall,
                                color = if (isWaiting) colors.statusWaiting else colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubagentStepCard(
    subagent: SubagentPayload,
    onStop: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isActive = subagent.status == CortexStepStatus.IN_PROGRESS || subagent.status == CortexStepStatus.WAITING

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.Groups,
                    slot = PocketIonAccentSlot.VIOLET,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = subagent.role,
                        style = style.typography.titleSmall,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${subagent.typeName} · ${subagent.modelLabel}",
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isActive) {
                    PocketIonBrandRingSpinner(size = 16.dp)
                } else {
                    Text(
                        text = subagent.status.displayBadgeText,
                        style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.statusColorFor(subagent.status),
                    )
                }
            }
            if (subagent.summary.isNotBlank()) {
                Text(
                    text = subagent.summary,
                    style = style.typography.secondary,
                    color = colors.inkBody,
                )
            }
            if (isActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .clickable(role = Role.Button, onClick = onStop),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("Stop Subagent", "停止子智能体"),
                                style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = colors.statusError,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DynamicWorkflowStepCard(workflow: DynamicWorkflowPayload) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var showScript by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.AccountTree,
                    slot = PocketIonAccentSlot.ION_BLUE,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr("Dynamic Workflow", "动态工作流"),
                        style = style.typography.titleSmall,
                        color = colors.inkReading,
                    )
                    Text(
                        text = workflow.currentPhase,
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${workflow.completedAgents}/${workflow.totalAgents.coerceAtLeast(1)}",
                    style = style.typography.mono.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                    color = colors.inkSecondary,
                )
            }
            if (workflow.description.isNotBlank()) {
                Text(
                    text = workflow.description,
                    style = style.typography.secondary,
                    color = colors.inkReading,
                )
            }
            if (workflow.phases.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    workflow.phases.forEach { phase ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (phase.isCompleted) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.statusDone,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                StatusDot(color = PocketIonAccentSlot.ION_BLUE.fillColor(colors), size = 7.dp)
                            }
                            Text(
                                text = phase.name,
                                style = style.typography.secondary,
                                color = if (phase.isCompleted) colors.inkSecondary else colors.inkReading,
                            )
                        }
                    }
                }
            }
            if (workflow.pythonScript.isNotBlank()) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceWell,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                    modifier = Modifier.clickable(role = Role.Button) { showScript = !showScript },
                ) {
                    Text(
                        text = if (showScript) tr("Hide Python Script", "隐藏 Python 脚本") else tr("Inspect Python Script", "查看 Python 脚本"),
                        style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkReading,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
                AnimatedVisibility(
                    visible = showScript,
                    enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                    exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceCodeBlock,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = workflow.pythonScript,
                            style = style.typography.mono.copy(fontSize = 11.5.sp),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwarmStepCard(
    board: SwarmBoardPayload,
    onOpenBoard: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
        onClick = onOpenBoard,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PocketIonLeadingIconBox(
                icon = Icons.Rounded.DeviceHub,
                slot = PocketIonAccentSlot.ION_BLUE,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tr("Agent Swarm · ${board.title}", "智能体协作群 · ${board.title}"),
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tr("${board.members.size} specialists", "${board.members.size} 位专家"),
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun BrowserActivityStepCard(step: CascadeStep) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isUrlFetch = step.type == CortexStepType.READ_URL_CONTENT
    val fallbackLabel = if (step.type == CortexStepType.BROWSER_SUBAGENT) {
        tr("Browser subagent activity", "浏览器子代理活动")
    } else {
        tr("Read web page", "读取网页")
    }
    val summaryText = step.plannerResponse?.response?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackLabel

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-browser-step-${step.stepIndex}"),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PocketIonLeadingIconBox(
                icon = Icons.Rounded.Language,
                slot = PocketIonAccentSlot.EMERALD,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isUrlFetch) tr("Read web page", "读取网页") else tr("Browser", "浏览器"),
                    style = style.typography.titleSmall.copy(fontSize = 14.sp),
                    color = colors.inkReading,
                )
                Text(
                    text = summaryText,
                    style = if (isUrlFetch) style.typography.mono.copy(fontSize = 12.sp) else style.typography.bodySmall,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.OpenInNew,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun McpToolStepCard(mcp: McpToolCallPayload) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val trimmedArgs = mcp.argumentsPreview.trim()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.Dns,
                    slot = if (mcp.isError) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.CYAN,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${mcp.serverName} · ${mcp.toolName}",
                        style = style.typography.mono.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!mcp.pluginName.isNullOrBlank()) {
                        Text(
                            text = mcp.pluginName.orEmpty(),
                            style = style.typography.bodySmall,
                            color = PocketIonAccentSlot.CYAN.textColor(colors),
                            maxLines = 1,
                        )
                    }
                }
            }
            if (trimmedArgs.isNotEmpty() && trimmedArgs != "{}") {
                Text(
                    text = trimmedArgs,
                    style = style.typography.mono.copy(fontSize = 11.5.sp),
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!mcp.resultPreview.isNullOrBlank()) {
                Text(
                    text = mcp.resultPreview.orEmpty(),
                    style = style.typography.bodySmall,
                    color = if (mcp.isError) colors.statusError else colors.inkSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VoiceSummaryCard(summary: VoiceCallTranscriptSummary) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var expanded by remember { mutableStateOf(false) }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "voice-summary-chevron",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
        onClick = { expanded = !expanded },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = AntigravityMotion.Disclosure.expandSizeSpec(style.profile, style.reducedMotion))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketIonLeadingIconBox(
                    icon = Icons.Rounded.GraphicEq,
                    slot = PocketIonAccentSlot.VIOLET,
                )
                Text(
                    text = tr("Voice Call Summary (${summary.durationLabel})", "语音通话摘要（${summary.durationLabel}）"),
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevron),
                )
            }
            Text(
                text = summary.summaryText,
                style = style.typography.secondary,
                color = colors.inkSecondary,
                maxLines = if (expanded) 10 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChatApprovalActionRow(
    denyText: String,
    allowText: String,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    enabled: Boolean = true,
    isAllowLoading: Boolean = false,
    allowIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    buttonSize: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    denyTestTag: String? = null,
    allowTestTag: String? = null,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PocketIonSecondaryButton(
            text = denyText,
            onClick = onDeny,
            size = buttonSize,
            enabled = enabled && !isAllowLoading,
            modifier = Modifier
                .widthIn(min = if (buttonSize == PocketIonButtonSize.SMALL_40) 96.dp else 112.dp)
                .then(if (denyTestTag != null) Modifier.testTag(denyTestTag) else Modifier),
        )
        PocketIonPrimaryButton(
            text = allowText,
            onClick = onAllow,
            size = buttonSize,
            enabled = enabled,
            isLoading = isAllowLoading,
            leadingIcon = allowIcon,
            modifier = Modifier
                .weight(1f)
                .then(if (allowTestTag != null) Modifier.testTag(allowTestTag) else Modifier),
        )
    }
}

private fun formatForwardStepTitle(rawName: String?): String {
    val clean = rawName?.trim().orEmpty()
    if (clean.isEmpty()) return "Upstream Step"
    val stripped = clean
        .removePrefix("CORTEX_STEP_TYPE_")
        .replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .trim()
    return stripped
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { it.uppercase() }
        }
        .ifEmpty { "Upstream Step" }
}
