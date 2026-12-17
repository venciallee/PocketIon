package dev.antigravity.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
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
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.MarkdownContentView
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonFilterPill
import dev.antigravity.android.core.ui.components.PocketIonGroupedCard
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.JupyterCellKind
import dev.antigravity.shared.model.JupyterNotebookDocument
import dev.antigravity.shared.protocol.CapabilitySupportState
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Boards 114 & 117 (`v2-and-diff-review.png` & `v2-and-diff-revert.png`) Conversation Changes screen:
 * - Material 3 Top App Bar (`←`, `"Conversation changes"` + conversation subtitle, Go-to-file list icon, More `⋮`)
 * - Summary metadata line (`N files · +A −D · since your first message`) + 4dp proportional Emerald/Coral bar
 * - Collapsible `r16` file cards emitted as flat `LazyColumn` items (40×40 r12 MIT file icon, filename + dir,
 *   `+A −D`, `⋯` actions, rotating chevron) with `#0B0C0E` diff well and 2dp left accent stripes
 * - On-demand tap-any-line inline comment composer (`SendUserCascadeMessage`)
 * - Board 117 Revert File modal dialog gated strictly on `HostCapability.GIT_VCS` with truthful copy.
 */
@Composable
fun TurnDiffReviewScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    sendScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope

    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = chatState.activeCascadeId.ifBlank { if (isVerify) "cas-rate-limiter" else "" }
    val activeSummary = remember(syncState.summaries, activeCascadeId) {
        syncState.summaries.firstOrNull {
            it.cascadeId == activeCascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
        }
    }
    val headerSubtitle = if (isVerify) {
        "Add rate limiter"
    } else {
        activeSummary?.title?.trim()?.takeIf { it.isNotEmpty() } ?: tr("Conversation changes", "当前对话变更")
    }

    // Revert File (`GitDiscard` / `GitDiscardFile`) requires `HostCapability.GIT_VCS` (not `TURN_DIFF`).
    var hostSupportsGitVcs by remember { mutableStateOf(false) }
    var hasFinishedInitialLoad by remember(activeCascadeId) { mutableStateOf(false) }

    val loadDiffs: suspend () -> Unit = {
        val started = android.os.SystemClock.elapsedRealtime()
        var outcome = "cancelled"
        try {
            coordinator.reviewStore.hydrateFromStepsIfEmpty(chatState.activeSteps)
            val client = coordinator.connectionStore.activeClient()
            hostSupportsGitVcs = client?.capabilityProfile()?.supportState(HostCapability.GIT_VCS) ==
                CapabilitySupportState.SUPPORTED
            coordinator.connectionStore.recordDiagnosticEvent(
                "Diff.start",
                "client=${client != null} steps=${chatState.activeSteps.size}",
            )
            coordinator.reviewStore.refreshTurnDiff(
                client = client,
                cascadeId = activeCascadeId,
                fallbackSteps = chatState.activeSteps,
                instanceUuidOverride = activeSummary?.originInstanceUuid,
                isCloudHint = activeSummary?.isCloud == true,
            )
            val failure = coordinator.reviewStore.state.value.turnDiffLoadFailure
            outcome = when {
                client == null -> "noClient"
                failure != null -> "failed kind=${failure.kind}"
                else -> "resolved"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            outcome = "failed"
        } finally {
            hasFinishedInitialLoad = true
            val files = coordinator.reviewStore.state.value.diffs
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            coordinator.connectionStore.recordDiagnosticEvent(
                "Diff.end",
                "$outcome files=${files.size} lines=${files.sumOf { it.lines.size }} elapsedMs=$elapsed",
            )
        }
    }

    LaunchedEffect(activeCascadeId) {
        if (!isVerify && activeCascadeId.isNotBlank()) {
            loadDiffs()
        }
    }
    val retryLoad: () -> Unit = { scope.launch { loadDiffs() } }
    val isLoadingDiffs = !isVerify && activeCascadeId.isNotBlank() &&
        (reviewState.isLoadingTurnDiff || !hasFinishedInitialLoad)
    val loadFailure = reviewState.turnDiffLoadFailure?.takeIf { !isVerify && !reviewState.isLoadingTurnDiff }

    val diffs = remember(reviewState.diffs, chatState.activeSteps, isVerify) {
        if (reviewState.diffs.isNotEmpty() || isVerify) {
            reviewState.diffs
        } else {
            FilePatchDiff.synthesizeFromSteps(chatState.activeSteps)
        }
    }
    val totalAdditions = remember(diffs) { diffs.sumOf { it.additions.coerceAtLeast(0) } }
    val totalDeletions = remember(diffs) { diffs.sumOf { it.deletions.coerceAtLeast(0) } }
    val canRevertLiveFiles = !isVerify && hostSupportsGitVcs

    // Expand the targeted/first file by default (matches Board 114 & keeps diff-line-29 immediately visible).
    var expandedFileIndices by remember(activeCascadeId) {
        val initial = reviewState.selectedDiffFileIndex.coerceAtLeast(0)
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

    var selectedLine by remember(activeCascadeId) { mutableStateOf<SelectedDiffLine?>(null) }
    var lineCommentDraft by remember(activeCascadeId) { mutableStateOf("") }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var revertTarget by remember { mutableStateOf<FilePatchDiff?>(null) }
    var showGoToFile by remember { mutableStateOf(false) }
    var showTopOverflow by remember { mutableStateOf(false) }
    var openedFilePath by remember { mutableStateOf<String?>(null) }
    var didInitialScroll by remember(activeCascadeId) { mutableStateOf(false) }

    LaunchedEffect(headerItemIndices.isNotEmpty()) {
        if (!didInitialScroll && headerItemIndices.isNotEmpty()) {
            didInitialScroll = true
            val initialIdx = reviewState.selectedDiffFileIndex.coerceIn(0, (diffs.size - 1).coerceAtLeast(0))
            if (initialIdx !in expandedFileIndices) {
                expandedFileIndices = expandedFileIndices + initialIdx
            }
            val target = headerItemIndices[initialIdx]
            if (target != null && target > 0) {
                listState.scrollToItem(target)
            }
        }
    }

    val goToFile: (Int) -> Unit = { fileIndex ->
        showGoToFile = false
        coordinator.reviewStore.selectDiffFile(fileIndex)
        expandedFileIndices = expandedFileIndices + fileIndex
        headerItemIndices[fileIndex]?.let { target ->
            scope.launch { listState.animateScrollToItem(target) }
        }
    }

    val copyFilePath: (String) -> Unit = { path ->
        val clean = FilePatchDiff.cleanDisplayFilePath(path)
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(clean, clean))
        feedbackBanner = lang.t("Copied $clean", "已复制 $clean")
    }

    val sendLineComment: (String, Int) -> Unit = { displayPath, targetLine ->
        val trimmed = lineCommentDraft.trim()
        if (trimmed.isNotEmpty()) {
            coordinator.reviewStore.addDiffLineComment(
                filePath = displayPath,
                lineNumber = targetLine,
                body = trimmed,
                sentToAgent = true,
            )
            if (!isVerify && activeCascadeId.isNotBlank()) {
                val formattedPrompt = "$displayPath:$targetLine — $trimmed"
                effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        coordinator.sendMessage(
                            cascadeId = activeCascadeId,
                            message = formattedPrompt,
                            workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                            modelId = settingsState.selectedModelId,
                            effort = settingsState.selectedEffort,
                            mode = settingsState.selectedMode,
                            agentPersona = settingsState.selectedAgentPersona,
                            isCloud = activeSummary?.isCloud == true,
                            cloudProjectId = activeSummary?.cloudProjectId,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                            localProjectId = if (activeSummary?.isCloud == true) null else activeSummary?.localProjectId,
                            preserveDraftInput = true,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Surfaced via chatStore.stepLoadErrorText
                    }
                }
            }
            feedbackBanner = lang.t(
                "Sent line $targetLine comment to agent",
                "已将第 $targetLine 行的评论发送给智能体",
            )
            lineCommentDraft = ""
            selectedLine = null
        }
    }

    BackHandler(enabled = openedFilePath != null) { openedFilePath = null }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvasObsidian),
            containerColor = colors.canvasObsidian,
            topBar = {
                PocketIonTopAppBar(
                    title = tr("Conversation changes", "本次会话改动"),
                    modifier = Modifier.statusBarsPadding(),
                    navigationIcon = {
                        AntigravityBackButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("btn-back-diff-review"),
                        )
                    },
                    subtitleContent = {
                        Text(
                            text = headerSubtitle,
                            style = style.typography.secondary,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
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
                                containerColor = colors.surfacePopover,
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
                    .imePadding(),
            ) {
                if (diffs.isNotEmpty()) {
                    DiffSummaryProportionalHeader(
                        fileCount = diffs.size,
                        additions = totalAdditions,
                        deletions = totalDeletions,
                    )

                    if (isLoadingDiffs) {
                        DiffSyncStrip()
                    } else if (loadFailure != null) {
                        DiffRefreshFailedBanner(failure = loadFailure, onRetry = retryLoad)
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
                                    Box(modifier = Modifier.padding(horizontal = spacing.s12)) {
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
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.s12)
                                            .background(colors.surfaceCodeBlock)
                                            .padding(vertical = spacing.s10),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s8),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .padding(horizontal = spacing.s14)
                                                .testTag("diff-file-lines-loading"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                        ) {
                                            PocketIonBrandRingSpinner(size = style.iconSizes.inline)
                                            Text(
                                                text = tr("Fetching line changes…", "正在获取逐行变更…"),
                                                style = style.typography.bodySmall,
                                                color = colors.inkSecondary,
                                            )
                                        }
                                        DiffSkeletonRows(rowCount = 4, seed = 2)
                                    }
                                }

                                is DiffListItem.LinesMissing -> item(
                                    key = listItem.key,
                                    contentType = "missing",
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.s12)
                                            .background(colors.surfaceCodeBlock)
                                            .padding(horizontal = spacing.s16, vertical = spacing.s14),
                                    ) {
                                        Text(
                                            text = tr(
                                                "Line changes are unavailable for this file.",
                                                "暂时无法显示此文件的逐行变更。",
                                            ),
                                            style = style.typography.secondary,
                                            color = colors.inkSecondary,
                                        )
                                        if (loadFailure == null) {
                                            PocketIonTextActionButton(
                                                text = tr("Retry", "重试"),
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
                                    val displayPath = FilePatchDiff.cleanDisplayFilePath(listItem.diff.filePath)
                                    val lineNum = line.displayLineNumber
                                    val isSelectedLine = selectedLine?.let {
                                        it.filePath == listItem.diff.filePath && it.lineIndex == listItem.lineIndex
                                    } == true
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.s12)
                                            .background(colors.surfaceCodeBlock),
                                    ) {
                                        UnifiedDiffCodeRow(
                                            line = line,
                                            isSelected = isSelectedLine,
                                            onClick = {
                                                if (lineNum != null) {
                                                    if (isSelectedLine) {
                                                        selectedLine = null
                                                    } else {
                                                        coordinator.reviewStore.selectDiffLine(lineNum)
                                                        selectedLine = SelectedDiffLine(
                                                            filePath = listItem.diff.filePath,
                                                            lineIndex = listItem.lineIndex,
                                                        )
                                                        if (isVerify && lineNum == 29 && lineCommentDraft.isBlank()) {
                                                            lineCommentDraft = EsddVerificationFixtures.INITIAL_LINE_COMMENT_DRAFT
                                                        } else if (!isVerify) {
                                                            lineCommentDraft = ""
                                                        }
                                                    }
                                                }
                                            },
                                            modifier = if (displayPath == "middleware/ratelimit.go" && lineNum == 29) {
                                                Modifier.testTag("diff-line-29")
                                            } else {
                                                Modifier
                                            },
                                        )

                                        AnimatedVisibility(
                                            visible = isSelectedLine && lineNum != null,
                                            enter = AntigravityMotion.Disclosure.expandEnterTransition(
                                                profile = style.profile,
                                                reducedMotion = style.reducedMotion,
                                            ),
                                            exit = AntigravityMotion.Disclosure.collapseExitTransition(
                                                reducedMotion = style.reducedMotion,
                                            ),
                                        ) {
                                            val targetLine = lineNum ?: 0
                                            InlineLineCommentComposerCard(
                                                lineNumber = targetLine,
                                                draftText = lineCommentDraft,
                                                onDraftChange = { lineCommentDraft = it },
                                                onDismiss = { selectedLine = null },
                                                onSendToAgent = { sendLineComment(displayPath, targetLine) },
                                                modifier = Modifier.padding(horizontal = spacing.s12, vertical = spacing.s8),
                                            )
                                        }
                                    }
                                }

                                is DiffListItem.CardBottomCap -> item(
                                    key = listItem.key,
                                    contentType = "cap",
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.s12)
                                            .height(spacing.s6)
                                            .clip(
                                                RoundedCornerShape(
                                                    bottomStart = style.radii.lg16,
                                                    bottomEnd = style.radii.lg16,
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

                        feedbackBanner?.let { banner ->
                            item(key = "feedback-banner", contentType = "banner") {
                                PocketIonStatusBanner(
                                    title = banner,
                                    tone = PocketIonBannerTone.INFO,
                                    modifier = Modifier.padding(horizontal = spacing.s12, vertical = spacing.s8),
                                )
                            }
                        }

                        item(key = "tap-line-hint", contentType = "hint") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.s16, vertical = spacing.s16)
                                    .testTag("diff-tap-line-hint"),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(style.iconSizes.inline),
                                )
                                Spacer(modifier = Modifier.width(spacing.s6))
                                Text(
                                    text = tr(
                                        "Tap any line to comment and send to agent",
                                        "轻点任意代码行即可评论并发送给智能体",
                                    ),
                                    style = style.typography.bodySmall,
                                    color = colors.inkMuted,
                                )
                            }
                        }
                    }
                } else if (isLoadingDiffs) {
                    DiffLoadingSkeleton(
                        label = tr("Loading changed files…", "正在加载变更文件…"),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("diff-loading-skeleton"),
                    )
                } else if (loadFailure != null) {
                    DiffLoadFailureView(
                        failure = loadFailure,
                        onRetry = retryLoad,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    DiffEmptyStateView(modifier = Modifier.weight(1f))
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

        // Board 117 Revert File Confirmation Dialog (PocketIonModalDialog with honest GitDiscard copy)
        revertTarget?.let { target ->
            val cleanPath = FilePatchDiff.cleanDisplayFilePath(target.filePath)
            val fileName = cleanPath.substringAfterLast('/').ifBlank { cleanPath }
            PocketIonModalDialog(
                title = tr("Revert file changes?", "还原文件更改？"),
                onDismiss = { revertTarget = null },
                dialogTestTag = "dialog-revert-file",
                icon = Icons.Rounded.Refresh,
                iconSlot = PocketIonAccentSlot.CORAL,
                actions = {
                    PocketIonTextActionButton(
                        text = tr("Cancel", "取消"),
                        onClick = { revertTarget = null },
                        tint = colors.inkReading,
                        modifier = Modifier.testTag("btn-revert-cancel"),
                    )
                    PocketIonDestructiveButton(
                        text = tr("Revert", "还原"),
                        onClick = {
                            revertTarget = null
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    val client = coordinator.connectionStore.activeClient()
                                    coordinator.reviewStore.discardFile(
                                        client = client,
                                        cascadeId = activeCascadeId,
                                        filePath = target.filePath,
                                    )
                                    feedbackBanner = lang.t("Reverted $cleanPath", "已还原 $cleanPath")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    feedbackBanner = t.message ?: lang.t("Failed to revert file", "还原文件失败")
                                }
                            }
                        },
                        size = PocketIonButtonSize.SMALL_40,
                        textOnly = true,
                        modifier = Modifier.testTag("btn-revert-confirm"),
                    )
                },
                body = {
                    Text(
                        text = buildAnnotatedString {
                            if (lang.isChinese) {
                                append("此操作将丢弃远程主机上 ")
                                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.inkReading)) {
                                    append(fileName)
                                }
                                append(" 的未提交更改。")
                            } else {
                                append("Discards uncommitted edits in ")
                                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.inkReading)) {
                                    append(fileName)
                                }
                                append(" on the connected host.")
                            }
                        },
                        style = style.typography.bodyMedium,
                        color = colors.inkBody,
                    )
                },
            )
        }
    }
}

private data class SelectedDiffLine(
    val filePath: String,
    val lineIndex: Int,
)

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
                    diff.lines.forEachIndexed { lineIndex, line ->
                        if (line.kind == DiffLine.Kind.HUNK_HEADER) {
                            add(DiffListItem.HunkGap(fileIndex, "$lineIndex", line.text, hiddenLineCounts[line.id]))
                        } else {
                            add(DiffListItem.Code(fileIndex, lineIndex, diff, line))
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
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val fileLabel = if (fileCount == 1) tr("1 file", "1 个文件") else tr("$fileCount files", "$fileCount 个文件")
    val scopeLabel = tr("since your first message", "自首条消息起")
    val barDescription = tr("$additions added, $deletions removed", "新增 $additions 行，删除 $deletions 行")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s12, vertical = spacing.s6),
        verticalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = colors.inkSecondary)) {
                    append(fileLabel)
                }
                if (additions > 0 || deletions > 0) {
                    append(" · ")
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.diffAdditionText)) {
                        append("+$additions")
                    }
                    append(" ")
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.diffDeletionText)) {
                        append("−$deletions")
                    }
                }
                withStyle(SpanStyle(color = colors.inkSecondary)) {
                    append(" · $scopeLabel")
                }
            },
            style = style.typography.secondary,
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
        RoundedCornerShape(topStart = style.radii.lg16, topEnd = style.radii.lg16)
    } else {
        RoundedCornerShape(style.radii.lg16)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s12)
            .clip(cardShape)
            .background(colors.surfaceElevated)
            .testTag("diff-file-header-$index"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.s48 + spacing.s16)
                .clickable(onClick = onToggleExpand)
                .padding(start = spacing.s12, end = spacing.s4),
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
                )
                if (directory.isNotEmpty()) {
                    Text(
                        text = directory,
                        style = style.typography.monoCompact,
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
                        style = style.typography.mono12.copy(fontWeight = FontWeight.Medium),
                        color = colors.diffAdditionText,
                        maxLines = 1,
                    )
                    Text(
                        text = "−${diff.deletions}",
                        style = style.typography.mono12.copy(fontWeight = FontWeight.Medium),
                        color = colors.diffDeletionText,
                        maxLines = 1,
                    )
                }
            }

            if (canRevert) {
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = style.metrics.minTouchTarget,
                                minHeight = style.metrics.minTouchTarget,
                            )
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
                        containerColor = colors.surfacePopover,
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
            } else {
                IconButton(
                    onClick = onOpenFile,
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = style.metrics.minTouchTarget,
                            minHeight = style.metrics.minTouchTarget,
                        )
                        .testTag("btn-open-file-$index"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = tr("Open $fileName", "打开 $fileName"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.row),
                    )
                }
            }

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(spacing.s32),
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (isExpanded) {
                        tr("Collapse $fileName", "折叠 $fileName")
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

/** Go-to-file modal sheet opened from the top-bar list icon (`PocketIonModalSheet` + segmented rows). */
@Composable
private fun GoToFileSheet(
    diffs: List<FilePatchDiff>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    PocketIonModalSheet(
        title = tr("Go to file", "跳转到文件"),
        subtitle = if (diffs.size == 1) tr("1 file", "1 个文件") else tr("${diffs.size} files", "${diffs.size} 个文件"),
        onDismiss = onDismiss,
        sheetModifier = Modifier.testTag("diff-file-switcher"),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
            contentPadding = PaddingValues(bottom = spacing.s8),
        ) {
            itemsIndexed(diffs, key = { index, diff -> "$index:${diff.filePath}" }) { index, diff ->
                val displayPath = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
                val fileName = displayPath.substringAfterLast('/').ifBlank { displayPath }
                val directory = displayPath.substringBeforeLast('/', missingDelimiterValue = "").let {
                    if (it.isEmpty()) null else "$it/"
                }
                PocketIonListRow(
                    title = fileName,
                    subtitle = directory,
                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                    segmentPosition = PocketIonSegmentedPosition.forIndex(index, diffs.size),
                    onClick = { onSelect(index) },
                    modifier = Modifier.testTag("diff-file-row-$index"),
                    leadingContent = {
                        AntigravityFileIcon(
                            path = displayPath,
                            container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
                        )
                    },
                    trailingContent = {
                        if (diff.additions > 0 || diff.deletions > 0) {
                            Row(horizontalArrangement = Arrangement.spacedBy(spacing.s4)) {
                                Text(
                                    text = "+${diff.additions}",
                                    style = style.typography.mono12.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.diffAdditionText,
                                )
                                Text(
                                    text = "−${diff.deletions}",
                                    style = style.typography.mono12.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.diffDeletionText,
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun InlineLineCommentComposerCard(
    lineNumber: Int,
    draftText: String,
    onDraftChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSendToAgent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val canSend = draftText.isNotBlank()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("line-comment-composer"),
        shape = RoundedCornerShape(style.radii.lg16),
        color = colors.surfaceElevated,
        border = BorderStroke(
            style.metrics.dividerThickness,
            colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.45f else 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.s14),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("Line $lineNumber", "第 $lineNumber 行"),
                    style = style.typography.mono12.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.slotIonBlueText,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(spacing.s28)
                        .testTag("btn-close-line-comment"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.badge),
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                if (draftText.isEmpty()) {
                    Text(
                        text = tr("Ask agent about this line…", "针对此行向智能体提问或提出建议…"),
                        style = style.typography.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
                BasicTextField(
                    value = draftText,
                    onValueChange = onDraftChange,
                    textStyle = style.typography.bodyMedium.copy(color = colors.inkReading),
                    cursorBrush = SolidColor(colors.slotIonBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("line-comment-input"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PocketIonPrimaryButton(
                    text = tr("Send to agent", "发送给智能体"),
                    onClick = onSendToAgent,
                    size = PocketIonButtonSize.SMALL_40,
                    enabled = canSend,
                    leadingIcon = Icons.Rounded.ArrowUpward,
                    modifier = Modifier.testTag("btn-send-to-agent"),
                )
            }
        }
    }
}

/**
 * Board 112 (`v2-and-artifact-viewer.png`) Multi-Format Artifact Viewer:
 * - Material 3 Top App Bar (`×` Close, title + conversation subtitle, More `⋮` — no duplicate Share icon)
 * - Clean full-bleed Markdown / PDF / Jupyter `.ipynb` / Image / Video / HTML / Unknown rendering
 * - Docked `surfaceElevated` bottom action bar with Copy & Share (omitting unbacked `Versions` button).
 */
@Composable
fun RichArtifactViewerSheet(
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
    val scope = rememberCoroutineScope()
    val embedResolver = LocalEmbedResourceResolver.current

    var showRawNotebook by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var didCopy by remember(artifact.artifactPath) { mutableStateOf(false) }
    var resolvedResource by remember(artifact.artifactPath) {
        mutableStateOf<dev.antigravity.shared.model.ResolvedEmbedResource?>(null)
    }
    var isLoadingResource by remember(artifact.artifactPath) { mutableStateOf(false) }

    LaunchedEffect(artifact.artifactPath, embedResolver) {
        val needsRemote = artifact.content.isBlank() ||
            artifact.kind == ArtifactKind.IMAGE_ASSET ||
            artifact.kind == ArtifactKind.VIDEO_ASSET ||
            artifact.kind == ArtifactKind.PDF_DOCUMENT
        if (!needsRemote || embedResolver == null) return@LaunchedEffect
        isLoadingResource = true
        try {
            resolvedResource = embedResolver(artifact.artifactPath)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Unavailable state rendered inline.
        } finally {
            isLoadingResource = false
        }
    }

    val cleanPath = remember(artifact.artifactPath) {
        FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath)
    }
    val effectiveTextPayload = remember(artifact.content, resolvedResource?.textContent, artifact.summary, cleanPath) {
        artifact.content.ifBlank {
            resolvedResource?.textContent.orEmpty()
        }.ifBlank { artifact.summary.ifBlank { cleanPath } }
    }
    val metaCaption = remember(artifact.version, artifact.updatedAtEpochMs, lang) {
        val rel = formatRelativeArtifactTime(artifact.updatedAtEpochMs, lang.isChinese)
        buildList {
            add("v${artifact.version}")
            if (rel.isNotBlank()) add(rel)
        }.joinToString(" · ")
    }

    fun copyPayload(text: String) {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(artifact.title, text))
        didCopy = true
        scope.launch {
            delay(1500L)
            didCopy = false
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .testTag("sheet-rich-artifact-viewer"),
        containerColor = colors.canvasObsidian,
        topBar = {
            PocketIonTopAppBar(
                title = artifact.title,
                modifier = Modifier.statusBarsPadding(),
                navigationIcon = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        onClick = onDismiss,
                        iconSize = style.iconSizes.androidBar,
                        modifier = Modifier.testTag("btn-artifact-viewer-close"),
                    )
                },
                subtitleContent = {
                    val subtitle = conversationTitle?.takeIf { it.isNotBlank() } ?: cleanPath
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = style.typography.secondary,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    Box {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = tr("More", "更多"),
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("btn-artifact-viewer-more"),
                        )
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = colors.surfacePopover,
                        ) {
                            if (cleanPath.isNotBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Copy path", "复制路径"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        copyPayload(cleanPath)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Copy content", "复制内容"),
                                        style = style.typography.bodyMedium,
                                        color = colors.inkReading,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    copyPayload(effectiveTextPayload)
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .navigationBarsPadding()
                    .heightIn(min = spacing.s48 + spacing.s16)
                    .padding(horizontal = spacing.s8, vertical = spacing.s6),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                PocketIonTopBarIconButton(
                    icon = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = tr("Copy", "复制"),
                    onClick = { copyPayload(effectiveTextPayload) },
                    tint = if (didCopy) colors.slotEmeraldText else colors.inkReading,
                    modifier = Modifier.testTag("btn-artifact-viewer-copy"),
                )
                PocketIonTopBarIconButton(
                    icon = Icons.Rounded.Share,
                    contentDescription = tr("Share", "分享"),
                    onClick = {
                        shareArtifactPlainText(
                            context = context,
                            subject = artifact.title,
                            body = effectiveTextPayload,
                        )
                    },
                    modifier = Modifier.testTag("btn-artifact-viewer-share"),
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.s20, vertical = spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            Text(
                text = metaCaption,
                style = style.typography.secondary,
                color = colors.inkSecondary,
            )

            when (artifact.kind) {
                ArtifactKind.JUPYTER_NOTEBOOK -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.s8)) {
                        PocketIonFilterPill(
                            label = tr("Preview", "预览"),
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
                                text = artifact.content,
                                style = style.typography.mono12,
                                color = colors.inkBody,
                                modifier = Modifier.padding(spacing.s12),
                            )
                        }
                    } else {
                        val doc = remember(artifact.content) {
                            JupyterNotebookDocument.parse(artifact.content)
                        }
                        if (doc != null) {
                            Text(
                                text = tr(
                                    "Kernel: ${doc.kernelName} · ${doc.cells.size} cells",
                                    "内核：${doc.kernelName} · ${doc.cells.size} 个单元格",
                                ),
                                style = style.typography.eyebrow,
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
                                            style = style.typography.monoCompact,
                                            color = colors.inkMuted,
                                        )
                                        Text(
                                            text = cell.source,
                                            style = if (cell.cellType == JupyterCellKind.CODE) {
                                                style.typography.mono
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
                                text = artifact.content,
                                style = style.typography.mono,
                                color = colors.inkBody,
                            )
                        }
                    }
                }

                ArtifactKind.PDF_DOCUMENT -> {
                    val pdfBytes = resolvedResource?.binaryData ?: remember(artifact.content) {
                        runCatching {
                            if (artifact.content.isNotBlank()) {
                                android.util.Base64.decode(artifact.content, android.util.Base64.DEFAULT)
                            } else {
                                null
                            }
                        }.getOrNull()
                    }
                    if (pdfBytes != null && pdfBytes.isNotEmpty()) {
                        dev.antigravity.android.core.ui.components.SandboxedPdfPreviewView(
                            pdfBytes = pdfBytes,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (isLoadingResource) {
                        PocketIonBrandRingSpinner(size = style.metrics.progressRingHeroSize)
                    } else {
                        PocketIonGroupedCard(containerColor = colors.surfaceElevated) {
                            Row(
                                modifier = Modifier.padding(spacing.s16),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureAsPdf,
                                    contentDescription = tr("PDF Document", "PDF 文档"),
                                    tint = colors.slotCoral,
                                    modifier = Modifier.size(style.iconSizes.androidBar),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                                    Text(
                                        text = artifact.title,
                                        style = style.typography.titleMedium,
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = artifact.summary.ifBlank { tr("PDF Document Preview", "PDF 文档预览") },
                                        style = style.typography.secondary,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                ArtifactKind.IMAGE_ASSET -> {
                    val imageBitmap = remember(resolvedResource?.binaryData, artifact.content) {
                        resolvedResource?.binaryData?.let { bytes ->
                            dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.decodeBytesSync(
                                cacheKey = "art-img:${artifact.artifactPath}:${bytes.size}",
                                bytes = bytes,
                                isThumbnail = false,
                            )
                        } ?: dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.decodeBase64Sync(
                            cacheKey = "art-img-b64:${artifact.artifactPath}:${artifact.content.length}",
                            base64Data = artifact.content.takeIf { it.isNotBlank() },
                            isThumbnail = false,
                        )
                    }
                    if (imageBitmap != null) {
                        androidx.compose.foundation.Image(
                            bitmap = imageBitmap,
                            contentDescription = artifact.title,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp)
                                .clip(RoundedCornerShape(style.radii.lg16))
                                .background(colors.surfaceCodeBlock),
                        )
                    } else if (isLoadingResource) {
                        PocketIonBrandRingSpinner(size = style.metrics.progressRingHeroSize)
                    } else {
                        PocketIonGroupedCard(containerColor = colors.surfaceElevated) {
                            Row(
                                modifier = Modifier.padding(spacing.s16),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = tr("Image Asset", "图片资源"),
                                    tint = colors.slotIonBlue,
                                    modifier = Modifier.size(style.iconSizes.androidBar),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                                    Text(
                                        text = artifact.title,
                                        style = style.typography.titleMedium,
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = artifact.summary.ifBlank { cleanPath },
                                        style = style.typography.secondary,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                ArtifactKind.VIDEO_ASSET -> {
                    val videoBytes = resolvedResource?.binaryData
                    val remoteUrl = artifact.content.takeIf {
                        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                    }
                    if ((videoBytes != null && videoBytes.isNotEmpty()) || remoteUrl != null) {
                        dev.antigravity.android.core.ui.components.SandboxedVideoPreviewPlayer(
                            binaryData = videoBytes,
                            remoteUrl = remoteUrl,
                            fileNameHint = artifact.title.ifBlank { artifact.artifactPath },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp)
                                .clip(RoundedCornerShape(style.radii.lg16)),
                        )
                    } else if (isLoadingResource) {
                        PocketIonBrandRingSpinner(size = style.metrics.progressRingHeroSize)
                    } else {
                        PocketIonStatusBanner(
                            title = tr("Video preview unavailable: ${artifact.title}", "暂无法预览视频：${artifact.title}"),
                            tone = PocketIonBannerTone.INFO,
                        )
                    }
                }

                ArtifactKind.GENERATIVE_UI_HTML, ArtifactKind.URL_BOOKMARK -> {
                    val effectiveContent = artifact.content.ifBlank { resolvedResource?.textContent.orEmpty() }
                    val isRemoteUrl = effectiveContent.trim().startsWith("http://", ignoreCase = true) ||
                        effectiveContent.trim().startsWith("https://", ignoreCase = true)
                    val isDark = colors.isDark
                    if (effectiveContent.isBlank() && isLoadingResource) {
                        PocketIonBrandRingSpinner(size = style.metrics.progressRingHeroSize)
                    } else if (effectiveContent.isNotBlank()) {
                        dev.antigravity.android.core.ui.components.SandboxedHtmlWidgetWebView(
                            htmlContent = if (isRemoteUrl) {
                                null
                            } else {
                                dev.antigravity.android.core.ui.components.AndroidEmbedHtmlWrapper.wrapHtml(effectiveContent, isDark)
                            },
                            remoteUrl = if (isRemoteUrl) effectiveContent.trim() else null,
                            isDarkMode = isDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(480.dp)
                                .clip(RoundedCornerShape(style.radii.lg16)),
                        )
                    } else {
                        PocketIonStatusBanner(
                            title = tr("Interactive HTML preview unavailable.", "暂无法预览交互式 HTML。"),
                            tone = PocketIonBannerTone.INFO,
                        )
                    }
                }

                ArtifactKind.UNKNOWN -> {
                    PocketIonGroupedCard(containerColor = colors.surfaceElevated) {
                        Column(
                            modifier = Modifier.padding(spacing.s14),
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
                                text = artifact.content.ifBlank { artifact.summary },
                                style = style.typography.mono,
                                color = colors.inkBody,
                            )
                        }
                    }
                }

                ArtifactKind.IMPLEMENTATION_PLAN,
                ArtifactKind.WALKTHROUGH,
                ArtifactKind.TASK_LIST,
                -> {
                    val effectiveMarkdown = artifact.content.ifBlank { resolvedResource?.textContent.orEmpty() }
                    if (effectiveMarkdown.isBlank() && isLoadingResource) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                        ) {
                            PocketIonBrandRingSpinner(size = style.metrics.progressRingInlineSize)
                            Text(
                                text = tr("Loading artifact…", "正在加载产物内容…"),
                                style = style.typography.bodyMedium,
                                color = colors.inkSecondary,
                            )
                        }
                    } else if (effectiveMarkdown.isBlank()) {
                        PocketIonStatusBanner(
                            title = tr("Content unavailable.", "暂无法加载内容。"),
                            tone = PocketIonBannerTone.INFO,
                        )
                    } else {
                        MarkdownContentView(markdown = effectiveMarkdown)
                    }
                }
            }
        }
    }
}
