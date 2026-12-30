package dev.antigravity.android.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.SettingsState
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeSummary
import androidx.compose.ui.text.TextRange
import dev.antigravity.shared.model.ActiveComposerTrigger
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionBrowseCategory
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.MentionMatchContext
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Isolated autocomplete host (`/` slash commands and `@` mentions).
 * Reads [draftState.text] inside `derivedStateOf` so outer [CascadeChatScreen] and the message
 * list never recompose on keystrokes, and defers `syncWorkspaces` + popup composition until an
 * autocomplete trigger is actually open.
 */
@Composable
internal fun BoxScope.ChatAutocompleteOverlayHost(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    settingsState: SettingsState,
    workspaceState: WorkspaceAndAutomationState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    activePendingDraft: PendingDraftConversation?,
    resolvedIsCloud: Boolean,
    isBrandNewEmpty: Boolean,
    hostNameInSentences: String,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    dialogState: ChatDialogUiState,
    chatCanvasHeightPx: IntState,
    scope: CoroutineScope,
    onHideKeyboard: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenConversation: (String) -> Unit,
) {
    val activeTrigger by remember(activeCascadeId) {
        derivedStateOf {
            val snap = draftState.draft.toInlineTextSnapshot()
            ComposerDraft.activeTriggerInInlineText(snap, draftState.selection.end)
        }
    }

    val chatSlashMatches by remember(
        activeCascadeId,
        autocompleteState.isSlashPopupDismissed,
        autocompleteState.isSlashPopupForced,
        resolvedIsCloud,
        isBrandNewEmpty,
        settingsState.customizations,
        settingsState.hasLiveCustomizationsCatalog,
        settingsState.liveSlashCommands,
        connectionState.hasPairedBackend,
        connectionState.isConnected,
    ) {
        derivedStateOf {
            if (autocompleteState.isSlashPopupDismissed) {
                emptyList()
            } else {
                val trigger = activeTrigger
                if (!autocompleteState.isSlashPopupForced && trigger !is ActiveComposerTrigger.Slash) {
                    emptyList()
                } else {
                    val snap = draftState.draft.toInlineTextSnapshot()
                    val filterDraft = if (autocompleteState.isSlashPopupForced) {
                        val prefix = draftState.draft.plainText.trimEnd()
                        if (prefix.isEmpty()) "/" else "$prefix /"
                    } else {
                        val slashTrigger = trigger as ActiveComposerTrigger.Slash
                        ComposerDraft.copyTextInInlineText(snap, 0, slashTrigger.endExclusive)
                    }
                    coordinator.filteredSlashCommands(
                        draft = filterDraft,
                        isRemoteAgent = resolvedIsCloud,
                        isNewConversation = isBrandNewEmpty,
                    )
                }
            }
        }
    }

    val chatSlashQuery by remember(activeCascadeId, autocompleteState.isSlashPopupForced) {
        derivedStateOf {
            if (autocompleteState.isSlashPopupForced) {
                ""
            } else {
                (activeTrigger as? ActiveComposerTrigger.Slash)?.query.orEmpty()
            }
        }
    }
    val isChatSlashPopupOpen = !autocompleteState.isSlashPopupDismissed &&
        (autocompleteState.isSlashPopupForced || activeTrigger is ActiveComposerTrigger.Slash)

    val chatMentionContext by remember(
        activeCascadeId,
        autocompleteState.isMentionPopupDismissed,
        isChatSlashPopupOpen,
    ) {
        derivedStateOf {
            if (autocompleteState.isMentionPopupDismissed || isChatSlashPopupOpen) {
                null
            } else {
                (activeTrigger as? ActiveComposerTrigger.Mention)?.let { trigger ->
                    MentionMatchContext(
                        query = trigger.query,
                        tokenStartIndex = trigger.start,
                    )
                }
            }
        }
    }
    val isChatAutocompleteOpen = isChatSlashPopupOpen || chatMentionContext != null
    LaunchedEffect(isChatAutocompleteOpen) {
        autocompleteState.isAutocompleteVisible = isChatAutocompleteOpen
        if (isChatAutocompleteOpen) {
            dialogState.isDockedApprovalExpanded = false
        } else {
            autocompleteState.selectHighlighted = null
        }
    }

    val effectiveMentionWorkspaceUri = activeSummary?.workspaceUri?.takeIf { it.isNotBlank() }
        ?: activePendingDraft?.workspaceUri?.takeIf { it.isNotBlank() }
        ?: ""
    val effectiveMentionOriginUuid = activeSummary?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: activePendingDraft?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: (connectionState.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }

    // Loads what `@`, Files, Folders, and `/` show first, once the keyboard has settled.
    LaunchedEffect(
        resolvedIsCloud,
        connectionState.isConnected,
        effectiveMentionWorkspaceUri,
        effectiveMentionOriginUuid,
    ) {
        if (resolvedIsCloud || !connectionState.isConnected) return@LaunchedEffect
        snapshotFlow { autocompleteState.isComposerInputFocused.value }.collectLatest { isFocused ->
            if (!isFocused) return@collectLatest
            delay(COMPOSER_PREWARM_DELAY_MS)
            coordinator.prewarmComposerContext(
                workspaceUri = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() },
                isCloudSession = resolvedIsCloud,
                instanceUuidOverride = effectiveMentionOriginUuid,
            )
        }
    }

    if (isChatAutocompleteOpen) {
        ChatAutocompleteActivePopup(
            coordinator = coordinator,
            connectionState = connectionState,
            settingsState = settingsState,
            workspaceState = workspaceState,
            activeCascadeId = activeCascadeId,
            activeSummary = activeSummary,
            resolvedIsCloud = resolvedIsCloud,
            hostNameInSentences = hostNameInSentences,
            effectiveMentionWorkspaceUri = effectiveMentionWorkspaceUri,
            effectiveMentionOriginUuid = effectiveMentionOriginUuid,
            isChatSlashPopupOpen = isChatSlashPopupOpen,
            chatSlashMatches = chatSlashMatches,
            chatSlashQuery = chatSlashQuery,
            chatMentionContext = chatMentionContext,
            draftState = draftState,
            autocompleteState = autocompleteState,
            dialogState = dialogState,
            chatCanvasHeightPx = chatCanvasHeightPx,
            scope = scope,
            onHideKeyboard = onHideKeyboard,
            onOpenModelAndMode = onOpenModelAndMode,
            onOpenPermissionsPreset = onOpenPermissionsPreset,
            onOpenCustomizations = onOpenCustomizations,
            onOpenConversation = onOpenConversation,
        )
    } else if (autocompleteState.isSearchingMentionHostFiles ||
        autocompleteState.mentionHostSearchResult != WorkspaceFileSearchResult.empty
    ) {
        LaunchedEffect(Unit) {
            autocompleteState.isSearchingMentionHostFiles = false
            autocompleteState.mentionHostSearchResult = WorkspaceFileSearchResult.empty
            autocompleteState.mentionBrowseFilter = null
        }
    }
}

@Composable
private fun BoxScope.ChatAutocompleteActivePopup(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    settingsState: SettingsState,
    workspaceState: WorkspaceAndAutomationState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    resolvedIsCloud: Boolean,
    hostNameInSentences: String,
    effectiveMentionWorkspaceUri: String,
    effectiveMentionOriginUuid: String?,
    isChatSlashPopupOpen: Boolean,
    chatSlashMatches: List<SlashCommandItem>,
    chatSlashQuery: String,
    chatMentionContext: MentionMatchContext?,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    dialogState: ChatDialogUiState,
    chatCanvasHeightPx: IntState,
    scope: CoroutineScope,
    onHideKeyboard: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenConversation: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    LaunchedEffect(
        isChatSlashPopupOpen,
        resolvedIsCloud,
        connectionState.isConnected,
        activeCascadeId,
        effectiveMentionWorkspaceUri,
        effectiveMentionOriginUuid,
    ) {
        val wsUris = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
        if (isChatSlashPopupOpen && !resolvedIsCloud && !connectionState.isConnected) {
            coordinator.showSavedSlashCommands(
                workspaceUris = wsUris,
                instanceUuidOverride = effectiveMentionOriginUuid,
            )
        } else if (isChatSlashPopupOpen &&
            !coordinator.isVerificationMode &&
            !resolvedIsCloud &&
            coordinator.needsSlashCommandsRefresh(
                workspaceUris = wsUris,
                instanceUuidOverride = effectiveMentionOriginUuid,
            )
        ) {
            try {
                coordinator.refreshSlashCommands(
                    workspaceUris = wsUris,
                    cascadeId = activeCascadeId.takeIf {
                        it.isNotBlank() && !it.startsWith("cas-") && !it.startsWith("cascade-new-")
                    },
                    instanceUuidOverride = effectiveMentionOriginUuid,
                    force = false,
                    userInitiated = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    val chatCanvasHeight = with(LocalDensity.current) { chatCanvasHeightPx.intValue.toDp() }
    val chatPopupMaxHeight = (chatCanvasHeight - style.spacing.s16).coerceAtLeast(120.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (isChatSlashPopupOpen) {
                    autocompleteState.isSlashPopupDismissed = true
                    autocompleteState.isSlashPopupForced = false
                } else {
                    autocompleteState.isMentionPopupDismissed = true
                }
            }
            .testTag("chat-autocomplete-dismiss-backdrop"),
    )

    if (isChatSlashPopupOpen) {
        fun pickCommand(command: SlashCommandItem) {
            val ref = ComposerNameRef.fromSlashCommand(command)
            val snap = draftState.draft.toInlineTextSnapshot()
            val trigger = ComposerDraft.activeTriggerInInlineText(snap, draftState.selection.end)
            val res = if (trigger is ActiveComposerTrigger.Slash) {
                ComposerDraft.pickingInInlineText(snap, trigger.start, trigger.endExclusive, ref)
            } else {
                ComposerDraft.insertingFromSheetInInlineText(
                    snap,
                    draftState.selection.end,
                    draftState.hasTouched,
                    ref,
                )
            }
            draftState.updateDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
            coordinator.chatStore.setDraft(res.draft)
        }
        val canRetryChatSlash = !resolvedIsCloud &&
            !coordinator.isVerificationMode &&
            connectionState.isConnected &&
            !settingsState.isRefreshingSlashCommands &&
            (settingsState.liveSlashCommands.isNullOrEmpty() || coordinator.isLastSlashCommandsFetchIncomplete())
        SlashCommandAutocompletePopup(
            commands = chatSlashMatches,
            maxHeight = chatPopupMaxHeight,
            query = chatSlashQuery,
            isLoading = !resolvedIsCloud && settingsState.isRefreshingSlashCommands,
            onRetry = if (canRetryChatSlash) {
                {
                    val wsUris = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
                    val cleanCid = activeCascadeId.takeIf {
                        it.isNotBlank() && !it.startsWith("cas-") && !it.startsWith("cascade-new-")
                    }
                    scope.launch {
                        try {
                            coordinator.refreshSlashCommands(
                                workspaceUris = wsUris,
                                cascadeId = cleanCid,
                                instanceUuidOverride = effectiveMentionOriginUuid,
                                force = true,
                                userInitiated = true,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                        }
                    }
                }
            } else {
                null
            },
            onSelectCommand = { cmd ->
                autocompleteState.isSlashPopupForced = false
                val handled = !cmd.insertsDraftOnSelection && handleChatClientSlashAction(
                    coordinator = coordinator,
                    cmd = cmd,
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
                if (!handled) {
                    pickCommand(cmd)
                }
            },
            onTopCommandChanged = { topCmd ->
                autocompleteState.selectHighlighted = topCmd?.let { cmd ->
                    {
                        autocompleteState.isSlashPopupForced = false
                        val handled = !cmd.insertsDraftOnSelection && handleChatClientSlashAction(
                            coordinator = coordinator,
                            cmd = cmd,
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
                        if (!handled) {
                            pickCommand(cmd)
                        }
                        true
                    }
                }
            },
            onDismiss = {
                autocompleteState.isSlashPopupDismissed = true
                autocompleteState.isSlashPopupForced = false
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s8),
        )
    } else if (chatMentionContext != null) {
        val syncWorkspaces by remember(coordinator) {
            coordinator.syncState.map { it.workspaces }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(
            initialValue = remember(coordinator) { coordinator.syncState.value.workspaces },
        )
        LaunchedEffect(
            chatMentionContext.query,
            effectiveMentionWorkspaceUri,
            resolvedIsCloud,
            effectiveMentionOriginUuid,
            autocompleteState.mentionSearchRetryNonce,
        ) {
            if (resolvedIsCloud) {
                autocompleteState.isSearchingMentionHostFiles = false
                autocompleteState.mentionHostSearchResult = WorkspaceFileSearchResult.empty
                if (autocompleteState.mentionBrowseFilter == MentionBrowseCategory.PLUGINS) {
                    autocompleteState.mentionBrowseFilter = null
                }
                return@LaunchedEffect
            }
            autocompleteState.isSearchingMentionHostFiles = true
            val searchScope = effectiveMentionWorkspaceUri to effectiveMentionOriginUuid
            if (autocompleteState.mentionSearchScope != searchScope) {
                autocompleteState.mentionSearchScope = searchScope
                autocompleteState.mentionHostSearchResult = WorkspaceFileSearchResult.empty
            }
            autocompleteState.mentionHostSearchResult = try {
                coordinator.searchWorkspaceFilesForMentionWithProgress(
                    query = chatMentionContext.query,
                    workspaceUri = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() },
                    isCloudSession = resolvedIsCloud,
                    instanceUuidOverride = effectiveMentionOriginUuid,
                    previousFiles = autocompleteState.mentionHostSearchResult.files,
                    typingDebounceMs = if (chatMentionContext.query.isEmpty()) 0L else 180L,
                    onPartialResult = { autocompleteState.mentionHostSearchResult = it },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                WorkspaceFileSearchResult(
                    files = autocompleteState.mentionHostSearchResult.files,
                    errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(err),
                )
            }
            autocompleteState.isSearchingMentionHostFiles = false
        }
        val chatMentionCandidates = remember(
            chatMentionContext,
            resolvedIsCloud,
            effectiveMentionWorkspaceUri,
            autocompleteState.mentionHostSearchResult,
            autocompleteState.mentionBrowseFilter,
            syncWorkspaces,
            settingsState.customizations,
            workspaceState.contextCandidates,
        ) {
            coordinator.filteredMentionCandidates(
                query = chatMentionContext.query,
                isCloudSession = resolvedIsCloud,
                workspaceUri = effectiveMentionWorkspaceUri,
                hostSearchFiles = autocompleteState.mentionHostSearchResult.files,
                activeCascadeId = activeCascadeId,
                browseFilter = null,
            )
        }
        fun pickMentionCandidate(candidate: ContextCandidateItem) {
            val ref = ComposerNameRef.fromMentionCandidate(candidate, workspaceUri = effectiveMentionWorkspaceUri)
            val snap = draftState.draft.toInlineTextSnapshot()
            val trigger = ComposerDraft.activeTriggerInInlineText(snap, draftState.selection.end)
            val res = if (trigger is ActiveComposerTrigger.Mention) {
                ComposerDraft.pickingInInlineText(snap, trigger.start, trigger.endExclusive, ref)
            } else {
                ComposerDraft.insertingFromSheetInInlineText(
                    snap,
                    draftState.selection.end,
                    draftState.hasTouched,
                    ref,
                )
            }
            draftState.updateDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
            coordinator.chatStore.setDraft(res.draft)
        }
        MentionAutocompletePopup(
            query = chatMentionContext.query,
            candidates = chatMentionCandidates,
            isCloudSession = resolvedIsCloud,
            isSearchingHostFiles = autocompleteState.isSearchingMentionHostFiles,
            hostSearchUnsupportedMessage = autocompleteState.mentionHostSearchResult.unsupportedMessage,
            hostSearchErrorMessage = autocompleteState.mentionHostSearchResult.errorMessage,
            hostDisplayName = hostNameInSentences,
            maxHeight = chatPopupMaxHeight,
            onRetryHostSearch = { autocompleteState.mentionSearchRetryNonce += 1 },
            onSelectCandidate = { candidate ->
                pickMentionCandidate(candidate)
            },
            isGoogleDriveEnabled = isGoogleDriveEnabled,
            onSelectGoogleDrive = {
                if (isGoogleDriveEnabled) {
                    val snap = draftState.draft.toInlineTextSnapshot()
                    val trigger = ComposerDraft.activeTriggerInInlineText(snap, draftState.selection.end)
                    val res = if (trigger is ActiveComposerTrigger.Mention) {
                        val stripped = snap.text.removeRange(trigger.start, trigger.endExclusive)
                        val delta = -(trigger.endExclusive - trigger.start)
                        val newSpans = snap.spans.mapNotNull { span ->
                            when {
                                span.endExclusive <= trigger.start -> span
                                span.start >= trigger.endExclusive -> span.copy(start = span.start + delta, endExclusive = span.endExclusive + delta)
                                else -> null
                            }
                        }
                        ComposerDraft.insertingTextInInlineText(
                            dev.antigravity.shared.model.InlineTextSnapshot(stripped, newSpans),
                            trigger.start,
                            "@drive:",
                        )
                    } else {
                        ComposerDraft.insertingTextInInlineText(snap, draftState.selection.end, "@drive:")
                    }
                    draftState.updateDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                    coordinator.chatStore.setDraft(res.draft)
                    autocompleteState.isMentionPopupDismissed = false
                } else {
                    autocompleteState.isMentionPopupDismissed = true
                    onOpenCustomizations()
                }
            },
            onTopCandidateChanged = { topCandidate ->
                autocompleteState.selectHighlighted = topCandidate?.let { candidate ->
                    {
                        pickMentionCandidate(candidate)
                        true
                    }
                }
            },
            onDismiss = { autocompleteState.isMentionPopupDismissed = true },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = style.spacing.screenHorizontal, vertical = style.spacing.s8),
        )
    }
}
