package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityChip
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityScrollToBottomOverlay
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import dev.antigravity.android.core.ui.components.DiffCounterBadge
import dev.antigravity.android.core.ui.components.SectionHeaderLabel
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.rememberIsScrollStateContentOccludedBelow
import dev.antigravity.android.core.ui.components.statusColorFor
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.review.RichArtifactViewerSheet
import dev.antigravity.android.ui.review.SingleFileDiffSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.FilePatchDiff
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ArtifactsFilterTab(val tag: String) {
    ALL("all"),
    ARTIFACTS("artifacts"),
    CHANGES("changes"),
    PULL_REQUESTS("pullRequests"),
}

private sealed interface ArtifactsDrilldownTarget {
    data class Artifact(val artifact: ArtifactSnapshot) : ArtifactsDrilldownTarget
    data class FileDiff(val filePath: String) : ArtifactsDrilldownTarget
}

/**
 * Native Android Artifacts Sheet (backed by `GetConversationOverview` + live turn diffs/artifacts):
 * - Material 3 partial-height bottom sheet with capsule-first grouped cards and `34×28dp` semantic icon badges
 * - Adaptive segmented capsule filter (`All` / `Artifacts` / `Changes` / `PRs`) shown only when ≥ 2 categories exist
 * - In-sheet drill-down for artifacts and changed files so Back returns smoothly to Artifacts
 */
@Composable
fun ConversationOverviewSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenDiffReview: () -> Unit = {},
    onOpenFileDiff: (filePath: String) -> Unit = {},
    onOpenArtifact: (artifact: ArtifactSnapshot) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val haptics = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val overview = orchState.overview
    val activeCascadeId = chatState.activeCascadeId.ifBlank {
        if (coordinator.isVerificationMode) "cas-rate-limiter" else ""
    }

    var isRefreshing by remember(activeCascadeId) { mutableStateOf(false) }
    var selectedTab by remember(activeCascadeId) { mutableStateOf(ArtifactsFilterTab.ALL) }
    var drilldownTarget by remember(activeCascadeId) { mutableStateOf<ArtifactsDrilldownTarget?>(null) }

    val diffs = remember(reviewState.diffs, chatState.activeSteps, coordinator.isVerificationMode) {
        if (reviewState.diffs.isNotEmpty() || coordinator.isVerificationMode) {
            reviewState.diffs
        } else {
            FilePatchDiff.synthesizeFromSteps(chatState.activeSteps)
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
    val linkedPrs = overview.linkedPullRequests
    val hasAnyContent = changedFilePaths.isNotEmpty() || visibleArtifacts.isNotEmpty() || linkedPrs.isNotEmpty()

    LaunchedEffect(activeCascadeId) {
        val connState = coordinator.connectionStore.state.value
        val canRefreshLive = !coordinator.isVerificationMode &&
            activeCascadeId.isNotBlank() &&
            (connState.isConnected || connState.hasPairedBackend)
        if (canRefreshLive) {
            val hadCachedContent = hasAnyContent
            if (!hadCachedContent) {
                isRefreshing = true
            }
            // Defer live network refresh past the sheet presentation spring (~450ms)
            delay(450L)
            try {
                runCatching { coordinator.refreshConversationOverview(activeCascadeId) }
            } finally {
                isRefreshing = false
            }
        }
    }

    val availableTabs = remember(visibleArtifacts.size, changedFilePaths.size, linkedPrs.size) {
        val categories = buildList {
            if (visibleArtifacts.isNotEmpty()) add(ArtifactsFilterTab.ARTIFACTS)
            if (changedFilePaths.isNotEmpty()) add(ArtifactsFilterTab.CHANGES)
            if (linkedPrs.isNotEmpty()) add(ArtifactsFilterTab.PULL_REQUESTS)
        }
        if (categories.size >= 2) listOf(ArtifactsFilterTab.ALL) + categories else emptyList()
    }
    val effectiveTab = if (availableTabs.isEmpty() || selectedTab !in availableTabs) {
        ArtifactsFilterTab.ALL
    } else {
        selectedTab
    }

    val summarySubtitle = buildList {
        if (visibleArtifacts.isNotEmpty()) {
            add(
                tr(
                    if (visibleArtifacts.size == 1) "1 artifact" else "${visibleArtifacts.size} artifacts",
                    "${visibleArtifacts.size} 份产物",
                ),
            )
        }
        if (changedFilePaths.isNotEmpty()) {
            add(
                tr(
                    if (changedFilePaths.size == 1) "1 file" else "${changedFilePaths.size} files",
                    "${changedFilePaths.size} 个文件",
                ),
            )
        }
        if (linkedPrs.isNotEmpty()) {
            add(
                tr(
                    if (linkedPrs.size == 1) "1 PR" else "${linkedPrs.size} PRs",
                    "${linkedPrs.size} 个 PR",
                ),
            )
        }
    }.joinToString(" · ")

    BackHandler(enabled = drilldownTarget != null) {
        drilldownTarget = null
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-conversation-overview"),
        sheetModifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.84f),
        enableBackHandler = drilldownTarget == null,
        showDragHandle = drilldownTarget == null,
        containerColor = colors.surfaceSheet,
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
                is ArtifactsDrilldownTarget.Artifact -> {
                    RichArtifactViewerSheet(
                        artifact = target.artifact,
                        onDismiss = { drilldownTarget = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                is ArtifactsDrilldownTarget.FileDiff -> {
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
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Sheet Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = tr("Artifacts", "产物"),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = colors.inkReading,
                                )
                                if (summarySubtitle.isNotBlank()) {
                                    Text(
                                        text = summarySubtitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .defaultMinSize(
                                        minWidth = AntigravityDesignTokens.MinTouchTarget,
                                        minHeight = AntigravityDesignTokens.MinTouchTarget,
                                    )
                                    .testTag("btn-close-overview"),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfaceElevated,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = tr("Done", "完成"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Adaptive Segmented Capsule Filter (only when >= 2 categories have items)
                        if (availableTabs.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = if (colors.isDark) {
                                    Color.Black.copy(alpha = 0.28f)
                                } else {
                                    Color.Black.copy(alpha = 0.06f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 12.dp)
                                    .testTag("artifacts-filter-strip"),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    availableTabs.forEach { tab ->
                                        val isSelected = effectiveTab == tab
                                        val label = when (tab) {
                                            ArtifactsFilterTab.ALL -> tr("All", "全部")
                                            ArtifactsFilterTab.ARTIFACTS -> tr("Artifacts ${visibleArtifacts.size}", "产物 ${visibleArtifacts.size}")
                                            ArtifactsFilterTab.CHANGES -> tr("Changes ${changedFilePaths.size}", "变更 ${changedFilePaths.size}")
                                            ArtifactsFilterTab.PULL_REQUESTS -> tr("PRs ${linkedPrs.size}", "PR ${linkedPrs.size}")
                                        }
                                        Surface(
                                            onClick = {
                                                if (selectedTab != tab) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    selectedTab = tab
                                                }
                                            },
                                            shape = RoundedCornerShape(100.dp),
                                            color = if (isSelected) colors.surfaceActiveTab else Color.Transparent,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("artifacts-filter-${tab.tag}"),
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 32.dp)
                                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    ),
                                                    color = if (isSelected) colors.inkReading else colors.inkSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!hasAnyContent && isRefreshing) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accentPeriwinkle,
                                    )
                                    Text(
                                        text = tr("Loading artifacts…", "正在加载产物…"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        } else if (!hasAnyContent) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 32.dp)
                                    .testTag("overview-empty-state"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(100.dp),
                                        color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                                        modifier = Modifier.size(width = 56.dp, height = 44.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Layers,
                                                contentDescription = null,
                                                tint = colors.accentPeriwinkle,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = tr("No artifacts yet", "暂无产物"),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = tr(
                                            "Plans, specs, modified files, and linked pull requests from this conversation will appear here.",
                                            "当前对话生成的文档、修改的文件和关联的 Pull Request 会显示在这里。",
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkSecondary,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                // 1. Artifacts Section (prioritized first)
                                if (visibleArtifacts.isNotEmpty() && (effectiveTab == ArtifactsFilterTab.ALL || effectiveTab == ArtifactsFilterTab.ARTIFACTS)) {
                                    item(key = "section-artifacts") {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = tr("ARTIFACTS · ${visibleArtifacts.size}", "产物 · ${visibleArtifacts.size}"),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    letterSpacing = 0.5.sp,
                                                ),
                                                color = colors.inkSecondary,
                                                modifier = Modifier.padding(horizontal = 4.dp),
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = colors.surfaceSheetGroup,
                                                border = BorderStroke(1.dp, colors.cardBorder),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(modifier = Modifier.fillMaxWidth()) {
                                                    visibleArtifacts.forEachIndexed { index, artifact ->
                                                        val badgeTint = artifactCapsuleTint(artifact.kind, colors)
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .defaultMinSize(minHeight = 54.dp)
                                                                .clickable {
                                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    coordinator.reviewStore.selectArtifact(artifact.artifactPath)
                                                                    drilldownTarget = ArtifactsDrilldownTarget.Artifact(artifact)
                                                                }
                                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                        ) {
                                                            ArtifactsCapsuleIconBadge(
                                                                icon = artifactCapsuleIcon(artifact.kind),
                                                                tint = badgeTint,
                                                            )
                                                            Column(
                                                                modifier = Modifier.weight(1f),
                                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                            ) {
                                                                Text(
                                                                    text = artifact.title,
                                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                                    color = colors.inkReading,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                                Text(
                                                                    text = FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath),
                                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                                        fontFamily = FontFamily.Monospace,
                                                                    ),
                                                                    color = colors.inkSecondary,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                            Icon(
                                                                imageVector = Icons.Rounded.ChevronRight,
                                                                contentDescription = null,
                                                                tint = colors.inkMuted,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                        if (index < visibleArtifacts.lastIndex) {
                                                            HorizontalDivider(
                                                                color = colors.subtleDivider,
                                                                modifier = Modifier.padding(start = 60.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // 2. Changed Files Section
                                if (changedFilePaths.isNotEmpty() && (effectiveTab == ArtifactsFilterTab.ALL || effectiveTab == ArtifactsFilterTab.CHANGES)) {
                                    item(key = "section-changed-files") {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    text = tr("CHANGED FILES · ${changedFilePaths.size}", "变更文件 · ${changedFilePaths.size}"),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        letterSpacing = 0.5.sp,
                                                    ),
                                                    color = colors.inkSecondary,
                                                )
                                                if (totalAdditions > 0 || totalDeletions > 0) {
                                                    DiffCounterBadge(
                                                        additions = totalAdditions,
                                                        deletions = totalDeletions,
                                                    )
                                                }
                                                Spacer(modifier = Modifier.weight(1f))
                                                Surface(
                                                    onClick = {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onDismiss()
                                                        onOpenDiffReview()
                                                    },
                                                    shape = RoundedCornerShape(100.dp),
                                                    color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                                                    modifier = Modifier.testTag("btn-overview-open-diff-review"),
                                                ) {
                                                    Text(
                                                        text = tr("Review All", "全部审查"),
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.accentPeriwinkle,
                                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                                    )
                                                }
                                            }

                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = colors.surfaceSheetGroup,
                                                border = BorderStroke(1.dp, colors.cardBorder),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(modifier = Modifier.fillMaxWidth()) {
                                                    changedFilePaths.forEachIndexed { index, filePath ->
                                                        val matchingDiff = diffs.firstOrNull { it.filePath == filePath }
                                                        val displayPath = FilePatchDiff.cleanDisplayFilePath(filePath)
                                                        val lastSlash = displayPath.lastIndexOf('/')
                                                        val fileName = if (lastSlash >= 0) displayPath.substring(lastSlash + 1) else displayPath
                                                        val parentDir = if (lastSlash > 0) displayPath.substring(0, lastSlash) else ""

                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .defaultMinSize(minHeight = 54.dp)
                                                                .clickable {
                                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    drilldownTarget = ArtifactsDrilldownTarget.FileDiff(filePath)
                                                                }
                                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                        ) {
                                                            Surface(
                                                                shape = RoundedCornerShape(100.dp),
                                                                color = colors.statusDone.copy(alpha = 0.13f),
                                                                modifier = Modifier.size(width = 34.dp, height = 28.dp),
                                                            ) {
                                                                Box(contentAlignment = Alignment.Center) {
                                                                    AntigravityFileIcon(
                                                                        path = filePath,
                                                                        size = 16.dp,
                                                                    )
                                                                }
                                                            }
                                                            Column(
                                                                modifier = Modifier.weight(1f),
                                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                            ) {
                                                                Text(
                                                                    text = fileName,
                                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                                        fontFamily = FontFamily.Monospace,
                                                                        fontWeight = FontWeight.Medium,
                                                                    ),
                                                                    color = colors.inkReading,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                                if (parentDir.isNotBlank()) {
                                                                    Text(
                                                                        text = parentDir,
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = colors.inkSecondary,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                    )
                                                                }
                                                            }
                                                            if (matchingDiff != null && (matchingDiff.additions > 0 || matchingDiff.deletions > 0)) {
                                                                DiffCounterBadge(
                                                                    additions = matchingDiff.additions,
                                                                    deletions = matchingDiff.deletions,
                                                                )
                                                            }
                                                            Icon(
                                                                imageVector = Icons.Rounded.ChevronRight,
                                                                contentDescription = null,
                                                                tint = colors.inkMuted,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                        if (index < changedFilePaths.lastIndex) {
                                                            HorizontalDivider(
                                                                color = colors.subtleDivider,
                                                                modifier = Modifier.padding(start = 60.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // 3. Linked Pull Requests Section
                                if (linkedPrs.isNotEmpty() && (effectiveTab == ArtifactsFilterTab.ALL || effectiveTab == ArtifactsFilterTab.PULL_REQUESTS)) {
                                    item(key = "section-pull-requests") {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = tr("PULL REQUESTS · ${linkedPrs.size}", "拉取请求 · ${linkedPrs.size}"),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    letterSpacing = 0.5.sp,
                                                ),
                                                color = colors.inkSecondary,
                                                modifier = Modifier.padding(horizontal = 4.dp),
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = colors.surfaceSheetGroup,
                                                border = BorderStroke(1.dp, colors.cardBorder),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(modifier = Modifier.fillMaxWidth()) {
                                                    linkedPrs.forEachIndexed { index, rawPr ->
                                                        val pr = orchState.resolvedPullRequest(rawPr)
                                                        val state = pr.normalizedState
                                                        val dotColor = githubPrStateAccentColor(
                                                            normalizedState = state,
                                                            statusDone = colors.statusDone,
                                                            statusError = colors.statusError,
                                                            inkSecondary = colors.inkSecondary,
                                                        )
                                                        val subtitle = buildList {
                                                            if (pr.title.isNotBlank()) add(pr.title)
                                                            if (pr.checksStatus.isNotBlank()) {
                                                                add(tr("Checks: ${pr.checksStatus}", "检查：${pr.checksStatus}"))
                                                            }
                                                        }.joinToString(" · ")
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .defaultMinSize(minHeight = 56.dp)
                                                                .clickable {
                                                                    coordinator.markPullRequestOpenedExternally(pr)
                                                                    runCatching { uriHandler.openUri(pr.url) }
                                                                }
                                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                        ) {
                                                            ArtifactsCapsuleIconBadge(
                                                                icon = Icons.Rounded.DeviceHub,
                                                                tint = dotColor,
                                                            )
                                                            Column(
                                                                modifier = Modifier.weight(1f),
                                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                            ) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                                ) {
                                                                    Text(
                                                                        text = "#${pr.number}",
                                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                                        color = colors.inkReading,
                                                                        maxLines = 1,
                                                                    )
                                                                    if (state != "UNKNOWN") {
                                                                        Surface(
                                                                            shape = RoundedCornerShape(100.dp),
                                                                            color = dotColor.copy(alpha = 0.16f),
                                                                        ) {
                                                                            Text(
                                                                                text = state,
                                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                                    fontSize = 9.5.sp,
                                                                                    fontWeight = FontWeight.Bold,
                                                                                ),
                                                                                color = dotColor,
                                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                                            )
                                                                        }
                                                                    }
                                                                }
                                                                if (subtitle.isNotBlank()) {
                                                                    Text(
                                                                        text = subtitle,
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = colors.inkSecondary,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                    )
                                                                }
                                                            }
                                                            Surface(
                                                                shape = CircleShape,
                                                                color = colors.accentPeriwinkle.copy(alpha = 0.12f),
                                                                modifier = Modifier.size(30.dp),
                                                            ) {
                                                                Box(contentAlignment = Alignment.Center) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.OpenInNew,
                                                                        contentDescription = null,
                                                                        tint = colors.accentPeriwinkle,
                                                                        modifier = Modifier.size(14.dp),
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        if (index < linkedPrs.lastIndex) {
                                                            HorizontalDivider(
                                                                color = colors.subtleDivider,
                                                                modifier = Modifier.padding(start = 60.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtifactsCapsuleIconBadge(
    icon: ImageVector,
    tint: Color,
) {
    Surface(
        shape = RoundedCornerShape(100.dp),
        color = tint.copy(alpha = 0.14f),
        modifier = Modifier.size(width = 34.dp, height = 28.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

private fun artifactCapsuleIcon(kind: ArtifactKind): ImageVector = when (kind) {
    ArtifactKind.IMPLEMENTATION_PLAN -> Icons.Rounded.Description
    ArtifactKind.WALKTHROUGH -> Icons.Rounded.Description
    ArtifactKind.TASK_LIST -> Icons.Rounded.CheckCircle
    ArtifactKind.GENERATIVE_UI_HTML -> Icons.Rounded.AutoAwesome
    ArtifactKind.URL_BOOKMARK -> Icons.Rounded.Public
    ArtifactKind.PDF_DOCUMENT -> Icons.Rounded.Description
    ArtifactKind.JUPYTER_NOTEBOOK -> Icons.Rounded.Code
    ArtifactKind.IMAGE_ASSET -> Icons.Rounded.Image
    ArtifactKind.VIDEO_ASSET -> Icons.Rounded.SmartDisplay
    ArtifactKind.UNKNOWN -> Icons.Rounded.Description
}

private fun artifactCapsuleTint(
    kind: ArtifactKind,
    colors: dev.antigravity.android.core.ui.theme.AntigravityExtendedColors,
): Color = when (kind) {
    ArtifactKind.IMPLEMENTATION_PLAN,
    ArtifactKind.WALKTHROUGH,
    ArtifactKind.PDF_DOCUMENT,
    ArtifactKind.UNKNOWN,
    -> colors.accentPeriwinkle
    ArtifactKind.TASK_LIST -> colors.capsuleTeal
    ArtifactKind.GENERATIVE_UI_HTML,
    ArtifactKind.JUPYTER_NOTEBOOK,
    -> colors.capsuleIndigo
    ArtifactKind.URL_BOOKMARK -> colors.statusWaiting
    ArtifactKind.IMAGE_ASSET,
    ArtifactKind.VIDEO_ASSET,
    -> if (colors.isDark) Color(0xFFA371F7) else Color(0xFF8250DF)
}

/**
 * Multi-turn `/btw` Read-Only Side Question sheet with "Insert into main conversation".
 */
@Composable
fun SideQuestionSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val activeCascadeId = chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    LaunchedEffect(activeCascadeId) {
        coordinator.orchestrationStore.openSideQuestion(activeCascadeId)
    }

    var draft by remember { mutableStateOf("") }
    val thread = orchState.sideQuestionThread
    val isLiveDesktopUnsupported = !coordinator.isVerificationMode

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-side-question"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forum,
                        contentDescription = null,
                        tint = colors.accentPeriwinkle,
                    )
                    Text(
                        text = tr("/btw Side Question", "/btw 旁路提问"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.inkReading,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(tr("Done", "完成"), color = colors.accentPeriwinkle)
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceObsidian,
            ) {
                Text(
                    text = tr(
                        "Read-only side thread · Keeps main conversation context clean",
                        "只读旁路对话 · 保持主对话上下文整洁",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            val sideScrollState = rememberScrollState()
            val isSideContentOccludedBelow by rememberIsScrollStateContentOccludedBelow(sideScrollState)
            LaunchedEffect(thread.messages.size) {
                if (thread.messages.isNotEmpty()) {
                    withFrameNanos { }
                    sideScrollState.animateScrollTo(sideScrollState.maxValue)
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(sideScrollState)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (thread.messages.isEmpty()) {
                        Text(
                            text = tr(
                                "Ask a quick /btw question to inspect code or clarify edge cases without interrupting the active agent turn.",
                                "快速发起 /btw 旁路提问，在不中断当前智能体执行的情况下查看代码或确认细节。",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    } else {
                        thread.messages.forEach { msg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (msg.isUser) colors.accentPeriwinkle else colors.surfaceCard,
                                    border = if (msg.isUser) null else BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier.widthIn(max = 310.dp),
                                ) {
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                        color = if (msg.isUser) colors.inkOnPrimaryCta else colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                AntigravityScrollToBottomOverlay(
                    visible = isSideContentOccludedBelow && thread.messages.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            sideScrollState.animateScrollTo(sideScrollState.maxValue)
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    contentDescription = tr("Scroll to bottom", "滚动到底部"),
                    testTag = "btn-side-question-scroll-to-bottom",
                )
            }

            if (thread.messages.any { !it.isUser }) {
                Button(
                    onClick = {
                        val snippet = coordinator.orchestrationStore.insertSideQuestionIntoMain()
                        if (!snippet.isNullOrBlank()) {
                            coordinator.chatStore.setDraftInputText(snippet)
                        }
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-insert-btw-into-main"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(tr("Insert into main conversation", "插入主对话"), style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceObsidian)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                        if (draft.isEmpty()) {
                            Text(
                                text = if (isLiveDesktopUnsupported) {
                                    tr("/btw side questions are not supported by Antigravity Desktop yet.", "Antigravity 桌面端暂不支持 /btw 旁路提问。")
                                } else {
                                    tr("Ask a side question...", "输入旁路问题...")
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { if (!isLiveDesktopUnsupported) draft = it },
                            enabled = !isLiveDesktopUnsupported,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = colors.inkReading,
                            ),
                            cursorBrush = SolidColor(colors.accentPeriwinkle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input-side-question"),
                        )
                    }
                }
                Surface(
                    onClick = {
                        if (isLiveDesktopUnsupported) return@Surface
                        val text = draft.trim()
                        if (text.isNotEmpty()) {
                            draft = ""
                            scope.launch {
                                val client = coordinator.connectionStore.activeClient()
                                coordinator.orchestrationStore.sendSideQuestion(
                                    client = client,
                                    prompt = text,
                                    cascadeId = activeCascadeId,
                                )
                            }
                        }
                    },
                    enabled = !isLiveDesktopUnsupported && draft.isNotBlank(),
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("btn-send-side-question"),
                    shape = CircleShape,
                    color = if (!isLiveDesktopUnsupported && draft.isNotBlank()) colors.accentPeriwinkle else colors.surfaceElevated,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = tr("Send side question", "发送旁路问题"),
                            tint = if (!isLiveDesktopUnsupported && draft.isNotBlank()) colors.inkOnPrimaryCta else colors.inkMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * `/swarm` Agent Swarm Board Sheet surfacing Specialist Roster, `@member` filter pills, and posts.
 */
@Composable
fun SwarmBoardSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val board = orchState.swarmBoard
    val memberFilter = orchState.swarmMemberFilter

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-swarm-board"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeviceHub,
                        contentDescription = null,
                        tint = colors.accentPeriwinkle,
                    )
                    Text(
                        text = board?.title ?: tr("Agent Swarm Board", "智能体协作群看板"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(tr("Done", "完成"), color = colors.accentPeriwinkle)
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (board == null) {
                    Text(
                        text = tr("No active Agent Swarm board in this conversation.", "此对话中暂无活跃的智能体协作群看板。"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                    )
                } else {
                    SectionHeaderLabel(title = tr("SWARM ROSTER", "协作群成员"), count = board.members.size)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AntigravityChip(
                            label = tr("All", "全部"),
                            selected = memberFilter == null,
                            onClick = { coordinator.orchestrationStore.setSwarmMemberFilter(null) },
                        )
                        board.members.forEach { member ->
                            val isSelected = memberFilter == member.name
                            AntigravityChip(
                                label = "@${member.name} · ${member.role}",
                                selected = isSelected,
                                leadingDotColor = colors.statusColorFor(member.status),
                                onClick = {
                                    coordinator.orchestrationStore.setSwarmMemberFilter(
                                        if (isSelected) null else member.name,
                                    )
                                },
                                modifier = Modifier.testTag("swarm-member-${member.name}"),
                            )
                        }
                    }

                    val filteredPosts = board.posts.filter { post ->
                        memberFilter == null ||
                            post.author.equals(memberFilter, ignoreCase = true) ||
                            post.body.contains("@$memberFilter", ignoreCase = true)
                    }

                    SectionHeaderLabel(title = tr("DISCUSSION BOARD", "讨论区"), count = filteredPosts.size)
                    if (filteredPosts.isEmpty()) {
                        Text(
                            text = tr("No swarm posts matching @$memberFilter.", "没有匹配 @$memberFilter 的讨论记录。"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    } else {
                        filteredPosts.forEach { post ->
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "@${post.author} · #${post.channel}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = colors.accentPeriwinkle,
                                    )
                                    Text(
                                        text = post.timestampLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = post.body,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                    color = colors.inkReading,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

