package dev.antigravity.android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonStyleConfig
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.OutboxRetryStatus
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationMentions
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.StepDisplayPathFormatter
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.TurnChangesAnchor
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.availableForkTargets
import dev.antigravity.shared.model.canForkAssistantStep
import dev.antigravity.shared.model.finalReplyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

internal fun chatTimelineRowContentType(row: CascadeTimelineRow): Any = when (row) {
    is CascadeTimelineRow.ToolGroup -> "tool_group"
    is CascadeTimelineRow.EvidenceGroupHeader -> "evidence_group_header"
    is CascadeTimelineRow.EvidenceStepRow -> when {
        row.step.codeAction != null -> "evidence_row_code"
        row.step.viewFile != null -> "evidence_row_file"
        row.step.search != null -> "evidence_row_search"
        row.step.runCommand != null -> "evidence_row_cmd"
        else -> "evidence_row_generic"
    }
    is CascadeTimelineRow.EvidenceNoteRow -> "evidence_note"
    is CascadeTimelineRow.EvidenceWorkRow -> "evidence_work"
    is CascadeTimelineRow.EvidenceShowMoreRow -> "evidence_show_more"
    is CascadeTimelineRow.EvidenceLiveStatusRow -> "evidence_live_status"
    is CascadeTimelineRow.EvidenceWaitingRow -> "evidence_waiting"
    is CascadeTimelineRow.SingleStep -> {
        val resp = row.step.plannerResponse?.response
        if (resp != null && (
                resp.contains("<agent-embed") ||
                    resp.contains("```mermaid") ||
                    resp.contains("~~~mermaid")
                )
        ) {
            "${row.step.type}_rich_embed"
        } else {
            row.step.type
        }
    }
}

@Composable
internal fun ChatTimelineRowItem(
    row: CascadeTimelineRow,
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    displayItems: List<CascadeDisplayItem>,
    expandedEvidenceGroupIds: Set<String>,
    expandedThinkingStepIds: Set<String>,
    lastFailedSend: FailedSendRequest?,
    retryingOutboxStatus: OutboxRetryStatus?,
    stepFeedbackByStepId: Map<String, MessageFeedbackKind>,
    pendingOptimisticStepIndices: Set<Int>,
    isForkingConversation: Boolean,
    trailingTurnTerminalOutcome: CascadeDisplayItem.EvidenceGroupOutcome,
    isCascadeStreaming: Boolean,
    isCascadeStreamingForDisplay: Boolean,
    activeTurnStartedAtEpochMs: Long?,
    runCommandStepsByIndex: Map<Int, CascadeStep>,
    terminalExpansionOverrides: SnapshotStateMap<String, Boolean>,
    noteStyle: PocketIonStyleConfig,
    openLinkInText: (String) -> Unit,
    lastUserStepIndex: Int?,
    latestConversationalStepIndex: Int,
    assistantFooterEligibleStepIds: Set<String>,
    pendingSteerBadgeStepIds: Set<String>,
    latestAssistantReplyStepId: String?,
    terminalErrorStepIndex: Int?,
    supersededWaitingStepIds: Set<String>,
    rowTopGaps: Map<String, Int>,
    tailActionsRowId: String?,
    automations: List<AutomationItem>,
    automationsComputer: String?,
    activeComputerId: String?,
    firstKnownStepIndex: Int?,
    resolvedIsCloud: Boolean,
    isCloudRelay: Boolean,
    isForkUnsupported: Boolean,
    canReplayQueuedNow: Boolean,
    hostNameInSentences: String,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    longTextLineLimit: Int,
    draftState: ChatDraftInputState,
    dialogState: ChatDialogUiState,
    scope: CoroutineScope,
    onUnpinBottomFollow: () -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenDiffReview: () -> Unit = {},
    onOpenOverview: () -> Unit = {},
    onOpenArtifact: (dev.antigravity.shared.model.ArtifactSnapshot) -> Unit = {},
    onOpenFileDiff: (String, Int?) -> Unit,
    onOpenSwarmBoard: () -> Unit,
    onOpenActivityCenter: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenAutomation: (AutomationItem) -> Unit,
    onEditAutomation: (AutomationItem) -> Unit,
    onRetryLoadSteps: () -> Unit,
    onBack: () -> Unit,
    onEditFailedSend: () -> Unit,
    onFork: (Int, ForkConversationTarget) -> Unit,
    onDispatchWaitingDecision: (CascadeStep, InteractionDecision) -> Unit,
    renderAssistantProse: Boolean = true,
    overrideTopGapDp: Int? = null,
    turnDeliverablesSlot: dev.antigravity.shared.model.TurnDeliverablesSlot? = null,
    turnChangesAnchor: dev.antigravity.shared.model.TurnChangesAnchor? = null,
    isTimelineScrolling: Boolean = false,
) {
    when (row) {
        is CascadeTimelineRow.EvidenceGroupHeader -> {
            val group = row.group
            val resolvedOutcome = when {
                group.outcome != CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED -> group.outcome
                row.isTrailingItem -> trailingTurnTerminalOutcome
                else -> CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED
            }
            val isGroupStreaming = isCascadeStreamingForDisplay ||
                (coordinator.isVerificationMode && group.isRunningWork)
            val isOpen = group.id in expandedEvidenceGroupIds
            val needsTurnFocus = row.isTrailingItem && isGroupStreaming &&
                group.currentStep == null && group.latestFocus == null
            val shownGroup = remember(group, needsTurnFocus, displayItems) {
                val turnFocus = if (needsTurnFocus) {
                    CascadeDisplayItem.activeTurnLatestFocus(displayItems)
                } else {
                    null
                }
                if (turnFocus == null) group else group.copy(latestFocus = turnFocus)
            }
            EvidenceGroupHeaderRow(
                item = shownGroup,
                expanded = row.isExpanded,
                isOpen = isOpen || row.isExpanded,
                isTrailingItem = row.isTrailingItem,
                isSessionStreaming = isGroupStreaming,
                isVerificationMode = coordinator.isPictureMode,
                resolvedOutcome = resolvedOutcome,
                workspacePath = activeSummary?.workspaceUri,
                onToggle = {
                    if (!row.isExpanded && !isOpen) {
                        onUnpinBottomFollow()
                    }
                    coordinator.chatStore.toggleEvidenceGroupExpanded(group.id)
                },
                onOpenPlanReview = onOpenPlanReview,
                turnStartedAtEpochMs = if (row.isTrailingItem) activeTurnStartedAtEpochMs else null,
            )
        }

        is CascadeTimelineRow.ToolGroup -> {
            StepsRailToolGroupRow(
                row = row,
                animated = !coordinator.isPictureMode,
                onToggle = {
                    coordinator.chatStore.toggleEvidenceGroupExpanded(row.id)
                },
            )
        }

        is CascadeTimelineRow.EvidenceStepRow -> {
            val stepCmd = row.step.runCommand
            val isCmdExpanded = if (stepCmd != null) {
                terminalExpansionOverrides[row.step.id] ?: false
            } else {
                false
            }
            EvidenceStepVirtualizedRow(
                step = row.step,
                groupId = row.groupId,
                outputSource = StepDisplayPathFormatter.outputSource(row.step, runCommandStepsByIndex),
                position = row.position,
                isLiveTail = row.isLiveTail,
                turnStartedAtEpochMs = null,
                animated = !coordinator.isPictureMode,
                onOpenFileDiff = onOpenFileDiff,
                onOpenPlanReview = onOpenPlanReview,
                onOpenArtifactPreview = { uri -> dialogState.inspectedArtifactUri = uri },
                isTerminalExpanded = isCmdExpanded,
                onToggleTerminalExpanded = {
                    terminalExpansionOverrides[row.step.id] = !isCmdExpanded
                },
                onOpenFullScreenCommand = { preview ->
                    dialogState.fullScreenCommandOutputPreview = preview
                },
                onOpenToolDetails = { dialogState.toolDetailsStep = it },
                hostLabel = hostNameInSentences,
                workspacePath = activeSummary?.workspaceUri,
            )
        }

        is CascadeTimelineRow.EvidenceNoteRow -> {
            EvidenceNoteSegmentRow(
                step = row.step,
                noteStyle = noteStyle,
                onLinkClick = openLinkInText,
            )
        }

        is CascadeTimelineRow.EvidenceWorkRow -> {
            EvidenceWorkSegmentRow(
                row = row,
                onToggle = {
                    if (!row.expanded) {
                        onUnpinBottomFollow()
                    }
                    coordinator.chatStore.toggleEvidenceGroupExpanded(row.key)
                },
            )
        }

        is CascadeTimelineRow.EvidenceShowMoreRow -> {
            EvidenceShowMoreVirtualizedRow(
                groupId = row.groupId,
                remainingCount = row.remainingCount,
                position = row.position,
                onShowMore = {
                    coordinator.chatStore.revealEarlierEvidenceSteps(row.groupId)
                },
            )
        }

        is CascadeTimelineRow.EvidenceLiveStatusRow -> {
            StepsRailLiveStatusRow(
                groupId = row.groupId,
                label = row.label,
                position = row.position,
                turnStartedAtEpochMs = activeTurnStartedAtEpochMs,
                animated = !coordinator.isPictureMode,
            )
        }

        is CascadeTimelineRow.EvidenceWaitingRow -> {
            StepsRailWaitingRow(
                step = row.step,
                position = row.position,
            )
        }

        is CascadeTimelineRow.SingleStep -> {
            ChatSingleStepTimelineRow(
                row = row,
                coordinator = coordinator,
                activeCascadeId = activeCascadeId,
                activeSummary = activeSummary,
                isThinkingExpanded = row.step.id in expandedThinkingStepIds,
                selectedFeedback = stepFeedbackByStepId[row.step.id],
                isPendingOptimistic = row.step.stepIndex in pendingOptimisticStepIndices,
                lastFailedSend = lastFailedSend,
                retryingOutboxStatus = retryingOutboxStatus,
                isForkingConversation = isForkingConversation,
                isCascadeStreaming = isCascadeStreaming,
                lastUserStepIndex = lastUserStepIndex,
                latestConversationalStepIndex = latestConversationalStepIndex,
                showFooterActions = !coordinator.isVerificationMode && row.step.id in assistantFooterEligibleStepIds,
                showsPendingSteerBadge = row.step.id in pendingSteerBadgeStepIds,
                isLatestAssistantReply = row.step.id == latestAssistantReplyStepId,
                terminalErrorStepIndex = terminalErrorStepIndex,
                isSupersededWaiting = row.step.id in supersededWaitingStepIds,
                topGapDp = overrideTopGapDp ?: (rowTopGaps[row.id] ?: 0),
                isTailActionsRow = row.id == tailActionsRowId,
                renderAssistantProse = renderAssistantProse,
                automations = automations,
                automationsComputer = automationsComputer,
                activeComputerId = activeComputerId,
                firstKnownStepIndex = firstKnownStepIndex,
                resolvedIsCloud = resolvedIsCloud,
                isCloudRelay = isCloudRelay,
                isForkUnsupported = isForkUnsupported,
                canReplayQueuedNow = canReplayQueuedNow,
                hostNameInSentences = hostNameInSentences,
                effectiveModelId = effectiveModelId,
                effectiveEffort = effectiveEffort,
                activePermissionPreset = activePermissionPreset,
                longTextLineLimit = longTextLineLimit,
                terminalExpansionOverrides = terminalExpansionOverrides,
                draftState = draftState,
                dialogState = dialogState,
                scope = scope,
                onPinAndScrollForSend = onPinAndScrollForSend,
                onOpenPlanReview = onOpenPlanReview,
                onOpenDiffReview = onOpenDiffReview,
                onOpenOverview = onOpenOverview,
                onOpenArtifact = onOpenArtifact,
                onOpenFileDiff = onOpenFileDiff,
                onOpenSwarmBoard = onOpenSwarmBoard,
                onOpenActivityCenter = onOpenActivityCenter,
                onOpenConversation = onOpenConversation,
                onOpenAutomation = onOpenAutomation,
                onEditAutomation = onEditAutomation,
                onRetryLoadSteps = onRetryLoadSteps,
                onBack = onBack,
                onEditFailedSend = onEditFailedSend,
                onFork = onFork,
                onDispatchWaitingDecision = onDispatchWaitingDecision,
                openLinkInText = openLinkInText,
                turnDeliverablesSlot = turnDeliverablesSlot,
                turnChangesAnchor = turnChangesAnchor,
                isTimelineScrolling = isTimelineScrolling,
            )
        }
    }
}

@Composable
private fun ChatSingleStepTimelineRow(
    row: CascadeTimelineRow.SingleStep,
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    isThinkingExpanded: Boolean,
    selectedFeedback: MessageFeedbackKind?,
    isPendingOptimistic: Boolean,
    lastFailedSend: FailedSendRequest?,
    retryingOutboxStatus: OutboxRetryStatus?,
    isForkingConversation: Boolean,
    isCascadeStreaming: Boolean,
    lastUserStepIndex: Int?,
    latestConversationalStepIndex: Int,
    showFooterActions: Boolean,
    showsPendingSteerBadge: Boolean,
    isLatestAssistantReply: Boolean,
    terminalErrorStepIndex: Int?,
    isSupersededWaiting: Boolean,
    topGapDp: Int,
    isTailActionsRow: Boolean,
    renderAssistantProse: Boolean = true,
    automations: List<AutomationItem>,
    automationsComputer: String?,
    activeComputerId: String?,
    firstKnownStepIndex: Int?,
    resolvedIsCloud: Boolean,
    isCloudRelay: Boolean,
    isForkUnsupported: Boolean,
    canReplayQueuedNow: Boolean,
    hostNameInSentences: String,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    longTextLineLimit: Int,
    terminalExpansionOverrides: SnapshotStateMap<String, Boolean>,
    draftState: ChatDraftInputState,
    dialogState: ChatDialogUiState,
    scope: CoroutineScope,
    onPinAndScrollForSend: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenDiffReview: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenArtifact: (dev.antigravity.shared.model.ArtifactSnapshot) -> Unit,
    onOpenFileDiff: (String, Int?) -> Unit,
    onOpenSwarmBoard: () -> Unit,
    onOpenActivityCenter: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenAutomation: (AutomationItem) -> Unit,
    onEditAutomation: (AutomationItem) -> Unit,
    onRetryLoadSteps: () -> Unit,
    onBack: () -> Unit,
    onEditFailedSend: () -> Unit,
    onFork: (Int, ForkConversationTarget) -> Unit,
    onDispatchWaitingDecision: (CascadeStep, InteractionDecision) -> Unit,
    openLinkInText: (String) -> Unit,
    turnDeliverablesSlot: dev.antigravity.shared.model.TurnDeliverablesSlot?,
    turnChangesAnchor: TurnChangesAnchor?,
    isTimelineScrolling: Boolean,
) {
    val step = row.step
    val isTrailingItem = row.isTrailingItem
    val matchedFailedSend: FailedSendRequest? = if (step.type == CortexStepType.USER_INPUT) {
        if (lastFailedSend == null) {
            null
        } else if (step.stepIndex == lastFailedSend.stepIndex) {
            lastFailedSend
        } else {
            val trimmedFailed = lastFailedSend.message.trim()
            if (step.stepIndex == lastUserStepIndex &&
                trimmedFailed.isNotEmpty() &&
                step.userInput?.trim() == trimmedFailed
            ) {
                lastFailedSend
            } else {
                null
            }
        }
    } else {
        null
    }
    val stepRetryingStatus: OutboxRetryStatus? =
        if (step.type == CortexStepType.USER_INPUT && step.isQueuedInOutbox) retryingOutboxStatus else null
    val reply = step.finalReplyText
    val namedAutomations = remember(
        activeCascadeId, reply, automations, automationsComputer, activeComputerId, firstKnownStepIndex,
    ) {
        AndroidAutomationMentionsCache.newlyNamed(
            cascadeId = activeCascadeId,
            prose = reply.orEmpty(),
            stepIndex = step.stepIndex,
            automations = automations,
            originInstanceUuid = automationsComputer,
            activeInstanceUuid = activeComputerId,
            firstKnownStepIndex = firstKnownStepIndex,
            stepsProvider = { coordinator.chatState.value.activeSteps },
        )
    }
    Box(
        modifier = Modifier.padding(
            top = topGapDp.dp,
            bottom = if (isTailActionsRow) ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP.dp else 0.dp,
        ),
    ) {
        CascadeStepItemView(
            step = step,
            isThinkingExpanded = isThinkingExpanded,
            onToggleThinking = { coordinator.chatStore.toggleThinkingExpanded(step.id) },
            onOpenPlanReview = onOpenPlanReview,
            onOpenFileDiff = onOpenFileDiff,
            onOpenArtifactPreview = { uri -> dialogState.inspectedArtifactUri = uri },
            onOpenSwarmBoard = onOpenSwarmBoard,
            isTrailingItem = isTrailingItem,
            isSessionStreaming = isCascadeStreaming || coordinator.isVerificationMode,
            onApproveCommand = { onDispatchWaitingDecision(step, InteractionDecision.AllowOnce) },
            onDenyCommand = { onDispatchWaitingDecision(step, InteractionDecision.Reject) },
            onResolveInteraction = { decision -> onDispatchWaitingDecision(step, decision) },
            onRefreshStep = onRetryLoadSteps,
            onStopSubagent = { subagentId ->
                coordinator.stopBackgroundTask(activeCascadeId, backgroundTaskId = null, subagentId = subagentId)
            },
            isTerminalError = (step.isErrorMessageStep || step.showsStepError) &&
                terminalErrorStepIndex == step.stepIndex,
            canRetryError = !isCascadeStreaming &&
                (step.isErrorMessageStep || step.showsStepError) &&
                terminalErrorStepIndex == step.stepIndex,
            isVerificationMode = coordinator.isPictureMode,
            isSupersededWaiting = isSupersededWaiting,
            isDockedLiveApproval = !coordinator.isVerificationMode &&
                step.effectiveRequestedInteraction != null,
            onRetryErrorTurn = {
                onPinAndScrollForSend()
                val settingsSnapshot = coordinator.settingsStore.state.value
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    runCatching {
                        coordinator.retryErrorTurn(
                            cascadeId = activeCascadeId,
                            errorStepIndex = step.stepIndex,
                            workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                            modelId = effectiveModelId,
                            effort = effectiveEffort,
                            mode = settingsSnapshot.selectedMode,
                            agentPersona = settingsSnapshot.selectedAgentPersona,
                            isCloud = resolvedIsCloud,
                            cloudProjectId = activeSummary?.cloudProjectId,
                            permissionPreset = activePermissionPreset,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                        )
                    }
                }
            },
            isBackendOnline = canReplayQueuedNow,
            namedAutomations = namedAutomations,
            onTurnOnAutomation = { autoItem ->
                scope.launch {
                    val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                    val computer = autoItem.originInstanceUuid.orEmpty()
                    coordinator.workspaceStore.resumeAutomation(rpc, autoItem.id, computer)
                    coordinator.presentAutomationActionError(autoItem.id)
                }
            },
            onPauseAutomation = { autoItem ->
                scope.launch {
                    val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                    val computer = autoItem.originInstanceUuid.orEmpty()
                    coordinator.workspaceStore.pauseAutomation(rpc, autoItem.id, computer)
                    coordinator.presentAutomationActionError(autoItem.id)
                }
            },
            onRunAutomationNow = { autoItem ->
                scope.launch {
                    coordinator.runAutomationNow(
                        automationId = autoItem.id,
                        originInstanceUuid = autoItem.originInstanceUuid.orEmpty(),
                    )
                    coordinator.presentAutomationActionError(autoItem.id)
                }
            },
            onEditAutomation = onEditAutomation,
            onOpenAutomationRun = { autoItem ->
                val runCascadeId = autoItem.lastRunCascadeId
                if (runCascadeId.isNullOrBlank()) {
                    onOpenAutomation(autoItem)
                } else {
                    onOpenConversation(runCascadeId)
                }
            },
            onCancelAutomationRun = { autoItem ->
                val runCascadeId = autoItem.lastRunCascadeId
                scope.launch {
                    if (runCascadeId.isNullOrBlank()) {
                        val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                        val computer = autoItem.originInstanceUuid.orEmpty()
                        coordinator.workspaceStore.pauseAutomation(rpc, autoItem.id, computer)
                        coordinator.presentAutomationActionError(autoItem.id)
                    } else {
                        coordinator.stopConversation(runCascadeId, autoItem.originInstanceUuid)
                    }
                }
            },
            onFlushQueuedOutbox = {
                scope.launch {
                    try {
                        coordinator.replayPendingOutboxNow()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
            },
            onOpenPullRequest = { pr ->
                coordinator.markPullRequestOpenedExternally(pr)
            },
            onOpenExternalUrl = openLinkInText,
            resolvePullRequest = run {
                val livePrs = if (step.isStandaloneUrlArtifactCard) {
                    coordinator.orchestrationStore.state.collectAsStateWithLifecycle().value.resolvedPullRequests
                } else {
                    emptyMap()
                }
                { pr ->
                    val live = livePrs[pr.canonicalKey]
                    if (live != null && live.normalizedState != "UNKNOWN") live else pr
                }
            },
            onRequestPullRequestStatus = { pr ->
                if (!coordinator.isVerificationMode) {
                    scope.launch {
                        runCatching {
                            coordinator.resolveGitHubPullRequests(listOf(pr), forceRefresh = false)
                        }
                    }
                }
            },
            showFooterActions = showFooterActions,
            selectedFeedback = selectedFeedback,
            onSelectFeedback = { feedbackKind ->
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        coordinator.submitStepFeedback(
                            cascadeId = activeCascadeId,
                            stepIndex = step.stepIndex,
                            feedback = feedbackKind,
                            modelName = step.recordedModelId ?: effectiveModelId,
                            isCloudOverride = resolvedIsCloud,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
            },
            forkTargets = if (
                !coordinator.isVerificationMode &&
                !isForkUnsupported &&
                canForkAssistantStep(
                    step = step,
                    isCloudConversation = resolvedIsCloud,
                    isStepActivelyStreaming = isTrailingItem &&
                        isCascadeStreaming &&
                        (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING),
                )
            ) {
                availableForkTargets(
                    hasWorkspace = !activeSummary?.workspaceUri.isNullOrBlank(),
                )
            } else {
                emptyList()
            },
            isHistoricalFork = step.stepIndex < latestConversationalStepIndex,
            isForkingConversation = isForkingConversation,
            onForkConversation = { forkTarget -> onFork(step.stepIndex, forkTarget) },
            onQuoteReply = { text ->
                coordinator.workspaceStore.quoteReplyToComposer(
                    passage = text,
                    chipId = "quote-${java.util.UUID.randomUUID().toString().lowercase()}",
                )
            },
            isCloudConversation = resolvedIsCloud,
            isPendingOptimistic = isPendingOptimistic,
            showsPendingSteerBadge = showsPendingSteerBadge,
            onRevertToStep = { targetIndex ->
                dialogState.pendingRevertStepIndex = targetIndex
            },
            failedSend = matchedFailedSend,
            retryingStatus = stepRetryingStatus,
            onRetryFailedSend = {
                retryChatFailedSend(
                    coordinator = coordinator,
                    scope = scope,
                    activeCascadeId = activeCascadeId,
                    onPinAndScrollForSend = onPinAndScrollForSend,
                    onRetryLoadSteps = onRetryLoadSteps,
                )
            },
            onEditFailedSend = onEditFailedSend,
            onDismissFailedSend = {
                dismissChatFailedSend(
                    coordinator = coordinator,
                    scope = scope,
                    activeCascadeId = activeCascadeId,
                    clearErrorOnCatch = false,
                    onBack = onBack,
                )
            },
            isTerminalExpanded = step.runCommand?.let { terminalExpansionOverrides[step.id] ?: false },
            onToggleTerminalExpanded = step.runCommand?.let {
                {
                    val current = terminalExpansionOverrides[step.id] ?: false
                    terminalExpansionOverrides[step.id] = !current
                }
            },
            onOpenFullScreenCommand = { preview ->
                dialogState.fullScreenCommandOutputPreview = preview
            },
            onOpenToolDetails = { dialogState.toolDetailsStep = it },
            hostLabel = hostNameInSentences,
            isCloudRelay = isCloudRelay,
            workspacePath = activeSummary?.workspaceUri,
            onOpenActivity = onOpenActivityCenter,
            isLatestAssistantReply = isLatestAssistantReply,
            renderAssistantProse = renderAssistantProse,
            onOpenLink = openLinkInText,
            onEditUserMessage = { promptText ->
                val split = LongText.split(
                    promptText = promptText,
                    userInputItems = step.userInputItems,
                    columns = LongText.DEFAULT_COLUMNS,
                    limit = longTextLineLimit,
                )
                if (split.hasCards) {
                    val baseMs = System.currentTimeMillis()
                    split.cards.forEachIndexed { idx, card ->
                        coordinator.workspaceStore.addComposerChip(
                            ComposerAttachmentChip.pastedText(
                                id = "pasted-edit-$baseMs-$idx",
                                text = card.text,
                            ),
                        )
                    }
                }
                val restoredWords = if (split.hasCards) {
                    split.bubblePromptText.orEmpty().trim()
                } else {
                    promptText
                }
                val (restoredDraft, _) = ComposerDraft.fromMessage(
                    message = restoredWords,
                    known = coordinator.knownCommands(),
                )
                draftState.updateDraft(restoredDraft)
                coordinator.chatStore.setDraft(restoredDraft)
            },
            turnChangesSlot = if (turnDeliverablesSlot != null || turnChangesAnchor != null) {
                { hasFooterActionsBelow ->
                    TurnBottomCardsSlot(
                        coordinator = coordinator,
                        step = step,
                        deliverablesSlot = turnDeliverablesSlot,
                        changesAnchor = turnChangesAnchor,
                        projectRoot = activeSummary?.workspaceUri,
                        computerName = hostNameInSentences,
                        isTimelineScrolling = isTimelineScrolling,
                        hasFooterActionsBelow = hasFooterActionsBelow,
                        onOpenDiffReview = onOpenDiffReview,
                        onOpenPlanReview = onOpenPlanReview,
                        onOpenOverview = onOpenOverview,
                        onOpenArtifact = onOpenArtifact,
                        onOpenLink = openLinkInText,
                    )
                }
            } else {
                null
            },
        )
    }
}

@Composable
internal fun ChatSubagentBlockedHeaderRow(
    waitingCount: Int,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = ChatRowSpacingPolicy.MESSAGE_DP.dp, bottom = style.spacing.s4)
            .testTag("chat-subagent-blocked-header"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
    ) {
        Box(
            modifier = Modifier
                .size(UeSpec.Row.DOT.dp)
                .clip(CircleShape)
                .background(colors.statusWaiting),
        )
        Text(
            text = UeWords.subagentsNeedApproval(waitingCount, lang),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.inkSecondary,
        )
    }
}

@Composable
internal fun ChatSubagentWaitingRow(
    subStep: CascadeStep,
    isVerificationMode: Boolean,
    onResolve: (InteractionDecision) -> Unit,
    onRefresh: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val req = subStep.effectiveRequestedInteraction ?: return
    if (!isVerificationMode) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = style.spacing.s4)
                .testTag("row-subagent-waiting-status-${subStep.stepIndex}"),
            verticalArrangement = Arrangement.spacedBy(style.spacing.s2),
        ) {
            Text(
                text = subStep.subagentRole?.takeIf { it.isNotBlank() }
                    ?: subStep.displayToolSummary?.takeIf { it.isNotBlank() }
                    ?: tr("An action of a subagent", "子 Agent 的操作"),
                style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = UeConversationState.NEEDS_YOU.word(lang).orEmpty(),
                style = style.typography.bodySmall,
                color = colors.inkMuted,
            )
        }
    } else {
        Box(modifier = Modifier.padding(top = style.spacing.s8)) {
            GenericFallbackInteractionCard(
                step = subStep,
                requested = req,
                onResolve = onResolve,
                onRefresh = onRefresh,
            )
        }
    }
}

@Composable
internal fun ChatLiveRunningTurnItem(
    trailingLiveStatus: CascadeDisplayItem.TrailingLiveStatus,
    workspaceUri: String?,
    activeTurnStartedAtEpochMs: Long?,
    animated: Boolean,
) {
    val lang = LocalAppLanguage.current
    val liveTitle = when (trailingLiveStatus.kind) {
        CascadeDisplayItem.TrailingLiveStatusKind.SENDING -> tr("Sending…", "正在发送…")
        CascadeDisplayItem.TrailingLiveStatusKind.WORKING -> UeWords.nowWorking(lang)
        CascadeDisplayItem.TrailingLiveStatusKind.THINKING -> UeWords.nowThinking(lang)
        CascadeDisplayItem.TrailingLiveStatusKind.FOCUS -> {
            val rawFocus = trailingLiveStatus.focusText
            if (!rawFocus.isNullOrBlank()) {
                StepDisplayPathFormatter.sanitizeDisplayText(
                    text = rawFocus,
                    workspacePath = workspaceUri,
                    isChinese = lang.isChinese,
                ).ifBlank { UeWords.nowWorking(lang) }
            } else {
                UeWords.nowWorking(lang)
            }
        }
        CascadeDisplayItem.TrailingLiveStatusKind.SUBAGENTS_RUNNING -> tr("Subagents running…", "子 Agent 运行中…")
        CascadeDisplayItem.TrailingLiveStatusKind.BACKGROUND_WORKING -> tr("Background tasks running…", "后台任务运行中…")
    }
    LiveTurnRunningLine(
        title = liveTitle,
        turnStartedAtEpochMs = if (trailingLiveStatus.showsClock) activeTurnStartedAtEpochMs else null,
        showClock = trailingLiveStatus.showsClock,
        animated = animated,
        modifier = Modifier.testTag("row-live-running-turn"),
    )
}

@Composable
internal fun ChatStoppedTurnLine(
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    WorkLine(
        title = UeWords.stopped(lang),
        isFailed = false,
        isOpen = false,
        onClick = null,
        modifier = modifier.testTag("row-stopped-turn"),
    )
}
