package dev.antigravity.android.ui.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.LocalEmbedResourceMoreLoader
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.MarkdownAgentEmbedCard
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetTab
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.tabs
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.CopiedMark
import dev.antigravity.android.ui.chat.rememberCopiedMark
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class SingleFileDisplayMode {
    DIFF,
    CONTENT,
}

/**
 * What changed in one file, or the whole file (`v2-and-file-diff`): its name and folder in the title, Copy beside it,
 * and under the lines the way to all changed files.
 */
@Composable
fun SingleFileDiffSheet(
    coordinator: AntigravityCoreCoordinator,
    filePath: String,
    stepIndex: Int? = null,
    onDismiss: () -> Unit,
    // `null` when opened from the multi-file review page itself, so the sheet does not offer to go back there.
    onOpenFullReview: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val file = rememberOpenedFile(coordinator, filePath, stepIndex)
    val language = LocalAppLanguage.current
    val copied = rememberCopiedMark()
    val openReview = coordinator.reviewOf(file, onOpenFullReview?.let { open -> { onDismiss(); open() } })
    PocketIonModalSheet(
        kind = SheetKind.Form,
        header = SheetHeader.Title(title = file.name, subtitle = file.folder.ifEmpty { null }),
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-single-file-diff"),
        action = file.copyAction(copied, language),
        tags = SingleFileTags,
        pinned = openReview?.takeIf { file.changedFiles > 1 }?.let { open -> { ReviewAllFilesButton(file.changedFiles, open) } },
    ) { openedFile(coordinator, file, copied, language, openReview) }
}

/** The same as a page of the sheet it was opened from. */
@Composable
internal fun SingleFileDiffPage(
    coordinator: AntigravityCoreCoordinator,
    filePath: String,
    onBack: () -> Unit,
    onOpenFullReview: () -> Unit,
) {
    val file = rememberOpenedFile(coordinator, filePath, stepIndex = null)
    val language = LocalAppLanguage.current
    val copied = rememberCopiedMark()
    val openReview = coordinator.reviewOf(file) { onBack(); onOpenFullReview() }
    PocketIonSheetPage(
        header = SheetHeader.Title(title = file.name, subtitle = file.folder.ifEmpty { null }, onBack = onBack),
        modifier = Modifier.testTag("sheet-single-file-diff"),
        action = file.copyAction(copied, language),
        tags = SingleFileTags,
        pinned = openReview?.takeIf { file.changedFiles > 1 }?.let { open -> { ReviewAllFilesButton(file.changedFiles, open) } },
    ) { openedFile(coordinator, file, copied, language, openReview) }
}

private val SingleFileTags = SheetTags(action = "btn-single-file-copy", title = "single-file-diff-title")

/** One file as the sheet shows it. */
private class OpenedFile(
    val path: String,
    val name: String,
    val folder: String,
    val hasPath: Boolean,
    val cascadeId: String,
    val embedKind: MarkdownEmbedKind,
    val mode: SingleFileDisplayMode,
    val hasBothModes: Boolean,
    val diffLines: List<DiffLine>,
    /** Unchanged lines left out before a hunk, by the hunk's own line. */
    val hiddenLines: Map<Int, Int>,
    val textLines: List<String>,
    val firstLine: Int,
    val additions: Int,
    val deletions: Int,
    /** "L1–120", when only a part of the file was read. */
    val readLines: String?,
    val hasPreview: Boolean,
    val description: String,
    val changedFiles: Int,
    val isLoading: Boolean,
    val failure: DiffLoadFailure?,
    /** Which computer was asked, `null` when it isn't known. */
    val computerName: String?,
    val toCopy: String,
    val onShow: (SingleFileDisplayMode) -> Unit,
    val onRetry: () -> Unit,
)

/** Opens all changed files at this one, `null` when there is only this one. */
private fun AntigravityCoreCoordinator.reviewOf(file: OpenedFile, onOpen: (() -> Unit)?): (() -> Unit)? {
    if (onOpen == null || file.changedFiles == 0 || (file.hasPath && file.changedFiles < 2)) return null
    return {
        reviewStore.hydrateFromStepsIfEmpty(chatState.value.activeSteps)
        if (file.hasPath) reviewStore.selectDiffFileByPath(FilePatchDiff.cleanDisplayFilePath(file.path))
        onOpen()
    }
}

private fun OpenedFile.copyAction(copied: CopiedMark, language: AppLanguage): SheetAction? {
    if (toCopy.isEmpty()) return null
    val isCopied = copied.key == COPIED_FILE
    return SheetAction(
        text = if (isCopied) language.t("Copied", "已复制") else language.t("Copy", "复制"),
        icon = if (isCopied) LineGlyphs.Tick else LineGlyphs.Copy,
        onClick = { copied.copy(COPIED_FILE, toCopy) },
    )
}

private const val COPIED_FILE = "file"
private const val COPIED_PATH = "path"

@Composable
private fun rememberOpenedFile(coordinator: AntigravityCoreCoordinator, filePath: String, stepIndex: Int?): OpenedFile {
    val scope = rememberCoroutineScope()
    val chatSlice by remember(coordinator) {
        coordinator.chatState
            .map { it.activeCascadeId to it.activeSteps }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.chatState.value.let { it.activeCascadeId to it.activeSteps }
        },
    )
    val activeCascadeId = chatSlice.first
    val activeSteps = chatSlice.second
    val computerName = rememberConversationComputerName(coordinator, activeCascadeId)
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()

    val matchedStep = remember(activeSteps, filePath, stepIndex) {
        if (stepIndex != null) {
            activeSteps.firstOrNull { it.stepIndex == stepIndex }
        } else {
            null
        } ?: if (CodeActionPayload.isPlaceholderUri(filePath)) {
            null
        } else {
            activeSteps.lastOrNull { step ->
                step.codeAction?.let { it.hasResolvedFilePath && FilePatchDiff.matchesFilePath(it.targetFileUri, filePath) } == true ||
                    step.viewFile?.let { FilePatchDiff.matchesFilePath(it.fileUri, filePath) } == true
            }
        }
    }
    val effectiveFilePath = remember(matchedStep, filePath) {
        matchedStep?.codeAction?.takeIf { it.hasResolvedFilePath }?.targetFileUri
            ?: matchedStep?.viewFile?.fileUri?.takeIf { !CodeActionPayload.isPlaceholderUri(it) }
            ?: filePath
    }
    val hasValidFilePath = remember(effectiveFilePath) {
        !CodeActionPayload.isPlaceholderUri(effectiveFilePath)
    }
    val embedKind = remember(effectiveFilePath) {
        MarkdownEmbedKind.detect(effectiveFilePath)
    }
    val isBinaryMediaFile = embedKind.isBinaryRichPreview
    val displayPath = remember(effectiveFilePath, hasValidFilePath) {
        if (hasValidFilePath) FilePatchDiff.cleanDisplayFilePath(effectiveFilePath) else ""
    }
    val fallbackTitle = tr("File change", "文件变更")
    val fileName = remember(displayPath, hasValidFilePath, fallbackTitle) {
        if (hasValidFilePath) {
            displayPath.substringAfterLast('/').ifBlank { displayPath }
        } else {
            fallbackTitle
        }
    }
    val directoryPrefix = remember(displayPath, hasValidFilePath) {
        if (!hasValidFilePath) {
            ""
        } else {
            displayPath.substringBeforeLast('/', missingDelimiterValue = "").let {
                if (it.isEmpty()) "" else "$it/"
            }
        }
    }
    val matchedCodeAction = remember(matchedStep, activeSteps, effectiveFilePath, hasValidFilePath) {
        matchedStep?.codeAction ?: if (!hasValidFilePath) {
            null
        } else {
            activeSteps.asReversed()
                .mapNotNull { it.codeAction }
                .firstOrNull { it.hasResolvedFilePath && FilePatchDiff.matchesFilePath(it.targetFileUri, effectiveFilePath) }
        }
    }
    val matchedViewFile = remember(matchedStep, activeSteps, effectiveFilePath, hasValidFilePath) {
        matchedStep?.viewFile ?: if (!hasValidFilePath) {
            null
        } else {
            activeSteps.asReversed()
                .mapNotNull { it.viewFile }
                .firstOrNull { FilePatchDiff.matchesFilePath(it.fileUri, effectiveFilePath) }
        }
    }

    val synthesizedDiffs = remember(activeSteps) {
        FilePatchDiff.synthesizeFromSteps(activeSteps)
    }
    val effectiveDiffs = remember(reviewState.diffs, synthesizedDiffs, coordinator.isVerificationMode) {
        if (reviewState.diffs.isNotEmpty() || coordinator.isVerificationMode) {
            reviewState.diffs
        } else {
            synthesizedDiffs
        }
    }
    val matchedPatch = remember(effectiveDiffs, effectiveFilePath, hasValidFilePath) {
        if (!hasValidFilePath) {
            null
        } else {
            effectiveDiffs.firstOrNull { FilePatchDiff.matchesFilePath(it.filePath, effectiveFilePath) }
        }
    }

    val stepParsedDiffLines = remember(matchedCodeAction) {
        val ca = matchedCodeAction
        if (ca != null && ca.diffPreviewLines.isNotEmpty()) {
            FilePatchDiff.parseUnifiedDiffLines(ca.diffPreviewLines, startLineHint = ca.startLine)
        } else {
            emptyList()
        }
    }
    val resolvedDiffLines = remember(stepParsedDiffLines, matchedPatch) {
        when {
            stepParsedDiffLines.isNotEmpty() -> stepParsedDiffLines
            matchedPatch != null && matchedPatch.lines.isNotEmpty() -> matchedPatch.lines
            else -> emptyList()
        }
    }
    var displayMode by remember(filePath) { mutableStateOf(SingleFileDisplayMode.DIFF) }
    var remoteResource by remember(filePath) { mutableStateOf<ResolvedEmbedResource?>(null) }
    var isLoadingRemote by remember(filePath) { mutableStateOf(false) }
    var hasFinishedInitialLoad by remember(filePath) { mutableStateOf(false) }
    var loadFailure by remember(filePath) { mutableStateOf<DiffLoadFailure?>(null) }

    val resolvedTextContent = remember(matchedCodeAction, matchedViewFile, remoteResource) {
        matchedCodeAction?.fileContent?.takeIf { it.isNotEmpty() }
            ?: matchedViewFile?.fileContent?.takeIf { it.isNotEmpty() }
            ?: remoteResource?.textContent?.takeIf { it.isNotEmpty() }
    }
    val resolvedRichResource = remember(remoteResource) {
        remoteResource?.takeIf { res ->
            val isPlayable = res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK
            (res.isImage && isPlayable) ||
                (res.isVideo && isPlayable) ||
                (res.isAudio && isPlayable) ||
                (res.isPdf && res.binaryData != null) ||
                (res.isDocument && res.binaryData?.isNotEmpty() == true)
        }
    }

    val additionsCount = remember(matchedCodeAction, matchedPatch, resolvedDiffLines) {
        when {
            matchedCodeAction != null && (matchedCodeAction.additions > 0 || matchedCodeAction.deletions > 0) ->
                matchedCodeAction.additions
            matchedPatch != null -> matchedPatch.additions
            else -> resolvedDiffLines.count { it.kind == DiffLine.Kind.ADDITION }
        }
    }
    val deletionsCount = remember(matchedCodeAction, matchedPatch, resolvedDiffLines) {
        when {
            matchedCodeAction != null && (matchedCodeAction.additions > 0 || matchedCodeAction.deletions > 0) ->
                matchedCodeAction.deletions
            matchedPatch != null -> matchedPatch.deletions
            else -> resolvedDiffLines.count { it.kind == DiffLine.Kind.DELETION }
        }
    }

    val canToggleDiffAndContent = resolvedDiffLines.isNotEmpty() && resolvedTextContent != null
    val effectiveMode = when {
        resolvedDiffLines.isNotEmpty() && (displayMode == SingleFileDisplayMode.DIFF || resolvedTextContent == null) ->
            SingleFileDisplayMode.DIFF
        resolvedTextContent != null -> SingleFileDisplayMode.CONTENT
        else -> SingleFileDisplayMode.DIFF
    }

    val latestResolvedDiffLines by rememberUpdatedState(resolvedDiffLines)
    val latestResolvedTextContent by rememberUpdatedState(resolvedTextContent)
    val latestResolvedRichResource by rememberUpdatedState(resolvedRichResource)
    val latestHasValidFilePath by rememberUpdatedState(hasValidFilePath)
    val latestEffectiveFilePath by rememberUpdatedState(effectiveFilePath)
    val latestIsBinaryMediaFile by rememberUpdatedState(isBinaryMediaFile)
    val loadIfNeeded: suspend (Boolean) -> Unit = { forceTurnDiffReload ->
        val cascadeId = activeCascadeId
        try {
            if (!coordinator.isVerificationMode && cascadeId.isNotBlank()) {
                loadFailure = null
                val needsStepRepair = !latestHasValidFilePath ||
                    (latestResolvedDiffLines.isEmpty() && latestResolvedTextContent == null && latestResolvedRichResource == null)
                if (stepIndex != null && needsStepRepair) {
                    isLoadingRemote = true
                    try {
                        coordinator.repairStepDetailIfNeeded(stepIndex = stepIndex, cascadeId = cascadeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best effort: the diff/embed request below reports its own failure.
                    }
                }
                if (latestIsBinaryMediaFile) {
                    if (latestHasValidFilePath && (forceTurnDiffReload || latestResolvedRichResource == null)) {
                        isLoadingRemote = true
                        val fetched = try {
                            coordinator.resolveEmbedResource(uri = latestEffectiveFilePath, cascadeId = cascadeId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        if (fetched != null) {
                            remoteResource = fetched
                        }
                    }
                } else {
                    val hasNoDiffs = coordinator.reviewStore.state.value.diffs.isEmpty()
                    if (latestResolvedDiffLines.isEmpty() && (forceTurnDiffReload || hasNoDiffs)) {
                        isLoadingRemote = true
                        val matchedSummary = coordinator.conversationSyncStore.state.value.summaries.firstOrNull {
                            it.cascadeId == cascadeId ||
                                dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
                        }
                        coordinator.reviewStore.refreshTurnDiff(
                            client = coordinator.connectionStore.activeClient(),
                            cascadeId = cascadeId,
                            fallbackSteps = coordinator.chatState.value.activeSteps,
                            instanceUuidOverride = matchedSummary?.originInstanceUuid,
                            isCloudHint = matchedSummary?.isCloud == true,
                        )
                    }
                    if (latestResolvedDiffLines.isEmpty() &&
                        latestResolvedTextContent == null &&
                        latestResolvedRichResource == null &&
                        latestHasValidFilePath
                    ) {
                        isLoadingRemote = true
                        val fetched = try {
                            coordinator.resolveEmbedResource(uri = latestEffectiveFilePath, cascadeId = cascadeId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        if (fetched != null) {
                            remoteResource = fetched
                        }
                    }
                    if (latestResolvedDiffLines.isEmpty() &&
                        latestResolvedTextContent == null &&
                        latestResolvedRichResource == null &&
                        remoteResource == null
                    ) {
                        loadFailure = coordinator.reviewStore.state.value.turnDiffLoadFailure
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            if (!latestIsBinaryMediaFile) {
                loadFailure = coordinator.reviewStore.state.value.turnDiffLoadFailure
            }
        } finally {
            isLoadingRemote = false
            hasFinishedInitialLoad = true
        }
    }

    LaunchedEffect(filePath, stepIndex, activeCascadeId) {
        loadIfNeeded(false)
    }
    val isLoading = isLoadingRemote || reviewState.isLoadingTurnDiff ||
        (!hasFinishedInitialLoad && !coordinator.isVerificationMode)

    val copyablePayload = remember(effectiveMode, resolvedDiffLines, resolvedTextContent, displayPath) {
        when {
            effectiveMode == SingleFileDisplayMode.DIFF && resolvedDiffLines.isNotEmpty() ->
                resolvedDiffLines.joinToString("\n") { line ->
                    when (line.kind) {
                        DiffLine.Kind.ADDITION -> "+${line.text}"
                        DiffLine.Kind.DELETION -> "-${line.text}"
                        DiffLine.Kind.HUNK_HEADER -> line.text
                        DiffLine.Kind.CONTEXT -> " ${line.text}"
                    }
                }
            !resolvedTextContent.isNullOrEmpty() -> resolvedTextContent
            else -> displayPath
        }
    }

    return OpenedFile(
        path = effectiveFilePath,
        name = fileName,
        folder = directoryPrefix,
        hasPath = hasValidFilePath,
        cascadeId = activeCascadeId,
        embedKind = embedKind,
        mode = effectiveMode,
        hasBothModes = canToggleDiffAndContent,
        diffLines = resolvedDiffLines,
        hiddenLines = remember(resolvedDiffLines) { FilePatchDiff.hiddenLineCountsByHunkLineId(resolvedDiffLines) },
        textLines = remember(resolvedTextContent) {
            resolvedTextContent?.takeIf { it.isNotEmpty() }?.replace("\r\n", "\n")?.split('\n').orEmpty()
        },
        firstLine = (matchedViewFile?.startLine ?: 1).coerceAtLeast(1),
        additions = additionsCount,
        deletions = deletionsCount,
        readLines = matchedViewFile?.takeIf { !isBinaryMediaFile }?.let { "L${it.startLine}–${it.endLine}" },
        hasPreview = resolvedRichResource != null && hasValidFilePath,
        description = matchedCodeAction?.takeIf { it.hasMeaningfulDescription }?.description.orEmpty(),
        changedFiles = effectiveDiffs.size,
        isLoading = isLoading,
        failure = loadFailure,
        computerName = computerName,
        toCopy = copyablePayload,
        onShow = { displayMode = it },
        onRetry = { scope.launch { loadIfNeeded(true) } },
    )
}

private fun SheetListScope.openedFile(
    coordinator: AntigravityCoreCoordinator,
    file: OpenedFile,
    copied: CopiedMark,
    language: AppLanguage,
    onOpenReview: (() -> Unit)?,
) {
    if (file.hasBothModes) {
        tabs(
            tabs = listOf(
                SheetTab(SingleFileDisplayMode.DIFF, "btn-single-file-mode-diff") { language.t("Diff", "变更") },
                SheetTab(SingleFileDisplayMode.CONTENT, "btn-single-file-mode-content") { language.t("File", "全文") },
            ),
            selected = file.mode,
            onSelect = file.onShow,
            tag = "single-file-mode",
        )
    }
    when {
        file.mode == SingleFileDisplayMode.DIFF && file.diffLines.isNotEmpty() -> changes(file, language)
        file.mode == SingleFileDisplayMode.CONTENT && file.textLines.isNotEmpty() -> wholeFile(file, language)
        file.hasPreview -> item(key = "preview") { FilePreview(coordinator, file) }
        file.isLoading -> item(key = "loading") {
            DiffLoadingSkeleton(
                contentDescription = UeWords.loading(language.t("file changes", "文件变更"), language),
                rowCount = 3,
                modifier = Modifier.testTag("single-file-loading-skeleton"),
            )
        }
        file.failure != null -> item(key = "failure") {
            DiffLoadFailureView(
                failure = file.failure,
                computerName = file.computerName,
                title = if (file.failure.kind == DiffLoadFailure.Kind.OTHER) {
                    UeWords.couldnt(language.t("load this file’s changes", "加载这个文件的变更"), language)
                } else {
                    null
                },
                onRetry = file.onRetry,
            )
        }
        else -> item(key = "nothing") {
            NothingToShow(file, copied, canRetry = !coordinator.isVerificationMode, onOpenReview = onOpenReview)
        }
    }
}

private fun SheetListScope.changes(file: OpenedFile, language: AppLanguage) {
    section(title = language.t("Changes", "变更"), trailing = { FileTotals(file) }, isOneText = true) {
        items(file.diffLines, key = { it.id }) { line ->
            if (line.kind == DiffLine.Kind.HUNK_HEADER) {
                DiffHunkGapRow(header = line.text, hiddenLineCount = file.hiddenLines[line.id])
            } else {
                UnifiedDiffCodeRow(line = line)
            }
        }
    }
}

private fun SheetListScope.wholeFile(file: OpenedFile, language: AppLanguage) {
    section(title = language.t("Whole file", "全文"), trailing = { FileTotals(file) }, isOneText = true) {
        items(file.textLines.withIndex().toList(), key = { it.index }) { (index, line) ->
            SingleFilePlainCodeRow(lineNumber = file.firstLine + index, text = line)
        }
    }
}

/** How much changed, or which lines were read. */
@Composable
private fun FileTotals(file: OpenedFile) {
    val style = LocalPocketIonStyle.current
    val tag = Modifier.testTag("single-file-totals")
    if (file.additions > 0 || file.deletions > 0) {
        ChangedLinesText(additions = file.additions, deletions = file.deletions, modifier = tag)
    } else if (file.readLines != null) {
        Text(text = file.readLines, style = style.typography.mono12, color = style.colors.inkSecondary, modifier = tag)
    }
}

@Composable
private fun FilePreview(coordinator: AntigravityCoreCoordinator, file: OpenedFile) {
    val resolver = remember(coordinator, file.cascadeId) {
        val resolve: suspend (String) -> ResolvedEmbedResource? = { uri ->
            coordinator.resolveEmbedResource(uri = uri, cascadeId = file.cascadeId)
        }
        resolve
    }
    val moreLoader = remember(coordinator, file.cascadeId) {
        val loadMore: suspend (ResolvedEmbedResource) -> ResolvedEmbedResource? = { current ->
            coordinator.loadMoreEmbedResource(current = current, cascadeId = file.cascadeId)
        }
        loadMore
    }
    CompositionLocalProvider(
        LocalEmbedResourceResolver provides resolver,
        LocalEmbedResourceMoreLoader provides moreLoader,
    ) {
        Box(modifier = Modifier.fillMaxWidth().testTag("single-file-rich-preview")) {
            MarkdownAgentEmbedCard(
                src = file.path,
                explicitTitle = file.name,
                kind = file.embedKind,
                isStreamingIncomplete = false,
            )
        }
    }
}

@Composable
private fun NothingToShow(file: OpenedFile, copied: CopiedMark, canRetry: Boolean, onOpenReview: (() -> Unit)?) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val isMedia = file.embedKind.isBinaryRichPreview
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = style.spacing.s28),
        verticalArrangement = Arrangement.spacedBy(style.spacing.s12),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AntigravityFileIcon(path = file.path, container = AntigravityFileIconContainer.ANDROID_ROW_BOX)
        if (file.description.isNotBlank()) {
            Text(
                text = file.description,
                style = style.typography.bodyMedium,
                color = style.colors.inkReading,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            text = ComputerWords.fill(
                if (isMedia) {
                    tr("{name} didn’t send a preview of this file.", "{name} 没有返回此文件的预览。")
                } else {
                    tr("{name} didn’t send the line changes for this step.", "{name} 没有返回此步骤的逐行变更。")
                },
                file.computerName,
                language,
            ),
            style = style.typography.bodyMedium,
            color = style.colors.inkSecondary,
            textAlign = TextAlign.Center,
        )
        if (isMedia && file.hasPath && canRetry) {
            PocketIonPrimaryButton(text = UeWords.retry(language), onClick = file.onRetry, size = PocketIonButtonSize.SMALL_40)
        }
        if (file.hasPath) {
            PocketIonSecondaryButton(
                text = if (copied.key == COPIED_PATH) tr("Copied path", "已复制路径") else tr("Copy file path", "复制文件路径"),
                onClick = { copied.copy(COPIED_PATH, FilePatchDiff.cleanDisplayFilePath(file.path)) },
                size = PocketIonButtonSize.SMALL_40,
            )
        } else if (onOpenReview != null && file.changedFiles == 1) {
            PocketIonSecondaryButton(
                text = tr("Review changed files", "查看变更文件"),
                onClick = onOpenReview,
                size = PocketIonButtonSize.SMALL_40,
            )
        }
    }
}

@Composable
private fun ReviewAllFilesButton(count: Int, onOpen: () -> Unit) {
    PocketIonSecondaryButton(
        text = tr("Review all $count changed files", "审查全部 $count 个变更文件"),
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().testTag("btn-single-file-open-full-review"),
    )
}

/**
 * Shared Board 114 / 115 unified diff code row:
 * - 2dp left inset accent stripe (`slotEmerald` addition / `slotCoral` deletion)
 * - Subtle 9% / 10% row tint wash
 * - `36dp` right-aligned line-number gutter + `14dp` sign (`+` / `−`) + syntax-highlighted monospace code.
 */
@Composable
internal fun UnifiedDiffCodeRow(
    line: DiffLine,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isAdd = line.kind == DiffLine.Kind.ADDITION
    val isDel = line.kind == DiffLine.Kind.DELETION

    val rowBg = when {
        isAdd -> colors.slotEmerald.copy(alpha = if (colors.isDark) 0.09f else 0.11f)
        isDel -> colors.slotCoral.copy(alpha = if (colors.isDark) 0.10f else 0.11f)
        else -> Color.Transparent
    }
    val stripeColor = when {
        isAdd -> colors.slotEmerald
        isDel -> colors.slotCoral
        else -> Color.Transparent
    }
    val signSymbol = when {
        isAdd -> "+"
        isDel -> "−"
        else -> " "
    }
    val signColor = when {
        isAdd -> colors.diffAdditionText
        isDel -> colors.diffDeletionText
        else -> Color.Transparent
    }

    val highlightedCode = remember(line.text, line.wordHighlightRange, line.kind, colors) {
        AndroidDiffLineHighlightCache.getOrCompute(line, colors)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.s24)
            .background(colors.surfaceCodeBlock)
            .background(rowBg)
            .drawBehind {
                if (stripeColor.alpha > 0f) {
                    drawRect(color = stripeColor, size = Size(2.dp.toPx(), size.height))
                }
            }
            .padding(end = spacing.s12, top = spacing.s4, bottom = spacing.s4),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = line.displayLineNumber?.toString().orEmpty(),
            style = style.typography.monoCompact,
            color = colors.inkLineNumber,
            textAlign = TextAlign.End,
            modifier = Modifier
                .width(DiffNumberColumn)
                .padding(end = spacing.s10),
        )
        Text(
            text = signSymbol,
            style = style.typography.mono12,
            color = signColor,
            modifier = Modifier.width(DiffSignColumn),
        )
        Text(
            text = highlightedCode,
            style = style.typography.mono12,
            color = colors.inkBody,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SingleFilePlainCodeRow(
    lineNumber: Int,
    text: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.s24)
            .background(colors.surfaceCodeBlock)
            .padding(end = spacing.s12, top = spacing.s4, bottom = spacing.s4),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = lineNumber.toString(),
            style = style.typography.monoCompact,
            color = colors.inkLineNumber,
            textAlign = TextAlign.End,
            modifier = Modifier
                .width(DiffNumberColumn)
                .padding(end = spacing.s10),
        )
        Spacer(modifier = Modifier.width(DiffSignColumn))
        Text(
            text = text.ifEmpty { " " },
            style = style.typography.mono12,
            color = colors.inkBody,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Line number with its 10dp gap, then the sign; code starts 60dp in. */
private val DiffNumberColumn = 46.dp
private val DiffSignColumn = 14.dp

private val DIFF_SYNTAX_KEYWORDS: Set<String> = setOf(
    "type", "struct", "const", "func", "defer", "return", "if", "else", "for", "var", "let", "val", "fun",
)

private val DIFF_SYNTAX_TYPES: Set<String> = setOf(
    "float64", "string", "bool", "int", "Time", "Mutex", "Limiter", "Router", "String", "Int", "Bool",
)

/**
 * Bounded cross-scroll cache for syntax-highlighted diff lines shared by [TurnDiffReviewScreen]
 * and [SingleFileDiffSheet] (parity with iOS `DiffLineHighlightCache`), preventing per-row
 * re-tokenization while flinging through multi-file code diffs.
 */
internal object AndroidDiffLineHighlightCache {
    private const val MAX_ENTRIES = 2_048
    private val cache = object : LinkedHashMap<String, AnnotatedString>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_ENTRIES
    }

    fun getOrCompute(
        line: DiffLine,
        colors: AntigravityExtendedColors,
    ): AnnotatedString {
        if (line.text.length > 2_048) {
            return buildSyntaxHighlightedDiffLine(line, colors)
        }
        val key = "${colors.isDark}|${line.kind.ordinal}|${line.wordHighlightRange.orEmpty()}|${line.text}"
        synchronized(cache) {
            cache[key]?.let { return it }
        }
        val built = buildSyntaxHighlightedDiffLine(line, colors)
        synchronized(cache) {
            cache[key] = built
        }
        return built
    }

    fun peekForTesting(line: DiffLine, colors: AntigravityExtendedColors): AnnotatedString? {
        val key = "${colors.isDark}|${line.kind.ordinal}|${line.wordHighlightRange.orEmpty()}|${line.text}"
        return synchronized(cache) { cache[key] }
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
    }
}

internal fun buildSyntaxHighlightedDiffLine(
    line: DiffLine,
    colors: AntigravityExtendedColors,
): AnnotatedString = buildAnnotatedString {
    val text = line.text
    val highlight = line.wordHighlightRange
    val highlightStart = if (!highlight.isNullOrEmpty()) text.indexOf(highlight) else -1

    var i = 0
    var plainStart = -1
    fun flushPlain(end: Int) {
        if (plainStart >= 0 && plainStart < end) {
            append(text.substring(plainStart, end))
        }
        plainStart = -1
    }

    while (i < text.length) {
        if (highlight != null && highlightStart >= 0 && i == highlightStart) {
            flushPlain(i)
            val bg = when (line.kind) {
                DiffLine.Kind.DELETION -> colors.slotCoral.copy(alpha = if (colors.isDark) 0.34f else 0.22f)
                DiffLine.Kind.ADDITION -> colors.slotEmerald.copy(alpha = if (colors.isDark) 0.32f else 0.22f)
                else -> colors.surfaceSelectionTint
            }
            withStyle(SpanStyle(background = bg, color = colors.inkReading, fontWeight = FontWeight.Medium)) {
                append(highlight)
            }
            i += highlight.length
            continue
        }
        val ch = text[i]
        if (ch == '"') {
            flushPlain(i)
            var j = i + 1
            while (j < text.length && text[j] != '"') j++
            if (j < text.length) j++
            withStyle(SpanStyle(color = colors.syntaxString)) { append(text.substring(i, j)) }
            i = j
            continue
        }
        if (ch.isLetter() || ch == '_') {
            var j = i
            while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
            val token = text.substring(i, j)
            val tint = when {
                token in DIFF_SYNTAX_KEYWORDS -> colors.syntaxKeyword
                token in DIFF_SYNTAX_TYPES -> colors.syntaxType
                else -> null
            }
            if (tint != null) {
                flushPlain(i)
                withStyle(SpanStyle(color = tint)) { append(token) }
            } else if (plainStart < 0) {
                plainStart = i
            }
            i = j
        } else if (ch.isDigit()) {
            flushPlain(i)
            var j = i + 1
            while (j < text.length && (text[j].isDigit() || text[j] == '.')) j++
            withStyle(SpanStyle(color = colors.syntaxNumber)) { append(text.substring(i, j)) }
            i = j
        } else {
            if (plainStart < 0) plainStart = i
            i++
        }
    }
    flushPlain(text.length)
}
