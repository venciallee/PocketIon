package dev.antigravity.android.ui.review

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.AntigravityFileIconHelpers
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSheetHeader
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.FilePatchDiff
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class ArtifactsSheetFilterTab(val tag: String) {
    ALL("all"),
    DOCS("artifacts"),
    CODE("changes"),
    MEDIA("media"),
    PULL_REQUESTS("pullRequests"),
}

private sealed interface ArtifactsSheetDrilldown {
    data class Artifact(val artifact: ArtifactSnapshot) : ArtifactsSheetDrilldown
    data class FileDiff(val filePath: String) : ArtifactsSheetDrilldown
}

/**
 * Board 111 (`v2-and-artifacts.png`) Android Artifacts Modal Bottom Sheet:
 * - Material 3 partial-height bottom sheet (`r28` top corners, drag handle, `surfaceSheetContainer`)
 * - Header (`"Artifacts"` + `"<Conversation> · N items"` + borderless `48dp` Close `×`)
 * - M3 `r8` `32dp` filter chips with checkmark on selected (`All N`, `Docs N`, `Code N`, `Media N`)
 * - Android 16 M3 Expressive segmented groups (`2dp` gap, `20dp`/`4dp` corners, zero dividers) with
 *   `40×40dp r12` neutral icon wells, semantic-tinted document icons, and MIT file-type icons + `test` pill
 * - Centered bottom capsule CTA `"Review all changes ›"` + in-sheet drill-down to Artifact Viewer & Single-File Diff.
 */
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactsSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenDiffReview: () -> Unit = {},
    onOpenFileDiff: (filePath: String) -> Unit = {},
    onOpenArtifact: (artifact: ArtifactSnapshot) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val haptics = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current

    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val hasPairedBackend by remember(coordinator) {
        coordinator.connectionState.map { it.hasPairedBackend }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = coordinator.connectionState.value.hasPairedBackend)
    val chatSlice by remember(coordinator) {
        coordinator.chatState
            .map { it.activeCascadeId to it.activeSteps }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.chatState.value.let { it.activeCascadeId to it.activeSteps }
        },
    )
    val overview = orchState.overview
    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = chatSlice.first.ifBlank {
        if (isVerify) "cas-rate-limiter" else ""
    }
    val activeSteps = chatSlice.second
    val conversationTitle by remember(coordinator, activeCascadeId, isVerify) {
        coordinator.syncState
            .map { sync ->
                if (isVerify) {
                    "Add rate limiter"
                } else {
                    sync.summaries.firstOrNull {
                        it.cascadeId == activeCascadeId ||
                            AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                    }?.title?.trim().orEmpty()
                }
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activeCascadeId, isVerify) {
            if (isVerify) {
                "Add rate limiter"
            } else {
                coordinator.syncState.value.summaries.firstOrNull {
                    it.cascadeId == activeCascadeId ||
                        AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                }?.title?.trim().orEmpty()
            }
        },
    )

    var isRefreshing by remember(activeCascadeId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var isPullRefreshing by remember(activeCascadeId) { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    fun triggerPullRefresh() {
        if (isPullRefreshing) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isPullRefreshing = true
            try {
                coordinator.refreshArtifactsFromPull(activeCascadeId)
            } finally {
                isPullRefreshing = false
            }
        }
    }
    // The cached list can be partial, so its size is shown only once the live refresh has finished.
    var hasSettledItemCount by remember(activeCascadeId) { mutableStateOf(isVerify) }
    var selectedTab by remember(activeCascadeId) { mutableStateOf(ArtifactsSheetFilterTab.ALL) }
    var drilldownTarget by remember(activeCascadeId) { mutableStateOf<ArtifactsSheetDrilldown?>(null) }

    val diffs = remember(reviewState.diffs, activeSteps, isVerify) {
        if (reviewState.diffs.isNotEmpty() || isVerify) {
            reviewState.diffs
        } else {
            FilePatchDiff.synthesizeFromSteps(activeSteps)
        }
    }
    val changedFilePaths = remember(diffs, overview.modifiedFiles) {
        if (diffs.isNotEmpty()) diffs.map { it.filePath } else overview.modifiedFiles
    }
    val totalAdditions = remember(diffs, overview.totalAdditions) {
        val sum = diffs.sumOf { it.additions.coerceAtLeast(0) }
        if (sum > 0) sum else overview.totalAdditions.coerceAtLeast(0)
    }
    val totalDeletions = remember(diffs, overview.totalDeletions) {
        val sum = diffs.sumOf { it.deletions.coerceAtLeast(0) }
        if (sum > 0) sum else overview.totalDeletions.coerceAtLeast(0)
    }
    val visibleArtifacts = remember(reviewState.artifacts, overview.artifacts) {
        val primary = reviewState.artifacts.filter { it.isUserVisibleArtifact }
        if (primary.isNotEmpty()) primary else overview.artifacts.filter { it.isUserVisibleArtifact }
    }
    val docArtifacts = remember(visibleArtifacts) {
        visibleArtifacts.filterNot { it.kind == ArtifactKind.IMAGE_ASSET || it.kind == ArtifactKind.VIDEO_ASSET }
    }
    val mediaArtifacts = remember(visibleArtifacts) {
        visibleArtifacts.filter { it.kind == ArtifactKind.IMAGE_ASSET || it.kind == ArtifactKind.VIDEO_ASSET }
    }
    val linkedPrs = overview.linkedPullRequests
    val totalItemsCount = docArtifacts.size + changedFilePaths.size + mediaArtifacts.size + linkedPrs.size
    val hasAnyContent = totalItemsCount > 0

    LaunchedEffect(activeCascadeId) {
        val connState = coordinator.connectionStore.state.value
        val canRefreshLive = !isVerify &&
            activeCascadeId.isNotBlank() &&
            (connState.isConnected || connState.hasPairedBackend)
        if (canRefreshLive) {
            val hadCachedContent = hasAnyContent
            if (!hadCachedContent) {
                isRefreshing = true
            } else {
                // Only defer live refresh briefly when cached artifacts are already visible;
                // when empty, begin fetching immediately with 0ms artificial delay.
                delay(220L)
            }
            try {
                runCatching { coordinator.refreshConversationOverview(activeCascadeId) }
            } finally {
                isRefreshing = false
            }
        }
        hasSettledItemCount = true
    }

    val availableTabs = remember(docArtifacts.size, changedFilePaths.size, mediaArtifacts.size, linkedPrs.size) {
        val categories = buildList {
            if (docArtifacts.isNotEmpty()) add(ArtifactsSheetFilterTab.DOCS)
            if (changedFilePaths.isNotEmpty()) add(ArtifactsSheetFilterTab.CODE)
            if (mediaArtifacts.isNotEmpty()) add(ArtifactsSheetFilterTab.MEDIA)
            if (linkedPrs.isNotEmpty()) add(ArtifactsSheetFilterTab.PULL_REQUESTS)
        }
        if (categories.size >= 2) listOf(ArtifactsSheetFilterTab.ALL) + categories else emptyList()
    }
    val effectiveTab = if (availableTabs.isEmpty() || selectedTab !in availableTabs) {
        ArtifactsSheetFilterTab.ALL
    } else {
        selectedTab
    }

    val headerSubtitle = remember(conversationTitle, totalItemsCount, hasSettledItemCount, lang) {
        val countText = if (totalItemsCount == 1) {
            lang.t("1 item", "1 项")
        } else {
            lang.t("$totalItemsCount items", "$totalItemsCount 项")
        }
        buildList {
            if (conversationTitle.isNotBlank()) add(conversationTitle)
            if (totalItemsCount > 0 && hasSettledItemCount) add(countText)
        }.joinToString(" · ")
    }

    BackHandler(enabled = drilldownTarget != null) {
        drilldownTarget = null
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-conversation-overview"),
        sheetModifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.92f),
        enableBackHandler = drilldownTarget == null,
        showDragHandle = drilldownTarget == null,
        containerColor = colors.surfaceSheetContainer,
        shadowElevation = 0.dp,
    ) {
        AnimatedContent(
            targetState = drilldownTarget,
            transitionSpec = {
                if (targetState != null) {
                    (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it / 5 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 5 } + fadeIn()) togetherWith
                        (slideOutHorizontally { it / 3 } + fadeOut())
                }
            },
            label = "artifacts-sheet-drilldown",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { target ->
            when (target) {
                is ArtifactsSheetDrilldown.Artifact -> {
                    RichArtifactViewerSheet(
                        artifact = target.artifact,
                        conversationTitle = conversationTitle.takeIf { it.isNotBlank() },
                        onDismiss = { drilldownTarget = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                is ArtifactsSheetDrilldown.FileDiff -> {
                    SingleFileDiffSheet(
                        coordinator = coordinator,
                        filePath = target.filePath,
                        stepIndex = null,
                        onDismiss = { drilldownTarget = null },
                        onOpenFullReview = {
                            drilldownTarget = null
                            onDismiss()
                            onOpenDiffReview()
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                    ) {
                        PocketIonSheetHeader(
                            title = tr("Artifacts", "产物"),
                            subtitle = headerSubtitle.takeIf { it.isNotBlank() },
                            onClose = onDismiss,
                            closeTestTag = "btn-close-overview",
                            modifier = Modifier.padding(horizontal = spacing.s12),
                        )

                        // M3 r8 Filter Chips (`All N`, `Docs N`, `Code N`, `Media N`)
                        if (availableTabs.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = spacing.s16, vertical = spacing.s10)
                                    .testTag("artifacts-filter-strip"),
                                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                availableTabs.forEach { tab ->
                                    val label = when (tab) {
                                        ArtifactsSheetFilterTab.ALL -> tr("All $totalItemsCount", "全部 $totalItemsCount")
                                        ArtifactsSheetFilterTab.DOCS -> tr("Docs ${docArtifacts.size}", "文档 ${docArtifacts.size}")
                                        ArtifactsSheetFilterTab.CODE -> tr("Code ${changedFilePaths.size}", "代码 ${changedFilePaths.size}")
                                        ArtifactsSheetFilterTab.MEDIA -> tr("Media ${mediaArtifacts.size}", "媒体 ${mediaArtifacts.size}")
                                        ArtifactsSheetFilterTab.PULL_REQUESTS -> tr("PRs ${linkedPrs.size}", "PR ${linkedPrs.size}")
                                    }
                                    ArtifactsM3FilterChip(
                                        label = label,
                                        selected = effectiveTab == tab,
                                        onClick = {
                                            if (selectedTab != tab) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                selectedTab = tab
                                            }
                                        },
                                        modifier = Modifier.testTag("artifacts-filter-${tab.tag}"),
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.height(spacing.s8))
                        }

                        if (!hasAnyContent && isRefreshing) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.s12, vertical = spacing.s12),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                PocketIonSkeletonListCard(
                                    headerLabel = tr("Loading artifacts…", "正在加载产物…"),
                                    rowCount = 3,
                                )
                            }
                        } else if (!hasAnyContent) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.s16)
                                    .testTag("overview-empty-state"),
                                contentAlignment = Alignment.Center,
                            ) {
                                PocketIonStateCard(
                                    title = tr("No artifacts yet", "暂无产物"),
                                    subtitle = tr(
                                        "Plans, specs, modified files, and linked pull requests from this conversation will appear here.",
                                        "当前对话生成的文档、修改的文件和关联的 Pull Request 会显示在这里。",
                                    ),
                                    icon = Icons.Rounded.Layers,
                                    iconSlot = PocketIonAccentSlot.ION_BLUE,
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .pullToRefresh(
                                        isRefreshing = isPullRefreshing,
                                        state = pullRefreshState,
                                        enabled = !isVerify && hasPairedBackend,
                                        onRefresh = ::triggerPullRefresh,
                                    )
                                    .testTag("artifacts-pull-refresh"),
                            ) {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = spacing.s12,
                                        end = spacing.s12,
                                        top = spacing.s4,
                                        bottom = spacing.s24,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
                                ) {
                                    // 1. Documents Section
                                    if (docArtifacts.isNotEmpty() && (effectiveTab == ArtifactsSheetFilterTab.ALL || effectiveTab == ArtifactsSheetFilterTab.DOCS)) {
                                        item(key = "section-documents") {
                                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                                                Text(
                                                    text = tr("Documents", "文档"),
                                                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.inkSecondary,
                                                    modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s2),
                                                )
                                                PocketIonSegmentedGroup {
                                                    docArtifacts.forEachIndexed { index, artifact ->
                                                        ArtifactDocumentSegmentedRow(
                                                            artifact = artifact,
                                                            commentCount = if (artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN) {
                                                                reviewState.planComments.size
                                                            } else {
                                                                0
                                                            },
                                                            position = PocketIonSegmentedPosition.forIndex(index, docArtifacts.size),
                                                            onClick = {
                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                coordinator.reviewStore.selectArtifact(artifact.artifactPath)
                                                                drilldownTarget = ArtifactsSheetDrilldown.Artifact(artifact)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 2. Code changes Section
                                    if (changedFilePaths.isNotEmpty() && (effectiveTab == ArtifactsSheetFilterTab.ALL || effectiveTab == ArtifactsSheetFilterTab.CODE)) {
                                        item(key = "section-code-changes") {
                                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = spacing.s16, vertical = spacing.s2),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = if (changedFilePaths.size == 1) {
                                                            tr("Code changes · 1 file", "代码变更 · 1 个文件")
                                                        } else {
                                                            tr(
                                                                "Code changes · ${changedFilePaths.size} files",
                                                                "代码变更 · ${changedFilePaths.size} 个文件",
                                                            )
                                                        },
                                                        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.inkSecondary,
                                                    )
                                                    if (totalAdditions > 0 || totalDeletions > 0) {
                                                        Row(horizontalArrangement = Arrangement.spacedBy(spacing.s6)) {
                                                            Text(
                                                                text = "+$totalAdditions",
                                                                style = style.typography.mono.copy(fontWeight = FontWeight.SemiBold),
                                                                color = colors.diffAdditionText,
                                                            )
                                                            Text(
                                                                text = "−$totalDeletions",
                                                                style = style.typography.mono.copy(fontWeight = FontWeight.SemiBold),
                                                                color = colors.diffDeletionText,
                                                            )
                                                        }
                                                    }
                                                }

                                                PocketIonSegmentedGroup {
                                                    changedFilePaths.forEachIndexed { index, filePath ->
                                                        val matchingDiff = diffs.firstOrNull { it.filePath == filePath }
                                                        ArtifactCodeChangeSegmentedRow(
                                                            filePath = filePath,
                                                            additions = matchingDiff?.additions ?: 0,
                                                            deletions = matchingDiff?.deletions ?: 0,
                                                            position = PocketIonSegmentedPosition.forIndex(index, changedFilePaths.size),
                                                            onClick = {
                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                drilldownTarget = ArtifactsSheetDrilldown.FileDiff(filePath)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 3. Media Section
                                    if (mediaArtifacts.isNotEmpty() && (effectiveTab == ArtifactsSheetFilterTab.ALL || effectiveTab == ArtifactsSheetFilterTab.MEDIA)) {
                                        item(key = "section-media") {
                                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                                                Text(
                                                    text = tr("Media", "媒体"),
                                                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.inkSecondary,
                                                    modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s2),
                                                )
                                                PocketIonSegmentedGroup {
                                                    mediaArtifacts.forEachIndexed { index, artifact ->
                                                        ArtifactDocumentSegmentedRow(
                                                            artifact = artifact,
                                                            commentCount = 0,
                                                            position = PocketIonSegmentedPosition.forIndex(index, mediaArtifacts.size),
                                                            onClick = {
                                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                coordinator.reviewStore.selectArtifact(artifact.artifactPath)
                                                                drilldownTarget = ArtifactsSheetDrilldown.Artifact(artifact)
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 4. Linked Pull Requests Section (real KMP data when present)
                                    if (linkedPrs.isNotEmpty() && (effectiveTab == ArtifactsSheetFilterTab.ALL || effectiveTab == ArtifactsSheetFilterTab.PULL_REQUESTS)) {
                                        item(key = "section-pull-requests") {
                                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                                                Text(
                                                    text = tr("Pull requests", "拉取请求"),
                                                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.inkSecondary,
                                                    modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s2),
                                                )
                                                PocketIonSegmentedGroup {
                                                    linkedPrs.forEachIndexed { index, rawPr ->
                                                        val pr = orchState.resolvedPullRequest(rawPr)
                                                        val state = pr.normalizedState
                                                        val slot = when (state) {
                                                            "OPEN" -> PocketIonAccentSlot.EMERALD
                                                            "MERGED" -> PocketIonAccentSlot.VIOLET
                                                            "CLOSED" -> PocketIonAccentSlot.CORAL
                                                            else -> PocketIonAccentSlot.NEUTRAL
                                                        }
                                                        val subtitle = buildList {
                                                            if (pr.title.isNotBlank()) add(pr.title)
                                                            if (pr.checksStatus.isNotBlank()) {
                                                                add(tr("Checks: ${pr.checksStatus}", "检查：${pr.checksStatus}"))
                                                            }
                                                        }.joinToString(" · ")
                                                        val shape = pocketIonSegmentedShape(
                                                            position = PocketIonSegmentedPosition.forIndex(index, linkedPrs.size),
                                                        )
                                                        Surface(
                                                            onClick = {
                                                                coordinator.markPullRequestOpenedExternally(pr)
                                                                runCatching { uriHandler.openUri(pr.url) }
                                                            },
                                                            shape = shape,
                                                            color = colors.surfaceElevated,
                                                            modifier = Modifier.fillMaxWidth(),
                                                        ) {
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .defaultMinSize(minHeight = spacing.s48 + spacing.s16)
                                                                    .padding(horizontal = spacing.s16, vertical = spacing.s10),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(spacing.s16),
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .size(style.metrics.androidIconBoxSize)
                                                                        .clip(RoundedCornerShape(style.radii.androidIconBox))
                                                                        .background(colors.androidIconBoxNeutral),
                                                                    contentAlignment = Alignment.Center,
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.DeviceHub,
                                                                        contentDescription = null,
                                                                        tint = slot.textColor(colors),
                                                                        modifier = Modifier.size(style.iconSizes.toolbar),
                                                                    )
                                                                }
                                                                Column(
                                                                    modifier = Modifier.weight(1f),
                                                                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                                                                ) {
                                                                    Text(
                                                                        text = "#${pr.number}" + if (state != "UNKNOWN") " · $state" else "",
                                                                        style = style.typography.titleMedium,
                                                                        color = colors.inkReading,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                    )
                                                                    if (subtitle.isNotBlank()) {
                                                                        Text(
                                                                            text = subtitle,
                                                                            style = style.typography.bodyMedium,
                                                                            color = colors.inkSecondary,
                                                                            maxLines = 1,
                                                                            overflow = TextOverflow.Ellipsis,
                                                                        )
                                                                    }
                                                                }
                                                                Icon(
                                                                    imageVector = LineGlyphs.ChevronRight,
                                                                    contentDescription = null,
                                                                    tint = colors.inkSecondary,
                                                                    modifier = Modifier.size(style.iconSizes.toolbar),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 5. Centered Bottom CTA (`Review all changes ›`)
                                    if (changedFilePaths.isNotEmpty() && (effectiveTab == ArtifactsSheetFilterTab.ALL || effectiveTab == ArtifactsSheetFilterTab.CODE)) {
                                        item(key = "cta-review-all-changes") {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = spacing.s4),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Surface(
                                                    onClick = {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onDismiss()
                                                        onOpenDiffReview()
                                                    },
                                                    shape = RoundedCornerShape(style.radii.buttonSmall),
                                                    color = Color.Transparent,
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = style.metrics.minTouchTarget)
                                                        .testTag("btn-overview-open-diff-review"),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(
                                                            horizontal = spacing.s16,
                                                            vertical = spacing.s10,
                                                        ),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                                                    ) {
                                                        Text(
                                                            text = tr("Review all changes", "审查全部变更"),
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
                                }
                                AntigravityPullToRefreshIndicator(
                                    state = pullRefreshState,
                                    isRefreshing = isPullRefreshing,
                                    modifier = Modifier.align(Alignment.TopCenter),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Board 111 M3 `r8` `32dp` Filter Chip with leading check icon on selection. */
@Composable
private fun ArtifactsM3FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.surfaceActiveTab else Color.Transparent,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "artifactsFilterChipBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else colors.cardBorder,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "artifactsFilterChipBorder",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(style.radii.chip),
        color = bgColor,
        border = BorderStroke(style.metrics.dividerThickness, borderColor),
        modifier = modifier
            .antigravityTactilePress(interactionSource = interactionSource)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            },
    ) {
        Row(
            modifier = Modifier
                .height(style.metrics.filterPillHeight)
                .padding(
                    start = if (selected) spacing.s8 else spacing.s12,
                    end = spacing.s12,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.inkReading,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
            Text(
                text = label,
                style = style.typography.labelLarge,
                color = colors.inkReading,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ArtifactDocumentSegmentedRow(
    artifact: ArtifactSnapshot,
    commentCount: Int,
    position: PocketIonSegmentedPosition,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current

    val iconSlot = when {
        artifact.requestFeedback -> PocketIonAccentSlot.AMBER
        artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN -> PocketIonAccentSlot.VIOLET
        artifact.kind == ArtifactKind.WALKTHROUGH || artifact.kind == ArtifactKind.TASK_LIST -> PocketIonAccentSlot.EMERALD
        artifact.kind == ArtifactKind.PDF_DOCUMENT -> PocketIonAccentSlot.CORAL
        artifact.kind == ArtifactKind.GENERATIVE_UI_HTML ||
            artifact.kind == ArtifactKind.JUPYTER_NOTEBOOK ||
            artifact.kind == ArtifactKind.URL_BOOKMARK -> PocketIonAccentSlot.CYAN
        artifact.kind == ArtifactKind.IMAGE_ASSET || artifact.kind == ArtifactKind.VIDEO_ASSET -> PocketIonAccentSlot.ION_BLUE
        else -> PocketIonAccentSlot.NEUTRAL
    }
    val iconVector: ImageVector = when (artifact.kind) {
        ArtifactKind.PDF_DOCUMENT -> Icons.Rounded.PictureAsPdf
        ArtifactKind.IMAGE_ASSET -> Icons.Rounded.Image
        ArtifactKind.VIDEO_ASSET -> Icons.Rounded.Movie
        ArtifactKind.GENERATIVE_UI_HTML, ArtifactKind.URL_BOOKMARK -> Icons.Rounded.Public
        ArtifactKind.JUPYTER_NOTEBOOK -> Icons.Rounded.Code
        else -> Icons.Rounded.Description
    }
    val subtitle = remember(artifact, commentCount, lang) {
        buildArtifactRowSubtitle(artifact, commentCount, lang.isChinese)
    }
    val shape = pocketIonSegmentedShape(position = position)

    Surface(
        onClick = onClick,
        shape = shape,
        color = colors.surfaceElevated,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.s48 + spacing.s16)
                .padding(horizontal = spacing.s16, vertical = spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s16),
        ) {
            Box(
                modifier = Modifier
                    .size(style.metrics.androidIconBoxSize)
                    .clip(RoundedCornerShape(style.radii.androidIconBox))
                    .background(colors.androidIconBoxNeutral),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = null,
                    tint = iconSlot.textColor(colors),
                    modifier = Modifier.size(style.iconSizes.toolbar),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = artifact.title,
                    style = style.typography.titleMedium,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = LineGlyphs.ChevronRight,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.toolbar),
            )
        }
    }
}

@Composable
private fun ArtifactCodeChangeSegmentedRow(
    filePath: String,
    additions: Int,
    deletions: Int,
    position: PocketIonSegmentedPosition,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val displayPath = remember(filePath) { FilePatchDiff.cleanDisplayFilePath(filePath) }
    val fileName = remember(displayPath) { displayPath.substringAfterLast('/').ifBlank { displayPath } }
    val directory = remember(displayPath) {
        displayPath.substringBeforeLast('/', missingDelimiterValue = "").let {
            if (it.isEmpty()) "" else "$it/"
        }
    }
    val isTestFile = remember(filePath) { AntigravityFileIconHelpers.isTestFile(filePath) }
    val shape = pocketIonSegmentedShape(position = position)

    Surface(
        onClick = onClick,
        shape = shape,
        color = colors.surfaceElevated,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.s48 + spacing.s16)
                .padding(horizontal = spacing.s16, vertical = spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s16),
        ) {
            AntigravityFileIcon(
                path = filePath,
                container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                ) {
                    Text(
                        text = fileName,
                        style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isTestFile) {
                        Surface(
                            shape = RoundedCornerShape(spacing.s6),
                            color = Color.Transparent,
                            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                        ) {
                            Text(
                                text = "test",
                                style = style.typography.labelSmall,
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(horizontal = spacing.s6, vertical = spacing.s2),
                            )
                        }
                    }
                }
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
            if (additions > 0 || deletions > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.s4)) {
                    Text(
                        text = "+$additions",
                        style = style.typography.mono,
                        color = colors.diffAdditionText,
                        maxLines = 1,
                    )
                    Text(
                        text = "−$deletions",
                        style = style.typography.mono,
                        color = colors.diffDeletionText,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun buildArtifactRowSubtitle(
    artifact: ArtifactSnapshot,
    commentCount: Int,
    isChinese: Boolean,
): String {
    if (artifact.summary.isNotBlank()) return artifact.summary
    return when {
        artifact.requestFeedback ->
            if (isChinese) "草稿 · 待你审阅" else "Draft · needs your review"
        artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN -> buildList {
            add("v${artifact.version}")
            if (commentCount > 0) {
                add(if (isChinese) "$commentCount 条评论" else "$commentCount comments")
            }
        }.joinToString(" · ")
        artifact.kind == ArtifactKind.WALKTHROUGH ->
            if (isChinese) "已就绪 · v${artifact.version}" else "Ready · v${artifact.version}"
        else -> FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath)
    }
}
