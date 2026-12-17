package dev.antigravity.android.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityRunningArcIndicator
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RepoBranchInfo
import dev.antigravity.shared.model.RepoBranchesSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Branch & Worktree picker sheet for the Home composer (`v2-ds-branch`, `v2-and-branch-picker`,
 * `v2-and-branch-more`, `v2-and-branch-search`).
 *
 * - Renders cached branches immediately on open (6 skeleton rows when nothing is cached yet).
 * - Refreshes the selected repository on demand via `GetRepoInfos` with periodic refresh while open.
 * - Filters client-side with match highlighting and reveals chunks of 50 rows lazily while scrolling.
 * - Pins the `New worktree` switch at the bottom so it combines cleanly with any branch.
 */
@Composable
fun HomeBranchPickerSheet(
    coordinator: AntigravityCoreCoordinator,
    project: ProjectWorkspace,
    initialSelectedBranch: String,
    initialCreateNewWorktree: Boolean,
    onSelect: (branchName: String, createNewWorktree: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val isCloudProject = project.runtime == ProjectRuntimeTarget.CLOUD ||
        AntigravityCloudDetector.isCloudWorkspaceUri(project.workspaceUri)

    val instanceUuid = remember(project.originInstanceUuid, connectionState.selectedHostScope) {
        project.originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() }
            ?: (connectionState.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
    }

    val cacheKey = remember(project.workspaceUri, instanceUuid) {
        RepoBranchesSnapshot.cacheKey(project.workspaceUri, instanceUuid)
    }

    val cachedSnapshot = workspaceState.repoBranchesByKey[cacheKey]
        ?: workspaceState.repoBranchesByKey[RepoBranchesSnapshot.cacheKey(project.workspaceUri, null)]
    val isInitialLoading = !isCloudProject &&
        cachedSnapshot == null &&
        cacheKey in workspaceState.loadingRepoBranchKeys
    val isRefreshingInBackground = !isCloudProject &&
        cacheKey in workspaceState.refreshingRepoBranchKeys
    val branchLoadError = if (isCloudProject) null else workspaceState.repoBranchErrorByKey[cacheKey]

    var searchQuery by rememberSaveable(project.id) { mutableStateOf("") }
    var createNewWorktree by rememberSaveable(project.id) { mutableStateOf(initialCreateNewWorktree) }
    var visibleLimit by remember(project.id) { mutableIntStateOf(RepoBranchesSnapshot.CLIENT_PAGE_SIZE) }
    var isExpanded by remember(project.id) { mutableStateOf(false) }

    val allOrderedBranches = remember(cachedSnapshot, project.activeBranch, project.worktrees) {
        if (cachedSnapshot != null && cachedSnapshot.branches.isNotEmpty()) {
            cachedSnapshot.orderedBranches(defaultBranchHint = project.defaultBranchName)
        } else {
            val seen = linkedSetOf<String>()
            buildList {
                val active = project.defaultBranchName.trim()
                if (active.isNotEmpty() && seen.add(active)) {
                    add(RepoBranchInfo(name = active, isCurrentBranch = true))
                }
                for (name in project.worktrees) {
                    val cleaned = name.trim()
                    if (cleaned.isNotEmpty() &&
                        cleaned != ProjectWorkspace.NEW_WORKTREE_OPTION &&
                        cleaned != "Repo default" &&
                        seen.add(cleaned)
                    ) {
                        add(RepoBranchInfo(name = cleaned, isCurrentBranch = false))
                    }
                }
            }
        }
    }

    val trimmedQuery = remember(searchQuery) { searchQuery.trim() }
    val filteredBranches = remember(allOrderedBranches, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            allOrderedBranches
        } else {
            allOrderedBranches.filter { branch ->
                branch.name.contains(trimmedQuery, ignoreCase = true) ||
                    (branch.displayWorktreePath?.contains(trimmedQuery, ignoreCase = true) == true)
            }
        }
    }
    val displayedBranches = remember(filteredBranches, visibleLimit) {
        if (filteredBranches.size <= visibleLimit) {
            filteredBranches
        } else {
            filteredBranches.take(visibleLimit)
        }
    }
    val hasMoreChunks = visibleLimit < filteredBranches.size
    val totalCount = allOrderedBranches.size

    val listState = rememberLazyListState()

    LaunchedEffect(trimmedQuery) {
        visibleLimit = RepoBranchesSnapshot.CLIENT_PAGE_SIZE
        if (trimmedQuery.isNotEmpty() && !isExpanded) {
            isExpanded = true
        }
    }

    // Expand sheet height when user starts scrolling and reveal the next 50-row chunk 10 rows before end.
    LaunchedEffect(listState, filteredBranches.size, hasMoreChunks) {
        snapshotFlow {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            Pair(listState.isScrollInProgress || listState.firstVisibleItemIndex > 0, lastVisible)
        }
            .distinctUntilChanged()
            .collect { (scrolled, lastVisibleIndex) ->
                if (scrolled && !isExpanded) {
                    isExpanded = true
                }
                if (hasMoreChunks &&
                    lastVisibleIndex >= (displayedBranches.size - RepoBranchesSnapshot.CLIENT_PREFETCH_THRESHOLD).coerceAtLeast(0)
                ) {
                    if (!coordinator.isVerificationMode) {
                        delay(90L)
                    }
                    visibleLimit = (visibleLimit + RepoBranchesSnapshot.CLIENT_PAGE_SIZE)
                        .coerceAtMost(filteredBranches.size)
                }
            }
    }

    // Defer live background refresh past sheet presentation spring settle (~450ms), then refresh periodically while open.
    LaunchedEffect(project.workspaceUri, instanceUuid, isCloudProject, coordinator.isVerificationMode) {
        if (!isCloudProject && project.workspaceUri.isNotBlank() && !coordinator.isVerificationMode) {
            delay(450L)
            coordinator.startPeriodicRepoBranchRefresh(
                repoUri = project.workspaceUri,
                instanceUuidOverride = instanceUuid,
                intervalMs = RepoBranchesSnapshot.DEFAULT_SHEET_REFRESH_INTERVAL_MS,
                immediateIfStale = true,
            )
        }
    }
    DisposableEffect(project.workspaceUri, instanceUuid, isCloudProject, coordinator.isVerificationMode) {
        onDispose {
            if (!isCloudProject && project.workspaceUri.isNotBlank() && !coordinator.isVerificationMode) {
                coordinator.startPeriodicRepoBranchRefresh(
                    repoUri = project.workspaceUri,
                    instanceUuidOverride = instanceUuid,
                    intervalMs = RepoBranchesSnapshot.DEFAULT_PERIODIC_REFRESH_INTERVAL_MS,
                    immediateIfStale = false,
                )
            }
        }
    }

    val sheetHeightFraction by animateFloatAsState(
        targetValue = if (isExpanded) 0.88f else 0.58f,
        label = "branch-picker-sheet-height",
    )

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = colors.monochromeCtaForeground,
        checkedTrackColor = colors.switchActiveTrack,
        checkedBorderColor = colors.switchActiveTrack,
        uncheckedThumbColor = colors.inkSecondary,
        uncheckedTrackColor = colors.surfaceWell,
        uncheckedBorderColor = colors.cardBorder,
    )

    val searchPlaceholder = if (totalCount > 0) {
        tr("Search $totalCount branches", "搜索 $totalCount 个分支")
    } else {
        tr("Search branches", "搜索分支")
    }
    val inAnotherWorktreePrefix = tr("In another worktree", "已在其他 Worktree")

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier,
        containerColor = colors.surfaceSheetContainer,
        sheetModifier = Modifier
            // Cap (not force) the height so short lists hug their content and the scrim stays tappable.
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * sheetHeightFraction)
            .imePadding()
            .testTag("home-branch-picker-sheet"),
        scrimTestTag = "home-branch-picker-scrim",
        shadowElevation = 0.dp,
    ) {
        AntigravityMaterialSearchBarPill(
            query = searchQuery,
            onQueryChange = { next ->
                searchQuery = next
                if (next.isNotEmpty()) isExpanded = true
            },
            placeholder = searchPlaceholder,
            inputTestTag = "branch-picker-search-input",
            onBackClick = null,
            modifier = Modifier
                .padding(horizontal = spacing.s16)
                .padding(bottom = spacing.s10),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16)
                .padding(bottom = spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            Icon(
                imageVector = if (isCloudProject) Icons.Rounded.Cloud else Icons.Rounded.Folder,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = project.name,
                style = style.typography.labelLarge,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .testTag("branch-picker-list"),
            contentPadding = PaddingValues(bottom = spacing.s8),
        ) {
            if (isInitialLoading) {
                items(count = 6, key = { idx -> "skeleton-$idx" }) { idx ->
                    BranchPickerSkeletonRow(index = idx)
                }
            } else if (filteredBranches.isEmpty()) {
                item(key = "empty-state") {
                    if (branchLoadError != null && trimmedQuery.isEmpty()) {
                        BranchPickerRetryRow(
                            onRetry = {
                                scope.launch {
                                    coordinator.refreshRepoBranches(
                                        repoUri = project.workspaceUri,
                                        instanceUuidOverride = instanceUuid,
                                        forceRefresh = true,
                                    )
                                }
                            },
                        )
                    } else {
                        Text(
                            text = if (trimmedQuery.isEmpty()) {
                                tr("No branches found", "未找到分支")
                            } else {
                                tr("No branch matches \"$trimmedQuery\"", "未找到匹配「$trimmedQuery」的分支")
                            },
                            style = style.typography.bodyMedium,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.s20, vertical = spacing.s24)
                                .testTag("branch-picker-empty-state"),
                        )
                    }
                }
            } else {
                items(
                    items = displayedBranches,
                    key = { it.name },
                ) { branch ->
                    val isSelected = branch.name == initialSelectedBranch
                    val isDisabled = branch.isCheckedOutInAnotherWorktree && !createNewWorktree
                    BranchPickerRow(
                        branch = branch,
                        isSelected = isSelected,
                        isDisabled = isDisabled,
                        highlightQuery = trimmedQuery,
                        inAnotherWorktreePrefix = inAnotherWorktreePrefix,
                        onClick = { onSelect(branch.name, createNewWorktree) },
                    )
                }

                if (hasMoreChunks) {
                    item(key = "loading-more") {
                        BranchPickerInlineStatusRow(
                            label = tr("Loading more...", "加载更多..."),
                            testTag = "branch-picker-loading-more",
                        )
                    }
                } else if (isRefreshingInBackground && trimmedQuery.isNotEmpty()) {
                    item(key = "searching-all") {
                        BranchPickerInlineStatusRow(
                            label = tr("Searching all $totalCount branches...", "正在搜索全部 $totalCount 个分支..."),
                            testTag = "branch-picker-searching-all",
                        )
                    }
                } else if (branchLoadError != null) {
                    item(key = "retry-error") {
                        BranchPickerRetryRow(
                            onRetry = {
                                scope.launch {
                                    coordinator.refreshRepoBranches(
                                        repoUri = project.workspaceUri,
                                        instanceUuidOverride = instanceUuid,
                                        forceRefresh = true,
                                    )
                                }
                            },
                        )
                    }
                } else if (trimmedQuery.isEmpty() && totalCount > 0) {
                    item(key = "end-footer") {
                        Text(
                            text = tr("All $totalCount branches", "共 $totalCount 个分支"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = spacing.s14)
                                .testTag("branch-picker-end-footer"),
                        )
                    }
                }
            }
        }

        if (!isCloudProject) {
            HorizontalDivider(
                thickness = style.metrics.dividerThickness,
                color = colors.cardBorder,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .clickable(role = Role.Switch) {
                        createNewWorktree = !createNewWorktree
                    }
                    .padding(horizontal = spacing.s16, vertical = spacing.s12)
                    .testTag("home-branch-new-worktree-row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = tr("New worktree", "新建 Worktree"),
                        style = style.typography.titleSmall,
                        color = colors.inkReading,
                        maxLines = 1,
                    )
                    Text(
                        text = tr("Keeps your checkout untouched", "保持当前工作区不变"),
                        style = style.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = createNewWorktree,
                    onCheckedChange = { createNewWorktree = it },
                    colors = switchColors,
                    modifier = Modifier.testTag("home-branch-new-worktree-toggle"),
                )
            }
        } else {
            Spacer(modifier = Modifier.navigationBarsPadding().height(spacing.s8))
        }
    }
}

@Composable
private fun BranchPickerRow(
    branch: RepoBranchInfo,
    isSelected: Boolean,
    isDisabled: Boolean,
    highlightQuery: String,
    inAnotherWorktreePrefix: String,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    val annotatedName = remember(branch.name, branch.prefixSegment, highlightQuery, isDisabled, colors.inkReading, colors.inkSecondary) {
        buildBranchDisplayText(
            branch = branch,
            highlightQuery = highlightQuery,
            isDisabled = isDisabled,
            inkReading = colors.inkReading,
            inkSecondary = colors.inkSecondary,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = !isDisabled, onClick = onClick)
            .semantics { selected = isSelected }
            .padding(horizontal = spacing.s16, vertical = spacing.s12)
            .testTag("home-branch-option-${branch.name}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        Icon(
            imageVector = Icons.Rounded.AccountTree,
            contentDescription = null,
            tint = colors.inkSecondary.copy(alpha = if (isDisabled) 0.45f else 0.85f),
            modifier = Modifier.size(16.dp),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = annotatedName,
                style = style.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (branch.isCheckedOutInAnotherWorktree) {
                val path = branch.displayWorktreePath
                val subtitle = if (!path.isNullOrEmpty()) "$inAnotherWorktreePrefix · $path" else inAnotherWorktreePrefix
                Text(
                    text = subtitle,
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary.copy(alpha = if (isDisabled) 0.72f else 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = colors.inkReading,
                modifier = Modifier.size(18.dp),
            )
        } else if (!branch.lastCommitAgeLabel.isNullOrBlank()) {
            Text(
                text = branch.lastCommitAgeLabel.orEmpty(),
                style = style.typography.bodySmall,
                color = colors.inkSecondary.copy(alpha = if (isDisabled) 0.60f else 0.85f),
                maxLines = 1,
            )
        }
    }
}

private fun buildBranchDisplayText(
    branch: RepoBranchInfo,
    highlightQuery: String,
    isDisabled: Boolean,
    inkReading: Color,
    inkSecondary: Color,
): AnnotatedString = buildAnnotatedString {
    val name = branch.name
    if (highlightQuery.isNotEmpty()) {
        val baseColor = inkSecondary.copy(alpha = if (isDisabled) 0.55f else 0.85f)
        val matchColor = if (isDisabled) inkSecondary.copy(alpha = 0.85f) else inkReading
        var startIndex = 0
        while (startIndex < name.length) {
            val matchIndex = name.indexOf(highlightQuery, startIndex = startIndex, ignoreCase = true)
            if (matchIndex < 0) {
                withStyle(SpanStyle(color = baseColor)) {
                    append(name.substring(startIndex))
                }
                break
            }
            if (matchIndex > startIndex) {
                withStyle(SpanStyle(color = baseColor)) {
                    append(name.substring(startIndex, matchIndex))
                }
            }
            withStyle(SpanStyle(color = matchColor, fontWeight = FontWeight.SemiBold)) {
                append(name.substring(matchIndex, matchIndex + highlightQuery.length))
            }
            startIndex = matchIndex + highlightQuery.length
        }
    } else {
        val prefix = branch.prefixSegment
        val primaryColor = if (isDisabled) inkSecondary.copy(alpha = 0.68f) else inkReading
        val prefixColor = inkSecondary.copy(alpha = if (isDisabled) 0.55f else 0.82f)
        if (prefix != null) {
            withStyle(SpanStyle(color = prefixColor)) {
                append(prefix)
            }
            withStyle(SpanStyle(color = primaryColor)) {
                append(branch.shortBranchName)
            }
        } else {
            withStyle(SpanStyle(color = primaryColor)) {
                append(name)
            }
        }
    }
}

@Composable
private fun BranchPickerInlineStatusRow(
    label: String,
    testTag: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s16, vertical = spacing.s12)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        AntigravityRunningArcIndicator(size = style.metrics.progressRingInlineSize)
        Text(
            text = label,
            style = style.typography.bodyMedium,
            color = colors.inkSecondary,
        )
    }
}

@Composable
private fun BranchPickerRetryRow(
    onRetry: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s16, vertical = spacing.s12)
            .testTag("branch-picker-error-row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = tr("Couldn't load branches", "分支加载失败"),
            style = style.typography.bodyMedium,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = tr("Retry", "重试"),
            style = style.typography.labelLarge,
            color = colors.accentPeriwinkle,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRetry)
                .padding(horizontal = spacing.s10, vertical = spacing.s6)
                .testTag("branch-picker-retry-button"),
        )
    }
}

@Composable
private fun BranchPickerSkeletonRow(index: Int) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val widthDp = when (index % 6) {
        0 -> 88.dp
        1 -> 176.dp
        2 -> 148.dp
        3 -> 196.dp
        4 -> 132.dp
        else -> 160.dp
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s16, vertical = spacing.s14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(colors.surfaceWell),
        )
        Box(
            modifier = Modifier
                .width(widthDp)
                .height(14.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.surfaceWell),
        )
    }
}
