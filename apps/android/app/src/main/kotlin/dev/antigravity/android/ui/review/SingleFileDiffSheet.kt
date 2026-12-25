package dev.antigravity.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.LocalEmbedResourceMoreLoader
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.MarkdownAgentEmbedCard
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class SingleFileDisplayMode {
    DIFF,
    CONTENT,
}

/**
 * Board 115 (`v2-and-file-diff.png`) Single-File Diff & Full Content modal bottom sheet:
 * - Material 3 partial-height bottom sheet (`r28` top corners, drag handle, `surfaceSheetContainer`)
 * - Compact header (`40×40dp r12` MIT file icon + filename + `directory/ · +A −D` + Copy + `Done`)
 * - Monochrome inverted `Diff` / `File` mode pills (`30dp` height)
 * - Edge-to-edge `LazyColumn` code well (`surfaceCodeBlock`) with 2dp left accent stripes
 * - Optional one-tap footer escalation to `TurnDiffReviewScreen`.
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
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val context = LocalContext.current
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
    val lang = LocalAppLanguage.current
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
    var didCopy by remember(filePath) { mutableStateOf(false) }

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

    fun copyToClipboard(payload: String) {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(fileName, payload))
        didCopy = true
        scope.launch {
            delay(1500L)
            didCopy = false
        }
    }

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

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-single-file-diff"),
        sheetModifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.94f),
        showDragHandle = true,
        containerColor = colors.surfaceSheetContainer,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            // Board 115 Header Row: 40×40 r12 MIT icon + filename & dir/counts + Copy + Done
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s14, vertical = spacing.s4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s10),
            ) {
                AntigravityFileIcon(
                    path = displayPath,
                    container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    Text(
                        text = fileName,
                        style = style.typography.mono14.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("single-file-diff-title"),
                    )
                    if (directoryPrefix.isNotEmpty() || additionsCount > 0 || deletionsCount > 0 || (matchedViewFile != null && !isBinaryMediaFile)) {
                        Text(
                            text = buildAnnotatedString {
                                if (directoryPrefix.isNotEmpty()) {
                                    withStyle(SpanStyle(color = colors.inkSecondary)) {
                                        append(directoryPrefix)
                                    }
                                }
                                if (additionsCount > 0 || deletionsCount > 0) {
                                    if (directoryPrefix.isNotEmpty()) {
                                        withStyle(SpanStyle(color = colors.inkSecondary)) {
                                            append(" · ")
                                        }
                                    }
                                    if (additionsCount > 0) {
                                        withStyle(SpanStyle(color = colors.diffAdditionText)) {
                                            append("+$additionsCount")
                                        }
                                    }
                                    if (additionsCount > 0 && deletionsCount > 0) {
                                        append(" ")
                                    }
                                    if (deletionsCount > 0) {
                                        withStyle(SpanStyle(color = colors.diffDeletionText)) {
                                            append("−$deletionsCount")
                                        }
                                    }
                                } else if (matchedViewFile != null && !isBinaryMediaFile) {
                                    if (directoryPrefix.isNotEmpty()) {
                                        withStyle(SpanStyle(color = colors.inkSecondary)) {
                                            append(" · ")
                                        }
                                    }
                                    withStyle(SpanStyle(color = colors.inkSecondary)) {
                                        append("L${matchedViewFile.startLine}–${matchedViewFile.endLine}")
                                    }
                                }
                            },
                            style = style.typography.mono12,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                }

                if (copyablePayload.isNotEmpty()) {
                    PocketIonTopBarIconButton(
                        icon = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = tr("Copy", "复制"),
                        onClick = { copyToClipboard(copyablePayload) },
                        tint = if (didCopy) colors.slotEmeraldText else colors.inkSecondary,
                        iconSize = style.iconSizes.row,
                        modifier = Modifier.testTag("btn-single-file-copy"),
                    )
                }

                PocketIonTextActionButton(
                    text = UeWords.done(lang),
                    onClick = onDismiss,
                    size = PocketIonButtonSize.SMALL_40,
                    tint = colors.inkReading,
                    modifier = Modifier.testTag("btn-single-file-done"),
                )
            }

            // Board 115 Mode Pills (`Diff` | `File`)
            if (canToggleDiffAndContent) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.s14, vertical = spacing.s8),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SingleFileModePill(
                        label = tr("Diff", "变更"),
                        selected = effectiveMode == SingleFileDisplayMode.DIFF,
                        onClick = { displayMode = SingleFileDisplayMode.DIFF },
                    )
                    SingleFileModePill(
                        label = tr("File", "全文"),
                        selected = effectiveMode == SingleFileDisplayMode.CONTENT,
                        onClick = { displayMode = SingleFileDisplayMode.CONTENT },
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(spacing.s8))
            }

            HorizontalDivider(
                thickness = style.metrics.dividerThickness,
                color = colors.cardBorder,
            )

            // Edge-to-edge LazyColumn code / diff well (eliminates eager Column jank on large files)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(colors.surfaceCodeBlock),
            ) {
                when {
                    effectiveMode == SingleFileDisplayMode.DIFF && resolvedDiffLines.isNotEmpty() -> {
                        val hiddenLineCounts = remember(resolvedDiffLines) {
                            FilePatchDiff.hiddenLineCountsByHunkLineId(resolvedDiffLines)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = spacing.s6),
                        ) {
                            items(
                                items = resolvedDiffLines,
                                key = { line -> line.id },
                                contentType = { line -> line.kind },
                            ) { line ->
                                if (line.kind == DiffLine.Kind.HUNK_HEADER) {
                                    DiffHunkGapRow(
                                        header = line.text,
                                        hiddenLineCount = hiddenLineCounts[line.id],
                                    )
                                } else {
                                    UnifiedDiffCodeRow(line = line)
                                }
                            }
                        }
                    }

                    effectiveMode == SingleFileDisplayMode.CONTENT && !resolvedTextContent.isNullOrEmpty() -> {
                        val contentLines = remember(resolvedTextContent) {
                            resolvedTextContent.replace("\r\n", "\n").split('\n')
                        }
                        val startLine = (matchedViewFile?.startLine ?: 1).coerceAtLeast(1)
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = spacing.s6),
                        ) {
                            itemsIndexed(
                                items = contentLines,
                                key = { idx, _ -> idx },
                            ) { idx, lineText ->
                                SingleFilePlainCodeRow(
                                    lineNumber = startLine + idx,
                                    text = lineText,
                                )
                            }
                        }
                    }

                    resolvedRichResource != null && hasValidFilePath -> {
                        val embedResolver = remember(coordinator, activeCascadeId) {
                            val fn: suspend (String) -> ResolvedEmbedResource? = { uri ->
                                coordinator.resolveEmbedResource(uri = uri, cascadeId = activeCascadeId)
                            }
                            fn
                        }
                        val embedMoreLoader = remember(coordinator, activeCascadeId) {
                            val fn: suspend (ResolvedEmbedResource) -> ResolvedEmbedResource? = { current ->
                                coordinator.loadMoreEmbedResource(current = current, cascadeId = activeCascadeId)
                            }
                            fn
                        }
                        CompositionLocalProvider(
                            LocalEmbedResourceResolver provides embedResolver,
                            LocalEmbedResourceMoreLoader provides embedMoreLoader,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(colors.surfaceSheetContainer)
                                    .verticalScroll(rememberScrollState())
                                    .padding(spacing.s16)
                                    .testTag("single-file-rich-preview"),
                            ) {
                                MarkdownAgentEmbedCard(
                                    src = effectiveFilePath,
                                    explicitTitle = fileName,
                                    kind = embedKind,
                                    isStreamingIncomplete = false,
                                )
                            }
                        }
                    }

                    isLoading -> {
                        DiffLoadingSkeleton(
                            contentDescription = tr("Loading file changes", "正在加载文件变更"),
                            rowCount = 3,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colors.surfaceSheetContainer)
                                .testTag("single-file-loading-skeleton"),
                        )
                    }

                    loadFailure != null -> loadFailure?.let { failure ->
                        DiffLoadFailureView(
                            failure = failure,
                            computerName = computerName,
                            title = if (failure.kind == DiffLoadFailure.Kind.OTHER) {
                                UeWords.couldnt(tr("load this file’s changes", "加载这个文件的变更"), lang)
                            } else {
                                null
                            },
                            onRetry = { scope.launch { loadIfNeeded(true) } },
                            modifier = Modifier.background(colors.surfaceSheetContainer),
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colors.surfaceSheetContainer)
                                .padding(horizontal = spacing.s28),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AntigravityFileIcon(
                                path = displayPath,
                                container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                            )
                            Spacer(modifier = Modifier.height(spacing.s10))
                            Text(
                                text = fileName,
                                style = style.typography.mono14.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                            val desc = matchedCodeAction?.takeIf { it.hasMeaningfulDescription }?.description.orEmpty()
                            if (desc.isNotBlank()) {
                                Spacer(modifier = Modifier.height(spacing.s6))
                                Text(
                                    text = desc,
                                    style = style.typography.secondary,
                                    color = colors.inkSecondary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(modifier = Modifier.height(spacing.s8))
                            Text(
                                text = ComputerWords.fill(
                                    if (isBinaryMediaFile) {
                                        tr("{name} didn’t send a preview of this file.", "{name} 没有返回此文件的预览。")
                                    } else {
                                        tr("{name} didn’t send the line changes for this step.", "{name} 没有返回此步骤的逐行变更。")
                                    },
                                    computerName,
                                    lang,
                                ),
                                style = style.typography.secondary,
                                color = colors.inkMuted,
                                textAlign = TextAlign.Center,
                            )
                            if (isBinaryMediaFile && hasValidFilePath && !coordinator.isVerificationMode) {
                                Spacer(modifier = Modifier.height(spacing.s14))
                                PocketIonPrimaryButton(
                                    text = UeWords.retry(lang),
                                    onClick = { scope.launch { loadIfNeeded(true) } },
                                    size = PocketIonButtonSize.SMALL_40,
                                )
                            }
                            if (hasValidFilePath) {
                                Spacer(modifier = Modifier.height(spacing.s14))
                                PocketIonSecondaryButton(
                                    text = if (didCopy) {
                                        tr("Copied path", "已复制路径")
                                    } else {
                                        tr("Copy file path", "复制文件路径")
                                    },
                                    onClick = { copyToClipboard(displayPath) },
                                    size = PocketIonButtonSize.SMALL_40,
                                )
                            } else if (effectiveDiffs.isNotEmpty() && onOpenFullReview != null) {
                                Spacer(modifier = Modifier.height(spacing.s14))
                                PocketIonSecondaryButton(
                                    text = tr("Review changed files", "查看变更文件"),
                                    onClick = {
                                        onDismiss()
                                        onOpenFullReview()
                                    },
                                    size = PocketIonButtonSize.SMALL_40,
                                )
                            }
                        }
                    }
                }
            }

            if (effectiveDiffs.size > 1 && onOpenFullReview != null) {
                HorizontalDivider(
                    thickness = style.metrics.dividerThickness,
                    color = colors.cardBorder,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceElevated)
                        .clickable {
                            coordinator.reviewStore.hydrateFromStepsIfEmpty(coordinator.chatState.value.activeSteps)
                            coordinator.reviewStore.selectDiffFileByPath(displayPath)
                            onDismiss()
                            onOpenFullReview()
                        }
                        .defaultMinSize(minHeight = style.metrics.minTouchTarget)
                        .padding(horizontal = spacing.s16, vertical = spacing.s12)
                        .testTag("btn-single-file-open-full-review"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = tr(
                            "Review all ${effectiveDiffs.size} changed files",
                            "审查全部 ${effectiveDiffs.size} 个变更文件",
                        ),
                        style = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                    )
                    Icon(
                        imageVector = LineGlyphs.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.row),
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleFileModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.monochromeCtaBackground else Color.Transparent,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "singleFileModePillBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) colors.monochromeCtaForeground else colors.inkSecondary,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "singleFileModePillFg",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(style.radii.attachmentChip),
        color = bgColor,
        modifier = Modifier
            .antigravityTactilePress(interactionSource = interactionSource)
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
    ) {
        Box(
            modifier = Modifier
                .height(style.metrics.attachmentChipHeight)
                .padding(horizontal = spacing.s14),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = style.typography.eyebrow,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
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
