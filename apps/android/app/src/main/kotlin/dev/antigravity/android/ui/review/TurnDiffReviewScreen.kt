package dev.antigravity.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.DesignCanvasOpenRequest
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.ui.design.DesignCanvasModalScreen
import dev.antigravity.shared.model.DesignArtifactDetector
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonFilterPill
import dev.antigravity.android.core.ui.components.PocketIonFrameButton
import dev.antigravity.android.core.ui.components.PocketIonFrameCopyButton
import dev.antigravity.android.core.ui.components.PocketIonFullScreenFrame
import dev.antigravity.android.core.ui.components.PocketIonGroupedCard
import dev.antigravity.android.core.ui.components.PocketIonMarkdownDocumentLazyList
import dev.antigravity.android.core.ui.components.PocketIonMenuItem
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.PocketIonWaitingRoom
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.StateCardRoom
import dev.antigravity.android.ui.conversationPageContent
import dev.antigravity.android.ui.isFailure
import dev.antigravity.android.ui.rememberConversationComputer
import dev.antigravity.android.ui.rememberPageRetry
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.AlertWords
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.JupyterCellKind
import dev.antigravity.shared.model.JupyterNotebookDocument
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.TurnChangesFormatting
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.CapabilitySupportState
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Boards 114 & 117 (`v2-and-diff-review.png` & `v2-and-diff-revert.png`) Conversation Changes screen:
 * - Material 3 Top App Bar (`←`, `"Conversation changes"` + conversation subtitle, Go-to-file list icon, More `⋮`)
 * - Summary metadata line (`N files · +A −D · since your first message`) + 4dp proportional Emerald/Coral bar
 * - Collapsible `r16` file cards emitted as flat `LazyColumn` items (40×40 r12 MIT file icon, filename + dir,
 *   `+A −D`, `⋯` actions, rotating chevron) with `#0B0C0E` diff well and 2dp left accent stripes
 * - Board 117 Revert File modal dialog gated strictly on `HostCapability.GIT_VCS` with truthful copy.
 */
@Composable
fun TurnDiffReviewScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val turnChangesState by coordinator.turnChangesState.collectAsStateWithLifecycle()
    val turnScope = turnChangesState.activeReviewScope
    val chatSlice by remember(coordinator) {
        coordinator.chatState
            .map { it.activeCascadeId to it.activeSteps }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.chatState.value.let { it.activeCascadeId to it.activeSteps }
        },
    )
    val scope = rememberCoroutineScope()

    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = turnScope?.cascadeId?.takeIf { it.isNotBlank() }
        ?: chatSlice.first.ifBlank { if (isVerify) "cas-rate-limiter" else "" }
    val activeSteps = chatSlice.second
    val turnScopeKey = remember(coordinator, activeCascadeId) { coordinator.turnChangesScopeKey(activeCascadeId) }
    val scopedTurnState = if (turnScope != null) {
        turnChangesState.diffStateFor(turnScopeKey, turnScope.cascadeId, turnScope.turnStepIndex)
    } else {
        null
    }
    DisposableEffect(coordinator) {
        onDispose {
            coordinator.clearTurnDiffReviewScope()
        }
    }
    val activeSummary by remember(coordinator, activeCascadeId) {
        coordinator.syncState
            .map { sync ->
                sync.summaries.firstOrNull {
                    it.cascadeId == activeCascadeId ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                }
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activeCascadeId) {
            coordinator.syncState.value.summaries.firstOrNull {
                it.cascadeId == activeCascadeId ||
                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
            }
        },
    )
    val headerSubtitle = if (isVerify) {
        "Add rate limiter"
    } else {
        activeSummary?.title?.trim()?.takeIf { it.isNotEmpty() } ?: tr("Conversation changes", "本次对话的改动")
    }

    // Revert File (`GitDiscard` / `GitDiscardFile`) requires `HostCapability.GIT_VCS` (not `TURN_DIFF`)
    // and is always disabled in turn-scoped review because `GitDiscard` drops all uncommitted edits.
    var hostSupportsGitVcs by remember { mutableStateOf(false) }
    var hasFinishedInitialLoad by remember(activeCascadeId, turnScope?.turnStepIndex) { mutableStateOf(false) }
    // Without a computer to ask a read ends at once and says nothing, so only one that got an answer counts.
    var hasReadDiffs by remember(activeCascadeId, turnScope?.turnStepIndex) { mutableStateOf(isVerify || activeCascadeId.isBlank()) }
    val computer = rememberConversationComputer(coordinator, activeSummary, activeCascadeId)

    val loadDiffs: suspend () -> Unit = {
        val started = android.os.SystemClock.elapsedRealtime()
        var outcome = "cancelled"
        try {
            if (turnScope != null) {
                val client = coordinator.connectionStore.activeClient()
                coordinator.loadScopedTurnDiff(scope = turnScope, forceRefresh = false)
                val scopedAfter = coordinator.turnChangesState.value.diffStateFor(
                    turnScopeKey,
                    turnScope.cascadeId,
                    turnScope.turnStepIndex,
                )
                val scopedFailure = scopedAfter.failure
                hasReadDiffs = hasReadDiffs || (client != null && scopedFailure == null)
                outcome = when {
                    client == null -> "noClient"
                    scopedFailure != null -> "failed kind=${scopedFailure.kind}"
                    else -> "resolved"
                }
            } else {
                val latestSteps = coordinator.chatState.value.activeSteps
                coordinator.reviewStore.hydrateFromStepsIfEmpty(latestSteps)
                val client = coordinator.connectionStore.activeClient()
                hostSupportsGitVcs = client?.capabilityProfile()?.supportState(HostCapability.GIT_VCS) ==
                    CapabilitySupportState.SUPPORTED
                coordinator.connectionStore.recordDiagnosticEvent(
                    "Diff.start",
                    "client=${client != null} steps=${latestSteps.size}",
                )
                coordinator.reviewStore.refreshTurnDiff(
                    client = client,
                    cascadeId = activeCascadeId,
                    fallbackSteps = latestSteps,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                    isCloudHint = activeSummary?.isCloud == true,
                )
                val failure = coordinator.reviewStore.state.value.turnDiffLoadFailure
                hasReadDiffs = hasReadDiffs || (client != null && failure == null)
                outcome = when {
                    client == null -> "noClient"
                    failure != null -> "failed kind=${failure.kind}"
                    else -> "resolved"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            outcome = "failed"
        } finally {
            hasFinishedInitialLoad = true
            val files = if (turnScope != null) {
                coordinator.turnChangesState.value.diffStateFor(
                    turnScopeKey,
                    turnScope.cascadeId,
                    turnScope.turnStepIndex,
                ).diffs
            } else {
                coordinator.reviewStore.state.value.diffs
            }
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            coordinator.connectionStore.recordDiagnosticEvent(
                "Diff.end",
                "$outcome files=${files.size} lines=${files.sumOf { it.lines.size }} elapsedMs=$elapsed",
            )
        }
    }

    // It runs again when there is a computer to ask.
    LaunchedEffect(activeCascadeId, turnScope?.turnStepIndex, computer.canAnswer) {
        if (!isVerify && activeCascadeId.isNotBlank()) {
            loadDiffs()
        }
    }
    val retry = rememberPageRetry(coordinator, activeCascadeId)
    val retryLoad: () -> Unit = {
        retry.run(computer) {
            if (turnScope != null) {
                coordinator.loadScopedTurnDiff(scope = turnScope, forceRefresh = true)
            } else {
                loadDiffs()
            }
        }
    }
    val isLoadingDiffs = if (turnScope != null) {
        !isVerify && activeCascadeId.isNotBlank() && ((scopedTurnState?.isLoading == true) || !hasFinishedInitialLoad)
    } else {
        !isVerify && activeCascadeId.isNotBlank() &&
            (reviewState.isLoadingTurnDiff || !hasFinishedInitialLoad)
    }
    val loadFailure = if (turnScope != null) {
        scopedTurnState?.failure?.takeIf { !isVerify && !scopedTurnState.isLoading }
    } else {
        reviewState.turnDiffLoadFailure?.takeIf { !isVerify && !reviewState.isLoadingTurnDiff }
    }

    val diffs = remember(turnScope, scopedTurnState?.diffs, reviewState.diffs, activeSteps, isVerify) {
        if (turnScope != null) {
            scopedTurnState?.diffs.orEmpty()
        } else if (reviewState.diffs.isNotEmpty() || isVerify) {
            reviewState.diffs
        } else {
            FilePatchDiff.synthesizeFromSteps(activeSteps)
        }
    }
    val pageContent = retry.shown(
        now = conversationPageContent(
            hasContent = diffs.isNotEmpty(),
            hasRead = hasReadDiffs,
            failure = loadFailure?.reason,
            computer = computer,
        ),
        computer = computer,
    )
    // The store forgets why a read failed as soon as the next one starts. The card stays until that one ends.
    var lastFailure by remember(activeCascadeId, turnScope?.turnStepIndex) { mutableStateOf<DiffLoadFailure?>(null) }
    SideEffect { if (loadFailure != null || (!isLoadingDiffs && !retry.isRunning)) lastFailure = loadFailure }
    val loading = rememberPocketIonLoadingState(isLoading = pageContent == PageContent.BARS)
    val totalAdditions = remember(diffs, turnScope) {
        if (turnScope != null && diffs.isEmpty()) turnScope.summary.totalAdditions
        else diffs.sumOf { it.additions.coerceAtLeast(0) }
    }
    val totalDeletions = remember(diffs, turnScope) {
        if (turnScope != null && diffs.isEmpty()) turnScope.summary.totalDeletions
        else diffs.sumOf { it.deletions.coerceAtLeast(0) }
    }
    val canRevertLiveFiles = !isVerify && turnScope == null && hostSupportsGitVcs

    // Expand the targeted/first file by default (matches Board 114 & keeps diff-line-29 immediately visible).
    var expandedFileIndices by remember(activeCascadeId, turnScope?.turnStepIndex) {
        val initial = if (turnScope != null) 0 else reviewState.selectedDiffFileIndex.coerceAtLeast(0)
        mutableStateOf(setOf(initial))
    }

    val listItems = remember(diffs, expandedFileIndices, isLoadingDiffs, isVerify) {
        buildDiffListItems(
            diffs = diffs,
            expandedFileIndices = expandedFileIndices,
            isLoadingLines = isLoadingDiffs,
            isVerify = isVerify,
        )
    }
    val headerItemIndices = remember(listItems) {
        listItems.withIndex().filter { it.value is DiffListItem.FileHeader }.associate {
            (it.value as DiffListItem.FileHeader).fileIndex to it.index
        }
    }
    val listState = rememberLazyListState()

    val toast = LocalPocketIonToast.current
    var revertTarget by remember { mutableStateOf<FilePatchDiff?>(null) }
    var showGoToFile by remember { mutableStateOf(false) }
    var showTopOverflow by remember { mutableStateOf(false) }
    var openedFilePath by remember { mutableStateOf<String?>(null) }
    var didInitialScroll by remember(activeCascadeId, turnScope?.turnStepIndex, turnScope?.initialFocusFileUri) {
        mutableStateOf(false)
    }

    LaunchedEffect(headerItemIndices.size, diffs.size, turnScope?.initialFocusFileUri) {
        if (!didInitialScroll && headerItemIndices.isNotEmpty()) {
            val focusUri = turnScope?.initialFocusFileUri
            val focusIdx = if (!focusUri.isNullOrBlank()) {
                diffs.indexOfFirst { FilePatchDiff.matchesFilePath(it.filePath, focusUri) }
            } else {
                -1
            }
            if (!focusUri.isNullOrBlank() && focusIdx < 0) {
                return@LaunchedEffect
            }
            didInitialScroll = true
            val initialIdx = when {
                focusIdx >= 0 -> focusIdx
                turnScope != null -> 0
                else -> reviewState.selectedDiffFileIndex.coerceIn(0, (diffs.size - 1).coerceAtLeast(0))
            }
            expandedFileIndices = if (focusIdx >= 0) setOf(focusIdx) else expandedFileIndices + initialIdx
            val target = headerItemIndices[initialIdx]
            if (target != null && target > 0) {
                listState.scrollToItem(target)
            }
        }
    }

    val goToFile: (Int) -> Unit = { fileIndex ->
        showGoToFile = false
        if (turnScope == null) {
            coordinator.reviewStore.selectDiffFile(fileIndex)
        }
        expandedFileIndices = expandedFileIndices + fileIndex
        headerItemIndices[fileIndex]?.let { target ->
            scope.launch { listState.animateScrollToItem(target) }
        }
    }

    val copyFilePath: (String) -> Unit = { path ->
        val clean = FilePatchDiff.cleanDisplayFilePath(path)
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(clean, clean))
        toast.showDone(
            textEn = UeWords.copied("Path", AppLanguage.ENGLISH),
            textZh = UeWords.copied("路径", AppLanguage.ZH_HANS),
            kind = ActionFeedbackKind.COPY_ID,
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvasObsidian),
            containerColor = colors.canvasObsidian,
            topBar = {
                PocketIonTopAppBar(
                    title = if (turnScope != null) UeWords.turnChanges(lang) else tr("Conversation changes", "本次对话的改动"),
                    modifier = Modifier.statusBarsPadding(),
                    navigationIcon = {
                        AntigravityBackButton(
                            onClick = {
                                coordinator.clearTurnDiffReviewScope()
                                onBack()
                            },
                            modifier = Modifier.testTag("btn-back-diff-review"),
                        )
                    },
                    subtitle = headerSubtitle,
                    actions = {
                        if (diffs.isNotEmpty()) {
                            PocketIonTopBarIconButton(
                                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                contentDescription = tr("Go to file", "跳转到文件"),
                                onClick = {
                                    if (diffs.size > 1) {
                                        showGoToFile = true
                                    } else {
                                        scope.launch { listState.animateScrollToItem(0) }
                                    }
                                },
                                modifier = Modifier.testTag("diff-summary-pill"),
                            )
                        }
                        Box {
                            PocketIonTopBarIconButton(
                                icon = Icons.Rounded.MoreVert,
                                contentDescription = tr("More", "更多"),
                                onClick = { showTopOverflow = true },
                                modifier = Modifier.testTag("btn-diff-more"),
                            )
                            DropdownMenu(
                                expanded = showTopOverflow,
                                onDismissRequest = { showTopOverflow = false },
                                containerColor = colors.surfaceMenu,
                            ) {
                                if (diffs.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tr("Expand all files", "展开全部文件"),
                                                style = style.typography.bodyMedium,
                                                color = colors.inkReading,
                                            )
                                        },
                                        onClick = {
                                            showTopOverflow = false
                                            expandedFileIndices = diffs.indices.toSet()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tr("Collapse all files", "折叠全部文件"),
                                                style = style.typography.bodyMedium,
                                                color = colors.inkReading,
                                            )
                                        },
                                        onClick = {
                                            showTopOverflow = false
                                            expandedFileIndices = emptySet()
                                        },
                                    )
                                }
                                if (!isVerify && activeCascadeId.isNotBlank()) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tr("Refresh changes", "刷新变更"),
                                                style = style.typography.bodyMedium,
                                                color = colors.inkReading,
                                            )
                                        },
                                        onClick = {
                                            showTopOverflow = false
                                            retryLoad()
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding()
                    .graphicsLayer { alpha = if (loading.isWaiting) 1f else loading.contentAlpha },
            ) {
                if (loading.isWaiting) {
                    PocketIonWaitingRoom(
                        loading = loading,
                        says = ComputerWords.connectingTo(computer.name, lang),
                        wayOut = PocketIonWayOut(UeWords.retry(lang), retryLoad),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DiffLoadingSkeleton(modifier = Modifier.testTag("diff-loading-skeleton"))
                    }
                } else if (diffs.isNotEmpty()) {
                    DiffSummaryProportionalHeader(
                        fileCount = diffs.size,
                        additions = totalAdditions,
                        deletions = totalDeletions,
                        isTurnScoped = turnScope != null,
                    )

                    // A banner that is tried again stays, with a ring in its button.
                    val bannerFailure = loadFailure ?: lastFailure.takeIf { retry.isRunning }
                    if (bannerFailure != null) {
                        DiffRefreshFailedBanner(
                            failure = bannerFailure,
                            computerName = computer.name,
                            onRetry = retryLoad,
                            isTryingAgain = retry.isRunning,
                        )
                    } else if (isLoadingDiffs) {
                        DiffSyncStrip(computerName = computer.name)
                    }

                    // Flat LazyColumn emitting collapsible r16 cards so large diffs stay 120fps.
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("diff-file-list"),
                        contentPadding = PaddingValues(top = spacing.s4, bottom = spacing.s16),
                    ) {
                        listItems.forEach { listItem ->
                            when (listItem) {
                                is DiffListItem.FileHeader -> item(
                                    key = listItem.key,
                                    contentType = "header",
                                ) {
                                    DiffCollapsibleFileHeader(
                                        diff = listItem.diff,
                                        index = listItem.fileIndex,
                                        isExpanded = listItem.isExpanded,
                                        canRevert = canRevertLiveFiles,
                                        onToggleExpand = {
                                            expandedFileIndices = if (listItem.isExpanded) {
                                                expandedFileIndices - listItem.fileIndex
                                            } else {
                                                expandedFileIndices + listItem.fileIndex
                                            }
                                        },
                                        onOpenFile = { openedFilePath = listItem.diff.filePath },
                                        onCopyPath = { copyFilePath(listItem.diff.filePath) },
                                        onRevert = { revertTarget = listItem.diff },
                                    )
                                }

                                is DiffListItem.HunkGap -> item(
                                    key = listItem.key,
                                    contentType = "gap",
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = spacing.screenHorizontal)) {
                                        DiffHunkGapRow(
                                            header = listItem.header,
                                            hiddenLineCount = listItem.hiddenLineCount,
                                        )
                                    }
                                }

                                is DiffListItem.LinesLoading -> item(
                                    key = listItem.key,
                                    contentType = "loading",
                                ) {
                                    DiffSkeletonRows(
                                        label = tr("the changes of this file", "此文件的变更"),
                                        modifier = Modifier
                                            .padding(horizontal = spacing.screenHorizontal)
                                            .background(colors.surfaceCodeBlock)
                                            .padding(vertical = spacing.s12)
                                            .testTag("diff-file-lines-loading"),
                                    )
                                }

                                is DiffListItem.LinesMissing -> item(
                                    key = listItem.key,
                                    contentType = "missing",
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.screenHorizontal)
                                            .background(colors.surfaceCodeBlock)
                                            .padding(horizontal = spacing.s16, vertical = spacing.s16),
                                    ) {
                                        Text(
                                            text = tr(
                                                "Line changes are unavailable for this file.",
                                                "暂时无法显示此文件的逐行变更。",
                                            ),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkSecondary,
                                        )
                                        if (loadFailure == null) {
                                            PocketIonTextActionButton(
                                                text = UeWords.retry(lang),
                                                onClick = retryLoad,
                                                tint = colors.inkReading,
                                            )
                                        }
                                    }
                                }

                                is DiffListItem.Code -> item(
                                    key = listItem.key,
                                    contentType = "code",
                                ) {
                                    val line = listItem.line
                                    val displayPath = listItem.cleanDisplayPath
                                    val lineNum = line.displayLineNumber
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.screenHorizontal)
                                            .background(colors.surfaceCodeBlock),
                                    ) {
                                        UnifiedDiffCodeRow(
                                            line = line,
                                            modifier = if (displayPath == "middleware/ratelimit.go" && lineNum == 29) {
                                                Modifier.testTag("diff-line-29")
                                            } else {
                                                Modifier
                                            },
                                        )
                                    }
                                }

                                is DiffListItem.CardBottomCap -> item(
                                    key = listItem.key,
                                    contentType = "cap",
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.screenHorizontal)
                                            .height(spacing.s6)
                                            .clip(
                                                RoundedCornerShape(
                                                    bottomStart = style.radii.card,
                                                    bottomEnd = style.radii.card,
                                                ),
                                            )
                                            .background(colors.surfaceCodeBlock),
                                    )
                                }

                                is DiffListItem.CardSpacer -> item(
                                    key = listItem.key,
                                    contentType = "spacer",
                                ) {
                                    Spacer(modifier = Modifier.height(spacing.s8))
                                }
                            }
                        }
                    }
                } else {
                    DiffNothingToReview(
                        content = pageContent,
                        failure = loadFailure ?: lastFailure,
                        computerName = computer.name,
                        isTryingAgain = retry.isRunning,
                        onRetry = retryLoad,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (showGoToFile && diffs.size > 1) {
            GoToFileSheet(
                diffs = diffs,
                onSelect = goToFile,
                onDismiss = { showGoToFile = false },
            )
        }

        openedFilePath?.let { path ->
            SingleFileDiffSheet(
                coordinator = coordinator,
                filePath = path,
                onDismiss = { openedFilePath = null },
                onOpenFullReview = null,
            )
        }

        revertTarget?.let { target ->
            val cleanPath = FilePatchDiff.cleanDisplayFilePath(target.filePath)
            PocketIonConfirmDialog(
                words = AlertWords.revertFile(cleanPath, lang),
                onDismiss = { revertTarget = null },
                dialogTestTag = "dialog-revert-file",
                cancelTestTag = "btn-revert-cancel",
                confirmTestTag = "btn-revert-confirm",
                onConfirm = {
                    revertTarget = null
                    coordinator.revertFileChanges(cascadeId = activeCascadeId, filePath = target.filePath)
                },
            )
        }
    }
}

private sealed interface DiffListItem {
    val key: String

    data class FileHeader(
        val fileIndex: Int,
        val diff: FilePatchDiff,
        val isExpanded: Boolean,
    ) : DiffListItem {
        override val key: String get() = "file-$fileIndex"
    }

    data class HunkGap(
        val fileIndex: Int,
        val position: String,
        val header: String,
        val hiddenLineCount: Int?,
    ) : DiffListItem {
        override val key: String get() = "gap-$fileIndex-$position"
    }

    data class Code(
        val fileIndex: Int,
        val lineIndex: Int,
        val diff: FilePatchDiff,
        val cleanDisplayPath: String,
        val line: DiffLine,
    ) : DiffListItem {
        override val key: String get() = "line-$fileIndex-$lineIndex"
    }

    data class LinesLoading(val fileIndex: Int) : DiffListItem {
        override val key: String get() = "loading-$fileIndex"
    }

    data class LinesMissing(val fileIndex: Int) : DiffListItem {
        override val key: String get() = "missing-$fileIndex"
    }

    data class CardBottomCap(val fileIndex: Int) : DiffListItem {
        override val key: String get() = "cap-$fileIndex"
    }

    data class CardSpacer(val fileIndex: Int) : DiffListItem {
        override val key: String get() = "spacer-$fileIndex"
    }
}

private fun buildDiffListItems(
    diffs: List<FilePatchDiff>,
    expandedFileIndices: Set<Int>,
    isLoadingLines: Boolean,
    isVerify: Boolean,
): List<DiffListItem> = buildList {
    diffs.forEachIndexed { fileIndex, diff ->
        val isExpanded = fileIndex in expandedFileIndices
        add(DiffListItem.FileHeader(fileIndex, diff, isExpanded))
        if (isExpanded) {
            val hasInlineHunk = diff.lines.firstOrNull()?.kind == DiffLine.Kind.HUNK_HEADER
            if (!hasInlineHunk && diff.hunkHeader.isNotBlank()) {
                add(
                    DiffListItem.HunkGap(
                        fileIndex = fileIndex,
                        position = "lead",
                        header = diff.hunkHeader,
                        hiddenLineCount = FilePatchDiff.hiddenLineCountBeforeHunk(diff.hunkHeader, previousHeader = null),
                    ),
                )
            }
            val hasCodeLines = diff.lines.any { it.kind != DiffLine.Kind.HUNK_HEADER }
            when {
                !hasCodeLines && !isVerify && isLoadingLines -> add(DiffListItem.LinesLoading(fileIndex))
                !hasCodeLines && !isVerify -> add(DiffListItem.LinesMissing(fileIndex))
                else -> {
                    val hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(diff.lines)
                    val cleanDisplayPath = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
                    diff.lines.forEachIndexed { lineIndex, line ->
                        if (line.kind == DiffLine.Kind.HUNK_HEADER) {
                            add(DiffListItem.HunkGap(fileIndex, "$lineIndex", line.text, hiddenLineCounts[line.id]))
                        } else {
                            add(DiffListItem.Code(fileIndex, lineIndex, diff, cleanDisplayPath, line))
                        }
                    }
                }
            }
            add(DiffListItem.CardBottomCap(fileIndex))
        }
        if (fileIndex < diffs.lastIndex) {
            add(DiffListItem.CardSpacer(fileIndex))
        }
    }
}

/** Board 114 summary text + 4dp proportional Emerald/Coral split bar. */
@Composable
private fun DiffSummaryProportionalHeader(
    fileCount: Int,
    additions: Int,
    deletions: Int,
    isTurnScoped: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val formattedCount = TurnChangesFormatting.formatNumber(fileCount)
    val fileLabel = if (fileCount == 1) tr("1 file", "1 个文件") else tr("$formattedCount files", "$formattedCount 个文件")
    val scopeLabel = tr("since your first message", "自首条消息起")
    val barDescription = tr("$additions added, $deletions removed", "新增 $additions 行，删除 $deletions 行")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                top = TopBarPolicy.contentTop().dp,
                bottom = spacing.s6,
            ),
        verticalArrangement = Arrangement.spacedBy(spacing.s8),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = colors.inkSecondary)) {
                    append(fileLabel)
                }
                if (additions > 0 || deletions > 0) {
                    append(" · ")
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.diffAdditionText)) {
                        append(TurnChangesFormatting.formatAdditions(additions))
                    }
                    append(" ")
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.diffDeletionText)) {
                        append(TurnChangesFormatting.formatDeletions(deletions))
                    }
                }
                if (!isTurnScoped) {
                    withStyle(SpanStyle(color = colors.inkSecondary)) {
                        append(" · $scopeLabel")
                    }
                }
            },
            style = style.typography.bodyMedium.wholeLines(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (additions > 0 || deletions > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(spacing.s4)
                    .clip(RoundedCornerShape(spacing.s2))
                    .semantics { contentDescription = barDescription },
                horizontalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                if (additions > 0) {
                    Box(
                        modifier = Modifier
                            .weight(additions.toFloat())
                            .height(spacing.s4)
                            .background(colors.slotEmerald),
                    )
                }
                if (deletions > 0) {
                    Box(
                        modifier = Modifier
                            .weight(deletions.toFloat())
                            .height(spacing.s4)
                            .background(colors.slotCoral),
                    )
                }
            }
        }
    }
}

/**
 * Board 114 collapsible file card header (`r16 surfaceElevated`, `40×40dp r12` MIT file icon,
 * filename/directory, `+A −D`, `⋯` actions, and Board 157 rotating collapse/expand chevron).
 */
@Composable
private fun DiffCollapsibleFileHeader(
    diff: FilePatchDiff,
    index: Int,
    isExpanded: Boolean,
    canRevert: Boolean,
    onToggleExpand: () -> Unit,
    onOpenFile: () -> Unit,
    onCopyPath: () -> Unit,
    onRevert: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val displayPath = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
    val fileName = displayPath.substringAfterLast('/').ifBlank { displayPath }
    val directory = displayPath.substringBeforeLast('/', missingDelimiterValue = "").let {
        if (it.isEmpty()) "" else "$it/"
    }
    var showMenu by remember { mutableStateOf(false) }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "diffFileChevron",
    )

    val cardShape = if (isExpanded) {
        RoundedCornerShape(topStart = style.radii.card, topEnd = style.radii.card)
    } else {
        RoundedCornerShape(style.radii.card)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.screenHorizontal)
            .clip(cardShape)
            .background(colors.surfaceElevated)
            .testTag("diff-file-header-$index"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = style.metrics.minTouchTarget + spacing.s16)
                .clickable(onClick = onToggleExpand)
                .padding(start = spacing.s12, end = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            AntigravityFileIcon(
                path = displayPath,
                container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
            )

            Column(
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = fileName,
                    style = style.typography.mono14.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (directory.isNotEmpty()) {
                    Text(
                        text = directory,
                        style = style.typography.mono12,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                    )
                }
            }

            if (diff.additions > 0 || diff.deletions > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "+${diff.additions}",
                        style = style.typography.mono12,
                        color = colors.diffAdditionText,
                        maxLines = 1,
                    )
                    Text(
                        text = "−${diff.deletions}",
                        style = style.typography.mono12,
                        color = colors.diffDeletionText,
                        maxLines = 1,
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier
                        .size(style.metrics.buttonSmallHeight)
                        .testTag("btn-file-menu-$index"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = tr("More actions for $fileName", "$fileName 的更多操作"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.row),
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    containerColor = colors.surfaceMenu,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = tr("Open file", "打开文件"),
                                style = style.typography.bodyMedium,
                                color = colors.inkReading,
                            )
                        },
                        onClick = {
                            showMenu = false
                            onOpenFile()
                        },
                        modifier = Modifier.testTag("btn-open-file-$index"),
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = tr("Copy path", "复制路径"),
                                style = style.typography.bodyMedium,
                                color = colors.inkReading,
                            )
                        },
                        onClick = {
                            showMenu = false
                            onCopyPath()
                        },
                    )
                    if (canRevert) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = tr("Revert file", "还原此文件"),
                                    style = style.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.destructiveForeground,
                                )
                            },
                            onClick = {
                                showMenu = false
                                onRevert()
                            },
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(spacing.s32),
            ) {
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = if (isExpanded) {
                        tr("Collapse $fileName", "收起 $fileName")
                    } else {
                        tr("Expand $fileName", "展开 $fileName")
                    },
                    tint = colors.inkSecondary,
                    modifier = Modifier
                        .size(style.iconSizes.row)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        if (isExpanded) {
            HorizontalDivider(
                thickness = style.metrics.dividerThickness,
                color = colors.cardBorder,
            )
        }
    }
}

/**
 * An artifact full screen (board `v2-and-artifact-viewer`): Markdown, PDF, notebook, picture, video, HTML or plain text,
 * with Copy below it.
 */
@Composable
fun RichArtifactViewerSheet(
    coordinator: AntigravityCoreCoordinator,
    artifact: ArtifactSnapshot,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    conversationTitle: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val toast = LocalPocketIonToast.current
    val cascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId })
    val summary by rememberSummary(coordinator, cascadeId)
    val computer = rememberConversationComputer(coordinator, summary, cascadeId)

    var showRawNotebook by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var resolvedResource by remember(artifact.artifactPath) {
        mutableStateOf<dev.antigravity.shared.model.ResolvedEmbedResource?>(null)
    }
    val needsRemote = artifact.content.isBlank() ||
        artifact.kind == ArtifactKind.IMAGE_ASSET ||
        artifact.kind == ArtifactKind.VIDEO_ASSET ||
        artifact.kind == ArtifactKind.PDF_DOCUMENT
    var readFailure by remember(artifact.artifactPath) { mutableStateOf<SheetListFailure?>(null) }
    /** The picture came and can't be drawn. */
    var isUnreadableImage by remember(artifact.artifactPath) { mutableStateOf(false) }

    val loadResource: suspend () -> Unit = {
        if (needsRemote) {
            readFailure = null
            val file = coordinator.readConversationFile(artifact.artifactPath, cascadeId)
            file.resource?.let {
                resolvedResource = it
                isUnreadableImage = false
            }
            // It counts only when there is nothing to show: then what came can't be used.
            readFailure = file.failure ?: SheetListFailure(SheetListFailure.Kind.OTHER).takeIf { file.resource != null }
        }
    }
    // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
    LaunchedEffect(artifact.artifactPath, cascadeId, computer.canAnswer) { loadResource() }

    val text = artifact.content.ifBlank { resolvedResource?.textContent.orEmpty() }
    val pdfBytes = remember(artifact.kind, artifact.content, resolvedResource) {
        artifact.takeIf { it.kind == ArtifactKind.PDF_DOCUMENT }?.let {
            resolvedResource?.binaryData ?: runCatching {
                android.util.Base64.decode(artifact.content, android.util.Base64.DEFAULT)
            }.getOrNull()
        }?.takeIf { it.isNotEmpty() }
    }
    val videoUrl = artifact.content.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }
    val hasContent = when (artifact.kind) {
        ArtifactKind.PDF_DOCUMENT -> pdfBytes != null
        ArtifactKind.IMAGE_ASSET ->
            !isUnreadableImage && (resolvedResource?.binaryData?.isNotEmpty() == true || artifact.content.isNotBlank())
        ArtifactKind.VIDEO_ASSET -> videoUrl != null || resolvedResource?.binaryData?.isNotEmpty() == true
        ArtifactKind.UNKNOWN -> text.isNotBlank() || artifact.summary.isNotBlank()
        else -> text.isNotBlank()
    }
    val whyNothing = readFailure ?: SheetListFailure(SheetListFailure.Kind.OTHER).takeIf { isUnreadableImage }
    val retry = rememberPageRetry(coordinator, artifact.artifactPath)
    val pageContent = retry.shown(
        // The artifact is known, so there is always one to get: never "nothing here".
        now = conversationPageContent(
            hasContent = hasContent,
            hasRead = false,
            failure = whyNothing,
            computer = computer.copy(isMissing = false),
        ),
        computer = computer,
    )
    val loadAgain: () -> Unit = { retry.run(computer, loadResource) }
    val loading = rememberPocketIonLoadingState(isLoading = pageContent == PageContent.BARS)

    val cleanPath = remember(artifact.artifactPath) {
        FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath)
    }
    val effectiveTextPayload = text.ifBlank { artifact.summary.ifBlank { cleanPath } }

    fun copyPayload(payload: String) {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(artifact.title, payload))
    }

    val detectedDesign = remember(artifact.artifactPath, artifact.title, artifact.content, resolvedResource?.textContent) {
        DesignArtifactDetector.detectFromPath(
            rawPath = artifact.artifactPath,
            title = artifact.title,
            contentHint = artifact.content.ifBlank { resolvedResource?.textContent },
        )
    }
    if (detectedDesign != null) {
        DesignCanvasModalScreen(
            request = DesignCanvasOpenRequest(
                detection = detectedDesign,
                initialResolved = resolvedResource,
            ),
            onDismiss = onDismiss,
        )
        return
    }

    val subtitle = conversationTitle?.takeIf { it.isNotBlank() } ?: cleanPath
    PocketIonFullScreenFrame(
        title = artifact.title,
        subtitle = subtitle,
        onClose = onDismiss,
        closeTag = "btn-artifact-viewer-close",
        containerTag = "sheet-rich-artifact-viewer",
        onShare = {
            toast.shareArtifactPlainText(context = context, subject = artifact.title, body = effectiveTextPayload)
        },
        shareTag = "btn-artifact-viewer-share",
        modifier = modifier,
        menu = {
            Box {
                PocketIonFrameButton(
                    icon = Icons.Rounded.MoreVert,
                    label = tr("More", "更多"),
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier.testTag("btn-artifact-viewer-more"),
                )
                PocketIonDropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                    if (cleanPath.isNotBlank()) {
                        PocketIonMenuItem(
                            label = tr("Copy path", "复制路径"),
                            onClick = {
                                showOverflowMenu = false
                                copyPayload(cleanPath)
                                toast.showCopied()
                            },
                        )
                    }
                    PocketIonMenuItem(
                        label = tr("Copy content", "复制内容"),
                        onClick = {
                            showOverflowMenu = false
                            copyPayload(effectiveTextPayload)
                            toast.showCopied()
                        },
                    )
                }
            }
        },
        bottomBar = {
            PocketIonFrameCopyButton(
                onCopy = { copyPayload(effectiveTextPayload) },
                modifier = Modifier.testTag("btn-artifact-viewer-copy"),
            )
        },
    ) { innerPadding ->
        if (loading.isWaiting || pageContent.isFailure) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                if (loading.isWaiting) {
                    PocketIonWaitingRoom(
                        loading = loading,
                        says = ComputerWords.connectingTo(computer.name, lang),
                        wayOut = PocketIonWayOut(UeWords.retry(lang), loadAgain),
                    ) {
                        PocketIonBrandRingSpinner(
                            size = UeSpec.Ring.ALONE.dp,
                            label = UeWords.loading(tr("the artifact", "产物"), lang),
                        )
                    }
                } else {
                    StateCardRoom(
                        modifier = Modifier
                            .graphicsLayer { alpha = loading.contentAlpha }
                            .padding(horizontal = spacing.s16),
                    ) {
                        LoadFailedCard(
                            content = pageContent,
                            computerName = computer.name,
                            what = tr("load the artifact", "加载产物"),
                            place = PocketIonStateCardPlace.SHEET,
                            failure = whyNothing,
                            isTryingAgain = retry.isRunning,
                            onRetry = loadAgain,
                            retryTestTag = "btn-artifact-retry",
                            modifier = Modifier.testTag("artifact-load-failed"),
                        )
                    }
                }
            }
            return@PocketIonFullScreenFrame
        }

        val isMarkdownArtifact = artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN ||
            artifact.kind == ArtifactKind.WALKTHROUGH ||
            artifact.kind == ArtifactKind.TASK_LIST
        if (isMarkdownArtifact) {
            PocketIonMarkdownDocumentLazyList(
                markdown = text,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .graphicsLayer { alpha = loading.contentAlpha },
                contentPadding = PaddingValues(
                    start = spacing.s20,
                    end = spacing.s20,
                    top = TopBarPolicy.contentTop().dp,
                    bottom = spacing.s12,
                ),
                header = {
                    item(key = "artifact-meta", contentType = "chrome") {
                        ArtifactVersionCaption(
                            version = artifact.version,
                            updatedAtMs = artifact.updatedAtEpochMs,
                            textStyle = style.typography.bodyMedium,
                        )
                    }
                },
            )
            return@PocketIonFullScreenFrame
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .graphicsLayer { alpha = loading.contentAlpha }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.s20)
                .padding(top = TopBarPolicy.contentTop().dp, bottom = spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            ArtifactVersionCaption(
                version = artifact.version,
                updatedAtMs = artifact.updatedAtEpochMs,
                textStyle = style.typography.bodyMedium,
            )

            when (artifact.kind) {
                ArtifactKind.JUPYTER_NOTEBOOK -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.s8)) {
                        PocketIonFilterPill(
                            label = UeWords.preview(LocalAppLanguage.current),
                            selected = !showRawNotebook,
                            onClick = { showRawNotebook = false },
                        )
                        PocketIonFilterPill(
                            label = tr("Raw JSON", "原始 JSON"),
                            selected = showRawNotebook,
                            onClick = { showRawNotebook = true },
                        )
                    }
                    if (showRawNotebook) {
                        Surface(
                            shape = RoundedCornerShape(style.radii.md12),
                            color = colors.surfaceCodeBlock,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = text,
                                style = style.typography.mono12,
                                color = colors.inkBody,
                                modifier = Modifier.padding(spacing.s12),
                            )
                        }
                    } else {
                        val doc = remember(text) {
                            JupyterNotebookDocument.parse(text)
                        }
                        if (doc != null) {
                            Text(
                                text = tr(
                                    "Kernel: ${doc.kernelName} · ${doc.cells.size} cells",
                                    "内核：${doc.kernelName} · ${doc.cells.size} 个单元格",
                                ),
                                style = style.typography.labelLarge,
                                color = colors.slotCyanText,
                            )
                            doc.cells.forEachIndexed { idx, cell ->
                                PocketIonGroupedCard(
                                    containerColor = colors.surfaceElevated,
                                ) {
                                    Column(
                                        modifier = Modifier.padding(spacing.s12),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s6),
                                    ) {
                                        Text(
                                            text = if (cell.cellType == JupyterCellKind.CODE) {
                                                "In [${cell.executionCount ?: " "}]:"
                                            } else {
                                                "Markdown #${idx + 1}"
                                            },
                                            style = style.typography.mono12.copy(fontWeight = FontWeight.Medium),
                                            color = colors.inkMuted,
                                        )
                                        Text(
                                            text = cell.source,
                                            style = if (cell.cellType == JupyterCellKind.CODE) {
                                                style.typography.mono14
                                            } else {
                                                style.typography.bodyMedium
                                            },
                                            color = colors.inkReading,
                                        )
                                        cell.outputs.forEach { out ->
                                            val outputText = out.errorValue?.let { "${out.errorName ?: "Error"}: $it" }
                                                ?: out.text
                                            if (!outputText.isNullOrBlank()) {
                                                Text(
                                                    text = outputText,
                                                    style = style.typography.mono12,
                                                    color = if (out.errorValue != null) {
                                                        colors.slotCoralText
                                                    } else {
                                                        colors.slotEmeraldText
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = text,
                                style = style.typography.mono14,
                                color = colors.inkBody,
                            )
                        }
                    }
                }

                ArtifactKind.PDF_DOCUMENT -> {
                    pdfBytes?.let {
                        dev.antigravity.android.core.ui.components.SandboxedPdfPreviewView(
                            pdfBytes = it,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                ArtifactKind.IMAGE_ASSET -> {
                    val binaryBytes = resolvedResource?.binaryData
                    val contentB64 = artifact.content.takeIf { it.isNotBlank() }
                    val cachedBitmap = remember(artifact.artifactPath, binaryBytes?.size, contentB64?.length) {
                        binaryBytes?.let { bytes ->
                            dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.peekCachedKey(
                                cacheKey = "art-img:${artifact.artifactPath}:${bytes.size}",
                                isThumbnail = false,
                            )
                        } ?: contentB64?.let { b64 ->
                            dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.peekCachedBase64(
                                cacheKey = "art-img-b64:${artifact.artifactPath}:${b64.length}",
                                isThumbnail = false,
                            )
                        }
                    }
                    var imageBitmap by remember(artifact.artifactPath, binaryBytes?.size, contentB64?.length) {
                        mutableStateOf(cachedBitmap)
                    }
                    LaunchedEffect(artifact.artifactPath, binaryBytes, contentB64) {
                        if (imageBitmap != null) return@LaunchedEffect
                        imageBitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            binaryBytes?.let { bytes ->
                                dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.decodeBytesSync(
                                    cacheKey = "art-img:${artifact.artifactPath}:${bytes.size}",
                                    bytes = bytes,
                                    isThumbnail = false,
                                )
                            } ?: contentB64?.let { b64 ->
                                dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.decodeBase64Sync(
                                    cacheKey = "art-img-b64:${artifact.artifactPath}:${b64.length}",
                                    base64Data = b64,
                                    isThumbnail = false,
                                )
                            }
                        }
                        isUnreadableImage = imageBitmap == null
                    }
                    val resolvedImageBitmap = imageBitmap
                    if (resolvedImageBitmap != null) {
                        androidx.compose.foundation.Image(
                            bitmap = resolvedImageBitmap,
                            contentDescription = artifact.title,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp)
                                .clip(RoundedCornerShape(style.radii.lg16))
                                .background(colors.surfaceCodeBlock),
                        )
                    } else {
                        Spacer(modifier = Modifier.height(360.dp))
                    }
                }

                ArtifactKind.VIDEO_ASSET -> {
                    dev.antigravity.android.core.ui.components.SandboxedVideoPreviewPlayer(
                        binaryData = resolvedResource?.binaryData,
                        remoteUrl = videoUrl,
                        fileNameHint = artifact.title.ifBlank { artifact.artifactPath },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                            .clip(RoundedCornerShape(style.radii.lg16)),
                    )
                }

                ArtifactKind.GENERATIVE_UI_HTML, ArtifactKind.URL_BOOKMARK -> {
                    val resolvedUrl = if (artifact.kind == ArtifactKind.URL_BOOKMARK) {
                        dev.antigravity.shared.model.UrlArtifactBookmark.parse(
                            content = text,
                            artifactPath = artifact.artifactPath,
                            fallbackTitleOverride = artifact.title,
                        )?.url
                    } else {
                        text.trim().takeIf {
                            it.startsWith("http://", ignoreCase = true) ||
                                it.startsWith("https://", ignoreCase = true)
                        }
                    }
                    val isDark = colors.isDark
                    dev.antigravity.android.core.ui.components.SandboxedHtmlWidgetWebView(
                        htmlContent = if (resolvedUrl != null) {
                            null
                        } else {
                            dev.antigravity.android.core.ui.components.AndroidEmbedHtmlWrapper.wrapHtml(text, isDark)
                        },
                        remoteUrl = resolvedUrl,
                        entrySourceUri = if (resolvedUrl != null) null else artifact.artifactPath,
                        isDarkMode = isDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(480.dp)
                            .clip(RoundedCornerShape(style.radii.lg16)),
                    )
                }

                ArtifactKind.UNKNOWN -> {
                    PocketIonGroupedCard(containerColor = colors.surfaceElevated) {
                        Column(
                            modifier = Modifier.padding(spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = tr("Forward-compatible artifact", "前向兼容产物"),
                                    tint = colors.slotIonBlue,
                                    modifier = Modifier.size(style.iconSizes.toolbar),
                                )
                                Text(
                                    text = tr(
                                        "Artifact Preview (${artifact.rawKindName ?: "Raw"})",
                                        "产物预览（${artifact.rawKindName ?: "原始"}）",
                                    ),
                                    style = style.typography.titleMedium,
                                    color = colors.inkReading,
                                )
                            }
                            Text(
                                text = text.ifBlank { artifact.summary },
                                style = style.typography.mono14,
                                color = colors.inkBody,
                            )
                        }
                    }
                }

                ArtifactKind.IMPLEMENTATION_PLAN,
                ArtifactKind.WALKTHROUGH,
                ArtifactKind.TASK_LIST,
                -> Unit // A document is a lazy list of its own, above.
            }
        }
    }
}
