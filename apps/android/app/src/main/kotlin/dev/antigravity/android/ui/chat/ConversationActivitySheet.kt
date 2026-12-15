package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetGroupCard
import dev.antigravity.android.core.ui.components.statusColorFor
import dev.antigravity.android.core.ui.theme.AndroidDesignLanguage
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ActivityTaskKind
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationActivitySnapshot
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmBoardPost
import dev.antigravity.shared.model.SwarmMemberItem
import dev.antigravity.shared.protocol.CapabilitySupportState
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private sealed interface ActivitySheetRoute {
    data object Root : ActivitySheetRoute
    data class TaskDetail(val taskId: String) : ActivitySheetRoute
    data class WorkerDetail(val memberName: String) : ActivitySheetRoute
    data object DiscussionBoard : ActivitySheetRoute
}

/**
 * Compact Material 3 tonal capsule rendered in the chat top bar next to `MoreVert` (`⋮`)
 * whenever the active conversation has background tasks or an active `/swarm`.
 */
@Composable
fun ChatHeaderActivityCapsuleButton(
    snapshot: ConversationActivitySnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!snapshot.hasAnyActivity) return
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val designProfile = LocalAntigravityDesignProfile.current
    val hasWaiting = snapshot.waitingCount > 0
    val isRunning = snapshot.activeCount > 0

    val ringColor = when {
        hasWaiting -> colors.statusWaiting
        isRunning -> colors.accentPeriwinkle
        else -> colors.inkSecondary
    }
    val containerColor = when {
        hasWaiting -> colors.statusWaiting.copy(alpha = if (colors.isDark) 0.18f else 0.14f)
        designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> colors.surfaceElevated
        isRunning -> colorScheme.secondaryContainer
        else -> colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        hasWaiting -> colors.statusWaiting
        designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> colors.inkReading
        isRunning -> colorScheme.onSecondaryContainer
        else -> colorScheme.onSurface
    }
    val border = if (designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK) {
        BorderStroke(1.dp, colors.cardBorder)
    } else {
        null
    }

    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = AntigravityDesignTokens.MinTouchTarget,
                minHeight = AntigravityDesignTokens.MinTouchTarget,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = containerColor,
            border = border,
            modifier = Modifier
                .defaultMinSize(minHeight = 34.dp)
                .testTag("btn-chat-activity"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier.size(22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val trackColor = contentColor.copy(alpha = 0.2f)
                    val sweep = (snapshot.completionFraction.toFloat().coerceIn(0.08f, 1f)) * 360f
                    Canvas(modifier = Modifier.size(22.dp)) {
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    val countLabel = if (snapshot.badgeCount > 99) "99+" else snapshot.badgeCount.toString()
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (snapshot.badgeCount > 99) 8.sp else 10.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = contentColor,
                        maxLines = 1,
                    )
                }
                if (hasWaiting) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(colors.statusWaiting),
                    )
                }
            }
        }
    }
}

/**
 * Unified Android Material 3 Expressive / Material You partial-to-expanded Activity Sheet combining
 * Background Tasks (Shell / Subagent / Workflow) and `/swarm` Multi-Agent Collaboration with
 * in-sheet push navigation and Predictive Back support.
 */
@Composable
fun ConversationActivitySheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    initialTab: ConversationActivityTab? = null,
    initialTaskId: String? = null,
    rootTestTag: String = "sheet-activity-center",
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val designProfile = LocalAntigravityDesignProfile.current
    val language = LocalAppLanguage.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val activeSteps by remember(coordinator) {
        coordinator.chatState.map { it.activeSteps }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.activeSteps })

    val activeCascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId })

    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()

    var hostSupportsBackgroundControl by remember { mutableStateOf(coordinator.isVerificationMode) }
    LaunchedEffect(activeCascadeId, coordinator.isVerificationMode) {
        if (coordinator.isVerificationMode) {
            hostSupportsBackgroundControl = true
        } else {
            val client = coordinator.connectionStore.activeClient()
            hostSupportsBackgroundControl = client?.capabilityProfile()
                ?.supportState(HostCapability.BACKGROUND_TASK_CONTROL) == CapabilitySupportState.SUPPORTED
        }
    }

    val snapshot = remember(activeSteps, orchState.overview, orchState.swarmBoard, hostSupportsBackgroundControl) {
        ConversationActivitySnapshot.build(
            steps = activeSteps,
            overview = orchState.overview,
            fallbackSwarmBoard = orchState.swarmBoard,
            supportsStopSubagent = hostSupportsBackgroundControl,
            supportsCancelBackgroundTask = hostSupportsBackgroundControl,
        )
    }

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab ?: snapshot.defaultTab) }
    var route by remember(initialTaskId) {
        mutableStateOf<ActivitySheetRoute>(
            if (!initialTaskId.isNullOrBlank()) ActivitySheetRoute.TaskDetail(initialTaskId) else ActivitySheetRoute.Root,
        )
    }
    var isExpandedHeight by remember { mutableStateOf(false) }
    var isFinishedExpanded by remember {
        mutableStateOf(snapshot.activeTasks.isEmpty() || snapshot.finishedTasks.size <= 4)
    }
    var copiedKey by remember { mutableStateOf<String?>(null) }

    val effectiveTab = when {
        snapshot.showsTabSwitcher -> selectedTab
        snapshot.hasSwarm && !snapshot.hasTasks -> ConversationActivityTab.SWARM
        else -> ConversationActivityTab.TASKS
    }

    // Predictive Back: pop detail route back to list before dismissing the sheet.
    BackHandler(enabled = true) {
        if (route != ActivitySheetRoute.Root) {
            route = ActivitySheetRoute.Root
        } else {
            onDismiss()
        }
    }

    val sheetHeightFraction = if (isExpandedHeight) 0.92f else 0.62f

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier.testTag(rootTestTag),
        sheetModifier = Modifier.fillMaxHeight(sheetHeightFraction),
        enableBackHandler = false,
        showDragHandle = true,
    ) {
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                val isPush = targetState != ActivitySheetRoute.Root && initialState == ActivitySheetRoute.Root
                if (isPush) {
                    (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 6 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
                }
            },
            label = "activity-sheet-nav",
            modifier = Modifier.weight(1f),
        ) { currentRoute ->
            when (currentRoute) {
                ActivitySheetRoute.Root -> {
                    ActivityRootContent(
                        snapshot = snapshot,
                        effectiveTab = effectiveTab,
                        isExpandedHeight = isExpandedHeight,
                        isFinishedExpanded = isFinishedExpanded,
                        language = language,
                        isLegacyM2 = designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
                        onToggleExpand = { isExpandedHeight = !isExpandedHeight },
                        onDismiss = onDismiss,
                        onSelectTab = { selectedTab = it },
                        onToggleFinished = { isFinishedExpanded = !isFinishedExpanded },
                        onOpenTask = { route = ActivitySheetRoute.TaskDetail(it) },
                        onOpenWorker = { route = ActivitySheetRoute.WorkerDetail(it) },
                        onOpenBoard = { route = ActivitySheetRoute.DiscussionBoard },
                    )
                }

                is ActivitySheetRoute.TaskDetail -> {
                    val task = snapshot.tasks.firstOrNull { it.id == currentRoute.taskId }
                    ActivityTaskDetailContent(
                        task = task,
                        language = language,
                        copiedKey = copiedKey,
                        isLegacyM2 = designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
                        onBack = { route = ActivitySheetRoute.Root },
                        onToggleExpand = { isExpandedHeight = !isExpandedHeight },
                        onCopy = { key, text ->
                            clipboard.setText(AnnotatedString(text))
                            copiedKey = key
                            scope.launch {
                                delay(1_500)
                                if (copiedKey == key) copiedKey = null
                            }
                        },
                        onStop = { target ->
                            scope.launch {
                                val client = coordinator.connectionStore.activeClient()
                                val cid = activeCascadeId.ifBlank { "cas-rate-limiter" }
                                val subId = target.subagentId
                                val bgId = target.backgroundTaskId
                                when {
                                    !subId.isNullOrBlank() ->
                                        coordinator.orchestrationStore.stopSubagent(client, cid, subId)
                                    !bgId.isNullOrBlank() ->
                                        coordinator.orchestrationStore.cancelBackgroundTask(client, cid, bgId)
                                }
                            }
                        },
                    )
                }

                is ActivitySheetRoute.WorkerDetail -> {
                    val board = snapshot.swarmBoard
                    val member = board?.members?.firstOrNull { it.name == currentRoute.memberName }
                    ActivityWorkerDetailContent(
                        board = board,
                        member = member,
                        language = language,
                        isLegacyM2 = designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
                        onBack = { route = ActivitySheetRoute.Root },
                        onMentionInChat = { memberName ->
                            val existing = coordinator.chatState.value.draftInputText
                            val mention = "@$memberName "
                            val updated = when {
                                existing.isBlank() -> mention
                                existing.contains("@$memberName") -> existing
                                existing.endsWith(" ") -> existing + mention
                                else -> "$existing $mention"
                            }
                            coordinator.chatStore.setDraftInputText(updated)
                            onDismiss()
                        },
                    )
                }

                ActivitySheetRoute.DiscussionBoard -> {
                    ActivityDiscussionBoardContent(
                        board = snapshot.swarmBoard,
                        memberFilter = orchState.swarmMemberFilter,
                        language = language,
                        isLegacyM2 = designProfile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
                        onBack = { route = ActivitySheetRoute.Root },
                        onSelectMemberFilter = { coordinator.orchestrationStore.setSwarmMemberFilter(it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityRootContent(
    snapshot: ConversationActivitySnapshot,
    effectiveTab: ConversationActivityTab,
    isExpandedHeight: Boolean,
    isFinishedExpanded: Boolean,
    language: AppLanguage,
    isLegacyM2: Boolean,
    onToggleExpand: () -> Unit,
    onDismiss: () -> Unit,
    onSelectTab: (ConversationActivityTab) -> Unit,
    onToggleFinished: () -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenWorker: (String) -> Unit,
    onOpenBoard: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val title = when {
        snapshot.showsTabSwitcher -> tr("Activity", "协作与任务")
        effectiveTab == ConversationActivityTab.SWARM -> snapshot.swarmBoard?.title ?: tr("Agent Swarm", "多代理协作")
        else -> tr("Background tasks", "后台任务")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // M3 idiomatic left-aligned sheet header with expand + close 48dp IconButtons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-activity-expand"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = if (isExpandedHeight) tr("Compact sheet", "收起高度") else tr("Expand sheet", "展开弹窗"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-activity-close"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkReading,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // M3 Tonal Segmented Pill — shown ONLY when Swarm + Background Tasks coexist
        if (snapshot.showsTabSwitcher) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = CircleShape,
                color = if (isLegacyM2) colors.surfaceElevated else colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        ConversationActivityTab.TASKS to tr("Tasks (${snapshot.tasks.size})", "后台任务 (${snapshot.tasks.size})"),
                        ConversationActivityTab.SWARM to "Swarm (${snapshot.swarmMemberCount})",
                    ).forEach { (tab, label) ->
                        val selected = effectiveTab == tab
                        val activeBg = if (isLegacyM2) colors.accentPeriwinkle else colorScheme.secondaryContainer
                        val activeFg = if (isLegacyM2) colors.inkOnPrimaryCta else colorScheme.onSecondaryContainer
                        Surface(
                            onClick = { onSelectTab(tab) },
                            shape = CircleShape,
                            color = if (selected) activeBg else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp)
                                .testTag(if (tab == ConversationActivityTab.TASKS) "tab-activity-tasks" else "tab-activity-swarm"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = activeFg,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) activeFg else colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!snapshot.hasAnyActivity) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
                    .testTag("activity-empty-state"),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(colors.accentPeriwinkle.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(
                        text = tr("No background tasks yet", "暂无后台任务"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                    )
                    Text(
                        text = tr(
                            "Shell commands, subagents, workflows, and active Swarm workers in this conversation will appear here.",
                            "当前对话运行的终端命令、子代理、工作流与多代理协作状态会显示在这里。",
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (effectiveTab == ConversationActivityTab.SWARM) {
                    val board = snapshot.swarmBoard
                    if (board != null) {
                        if (board.members.isNotEmpty()) {
                            item(key = "swarm-workers-header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = tr("Specialists ${board.members.size}", "协作团队成员 ${board.members.size}"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkSecondary,
                                    )
                                    if (board.posts.isNotEmpty()) {
                                        TextButton(
                                            onClick = onOpenBoard,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("btn-swarm-open-board"),
                                        ) {
                                            Text(
                                                text = tr("Board (${board.posts.size})", "讨论板 (${board.posts.size})"),
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.accentPeriwinkle,
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.accentPeriwinkle,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            item(key = "swarm-workers-card") {
                                ActivityGroupCard(isLegacyM2 = isLegacyM2) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        board.members.forEachIndexed { idx, member ->
                                            SwarmWorkerListRow(
                                                member = member,
                                                onClick = { onOpenWorker(member.name) },
                                            )
                                            if (idx < board.members.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 54.dp),
                                                    color = colors.subtleDivider,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (board.posts.isNotEmpty()) {
                            item(key = "swarm-recent-posts-header") {
                                Text(
                                    text = tr("Recent discussion (${board.posts.size})", "最新讨论 (${board.posts.size})"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                )
                            }
                            items(board.posts.take(3), key = { "preview-${it.id}" }) { post ->
                                SwarmPostCard(post = post, isLegacyM2 = isLegacyM2)
                            }
                        }
                    }
                } else {
                    val waiting = snapshot.waitingTasks
                    val running = snapshot.runningTasks
                    val finished = snapshot.finishedTasks

                    if (waiting.isNotEmpty()) {
                        item(key = "tasks-waiting") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = tr("Needs attention ${waiting.size}", "等待审批 ${waiting.size}"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.statusWaiting,
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                )
                                ActivityTasksGroupCard(
                                    tasks = waiting,
                                    language = language,
                                    isLegacyM2 = isLegacyM2,
                                    onOpenTask = onOpenTask,
                                )
                            }
                        }
                    }

                    if (running.isNotEmpty()) {
                        item(key = "tasks-running") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = tr("Running ${running.size}", "运行中 ${running.size}"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                )
                                ActivityTasksGroupCard(
                                    tasks = running,
                                    language = language,
                                    isLegacyM2 = isLegacyM2,
                                    onOpenTask = onOpenTask,
                                )
                            }
                        }
                    }

                    if (finished.isNotEmpty()) {
                        item(key = "tasks-finished-header") {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onToggleFinished)
                                    .padding(horizontal = 2.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = tr("Finished ${finished.size}", "已完成 ${finished.size}"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                )
                                Icon(
                                    imageVector = if (isFinishedExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (isFinishedExpanded) {
                            item(key = "tasks-finished-card") {
                                ActivityTasksGroupCard(
                                    tasks = finished,
                                    language = language,
                                    isLegacyM2 = isLegacyM2,
                                    onOpenTask = onOpenTask,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityGroupCard(
    isLegacyM2: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    if (isLegacyM2) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceCard,
            border = BorderStroke(1.dp, colors.cardBorder),
            content = content,
        )
    } else {
        AntigravityMaterialSheetGroupCard(
            cornerRadius = 20.dp,
            content = content,
        )
    }
}

@Composable
private fun ActivityTasksGroupCard(
    tasks: List<ConversationActivityTask>,
    language: AppLanguage,
    isLegacyM2: Boolean,
    onOpenTask: (String) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    ActivityGroupCard(isLegacyM2 = isLegacyM2) {
        Column(modifier = Modifier.fillMaxWidth()) {
            tasks.forEachIndexed { idx, task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenTask(task.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("activity-task-row-${task.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TaskCircleIconBadge(task = task)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkReading,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = task.subtitleLine(language),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = if (task.isWaiting) colors.statusWaiting else colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (idx < tasks.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 54.dp),
                        color = colors.subtleDivider,
                    )
                }
            }
        }
    }
}

/**
 * Crisp 28dp circular semantic icon badge (`CircleShape`) matching iOS 28×28pt circle badges.
 */
@Composable
private fun TaskCircleIconBadge(task: ConversationActivityTask) {
    val colors = LocalAntigravityColors.current
    val icon: ImageVector = when {
        task.isWaiting -> Icons.Rounded.ErrorOutline
        task.kind == ActivityTaskKind.SHELL -> Icons.Rounded.Terminal
        task.kind == ActivityTaskKind.SUBAGENT -> Icons.Rounded.Hub
        task.kind == ActivityTaskKind.WORKFLOW -> Icons.Rounded.DeviceHub
        else -> Icons.Rounded.Bolt
    }
    val tint = when {
        task.isWaiting -> colors.statusWaiting
        task.isRunning -> colors.accentPeriwinkle
        task.status == CortexStepStatus.ERROR -> colors.statusError
        else -> colors.inkSecondary
    }
    val bgAlpha = if (task.isWaiting || task.isRunning || task.status == CortexStepStatus.ERROR) 0.14f else 0.10f

    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun SwarmWorkerListRow(
    member: SwarmMemberItem,
    onClick: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val tint = colors.statusColorFor(member.status)
    val isWaiting = member.status == CortexStepStatus.WAITING || member.status == CortexStepStatus.BLOCKED
    val statusText = when (member.status) {
        CortexStepStatus.DONE -> tr("Done", "已完成")
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> tr("Waiting", "待审批")
        CortexStepStatus.ERROR -> tr("Error", "出错")
        CortexStepStatus.CANCELLED -> tr("Stopped", "已停止")
        else -> tr("Working", "运行中")
    }
    val subtitle = member.currentTask?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "$statusText · $it" }
        ?: statusText

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("swarm-member-${member.name}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isWaiting) Icons.Rounded.ErrorOutline else Icons.Rounded.DeviceHub,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(15.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(tint),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "@${member.name}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                )
                if (member.role.isNotBlank()) {
                    Text(
                        text = "· ${member.role}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = if (isWaiting) colors.statusWaiting else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.inkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ActivityTaskDetailContent(
    task: ConversationActivityTask?,
    language: AppLanguage,
    copiedKey: String?,
    isLegacyM2: Boolean,
    onBack: () -> Unit,
    onToggleExpand: () -> Unit,
    onCopy: (key: String, text: String) -> Unit,
    onStop: (ConversationActivityTask) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("sheet-activity-task-detail"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-activity-back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("Back", "返回"),
                        tint = colors.inkReading,
                    )
                }
                Text(
                    text = task?.detailNavigationTitle(language) ?: tr("Details", "详情"),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (task != null) {
                    TaskStatusBadge(task = task)
                }
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = tr("Toggle sheet size", "切换高度"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        if (task == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr("This task is no longer available.", "该任务已不存在。"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "task-title") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            task.cwd?.takeIf { it.isNotBlank() }?.let { cwd ->
                                DetailMetadataChip(icon = Icons.Rounded.Folder, text = cwd, monospace = true)
                            }
                            task.modelLabel?.takeIf { it.isNotBlank() }?.let { model ->
                                DetailMetadataChip(icon = Icons.Rounded.AutoAwesome, text = model, monospace = false)
                            }
                            task.durationLabel?.takeIf { it.isNotBlank() }?.let { dur ->
                                DetailMetadataChip(icon = null, text = dur, monospace = true)
                            }
                        }
                    }
                }

                val waitingTitle = task.waitingApprovalTitle
                if (task.isWaiting && !waitingTitle.isNullOrBlank()) {
                    item(key = "task-waiting-note") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.statusWaiting.copy(alpha = 0.12f),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = colors.statusWaiting,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = waitingTitle,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                    ),
                                    color = colors.inkReading,
                                )
                            }
                        }
                    }
                }

                val commandText = task.commandText
                if (!commandText.isNullOrBlank()) {
                    item(key = "task-command") {
                        CodeSectionCard(
                            title = if (task.kind == ActivityTaskKind.WORKFLOW) tr("Script", "编排脚本") else tr("Command", "命令"),
                            copyKey = "cmd-${task.id}",
                            rawText = commandText,
                            isHighlightedShell = task.kind == ActivityTaskKind.SHELL || task.kind == ActivityTaskKind.BACKGROUND,
                            copiedKey = copiedKey,
                            isLegacyM2 = isLegacyM2,
                            onCopy = onCopy,
                        )
                    }
                }

                item(key = "task-output") {
                    val outputFallback = if (task.isRunning) {
                        tr("Running… output will update as the command progresses.", "运行中… 输出将在执行过程中同步更新。")
                    } else {
                        tr("No output captured.", "暂无捕获输出。")
                    }
                    CodeSectionCard(
                        title = tr("Output", "输出"),
                        copyKey = "out-${task.id}",
                        rawText = task.outputText ?: outputFallback,
                        isHighlightedShell = false,
                        copiedKey = copiedKey,
                        isLegacyM2 = isLegacyM2,
                        isPlaceholder = task.outputText == null,
                        onCopy = onCopy,
                    )
                }

                if (task.canStop) {
                    item(key = "task-stop-cta") {
                        Button(
                            onClick = { onStop(task) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("btn-activity-stop-task"),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.statusError.copy(alpha = 0.14f),
                                contentColor = colors.statusError,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tr("Stop Task", "停止任务"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityWorkerDetailContent(
    board: SwarmBoardPayload?,
    member: SwarmMemberItem?,
    language: AppLanguage,
    isLegacyM2: Boolean,
    onBack: () -> Unit,
    onMentionInChat: (String) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("sheet-swarm-worker-detail"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-activity-back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("Back", "返回"),
                        tint = colors.inkReading,
                    )
                }
                Text(
                    text = member?.let { "@${it.name}" } ?: tr("Specialist", "成员详情"),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (member != null) {
                val tint = colors.statusColorFor(member.status)
                val statusLabel = when (member.status) {
                    CortexStepStatus.DONE -> tr("Done", "已完成")
                    CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> tr("Waiting", "待审批")
                    CortexStepStatus.ERROR -> tr("Error", "出错")
                    else -> tr("Working", "运行中")
                }
                Surface(
                    shape = CircleShape,
                    color = tint.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = tint,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        if (board == null || member == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr("Specialist not found.", "未找到该协作团队成员。"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary,
                )
            }
        } else {
            val relatedPosts = remember(board.posts, member.name) {
                board.posts.filter { post ->
                    post.author.equals(member.name, ignoreCase = true) ||
                        post.body.contains("@${member.name}", ignoreCase = true)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (member.role.isNotBlank()) {
                    item(key = "worker-role") {
                        Text(
                            text = member.role,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                    }
                }

                member.currentTask?.trim()?.takeIf { it.isNotEmpty() }?.let { taskText ->
                    item(key = "worker-assignment") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = tr("Assignment", "当前分配"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkSecondary,
                            )
                            ActivityGroupCard(isLegacyM2 = isLegacyM2) {
                                Text(
                                    text = taskText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkReading,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    }
                }

                item(key = "worker-posts-header") {
                    Text(
                        text = tr("Board Posts (${relatedPosts.size})", "相关讨论 (${relatedPosts.size})"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkSecondary,
                    )
                }

                if (relatedPosts.isEmpty()) {
                    item(key = "worker-posts-empty") {
                        ActivityGroupCard(isLegacyM2 = isLegacyM2) {
                            Text(
                                text = tr(
                                    "No board posts mentioning @${member.name} yet.",
                                    "暂无涉及 @${member.name} 的讨论记录。",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                } else {
                    items(relatedPosts, key = { "worker-post-${it.id}" }) { post ->
                        SwarmPostCard(post = post, isLegacyM2 = isLegacyM2)
                    }
                }

                item(key = "worker-mention-cta") {
                    Button(
                        onClick = { onMentionInChat(member.name) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn-swarm-mention-${member.name}"),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPeriwinkle,
                            contentColor = colors.inkOnPrimaryCta,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AlternateEmail,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("Message @${member.name} in Chat", "在主对话中 @${member.name}"),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityDiscussionBoardContent(
    board: SwarmBoardPayload?,
    memberFilter: String?,
    language: AppLanguage,
    isLegacyM2: Boolean,
    onBack: () -> Unit,
    onSelectMemberFilter: (String?) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val filteredPosts = remember(board?.posts, memberFilter) {
        (board?.posts ?: emptyList()).filter { post ->
            memberFilter == null ||
                post.author.equals(memberFilter, ignoreCase = true) ||
                post.body.contains("@$memberFilter", ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("sheet-swarm-discussion-board"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(AntigravityDesignTokens.MinTouchTarget)
                    .testTag("btn-activity-back"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = tr("Back", "返回"),
                    tint = colors.inkReading,
                )
            }
            Text(
                text = tr("Discussion Board", "共享讨论板"),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.inkReading,
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (board != null && board.members.isNotEmpty()) {
                item(key = "board-filter-strip") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BoardFilterCapsule(
                            label = tr("All", "全部"),
                            selected = memberFilter == null,
                            dotColor = null,
                            onClick = { onSelectMemberFilter(null) },
                        )
                        board.members.forEach { member ->
                            val isSelected = memberFilter == member.name
                            BoardFilterCapsule(
                                label = "@${member.name}",
                                selected = isSelected,
                                dotColor = colors.statusColorFor(member.status),
                                onClick = { onSelectMemberFilter(if (isSelected) null else member.name) },
                            )
                        }
                    }
                }
            }

            if (filteredPosts.isEmpty()) {
                item(key = "board-empty") {
                    Text(
                        text = if (memberFilter != null) {
                            tr("No swarm posts matching @$memberFilter.", "没有匹配 @$memberFilter 的讨论记录。")
                        } else {
                            tr("No board posts yet.", "暂无讨论记录。")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                    )
                }
            } else {
                itemsIndexed(filteredPosts, key = { idx, p -> "board-post-$idx-${p.id}" }) { _, post ->
                    SwarmPostCard(post = post, isLegacyM2 = isLegacyM2)
                }
            }
        }
    }
}

@Composable
private fun SwarmPostCard(
    post: SwarmBoardPost,
    isLegacyM2: Boolean,
) {
    val colors = LocalAntigravityColors.current
    val mentions = remember(post.body) { ConversationActivitySnapshot.extractMentions(post.body) }
    ActivityGroupCard(isLegacyM2 = isLegacyM2) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "@${post.author}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.accentPeriwinkle,
                    )
                    if (mentions.isNotEmpty()) {
                        Text(
                            text = "→ " + mentions.joinToString(" ") { "@$it" },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (post.timestampLabel.isNotBlank()) {
                    Text(
                        text = post.timestampLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                    )
                }
            }
            Text(
                text = post.body,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = colors.inkReading,
            )
        }
    }
}

@Composable
private fun BoardFilterCapsule(
    label: String,
    selected: Boolean,
    dotColor: Color?,
    onClick: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val bg = if (selected) colors.accentPeriwinkle else colorScheme.surfaceContainerHigh
    val fg = if (selected) colors.inkOnPrimaryCta else colors.inkReading

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (selected) colors.inkOnPrimaryCta else dotColor),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (dotColor != null) FontFamily.Monospace else FontFamily.Default,
                ),
                color = fg,
            )
        }
    }
}

@Composable
private fun TaskStatusBadge(task: ConversationActivityTask) {
    val colors = LocalAntigravityColors.current
    val tint = when {
        task.isWaiting -> colors.statusWaiting
        task.isRunning -> colors.accentPeriwinkle
        task.status == CortexStepStatus.ERROR -> colors.statusError
        else -> colors.statusDone
    }
    val exitCode = task.exitCode
    val label = when {
        task.isWaiting -> tr("Waiting", "待审批")
        task.isRunning -> task.durationLabel ?: tr("Running", "运行中")
        exitCode != null -> "exit $exitCode"
        task.status == CortexStepStatus.ERROR -> tr("Failed", "失败")
        task.status == CortexStepStatus.CANCELLED -> tr("Stopped", "已停止")
        else -> tr("Done", "已完成")
    }
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
            ),
            color = tint,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DetailMetadataChip(
    icon: ImageVector?,
    text: String,
    monospace: Boolean,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CodeSectionCard(
    title: String,
    copyKey: String,
    rawText: String,
    isHighlightedShell: Boolean,
    copiedKey: String?,
    isLegacyM2: Boolean,
    isPlaceholder: Boolean = false,
    onCopy: (key: String, text: String) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val isCopied = copiedKey == copyKey

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.inkSecondary,
            )
            if (!isPlaceholder) {
                IconButton(
                    onClick = { onCopy(copyKey, rawText) },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("btn-copy-$copyKey"),
                ) {
                    Icon(
                        imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = tr("Copy $title", "复制$title"),
                        tint = if (isCopied) colors.statusDone else colors.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        ActivityGroupCard(isLegacyM2 = isLegacyM2) {
            SelectionContainer {
                if (isHighlightedShell) {
                    val highlighted = remember(rawText, colors.isDark) {
                        highlightShellCommand(rawText, isDark = colors.isDark)
                    }
                    Text(
                        text = highlighted,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                        ),
                        color = colors.inkReading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                    )
                } else {
                    Text(
                        text = rawText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                        ),
                        color = if (isPlaceholder) colors.inkMuted else colors.inkReading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                    )
                }
            }
        }
    }
}

private val SHELL_CMD_REGEX = Regex("""(?m)(?:^|&&\s*|\|\|\s*|\|\s*|;\s*)([./A-Za-z0-9_-]+)""")
private val SHELL_KW_REGEX = Regex("""\b(for|in|do|done|if|then|else|fi|export|local|return)\b|&&|\|\||\|""")
private val SHELL_FLAG_REGEX = Regex("""(?<=\s)(--?[A-Za-z0-9_-]+)""")
private val SHELL_STR_REGEX = Regex(""""(?:\\.|[^"\\])*"|'[^']*'""")

private fun highlightShellCommand(command: String, isDark: Boolean): AnnotatedString {
    val cmdColor = if (isDark) Color(0xFFF5AD57) else Color(0xFFB85C14)
    val strColor = if (isDark) Color(0xFF73D68F) else Color(0xFF1F803D)
    val kwColor = if (isDark) Color(0xFFC294FA) else Color(0xFF7538C7)
    val flagColor = if (isDark) Color(0xFF85BDFA) else Color(0xFF266BC2)

    return buildAnnotatedString {
        append(command)
        val specs = listOf(
            SHELL_CMD_REGEX to cmdColor,
            SHELL_KW_REGEX to kwColor,
            SHELL_FLAG_REGEX to flagColor,
            SHELL_STR_REGEX to strColor,
        )
        for ((regex, color) in specs) {
            for (match in regex.findAll(command)) {
                val range = (if (match.groups.size > 1) match.groups[1]?.range else null) ?: match.range
                if (!range.isEmpty()) {
                    addStyle(SpanStyle(color = color), range.first, range.last + 1)
                }
            }
        }
    }
}
