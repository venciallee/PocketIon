package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.toastGround
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.ApprovalCheckButton
import dev.antigravity.android.ui.connectionLostText
import dev.antigravity.android.ui.rememberIsHostLossTooShortToShow
import dev.antigravity.android.ui.rememberShownHostStatus
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import androidx.compose.ui.text.TextRange
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MissingSkill
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.StoredErrorWords
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.DesktopVersionCompatibilityEvaluator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun ChatBottomBarSection(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    chatLoadRetry: ChatLoadRetry,
    activeCascadeId: String,
    activePendingDraft: PendingDraftConversation?,
    unsentPage: PendingDraftConversation?,
    activeSummary: CascadeSummary?,
    displayItems: List<CascadeDisplayItem>,
    lastQuestions: List<String>,
    pendingWaitingStep: CascadeStep?,
    pendingWaitingCount: Int,
    resolvedIsCloud: Boolean,
    isUnsentPageSendBlocked: Boolean,
    isHeaderHostOffline: Boolean,
    isNoInternetTopLevel: Boolean,
    isOfflinePairedTopLevel: Boolean,
    isOfflineReconnectingTopLevel: Boolean,
    isCloudRelay: Boolean,
    hostNameInSentences: String,
    computerLabel: String,
    displayHeaderProject: String,
    branchForPopover: String,
    pairedLocalHosts: List<RemoteHostInstance>,
    draftSelectableProjects: List<ProjectWorkspace>,
    activePermissionPreset: AgentPermissionPreset,
    modelPillParts: ComposerModelPillParts,
    voiceController: VoiceDictationController,
    isCascadeStreamingForDisplay: Boolean,
    isMidTurnStreamingForDisplay: Boolean,
    attachedComposerChips: List<ComposerAttachmentChip>,
    activeEditingQueuedId: String?,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    dialogState: ChatDialogUiState,
    topBarHeightProvider: () -> Int,
    haptics: AntigravityHaptics,
    scope: CoroutineScope,
    effectiveSendScope: CoroutineScope,
    onHideKeyboard: () -> Unit,
    onBack: () -> Unit,
    onOpenAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onRetryLoadSteps: () -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onEditFailedSend: () -> Unit,
    onCancelQueuedEdit: () -> Unit,
    onConfirmQueuedEdit: () -> Unit,
    onDispatchWaitingDecision: (
        step: CascadeStep,
        decision: InteractionDecision,
        denialFeedback: String?,
    ) -> Unit,
    onSubmitDraft: (MessageDeliveryStrategy?) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val localDraft = draftState.draft
    val localDraftText = localDraft.plainText

    Column(
        modifier = Modifier
            .endBelow(topBarHeightProvider)
            .fillMaxWidth()
            .background(colors.canvasObsidian)
            .navigationBarsPadding()
            .imePadding()
            .toastGround(),
    ) {
        val activeFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
        val lastUserStepIdxForBanner = chatState.activeSteps.lastOrNull {
            it.type == CortexStepType.USER_INPUT
        }?.stepIndex
        val hasInlineFailedBubble = activeFailedSend != null && chatState.activeSteps.any { step ->
            step.type == CortexStepType.USER_INPUT && (
                step.stepIndex == activeFailedSend.stepIndex ||
                    (step.stepIndex == lastUserStepIdxForBanner &&
                        activeFailedSend.message.trim().isNotEmpty() &&
                        step.userInput?.trim() == activeFailedSend.message.trim())
                )
        }
        if (chatState.isForkingConversation) {
            ChatForkProgressBanner(forkProgressTarget = chatState.forkProgressTarget)
        }
        if (!coordinator.isVerificationMode) {
            ChatVersionCompatBannerSlot(
                coordinator = coordinator,
                connectionState = connectionState,
                stepLoadErrorText = chatState.stepLoadErrorText,
                isAgentAsking = pendingWaitingStep != null,
                dismissedCompatKeys = dialogState.dismissedCompatKeys,
                scope = scope,
                onOpenGuide = { dialogState.showCompatGuideSheet = true },
                onDismissKey = { key -> dialogState.dismissedCompatKeys = dialogState.dismissedCompatKeys + key },
            )
        }
        if (!chatState.forkWarningText.isNullOrBlank()) {
            ChatForkWarningBanner(
                warningText = chatState.forkWarningText.orEmpty(),
                onDismiss = { coordinator.dismissForkWarning() },
            )
        }

        val waitingForDock = if (!coordinator.isVerificationMode && activePendingDraft == null) {
            pendingWaitingStep
        } else {
            null
        }
        val dockInteraction = waitingForDock?.effectiveRequestedInteraction
        val isQuestionGate = dockInteraction?.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
            dockInteraction?.kind == RequestedInteraction.MemberKind.ELICITATION
        val hasDockedApprovalCard = waitingForDock != null && dockInteraction != null && !isQuestionGate

        val effectiveStepLoadErrorText = chatLoadRetry.retried?.text ?: chatState.stepLoadErrorText
        val isRetryingStepLoad = chatLoadRetry.retried != null
        val hideDuplicateApprovalBanner = hasDockedApprovalCard &&
            effectiveStepLoadErrorText?.startsWith("Approval failed:") == true &&
            chatState.approvalFailureMessage(activeCascadeId, waitingForDock) != null
        val saysOnlyWhatTheOfflineLineSays = isOfflineReconnectingTopLevel && activeFailedSend == null &&
            StoredErrorWords.saysOnlyThatTheComputerIsAway(effectiveStepLoadErrorText)
        if (displayItems.isNotEmpty() && !hasInlineFailedBubble && !hideDuplicateApprovalBanner &&
            !saysOnlyWhatTheOfflineLineSays && !effectiveStepLoadErrorText.isNullOrBlank()
        ) {
            ChatStepLoadErrorBanner(
                coordinator = coordinator,
                activeCascadeId = activeCascadeId,
                stepLoadErrorText = effectiveStepLoadErrorText,
                stepLoadFailure = chatLoadRetry.retried?.failure ?: chatState.stepLoadFailure,
                isRetryingLoad = isRetryingStepLoad,
                chatLoadRetry = chatLoadRetry,
                activeFailedSend = activeFailedSend,
                hostNameInSentences = hostNameInSentences,
                isCloudRelay = isCloudRelay,
                scope = scope,
                onEditFailedSend = onEditFailedSend,
                onPinAndScrollForSend = onPinAndScrollForSend,
                onRetryLoadSteps = onRetryLoadSteps,
                onBack = onBack,
            )
        }

        val voiceContextHint = remember(
            localDraftText,
            lastQuestions,
            activeSummary?.title,
        ) {
            buildList {
                localDraftText.trim().takeIf { it.isNotEmpty() }?.let(::add)
                addAll(lastQuestions)
                activeSummary?.title?.trim()
                    ?.takeIf { it.isNotEmpty() && it != "New Conversation" }
                    ?.let(::add)
            }.joinToString(" ").ifBlank { null }
        }

        val pendingAskQueueCountLabel = if (pendingWaitingCount > 1) {
            tr("1 of $pendingWaitingCount", "1 / $pendingWaitingCount")
        } else {
            null
        }

        val questionPicks = remember(waitingForDock?.waitingInteractionKey) { QuestionPicks() }
        if (waitingForDock != null && dockInteraction != null && isQuestionGate && !autocompleteState.isAutocompleteVisible) {
            DockedAgentQuestionPanel(
                step = waitingForDock,
                requested = dockInteraction,
                structuredSteps = chatState.structuredQuestions,
                onSubmit = { decision ->
                    onHideKeyboard()
                    onDispatchWaitingDecision(waitingForDock, decision, null)
                },
                picks = questionPicks,
                queueCountLabel = pendingAskQueueCountLabel,
                isSubmitting = chatState.isSubmittingApproval(activeCascadeId, waitingForDock),
                failureMessage = chatState.approvalFailureMessage(activeCascadeId, waitingForDock)
                    ?.let { StoredErrorWords.unanswered(it, hostNameInSentences, lang, isCloudRelay) },
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(
                        start = style.spacing.screenHorizontal,
                        end = style.spacing.screenHorizontal,
                        top = style.spacing.s8,
                        bottom = style.spacing.s16,
                    ),
            )
        }

        // Draft Project & Target Device Selector Bar (step aside while @ or / list is open)
        if (unsentPage != null && !autocompleteState.isAutocompleteVisible) {
            ChatUnsentDraftSelectorHost(
                coordinator = coordinator,
                connectionState = connectionState,
                unsentPage = unsentPage,
                resolvedIsCloud = resolvedIsCloud,
                isUnsentPageSendBlocked = isUnsentPageSendBlocked,
                computerLabel = computerLabel,
                draftSelectableProjects = draftSelectableProjects,
                pairedLocalHosts = pairedLocalHosts,
            )
        }

        val showsApproval = hasDockedApprovalCard && !autocompleteState.isAutocompleteVisible
        if (showsApproval) {
            ChatDockedApprovalSlot(
                coordinator = coordinator,
                connectionState = connectionState,
                chatState = chatState,
                activeCascadeId = activeCascadeId,
                activeSummary = activeSummary,
                takeoverStep = waitingForDock!!,
                takeoverInteraction = dockInteraction!!,
                hostNameInSentences = hostNameInSentences,
                isCloudRelay = isCloudRelay,
                computerLabel = computerLabel,
                displayHeaderProject = displayHeaderProject,
                branchForPopover = branchForPopover,
                pendingWaitingCount = pendingWaitingCount,
                haptics = haptics,
                dialogState = dialogState,
                onHideKeyboard = onHideKeyboard,
                onDispatchWaitingDecision = onDispatchWaitingDecision,
                onRetryLoadSteps = onRetryLoadSteps,
            )
        }

        val isFeedbackDraft = !localDraft.hasNames &&
            SlashCommandItem.isFeedbackCommand(localDraftText)
        val aboveChips = remember(attachedComposerChips) {
            attachedComposerChips.filter { it.isAboveTextAttachment }
        }
        ChatComposerCard(
            draft = localDraft,
            selection = draftState.selection,
            onDraftAndSelectionChange = { nextDraft, nextSelection ->
                draftState.draft = nextDraft
                draftState.selection = nextSelection
                draftState.hasPendingLocalEdit = true
                voiceController.handleUserDraftChanged(nextDraft.plainText)
                autocompleteState.isSlashPopupDismissed = false
                autocompleteState.isSlashPopupForced = false
                autocompleteState.isMentionPopupDismissed = false
            },
            onTouched = { draftState.hasTouched = true },
            chips = aboveChips,
            onRemoveChip = { coordinator.workspaceStore.removeComposerChip(it) },
            onAddPastedTextChip = { coordinator.workspaceStore.addComposerChip(it) },
            onOpenPastedText = { dialogState.activeComposerPastedTextChip = it },
            isSendBlocked = (isUnsentPageSendBlocked && !isFeedbackDraft) ||
                (isQuestionGate && aboveChips.isNotEmpty() && localDraft.isBlank),
            isHostOffline = isHeaderHostOffline && (isNoInternetTopLevel || isOfflinePairedTopLevel),
            permissionPreset = activePermissionPreset,
            modelPillParts = modelPillParts,
            voiceController = voiceController,
            voiceContextHint = voiceContextHint,
            isCascadeStreaming = isCascadeStreamingForDisplay,
            isMidTurnStreaming = isMidTurnStreamingForDisplay && !isFeedbackDraft,
            isWaitingForApproval = hasDockedApprovalCard,
            isWaitingForQuestion = waitingForDock != null && dockInteraction != null && isQuestionGate,
            canStopWaiting = pendingWaitingStep != null &&
                !isHeaderHostOffline &&
                !coordinator.isTurnManuallyCancelled(activeCascadeId),
            isExistingChat = displayItems.isNotEmpty() || chatState.activeSteps.isNotEmpty(),
            isEditingQueuedMessage = activeEditingQueuedId != null,
            onCancelQueuedEdit = onCancelQueuedEdit,
            onConfirmQueuedEdit = onConfirmQueuedEdit,
            onAddContext = onOpenAddContext,
            onOpenModelAndMode = onOpenModelAndMode,
            onOpenVoice = {
                val baseSnap = draftState.draft.toInlineTextSnapshot()
                val baseCursor = draftState.selection.end.coerceIn(0, baseSnap.text.length)
                voiceController.toggleRecording(
                    existingDraft = "",
                    appLanguage = lang,
                    contextTextHint = voiceContextHint,
                ) { dictatedChunk ->
                    val cleaned = dictatedChunk.trim()
                    if (cleaned.isEmpty()) {
                        draftState.updateDraft(
                            ComposerDraft.fromInlineTextSnapshot(baseSnap),
                            TextRange(baseCursor),
                        )
                        coordinator.chatStore.setDraft(draftState.draft)
                    } else {
                        val needsLeading = baseCursor > 0 && !baseSnap.text[baseCursor - 1].isWhitespace()
                        val needsTrailing = baseCursor < baseSnap.text.length && !baseSnap.text[baseCursor].isWhitespace()
                        val insertion = (if (needsLeading) " " else "") + cleaned + (if (needsTrailing) " " else "")
                        val res = ComposerDraft.insertingTextInInlineText(baseSnap, baseCursor, insertion)
                        draftState.updateDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                        coordinator.chatStore.setDraft(res.draft)
                    }
                }
            },
            onStop = {
                voiceController.stopRecording()
                effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    coordinator.stopConversation(
                        cascadeId = activeCascadeId,
                        instanceUuidOverride = activeSummary?.originInstanceUuid,
                    )
                }
            },
            onSendWithStrategy = onSubmitDraft,
            onSelectHighlightedAutocomplete = {
                autocompleteState.selectHighlighted?.invoke() == true
            },
            onDismissAutocomplete = {
                if (autocompleteState.isAutocompleteVisible) {
                    autocompleteState.isSlashPopupDismissed = true
                    autocompleteState.isSlashPopupForced = false
                    autocompleteState.isMentionPopupDismissed = true
                    true
                } else {
                    false
                }
            },
            onInputFocusChanged = { autocompleteState.isComposerInputFocused.value = it },
            modifier = Modifier.padding(
                start = style.spacing.screenHorizontal,
                end = style.spacing.screenHorizontal,
                top = 0.dp,
                bottom = style.spacing.s8,
            ),
        )
    }
}

@Composable
private fun ChatForkProgressBanner(
    forkProgressTarget: ForkConversationTarget?,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val progressText = when (forkProgressTarget) {
        ForkConversationTarget.NEW_WORKTREE -> tr(
            "Creating a worktree for the forked conversation…",
            "正在为分叉对话创建 Worktree…",
        )
        ForkConversationTarget.NEW_WORKSPACE -> tr(
            "Creating a project for the forked conversation…",
            "正在为分叉对话创建项目…",
        )
        else -> tr(
            "Creating the forked conversation…",
            "正在创建分叉对话…",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = style.spacing.screenHorizontal,
                end = style.spacing.screenHorizontal,
                top = style.spacing.s4,
                bottom = style.spacing.s8,
            )
            .testTag("chat-fork-progress-banner"),
        shape = RoundedCornerShape(style.radii.md12),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = style.spacing.s12, vertical = style.spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
        ) {
            PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp)
            Text(
                text = progressText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkReading,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChatVersionCompatBannerSlot(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    stepLoadErrorText: String?,
    isAgentAsking: Boolean,
    dismissedCompatKeys: Set<String>,
    scope: CoroutineScope,
    onOpenGuide: () -> Unit,
    onDismissKey: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val lang = LocalAppLanguage.current
    val latestAppUpdate by coordinator.latestAppUpdateResult.collectAsStateWithLifecycle()
    val compatAssessment = remember(
        connectionState.activeHost?.version,
        connectionState.activeHost?.isOnline,
        connectionState.isConnected,
        stepLoadErrorText,
        latestAppUpdate,
    ) {
        DesktopVersionCompatibilityEvaluator.evaluate(
            serverVersion = connectionState.activeHost?.version,
            isHostOffline = !(connectionState.activeHost?.isOnline ?: false) && !connectionState.isConnected,
            recentProtocolError = stepLoadErrorText,
            hasAppUpdateAvailable = latestAppUpdate?.isUpdateAvailable == true,
            latestAppVersion = latestAppUpdate?.latestVersion,
        )
    }
    if (showsVersionBanner(compatAssessment, dismissedCompatKeys, isAgentAsking = isAgentAsking)) {
        DesktopCompatBanner(
            assessment = compatAssessment,
            hostName = ComputerWords.label(connectionState.activeHost?.hostname, lang),
            lang = lang,
            onOpenGuide = onOpenGuide,
            onRetry = {
                scope.launch { coordinator.reconnectNow() }
            },
            onDismiss = {
                compatAssessment.dismissKey?.let(onDismissKey)
            },
            modifier = Modifier.padding(
                start = style.spacing.screenHorizontal,
                end = style.spacing.screenHorizontal,
                top = style.spacing.s4,
                bottom = style.spacing.s8,
            ),
        )
    }
}

@Composable
private fun ChatForkWarningBanner(
    warningText: String,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = style.spacing.screenHorizontal,
                end = style.spacing.screenHorizontal,
                top = style.spacing.s4,
                bottom = style.spacing.s8,
            )
            .testTag("chat-fork-warning-banner"),
        shape = RoundedCornerShape(style.radii.md12),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.4f)),
    ) {
        ChatBannerContent(
            text = warningText,
            textColor = colors.inkReading,
            mark = {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = colors.statusWaiting,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            },
        ) {
            ChatBannerCloseButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("chat-fork-warning-dismiss"),
            )
        }
    }
}

@Composable
private fun ChatStepLoadErrorBanner(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    stepLoadErrorText: String?,
    stepLoadFailure: dev.antigravity.shared.model.SheetListFailure?,
    isRetryingLoad: Boolean,
    chatLoadRetry: ChatLoadRetry,
    activeFailedSend: dev.antigravity.shared.domain.FailedSendRequest?,
    hostNameInSentences: String,
    isCloudRelay: Boolean,
    scope: CoroutineScope,
    onEditFailedSend: () -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onRetryLoadSteps: () -> Unit,
    onBack: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val hasFailedSend = activeFailedSend != null
    val missingSkill = MissingSkill.nameIn(activeFailedSend?.errorMessage)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = style.spacing.screenHorizontal,
                end = style.spacing.screenHorizontal,
                top = style.spacing.s4,
                bottom = style.spacing.s8,
            )
            .testTag("chat-step-load-error-banner"),
        shape = RoundedCornerShape(style.radii.md12),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.35f)),
    ) {
        ChatBannerContent(
            text = missingSkill?.let { UeWords.couldntFind(it, lang) }
                ?: StoredErrorWords.line(stepLoadErrorText, hostNameInSentences, lang, isCloudRelay),
            textColor = colors.statusError,
            mark = {
                Box(
                    modifier = Modifier
                        .size(UeSpec.Row.DOT.dp)
                        .clip(CircleShape)
                        .background(colors.statusError),
                )
            },
        ) {
            PocketIonTextActionButton(
                text = if (missingSkill != null) UeWords.edit(lang) else UeWords.retry(lang),
                isLoading = isRetryingLoad && missingSkill == null && !hasFailedSend,
                workingLabel = UeWords.retrying(lang),
                onClick = {
                    if (missingSkill != null) {
                        onEditFailedSend()
                    } else if (hasFailedSend) {
                        retryChatFailedSend(
                            coordinator = coordinator,
                            scope = scope,
                            activeCascadeId = activeCascadeId,
                            onPinAndScrollForSend = onPinAndScrollForSend,
                            onRetryLoadSteps = onRetryLoadSteps,
                        )
                    } else {
                        chatLoadRetry.start(
                            ChatLoadProblem(
                                failure = stepLoadFailure,
                                text = stepLoadErrorText.orEmpty(),
                            ),
                        )
                        coordinator.chatStore.clearStepLoadError()
                        onRetryLoadSteps()
                    }
                },
                horizontalPadding = style.spacing.s8,
                modifier = Modifier.testTag(
                    if (missingSkill != null) "chat-inline-error-edit" else "chat-inline-error-retry",
                ),
            )
            ChatBannerCloseButton(
                onClick = {
                    chatLoadRetry.clear()
                    if (hasFailedSend) {
                        dismissChatFailedSend(
                            coordinator = coordinator,
                            scope = scope,
                            activeCascadeId = activeCascadeId,
                            clearErrorOnCatch = true,
                            onBack = onBack,
                        )
                    } else {
                        coordinator.chatStore.clearStepLoadError()
                    }
                },
                modifier = Modifier.testTag("chat-inline-error-dismiss"),
            )
        }
    }
}

@Composable
private fun ChatUnsentDraftSelectorHost(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    unsentPage: PendingDraftConversation,
    resolvedIsCloud: Boolean,
    isUnsentPageSendBlocked: Boolean,
    computerLabel: String,
    draftSelectableProjects: List<ProjectWorkspace>,
    pairedLocalHosts: List<RemoteHostInstance>,
) {
    val style = LocalPocketIonStyle.current
    val shownHostStatus = rememberShownHostStatus(coordinator)
    val isHostLossTooShortToShow = rememberIsHostLossTooShortToShow(coordinator)
    val id = unsentPage.originInstanceUuid ?: connectionState.activeHost?.instanceId.orEmpty()
    val computer = if (resolvedIsCloud) {
        AgentsHostFilterScope.AntigravityCloud
    } else {
        AgentsHostFilterScope.LocalHost(id, computerLabel)
    }
    val pickedStatus = shownHostStatus(computer).forUnsentPage(
        isSendBlocked = isUnsentPageSendBlocked,
        isTooShortToShow = isHostLossTooShortToShow(computer),
        hasInternet = connectionState.isDeviceNetworkReachable,
    )
    DraftTargetSelectorBar(
        draft = unsentPage,
        selectableProjects = draftSelectableProjects,
        pairedLocalHosts = pairedLocalHosts,
        hostName = computerLabel,
        pickedHostStatus = pickedStatus,
        hostStatus = { host -> shownHostStatus(AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname)) },
        onSelectProject = { slug -> coordinator.updatePendingDraftProject(slug) },
        onSelectHost = { host -> coordinator.updatePendingDraftHost(host.instanceId, host.hostname) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = style.spacing.screenHorizontal),
    )
}

@Composable
private fun ColumnScope.ChatDockedApprovalSlot(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    takeoverStep: CascadeStep,
    takeoverInteraction: RequestedInteraction,
    hostNameInSentences: String,
    isCloudRelay: Boolean,
    computerLabel: String,
    displayHeaderProject: String,
    branchForPopover: String,
    pendingWaitingCount: Int,
    haptics: AntigravityHaptics,
    dialogState: ChatDialogUiState,
    onHideKeyboard: () -> Unit,
    onDispatchWaitingDecision: (
        step: CascadeStep,
        decision: InteractionDecision,
        denialFeedback: String?,
    ) -> Unit,
    onRetryLoadSteps: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val lang = LocalAppLanguage.current
    val pendingApprovalChecks by coordinator.pendingApprovalChecks.collectAsStateWithLifecycle()
    val approvalCheckProgress by coordinator.approvalCheckProgress.collectAsStateWithLifecycle()

    if (activeCascadeId in pendingApprovalChecks) {
        val health by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
        ApprovalCheckButton(
            connectionLostText = activeSummary
                ?.let { connectionState.displaySyncState(it, health, coordinator.isVerificationMode) }
                ?.connectionLostText(lang, connectionState, health[activeSummary.originInstanceUuid], hostNameInSentences),
            progress = approvalCheckProgress[activeCascadeId],
            lang = lang,
            computer = hostNameInSentences,
            onCheck = { coordinator.requestApprovalCheck(activeCascadeId) },
        )
    } else {
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .padding(
                    start = style.spacing.screenHorizontal,
                    end = style.spacing.screenHorizontal,
                    top = style.spacing.s8,
                    bottom = style.spacing.s16,
                ),
        ) {
            GenericFallbackInteractionCard(
                step = takeoverStep,
                requested = takeoverInteraction,
                isSubmitting = chatState.isSubmittingApproval(activeCascadeId, takeoverStep),
                isDenying = chatState.isSubmittingDenial(activeCascadeId, takeoverStep),
                failureMessage = chatState.approvalFailureMessage(activeCascadeId, takeoverStep)
                    ?.let { StoredErrorWords.unanswered(it, hostNameInSentences, lang, isCloudRelay) },
                onResolve = { decision ->
                    onHideKeyboard()
                    onDispatchWaitingDecision(takeoverStep, decision, null)
                },
                onRejectWithFeedback = { feedback ->
                    haptics.sent()
                    onHideKeyboard()
                    onDispatchWaitingDecision(takeoverStep, InteractionDecision.Reject, feedback)
                },
                onRefresh = onRetryLoadSteps,
                onExpandCommandDetail = { preview ->
                    onHideKeyboard()
                    dialogState.approvalCommandDetailPreview = preview
                },
                hostLabel = computerLabel,
                repoLabel = displayHeaderProject,
                worktreeLabel = branchForPopover.ifBlank { null },
                isDocked = true,
                isRoomLimited = true,
                onExpandedChange = { expanded -> dialogState.isDockedApprovalExpanded = expanded },
                pendingAskIndex = 1,
                pendingAskTotal = pendingWaitingCount.coerceAtLeast(1),
            )
        }
    }
}
