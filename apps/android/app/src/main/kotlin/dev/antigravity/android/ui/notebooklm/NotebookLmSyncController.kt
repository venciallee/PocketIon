package dev.antigravity.android.ui.notebooklm

import android.content.Context
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.NotebookLmArtifactDisposition
import dev.antigravity.shared.model.NotebookLmArtifactItem
import dev.antigravity.shared.model.NotebookLmCodeToMarkdownConverter
import dev.antigravity.shared.model.NotebookLmDistillPromptBuilder
import dev.antigravity.shared.model.NotebookLmError
import dev.antigravity.shared.model.NotebookLmFormat
import dev.antigravity.shared.model.NotebookLmIncrementalScope
import dev.antigravity.shared.model.NotebookLmJupyterConverter
import dev.antigravity.shared.model.NotebookLmMarkdownImageMode
import dev.antigravity.shared.model.NotebookLmNoteDocument
import dev.antigravity.shared.model.NotebookLmNotebook
import dev.antigravity.shared.model.NotebookLmQuickCleanBuilder
import dev.antigravity.shared.model.NotebookLmRedactor
import dev.antigravity.shared.model.NotebookLmSavedNote
import dev.antigravity.shared.model.NotebookLmSourceKind
import dev.antigravity.shared.model.NotebookLmSourceProgress
import dev.antigravity.shared.model.NotebookLmSourceState
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.NotebookLmApiException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NotebookLmJobPhase {
    WRITING,
    AWAITING_PREVIEW,
    SENDING,
    BUSY,
    DONE,
    PARTLY_SYNCED,
    FAILED,
}

data class NotebookLmActiveJob(
    val cascadeId: String,
    val format: NotebookLmFormat,
    val notebookName: String,
    val notebookTitle: String,
    val phase: NotebookLmJobPhase,
    val sources: List<NotebookLmSourceProgress>,
    val draftDocument: NotebookLmNoteDocument? = null,
    val readyCount: Int = 0,
    val retryWaitSeconds: Int = 0,
    val error: NotebookLmError? = null,
    val extraSourcesSummary: String = "",
    val selectedArtifacts: List<NotebookLmArtifactItem> = emptyList(),
    val selectedWebLinks: List<Pair<String, String>> = emptyList(),
    val markdownImageMode: NotebookLmMarkdownImageMode = NotebookLmMarkdownImageMode.MERGED_INTO_NOTE,
    val maxStepIndexIncluded: Int = 0,
    val imageBytesByPath: Map<String, ByteArray> = emptyMap(),
) {
    val isInFlight: Boolean
        get() = phase == NotebookLmJobPhase.WRITING || phase == NotebookLmJobPhase.SENDING || phase == NotebookLmJobPhase.BUSY

    fun menuProgressSubtitle(language: AppLanguage): String? = when (phase) {
        NotebookLmJobPhase.WRITING -> UeWords.sourceWriting(language)
        NotebookLmJobPhase.SENDING, NotebookLmJobPhase.BUSY -> {
            if (sources.any { it.state == NotebookLmSourceState.READING }) {
                UeWords.sourceReading(language)
            } else {
                UeWords.sourceSending(language)
            }
        }
        else -> null
    }
}

data class NotebookLmCompletionToast(
    val cascadeId: String,
    val notebookTitle: String,
)

/**
 * App-scoped orchestrator for Sync to NotebookLM (`v2-ds-notebooklm`):
 * - Survives sheet dismissal ("You can close this, it goes on.")
 * - Exposes per-conversation live status for the conversation `•••` menu
 * - Emits a completion toast with `Open` when a background sync finishes while the sheet is closed
 * - Handles AI distill in a dedicated hidden agent conversation, Quick Clean locally, and direct API uploads
 */
object NotebookLmSyncController {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _jobsByCascade = MutableStateFlow<Map<String, NotebookLmActiveJob>>(emptyMap())
    val jobsByCascade: StateFlow<Map<String, NotebookLmActiveJob>> = _jobsByCascade.asStateFlow()

    private val _notebooks = MutableStateFlow<List<NotebookLmNotebook>>(emptyList())
    val notebooks: StateFlow<List<NotebookLmNotebook>> = _notebooks.asStateFlow()

    private val _isLoadingNotebooks = MutableStateFlow(false)
    val isLoadingNotebooks: StateFlow<Boolean> = _isLoadingNotebooks.asStateFlow()

    private val _notebooksError = MutableStateFlow<NotebookLmError?>(null)
    val notebooksError: StateFlow<NotebookLmError?> = _notebooksError.asStateFlow()

    private val _completionToasts = MutableSharedFlow<NotebookLmCompletionToast>(extraBufferCapacity = 8)
    val completionToasts: SharedFlow<NotebookLmCompletionToast> = _completionToasts.asSharedFlow()

    private val runningCoroutines = mutableMapOf<String, Job>()
    private val openSheets = mutableSetOf<String>()

    fun markSheetOpen(cascadeId: String, open: Boolean) {
        if (open) openSheets.add(cascadeId) else openSheets.remove(cascadeId)
    }

    fun activeJob(cascadeId: String): NotebookLmActiveJob? = _jobsByCascade.value[cascadeId]

    fun clearJob(cascadeId: String) {
        runningCoroutines.remove(cascadeId)?.cancel()
        _jobsByCascade.update { it - cascadeId }
    }

    fun cancelBeforeSend(cascadeId: String) {
        val current = _jobsByCascade.value[cascadeId] ?: return
        if (current.phase == NotebookLmJobPhase.WRITING || current.phase == NotebookLmJobPhase.AWAITING_PREVIEW) {
            runningCoroutines.remove(cascadeId)?.cancel()
            _jobsByCascade.update { it - cascadeId }
        }
    }

    suspend fun loadNotebooks(context: Context): Result<List<NotebookLmNotebook>> {
        _isLoadingNotebooks.value = true
        _notebooksError.value = null
        return try {
            val token = NotebookLmAuthClient.requireValidAccessToken(context)
            val email = NotebookLmAuthClient.connectedEmail.value
            val remote = try {
                NotebookLmAuthClient.apiClient.listNotebooks(token, email)
            } catch (e: NotebookLmApiException) {
                if (e.apiError is NotebookLmError.SignedOut) {
                    val refreshed = NotebookLmAuthClient.requireValidAccessToken(context, forceRefresh = true)
                    NotebookLmAuthClient.apiClient.listNotebooks(refreshed, email)
                } else {
                    throw e
                }
            }
            val usedMap = NotebookLmAuthClient.loadPreferences(context).usedNotebooks.associateBy { it.name }
            val merged = remote.map { nb ->
                val used = usedMap[nb.name]
                if (used != null) {
                    nb.copy(sourceCount = used.sourceCount, lastSyncedEpochMs = used.lastSyncedEpochMs)
                } else {
                    nb
                }
            }
            _notebooks.value = merged
            Result.success(merged)
        } catch (e: NotebookLmApiException) {
            _notebooksError.value = e.apiError
            Result.failure(e)
        } catch (t: Throwable) {
            val err = NotebookLmError.NothingSynced(t.message.orEmpty())
            _notebooksError.value = err
            Result.failure(NotebookLmApiException(err))
        } finally {
            _isLoadingNotebooks.value = false
        }
    }

    suspend fun createNotebook(context: Context, title: String): Result<NotebookLmNotebook> = try {
        val token = NotebookLmAuthClient.requireValidAccessToken(context)
        val email = NotebookLmAuthClient.connectedEmail.value
        val created = NotebookLmAuthClient.apiClient.createNotebook(token, title, email)
        _notebooks.update { listOf(created) + it.filterNot { existing -> existing.name == created.name } }
        NotebookLmAuthClient.updatePreferences(context) { prefs ->
            prefs.copy(defaultNotebookName = created.name, defaultNotebookTitle = created.displayName)
        }
        Result.success(created)
    } catch (e: NotebookLmApiException) {
        Result.failure(e)
    } catch (t: Throwable) {
        Result.failure(NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty())))
    }

    /** Starts a full sync (or distill-and-preview) job in [appScope] so closing the sheet never stops it. */
    fun startSyncJob(
        context: Context,
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        conversationTitle: String,
        steps: List<CascadeStep>,
        format: NotebookLmFormat,
        notebookName: String,
        notebookTitle: String,
        includeConversation: Boolean,
        incrementalScope: NotebookLmIncrementalScope,
        syncedUpToStepIndex: Int?,
        selectedArtifacts: List<NotebookLmArtifactItem>,
        markdownImageMode: NotebookLmMarkdownImageMode,
        selectedWebLinks: List<Pair<String, String>>,
        previewBeforeSend: Boolean,
        language: AppLanguage,
        computerNames: List<String>,
    ) {
        val appContext = context.applicationContext
        runningCoroutines.remove(cascadeId)?.cancel()

        val afterStep = if (syncedUpToStepIndex != null && incrementalScope == NotebookLmIncrementalScope.ONLY_NEW) {
            syncedUpToStepIndex
        } else {
            null
        }
        val maxStepIdx = steps.maxOfOrNull { it.stepIndex } ?: (syncedUpToStepIndex ?: 0)
        val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        val separateArtifacts = selectedArtifacts.filter { art ->
            if (art.disposition.followsMarkdownImageMode) {
                markdownImageMode == NotebookLmMarkdownImageMode.SEPARATE_SOURCE
            } else {
                true
            }
        }
        val extraSummaryParts = buildList {
            separateArtifacts.forEach { add(it.displayName) }
            if (selectedWebLinks.isNotEmpty()) add(UeWords.webPages(selectedWebLinks.size, language))
        }
        val extraSummary = extraSummaryParts.joinToString(" · ")

        val initialSources = buildInitialSourceList(
            formatLabel = format.label(language),
            includePrimaryNote = includeConversation || selectedArtifacts.any {
                it.disposition.followsMarkdownImageMode && markdownImageMode == NotebookLmMarkdownImageMode.MERGED_INTO_NOTE
            },
            separateArtifacts = separateArtifacts,
            webLinks = selectedWebLinks,
            language = language,
        )

        val initialJob = NotebookLmActiveJob(
            cascadeId = cascadeId,
            format = format,
            notebookName = notebookName,
            notebookTitle = notebookTitle,
            phase = if (format.isAiDistill) NotebookLmJobPhase.WRITING else NotebookLmJobPhase.SENDING,
            sources = initialSources,
            extraSourcesSummary = extraSummary,
            selectedArtifacts = selectedArtifacts,
            selectedWebLinks = selectedWebLinks,
            markdownImageMode = markdownImageMode,
            maxStepIndexIncluded = maxStepIdx,
        )
        _jobsByCascade.update { it + (cascadeId to initialJob) }

        runningCoroutines[cascadeId] = appScope.launch {
            try {
                // 1. Collect merged markdown artifacts and embedded images
                val mergedMarkdown = mutableListOf<Pair<String, String>>()
                val embeddedFigures = mutableListOf<Pair<String, String>>()
                val imageBytesMap = mutableMapOf<String, ByteArray>()

                for (art in selectedArtifacts) {
                    if (art.disposition == NotebookLmArtifactDisposition.MARKDOWN_TEXT &&
                        markdownImageMode == NotebookLmMarkdownImageMode.MERGED_INTO_NOTE
                    ) {
                        val text = art.inlineContent.ifBlank {
                            fetchTextResource(coordinator, cascadeId, art.artifactPath)
                        }
                        if (text.isNotBlank()) mergedMarkdown += art.displayName to text
                    } else if (art.disposition == NotebookLmArtifactDisposition.IMAGE &&
                        markdownImageMode == NotebookLmMarkdownImageMode.MERGED_INTO_NOTE
                    ) {
                        val bytes = fetchBinaryResource(coordinator, cascadeId, art.artifactPath)
                        if (bytes != null && bytes.isNotEmpty()) {
                            imageBytesMap[art.artifactPath] = bytes
                            imageBytesMap[art.displayName] = bytes
                            embeddedFigures += art.displayName to art.artifactPath
                        }
                    }
                }

                // 2. Prepare note document (AI distill in a separate agent conversation, OR local Quick Clean)
                val quickCleanDoc = NotebookLmQuickCleanBuilder.build(
                    conversationTitle = conversationTitle,
                    dateIso = dateIso,
                    steps = if (includeConversation) steps else emptyList(),
                    afterStepIndex = afterStep,
                    mergedMarkdownArtifacts = mergedMarkdown,
                    embeddedFigures = embeddedFigures,
                    computerNames = computerNames,
                )

                val preparedDoc = if (format.isAiDistill) {
                    val prompt = NotebookLmDistillPromptBuilder.buildPrompt(
                        format = format,
                        conversationTitle = conversationTitle,
                        dateIso = dateIso,
                        cleanedTranscriptMarkdown = quickCleanDoc.toMarkdown(),
                        mergedArtifacts = mergedMarkdown,
                        figureFileNames = embeddedFigures.map { it.first },
                        webLinks = selectedWebLinks,
                    )
                    val reply = runIsolatedDistillConversation(coordinator, prompt)
                    val fallbackTitle = "[$dateIso] ${conversationTitle.ifBlank { "Notes" }}: ${format.distillingTarget(language)}"
                    val figureLookup = embeddedFigures.associate { (name, path) -> name to path }
                    if (!reply.isNullOrBlank()) {
                        NotebookLmDistillPromptBuilder.parseDistilledReply(
                            rawReply = reply,
                            fallbackTitle = fallbackTitle,
                            figureLookup = figureLookup,
                            computerNames = computerNames,
                        )
                    } else {
                        quickCleanDoc.copy(title = fallbackTitle)
                    }
                } else {
                    quickCleanDoc
                }

                updateJob(cascadeId) {
                    it.copy(
                        draftDocument = preparedDoc,
                        imageBytesByPath = imageBytesMap,
                    )
                }

                if (previewBeforeSend) {
                    updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.AWAITING_PREVIEW) }
                    return@launch
                }

                executePush(appContext, coordinator, cascadeId, preparedDoc, imageBytesMap, language)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NotebookLmApiException) {
                updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.FAILED, error = e.apiError) }
            } catch (t: Throwable) {
                updateJob(cascadeId) {
                    it.copy(phase = NotebookLmJobPhase.FAILED, error = NotebookLmError.NothingSynced(t.message.orEmpty()))
                }
            }
        }
    }

    /** Continues pushing an already-prepared (and possibly edited) note from Preview or Edited-after-sync. */
    fun pushPreparedNote(
        context: Context,
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        document: NotebookLmNoteDocument,
        language: AppLanguage,
        notebookNameOverride: String? = null,
        notebookTitleOverride: String? = null,
    ) {
        val appContext = context.applicationContext
        val existing = _jobsByCascade.value[cascadeId]
        val saved = NotebookLmAuthClient.loadSavedNote(appContext, cascadeId)
        val targetNotebookName = notebookNameOverride ?: existing?.notebookName ?: saved?.notebookName ?: return
        val targetNotebookTitle = notebookTitleOverride ?: existing?.notebookTitle ?: saved?.notebookTitle ?: targetNotebookName
        val format = existing?.format ?: saved?.format ?: NotebookLmFormat.STUDY_NOTES
        val imageMap = existing?.imageBytesByPath ?: emptyMap()

        if (existing == null) {
            val freshJob = NotebookLmActiveJob(
                cascadeId = cascadeId,
                format = format,
                notebookName = targetNotebookName,
                notebookTitle = targetNotebookTitle,
                phase = NotebookLmJobPhase.SENDING,
                sources = listOf(
                    NotebookLmSourceProgress(
                        id = "primary-note",
                        title = format.label(language),
                        kind = NotebookLmSourceKind.NOTE,
                        state = NotebookLmSourceState.SENDING,
                    ),
                ),
                draftDocument = document,
                maxStepIndexIncluded = saved?.syncedUpToStepIndex ?: 0,
            )
            _jobsByCascade.update { it + (cascadeId to freshJob) }
        } else {
            updateJob(cascadeId) {
                it.copy(
                    notebookName = targetNotebookName,
                    notebookTitle = targetNotebookTitle,
                    draftDocument = document,
                    phase = NotebookLmJobPhase.SENDING,
                    error = null,
                )
            }
        }

        runningCoroutines.remove(cascadeId)?.cancel()
        runningCoroutines[cascadeId] = appScope.launch {
            executePush(appContext, coordinator, cascadeId, document, imageMap, language)
        }
    }

    /** Retries only one failed source row on a Partly Synced sheet (`v2-ios-notebooklm-errors`). */
    fun retrySingleSource(
        context: Context,
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        sourceId: String,
        language: AppLanguage,
    ) {
        val appContext = context.applicationContext
        val job = _jobsByCascade.value[cascadeId] ?: return
        val target = job.sources.firstOrNull { it.id == sourceId } ?: return
        appScope.launch {
            setSourceState(cascadeId, sourceId, NotebookLmSourceState.SENDING)
            try {
                val token = NotebookLmAuthClient.requireValidAccessToken(appContext)
                val email = NotebookLmAuthClient.connectedEmail.value
                val retryUrl = target.retryUrl?.takeIf { it.isNotBlank() }
                val retryArtifactPath = target.retryArtifactPath?.takeIf { it.isNotBlank() }
                val remote = when {
                    retryUrl != null -> NotebookLmAuthClient.apiClient.createWebSource(
                        accessToken = token,
                        notebookName = job.notebookName,
                        displayName = target.title,
                        url = retryUrl,
                        accountEmail = email,
                    )
                    retryArtifactPath != null -> {
                        val art = job.selectedArtifacts.firstOrNull { it.artifactPath == retryArtifactPath }
                            ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Missing artifact"))
                        uploadConvertedArtifact(appContext, coordinator, cascadeId, token, job.notebookName, art, email, null)
                    }
                    else -> return@launch
                }
                setSourceState(cascadeId, sourceId, NotebookLmSourceState.READING, remote.name)
                val settled = NotebookLmAuthClient.apiClient.pollSourcesUntilSettled(
                    accessToken = token,
                    notebookName = job.notebookName,
                    targetSourceNames = setOf(remote.name),
                    accountEmail = email,
                )
                val finalState = if (settled[remote.name]?.state == "ACTIVE") {
                    NotebookLmSourceState.READY
                } else if (target.kind == NotebookLmSourceKind.WEB_PAGE || target.kind == NotebookLmSourceKind.WEB_LINKS) {
                    NotebookLmSourceState.FAILED_PAGE
                } else {
                    NotebookLmSourceState.FAILED_FILE
                }
                setSourceState(cascadeId, sourceId, finalState, remote.name)
                recomputeCompletionPhase(appContext, cascadeId)
            } catch (e: NotebookLmApiException) {
                if (e.apiError is NotebookLmError.SignedOut) {
                    updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.FAILED, error = e.apiError) }
                } else {
                    val failSt = if (target.kind == NotebookLmSourceKind.WEB_PAGE) NotebookLmSourceState.FAILED_PAGE else NotebookLmSourceState.FAILED_FILE
                    setSourceState(cascadeId, sourceId, failSt)
                }
            }
        }
    }

    private suspend fun executePush(
        context: Context,
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        document: NotebookLmNoteDocument,
        imageBytesMap: Map<String, ByteArray>,
        language: AppLanguage,
    ) {
        val job = _jobsByCascade.value[cascadeId] ?: return
        val email = NotebookLmAuthClient.connectedEmail.value
        var token = NotebookLmAuthClient.requireValidAccessToken(context)

        // Ensure target notebook exists (create one named after conversation if empty).
        var notebookName = job.notebookName
        var notebookTitle = job.notebookTitle
        if (notebookName.isBlank()) {
            val created = callWithAuthRefresh(context) { tk ->
                NotebookLmAuthClient.apiClient.createNotebook(tk, document.title.take(120), email)
            }
            notebookName = created.name
            notebookTitle = created.displayName
            updateJob(cascadeId) { it.copy(notebookName = notebookName, notebookTitle = notebookTitle) }
        }

        // Count existing sources once (`v2-ds-notebooklm`: 1 call per notebook to disambiguate 429 full vs busy).
        val existingSourceCount = runCatching {
            callWithAuthRefresh(context) { tk ->
                NotebookLmAuthClient.apiClient.listSources(tk, notebookName, email).size
            }
        }.getOrNull()

        updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.SENDING, error = null) }

        val remoteNamesToPoll = mutableMapOf<String, String>() // remoteSourceName -> localSourceId
        val separateArtifacts = job.selectedArtifacts.filter { art ->
            if (art.disposition.followsMarkdownImageMode) {
                job.markdownImageMode == NotebookLmMarkdownImageMode.SEPARATE_SOURCE
            } else {
                true
            }
        }

        // A. Primary note (PDF if it carries inline pictures, plain Markdown otherwise)
        if (job.sources.any { it.id == "primary-note" }) {
            setSourceState(cascadeId, "primary-note", NotebookLmSourceState.SENDING)
            try {
                val remote = callWithRateLimitRetry(cascadeId, context) { tk ->
                    if (document.hasEmbeddedPictures) {
                        val pdfBytes = NotebookLmDocumentConverter.renderNoteToPdf(document, imageBytesMap)
                        NotebookLmAuthClient.apiClient.uploadFileSource(
                            accessToken = tk,
                            notebookName = notebookName,
                            displayName = document.title,
                            mimeType = "application/pdf",
                            bytes = pdfBytes,
                            accountEmail = email,
                            knownSourceCount = existingSourceCount,
                        )
                    } else {
                        NotebookLmAuthClient.apiClient.createTextSource(
                            accessToken = tk,
                            notebookName = notebookName,
                            displayName = document.title,
                            markdownContent = document.toMarkdown(),
                            accountEmail = email,
                            knownSourceCount = existingSourceCount,
                        )
                    }
                }
                remoteNamesToPoll[remote.name] = "primary-note"
                setSourceState(cascadeId, "primary-note", NotebookLmSourceState.READING, remote.name)
            } catch (e: NotebookLmApiException) {
                updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.FAILED, error = e.apiError) }
                return
            }
        }

        // B. Separate artifacts (PDF/DOCX/Audio/HTML->PDF/SVG->PNG/ipynb->MD/Code->MD/URL bookmark)
        for (art in separateArtifacts) {
            val rowId = "art-${art.artifactPath}"
            setSourceState(cascadeId, rowId, NotebookLmSourceState.SENDING)
            try {
                val remote = callWithRateLimitRetry(cascadeId, context) { tk ->
                    uploadConvertedArtifact(context, coordinator, cascadeId, tk, notebookName, art, email, existingSourceCount)
                }
                remoteNamesToPoll[remote.name] = rowId
                setSourceState(cascadeId, rowId, NotebookLmSourceState.READING, remote.name)
            } catch (e: NotebookLmApiException) {
                if (e.apiError is NotebookLmError.SignedOut ||
                    e.apiError is NotebookLmError.WorkspaceAccountNotSupported ||
                    e.apiError is NotebookLmError.AccountNotInitialized ||
                    e.apiError is NotebookLmError.NotebookFull
                ) {
                    updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.FAILED, error = e.apiError) }
                    return
                }
                setSourceState(cascadeId, rowId, NotebookLmSourceState.FAILED_FILE)
            }
        }

        // C. Public web links
        if (job.selectedWebLinks.isNotEmpty()) {
            val linkRowId = "web-links"
            setSourceState(cascadeId, linkRowId, NotebookLmSourceState.SENDING)
            val failedLinks = mutableListOf<Pair<String, String>>()
            for ((title, url) in job.selectedWebLinks) {
                try {
                    val remote = callWithRateLimitRetry(cascadeId, context) { tk ->
                        NotebookLmAuthClient.apiClient.createWebSource(
                            accessToken = tk,
                            notebookName = notebookName,
                            displayName = title,
                            url = url,
                            accountEmail = email,
                            knownSourceCount = existingSourceCount,
                        )
                    }
                    remoteNamesToPoll[remote.name] = linkRowId
                } catch (_: Throwable) {
                    failedLinks += title to url
                }
            }
            if (failedLinks.size == job.selectedWebLinks.size) {
                val firstFailed = failedLinks.first()
                updateJob(cascadeId) { current ->
                    current.copy(
                        sources = current.sources.map { row ->
                            if (row.id == linkRowId) {
                                row.copy(
                                    title = firstFailed.second.removePrefix("https://").take(48),
                                    state = NotebookLmSourceState.FAILED_PAGE,
                                    retryUrl = firstFailed.second,
                                )
                            } else {
                                row
                            }
                        },
                    )
                }
            } else {
                setSourceState(cascadeId, linkRowId, NotebookLmSourceState.READING)
            }
        }

        // D. Batch poll until all uploaded sources reach ACTIVE or FAILED
        if (remoteNamesToPoll.isNotEmpty()) {
            token = NotebookLmAuthClient.requireValidAccessToken(context)
            val settled = NotebookLmAuthClient.apiClient.pollSourcesUntilSettled(
                accessToken = token,
                notebookName = notebookName,
                targetSourceNames = remoteNamesToPoll.keys,
                accountEmail = email,
                onUpdate = { snapshot ->
                    snapshot.forEach { (remoteName, remoteSrc) ->
                        val localId = remoteNamesToPoll[remoteName] ?: return@forEach
                        val mapped = when (remoteSrc.state) {
                            "ACTIVE" -> NotebookLmSourceState.READY
                            "FAILED" -> if (localId == "web-links") NotebookLmSourceState.FAILED_PAGE else NotebookLmSourceState.FAILED_FILE
                            else -> NotebookLmSourceState.READING
                        }
                        setSourceState(cascadeId, localId, mapped, remoteName)
                    }
                },
            )
            remoteNamesToPoll.forEach { (remoteName, localId) ->
                val st = settled[remoteName]?.state
                val mapped = when (st) {
                    "ACTIVE" -> NotebookLmSourceState.READY
                    "FAILED" -> if (localId == "web-links") NotebookLmSourceState.FAILED_PAGE else NotebookLmSourceState.FAILED_FILE
                    else -> NotebookLmSourceState.READY
                }
                setSourceState(cascadeId, localId, mapped, remoteName)
            }
        }

        // Persist saved note & notebook usage record
        val nowMs = System.currentTimeMillis()
        val finalJob = _jobsByCascade.value[cascadeId] ?: return
        val readySources = finalJob.sources.count { it.state == NotebookLmSourceState.READY }
        val addedTotal = remoteNamesToPoll.size.coerceAtLeast(readySources)
        val newSourceCount = (existingSourceCount ?: 0) + addedTotal

        if (readySources > 0) {
            NotebookLmAuthClient.recordNotebookUsed(context, notebookName, notebookTitle, newSourceCount, nowMs)
            NotebookLmAuthClient.saveNote(
                context,
                NotebookLmSavedNote(
                    cascadeId = cascadeId,
                    format = finalJob.format,
                    notebookName = notebookName,
                    notebookTitle = notebookTitle,
                    document = document,
                    syncedAtEpochMs = nowMs,
                    syncedUpToStepIndex = finalJob.maxStepIndexIncluded,
                    editedAfterSync = false,
                    extraSourcesSummary = finalJob.extraSourcesSummary,
                ),
            )
        }

        recomputeCompletionPhase(context, cascadeId)

        if (!openSheets.contains(cascadeId) && readySources > 0) {
            _completionToasts.tryEmit(NotebookLmCompletionToast(cascadeId = cascadeId, notebookTitle = notebookTitle))
        }
    }

    private fun recomputeCompletionPhase(context: Context, cascadeId: String) {
        val current = _jobsByCascade.value[cascadeId] ?: return
        val readyCount = current.sources.count { it.state == NotebookLmSourceState.READY }
        val failedCount = current.sources.count { it.state.isFailed }
        val totalLinksExtra = if (current.selectedWebLinks.size > 1 &&
            current.sources.any { it.id == "web-links" && it.state == NotebookLmSourceState.READY }
        ) {
            current.selectedWebLinks.size - 1
        } else {
            0
        }
        val effectiveReady = readyCount + totalLinksExtra
        val nextPhase = when {
            failedCount == 0 && readyCount > 0 -> NotebookLmJobPhase.DONE
            readyCount > 0 && failedCount > 0 -> NotebookLmJobPhase.PARTLY_SYNCED
            else -> NotebookLmJobPhase.FAILED
        }
        updateJob(cascadeId) {
            it.copy(
                phase = nextPhase,
                readyCount = effectiveReady,
                error = if (nextPhase == NotebookLmJobPhase.FAILED) NotebookLmError.NothingSynced() else null,
            )
        }
    }

    private suspend fun uploadConvertedArtifact(
        context: Context,
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        token: String,
        notebookName: String,
        art: NotebookLmArtifactItem,
        email: String?,
        knownSourceCount: Int?,
    ) = when (art.disposition) {
        NotebookLmArtifactDisposition.WEB_LINK -> {
            val url = art.urlTarget ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Missing URL"))
            NotebookLmAuthClient.apiClient.createWebSource(token, notebookName, art.displayName, url, email, knownSourceCount)
        }
        NotebookLmArtifactDisposition.MARKDOWN_TEXT -> {
            val text = NotebookLmRedactor.redact(
                art.inlineContent.ifBlank { fetchTextResource(coordinator, cascadeId, art.artifactPath) },
            )
            NotebookLmAuthClient.apiClient.createTextSource(token, notebookName, art.displayName, text, email, knownSourceCount)
        }
        NotebookLmArtifactDisposition.CONVERT_NOTEBOOK_TO_MARKDOWN -> {
            val raw = art.inlineContent.ifBlank { fetchTextResource(coordinator, cascadeId, art.artifactPath) }
            val md = NotebookLmJupyterConverter.toMarkdown(art.displayName, raw)
            NotebookLmAuthClient.apiClient.createTextSource(token, notebookName, art.displayName, md, email, knownSourceCount)
        }
        NotebookLmArtifactDisposition.CONVERT_CODE_TO_MARKDOWN -> {
            val raw = art.inlineContent.ifBlank { fetchTextResource(coordinator, cascadeId, art.artifactPath) }
            val md = NotebookLmCodeToMarkdownConverter.toMarkdown(art.displayName, raw)
            NotebookLmAuthClient.apiClient.createTextSource(token, notebookName, art.displayName, md, email, knownSourceCount)
        }
        NotebookLmArtifactDisposition.CONVERT_HTML_TO_PDF -> {
            val html = art.inlineContent.ifBlank { fetchTextResource(coordinator, cascadeId, art.artifactPath) }
            val pdfBytes = NotebookLmDocumentConverter.renderHtmlToPdf(context, html)
                ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("HTML PDF render failed"))
            val pdfTitle = art.displayName.removeSuffix(".html").removeSuffix(".htm") + ".pdf"
            NotebookLmAuthClient.apiClient.uploadFileSource(token, notebookName, pdfTitle, "application/pdf", pdfBytes, email, knownSourceCount)
        }
        NotebookLmArtifactDisposition.CONVERT_SVG_TO_PNG -> {
            val svg = art.inlineContent.ifBlank { fetchTextResource(coordinator, cascadeId, art.artifactPath) }
            val pngBytes = NotebookLmDocumentConverter.renderSvgToPng(context, svg)
                ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("SVG PNG render failed"))
            val pngTitle = art.displayName.removeSuffix(".svg") + ".png"
            NotebookLmAuthClient.apiClient.uploadFileSource(token, notebookName, pngTitle, "image/png", pngBytes, email, knownSourceCount)
        }
        else -> {
            val bytes = fetchBinaryResource(coordinator, cascadeId, art.artifactPath)
                ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Could not read file"))
            NotebookLmAuthClient.apiClient.uploadFileSource(token, notebookName, art.displayName, art.mimeType, bytes, email, knownSourceCount)
        }
    }

    private suspend fun <T> callWithAuthRefresh(context: Context, block: suspend (String) -> T): T {
        val token = NotebookLmAuthClient.requireValidAccessToken(context)
        return try {
            block(token)
        } catch (e: NotebookLmApiException) {
            if (e.apiError is NotebookLmError.SignedOut) {
                val refreshed = NotebookLmAuthClient.requireValidAccessToken(context, forceRefresh = true)
                block(refreshed)
            } else {
                throw e
            }
        }
    }

    private suspend fun <T> callWithRateLimitRetry(
        cascadeId: String,
        context: Context,
        block: suspend (String) -> T,
    ): T {
        var attempt = 0
        while (true) {
            try {
                return callWithAuthRefresh(context, block)
            } catch (e: NotebookLmApiException) {
                val err = e.apiError
                if (err is NotebookLmError.RateLimited && attempt < 2) {
                    attempt++
                    var remaining = err.retryAfterSeconds.coerceIn(3, 60)
                    updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.BUSY, retryWaitSeconds = remaining) }
                    while (remaining > 0) {
                        delay(1_000L)
                        remaining--
                        updateJob(cascadeId) { it.copy(retryWaitSeconds = remaining) }
                    }
                    updateJob(cascadeId) { it.copy(phase = NotebookLmJobPhase.SENDING, retryWaitSeconds = 0) }
                } else {
                    throw e
                }
            }
        }
    }

    /**
     * Runs AI distillation in a separate agent conversation so the user's current conversation
     * stays untouched (`v2-ds-notebooklm`: "written by the agent in a conversation of its own").
     */
    private suspend fun runIsolatedDistillConversation(
        coordinator: AntigravityCoreCoordinator,
        prompt: String,
    ): String? = withContext(Dispatchers.IO) {
        val rpc = coordinator.connectionStore.activeClient() ?: return@withContext null
        val activeCid = coordinator.chatStore.state.value.activeCascadeId
        val workspaceUri = coordinator.conversationSyncStore.state.value.summaries
            .firstOrNull { it.cascadeId == activeCid }?.workspaceUri
            ?.takeIf { it.isNotBlank() }
            ?: coordinator.conversationSyncStore.state.value.summaries
                .firstNotNullOfOrNull { it.workspaceUri.takeIf { uri -> uri.isNotBlank() } }
            ?: ""
        val isCloud = coordinator.connectionStore.state.value.activeHost?.channel ==
            dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY
        val tempCascadeId = runCatching {
            rpc.startCascade(
                workspaceUri = workspaceUri,
                initialPrompt = prompt,
                isCloud = isCloud,
            )
        }.getOrNull() ?: return@withContext null
        try {
            // Desktop StartCascade allocates an empty trajectory; dispatch the distill prompt explicitly.
            if (!isCloud || '/' !in tempCascadeId) {
                runCatching {
                    rpc.sendUserCascadeMessage(
                        cascadeId = tempCascadeId,
                        message = prompt,
                        isCloud = isCloud,
                    )
                }
            }
            val deadline = System.currentTimeMillis() + 120_000L
            while (System.currentTimeMillis() < deadline) {
                delay(2_000L)
                val fetched = runCatching {
                    rpc.fetchAllTrajectorySteps(
                        cascadeId = tempCascadeId,
                        allowFullHistory = true,
                        preferTailOnly = false,
                    )
                }.getOrDefault(emptyList())
                val replyStep = fetched.lastOrNull {
                    (it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER) &&
                        !it.plannerResponse?.response.isNullOrBlank()
                }
                val isStillRunning = fetched.any { it.status == CortexStepStatus.IN_PROGRESS }
                if (replyStep != null && !isStillRunning) {
                    return@withContext replyStep.plannerResponse?.response?.takeIf { it.isNotBlank() }
                }
            }
            null
        } finally {
            runCatching { rpc.archiveCascade(tempCascadeId, isArchived = true) }
        }
    }

    private suspend fun fetchTextResource(
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        uri: String,
    ): String = runCatching {
        val resolved = coordinator.resolveEmbedResource(uri = uri, cascadeId = cascadeId)
        resolved?.textContent ?: resolved?.binaryData?.decodeToString().orEmpty()
    }.getOrDefault("")

    private suspend fun fetchBinaryResource(
        coordinator: AntigravityCoreCoordinator,
        cascadeId: String,
        uri: String,
    ): ByteArray? = runCatching {
        val resolved = coordinator.resolveEmbedResource(uri = uri, cascadeId = cascadeId)
        resolved?.binaryData ?: resolved?.textContent?.encodeToByteArray()
    }.getOrNull()

    private fun buildInitialSourceList(
        formatLabel: String,
        includePrimaryNote: Boolean,
        separateArtifacts: List<NotebookLmArtifactItem>,
        webLinks: List<Pair<String, String>>,
        language: AppLanguage,
    ): List<NotebookLmSourceProgress> = buildList {
        if (includePrimaryNote) {
            add(
                NotebookLmSourceProgress(
                    id = "primary-note",
                    title = formatLabel,
                    kind = NotebookLmSourceKind.NOTE,
                    state = NotebookLmSourceState.WRITING,
                ),
            )
        }
        separateArtifacts.forEach { art ->
            add(
                NotebookLmSourceProgress(
                    id = "art-${art.artifactPath}",
                    title = art.displayName,
                    kind = if (art.disposition == NotebookLmArtifactDisposition.CONVERT_HTML_TO_PDF) {
                        NotebookLmSourceKind.ARTIFACT_HTML
                    } else {
                        NotebookLmSourceKind.ARTIFACT_FILE
                    },
                    state = NotebookLmSourceState.QUEUED,
                    fileExtension = art.fileExtension,
                    retryArtifactPath = art.artifactPath,
                ),
            )
        }
        if (webLinks.isNotEmpty()) {
            add(
                NotebookLmSourceProgress(
                    id = "web-links",
                    title = UeWords.webPages(webLinks.size, language),
                    kind = NotebookLmSourceKind.WEB_LINKS,
                    state = NotebookLmSourceState.QUEUED,
                ),
            )
        }
    }

    private fun updateJob(cascadeId: String, transform: (NotebookLmActiveJob) -> NotebookLmActiveJob) {
        _jobsByCascade.update { map ->
            val cur = map[cascadeId] ?: return@update map
            map + (cascadeId to transform(cur))
        }
    }

    private fun setSourceState(
        cascadeId: String,
        sourceId: String,
        state: NotebookLmSourceState,
        remoteName: String? = null,
    ) {
        updateJob(cascadeId) { job ->
            job.copy(
                sources = job.sources.map { row ->
                    if (row.id == sourceId) {
                        row.copy(state = state, remoteSourceName = remoteName ?: row.remoteSourceName)
                    } else {
                        row
                    }
                },
            )
        }
    }
}
