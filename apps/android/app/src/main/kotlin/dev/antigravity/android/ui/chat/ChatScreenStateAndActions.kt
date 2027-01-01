package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import dev.antigravity.android.core.ui.components.DesignCanvasOpenRequest
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.ui.answerWaitingStep
import dev.antigravity.android.ui.hasAnswerFailed
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.putAnswerBackInComposer
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.MentionBrowseCategory
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Holds per-keystroke composer draft text so outer [CascadeChatScreen] and the message list never
 * observe snapshot reads of [text] on every keystroke (`ChatTypingCompositionTest`).
 */
@Stable
internal class ChatDraftInputState(initialDraft: ComposerDraft) {
    var draft by mutableStateOf(initialDraft)
    var selection by mutableStateOf(TextRange(initialDraft.toInlineTextSnapshot().text.length))
    var hasTouched by mutableStateOf(false)
    var hasPendingLocalEdit by mutableStateOf(false)
    var ownStoredDraft by mutableStateOf<ComposerDraft?>(null)

    var preEditDraftBackup by mutableStateOf(ComposerDraft.EMPTY)
    var preEditChipsBackup by mutableStateOf<List<ComposerAttachmentChip>>(emptyList())

    val text: String get() = draft.plainText

    fun updateDraft(nextDraft: ComposerDraft, nextSelection: TextRange? = null) {
        draft = nextDraft
        selection = nextSelection ?: TextRange(nextDraft.toInlineTextSnapshot().text.length)
        if (nextDraft.isEmpty) hasTouched = false
    }

    fun storeLocalDraft(coordinator: AntigravityCoreCoordinator) {
        ownStoredDraft = draft
        coordinator.chatStore.setDraft(draft)
    }

    fun emptyComposer(coordinator: AntigravityCoreCoordinator) {
        draft = ComposerDraft.EMPTY
        selection = TextRange.Zero
        hasTouched = false
        hasPendingLocalEdit = false
        ownStoredDraft = null
        coordinator.chatStore.setDraft(ComposerDraft.EMPTY)
        coordinator.workspaceStore.clearComposerChips()
    }
}

@Stable
internal class ChatAutocompleteUiState {
    var isSlashPopupDismissed by mutableStateOf(false)
    var isSlashPopupForced by mutableStateOf(false)
    var isMentionPopupDismissed by mutableStateOf(false)
    var isAutocompleteVisible by mutableStateOf(false)
    var selectHighlighted: (() -> Boolean)? = null
    var mentionBrowseFilter by mutableStateOf<MentionBrowseCategory?>(null)
    var mentionHostSearchResult by mutableStateOf(WorkspaceFileSearchResult.empty)
    var isSearchingMentionHostFiles by mutableStateOf(false)
    var mentionSearchScope by mutableStateOf<Pair<String, String?>?>(null)
    var mentionSearchRetryNonce by mutableIntStateOf(0)
    // Read outside composition only: the tap that brings the keyboard up must not compose the conversation again.
    val isComposerInputFocused = mutableStateOf(false)
}

@Stable
internal class ChatDialogUiState {
    var pendingRevertStepIndex by mutableStateOf<Int?>(null)
    var revertConversationOnlyPref by mutableStateOf(false)
    var isHeaderMoreMenuExpanded by mutableStateOf(false)
    var isHeaderForkSubmenuExpanded by mutableStateOf(false)
    var isHostInfoPopoverVisible by mutableStateOf(false)
    var isRenameDialogVisible by mutableStateOf(false)
    var isDeleteDialogVisible by mutableStateOf(false)
    var renameDraftTitle by mutableStateOf("")
    var isDockedApprovalExpanded by mutableStateOf(false)
    var approvalCommandDetailPreview by mutableStateOf<ApprovalCommandDetailPreview?>(null)
    var fullScreenCommandOutputPreview by mutableStateOf<CommandOutputFullScreenPreview?>(null)
    var toolDetailsStep by mutableStateOf<CascadeStep?>(null)
    var inspectedArtifactUri by mutableStateOf<String?>(null)
    var activeDesignCanvas by mutableStateOf<DesignCanvasOpenRequest?>(null)
    var isFeedbackSheetOpen by mutableStateOf(false)
    var feedbackInitialTitle by mutableStateOf<String?>(null)
    var activeLongTextPresentation by mutableStateOf<LongTextViewerPresentation?>(null)
    var activeMessageTextSelection by mutableStateOf<MessageTextSelectionPresentation?>(null)
    var activeComposerPastedTextChip by mutableStateOf<ComposerAttachmentChip?>(null)
    var dismissedCompatKeys by mutableStateOf(setOf<String>())
    var showCompatGuideSheet by mutableStateOf(false)
    var isNotebookLmSheetOpen by mutableStateOf(false)
    var notebookLmPreselectedArtifactPath by mutableStateOf<String?>(null)
    var notebookLmOpenSavedNoteDirectly by mutableStateOf(false)
}

internal fun chatStepTakesAnswer(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    step: CascadeStep,
): Boolean {
    val effective = step.effectiveRequestedInteraction
    val isForComputerOnly = effective?.isUnrecognizedWireMember == true && effective.rawMemberKey.isNullOrBlank()
    return !isForComputerOnly && !coordinator.chatState.value.isSubmittingApproval(activeCascadeId, step)
}

internal fun forkChatConversation(
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    haptics: AntigravityHaptics,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    resolvedIsCloud: Boolean,
    atStepIndex: Int,
    target: ForkConversationTarget,
    onOpenConversation: (String) -> Unit,
) {
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val askedAtMs = SystemClock.elapsedRealtime()
        val copyId = try {
            coordinator.forkConversation(
                cascadeId = activeCascadeId,
                forkAtStepIndex = atStepIndex,
                target = target,
                isCloudOverride = resolvedIsCloud,
                instanceUuidOverride = activeSummary?.originInstanceUuid,
            )?.newCascadeId?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
            null
        } ?: return@launch
        haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
        onOpenConversation(copyId)
    }
}

internal fun dispatchChatWaitingInteractionDecision(
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    effectiveSendScope: CoroutineScope,
    haptics: AntigravityHaptics,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    resolvedIsCloud: Boolean,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    draftState: ChatDraftInputState,
    step: CascadeStep,
    decision: InteractionDecision,
    denialFeedback: String? = null,
    attachments: List<ComposerAttachmentChip> = emptyList(),
    onPinAndScrollForSend: () -> Unit,
    onRetryLoadSteps: () -> Unit,
) {
    val trimmedFeedback = if (decision == InteractionDecision.Reject) denialFeedback?.trim().orEmpty() else ""
    val hasMessage = trimmedFeedback.isNotEmpty() || attachments.isNotEmpty()
    if (!chatStepTakesAnswer(coordinator, activeCascadeId, step)) return
    if (coordinator.isVerificationMode) {
        coordinator.answerRequestLocally(
            cascadeId = activeCascadeId,
            stepIndex = step.stepIndex,
            approved = decision != InteractionDecision.Reject,
            waitingInteractionKey = step.waitingInteractionKey,
        )
        return
    }

    coordinator.chatStore.clearStepLoadError()
    val askedAtMs = SystemClock.elapsedRealtime()
    val isPlainAnswer = decision !is InteractionDecision.AnswerQuestion && !hasMessage
    val writtenAnswer = (decision as? InteractionDecision.AnswerQuestion)?.customWriteIn.orEmpty()
    val settingsSnapshot = coordinator.settingsStore.state.value
    effectiveSendScope.launch {
        var approvalFailed = false
        var wasSettledBefore = false
        var isFelt = false
        try {
            wasSettledBefore = !coordinator.answerWaitingStep(activeCascadeId, step, decision, activeSummary)
            isFelt = !wasSettledBefore && isPlainAnswer
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            approvalFailed = true
            isFelt = coordinator.hasAnswerFailed(activeCascadeId)
        }
        val isStillOpen = scope.isActive && coordinator.chatState.value.activeCascadeId == activeCascadeId
        if (isStillOpen && isFelt) {
            haptics.ended(hasWorked = !approvalFailed, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
        }
        val isLost = if (writtenAnswer.isEmpty()) approvalFailed && hasMessage else approvalFailed || wasSettledBefore
        if (isLost) {
            coordinator.putAnswerBackInComposer(
                cascadeId = activeCascadeId,
                words = writtenAnswer.ifEmpty { trimmedFeedback },
                attachments = if (isStillOpen) attachments else emptyList(),
                draftOnScreen = draftState.draft.takeIf { isStillOpen },
            )
        }
        if (!approvalFailed) {
            if (hasMessage && activeCascadeId.isNotBlank()) {
                onPinAndScrollForSend()
                try {
                    coordinator.sendMessage(
                        cascadeId = activeCascadeId,
                        message = trimmedFeedback,
                        workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                        attachments = attachments,
                        modelId = effectiveModelId,
                        effort = effectiveEffort,
                        mode = settingsSnapshot.selectedMode,
                        agentPersona = settingsSnapshot.selectedAgentPersona,
                        isCloud = resolvedIsCloud,
                        cloudProjectId = activeSummary?.cloudProjectId,
                        permissionPreset = activePermissionPreset,
                        instanceUuidOverride = activeSummary?.originInstanceUuid,
                        isOptimisticDraft = false,
                        localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                        deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            } else {
                try {
                    coordinator.refreshLatestSteps(
                        cascadeId = activeCascadeId,
                        knownStepCount = activeSummary?.stepCount ?: 0,
                        isCloud = resolvedIsCloud,
                        instanceUuidOverride = activeSummary?.originInstanceUuid,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    onRetryLoadSteps()
                }
            }
        }
    }
}

internal fun beginEditingChatQueued(
    coordinator: AntigravityCoreCoordinator,
    activeEditingQueuedId: String?,
    draftState: ChatDraftInputState,
    queued: QueuedMessageItem,
) {
    if (activeEditingQueuedId == null) {
        draftState.preEditDraftBackup = draftState.draft
        draftState.preEditChipsBackup = coordinator.workspaceStore.state.value.attachedComposerChips
    }
    coordinator.beginEditingQueuedMessage(queued.id)
    val resolvedDraft = queued.resolvedDraft(coordinator.knownCommands())
    draftState.updateDraft(resolvedDraft)
    coordinator.chatStore.setDraft(resolvedDraft)
    coordinator.workspaceStore.clearComposerChips()
    queued.attachments.filter { it.isAboveTextAttachment }.forEach { coordinator.workspaceStore.addComposerChip(it) }
}

internal fun restoreChatBoxFromBeforeEditing(
    coordinator: AntigravityCoreCoordinator,
    draftState: ChatDraftInputState,
) {
    draftState.updateDraft(draftState.preEditDraftBackup)
    coordinator.chatStore.setDraft(draftState.preEditDraftBackup)
    coordinator.workspaceStore.clearComposerChips()
    draftState.preEditChipsBackup.forEach { coordinator.workspaceStore.addComposerChip(it) }
    draftState.preEditDraftBackup = ComposerDraft.EMPTY
    draftState.preEditChipsBackup = emptyList()
}

internal fun cancelEditingChatQueued(
    coordinator: AntigravityCoreCoordinator,
    draftState: ChatDraftInputState,
) {
    coordinator.cancelEditingQueuedMessage()
    restoreChatBoxFromBeforeEditing(coordinator, draftState)
}

internal fun confirmEditingChatQueued(
    coordinator: AntigravityCoreCoordinator,
    activeEditingQueuedId: String?,
    draftState: ChatDraftInputState,
) {
    val editingId = activeEditingQueuedId ?: return
    val currentDraft = draftState.draft
    coordinator.commitEditingQueuedMessage(
        newText = currentDraft.plainText.trim(),
        attachments = coordinator.workspaceStore.state.value.attachedComposerChips,
        id = editingId,
        draftParts = if (currentDraft.hasNames) currentDraft.parts else emptyList(),
    )
    restoreChatBoxFromBeforeEditing(coordinator, draftState)
}

internal fun sendAllChatQueuedNow(
    coordinator: AntigravityCoreCoordinator,
    effectiveSendScope: CoroutineScope,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    resolvedIsCloud: Boolean,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    onPinAndScrollForSend: () -> Unit,
) {
    val settingsSnapshot = coordinator.settingsStore.state.value
    onPinAndScrollForSend()
    effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            coordinator.steerAllQueuedMessages(
                cascadeId = activeCascadeId,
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
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }
}

internal fun editChatFailedSend(
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    activeCascadeId: String,
    activeEditingQueuedId: String?,
    draftState: ChatDraftInputState,
    onBack: () -> Unit,
) {
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            if (activeEditingQueuedId != null) {
                cancelEditingChatQueued(coordinator, draftState)
            }
            val edited = coordinator.editFailedSend(
                activeCascadeId,
                draftObjectOnScreen = draftState.draft,
            )
            if (edited != null) {
                val restored = if (edited.isConversationGone) {
                    ComposerDraft.EMPTY
                } else {
                    coordinator.chatStore.draftOf(activeCascadeId)
                }
                draftState.updateDraft(restored)
            }
            if (edited?.isConversationGone == true) onBack()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            coordinator.chatStore.setStepLoadError(e.message ?: e.toString())
        }
    }
}

internal fun retryChatFailedSend(
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    activeCascadeId: String,
    onPinAndScrollForSend: () -> Unit,
    onRetryLoadSteps: () -> Unit,
) {
    onPinAndScrollForSend()
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
            if (outcome?.dispatchedLive == true && !outcome.endedByDeliveryCheck) {
                onRetryLoadSteps()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }
}

internal fun dismissChatFailedSend(
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    activeCascadeId: String,
    clearErrorOnCatch: Boolean,
    onBack: () -> Unit,
) {
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            val removedDraft = coordinator.dismissFailedSend(activeCascadeId)
            if (removedDraft) {
                onBack()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            if (clearErrorOnCatch) {
                coordinator.chatStore.clearStepLoadError()
            }
        }
    }
}

internal fun handleChatClientSlashAction(
    coordinator: AntigravityCoreCoordinator,
    cmd: SlashCommandItem,
    rawDraftForArgs: String? = null,
    activeSummary: CascadeSummary?,
    resolvedIsCloud: Boolean,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    dialogState: ChatDialogUiState,
    onHideKeyboard: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit,
    onOpenConversation: (String) -> Unit,
): Boolean {
    if (cmd.executionKind != SlashCommandExecutionKind.CLIENT_ACTION) return false
    autocompleteState.isSlashPopupDismissed = false
    if (cmd.command.equals("/feedback", ignoreCase = true)) {
        dialogState.feedbackInitialTitle = rawDraftForArgs?.let { SlashCommandItem.extractFeedbackInitialTitle(it) }
        onHideKeyboard()
        dialogState.isFeedbackSheetOpen = true
        return true
    }
    draftState.updateDraft(ComposerDraft.EMPTY)
    draftState.hasPendingLocalEdit = false
    coordinator.chatStore.setDraft(ComposerDraft.EMPTY)
    when (cmd.command.lowercase()) {
        "/model" -> onOpenModelAndMode()
        "/permissions" -> onOpenPermissionsPreset()
        "/new" -> {
            coordinator.workspaceStore.clearComposerChips()
            val targetProjectSlug = activeSummary?.projectSlug?.takeIf { it.isNotBlank() }
                ?: if (resolvedIsCloud) {
                    "cloud:${dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
                } else {
                    dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
                }
            val newDraftId = coordinator.createLocalDraftConversation(
                workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                projectSlug = targetProjectSlug,
                title = "New Conversation",
                isCloud = resolvedIsCloud,
                cloudProjectId = activeSummary?.cloudProjectId,
                originInstanceUuid = activeSummary?.originInstanceUuid,
                originHostName = activeSummary?.originHostName,
                branchName = activeSummary?.branchName,
                localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
            )
            onOpenConversation(newDraftId)
        }
        else -> return false
    }
    return true
}

internal fun submitChatComposerDraft(
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    effectiveSendScope: CoroutineScope,
    haptics: AntigravityHaptics,
    voiceController: VoiceDictationController,
    activePendingDraft: PendingDraftConversation?,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    resolvedIsCloud: Boolean,
    isLiveOrPaired: Boolean,
    isUnsentPageSendBlocked: Boolean,
    isMidTurnStreaming: Boolean,
    pendingWaitingStep: CascadeStep?,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    dialogState: ChatDialogUiState,
    strategyOverride: MessageDeliveryStrategy? = null,
    onHideKeyboard: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onRetryLoadSteps: () -> Unit,
) {
    voiceController.stopRecording()
    val chatSnapshot = coordinator.chatState.value
    val settingsSnapshot = coordinator.settingsStore.state.value
    val submittedDraft = draftState.draft
    val text = submittedDraft.plainText.trim()
    val draftParts = if (submittedDraft.hasNames) submittedDraft.parts else emptyList()
    val attachments = coordinator.workspaceStore.state.value.attachedComposerChips

    if (!submittedDraft.hasNames) {
        val feedbackAction = SlashCommandItem.matchImmediateClientAction(text)
        if (feedbackAction != null && feedbackAction.command.equals("/feedback", ignoreCase = true)) {
            handleChatClientSlashAction(
                coordinator = coordinator,
                cmd = feedbackAction,
                rawDraftForArgs = text,
                activeSummary = activeSummary,
                resolvedIsCloud = resolvedIsCloud,
                draftState = draftState,
                autocompleteState = autocompleteState,
                dialogState = dialogState,
                onHideKeyboard = onHideKeyboard,
                onOpenModelAndMode = onOpenModelAndMode,
                onOpenPermissionsPreset = onOpenPermissionsPreset,
                onOpenConversation = onOpenConversation,
            )
            return
        }
    }

    if (isUnsentPageSendBlocked) return
    if (submittedDraft.isBlank && attachments.isEmpty()) return

    if (!submittedDraft.hasNames) {
        val clientAction = SlashCommandItem.matchImmediateClientAction(text)
        if (clientAction != null && handleChatClientSlashAction(
                coordinator = coordinator,
                cmd = clientAction,
                rawDraftForArgs = text,
                activeSummary = activeSummary,
                resolvedIsCloud = resolvedIsCloud,
                draftState = draftState,
                autocompleteState = autocompleteState,
                dialogState = dialogState,
                onHideKeyboard = onHideKeyboard,
                onOpenModelAndMode = onOpenModelAndMode,
                onOpenPermissionsPreset = onOpenPermissionsPreset,
                onOpenConversation = onOpenConversation,
            )
        ) {
            return
        }
    }

    if (activePendingDraft != null) {
        val materialized = coordinator.materializePendingDraftForSend(
            rawText = text,
            attachments = attachments,
        ) ?: return
        draftState.emptyComposer(coordinator)
        onPinAndScrollForSend()
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.sendMessage(
                    cascadeId = materialized.cascadeId,
                    message = materialized.messageBody,
                    workspaceUri = materialized.workspaceUri,
                    attachments = attachments,
                    modelId = effectiveModelId,
                    effort = effectiveEffort,
                    mode = settingsSnapshot.selectedMode,
                    agentPersona = settingsSnapshot.selectedAgentPersona,
                    isCloud = materialized.isCloud,
                    cloudProjectId = materialized.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = materialized.originInstanceUuid,
                    isOptimisticDraft = true,
                    localProjectId = materialized.localProjectId,
                    deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
                    draftParts = draftParts,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText
            }
        }
        return
    }

    if (!coordinator.isVerificationMode && pendingWaitingStep != null) {
        val waitingReq = pendingWaitingStep.effectiveRequestedInteraction
        if (waitingReq != null) {
            val isWaitingQuestion = waitingReq.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                waitingReq.kind == RequestedInteraction.MemberKind.ELICITATION
            if (!chatStepTakesAnswer(coordinator, activeCascadeId, pendingWaitingStep) || (isWaitingQuestion && text.isEmpty())) return
            draftState.emptyComposer(coordinator)
            if (isWaitingQuestion) {
                coordinator.workspaceStore.setComposerChips(attachments)
                dispatchChatWaitingInteractionDecision(
                    coordinator = coordinator,
                    scope = scope,
                    effectiveSendScope = effectiveSendScope,
                    haptics = haptics,
                    activeCascadeId = activeCascadeId,
                    activeSummary = activeSummary,
                    resolvedIsCloud = resolvedIsCloud,
                    effectiveModelId = effectiveModelId,
                    effectiveEffort = effectiveEffort,
                    activePermissionPreset = activePermissionPreset,
                    draftState = draftState,
                    step = pendingWaitingStep,
                    decision = InteractionDecision.AnswerQuestion(
                        selectedOptions = emptyList(),
                        customWriteIn = text,
                    ),
                    onPinAndScrollForSend = onPinAndScrollForSend,
                    onRetryLoadSteps = onRetryLoadSteps,
                )
            } else {
                dispatchChatWaitingInteractionDecision(
                    coordinator = coordinator,
                    scope = scope,
                    effectiveSendScope = effectiveSendScope,
                    haptics = haptics,
                    activeCascadeId = activeCascadeId,
                    activeSummary = activeSummary,
                    resolvedIsCloud = resolvedIsCloud,
                    effectiveModelId = effectiveModelId,
                    effectiveEffort = effectiveEffort,
                    activePermissionPreset = activePermissionPreset,
                    draftState = draftState,
                    step = pendingWaitingStep,
                    decision = InteractionDecision.Reject,
                    denialFeedback = text,
                    attachments = attachments,
                    onPinAndScrollForSend = onPinAndScrollForSend,
                    onRetryLoadSteps = onRetryLoadSteps,
                )
            }
            onPinAndScrollForSend()
            return
        }
    }

    val isDraft = activeCascadeId.startsWith("cascade-new-")
    if (isMidTurnStreaming && chatSnapshot.activeSteps.isNotEmpty()) {
        val shouldSteerMidTurn = strategyOverride == MessageDeliveryStrategy.NEXT_INVOCATION
        val shouldQueueMidTurn = !shouldSteerMidTurn && (
            strategyOverride == MessageDeliveryStrategy.WHEN_IDLE ||
                (strategyOverride == null && isLiveOrPaired)
            )
        if (shouldQueueMidTurn) {
            coordinator.enqueueFollowUpMessage(
                cascadeId = activeCascadeId,
                text = text,
                attachments = attachments,
                draftParts = draftParts,
            )
            draftState.emptyComposer(coordinator)
            onPinAndScrollForSend()
            return
        }
        if (shouldSteerMidTurn) {
            draftState.emptyComposer(coordinator)
            onPinAndScrollForSend()
            effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coordinator.steerMessage(
                        cascadeId = activeCascadeId,
                        message = text,
                        workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                        attachments = attachments,
                        modelId = effectiveModelId,
                        effort = effectiveEffort,
                        mode = settingsSnapshot.selectedMode,
                        agentPersona = settingsSnapshot.selectedAgentPersona,
                        isCloud = resolvedIsCloud,
                        cloudProjectId = activeSummary?.cloudProjectId,
                        permissionPreset = activePermissionPreset,
                        instanceUuidOverride = activeSummary?.originInstanceUuid,
                        draftParts = draftParts,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
            return
        }
    }

    val resolvedStrategy = if (strategyOverride == MessageDeliveryStrategy.NEXT_INVOCATION) {
        MessageDeliveryStrategy.NEXT_INVOCATION
    } else {
        MessageDeliveryStrategy.UNSPECIFIED
    }
    draftState.emptyComposer(coordinator)
    onPinAndScrollForSend()
    effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            coordinator.sendMessage(
                cascadeId = activeCascadeId,
                message = text,
                workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                attachments = attachments,
                modelId = effectiveModelId,
                effort = effectiveEffort,
                mode = settingsSnapshot.selectedMode,
                agentPersona = settingsSnapshot.selectedAgentPersona,
                isCloud = resolvedIsCloud,
                cloudProjectId = activeSummary?.cloudProjectId,
                permissionPreset = activePermissionPreset,
                instanceUuidOverride = activeSummary?.originInstanceUuid,
                isOptimisticDraft = isDraft,
                localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                deliveryStrategy = resolvedStrategy,
                draftParts = draftParts,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }
}
