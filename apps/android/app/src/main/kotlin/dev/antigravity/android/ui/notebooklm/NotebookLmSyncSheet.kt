package dev.antigravity.android.ui.notebooklm

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.ArtifactPreviewFileProvider
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.NotebookLmArtifactClassifier
import dev.antigravity.shared.model.NotebookLmError
import dev.antigravity.shared.model.NotebookLmFormat
import dev.antigravity.shared.model.NotebookLmIncrementalScope
import dev.antigravity.shared.model.NotebookLmMarkdownImageMode
import dev.antigravity.shared.model.NotebookLmNoteDocument
import dev.antigravity.shared.model.NotebookLmNoteEditorHistory
import dev.antigravity.shared.model.NotebookLmQuickCleanBuilder
import dev.antigravity.shared.model.NotebookLmSavedNote
import dev.antigravity.shared.model.NotebookLmWebLinkExtractor
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.NotebookLmApiException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private enum class NotebookLmSheetStep {
    ROOT,
    PICK_NOTEBOOK,
    NEW_NOTEBOOK,
    PICK_ARTIFACTS,
    NOTE_PREVIEW,
    NOTE_READING,
}

/**
 * Single modal sheet hosting the entire Sync to NotebookLM flow (`v2-ds-notebooklm`,
 * `v2-and-notebooklm-sheet`, `v2-and-notebooklm-picker`, `v2-and-notebooklm-preview`,
 * `v2-and-notebooklm-progress-done`, `v2-and-notebooklm-connect`, `v2-ios-notebooklm-errors`).
 *
 * Uses one [PocketIonModalSheet] with in-sheet `page` transitions (never a sheet over a sheet).
 */
@Composable
fun NotebookLmSyncSheet(
    coordinator: AntigravityCoreCoordinator,
    cascadeId: String,
    conversationTitle: String,
    steps: List<CascadeStep>,
    artifacts: List<ArtifactSnapshot>,
    isHostOffline: Boolean,
    hostDisplayName: String,
    computerNames: List<String>,
    onDismiss: () -> Unit,
    preselectedArtifactPath: String? = null,
    openSavedNoteDirectly: Boolean = false,
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()

    val connectedEmail by NotebookLmAuthClient.connectedEmail.collectAsStateWithLifecycle()
    val jobsByCascade by NotebookLmSyncController.jobsByCascade.collectAsStateWithLifecycle()
    val notebooks by NotebookLmSyncController.notebooks.collectAsStateWithLifecycle()
    val isLoadingNotebooks by NotebookLmSyncController.isLoadingNotebooks.collectAsStateWithLifecycle()
    val notebooksError by NotebookLmSyncController.notebooksError.collectAsStateWithLifecycle()

    val activeJob = jobsByCascade[cascadeId]

    LaunchedEffect(Unit) {
        NotebookLmAuthClient.refreshState(context)
    }
    DisposableEffect(cascadeId) {
        NotebookLmSyncController.markSheetOpen(cascadeId, true)
        onDispose { NotebookLmSyncController.markSheetOpen(cascadeId, false) }
    }

    var prefs by remember { mutableStateOf(NotebookLmAuthClient.loadPreferences(context)) }
    var lastSavedNote by remember(cascadeId) {
        mutableStateOf(NotebookLmAuthClient.loadSavedNote(context, cascadeId))
    }

    val classifiedArtifacts = remember(artifacts) {
        artifacts.map { NotebookLmArtifactClassifier.classify(it) }
    }
    var selectedArtifactPaths by remember(cascadeId, preselectedArtifactPath, classifiedArtifacts) {
        val initial = if (preselectedArtifactPath != null) {
            setOf(preselectedArtifactPath)
        } else {
            classifiedArtifacts.filter { it.isSelectable && it.defaultSelected }.map { it.artifactPath }.toSet()
        }
        mutableStateOf(initial)
    }
    var selectedFormat by remember { mutableStateOf(prefs.selectedFormat) }
    var selectedNotebookName by remember { mutableStateOf(prefs.defaultNotebookName) }
    var selectedNotebookTitle by remember { mutableStateOf(prefs.defaultNotebookTitle) }
    var includeConversation by remember(preselectedArtifactPath) { mutableStateOf(preselectedArtifactPath == null) }
    var incrementalScope by remember { mutableStateOf(NotebookLmIncrementalScope.ONLY_NEW) }
    var markdownImageMode by remember { mutableStateOf(NotebookLmMarkdownImageMode.MERGED_INTO_NOTE) }
    var includeWebLinks by remember(preselectedArtifactPath) { mutableStateOf(preselectedArtifactPath == null) }
    var previewEveryTime by remember { mutableStateOf(prefs.previewEveryTime) }
    var activeStep by remember(openSavedNoteDirectly) {
        mutableStateOf(
            if (openSavedNoteDirectly && lastSavedNote != null) NotebookLmSheetStep.NOTE_READING else NotebookLmSheetStep.ROOT,
        )
    }
    var notebookSearch by remember { mutableStateOf("") }
    var newNotebookTitle by remember(conversationTitle) { mutableStateOf(conversationTitle) }
    var isCreatingNotebook by remember { mutableStateOf(false) }
    var newNotebookError by remember { mutableStateOf<String?>(null) }
    var isConnecting by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<NotebookLmError?>(null) }
    var customClientIdInput by remember { mutableStateOf(NotebookLmAuthClient.customClientId(context)) }
    var editorHistory by remember { mutableStateOf<NotebookLmNoteEditorHistory?>(null) }
    var readingEditedAfterSync by remember { mutableStateOf(false) }
    var pendingResumeFrom401Preview by remember { mutableStateOf(false) }

    // Load notebooks when connected
    LaunchedEffect(connectedEmail) {
        if (!connectedEmail.isNullOrBlank()) {
            isConnecting = false
            authError = null
            val res = NotebookLmSyncController.loadNotebooks(context)
            res.onSuccess { list ->
                if (selectedNotebookName.isNullOrBlank() && list.isNotEmpty()) {
                    val picked = list.first()
                    selectedNotebookName = picked.name
                    selectedNotebookTitle = picked.displayName
                }
            }.onFailure { err ->
                val apiErr = (err as? NotebookLmApiException)?.apiError
                if (apiErr is NotebookLmError.WorkspaceAccountNotSupported ||
                    apiErr is NotebookLmError.AccountNotInitialized
                ) {
                    authError = apiErr
                }
            }
            if (pendingResumeFrom401Preview && activeJob?.phase == NotebookLmJobPhase.AWAITING_PREVIEW) {
                pendingResumeFrom401Preview = false
                val doc = editorHistory?.current ?: activeJob.draftDocument
                if (doc != null) {
                    NotebookLmSyncController.pushPreparedNote(context, coordinator, cascadeId, doc, language)
                    activeStep = NotebookLmSheetStep.ROOT
                }
            }
        }
    }

    // Automatically open Preview when a distill-and-preview job finishes writing
    LaunchedEffect(activeJob?.phase) {
        val job = activeJob ?: return@LaunchedEffect
        if (job.phase == NotebookLmJobPhase.AWAITING_PREVIEW && job.draftDocument != null) {
            editorHistory = NotebookLmNoteEditorHistory(job.draftDocument)
            activeStep = NotebookLmSheetStep.NOTE_PREVIEW
        } else if (job.phase == NotebookLmJobPhase.DONE || job.phase == NotebookLmJobPhase.PARTLY_SYNCED) {
            lastSavedNote = NotebookLmAuthClient.loadSavedNote(context, cascadeId)
        }
    }

    // Initialize editor history when opening directly in Reading mode
    LaunchedEffect(openSavedNoteDirectly, lastSavedNote) {
        if (openSavedNoteDirectly && lastSavedNote != null && editorHistory == null) {
            editorHistory = NotebookLmNoteEditorHistory(lastSavedNote!!.document)
            readingEditedAfterSync = lastSavedNote!!.editedAfterSync
        }
    }

    val afterStep = if (lastSavedNote != null && incrementalScope == NotebookLmIncrementalScope.ONLY_NEW) {
        lastSavedNote?.syncedUpToStepIndex
    } else {
        null
    }
    val totalTurns = remember(steps) { NotebookLmQuickCleanBuilder.countConversationTurns(steps) }
    val newTurns = remember(steps, lastSavedNote) {
        val upTo = lastSavedNote?.syncedUpToStepIndex ?: return@remember 0
        NotebookLmQuickCleanBuilder.countConversationTurns(steps, afterStepIndex = upTo)
    }
    val extractedLinks = remember(steps, afterStep) {
        NotebookLmWebLinkExtractor.extractFromSteps(steps, afterStepIndex = afterStep)
    }
    val selectedArtifacts = remember(classifiedArtifacts, selectedArtifactPaths) {
        classifiedArtifacts.filter { it.isSelectable && it.artifactPath in selectedArtifactPaths }
    }
    val selectedArtifactNamesSummary = remember(selectedArtifacts) {
        selectedArtifacts.joinToString(", ") { it.displayName }
    }

    fun openExternalNotebookLm() {
        val url = selectedNotebookName
            ?.substringAfter("notebooks/", "")
            ?.takeIf { it.isNotBlank() }
            ?.let { "https://notebooklm.google.com/notebook/$it" }
            ?: "https://notebooklm.google.com/"
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun shareDocumentAsPdf(doc: NotebookLmNoteDocument, images: Map<String, ByteArray> = emptyMap()) {
        scope.launch {
            val pdfBytes = NotebookLmDocumentConverter.renderNoteToPdf(doc, images)
            val safeFile = "${doc.title.take(48).ifBlank { "note" }}.pdf"
            val file = ArtifactPreviewFileProvider.writeShareableFile(context, safeFile, pdfBytes)
            val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooserTitle = if (language == AppLanguage.ZH_HANS) "分享" else "Share"
            runCatching { context.startActivity(Intent.createChooser(send, chooserTitle)) }
        }
    }

    fun shareFallbackQuickCleanPdf() {
        val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val doc = NotebookLmQuickCleanBuilder.build(
            conversationTitle = conversationTitle,
            dateIso = dateIso,
            steps = steps,
            computerNames = computerNames,
        )
        shareDocumentAsPdf(doc)
    }

    fun launchSyncOrPreview() {
        val nbName = selectedNotebookName ?: return
        val nbTitle = selectedNotebookTitle ?: nbName
        NotebookLmAuthClient.updatePreferences(context) { p ->
            p.copy(
                defaultNotebookName = nbName,
                defaultNotebookTitle = nbTitle,
                selectedFormat = selectedFormat,
                previewEveryTime = previewEveryTime,
            )
        }
        NotebookLmSyncController.startSyncJob(
            context = context,
            coordinator = coordinator,
            cascadeId = cascadeId,
            conversationTitle = conversationTitle,
            steps = steps,
            format = selectedFormat,
            notebookName = nbName,
            notebookTitle = nbTitle,
            includeConversation = includeConversation,
            incrementalScope = incrementalScope,
            syncedUpToStepIndex = lastSavedNote?.syncedUpToStepIndex,
            selectedArtifacts = selectedArtifacts,
            markdownImageMode = markdownImageMode,
            selectedWebLinks = if (includeWebLinks) extractedLinks else emptyList(),
            previewBeforeSend = previewEveryTime,
            language = language,
            computerNames = computerNames,
        )
    }

    val isConnected = !connectedEmail.isNullOrBlank()
    val effectiveError: NotebookLmError? = authError ?: activeJob?.takeIf { it.phase == NotebookLmJobPhase.FAILED }?.error
    val isSignedOutOnPreview = activeStep == NotebookLmSheetStep.NOTE_PREVIEW &&
        (effectiveError is NotebookLmError.SignedOut || !isConnected)
    val showProgressRoot = activeStep == NotebookLmSheetStep.ROOT &&
        activeJob != null &&
        activeJob.phase != NotebookLmJobPhase.AWAITING_PREVIEW &&
        activeJob.phase != NotebookLmJobPhase.FAILED &&
        effectiveError == null
    val showErrorRoot = activeStep == NotebookLmSheetStep.ROOT && effectiveError != null

    val hasSomethingIncluded = includeConversation || selectedArtifacts.isNotEmpty() || (includeWebLinks && extractedLinks.isNotEmpty())
    val canStartSync = !selectedNotebookName.isNullOrBlank() &&
        hasSomethingIncluded &&
        !(isHostOffline && selectedFormat.isAiDistill)

    val sheetKind = if (activeStep == NotebookLmSheetStep.ROOT) SheetKind.Short else SheetKind.List

    val pageContent: (@Composable () -> Unit)? = when (activeStep) {
        NotebookLmSheetStep.ROOT -> null
        NotebookLmSheetStep.PICK_NOTEBOOK -> {
            {
                NotebookLmNotebookPickerPage(
                    language = language,
                    notebooks = notebooks,
                    selectedNotebookName = selectedNotebookName,
                    isLoading = isLoadingNotebooks,
                    errorMessage = notebooksError?.let { UeWords.didntAnswer(UeWords.notebookApp(language), language) },
                    searchQuery = notebookSearch,
                    onSearchQueryChange = { notebookSearch = it },
                    onSelectNotebook = { nb ->
                        selectedNotebookName = nb.name
                        selectedNotebookTitle = nb.displayName
                        authError = null
                        if (activeJob?.error is NotebookLmError.NotebookFull) {
                            NotebookLmSyncController.clearJob(cascadeId)
                        }
                        NotebookLmAuthClient.updatePreferences(context) { p ->
                            p.copy(defaultNotebookName = nb.name, defaultNotebookTitle = nb.displayName)
                        }
                        activeStep = NotebookLmSheetStep.ROOT
                    },
                    onOpenNewNotebook = {
                        newNotebookTitle = conversationTitle
                        newNotebookError = null
                        activeStep = NotebookLmSheetStep.NEW_NOTEBOOK
                    },
                    onRetry = { scope.launch { NotebookLmSyncController.loadNotebooks(context) } },
                    onBack = { activeStep = NotebookLmSheetStep.ROOT },
                    relativeTimeFormatter = { ts -> formatRelativeAgo(ts, language) },
                    shortDateFormatter = { iso -> formatIsoShortDate(iso, language) },
                )
            }
        }

        NotebookLmSheetStep.NEW_NOTEBOOK -> {
            {
                NotebookLmNewNotebookPage(
                    language = language,
                    titleInput = newNotebookTitle,
                    isCreating = isCreatingNotebook,
                    errorText = newNotebookError,
                    onTitleChange = { newNotebookTitle = it },
                    onCreate = {
                        val trimmed = newNotebookTitle.trim()
                        if (trimmed.isEmpty() || isCreatingNotebook) return@NotebookLmNewNotebookPage
                        isCreatingNotebook = true
                        newNotebookError = null
                        scope.launch {
                            val res = NotebookLmSyncController.createNotebook(context, trimmed)
                            isCreatingNotebook = false
                            res.onSuccess { nb ->
                                selectedNotebookName = nb.name
                                selectedNotebookTitle = nb.displayName
                                activeStep = NotebookLmSheetStep.ROOT
                            }.onFailure { err ->
                                val apiErr = (err as? NotebookLmApiException)?.apiError
                                if (apiErr != null) {
                                    authError = apiErr
                                    activeStep = NotebookLmSheetStep.ROOT
                                } else {
                                    newNotebookError = err.message
                                }
                            }
                        }
                    },
                    onBack = { activeStep = NotebookLmSheetStep.PICK_NOTEBOOK },
                )
            }
        }

        NotebookLmSheetStep.PICK_ARTIFACTS -> {
            {
                NotebookLmArtifactsPickerPage(
                    language = language,
                    artifacts = classifiedArtifacts,
                    selectedPaths = selectedArtifactPaths,
                    markdownImageMode = markdownImageMode,
                    onSelectMarkdownImageMode = { markdownImageMode = it },
                    onToggleArtifact = { path ->
                        selectedArtifactPaths = if (path in selectedArtifactPaths) {
                            selectedArtifactPaths - path
                        } else {
                            selectedArtifactPaths + path
                        }
                    },
                    onBack = { activeStep = NotebookLmSheetStep.ROOT },
                )
            }
        }

        NotebookLmSheetStep.NOTE_PREVIEW -> {
            {
                val hist = editorHistory ?: NotebookLmNoteEditorHistory(
                    activeJob?.draftDocument ?: NotebookLmNoteDocument(title = conversationTitle, blocks = emptyList()),
                )
                NotebookLmNoteEditorPage(
                    language = language,
                    mode = NotebookLmNoteViewMode.PREVIEW,
                    format = activeJob?.format ?: selectedFormat,
                    notebookTitle = activeJob?.notebookTitle ?: selectedNotebookTitle.orEmpty(),
                    history = hist,
                    goesWithItSummary = activeJob?.extraSourcesSummary.orEmpty(),
                    previewEveryTime = previewEveryTime,
                    onTogglePreviewEveryTime = { enabled ->
                        previewEveryTime = enabled
                        NotebookLmAuthClient.updatePreferences(context) { it.copy(previewEveryTime = enabled) }
                    },
                    isSignedOutOnPreview = isSignedOutOnPreview,
                    imageBytesByPath = activeJob?.imageBytesByPath.orEmpty(),
                    onHistoryChange = { updated ->
                        editorHistory = updated
                    },
                    onSyncPrimary = {
                        NotebookLmSyncController.pushPreparedNote(
                            context = context,
                            coordinator = coordinator,
                            cascadeId = cascadeId,
                            document = hist.current,
                            language = language,
                        )
                        activeStep = NotebookLmSheetStep.ROOT
                    },
                    onConnectAgain = {
                        pendingResumeFrom401Preview = true
                        NotebookLmAuthClient.launchGoogleSignIn(context, forceSelectAccount = false)
                    },
                    onOpenInNotebookLm = { openExternalNotebookLm() },
                    onSharePdf = { shareDocumentAsPdf(hist.current, activeJob?.imageBytesByPath.orEmpty()) },
                    onBack = {
                        NotebookLmSyncController.cancelBeforeSend(cascadeId)
                        activeStep = NotebookLmSheetStep.ROOT
                    },
                )
            }
        }

        NotebookLmSheetStep.NOTE_READING -> {
            {
                val saved = lastSavedNote
                val doc = editorHistory?.current ?: saved?.document ?: activeJob?.draftDocument
                    ?: NotebookLmNoteDocument(title = conversationTitle, blocks = emptyList())
                val hist = editorHistory ?: NotebookLmNoteEditorHistory(doc)
                val noteMode = if (readingEditedAfterSync) {
                    NotebookLmNoteViewMode.EDITED_AFTER_SYNC
                } else {
                    NotebookLmNoteViewMode.READING
                }
                NotebookLmNoteEditorPage(
                    language = language,
                    mode = noteMode,
                    format = saved?.format ?: activeJob?.format ?: selectedFormat,
                    notebookTitle = saved?.notebookTitle ?: activeJob?.notebookTitle ?: selectedNotebookTitle.orEmpty(),
                    history = hist,
                    goesWithItSummary = "",
                    previewEveryTime = previewEveryTime,
                    onTogglePreviewEveryTime = {},
                    isSignedOutOnPreview = false,
                    imageBytesByPath = activeJob?.imageBytesByPath.orEmpty(),
                    onHistoryChange = { updated ->
                        val textChanged = updated.current != hist.current
                        editorHistory = updated
                        if (textChanged) {
                            readingEditedAfterSync = true
                            val baseSaved = saved ?: NotebookLmSavedNote(
                                cascadeId = cascadeId,
                                format = activeJob?.format ?: selectedFormat,
                                notebookName = selectedNotebookName.orEmpty(),
                                notebookTitle = selectedNotebookTitle.orEmpty(),
                                syncedAtEpochMs = System.currentTimeMillis(),
                                syncedUpToStepIndex = steps.maxOfOrNull { it.stepIndex } ?: 0,
                                document = updated.current,
                                editedAfterSync = true,
                            )
                            val updatedSaved = baseSaved.copy(document = updated.current, editedAfterSync = true)
                            lastSavedNote = updatedSaved
                            NotebookLmAuthClient.saveNote(context, updatedSaved)
                        }
                    },
                    onSyncPrimary = {
                        val nbName = saved?.notebookName?.takeIf { it.isNotBlank() } ?: selectedNotebookName ?: return@NotebookLmNoteEditorPage
                        val nbTitle = saved?.notebookTitle?.takeIf { it.isNotBlank() } ?: selectedNotebookTitle ?: nbName
                        readingEditedAfterSync = false
                        NotebookLmSyncController.pushPreparedNote(
                            context = context,
                            coordinator = coordinator,
                            cascadeId = cascadeId,
                            document = hist.current,
                            language = language,
                            notebookNameOverride = nbName,
                            notebookTitleOverride = nbTitle,
                        )
                        activeStep = NotebookLmSheetStep.ROOT
                    },
                    onConnectAgain = {
                        NotebookLmAuthClient.launchGoogleSignIn(context, forceSelectAccount = false)
                    },
                    onOpenInNotebookLm = { openExternalNotebookLm() },
                    onSharePdf = { shareDocumentAsPdf(hist.current, activeJob?.imageBytesByPath.orEmpty()) },
                    onBack = {
                        if (openSavedNoteDirectly) onDismiss() else activeStep = NotebookLmSheetStep.ROOT
                    },
                )
            }
        }
    }

    PocketIonModalSheet(
        kind = sheetKind,
        header = SheetHeader.Title(
            title = UeWords.syncTo(UeWords.notebookApp(language), language),
        ),
        onDismiss = onDismiss,
        page = pageContent,
        pinned = {
            when {
                showErrorRoot -> NotebookLmErrorFooter(
                    language = language,
                    error = effectiveError!!,
                    canConnectWithCustomClientId = customClientIdInput.trim().isNotEmpty(),
                    onSaveClientIdAndConnect = {
                        val trimmed = customClientIdInput.trim()
                        if (trimmed.isNotEmpty()) {
                            NotebookLmAuthClient.setCustomClientId(context, trimmed)
                            authError = null
                            isConnecting = true
                            val launchResult = NotebookLmAuthClient.launchGoogleSignIn(context)
                            if (launchResult.isFailure) {
                                isConnecting = false
                                authError = NotebookLmError.ClientNotConfigured
                            }
                        }
                    },
                    onUseAnotherAccount = {
                        authError = null
                        NotebookLmAuthClient.disconnect(context)
                        NotebookLmAuthClient.launchGoogleSignIn(context, forceSelectAccount = true)
                    },
                    onConnectAgain = {
                        authError = null
                        NotebookLmAuthClient.launchGoogleSignIn(context, forceSelectAccount = false)
                    },
                    onOpenNotebookLmExternal = { openExternalNotebookLm() },
                    onChooseAnotherNotebook = {
                        authError = null
                        activeStep = NotebookLmSheetStep.PICK_NOTEBOOK
                    },
                    onRetry = {
                        authError = null
                        NotebookLmSyncController.clearJob(cascadeId)
                        if (isConnected) launchSyncOrPreview() else scope.launch { NotebookLmSyncController.loadNotebooks(context) }
                    },
                    onSharePdfInstead = { shareFallbackQuickCleanPdf() },
                )

                !isConnected -> NotebookLmConnectFooter(
                    language = language,
                    isConnecting = isConnecting,
                    onConnectGoogle = {
                        isConnecting = true
                        val launchResult = NotebookLmAuthClient.launchGoogleSignIn(context)
                        if (launchResult.isFailure) {
                            isConnecting = false
                            authError = NotebookLmError.ClientNotConfigured
                        }
                    },
                    onSharePdfInstead = { shareFallbackQuickCleanPdf() },
                )

                showProgressRoot -> NotebookLmProgressFooter(
                    language = language,
                    phase = activeJob!!.phase,
                    onCancelBeforeSend = { NotebookLmSyncController.cancelBeforeSend(cascadeId) },
                    onOpenInNotebookLm = { openExternalNotebookLm() },
                    onDone = {
                        NotebookLmSyncController.clearJob(cascadeId)
                        onDismiss()
                    },
                )

                else -> NotebookLmMainFooter(
                    language = language,
                    format = selectedFormat,
                    previewEveryTime = previewEveryTime,
                    enabled = canStartSync,
                    onPrimaryClick = { launchSyncOrPreview() },
                )
            }
        },
        modifier = Modifier.testTag("sheet-notebooklm-sync"),
    ) {
        when {
            showErrorRoot -> notebookLmErrorBody(
                language = language,
                error = effectiveError!!,
                customClientIdInput = customClientIdInput,
                onCustomClientIdChange = { customClientIdInput = it },
            )
            !isConnected -> notebookLmConnectBody(language)
            showProgressRoot -> notebookLmProgressBody(
                language = language,
                job = activeJob!!,
                onOpenNoteReading = {
                    val doc = activeJob.draftDocument ?: lastSavedNote?.document
                    if (doc != null) {
                        editorHistory = NotebookLmNoteEditorHistory(doc)
                        readingEditedAfterSync = false
                        activeStep = NotebookLmSheetStep.NOTE_READING
                    }
                },
                onRetrySource = { sourceId ->
                    NotebookLmSyncController.retrySingleSource(context, coordinator, cascadeId, sourceId, language)
                },
            )
            else -> notebookLmMainBody(
                language = language,
                selectedFormat = selectedFormat,
                onSelectFormat = { selectedFormat = it },
                selectedNotebookTitle = selectedNotebookTitle,
                onOpenNotebookPicker = {
                    activeStep = NotebookLmSheetStep.PICK_NOTEBOOK
                    if (notebooks.isEmpty()) {
                        scope.launch { NotebookLmSyncController.loadNotebooks(context) }
                    }
                },
                lastSavedNote = lastSavedNote,
                lastSyncedRelativeLabel = lastSavedNote?.let { formatRelativeAgo(it.syncedAtEpochMs, language) },
                onOpenLastNote = {
                    val saved = lastSavedNote ?: return@notebookLmMainBody
                    editorHistory = NotebookLmNoteEditorHistory(saved.document)
                    readingEditedAfterSync = saved.editedAfterSync
                    activeStep = NotebookLmSheetStep.NOTE_READING
                },
                isHostOffline = isHostOffline,
                hostDisplayName = hostDisplayName,
                onUseQuickClean = { selectedFormat = NotebookLmFormat.QUICK_CLEAN },
                includeConversation = includeConversation,
                onToggleIncludeConversation = { includeConversation = it },
                conversationTurnCount = totalTurns,
                incrementalScope = incrementalScope,
                onSelectIncrementalScope = { incrementalScope = it },
                newTurnCount = newTurns,
                selectedArtifactNamesSummary = selectedArtifactNamesSummary,
                selectedArtifactCount = selectedArtifacts.size,
                totalArtifactCount = classifiedArtifacts.size,
                onOpenArtifactsPicker = { activeStep = NotebookLmSheetStep.PICK_ARTIFACTS },
                webLinkCount = extractedLinks.size,
                includeWebLinks = includeWebLinks,
                onToggleWebLinks = { includeWebLinks = it },
            )
        }
    }
}

private fun formatRelativeAgo(epochMs: Long, language: AppLanguage): String {
    val now = System.currentTimeMillis()
    val offsetSec = java.util.TimeZone.getDefault().getOffset(now) / 1000
    return UeTime.ago(epochMs, now, offsetSec, language, UeTime.Style.LINE)
}

private fun formatIsoShortDate(iso: String, language: AppLanguage): String {
    val datePart = iso.substringBefore('T').trim()
    val parsed = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(datePart) }.getOrNull()
        ?: return datePart
    val fmt = if (language == AppLanguage.ZH_HANS) {
        SimpleDateFormat("M月d日", Locale.SIMPLIFIED_CHINESE)
    } else {
        SimpleDateFormat("MMM d", Locale.US)
    }
    return fmt.format(parsed)
}
