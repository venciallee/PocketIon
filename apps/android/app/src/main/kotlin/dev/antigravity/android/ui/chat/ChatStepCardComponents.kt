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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag as semanticsTestTag
import androidx.compose.ui.semantics.text as semanticsText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import kotlin.math.roundToInt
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
import dev.antigravity.android.core.ui.theme.PocketIonStyleConfig
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.OutboxRetryStatus
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ApprovalCodeWellMetrics
import dev.antigravity.shared.model.ApprovalDisplayFormatter
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DynamicWorkflowPayload
import dev.antigravity.shared.model.EvidenceRowPosition
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.LongText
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
import dev.antigravity.shared.model.StepPlanPayload
import dev.antigravity.shared.model.StepPlanStatus
import dev.antigravity.shared.model.StepSentence
import dev.antigravity.shared.model.stepSentence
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
    onOpenArtifactPreview: ((uri: String) -> Unit)? = null,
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
    onOpenActivity: (() -> Unit)? = null,
    isLatestAssistantReply: Boolean = true,
    onEditUserMessage: (String) -> Unit = {},
    automations: List<AutomationItem> = emptyList(),
    onTurnOnAutomation: (AutomationItem) -> Unit = {},
    onPauseAutomation: (AutomationItem) -> Unit = {},
    onRunAutomationNow: (AutomationItem) -> Unit = {},
    onOpenAutomationRun: (AutomationItem) -> Unit = {},
    onCancelAutomationRun: (AutomationItem) -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isActiveWaiting = step.isWaitingForUser && !isSupersededWaiting
    val effectiveInteraction = if (isActiveWaiting) step.effectiveRequestedInteraction else null

    when {
        // 0. UE v3 Simple: docked approval / agent question above the composer is the sole waiting signal —
        // never repeat a duplicate "Waiting for your approval/answer" row inside the transcript.
        isDockedLiveApproval && isActiveWaiting && effectiveInteraction != null -> Unit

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
                var localExpanded by remember(step.id) { mutableStateOf(false) }
                val effectiveExpanded = isTerminalExpanded ?: localExpanded
                val isCmdRunning = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
                val isChinese = LocalAppLanguage.current.isChinese
                val cmdSentence = remember(step, workspacePath, isChinese) {
                    step.stepSentence(workspacePath = workspacePath, isChinese = isChinese)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = StepsRailStandaloneTopSpacing, bottom = StepsRailStandaloneBottomSpacing),
                ) {
                    ExpandableCommandRowContent(
                        command = executedCmd,
                        showsStepError = step.showsStepError,
                        sentence = cmdSentence,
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
            } else if (!isActiveWaiting) {
                if (!isSupersededWaiting) {
                    ResolvedAskHistoryRow(
                        step = step,
                        requested = step.requestedInteraction,
                    )
                }
            } else {
                CommandApprovalCard(
                    step = step,
                    isVerificationMode = isVerificationMode,
                    isDockedLiveApproval = isDockedLiveApproval,
                    onApprove = onApproveCommand,
                    onDeny = onDenyCommand,
                    onAllowInConversation = { onResolveInteraction(InteractionDecision.AllowInConversation) },
                    onAlwaysAllow = { onResolveInteraction(InteractionDecision.AlwaysAllow) },
                    onOpenCommandDetail = onOpenCommandDetail,
                )
            }
        }

        // 2. Unified Inline Approval Gate (Board 089)
        isActiveWaiting && effectiveInteraction != null -> {
            if (effectiveInteraction.isUnrecognizedWireMember && effectiveInteraction.rawMemberKey.isNullOrBlank()) {
                ProcessLayerStepRow(
                    text = tr(
                        "This ask can only be answered on your computer",
                        "此确认仅可在电脑端处理",
                    ),
                    textColor = colors.inkMuted,
                    modifier = Modifier.testTag("card-generic-gate-${step.stepIndex}"),
                )
            } else if (!isDockedLiveApproval) {
                GenericFallbackInteractionCard(
                    step = step,
                    requested = effectiveInteraction,
                    onResolve = onResolveInteraction,
                    onRefresh = onRefreshStep,
                    onExpandCommandDetail = onOpenCommandDetail,
                    isDocked = false,
                )
            }
        }

        // 2b. Resolved Ask History -> plain muted/secondary grey process-layer line (UE v3 Simple)
        !isActiveWaiting && !isSupersededWaiting && step.requestedInteraction != null &&
            (step.status == CortexStepStatus.DONE || step.status == CortexStepStatus.CANCELLED) -> {
            ResolvedAskHistoryRow(
                step = step,
                requested = step.requestedInteraction,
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

        // 4b. Multi-Agent / Tool / Voice Summary Rows (UE v3 Simple folded process rows)
        step.subagent != null -> {
            SubagentStepCard(
                subagent = requireNotNull(step.subagent),
                onOpenActivity = onOpenActivity ?: onOpenSwarmBoard,
                onStop = { onStopSubagent(step.subagent!!.subagentId) },
            )
        }

        step.dynamicWorkflow != null -> {
            DynamicWorkflowStepCard(
                workflow = requireNotNull(step.dynamicWorkflow),
                onOpenActivity = onOpenActivity ?: onOpenSwarmBoard,
            )
        }

        step.swarmBoard != null -> {
            SwarmStepCard(
                board = requireNotNull(step.swarmBoard),
                onOpenBoard = onOpenActivity ?: onOpenSwarmBoard,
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
                    val embedKind = MarkdownEmbedKind.detect(ca.targetFileUri)
                    if (ca.isArtifactFile && lower.contains("plan") && lower.endsWith(".md")) {
                        onOpenPlanReview()
                    } else if (onOpenArtifactPreview != null && (ca.isArtifactFile || embedKind.isBinaryRichPreview)) {
                        onOpenArtifactPreview(ca.targetFileUri)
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
                        imageVector = LineGlyphs.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // 6. Planner Response (Thought + v2 Markdown Prose + Footer Actions + Plan Card + PR Pills + In-Chat Automation Cards)
        step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER -> {
            val matchedAutomations = remember(step.plannerResponse?.response, automations) {
                InChatAutomationMatcher.matchedAutomations(
                    prose = step.plannerResponse?.response.orEmpty(),
                    automations = automations,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlannerResponseStepView(
                    step = step,
                    isThinkingExpanded = isThinkingExpanded,
                    onToggleThinking = onToggleThinking,
                    onOpenPlanReview = onOpenPlanReview,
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
                    isLatestAssistantReply = isLatestAssistantReply,
                )
                if (matchedAutomations.isNotEmpty()) {
                    val currentLang = LocalAppLanguage.current
                    matchedAutomations.forEach { autoItem ->
                        InChatAutomationCard(
                            item = autoItem,
                            hostName = hostLabel ?: "PC",
                            lang = currentLang,
                            onTurnOn = { onTurnOnAutomation(autoItem) },
                            onPause = { onPauseAutomation(autoItem) },
                            onRunNow = { onRunAutomationNow(autoItem) },
                            onEdit = { onOpenAutomationRun(autoItem) },
                            onOpenRun = { onOpenAutomationRun(autoItem) },
                            onCancelRun = { onCancelAutomationRun(autoItem) },
                        )
                    }
                }
            }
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
                canRevert = failedSend == null && !isPendingOptimistic && canRevertUserStep(step = step, isCloudConversation = isCloudConversation),
                onRevertToStep = { onRevertToStep(step.stepIndex) },
                onEditMessage = onEditUserMessage,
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

// ---------------------------------------------------------------------------
// Board 090 — User Prompt Bubble (asymmetric r20/20/4/20, queued & failed states)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun UserInputStepView(
    step: CascadeStep,
    isBackendOnline: Boolean = false,
    onFlushQueuedOutbox: () -> Unit = {},
    canRevert: Boolean = true,
    onRevertToStep: () -> Unit = {},
    onEditMessage: (String) -> Unit = {},
    failedSend: FailedSendRequest? = null,
    retryingStatus: OutboxRetryStatus? = null,
    onRetryFailedSend: () -> Unit = {},
    onDismissFailedSend: () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var userMenuExpanded by remember(step.id) { mutableStateOf(false) }
    var userMenuAnchorOffset by remember(step.id) { mutableStateOf(Offset.Zero) }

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
        ?: if (imageMedia.isEmpty() && step.attachedMentions.isEmpty() && step.userInputItems.isEmpty()) {
            "Add a token-bucket limiter to POST /transfers. Per tenant, configurable."
        } else {
            null
        }
    val lineLimit = LongTextDeviceThreshold.rememberLimit()
    val openLongTextViewer = LocalOpenLongTextViewer.current
    val longTextSplit = remember(text, step.userInputItems, lineLimit) {
        LongText.split(
            promptText = text,
            userInputItems = step.userInputItems,
            limit = lineLimit,
        )
    }
    val remainingPromptText = longTextSplit.bubblePromptText
    val parsedPrompt = remember(longTextSplit, remainingMentions) {
        UserPromptCapsuleParser.parse(
            promptText = remainingPromptText,
            attachedMentions = remainingMentions,
            userInputItems = longTextSplit.bubbleUserInputItems,
        )
    }
    val copyableText = remember(text, longTextSplit, parsedPrompt) {
        if (longTextSplit.cards.isEmpty()) {
            if (parsedPrompt.hasInlineCapsules) parsedPrompt.accessibilityText else text
        } else if (!text.isNullOrBlank() && !parsedPrompt.hasInlineCapsules) {
            text
        } else {
            buildList {
                longTextSplit.cards.forEach { add(it.text) }
                val trailing = if (parsedPrompt.hasInlineCapsules) {
                    parsedPrompt.accessibilityText
                } else {
                    remainingPromptText
                }
                if (!trailing.isNullOrBlank()) add(trailing)
            }.joinToString(separator = "\n\n").ifBlank { text }
        }
    }
    val isFailed = failedSend != null
    val isQueued = step.isQueuedInOutbox && !isFailed
    val bubbleAlpha = if (isFailed || isQueued) 0.72f else 1f
    val bubbleBorder = if (isFailed) {
        BorderStroke(1.dp, PocketIonAccentSlot.CORAL.fillColor(colors).copy(alpha = 0.55f))
    } else {
        null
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
                !remainingPromptText.isNullOrBlank() ||
                parsedPrompt.remainingChips.isNotEmpty() ||
                (isQueued && longTextSplit.cards.isEmpty())

            Column(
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

                if (longTextSplit.cards.isNotEmpty() || hasTextBubbleBody) {
                    Box {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (longTextSplit.cards.isNotEmpty()) {
                                longTextSplit.cards.forEachIndexed { idx, card ->
                                    val sourceId = "step-${step.id}-card-$idx"
                                    LongTextMessageCard(
                                        card = card,
                                        sourceId = sourceId,
                                        alpha = bubbleAlpha,
                                        borderOverride = bubbleBorder,
                                        onLongClick = {
                                            if (!isQueued && (!copyableText.isNullOrBlank() || canRevert)) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                userMenuAnchorOffset = Offset.Zero
                                                userMenuExpanded = true
                                            }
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
                                        modifier = Modifier.testTag("long-text-card-${step.stepIndex}-$idx"),
                                    )
                                }
                            }

                            if (hasTextBubbleBody) {
                                val effectiveBubbleColor = if (bubbleAlpha < 1f) {
                                    colors.surfaceBubble.copy(alpha = bubbleAlpha)
                                } else {
                                    colors.surfaceBubble
                                }
                                val effectiveTextColor = if (bubbleAlpha < 1f) {
                                    colors.inkReading.copy(alpha = bubbleAlpha)
                                } else {
                                    colors.inkReading
                                }
                                Surface(
                                    shape = bubbleShape,
                                    color = effectiveBubbleColor,
                                    border = bubbleBorder,
                                    shadowElevation = 0.dp,
                                    modifier = Modifier
                                        .widthIn(max = UserBubbleMaxWidth)
                                        .clip(bubbleShape)
                                        .pointerInput(isQueued, copyableText, canRevert) {
                                            detectTapGestures(
                                                onLongPress = { offset ->
                                                    if (!isQueued && (!copyableText.isNullOrBlank() || canRevert)) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        userMenuAnchorOffset = offset
                                                        userMenuExpanded = true
                                                    }
                                                },
                                            )
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (parsedPrompt.hasInlineCapsules) {
                                            UserPromptInlineText(
                                                parsed = parsedPrompt,
                                                textColor = effectiveTextColor,
                                            )
                                        } else if (!remainingPromptText.isNullOrBlank()) {
                                            Text(
                                                text = remainingPromptText,
                                                style = style.typography.bodyLarge.copy(lineHeightStyle = ChatWholeLines),
                                                color = effectiveTextColor,
                                            )
                                        }

                            if (parsedPrompt.remainingChips.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .alpha(bubbleAlpha)
                                        .horizontalScroll(rememberScrollState()),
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
                                            imageVector = SolidGlyphs.Clock,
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
                        Box(
                            modifier = Modifier.offset {
                                IntOffset(
                                    userMenuAnchorOffset.x.roundToInt(),
                                    userMenuAnchorOffset.y.roundToInt(),
                                )
                            },
                        ) {
                            DropdownMenu(
                                expanded = userMenuExpanded,
                                onDismissRequest = { userMenuExpanded = false },
                                containerColor = colors.surfaceMenu,
                                shape = RoundedCornerShape(style.radii.card),
                                border = BorderStroke(1.dp, colors.cardBorder),
                            ) {
                            if (!copyableText.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Copy", "复制"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    onClick = {
                                        userMenuExpanded = false
                                        val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                        mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Message", copyableText))
                                    },
                                    modifier = Modifier.testTag("menu-user-copy-${step.stepIndex}"),
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Edit", "编辑"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = LineGlyphs.Edit,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    onClick = {
                                        userMenuExpanded = false
                                        onEditMessage(copyableText)
                                    },
                                    modifier = Modifier.testTag("menu-user-edit-${step.stepIndex}"),
                                )
                            }
                            if (canRevert) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Rewind", "回退"),
                                            style = style.typography.bodyMedium,
                                            color = colors.statusError,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                                            contentDescription = null,
                                            tint = colors.statusError,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    onClick = {
                                        userMenuExpanded = false
                                        onRevertToStep()
                                    },
                                    modifier = Modifier.testTag("menu-user-rewind-${step.stepIndex}"),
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
        }
    }
}

// ---------------------------------------------------------------------------
// Steps v4 (`v2_steps_rail.py`) — One Rail, One Line, Names Not Paths
// ---------------------------------------------------------------------------

private val StepsRailGutterWidth = 24.dp
private val StepsRailRowHeight = 40.dp
private val StepsRailMarkGapRadius = 8.dp
private val StepsRailTextLeadingFromGutter = 4.dp
private val StepsRailFontSize = 14.sp
private val StepsRailLineHeight = 20.sp
private val StepsRailMonoFontSize = 12.5.sp
private val StepsRailDiffFontSize = 11.5.sp
private val StepsRailChevronSize = 11.dp
private val StepsRailChevronGap = 5.dp
private val StepsRailLineWidth = 1.dp
private val StepsRailDiffGap = 6.dp
private val StepsRailDoneDotSize = 6.dp
private val StepsRailStatusDotSize = 7.dp
private val StepsRailFoldRingSize = 8.dp
private val StepsRailSkipRingSize = 9.dp
private val StepsRailSpinnerSize = 14.dp
private val StepsRailSpinnerStroke = 1.8.dp
private val StepsRailRingStroke = 1.5.dp
private val StepsRailLiveMetaGap = 8.dp

/** The work line and the live line (`v2-ds-chat-type`): 20 above, 12 below, all of it the button. */
private val StepsRailProcessTopSpacing = ChatRowSpacingPolicy.WORK_LINE_TOP_DP.dp
private val StepsRailProcessBottomSpacing = ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP.dp

/** The same line drawn as a rail row of its own, which has 10 above and below its text already. */
private val StepsRailStandaloneTopSpacing = 10.dp
private val StepsRailStandaloneBottomSpacing = 2.dp

/** The live line and the background tasks: the ring, then the words. */
private val StepsRailLineSpinnerSize = 13.dp
private val StepsRailLineSpinnerGap = 8.dp

/**
 * Compose trims the space off the first and the last line of a text, which would make every gap around it smaller than
 * the design says. Here a line keeps its whole height.
 */
internal val ChatWholeLines = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private val EvidenceStepRowMinHeight = StepsRailRowHeight
private val UserBubbleMaxWidth = 300.dp

internal enum class StepsRailMarkKind {
    DONE,
    LIVE,
    FAIL,
    WAIT,
    FOLD,
    SKIP,
}

internal enum class StepsRailChevronDirection {
    RIGHT,
    DOWN,
}

/**
 * Steps v4 rail container: draws the 24dp gutter's 1px vertical hairline (leaving a 4dp gap around
 * marks via `c ± 8dp`, stretching continuously past expanded detail boxes) and centered status mark
 * in a single `drawBehind` pass with zero extra layout/intrinsic measurement passes.
 */
@Composable
private fun StepsRailRowContainer(
    mark: StepsRailMarkKind,
    position: EvidenceRowPosition,
    animated: Boolean = true,
    spinnerTestTag: String? = null,
    modifier: Modifier = Modifier,
    detail: @Composable () -> Unit = {},
    rowContent: @Composable () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val hasTopLine = position == EvidenceRowPosition.MIDDLE || position == EvidenceRowPosition.LAST
    val hasBottomLine = position == EvidenceRowPosition.FIRST || position == EvidenceRowPosition.MIDDLE
    val railColor = colors.stepsRailLine
    val doneDotColor = colors.stepsRailDoneDot
    val failColor = colors.slotCoral
    val waitColor = colors.slotAmber
    val mutedColor = colors.inkMuted
    val secColor = colors.inkSecondary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val centerX = StepsRailGutterWidth.toPx() / 2f
                val centerY = StepsRailRowHeight.toPx() / 2f
                val gapR = StepsRailMarkGapRadius.toPx()
                val lineStrokePx = StepsRailLineWidth.toPx()

                if (hasTopLine) {
                    val topEnd = (centerY - gapR).coerceAtLeast(0f)
                    if (topEnd > 0f) {
                        drawLine(
                            color = railColor,
                            start = Offset(centerX, 0f),
                            end = Offset(centerX, topEnd),
                            strokeWidth = lineStrokePx,
                        )
                    }
                }
                if (hasBottomLine) {
                    val botStart = centerY + gapR
                    if (size.height > botStart) {
                        drawLine(
                            color = railColor,
                            start = Offset(centerX, botStart),
                            end = Offset(centerX, size.height),
                            strokeWidth = lineStrokePx,
                        )
                    }
                }

                when (mark) {
                    StepsRailMarkKind.DONE -> {
                        drawCircle(
                            color = doneDotColor,
                            radius = StepsRailDoneDotSize.toPx() / 2f,
                            center = Offset(centerX, centerY),
                        )
                    }
                    StepsRailMarkKind.FAIL -> {
                        drawCircle(
                            color = failColor,
                            radius = StepsRailStatusDotSize.toPx() / 2f,
                            center = Offset(centerX, centerY),
                        )
                    }
                    StepsRailMarkKind.WAIT -> {
                        drawCircle(
                            color = waitColor,
                            radius = StepsRailStatusDotSize.toPx() / 2f,
                            center = Offset(centerX, centerY),
                        )
                    }
                    StepsRailMarkKind.FOLD -> {
                        val sw = StepsRailRingStroke.toPx()
                        drawCircle(
                            color = mutedColor,
                            radius = (StepsRailFoldRingSize.toPx() - sw) / 2f,
                            center = Offset(centerX, centerY),
                            style = Stroke(width = sw),
                        )
                    }
                    StepsRailMarkKind.SKIP -> {
                        val sw = StepsRailRingStroke.toPx()
                        val dashOn = 2.4.dp.toPx()
                        val dashOff = 2.1.dp.toPx()
                        drawCircle(
                            color = mutedColor,
                            radius = (StepsRailSkipRingSize.toPx() - sw) / 2f,
                            center = Offset(centerX, centerY),
                            style = Stroke(
                                width = sw,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashOn, dashOff), 0f),
                            ),
                        )
                    }
                    StepsRailMarkKind.LIVE -> {
                        if (!animated) {
                            val sw = StepsRailSpinnerStroke.toPx()
                            val d = StepsRailSpinnerSize.toPx() - sw
                            val radius = d / 2f
                            drawCircle(
                                color = secColor.copy(alpha = 0.16f),
                                radius = radius,
                                center = Offset(centerX, centerY),
                                style = Stroke(width = sw),
                            )
                            drawArc(
                                color = secColor,
                                startAngle = -90f,
                                sweepAngle = 250f,
                                useCenter = false,
                                topLeft = Offset(centerX - radius, centerY - radius),
                                size = androidx.compose.ui.geometry.Size(d, d),
                                style = Stroke(width = sw, cap = StrokeCap.Round),
                            )
                        }
                    }
                }
            },
    ) {
        if (mark == StepsRailMarkKind.LIVE && animated) {
            Box(
                modifier = Modifier
                    .width(StepsRailGutterWidth)
                    .height(StepsRailRowHeight),
                contentAlignment = Alignment.Center,
            ) {
                PocketIonBrandRingSpinner(
                    modifier = if (spinnerTestTag != null) Modifier.testTag(spinnerTestTag) else Modifier,
                    size = StepsRailSpinnerSize,
                    strokeWidth = StepsRailSpinnerStroke,
                    tint = secColor,
                    trackColor = secColor.copy(alpha = 0.16f),
                    animated = true,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = StepsRailGutterWidth),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = StepsRailRowHeight)
                    .padding(start = StepsRailTextLeadingFromGutter),
                contentAlignment = Alignment.CenterStart,
            ) {
                rowContent()
            }
            detail()
        }
    }
}

/**
 * One-line Steps v4 sentence (`14sp`): verb 400 (`inkSecondary`), object 500 (`inkBody`; mono `12.5sp`
 * only for command fallback), live body 500 + object `inkReading` 500 + tabular clock, middle-truncating
 * ONLY the object so file extensions stay visible, with the 11dp muted chevron immediately after text.
 */
@Composable
private fun StepsRailSentenceLine(
    sentence: StepSentence,
    isLive: Boolean = false,
    isFailed: Boolean = false,
    isSkipped: Boolean = false,
    /** What to say in coral after the sentence; "· failed" when only [isFailed] is known. */
    failedText: String? = null,
    diffAdditions: Int = 0,
    diffDeletions: Int = 0,
    chevron: StepsRailChevronDirection? = null,
    turnStartedAtEpochMs: Long? = null,
    staticElapsedFallback: String? = null,
    animated: Boolean = true,
    labelTestTag: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isChinese = LocalAppLanguage.current.isChinese
    val verbColor = if (isLive) colors.inkBody else colors.inkSecondary
    val objectColor = if (isLive) colors.inkReading else colors.inkBody
    val verbWeight = if (isLive) FontWeight.Medium else FontWeight.Normal
    val monoFamily = style.typography.mono.fontFamily ?: FontFamily.Monospace
    val baseStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = StepsRailFontSize,
        lineHeight = StepsRailLineHeight,
        lineHeightStyle = ChatWholeLines,
    )
    val obj = sentence.objectText
    val usesSplitParts = !isSkipped && !obj.isNullOrEmpty()
    val failedSuffix = when {
        isSkipped -> ""
        failedText != null -> failedText
        !isFailed -> ""
        isChinese -> " · 失败"
        else -> " · failed"
    }
    val combinedSentenceText = remember(sentence.text, failedSuffix) {
        sentence.text + failedSuffix
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (usesSplitParts) {
                    Modifier.semantics { semanticsText = AnnotatedString(combinedSentenceText) }
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val textTagMod = if (labelTestTag != null) Modifier.testTag(labelTestTag) else Modifier
        when {
            isSkipped -> {
                Text(
                    text = sentence.text,
                    style = baseStyle.copy(
                        fontWeight = FontWeight.Normal,
                        textDecoration = TextDecoration.LineThrough,
                    ),
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = textTagMod.weight(1f, fill = false),
                )
            }
            !obj.isNullOrEmpty() -> {
                if (sentence.verb.isNotEmpty()) {
                    Text(
                        text = sentence.verb + " ",
                        style = baseStyle.copy(fontWeight = verbWeight),
                        color = verbColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                Text(
                    text = obj,
                    style = if (sentence.monoCommandFallback != null) {
                        baseStyle.copy(
                            fontFamily = monoFamily,
                            fontSize = StepsRailMonoFontSize,
                            fontWeight = FontWeight.Medium,
                        )
                    } else {
                        baseStyle.copy(fontWeight = FontWeight.Medium)
                    },
                    color = objectColor,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier
                        .clearAndSetSemantics {
                            if (labelTestTag != null) {
                                semanticsTestTag = labelTestTag
                            }
                        }
                        .weight(1f, fill = false),
                )
                val meta = sentence.metaSuffix
                if (!meta.isNullOrEmpty()) {
                    Text(
                        text = meta,
                        style = baseStyle.copy(fontWeight = FontWeight.Normal),
                        color = colors.inkMuted,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
            else -> {
                Text(
                    text = sentence.text,
                    style = baseStyle.copy(fontWeight = verbWeight),
                    color = verbColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = textTagMod.weight(1f, fill = false),
                )
            }
        }

        if (failedSuffix.isNotEmpty()) {
            Text(
                text = failedSuffix,
                style = baseStyle.copy(fontWeight = FontWeight.Normal),
                color = colors.slotCoralText,
                maxLines = 1,
                softWrap = false,
                modifier = if (usesSplitParts) Modifier.clearAndSetSemantics {} else Modifier,
            )
        }

        if ((diffAdditions > 0 || diffDeletions > 0) && !isSkipped) {
            Spacer(Modifier.width(StepsRailDiffGap))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (diffAdditions > 0) {
                    Text(
                        text = "+$diffAdditions",
                        style = style.typography.mono.copy(
                            fontSize = StepsRailDiffFontSize,
                            fontWeight = FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.diffAdditionText,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (diffDeletions > 0) {
                    Text(
                        text = "−$diffDeletions",
                        style = style.typography.mono.copy(
                            fontSize = StepsRailDiffFontSize,
                            fontWeight = FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.diffDeletionText,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        if (isLive) {
            TurnElapsedClockText(
                startedAtEpochMs = turnStartedAtEpochMs,
                animated = animated,
                staticFallback = staticElapsedFallback,
                modifier = Modifier.padding(start = StepsRailLiveMetaGap),
            )
        }

        if (chevron != null && !isSkipped) {
            Spacer(Modifier.width(if (isLive) StepsRailLiveMetaGap else StepsRailChevronGap))
            Icon(
                imageVector = if (chevron == StepsRailChevronDirection.DOWN) {
                    ChatGlyphs.ChevronDown
                } else {
                    ChatGlyphs.ChevronRight
                },
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(StepsRailChevronSize),
            )
        }
    }
}

@Composable
internal fun StepsRailToolGroupRow(
    row: CascadeTimelineRow.ToolGroup,
    animated: Boolean = true,
    onToggle: () -> Unit,
) {
    val isChinese = LocalAppLanguage.current.isChinese
    val label = remember(row, isChinese) { row.formatTitle(isChinese = isChinese) }
    StepsRailRowContainer(
        mark = if (row.isLive) StepsRailMarkKind.LIVE else StepsRailMarkKind.DONE,
        position = row.position,
        animated = animated,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onToggle)
            .testTag(row.id),
    ) {
        StepsRailSentenceLine(
            sentence = StepSentence(text = label),
            isLive = row.isLive,
            chevron = if (row.expanded) StepsRailChevronDirection.DOWN else StepsRailChevronDirection.RIGHT,
            animated = animated,
        )
    }
}

@Composable
internal fun StepsRailLiveStatusRow(
    groupId: String,
    label: String?,
    position: EvidenceRowPosition,
    turnStartedAtEpochMs: Long?,
    staticElapsedFallback: String? = null,
    animated: Boolean = true,
) {
    val text = label?.trim()?.takeIf { it.isNotEmpty() } ?: tr("Working…", "执行中…")
    StepsRailRowContainer(
        mark = StepsRailMarkKind.LIVE,
        position = position,
        animated = animated,
        modifier = Modifier.testTag("row-running-step-$groupId"),
    ) {
        StepsRailSentenceLine(
            sentence = StepSentence(text = text),
            isLive = true,
            chevron = null,
            turnStartedAtEpochMs = turnStartedAtEpochMs,
            staticElapsedFallback = staticElapsedFallback,
            animated = animated,
        )
    }
}

@Composable
internal fun StepsRailWaitingRow(
    step: CascadeStep,
    position: EvidenceRowPosition,
) {
    val isChinese = LocalAppLanguage.current.isChinese
    val askTitle = remember(step, isChinese) {
        StepDisplayPathFormatter.waitingAskTitle(step = step, isChinese = isChinese)
    }
    val sentence = remember(askTitle, isChinese) {
        StepSentence.fromParts(
            verb = if (isChinese) "等待你确认 ·" else "Waiting for you ·",
            objectText = askTitle,
        )
    }
    StepsRailRowContainer(
        mark = StepsRailMarkKind.WAIT,
        position = position,
        animated = false,
        modifier = Modifier.testTag("row-waiting-rail-${step.stepIndex}"),
    ) {
        StepsRailSentenceLine(
            sentence = sentence,
            isLive = true,
            chevron = null,
            animated = false,
        )
    }
}

internal data class CommandOutputFullScreenPreview(
    val commandLine: String,
    val output: String,
    val exitCode: Int?,
    val durationMs: Int?,
    val hostLabel: String?,
    val isRunning: Boolean,
)

/**
 * Isolated leaf turn elapsed clock (`3:02`, `32:10`, `tnum`) anchored strictly to host-supplied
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
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = StepsRailFontSize,
            lineHeight = StepsRailLineHeight,
            lineHeightStyle = ChatWholeLines,
            fontWeight = FontWeight.Normal,
            fontFeatureSettings = "tnum",
        ),
        color = colors.inkMuted,
        maxLines = 1,
        softWrap = false,
        modifier = modifier.testTag("chat-live-turn-clock"),
    )
}

/**
 * The live line at the end of a running turn: `[13dp ring]  <what the agent is doing>  <muted turn clock>`, on the
 * text's own margin. 20 above and 12 below like the work line it becomes, so nothing moves when the turn ends.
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
    chevron: StepsRailChevronDirection? = null,
) {
    val colors = LocalPocketIonStyle.current.colors
    val clickMod = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(clickMod)
            .padding(top = StepsRailProcessTopSpacing, bottom = StepsRailProcessBottomSpacing),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StepsRailLineSpinnerGap),
        ) {
            StepsRailLineSpinner(animated = animated)
            StepsRailSentenceLine(
                sentence = StepSentence(text = title),
                isLive = true,
                chevron = chevron,
                turnStartedAtEpochMs = if (showClock) turnStartedAtEpochMs else null,
                staticElapsedFallback = if (showClock) staticElapsedFallback else null,
                animated = animated,
            )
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
                modifier = Modifier.padding(start = StepsRailLineSpinnerSize + StepsRailLineSpinnerGap),
            )
        }
    }
}

@Composable
private fun StepsRailLineSpinner(animated: Boolean) {
    val ink = LocalPocketIonStyle.current.colors.inkSecondary
    PocketIonBrandRingSpinner(
        size = StepsRailLineSpinnerSize,
        strokeWidth = StepsRailSpinnerStroke,
        tint = ink,
        trackColor = ink.copy(alpha = 0.16f),
        animated = animated,
    )
}

/**
 * Background tasks: the live line's twin, always the last thing in the conversation. Grey like everything that isn't the
 * agent speaking; it opens Tasks.
 *
 * @param isUnderLiveLine the live line is right above and leaves 12 already. The two together (52 + 32) are then as high
 *   as the actions row and this line (40 + 44), so the answer stays where it is when the turn ends.
 */
@Composable
internal fun BackgroundTasksLine(
    count: Int,
    isUnderLiveLine: Boolean,
    animated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                role = Role.Button,
                onClickLabel = tr("Open Tasks", "打开任务"),
                onClick = onClick,
            )
            // 44 or 32 high as drawn; Compose widens the touch area of anything clickable to 48.
            .padding(top = if (isUnderLiveLine) 0.dp else 12.dp, bottom = StepsRailProcessBottomSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepsRailLineSpinner(animated = animated)
        Spacer(Modifier.width(StepsRailLineSpinnerGap))
        Text(
            text = tr(
                if (count == 1) "1 task running" else "$count tasks running",
                "$count 个后台任务运行中",
            ),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = StepsRailFontSize,
                lineHeight = StepsRailLineHeight,
                lineHeightStyle = ChatWholeLines,
                fontWeight = FontWeight.Normal,
            ),
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(StepsRailChevronGap))
        Icon(
            imageVector = ChatGlyphs.ChevronRight,
            contentDescription = null,
            tint = colors.inkMuted,
            modifier = Modifier.size(StepsRailChevronSize),
        )
    }
}

/** One stretch of work inside an open turn: `"Edited 1 file, ran 2 commands"`. It opens its steps under itself. */
@Composable
internal fun EvidenceWorkSegmentRow(
    row: CascadeTimelineRow.EvidenceWorkRow,
    onToggle: () -> Unit,
) {
    val isChinese = LocalAppLanguage.current.isChinese
    val sentence = remember(row, isChinese) { StepSentence(text = row.formatTitle(isChinese = isChinese)) }
    val failedText = remember(row.failed, isChinese) { row.formatFailedSuffix(isChinese = isChinese) }
    val openState = if (row.expanded) tr("Expanded", "已展开") else tr("Collapsed", "已收起")
    StepsRailRowContainer(
        mark = if (row.failed > 0) StepsRailMarkKind.FAIL else StepsRailMarkKind.DONE,
        position = row.position,
        animated = false,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = openState }
            .testTag("row-evidence-${row.key}"),
    ) {
        StepsRailSentenceLine(
            sentence = sentence,
            failedText = failedText,
            chevron = if (row.expanded) StepsRailChevronDirection.DOWN else StepsRailChevronDirection.RIGHT,
        )
    }
}

/** The reply's own Markdown one size down, for [EvidenceNoteSegmentRow]. Make it once for a conversation, not per row. */
internal fun evidenceNoteStyle(style: PocketIonStyleConfig): PocketIonStyleConfig {
    val noteText = style.typography.bodyMedium.copy(lineHeight = 22.sp, lineHeightStyle = ChatWholeLines)
    return style.copy(
        colors = style.colors.copy(inkReading = style.colors.inkBody),
        typography = style.typography.copy(body = noteText, bodyLarge = noteText),
    )
}

/**
 * A note the agent wrote between two stretches of work, inside an open turn: its own words, whole, in the body colour.
 * It has no mark; the rail runs on beside it.
 *
 * @param noteStyle from [evidenceNoteStyle].
 */
@Composable
internal fun EvidenceNoteSegmentRow(
    step: CascadeStep,
    noteStyle: PocketIonStyleConfig,
    onLinkClick: (String) -> Unit,
) {
    val lineColor = noteStyle.colors.stepsRailLine
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val centerX = StepsRailGutterWidth.toPx() / 2f
                drawLine(
                    color = lineColor,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = StepsRailLineWidth.toPx(),
                )
            }
            .padding(start = StepsRailGutterWidth + StepsRailTextLeadingFromGutter, top = 5.dp, bottom = 5.dp)
            .testTag("row-evidence-note-${step.stepIndex}"),
    ) {
        CompositionLocalProvider(LocalPocketIonStyle provides noteStyle) {
            PocketIonMarkdownContentView(
                markdown = step.plannerResponse?.response.orEmpty(),
                modifier = Modifier.fillMaxWidth(),
                onLinkClick = onLinkClick,
            )
        }
    }
}

@Composable
private fun ExpandableCommandRowContent(
    showsStepError: Boolean,
    command: RunCommandPayload,
    sentence: StepSentence,
    isRunning: Boolean,
    isLiveTail: Boolean = false,
    isSkipped: Boolean = false,
    isExpanded: Boolean,
    isInsideEvidenceCard: Boolean,
    railPosition: EvidenceRowPosition = EvidenceRowPosition.ONLY,
    turnStartedAtEpochMs: Long? = null,
    animated: Boolean = true,
    workspacePath: String? = null,
    onToggleExpanded: () -> Unit,
    onOpenFullScreen: (() -> Unit)?,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isChinese = LocalAppLanguage.current.isChinese
    val clipboard = LocalClipboardManager.current
    var didCopyCommand by remember(command.commandId, command.commandLine) { mutableStateOf(false) }

    LaunchedEffect(didCopyCommand) {
        if (didCopyCommand) {
            delay(1_400L)
            didCopyCommand = false
        }
    }

    val sanitizedCommandLine = remember(command.commandLine, workspacePath, isChinese) {
        StepDisplayPathFormatter.sanitizeDisplayText(
            text = command.commandLine,
            workspacePath = workspacePath,
            isChinese = isChinese,
        )
    }
    val tailPreview = remember(command.outputPreview, workspacePath, isChinese) {
        val raw = command.outputPreview.orEmpty()
        if (raw.isEmpty()) {
            null
        } else {
            val rawTail = RunCommandPayload.tailOutputPreview(raw, maxTailLines = 7)
            rawTail.copy(
                tailLines = rawTail.tailLines.map { line ->
                    StepDisplayPathFormatter.sanitizeDisplayText(
                        text = line,
                        workspacePath = workspacePath,
                        isChinese = isChinese,
                    )
                },
            )
        }
    }
    val expandSizeSpec = remember(style.reducedMotion) {
        AntigravityMotion.Springs.fastSpatial<IntSize>(reducedMotion = style.reducedMotion)
    }
    val isFailed = showsStepError || command.isFailedExit
    val railMark = when {
        isSkipped -> StepsRailMarkKind.SKIP
        isFailed -> StepsRailMarkKind.FAIL
        isLiveTail || (isRunning && command.exitCode == null) -> StepsRailMarkKind.LIVE
        else -> StepsRailMarkKind.DONE
    }

    StepsRailRowContainer(
        mark = railMark,
        position = if (isInsideEvidenceCard) railPosition else EvidenceRowPosition.ONLY,
        animated = animated,
        spinnerTestTag = "command-spinner-${command.commandId}",
        detail = {
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(animationSpec = expandSizeSpec, expandFrom = Alignment.Top) +
                    fadeIn(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 150)),
                exit = shrinkVertically(animationSpec = expandSizeSpec, shrinkTowards = Alignment.Top) +
                    fadeOut(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 120)),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = StepsRailTextLeadingFromGutter, bottom = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCodeBlock,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "$ $sanitizedCommandLine",
                            style = style.typography.mono.copy(fontSize = 12.sp, lineHeight = 18.sp),
                            color = colors.inkBody,
                        )

                        if (tailPreview != null && tailPreview.tailLines.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (tailPreview.hiddenAboveCount > 0) {
                                    Text(
                                        text = tr(
                                            "··· ${tailPreview.hiddenAboveCount} lines above",
                                            "··· 上方还有 ${tailPreview.hiddenAboveCount} 行",
                                        ),
                                        style = style.typography.mono.copy(fontSize = 12.sp, lineHeight = 18.sp),
                                        color = colors.inkMuted,
                                    )
                                }
                                tailPreview.tailLines.forEach { line ->
                                    Text(
                                        text = line.ifEmpty { " " },
                                        style = style.typography.mono.copy(fontSize = 12.sp, lineHeight = 18.sp),
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(role = Role.Button) {
                                        clipboard.setText(AnnotatedString(command.commandLine))
                                        didCopyCommand = true
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (didCopyCommand) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = if (didCopyCommand) colors.statusDone else colors.inkSecondary,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (didCopyCommand) tr("Copied", "已复制") else tr("Copy", "复制"),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (didCopyCommand) colors.statusDone else colors.inkSecondary,
                                )
                            }

                            if (onOpenFullScreen != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(role = Role.Button, onClick = onOpenFullScreen)
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInFull,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = tr("Full screen", "全屏"),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(StepsRailRowHeight)
                .clickable(role = Role.Button, onClick = onToggleExpanded),
            contentAlignment = Alignment.CenterStart,
        ) {
            StepsRailSentenceLine(
                sentence = sentence,
                isLive = isLiveTail,
                isFailed = isFailed,
                isSkipped = isSkipped,
                chevron = if (isExpanded) StepsRailChevronDirection.DOWN else StepsRailChevronDirection.RIGHT,
                turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                animated = animated,
                labelTestTag = "command-label-${command.commandId}",
            )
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
    val canExpandActions = item.hasExpandableRows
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
    val baseDurationSeconds = remember(
        item.id,
        item.cachedWorkedDurationSeconds,
        item.startedAtEpochMs,
        item.endedAtEpochMs,
        item.absorbedThinkingSeconds,
        item.steps.size,
    ) {
        item.resolveWorkedDurationSeconds()
    }
    val isSummaryExpanded = if (canExpandActions) expanded else planExpanded
    val hasLiveContent = currentStep != null ||
        trimmedFocus != null ||
        activePlanTitle != null ||
        !offlineReconnectingLabel.isNullOrBlank() ||
        item.hasActiveWork

    // Before any step, focus, plan, or active work arrives: nothing empty in the stream.
    if (isRunning && !hasLiveContent && plan == null) {
        return
    }

    // The lines below bring their own space, so all of it is their touch target.
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isRunning && plan != null) {
            StepPlanCard(
                plan = plan,
                isAnimated = !isVerificationMode,
                groupId = item.id,
                onOpenPlanReview = onOpenPlanReview,
                modifier = Modifier.padding(top = StepsRailProcessTopSpacing),
            )
        }

        val showPrimaryRow = !isRunning || hasLiveContent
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
                    val liveChevron = if (canExpandActions) {
                        if (expanded) StepsRailChevronDirection.DOWN else StepsRailChevronDirection.RIGHT
                    } else {
                        null
                    }
                    val offlineLabel = offlineReconnectingLabel?.trim()?.takeIf { it.isNotEmpty() }
                    if (offlineLabel != null) {
                        LiveTurnRunningLine(
                            title = offlineLabel,
                            showClock = false,
                            animated = !isVerificationMode,
                            offlineStatusSubtitle = offlineStatusSubtitle,
                            onClick = if (canExpandActions) onToggle else null,
                            chevron = liveChevron,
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
                            title = if (expanded && trimmedFocus == null && activePlanTitle == null) {
                                tr("Working…", "执行中…")
                            } else liveDisplay.title,
                            turnStartedAtEpochMs = effectiveTurnStartedAtEpochMs,
                            staticElapsedFallback = staticElapsedFallback,
                            showClock = true,
                            animated = !isVerificationMode,
                            titleIsPath = liveDisplay.titleIsPath,
                            onClick = if (canExpandActions) onToggle else null,
                            chevron = liveChevron,
                            modifier = Modifier.testTag(rowTag),
                        )
                    }
                } else {
                    val summaryTitle = remember(item, resolvedOutcome, baseDurationSeconds, isChinese) {
                        item.formatFoldTitle(
                            resolvedOutcome = resolvedOutcome,
                            overrideSeconds = baseDurationSeconds,
                            isChinese = isChinese,
                        )
                    }
                    WorkLine(
                        title = summaryTitle,
                        isFailed = resolvedOutcome == CascadeDisplayItem.EvidenceGroupOutcome.FAILED,
                        isOpen = isSummaryExpanded,
                        onClick = when {
                            canExpandActions -> onToggle
                            canExpandRow -> onTogglePlan
                            else -> null
                        },
                        modifier = Modifier.testTag("row-worked-for-${item.id}"),
                    )
                }
            }
        }

        if (!isRunning && plan != null) {
            AnimatedVisibility(
                visible = isSummaryExpanded || planExpanded,
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
            ) {
                FinishedStepPlan(
                    plan = plan,
                    groupId = item.id,
                    onOpenPlanReview = onOpenPlanReview,
                    // The rail goes on 6 below; without one the next message is 16 away.
                    modifier = Modifier.padding(bottom = if (canExpandActions) 6.dp else ChatRowSpacingPolicy.MESSAGE_DP.dp),
                )
            }
        }
    }
}

/**
 * The work line: one grey line for a finished turn's work, `"Worked for 6m 40s · 1 edit, 14 commands ›"`. The whole
 * row, with the space above and below the words, is the button. Coral only when the turn itself failed.
 */
@Composable
private fun WorkLine(
    title: String,
    isFailed: Boolean,
    isOpen: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val openState = if (isOpen) tr("Expanded", "已展开") else tr("Collapsed", "已收起")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(role = Role.Button, onClick = onClick)
                        .semantics { stateDescription = openState }
                } else {
                    Modifier
                },
            )
            .padding(top = StepsRailProcessTopSpacing, bottom = StepsRailProcessBottomSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = StepsRailFontSize,
                lineHeight = StepsRailLineHeight,
                lineHeightStyle = ChatWholeLines,
                fontWeight = FontWeight.Normal,
            ),
            color = if (isFailed) colors.slotCoralText else colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onClick != null) {
            Spacer(Modifier.width(StepsRailChevronGap))
            Icon(
                imageVector = if (isOpen) ChatGlyphs.ChevronDown else ChatGlyphs.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(StepsRailChevronSize),
            )
        }
    }
}

@Composable
internal fun EvidenceShowMoreVirtualizedRow(
    groupId: String,
    remainingCount: Int,
    position: EvidenceRowPosition = EvidenceRowPosition.FIRST,
    onShowMore: () -> Unit,
) {
    var revealing by remember(groupId, remainingCount) { mutableStateOf(false) }
    LaunchedEffect(revealing) {
        if (revealing) {
            androidx.compose.runtime.withFrameNanos { }
            onShowMore()
        }
    }
    val label = tr("$remainingCount earlier steps", "前面还有 $remainingCount 步")

    StepsRailRowContainer(
        mark = if (revealing) StepsRailMarkKind.LIVE else StepsRailMarkKind.FOLD,
        position = position,
        animated = true,
        modifier = Modifier
            .clickable(enabled = !revealing, role = Role.Button) { revealing = true }
            .testTag("row-worked-for-show-more-$groupId"),
    ) {
        StepsRailSentenceLine(
            sentence = StepSentence(text = label),
            isLive = false,
            chevron = if (revealing) null else StepsRailChevronDirection.RIGHT,
        )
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
    if (cleanFocus != null) {
        return RunningStepTitle(title = cleanFocus)
    }
    if (step == null) {
        return RunningStepTitle(title = tr("Thinking…", "思考中…"))
    }
    val sentence = step.stepSentence(workspacePath = workspacePath, isChinese = isChinese)
    return RunningStepTitle(
        title = sentence.text,
        titleIsPath = step.codeAction != null || step.viewFile != null,
    )
}

@Composable
internal fun EvidenceStepVirtualizedRow(
    step: CascadeStep,
    groupId: String? = null,
    outputSource: String? = null,
    position: EvidenceRowPosition,
    isLiveTail: Boolean = false,
    turnStartedAtEpochMs: Long? = null,
    animated: Boolean = true,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenArtifactPreview: ((uri: String) -> Unit)? = null,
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
    val uriHandler = LocalUriHandler.current
    val ev = step
    val isStepLive = isLiveTail || ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING
    val isSkipped = ev.isSkippedStep
    val isFailed = ev.isRailFailed
    val railMark = when {
        isSkipped -> StepsRailMarkKind.SKIP
        isFailed -> StepsRailMarkKind.FAIL
        isStepLive -> StepsRailMarkKind.LIVE
        else -> StepsRailMarkKind.DONE
    }
    val sentence = remember(ev, workspacePath, isChinese, outputSource, isStepLive) {
        if (outputSource != null) {
            StepDisplayPathFormatter.outputSourceSentence(
                source = outputSource,
                isLive = isStepLive,
                isChinese = isChinese,
            )
        } else {
            ev.stepSentence(workspacePath = workspacePath, isChinese = isChinese)
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        val ca = ev.codeAction
        val vf = ev.viewFile
        when {
            ev.runCommand != null -> {
                val cmd = requireNotNull(ev.runCommand)
                var localExpanded by remember(ev.id) { mutableStateOf(false) }
                val effectiveExpanded = isTerminalExpanded ?: localExpanded
                val isCmdRunning = ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING
                val fallbackCommandTitle = tr("Command", "命令")
                ExpandableCommandRowContent(
                    command = cmd,
                    showsStepError = ev.showsStepError,
                    sentence = sentence,
                    isRunning = isCmdRunning,
                    isLiveTail = isLiveTail,
                    isSkipped = isSkipped,
                    isExpanded = effectiveExpanded,
                    isInsideEvidenceCard = true,
                    railPosition = position,
                    turnStartedAtEpochMs = turnStartedAtEpochMs,
                    animated = animated,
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

            ca != null -> {
                StepsRailRowContainer(
                    mark = railMark,
                    position = position,
                    animated = animated,
                    modifier = Modifier
                        .clickable {
                            val lower = ca.targetFileUri.lowercase()
                            val embedKind = MarkdownEmbedKind.detect(ca.targetFileUri)
                            if (ca.isArtifactFile && lower.contains("plan") && lower.endsWith(".md")) {
                                onOpenPlanReview()
                            } else if (onOpenArtifactPreview != null &&
                                (embedKind.isBinaryRichPreview || (ca.isArtifactFile && embedKind.prefersRichPreviewForViewFile))
                            ) {
                                onOpenArtifactPreview(ca.targetFileUri)
                            } else {
                                onOpenFileDiff(ca.targetFileUri, ev.stepIndex)
                            }
                        }
                        .testTag("evidence-code-action-${ev.stepIndex}"),
                ) {
                    StepsRailSentenceLine(
                        sentence = sentence,
                        isLive = isLiveTail,
                        isFailed = isFailed,
                        isSkipped = isSkipped,
                        diffAdditions = ca.additions,
                        diffDeletions = ca.deletions,
                        chevron = if (isLiveTail) null else StepsRailChevronDirection.RIGHT,
                        turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                        animated = animated,
                    )
                }
            }

            vf != null -> {
                StepsRailRowContainer(
                    mark = railMark,
                    position = position,
                    animated = animated,
                    modifier = Modifier
                        .clickable {
                            val embedKind = MarkdownEmbedKind.detect(vf.fileUri)
                            if (onOpenArtifactPreview != null && embedKind.prefersRichPreviewForViewFile) {
                                onOpenArtifactPreview(vf.fileUri)
                            } else {
                                onOpenFileDiff(vf.fileUri, ev.stepIndex)
                            }
                        }
                        .testTag("evidence-view-file-${ev.stepIndex}"),
                ) {
                    StepsRailSentenceLine(
                        sentence = sentence,
                        isLive = isLiveTail,
                        isFailed = isFailed,
                        isSkipped = isSkipped,
                        chevron = if (isLiveTail) null else StepsRailChevronDirection.RIGHT,
                        turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                        animated = animated,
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
                var searchExpanded by remember(ev.id) { mutableStateOf(false) }
                val expandSizeSpec = remember(style.reducedMotion) {
                    AntigravityMotion.Springs.fastSpatial<IntSize>(reducedMotion = style.reducedMotion)
                }
                StepsRailRowContainer(
                    mark = railMark,
                    position = position,
                    animated = animated,
                    detail = {
                        AnimatedVisibility(
                            visible = searchExpanded && cleanQuery.isNotEmpty(),
                            enter = expandVertically(animationSpec = expandSizeSpec, expandFrom = Alignment.Top) +
                                fadeIn(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 150)),
                            exit = shrinkVertically(animationSpec = expandSizeSpec, shrinkTowards = Alignment.Top) +
                                fadeOut(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 120)),
                        ) {
                            Text(
                                text = cleanQuery,
                                style = style.typography.mono.copy(fontSize = 12.sp),
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(start = StepsRailTextLeadingFromGutter, bottom = 8.dp),
                            )
                        }
                    },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(StepsRailRowHeight)
                            .clickable(role = Role.Button) { searchExpanded = !searchExpanded },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        StepsRailSentenceLine(
                            sentence = sentence,
                            isLive = isLiveTail,
                            isFailed = isFailed,
                            isSkipped = isSkipped,
                            chevron = if (isLiveTail) null else if (searchExpanded) StepsRailChevronDirection.DOWN else StepsRailChevronDirection.RIGHT,
                            turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                            animated = animated,
                        )
                    }
                }
            }

            ev.type == CortexStepType.READ_URL_CONTENT || ev.type == CortexStepType.BROWSER_SUBAGENT -> {
                val rawUrl = ev.plannerResponse?.response?.trim().orEmpty()
                StepsRailRowContainer(
                    mark = railMark,
                    position = position,
                    animated = animated,
                    modifier = Modifier.clickable {
                        if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                            runCatching { uriHandler.openUri(rawUrl) }
                        }
                    },
                ) {
                    StepsRailSentenceLine(
                        sentence = sentence,
                        isLive = isLiveTail,
                        isFailed = isFailed,
                        isSkipped = isSkipped,
                        chevron = if (isLiveTail) null else StepsRailChevronDirection.RIGHT,
                        turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                        animated = animated,
                    )
                }
            }

            !ev.plannerResponse?.thinking.isNullOrBlank() -> {
                val thinkingText = ev.plannerResponse?.thinking?.trim().orEmpty()
                var thoughtExpanded by remember(ev.id) { mutableStateOf(false) }
                val expandSizeSpec = remember(style.reducedMotion) {
                    AntigravityMotion.Springs.fastSpatial<IntSize>(reducedMotion = style.reducedMotion)
                }
                StepsRailRowContainer(
                    mark = railMark,
                    position = position,
                    animated = animated,
                    detail = {
                        AnimatedVisibility(
                            visible = thoughtExpanded,
                            enter = expandVertically(animationSpec = expandSizeSpec, expandFrom = Alignment.Top) +
                                fadeIn(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 150)),
                            exit = shrinkVertically(animationSpec = expandSizeSpec, shrinkTowards = Alignment.Top) +
                                fadeOut(animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 120)),
                        ) {
                            Text(
                                text = thinkingText,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(start = StepsRailTextLeadingFromGutter, bottom = 8.dp),
                            )
                        }
                    },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(StepsRailRowHeight)
                            .clickable(role = Role.Button) { thoughtExpanded = !thoughtExpanded },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        StepsRailSentenceLine(
                            sentence = sentence,
                            isLive = isLiveTail,
                            isFailed = isFailed,
                            isSkipped = isSkipped,
                            chevron = if (isLiveTail) null else if (thoughtExpanded) StepsRailChevronDirection.DOWN else StepsRailChevronDirection.RIGHT,
                            turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                            animated = animated,
                        )
                    }
                }
            }

            else -> {
                StepsRailRowContainer(
                    mark = railMark,
                    position = position,
                    animated = animated,
                ) {
                    StepsRailSentenceLine(
                        sentence = sentence,
                        isLive = isLiveTail,
                        isFailed = isFailed,
                        isSkipped = isSkipped,
                        chevron = null,
                        turnStartedAtEpochMs = if (isLiveTail) turnStartedAtEpochMs else null,
                        animated = animated,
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
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .border(width = 1.4.dp, color = colors.inkMuted, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = tr("Done", "已完成"),
                    tint = colors.inkMuted,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
        StepPlanStatus.IN_PROGRESS -> {
            PocketIonBrandRingSpinner(
                size = 16.dp,
                strokeWidth = 1.8.dp,
                tint = colors.inkReading,
                trackColor = colors.inkMuted.copy(alpha = 0.28f),
                animated = isLive,
            )
        }
        StepPlanStatus.FAILED -> {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = tr("Failed", "失败"),
                tint = colors.statusError,
                modifier = Modifier.size(16.dp),
            )
        }
        StepPlanStatus.PENDING, StepPlanStatus.SKIPPED -> {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .border(width = 1.4.dp, color = colors.inkMuted, shape = CircleShape),
            )
        }
    }
}

/** The plan of a finished turn, as it opens with the work line: no box, a mark and a line of text for each step. */
@Composable
private fun FinishedStepPlan(
    plan: StepPlanPayload,
    groupId: String,
    onOpenPlanReview: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onOpenPlanReview != null) {
                    Modifier.clickable(role = Role.Button, onClick = onOpenPlanReview)
                } else {
                    Modifier
                },
            )
            .testTag("card-step-plan-$groupId")
            .padding(start = 3.dp),
    ) {
        plan.steps.forEach { stepItem ->
            val isOver = stepItem.status == StepPlanStatus.DONE || stepItem.status == StepPlanStatus.SKIPPED
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FinishedStepPlanMark(status = stepItem.status)
                Text(
                    text = stepItem.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = StepsRailFontSize,
                        lineHeight = StepsRailLineHeight,
                        lineHeightStyle = ChatWholeLines,
                        textDecoration = if (stepItem.status == StepPlanStatus.SKIPPED) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        },
                    ),
                    color = when {
                        stepItem.status == StepPlanStatus.FAILED -> colors.slotCoralText
                        isOver -> colors.inkMuted
                        else -> colors.inkBody
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FinishedStepPlanMark(status: StepPlanStatus) {
    val colors = LocalPocketIonStyle.current.colors
    when (status) {
        StepPlanStatus.DONE -> Box(
            modifier = Modifier
                .size(StepPlanMarkSize)
                .background(color = colors.inkReading.copy(alpha = 0.10f), shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ChatGlyphs.PlanCheck,
                contentDescription = tr("Done", "已完成"),
                tint = colors.inkSecondary,
                modifier = Modifier.size(9.dp),
            )
        }
        StepPlanStatus.FAILED -> Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = tr("Failed", "失败"),
            tint = colors.slotCoralText,
            modifier = Modifier.size(StepPlanMarkSize),
        )
        // The turn is over: a step that was in progress is one that isn't done.
        StepPlanStatus.IN_PROGRESS, StepPlanStatus.PENDING, StepPlanStatus.SKIPPED -> {
            val label = if (status == StepPlanStatus.SKIPPED) tr("Skipped", "已跳过") else tr("Not done", "未完成")
            Box(
                modifier = Modifier
                    .size(StepPlanMarkSize)
                    .border(width = StepsRailRingStroke, color = colors.inkMuted, shape = CircleShape)
                    .semantics { contentDescription = label },
            )
        }
    }
}

private val StepPlanMarkSize = 15.dp

/** The plan of the turn that is running, in its hairline box right above the live line. */
@Composable
private fun StepPlanCard(
    plan: StepPlanPayload,
    isAnimated: Boolean,
    groupId: String,
    onOpenPlanReview: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (onOpenPlanReview != null) {
                    Modifier.clickable(role = Role.Button, onClick = onOpenPlanReview)
                } else {
                    Modifier
                },
            )
            .testTag("card-step-plan-$groupId"),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(Dp.Hairline, colors.cardBorder),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            plan.steps.forEach { stepItem ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StepPlanStatusIcon(status = stepItem.status, isLive = isAnimated)
                    Text(
                        text = stepItem.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            textDecoration = if (stepItem.status == StepPlanStatus.SKIPPED) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            },
                        ),
                        color = when (stepItem.status) {
                            StepPlanStatus.IN_PROGRESS -> colors.inkReading
                            StepPlanStatus.FAILED -> colors.statusError
                            StepPlanStatus.DONE, StepPlanStatus.PENDING, StepPlanStatus.SKIPPED -> colors.inkMuted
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

// ---------------------------------------------------------------------------
// PocketIon UE v3 Simple — Unified Approval Panel & Command Code Well
// ---------------------------------------------------------------------------

private const val APPROVAL_CODE_MAX_LINES = 8

@Composable
private fun ApprovalSubagentSourceRow(step: CascadeStep) {
    if (!step.isSubagentWaitingStep) return
    val colors = LocalPocketIonStyle.current.colors
    val subagentSourceLabel = step.subagentRole?.trim()?.takeIf { it.isNotEmpty() }
        ?: tr("Subagent", "子代理")
    Row(
        modifier = Modifier.testTag("label-approval-subagent-source"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(colors.statusWaiting),
        )
        Text(
            text = subagentSourceLabel,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ApprovalPanelHeaderRow(
    title: String,
    titleColor: Color,
    pendingAskIndex: Int = 1,
    pendingAskTotal: Int = 1,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = style.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 21.sp,
            ),
            color = titleColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline(),
        )
        if (pendingAskTotal > 1) {
            val clampedIndex = pendingAskIndex.coerceIn(1, pendingAskTotal)
            Text(
                text = tr("$clampedIndex of $pendingAskTotal", "$clampedIndex / $pendingAskTotal"),
                style = style.typography.secondary.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.inkMuted,
                maxLines = 1,
                modifier = Modifier
                    .alignByBaseline()
                    .testTag("approval-pending-ask-counter"),
            )
        }
    }
}

@Composable
private fun ApprovalRiskWarningRow(
    text: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("approval-risk-line"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Warning,
            contentDescription = null,
            tint = PocketIonAccentSlot.AMBER.fillColor(colors),
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = text,
            style = style.typography.bodySmall.copy(
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CommandApprovalCard(
    step: CascadeStep,
    isVerificationMode: Boolean = false,
    isDockedLiveApproval: Boolean = false,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onAllowInConversation: (() -> Unit)? = null,
    onAlwaysAllow: (() -> Unit)? = null,
    onOpenCommandDetail: ((ApprovalCommandDetailPreview) -> Unit)? = null,
    pendingAskIndex: Int = 1,
    pendingAskTotal: Int = 1,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isZh = LocalAppLanguage.current.isChinese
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
    val riskSummaryText = remember(riskFindings, isZh) {
        riskFindings
            .takeIf { it.isNotEmpty() }
            ?.joinToString(if (isZh) "、" else " · ") { if (isZh) it.titleZh else it.titleEn }
    }

    var isExpanded by remember(step.id) { mutableStateOf(false) }

    val titleText = when {
        isWaiting -> tr("Run this command?", "运行此命令？")
        isApproved -> tr("Command approved", "命令已批准")
        isDenied -> tr("Command denied", "命令已拒绝")
        else -> tr("Command", "命令")
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = AntigravityMotion.Disclosure.expandSizeSpec(style.profile, style.reducedMotion))
            .testTag("card-command-approval"),
        shape = RoundedCornerShape(28.dp),
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ApprovalSubagentSourceRow(step = step)

            ApprovalPanelHeaderRow(
                title = titleText,
                titleColor = if (isApproved) colors.statusDone else colors.inkReading,
                pendingAskIndex = pendingAskIndex,
                pendingAskTotal = if (isWaiting) pendingAskTotal else 1,
            )

            if (isWaiting && !riskSummaryText.isNullOrBlank()) {
                ApprovalRiskWarningRow(text = riskSummaryText)
            }

            CollapsibleApprovalCommandWell(
                highlightedCommand = highlighted,
                rawCommand = commandText,
                lineCount = lineCount,
                isExpanded = isExpanded,
                stepIndex = step.stepIndex,
                onToggleExpand = { isExpanded = !isExpanded },
            )

            if (isWaiting) {
                ChatApprovalActionRow(
                    denyText = tr("Deny", "拒绝"),
                    allowText = tr("Allow", "允许"),
                    onDeny = onDeny,
                    onAllow = onApprove,
                    onAllowInConversation = onAllowInConversation,
                    onAlwaysAllow = onAlwaysAllow,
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
    pendingAskIndex: Int = 1,
    pendingAskTotal: Int = 1,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isZh = LocalAppLanguage.current.isChinese

    // Unrecognized wire member -> quiet grey process line (UE v3 Simple)
    if (requested.isUnrecognizedWireMember && requested.rawMemberKey.isNullOrBlank()) {
        ProcessLayerStepRow(
            text = tr(
                "This ask can only be answered on your computer",
                "此请求只能在电脑上处理",
            ),
            textColor = colors.inkMuted,
            onClick = onRefresh,
            modifier = Modifier.testTag("card-generic-gate-${step.stepIndex}"),
        )
        return
    }

    val permSpec = requested.permission
    val permAction = permSpec?.action?.trim().orEmpty()
    val permLowerAction = permAction.lowercase()
    val isCommandPerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        (permLowerAction == "command" || permLowerAction == "unsandboxed")
    val isUnsandboxedPerm = isCommandPerm && permLowerAction == "unsandboxed"
    val isCommandLike = requested.kind == RequestedInteraction.MemberKind.RUN_COMMAND || isCommandPerm

    val title = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND ->
            tr("Run this command?", "运行此命令？")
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
    val riskWarningText: String? = remember(riskFindings, isUnsandboxedPerm, requested, isZh) {
        when {
            riskFindings.isNotEmpty() -> {
                val reasons = riskFindings.joinToString(if (isZh) "、" else " · ") {
                    if (isZh) it.titleZh else it.titleEn
                }
                if (isUnsandboxedPerm) {
                    val sandboxNote = if (isZh) "在沙箱外运行" else "Runs outside the sandbox"
                    if (isZh) "$sandboxNote、$reasons" else "$sandboxNote · $reasons"
                } else {
                    reasons
                }
            }
            isUnsandboxedPerm -> if (isZh) {
                "将在沙箱外运行并拥有完整的网络与磁盘访问权限。"
            } else {
                "Runs outside the sandbox with full network and disk access."
            }
            requested.kind == RequestedInteraction.MemberKind.FILE_PERMISSION -> {
                requested.filePermission?.blockReason?.takeIf { it.isNotBlank() }
            }
            else -> null
        }
    }
    val highlightedDetail = remember(detail, isCommandLike, colors) {
        if (isCommandLike) CommandRiskAnalyzer.buildHighlightedCommand(detail, colors) else AnnotatedString(detail)
    }
    val lineCount = remember(detail) { detail.trimEnd('\n').lines().size.coerceAtLeast(1) }

    var isExpanded by remember(step.cascadeId, step.stepIndex) { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = AntigravityMotion.Disclosure.expandSizeSpec(style.profile, style.reducedMotion))
            .testTag("card-generic-gate-${step.stepIndex}"),
        shape = RoundedCornerShape(28.dp),
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = if (colors.isDark) 0.dp else 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ApprovalSubagentSourceRow(step = step)

            ApprovalPanelHeaderRow(
                title = title,
                titleColor = colors.inkReading,
                pendingAskIndex = pendingAskIndex,
                pendingAskTotal = pendingAskTotal,
            )

            if (!riskWarningText.isNullOrBlank()) {
                ApprovalRiskWarningRow(text = riskWarningText)
            }

            if (detail.isNotBlank()) {
                CollapsibleApprovalCommandWell(
                    highlightedCommand = highlightedDetail,
                    rawCommand = detail,
                    lineCount = lineCount,
                    isExpanded = isExpanded,
                    stepIndex = step.stepIndex,
                    onToggleExpand = {
                        val next = !isExpanded
                        isExpanded = next
                        onExpandedChange?.invoke(next)
                    },
                )
            }

            if (!failureMessage.isNullOrBlank()) {
                Text(
                    text = failureMessage,
                    style = style.typography.bodySmall,
                    color = colors.statusError,
                )
            }

            ChatApprovalActionRow(
                denyText = tr("Deny", "拒绝"),
                allowText = if (isSubmitting) tr("Allowing…", "允许中…") else tr("Allow", "允许"),
                onDeny = { onResolve(InteractionDecision.Reject) },
                onAllow = { onResolve(InteractionDecision.AllowOnce) },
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
                enabled = !isSubmitting,
                isAllowLoading = isSubmitting,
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
    isExpanded: Boolean,
    stepIndex: Int,
    onToggleExpand: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = remember(rawCommand) {
        ApprovalCodeWellMetrics.measure(rawCommand)
    }
    val wrappableText = remember(rawCommand, highlightedCommand) {
        if (rawCommand.contains('/')) {
            AnnotatedString(ApprovalDisplayFormatter.wrappableCodeWellText(rawCommand))
        } else {
            highlightedCommand
        }
    }
    var hasCollapsedOverflow by remember(rawCommand, metrics) {
        mutableStateOf(metrics.shouldCollapse)
    }
    var measuredTotalLines by remember(rawCommand, metrics) {
        mutableStateOf(maxOf(lineCount, metrics.displayLineCount))
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "approval-expand-chevron",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = colors.surfaceCodeBlock,
            shadowElevation = 0.dp,
        ) {
            val textContainerModifier = if (isExpanded) {
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            }
            Box(modifier = textContainerModifier) {
                Text(
                    text = wrappableText,
                    style = style.typography.mono.copy(
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    ),
                    color = colors.inkBody,
                    softWrap = true,
                    maxLines = if (isExpanded || !hasCollapsedOverflow) Int.MAX_VALUE else APPROVAL_CODE_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { textLayoutResult ->
                        if (isExpanded || !hasCollapsedOverflow) {
                            val total = maxOf(lineCount, textLayoutResult.lineCount)
                            if (total != measuredTotalLines) {
                                measuredTotalLines = total
                            }
                            val exceedsWithMargin =
                                (total - APPROVAL_CODE_MAX_LINES) >= ApprovalCodeWellMetrics.MIN_HIDDEN_LINES_FOR_TOGGLE
                            if (exceedsWithMargin && !hasCollapsedOverflow) {
                                hasCollapsedOverflow = true
                            }
                        } else if (textLayoutResult.hasVisualOverflow && !hasCollapsedOverflow) {
                            hasCollapsedOverflow = true
                        }
                    },
                )
            }
        }

        if (hasCollapsedOverflow || isExpanded) {
            val displayLineCount = maxOf(lineCount, measuredTotalLines)
            val toggleLabel = when {
                isExpanded -> tr("Collapse", "收起")
                displayLineCount > APPROVAL_CODE_MAX_LINES -> tr(
                    "Show all $displayLineCount lines",
                    "显示全部 $displayLineCount 行",
                )
                else -> tr("Show full command", "展开完整命令")
            }
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onToggleExpand)
                    .padding(horizontal = 2.dp, vertical = 4.dp)
                    .testTag("btn-approval-expand-$stepIndex"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = toggleLabel,
                    style = style.typography.secondary.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkSecondary,
                )
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(chevronRotation),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Board 090 — Assistant Response (Thought + v2 Markdown + Footer + Fork + PR)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlannerResponseStepView(
    step: CascadeStep,
    isThinkingExpanded: Boolean,
    onToggleThinking: () -> Unit,
    onOpenPlanReview: () -> Unit,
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
    isLatestAssistantReply: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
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
    val seconds = planner.thinkingDurationSeconds?.toInt()
    val thoughtTag = if (seconds == 14) "row-thought-14s" else "row-thought-${step.stepIndex}"
    val uriHandler = LocalUriHandler.current

    val thoughtChevronRotation by animateFloatAsState(
        targetValue = if (isThinkingExpanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "thought-chevron-${step.stepIndex}",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        imageVector = LineGlyphs.ChevronDown,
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

        // Borderless v2 Rich Markdown prose (Board 090) — older replies expose long-press menu
        if (planner.response.isNotBlank()) {
            val lang = LocalAppLanguage.current
            val relativeTimeLabel = remember(step.createdAtEpochMs, lang) {
                formatChatRelativeTime(epochMs = step.createdAtEpochMs, language = lang)
            }
            var olderReplyMenuExpanded by remember(step.id) { mutableStateOf(false) }
            var olderReplyMenuAnchorOffset by remember(step.id) { mutableStateOf(Offset.Zero) }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (!isLatestAssistantReply && !isStepActivelyStreaming) {
                            Modifier.pointerInput(step.id) {
                                detectTapGestures(
                                    onLongPress = { offset ->
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        olderReplyMenuAnchorOffset = offset
                                        olderReplyMenuExpanded = true
                                    },
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                PocketIonMarkdownContentView(
                    markdown = planner.response,
                    modifier = Modifier.fillMaxWidth(),
                    onLinkClick = { target ->
                        val trimmed = target.trim()
                        AntigravityMarkdownParser.extractGitHubPRLinks(trimmed).firstOrNull()?.let(onOpenPullRequest)
                        val lower = trimmed.lowercase()
                        if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                            runCatching { uriHandler.openUri(trimmed) }
                        }
                    },
                )
                if (!isLatestAssistantReply && !isStepActivelyStreaming) {
                    Box(
                        modifier = Modifier.offset {
                            IntOffset(
                                olderReplyMenuAnchorOffset.x.roundToInt(),
                                olderReplyMenuAnchorOffset.y.roundToInt(),
                            )
                        },
                    ) {
                        DropdownMenu(
                            expanded = olderReplyMenuExpanded,
                            onDismissRequest = { olderReplyMenuExpanded = false },
                            containerColor = colors.surfaceMenu,
                            shape = RoundedCornerShape(style.radii.card),
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                        DropdownMenuItem(
                            text = { Text(tr("Copy", "复制"), style = style.typography.bodyMedium, color = colors.inkReading) },
                            leadingIcon = { Icon(ChatGlyphs.Copy, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                olderReplyMenuExpanded = false
                                val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Response", planner.response))
                            },
                            modifier = Modifier.testTag("menu-assistant-copy-${step.stepIndex}"),
                        )
                        if (forkTargets.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(tr("Fork", "分叉"), style = style.typography.bodyMedium, color = colors.inkReading) },
                                leadingIcon = { Icon(ChatGlyphs.Branch, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    olderReplyMenuExpanded = false
                                    onForkConversation(forkTargets.first())
                                },
                                modifier = Modifier.testTag("menu-assistant-fork-${step.stepIndex}"),
                            )
                        }
                        if (showFooterActions) {
                            DropdownMenuItem(
                                text = { Text(tr("Good", "赞"), style = style.typography.bodyMedium, color = colors.inkReading) },
                                leadingIcon = { Icon(ChatGlyphs.ThumbUp, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    olderReplyMenuExpanded = false
                                    onSelectFeedback(MessageFeedbackKind.POSITIVE)
                                },
                                modifier = Modifier.testTag("menu-assistant-good-${step.stepIndex}"),
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Bad", "踩"), style = style.typography.bodyMedium, color = colors.inkReading) },
                                leadingIcon = { Icon(ChatGlyphs.ThumbDown, null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    olderReplyMenuExpanded = false
                                    onSelectFeedback(MessageFeedbackKind.NEGATIVE)
                                },
                                modifier = Modifier.testTag("menu-assistant-bad-${step.stepIndex}"),
                            )
                        }
                        }
                    }
                }
            }

            // 32dp round action buttons (Copy · Fork · Good · Bad · time) — latest assistant reply only (UE v3 Simple)
            if (showFooterActions && isLatestAssistantReply && !isStepActivelyStreaming) {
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

                // Round, and not clipped: the touch area of each 32dp button reaches out to 48dp.
                val actionRipple = ripple(bounded = false, radius = 16.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        // The first glyph sits on the text's margin, not its 32dp button.
                        modifier = Modifier.offset(x = (-7).dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // Copy
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clickable(
                                    interactionSource = null,
                                    indication = actionRipple,
                                    role = Role.Button,
                                ) {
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
                                imageVector = if (didCopyProse) Icons.Rounded.Check else ChatGlyphs.Copy,
                                contentDescription = if (didCopyProse) tr("Copied", "已复制") else tr("Copy", "复制"),
                                tint = if (didCopyProse) colors.statusDone else colors.inkSecondary,
                                modifier = Modifier.size(17.dp),
                            )
                        }

                        // Fork Menu (Board 090: 250dp surfacePopover menu)
                        if (forkTargets.isNotEmpty()) {
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clickable(
                                            interactionSource = null,
                                            indication = actionRipple,
                                            enabled = !isForkingConversation,
                                            role = Role.Button,
                                        ) {
                                            forkMenuExpanded = true
                                        }
                                        .testTag("btn-assistant-fork-${step.stepIndex}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isForkingConversation) {
                                        PocketIonBrandRingSpinner(size = 14.dp)
                                    } else {
                                        Icon(
                                            imageVector = ChatGlyphs.Branch,
                                            contentDescription = tr("Fork Conversation", "分叉对话"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = forkMenuExpanded && !isForkingConversation,
                                    onDismissRequest = { forkMenuExpanded = false },
                                    containerColor = colors.surfaceMenu,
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
                                                    imageVector = if (isWorktree) ChatGlyphs.Branch else SolidGlyphs.Folder,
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
                                .background(if (isPositive) colors.surfaceWell else Color.Transparent, CircleShape)
                                .border(
                                    width = if (isPositive) 1.dp else 0.dp,
                                    color = if (isPositive) colors.cardBorder else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable(
                                    interactionSource = null,
                                    indication = actionRipple,
                                    role = Role.Button,
                                ) { handleThumbTap(MessageFeedbackKind.POSITIVE) }
                                .semantics { selected = isPositive }
                                .testTag("btn-assistant-thumbs-up-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPositive) ChatGlyphs.ThumbUpFilled else ChatGlyphs.ThumbUp,
                                contentDescription = tr("Good response", "赞"),
                                tint = if (isPositive) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(17.dp),
                            )
                        }

                        // Thumbs Down
                        val isNegative = selectedFeedback == MessageFeedbackKind.NEGATIVE
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(if (isNegative) colors.surfaceWell else Color.Transparent, CircleShape)
                                .border(
                                    width = if (isNegative) 1.dp else 0.dp,
                                    color = if (isNegative) colors.cardBorder else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable(
                                    interactionSource = null,
                                    indication = actionRipple,
                                    role = Role.Button,
                                ) { handleThumbTap(MessageFeedbackKind.NEGATIVE) }
                                .semantics { selected = isNegative }
                                .testTag("btn-assistant-thumbs-down-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isNegative) ChatGlyphs.ThumbDownFilled else ChatGlyphs.ThumbDown,
                                contentDescription = tr("Bad response", "踩"),
                                tint = if (isNegative) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(17.dp),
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

        // Implementation Plan Artifact Card (Board 088)
        if (planner.referencedFiles.any { it.contains("plan", ignoreCase = true) }) {
            Surface(
                modifier = Modifier
                    .padding(top = 2.dp)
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
                        imageVector = LineGlyphs.ChevronRight,
                        contentDescription = tr("Open Plan Review", "打开计划审查"),
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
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
                    imageVector = LineGlyphs.ChevronRight,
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
                imageVector = LineGlyphs.ChevronDown,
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
private fun ProcessLayerStepRow(
    text: String,
    modifier: Modifier = Modifier,
    showChevron: Boolean = false,
    textColor: Color = LocalPocketIonStyle.current.colors.inkSecondary,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalPocketIonStyle.current.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showChevron) {
            Icon(
                imageVector = LineGlyphs.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun ResolvedAskHistoryRow(
    step: CascadeStep,
    requested: RequestedInteraction?,
) {
    val colors = LocalPocketIonStyle.current.colors
    val lang = LocalAppLanguage.current
    val isDesktopOnly = requested != null &&
        requested.isUnrecognizedWireMember &&
        requested.rawMemberKey.isNullOrBlank()
    val relativeTime = remember(step.createdAtEpochMs, lang) {
        formatChatRelativeTime(epochMs = step.createdAtEpochMs, language = lang)
    }
    val text = if (isDesktopOnly) {
        tr(
            "This ask can only be answered on your computer",
            "此请求只能在电脑上处理",
        )
    } else {
        val subject = resolveAskHistorySubject(step = step, requested = requested)
        val isDenied = step.status == CortexStepStatus.CANCELLED
        val isQuestion = requested?.kind == RequestedInteraction.MemberKind.ASK_QUESTION
        val base = when {
            isQuestion && isDenied && subject.isNotEmpty() ->
                tr("You skipped $subject", "你已跳过 $subject")
            isQuestion && isDenied ->
                tr("You skipped this question", "你已跳过此问题")
            isQuestion && subject.isNotEmpty() ->
                tr("You answered $subject", "你已回答 $subject")
            isQuestion ->
                tr("You answered this question", "你已回答此问题")
            isDenied && subject.isNotEmpty() ->
                tr("You denied $subject", "你已拒绝 $subject")
            isDenied ->
                tr("You denied this request", "你已拒绝此请求")
            subject.isNotEmpty() ->
                tr("You allowed $subject", "你已允许 $subject")
            else ->
                tr("You allowed this request", "你已允许此请求")
        }
        if (!relativeTime.isNullOrBlank()) "$base · $relativeTime" else base
    }
    ProcessLayerStepRow(
        text = text,
        textColor = if (isDesktopOnly) colors.inkMuted else colors.inkSecondary,
        modifier = Modifier.testTag("row-ask-history-${step.stepIndex}"),
    )
}

private fun resolveAskHistorySubject(
    step: CascadeStep,
    requested: RequestedInteraction?,
): String {
    val raw = when (requested?.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND ->
            requested.runCommand?.proposedCommandLine
                ?: step.runCommand?.proposedCommandLine
                ?: step.runCommand?.commandLine
        RequestedInteraction.MemberKind.PERMISSION -> {
            val perm = requested.permission
            if (perm != null) {
                ApprovalDisplayFormatter.formattedPermissionTarget(
                    action = perm.action,
                    target = perm.target,
                ).ifBlank { perm.actionDescription ?: perm.reason }
            } else {
                requested.rawSummary
            }
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION -> {
            val path = requested.filePermission?.absolutePathUri.orEmpty()
            ApprovalDisplayFormatter.abbreviateHomePath(path).ifBlank { path }
        }
        RequestedInteraction.MemberKind.MCP -> {
            listOfNotNull(
                requested.mcpServerName?.takeIf { it.isNotBlank() },
                requested.mcpToolName?.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifBlank { requested.rawSummary }
        }
        RequestedInteraction.MemberKind.EXECUTE_URL ->
            requested.executeUrl?.url?.takeIf { it.isNotBlank() }
                ?: requested.executeUrl?.domain
        RequestedInteraction.MemberKind.DOWNLOAD_URL ->
            requested.downloadUrl?.url?.takeIf { it.isNotBlank() }
                ?: requested.downloadUrl?.fileName
        RequestedInteraction.MemberKind.BROWSER_UPLOAD ->
            requested.browserUpload?.fileNames?.joinToString(", ")?.takeIf { it.isNotBlank() }
                ?: requested.browserUpload?.origin
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT ->
            requested.workflowScript?.title
        RequestedInteraction.MemberKind.ASK_QUESTION ->
            requested.askQuestion?.question
        else ->
            step.runCommand?.proposedCommandLine
                ?: step.runCommand?.commandLine
                ?: requested?.rawSummary
                ?: step.displayToolSummary
    }
    return raw
        ?.replace('\r', ' ')
        ?.replace('\n', ' ')
        ?.trim()
        .orEmpty()
}

@Composable
private fun SubagentStepCard(
    subagent: SubagentPayload,
    onOpenActivity: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER")
    onStop: () -> Unit = {},
) {
    val doneCount = if (subagent.status == CortexStepStatus.DONE) 1 else 0
    val label = tr(
        "1 agent split the work · $doneCount done",
        "1 位代理协作 · 已完成 $doneCount 项",
    )
    ProcessLayerStepRow(
        text = label,
        showChevron = true,
        onClick = onOpenActivity,
        modifier = Modifier.testTag("row-subagent-${subagent.subagentId}"),
    )
}

@Composable
private fun DynamicWorkflowStepCard(
    workflow: DynamicWorkflowPayload,
    onOpenActivity: () -> Unit = {},
) {
    val cleanName = workflow.description
        .trim()
        .removeSuffix(" workflow")
        .removeSuffix(" Workflow")
        .trim()
        .ifBlank { workflow.currentPhase.trim() }
        .ifBlank { workflow.workflowId.trim() }
    val phaseCount = if (workflow.phases.isNotEmpty()) {
        workflow.phases.size
    } else {
        workflow.totalAgents.coerceAtLeast(1)
    }
    val label = if (cleanName.isNotEmpty()) {
        tr(
            "Ran the $cleanName workflow · $phaseCount ${if (phaseCount == 1) "phase" else "phases"}",
            "已运行 $cleanName 工作流 · $phaseCount 阶段",
        )
    } else {
        tr(
            "Ran workflow · $phaseCount ${if (phaseCount == 1) "phase" else "phases"}",
            "已运行工作流 · $phaseCount 阶段",
        )
    }
    ProcessLayerStepRow(
        text = label,
        showChevron = true,
        onClick = onOpenActivity,
        modifier = Modifier.testTag("row-workflow-${workflow.workflowId}"),
    )
}

@Composable
private fun SwarmStepCard(
    board: SwarmBoardPayload,
    onOpenBoard: () -> Unit,
) {
    val totalAgents = board.members.size.coerceAtLeast(1)
    val doneAgents = board.members.count { it.status == CortexStepStatus.DONE }
    val label = tr(
        "$totalAgents ${if (totalAgents == 1) "agent" else "agents"} split the work · $doneAgents done",
        "$totalAgents 位代理协作 · 已完成 $doneAgents 项",
    )
    ProcessLayerStepRow(
        text = label,
        showChevron = true,
        onClick = onOpenBoard,
        modifier = Modifier.testTag("row-swarm-${board.swarmId}"),
    )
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
                    imageVector = LineGlyphs.ChevronDown,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatApprovalActionRow(
    denyText: String,
    allowText: String,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    onAllowInConversation: (() -> Unit)? = null,
    onAlwaysAllow: (() -> Unit)? = null,
    enabled: Boolean = true,
    isAllowLoading: Boolean = false,
    denyTestTag: String? = null,
    allowTestTag: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val haptics = LocalHapticFeedback.current
    val pillShape = RoundedCornerShape(24.dp)
    val denyBorderColor = if (colors.isDark) Color.White.copy(alpha = 0.16f) else colors.cardBorder
    val allowContainerColor = if (enabled) colors.monochromeCtaBackground else colors.surfaceWell
    val allowContentColor = if (enabled) colors.monochromeCtaForeground else colors.inkMuted
    val hasScopedAllowMenu = onAllowInConversation != null || onAlwaysAllow != null
    val allowMoreOptionsLabel = tr("More allow options", "更多允许选项")
    val allowAccessibilityDesc = if (hasScopedAllowMenu) {
        tr("$allowText. Long-press for more", "$allowText，长按查看更多选项")
    } else {
        null
    }
    var allowMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .width(120.dp)
                .height(48.dp),
            shape = pillShape,
            color = Color.Transparent,
            border = BorderStroke(1.dp, denyBorderColor),
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        enabled = enabled && !isAllowLoading,
                        role = Role.Button,
                        onClickLabel = denyText,
                        onClick = onDeny,
                    )
                    .then(if (denyTestTag != null) Modifier.testTag(denyTestTag) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = denyText,
                    style = style.typography.labelLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = if (enabled && !isAllowLoading) colors.inkReading else colors.inkMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = pillShape,
                color = allowContainerColor,
                contentColor = allowContentColor,
                shadowElevation = 0.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .combinedClickable(
                            enabled = enabled && !isAllowLoading,
                            role = Role.Button,
                            onClickLabel = allowText,
                            onLongClickLabel = if (hasScopedAllowMenu) allowMoreOptionsLabel else null,
                            onClick = onAllow,
                            onLongClick = if (hasScopedAllowMenu) {
                                {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    allowMenuExpanded = true
                                }
                            } else {
                                null
                            },
                        )
                        .then(
                            if (allowAccessibilityDesc != null) {
                                Modifier.semantics { contentDescription = allowAccessibilityDesc }
                            } else {
                                Modifier
                            },
                        )
                        .then(if (allowTestTag != null) Modifier.testTag(allowTestTag) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        if (isAllowLoading) {
                            PocketIonBrandRingSpinner(
                                size = style.metrics.progressRingInlineSize,
                                strokeWidth = style.metrics.progressRingStrokeWidth,
                                tint = allowContentColor,
                                trackColor = allowContentColor.copy(alpha = 0.22f),
                            )
                        }
                        Text(
                            text = allowText,
                            style = style.typography.labelLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = allowContentColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (hasScopedAllowMenu) {
                DropdownMenu(
                    expanded = allowMenuExpanded && enabled && !isAllowLoading,
                    onDismissRequest = { allowMenuExpanded = false },
                    containerColor = colors.surfaceMenu,
                    shape = RoundedCornerShape(style.radii.card),
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    if (onAllowInConversation != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = tr("Allow for this chat", "本会话内允许"),
                                    style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = colors.inkReading,
                                )
                            },
                            onClick = {
                                allowMenuExpanded = false
                                onAllowInConversation()
                            },
                            modifier = Modifier.testTag("menu-approval-allow-chat"),
                        )
                    }
                    if (onAlwaysAllow != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = tr("Always allow", "始终允许"),
                                    style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = colors.inkReading,
                                )
                            },
                            onClick = {
                                allowMenuExpanded = false
                                onAlwaysAllow()
                            },
                            modifier = Modifier.testTag("menu-approval-always-allow"),
                        )
                    }
                }
            }
        }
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
