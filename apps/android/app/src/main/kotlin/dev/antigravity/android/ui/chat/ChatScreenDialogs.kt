package dev.antigravity.android.ui.chat

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonConfirmActions
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonDialogText
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonSwitch
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.feedback.FeedbackIssueSheet
import dev.antigravity.android.ui.rememberShownHostStatus
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AlertWords
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.FeedbackSubmissionOutcome
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.LongTextCard
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RevertCodeActionType
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.DesktopVersionCompatibilityEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun ChatScreenDialogsAndSheets(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    unsentPage: PendingDraftConversation?,
    resolvedIsCloud: Boolean,
    isCloudRelay: Boolean,
    hostNameInSentences: String,
    computerName: String,
    displayHeaderProject: String,
    workspacePathForPopover: String,
    branchForPopover: String,
    matchedHostForPopover: RemoteHostInstance?,
    longTextLineLimit: Int,
    draftState: ChatDraftInputState,
    dialogState: ChatDialogUiState,
    scope: CoroutineScope,
    onRetryLoadSteps: () -> Unit,
    onBack: () -> Unit,
) {
    dialogState.pendingRevertStepIndex?.let { targetIndex ->
        ChatRevertConversationDialog(
            coordinator = coordinator,
            activeCascadeId = activeCascadeId,
            activeSummary = activeSummary,
            targetIndex = targetIndex,
            resolvedIsCloud = resolvedIsCloud,
            isCloudRelay = isCloudRelay,
            hostNameInSentences = hostNameInSentences,
            longTextLineLimit = longTextLineLimit,
            dialogState = dialogState,
            scope = scope,
        )
    }

    if (dialogState.isDeleteDialogVisible && activeCascadeId.isNotBlank()) {
        val lang = LocalAppLanguage.current
        PocketIonConfirmDialog(
            words = AlertWords.deleteConversation(lang),
            onDismiss = { dialogState.isDeleteDialogVisible = false },
            onConfirm = {
                dialogState.isDeleteDialogVisible = false
                coordinator.deleteConversation(activeCascadeId)
                onBack()
            },
            dialogTestTag = "dialog-delete-conversation",
        )
    }

    if (dialogState.isRenameDialogVisible && activeCascadeId.isNotBlank()) {
        ChatRenameConversationDialog(
            coordinator = coordinator,
            activeCascadeId = activeCascadeId,
            dialogState = dialogState,
        )
    }

    if (dialogState.isHostInfoPopoverVisible && unsentPage == null) {
        ChatLocationSheetOverlay(
            coordinator = coordinator,
            activeSummary = activeSummary,
            matchedHostForPopover = matchedHostForPopover,
            computerName = computerName,
            resolvedIsCloud = resolvedIsCloud,
            displayHeaderProject = displayHeaderProject,
            workspacePathForPopover = workspacePathForPopover,
            branchForPopover = branchForPopover,
            onReconnect = {
                dialogState.isHostInfoPopoverVisible = false
                onRetryLoadSteps()
            },
            onDismiss = { dialogState.isHostInfoPopoverVisible = false },
        )
    }

    dialogState.approvalCommandDetailPreview?.let { preview ->
        ApprovalCommandDetailBottomSheet(
            preview = preview,
            onDismiss = { dialogState.approvalCommandDetailPreview = null },
        )
    }

    dialogState.toolDetailsStep?.let { opened ->
        ToolDetailsBottomSheet(
            step = remember(chatState.activeSteps, opened) { chatState.activeSteps.lastOrNull { it.id == opened.id } ?: opened },
            workspacePath = activeSummary?.workspaceUri,
            onDismiss = { dialogState.toolDetailsStep = null },
        )
    }

    dialogState.fullScreenCommandOutputPreview?.let { preview ->
        ApprovalCommandDetailBottomSheet(
            preview = ApprovalCommandDetailPreview.fromCommandOutput(preview = preview),
            onDismiss = { dialogState.fullScreenCommandOutputPreview = null },
        )
    }

    if (dialogState.isFeedbackSheetOpen) {
        ChatFeedbackSheetOverlay(
            coordinator = coordinator,
            connectionState = connectionState,
            draftState = draftState,
            dialogState = dialogState,
        )
    }

    if (dialogState.showCompatGuideSheet) {
        ChatCompatUpdateGuideSheetHost(
            coordinator = coordinator,
            connectionState = connectionState,
            stepLoadErrorText = chatState.stepLoadErrorText,
            scope = scope,
            onDismiss = { dialogState.showCompatGuideSheet = false },
        )
    }

    val toast = dev.antigravity.android.core.ui.components.LocalPocketIonToast.current
    LaunchedEffect(activeCascadeId) {
        dev.antigravity.android.ui.notebooklm.NotebookLmSyncController.completionToasts.collect { event ->
            if (event.cascadeId == activeCascadeId) {
                toast.show(
                    feedback = ActionFeedback(
                        id = "notebooklm-synced-${event.cascadeId}-${System.currentTimeMillis()}",
                        kind = dev.antigravity.shared.model.ActionFeedbackKind.GENERAL,
                        textEn = UeWords.syncedTo(event.notebookTitle, dev.antigravity.shared.model.AppLanguage.ENGLISH),
                        textZh = UeWords.syncedTo(event.notebookTitle, dev.antigravity.shared.model.AppLanguage.ZH_HANS),
                        action = dev.antigravity.shared.model.ActionFeedbackAction(
                            id = "open-notebooklm-note",
                            labelEn = UeWords.open(dev.antigravity.shared.model.AppLanguage.ENGLISH),
                            labelZh = UeWords.open(dev.antigravity.shared.model.AppLanguage.ZH_HANS),
                        ),
                        tone = dev.antigravity.shared.model.ActionFeedbackTone.SUCCESS,
                    ),
                    onAction = {
                        dialogState.notebookLmPreselectedArtifactPath = null
                        dialogState.notebookLmOpenSavedNoteDirectly = true
                        dialogState.isNotebookLmSheetOpen = true
                    },
                )
            }
        }
    }

    if (dialogState.isNotebookLmSheetOpen && activeCascadeId.isNotBlank()) {
        val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
        val conversationSteps = chatState.stepsByCascadeId[activeCascadeId].orEmpty()
        val conversationArtifacts = remember(reviewState, activeCascadeId) {
            if (reviewState.cascadeId == activeCascadeId || reviewState.cascadeId.isBlank()) reviewState.artifacts else emptyList()
        }
        val computerNames = remember(connectionState.knownHosts, connectionState.activeHost) {
            buildList {
                connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }?.let(::add)
                connectionState.knownHosts.forEach { h ->
                    h.hostname.takeIf { it.isNotBlank() }?.let(::add)
                }
            }.distinct()
        }
        val isHostOffline = !(connectionState.activeHost?.isOnline ?: false) && !connectionState.isConnected
        dev.antigravity.android.ui.notebooklm.NotebookLmSyncSheet(
            coordinator = coordinator,
            cascadeId = activeCascadeId,
            conversationTitle = activeSummary?.title?.takeIf { it.isNotBlank() } ?: "Conversation",
            steps = conversationSteps,
            artifacts = conversationArtifacts,
            isHostOffline = isHostOffline,
            hostDisplayName = computerName,
            computerNames = computerNames,
            preselectedArtifactPath = dialogState.notebookLmPreselectedArtifactPath,
            openSavedNoteDirectly = dialogState.notebookLmOpenSavedNoteDirectly,
            onDismiss = {
                dialogState.isNotebookLmSheetOpen = false
                dialogState.notebookLmPreselectedArtifactPath = null
                dialogState.notebookLmOpenSavedNoteDirectly = false
            },
        )
    }
}

@Composable
internal fun ChatLongTextOverlays(
    coordinator: AntigravityCoreCoordinator,
    longTextLineLimit: Int,
    draftState: ChatDraftInputState,
    dialogState: ChatDialogUiState,
) {
    dialogState.activeLongTextPresentation?.let { presentation ->
        LongTextViewerOverlay(
            presentation = presentation,
            onDismiss = { dialogState.activeLongTextPresentation = null },
        )
    }
    dialogState.activeComposerPastedTextChip?.let { chip ->
        val decoded = chip.decodedPastedText() ?: chip.decodedReplyQuote().orEmpty()
        val card = LongTextCard(
            index = 0,
            text = decoded,
            title = chip.label,
            size = LongText.size(decoded, lineThreshold = longTextLineLimit),
            layout = LongText.layout(decoded, monoLineThreshold = longTextLineLimit),
        )
        LongTextViewerOverlay(
            presentation = LongTextViewerPresentation(
                sourceId = "composer-paste-${chip.id}",
                card = card,
            ),
            onDismiss = { dialogState.activeComposerPastedTextChip = null },
            onEdit = if (chip.isPastedText) {
                {
                    coordinator.workspaceStore.removeComposerChip(chip.id)
                    val merged = if (draftState.draft.isBlank) {
                        ComposerDraft.plain(decoded)
                    } else {
                        ComposerDraft.of(listOf(ComposerDraftPart.Text("$decoded\n\n")) + draftState.draft.parts)
                    }
                    draftState.updateDraft(merged)
                    coordinator.chatStore.setDraft(merged)
                    dialogState.activeComposerPastedTextChip = null
                }
            } else {
                null
            },
        )
    }
    dialogState.pendingQuoteReplyText?.let { replyText ->
        ReplyQuoteSheet(
            replyText = replyText,
            onQuote = { passage ->
                val cleaned = passage.trim()
                if (cleaned.isNotEmpty()) {
                    val existing = coordinator.workspaceStore.state.value.attachedComposerChips
                    if (existing.none { it.isReplyQuote && it.decodedReplyQuote() == cleaned }) {
                        val chip = ComposerAttachmentChip.replyQuote(
                            id = "quote-${java.util.UUID.randomUUID().toString().lowercase()}",
                            text = cleaned,
                        )
                        coordinator.workspaceStore.addComposerChip(chip)
                    }
                }
                dialogState.pendingQuoteReplyText = null
            },
            onDismiss = { dialogState.pendingQuoteReplyText = null },
        )
    }
}

@Composable
private fun ChatRevertConversationDialog(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    targetIndex: Int,
    resolvedIsCloud: Boolean,
    isCloudRelay: Boolean,
    hostNameInSentences: String,
    longTextLineLimit: Int,
    dialogState: ChatDialogUiState,
    scope: CoroutineScope,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    var revertPreview by remember(activeCascadeId, targetIndex) { mutableStateOf<RevertPreviewResult?>(null) }
    var isLoadingRevertPreview by remember(activeCascadeId, targetIndex) { mutableStateOf(true) }
    LaunchedEffect(activeCascadeId, targetIndex) {
        isLoadingRevertPreview = true
        try {
            revertPreview = coordinator.fetchRevertPreviewForUserMessage(
                cascadeId = activeCascadeId,
                userStepIndex = targetIndex,
                isCloudOverride = resolvedIsCloud,
                instanceUuidOverride = activeSummary?.originInstanceUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            revertPreview = RevertPreviewResult(
                errorMessage = t.message?.takeIf { it.isNotBlank() } ?: "Unknown error",
                supportsConversationOnly = true,
                isDerivedLocally = true,
            )
        } finally {
            isLoadingRevertPreview = false
        }
    }
    val supportsConversationOnly = revertPreview?.supportsConversationOnly ?: true
    val effectiveConversationOnly = if (supportsConversationOnly) dialogState.revertConversationOnlyPref else false

    val revertWords = AlertWords.revertConversation(lang)
    PocketIonModalDialog(
        title = revertWords.title,
        onDismiss = { dialogState.pendingRevertStepIndex = null },
        dialogTestTag = "dialog-confirm-user-revert",
        actions = {
            PocketIonConfirmActions(
                confirmText = revertWords.action,
                isDestructive = true,
                onDismiss = { dialogState.pendingRevertStepIndex = null },
                cancelTestTag = "btn-cancel-user-revert",
                confirmTestTag = "btn-confirm-user-revert",
                onConfirm = {
                    dialogState.pendingRevertStepIndex = null
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.revertToUserMessage(
                                cascadeId = activeCascadeId,
                                userStepIndex = targetIndex,
                                conversationOnly = effectiveConversationOnly,
                                isCloudOverride = resolvedIsCloud,
                                instanceUuidOverride = activeSummary?.originInstanceUuid,
                                longTextLimit = longTextLineLimit,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Error surfaced via chatStore.stepLoadErrorText
                        }
                    }
                },
            )
        },
    ) {
        PocketIonDialogText(revertWords.message)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(style.radii.md12))
                .background(colors.surfaceElevated)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(style.radii.md12))
                .padding(horizontal = style.spacing.s12, vertical = style.spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = style.spacing.s8)) {
                Text(
                    text = tr("Revert file changes", "同时还原文件改动"),
                    style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.inkReading,
                )
                if (!supportsConversationOnly) {
                    Text(
                        text = tr(
                            "To undo only the conversation, update Antigravity on your computer to 2.15 or later.",
                            "如需仅回退对话，请将电脑上的 Antigravity 更新到 2.15 或更高版本。",
                        ),
                        style = style.typography.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
            }
            PocketIonSwitch(
                checked = !effectiveConversationOnly,
                onCheckedChange = { revertFiles ->
                    if (supportsConversationOnly) {
                        dialogState.revertConversationOnlyPref = !revertFiles
                    }
                },
                enabled = supportsConversationOnly,
                modifier = Modifier.testTag("toggle-revert-files"),
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(style.spacing.s6),
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (effectiveConversationOnly) 0.45f else 1f),
        ) {
            if (isLoadingRevertPreview) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
                ) {
                    PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp)
                    Text(
                        text = tr("Checking affected files…", "正在检查受影响的文件…"),
                        style = style.typography.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
            } else {
                val preview = revertPreview
                val problem = revertPreviewProblem(preview?.errorMessage, hostNameInSentences, lang, isCloudRelay)
                if (problem != null) {
                    Text(
                        text = problem,
                        style = style.typography.bodyMedium,
                        color = colors.slotAmberText,
                    )
                }
                val files = preview?.files.orEmpty()
                if (files.isEmpty()) {
                    if (problem == null) {
                        Text(
                            text = tr("No file changes to revert", "没有要还原的文件改动"),
                            style = style.typography.bodyMedium,
                            color = colors.inkMuted,
                        )
                    }
                } else {
                    Text(
                        text = tr("Affected files (${files.size})", "受影响的文件（${files.size}）"),
                        style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkSecondary,
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(style.spacing.s6),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        files.forEach { file ->
                            val badgeSlot = when (file.actionType) {
                                RevertCodeActionType.CREATE -> PocketIonAccentSlot.EMERALD
                                RevertCodeActionType.DELETE -> PocketIonAccentSlot.CORAL
                                RevertCodeActionType.MODIFY, RevertCodeActionType.UNSPECIFIED -> PocketIonAccentSlot.ION_BLUE
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(style.radii.md12))
                                    .background(colors.surfaceElevated)
                                    .padding(horizontal = style.spacing.s12, vertical = style.spacing.s6),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
                            ) {
                                AntigravityFileIcon(
                                    path = file.displayPath,
                                    size = style.iconSizes.row,
                                )
                                Text(
                                    text = file.displayPath,
                                    style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (file.additions > 0 || file.deletions > 0) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(style.spacing.s4)) {
                                        if (file.additions > 0) {
                                            Text(
                                                text = "+${file.additions}",
                                                style = style.typography.mono12,
                                                color = colors.diffAdditionText,
                                            )
                                        }
                                        if (file.deletions > 0) {
                                            Text(
                                                text = "\u2212${file.deletions}",
                                                style = style.typography.mono12,
                                                color = colors.diffDeletionText,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = file.actionType.localizedBadge(lang),
                                    style = style.typography.labelSmall,
                                    color = badgeSlot.textColor(colors),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(badgeSlot.androidIconBoxFill(colors))
                                        .padding(horizontal = style.spacing.s6, vertical = style.spacing.s2),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatRenameConversationDialog(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    dialogState: ChatDialogUiState,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val trimmedDraft = dialogState.renameDraftTitle.trim()
    PocketIonModalDialog(
        title = UeWords.renameConversation(lang),
        onDismiss = { dialogState.isRenameDialogVisible = false },
        dialogTestTag = "dialog-rename-conversation",
        actions = {
            PocketIonConfirmActions(
                confirmText = tr("Save", "保存"),
                isConfirmEnabled = trimmedDraft.isNotEmpty(),
                onConfirm = {
                    coordinator.renameConversation(activeCascadeId, trimmedDraft)
                    dialogState.isRenameDialogVisible = false
                },
                onDismiss = { dialogState.isRenameDialogVisible = false },
                cancelTestTag = "chat-rename-dialog-cancel",
                confirmTestTag = "chat-rename-dialog-save",
            )
        },
    ) {
        OutlinedTextField(
            value = dialogState.renameDraftTitle,
            onValueChange = { dialogState.renameDraftTitle = it },
            singleLine = true,
            placeholder = {
                Text(
                    text = UeWords.conversationName(lang),
                    color = colors.inkMuted,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat-rename-dialog-input"),
            shape = RoundedCornerShape(style.radii.md12),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceWell,
                unfocusedContainerColor = colors.surfaceWell,
                focusedBorderColor = colors.slotIonBlue,
                unfocusedBorderColor = colors.cardBorder,
                focusedTextColor = colors.inkReading,
                unfocusedTextColor = colors.inkReading,
                cursorColor = colors.slotIonBlue,
            ),
        )
    }
}

@Composable
private fun ChatLocationSheetOverlay(
    coordinator: AntigravityCoreCoordinator,
    activeSummary: CascadeSummary?,
    matchedHostForPopover: RemoteHostInstance?,
    computerName: String,
    resolvedIsCloud: Boolean,
    displayHeaderProject: String,
    workspacePathForPopover: String,
    branchForPopover: String,
    onReconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shownHostStatus = rememberShownHostStatus(coordinator)
    val computerId = activeSummary?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: matchedHostForPopover?.takeIf { it.hostname.equals(computerName, ignoreCase = true) }?.instanceId
    val scopeOfComputer = if (resolvedIsCloud) {
        AgentsHostFilterScope.AntigravityCloud
    } else {
        AgentsHostFilterScope.LocalHost(computerId.orEmpty(), computerName)
    }
    ChatLocationSheet(
        coordinator = coordinator,
        location = ChatLocation(
            computer = computerName,
            computerId = computerId,
            state = shownHostStatus(scopeOfComputer).place,
            isCloud = resolvedIsCloud,
            project = displayHeaderProject,
            path = workspacePathForPopover,
            branch = branchForPopover,
        ),
        onReconnect = onReconnect,
        onDismiss = onDismiss,
    )
}

@Composable
private fun ChatFeedbackSheetOverlay(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    draftState: ChatDraftInputState,
    dialogState: ChatDialogUiState,
) {
    val lastErrCode by coordinator.lastRecordedErrorCode.collectAsStateWithLifecycle()
    val lastErrTs by coordinator.lastRecordedErrorEpochMs.collectAsStateWithLifecycle()
    val activeHost = connectionState.activeHost
    val connLabel = when {
        !connectionState.hasPairedBackend -> "Offline"
        activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> "Cloud relay"
        else -> "LAN"
    }
    val feedbackUriHandler = LocalUriHandler.current
    FeedbackIssueSheet(
        environment = FeedbackEnvironmentSnapshot(
            deviceModel = Build.MODEL ?: "Android",
            osVersion = "Android ${Build.VERSION.RELEASE ?: ""}".trim(),
            appVersion = BuildConfig.VERSION_NAME,
            appBuild = BuildConfig.VERSION_CODE.toString(),
            desktopVersion = activeHost?.version,
            connectionLabel = connLabel,
            lastErrorCode = lastErrCode,
        ),
        lastErrorAtMs = lastErrTs,
        initialTitle = dialogState.feedbackInitialTitle,
        onCompleted = { outcome ->
            draftState.updateDraft(ComposerDraft.EMPTY)
            draftState.hasPendingLocalEdit = false
            coordinator.chatStore.setDraft(ComposerDraft.EMPTY)
            when (outcome) {
                is FeedbackSubmissionOutcome.Posted -> {
                    coordinator.postActionFeedback(
                        ActionFeedback.feedbackPosted(
                            id = "feedback-posted-${outcome.issue.number}",
                            issueNumber = outcome.issue.number,
                        ),
                    ) {
                        runCatching { feedbackUriHandler.openUri(outcome.issue.htmlUrl) }
                    }
                }
                is FeedbackSubmissionOutcome.OpenedInBrowser -> {
                    if (outcome.bodyCopiedSeparately) {
                        coordinator.postActionFeedback(
                            ActionFeedback.feedbackBodyCopied(
                                id = "feedback-body-copied",
                            ),
                        )
                    }
                }
            }
        },
        onDismiss = {
            dialogState.isFeedbackSheetOpen = false
        },
    )
}

@Composable
private fun ChatCompatUpdateGuideSheetHost(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    stepLoadErrorText: String?,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
) {
    val lang = LocalAppLanguage.current
    val latestAppUpdate by coordinator.latestAppUpdateResult.collectAsStateWithLifecycle()
    val compatSheetAssessment = remember(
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
    DesktopCompatUpdateGuideSheet(
        assessment = compatSheetAssessment,
        hostName = ComputerWords.label(connectionState.activeHost?.hostname, lang),
        appVersion = BuildConfig.VERSION_NAME,
        lang = lang,
        onDismiss = onDismiss,
        onRetryCheck = {
            scope.launch { coordinator.reconnectNow() }
        },
    )
}
