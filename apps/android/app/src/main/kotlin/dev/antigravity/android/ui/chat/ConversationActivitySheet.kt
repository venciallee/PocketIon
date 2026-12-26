package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.components.SheetTab
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.tabs
import dev.antigravity.android.core.ui.components.toContentState
import dev.antigravity.android.core.ui.components.toLastRow
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.time.PageSeconds
import dev.antigravity.android.ui.time.rememberPageSeconds
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.ActivityTaskSection
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.BackgroundTaskItem
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationActivitySnapshot
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SheetListState
import dev.antigravity.shared.protocol.CapabilitySupportState
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private sealed interface ActivitySheetRoute {
    data class TaskDetail(val taskId: String) : ActivitySheetRoute
    data class WorkerDetail(val memberName: String) : ActivitySheetRoute
    data object DiscussionBoard : ActivitySheetRoute
}

/**
 * Compact Material 3 tonal capsule rendered in the chat top bar whenever the active conversation
 * has background tasks or an active `/swarm`.
 */
@Composable
fun ChatHeaderActivityCapsuleButton(
    snapshot: ConversationActivitySnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!snapshot.hasAnyActivity) return
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val hasWaiting = snapshot.waitingCount > 0
    val isRunning = snapshot.activeCount > 0

    val ringColor = when {
        hasWaiting -> colors.statusWaiting
        isRunning -> colors.slotIonBlue
        else -> colors.inkSecondary
    }
    val containerColor = when {
        hasWaiting -> colors.slotAmber.copy(alpha = if (colors.isDark) 0.16f else 0.14f)
        isRunning -> colors.surfacePopover
        else -> colors.surfaceWell
    }
    val contentColor = when {
        hasWaiting -> colors.slotAmberText
        else -> colors.inkReading
    }

    Box(
        modifier = modifier.defaultMinSize(
            minWidth = style.metrics.minTouchTarget,
            minHeight = style.metrics.minTouchTarget,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = containerColor,
            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            shadowElevation = 0.dp,
            modifier = Modifier
                .defaultMinSize(minHeight = style.metrics.toolbarPillHeight)
                .testTag("btn-chat-activity"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = spacing.s8, vertical = spacing.s4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s6),
            ) {
                Box(
                    modifier = Modifier.size(style.iconSizes.mark),
                    contentAlignment = Alignment.Center,
                ) {
                    val trackColor = contentColor.copy(alpha = 0.2f)
                    val sweep = (snapshot.completionFraction.toFloat().coerceIn(0.08f, 1f)) * 360f
                    Canvas(modifier = Modifier.size(style.iconSizes.mark)) {
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = style.iconSizes.strokeWidth.toPx(), cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = Stroke(width = style.iconSizes.strokeWidth.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    val countLabel = if (snapshot.badgeCount > 99) "99+" else snapshot.badgeCount.toString()
                    Text(
                        text = countLabel,
                        style = style.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = contentColor,
                        maxLines = 1,
                    )
                }
                if (hasWaiting) {
                    Box(
                        modifier = Modifier
                            .size(spacing.s6)
                            .clip(CircleShape)
                            .background(colors.slotAmber),
                    )
                }
            }
        }
    }
}

/** The sheet comes up first and asks the computer once it stands. */
private const val LOAD_DELAY_MS = 450L

/**
 * Background tasks of a conversation, and its agents if it has a swarm (`v2-and-activity`). With both there are two tabs.
 * A task, an agent or the discussion opens inside the same sheet.
 */
@Composable
fun ConversationActivitySheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    initialTab: ConversationActivityTab? = null,
    initialTaskId: String? = null,
    onOpenConversation: ((String) -> Unit)? = null,
    rootTestTag: String = "sheet-activity-center",
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    val haptics = LocalHapticFeedback.current
    val seconds = rememberPageSeconds()
    val activity = rememberConversationActivity(coordinator)
    val snapshot = activity.snapshot

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab ?: snapshot.defaultTab) }
    var route by remember(initialTaskId) {
        mutableStateOf<ActivitySheetRoute?>(initialTaskId?.takeIf { it.isNotBlank() }?.let { ActivitySheetRoute.TaskDetail(it) })
    }
    var isFinishedOpen by remember { mutableStateOf(true) }
    val tab = when {
        snapshot.showsTabSwitcher -> selectedTab
        initialTab == ConversationActivityTab.SWARM && !snapshot.hasTasks -> ConversationActivityTab.SWARM
        snapshot.hasSwarm && !snapshot.hasTasks -> ConversationActivityTab.SWARM
        else -> ConversationActivityTab.TASKS
    }
    val isAboutSwarm = tab == ConversationActivityTab.SWARM || initialTab == ConversationActivityTab.SWARM
    val swarm = rememberSwarmLoad(coordinator, activity, asksAtOnce = isAboutSwarm || !snapshot.hasTasks)
    val tasks = rememberRunningTasks(coordinator, activity)
    // Without a single row both can be the reason.
    val failure = if (isAboutSwarm) swarm.failure else tasks.failure ?: swarm.failure.takeIf { !snapshot.hasAnyActivity }
    val retry = {
        if (!isAboutSwarm) tasks.retry()
        if (isAboutSwarm || !snapshot.hasAnyActivity) swarm.retry()
    }
    val isWorking = if (isAboutSwarm) swarm.isWorking else tasks.isWorking
    val listState = activity.listState(failure, isAboutSwarm, isWorking, language)
    val (emptyTitle, emptyMessage) = emptyWords(isAboutSwarm, language)

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(activityTitle(snapshot, tab, language)),
        onDismiss = onDismiss,
        modifier = modifier.testTag(rootTestTag),
        action = if (isAboutSwarm) {
            SheetAction(
                text = tr("Refresh Swarm", "刷新 Swarm"),
                icon = LineGlyphs.Refresh,
                // The grey rows or the ring in the last row say it already.
                isWorking = swarm.isWorking && !listState.saysThatItLoads,
                onClick = swarm.retry,
            )
        } else {
            null
        },
        state = listState.toContentState(emptyTitle, emptyMessage, retry, isRetrying = isWorking),
        skeleton = SheetSkeleton(sectionTitle = true, what = "Swarm"),
        lastRow = listState.toLastRow(retry),
        tags = SheetTags(action = "btn-swarm-refresh", empty = "activity-empty-state", failed = "activity-failed"),
        page = route?.let { opened ->
            { ActivityPage(coordinator, activity, opened, onBack = { route = null }, onDismiss, onOpenConversation) }
        },
    ) {
        if (snapshot.showsTabSwitcher) {
            tabs(
                tabs = activityTabs(snapshot, language),
                selected = tab,
                onSelect = {
                    if (it != selectedTab) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    selectedTab = it
                },
                tag = "activity-tabs",
            )
        }
        val board = snapshot.swarmBoard
        if (tab == ConversationActivityTab.TASKS) {
            taskSections(
                snapshot = snapshot,
                isOffline = activity.isOffline,
                seconds = seconds,
                language = language,
                isFinishedOpen = isFinishedOpen,
                onToggleFinished = { isFinishedOpen = !isFinishedOpen },
                onOpen = { route = ActivitySheetRoute.TaskDetail(it.id) },
            )
        } else if (board != null) {
            swarmOverview(
                board = board,
                about = activity.surroundings,
                waitingCount = snapshot.waitingSwarmMemberCount,
                language = language,
                onOpenWorker = { route = ActivitySheetRoute.WorkerDetail(it) },
                onOpenBoard = { route = ActivitySheetRoute.DiscussionBoard },
            )
        }
    }
}

private fun activityTitle(snapshot: ConversationActivitySnapshot, tab: ConversationActivityTab, language: AppLanguage): String = when {
    snapshot.showsTabSwitcher -> language.t("Activity", "活动")
    tab == ConversationActivityTab.SWARM ->
        snapshot.swarmBoard?.title?.takeIf { it.isNotBlank() } ?: language.t("Agent Swarm", "多 Agent 协作")
    else -> language.t("Background tasks", "后台任务")
}

private fun activityTabs(snapshot: ConversationActivitySnapshot, language: AppLanguage): List<SheetTab<ConversationActivityTab>> {
    fun name(word: String, count: Int): (Boolean) -> String = { showsCount -> if (showsCount) "$word $count" else word }
    return listOf(
        SheetTab(ConversationActivityTab.TASKS, "tab-activity-tasks", name(language.t("Tasks", "任务"), snapshot.tasks.size)),
        SheetTab(ConversationActivityTab.SWARM, "tab-activity-swarm", name("Swarm", snapshot.swarmMemberCount)),
    )
}

/** What needs you, what runs, what is over. */
private fun SheetListScope.taskSections(
    snapshot: ConversationActivitySnapshot,
    isOffline: Boolean,
    seconds: PageSeconds,
    language: AppLanguage,
    isFinishedOpen: Boolean,
    onToggleFinished: () -> Unit,
    onOpen: (ConversationActivityTask) -> Unit,
) {
    ActivityTaskSection.entries.forEach { kind ->
        val tasks = when (kind) {
            ActivityTaskSection.WAITING -> snapshot.waitingTasks
            ActivityTaskSection.RUNNING -> snapshot.runningTasks
            ActivityTaskSection.FINISHED -> snapshot.finishedTasks
        }
        val closes = kind == ActivityTaskSection.FINISHED
        section(
            title = kind.title(tasks.size, language),
            key = kind.name,
            isOpen = !closes || isFinishedOpen,
            onToggle = onToggleFinished.takeIf { closes },
            toggleTag = "activity-section-finished".takeIf { closes },
        ) {
            items(tasks, key = { it.id }) { task ->
                ActivityTaskRow(task = task, isOffline = isOffline, seconds = seconds, onOpen = { onOpen(task) })
            }
        }
    }
}

private fun emptyWords(isAboutSwarm: Boolean, language: AppLanguage): Pair<String, String> = if (isAboutSwarm) {
    language.t("No active Swarm found", "暂未检测到活跃的 Swarm") to language.t(
        "Start a /swarm session or tap Refresh to load the latest roster and board posts.",
        "发起 /swarm 协作或点击刷新以拉取最新的成员状态与共享讨论板。",
    )
} else {
    language.t("No background tasks yet", "暂无后台任务") to language.t(
        "Shell commands, subagents, workflows and the agents of a swarm in this conversation show up here.",
        "当前对话运行的终端命令、子 Agent、工作流与多 Agent 协作状态会显示在这里。",
    )
}

/** What was opened from the list, in the same sheet. */
@Composable
private fun ActivityPage(
    coordinator: AntigravityCoreCoordinator,
    activity: ConversationActivity,
    route: ActivitySheetRoute,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onOpenConversation: ((String) -> Unit)?,
) {
    val copied = rememberCopiedMark()
    val board = activity.snapshot.swarmBoard
    when (route) {
        is ActivitySheetRoute.TaskDetail -> {
            val task = activity.snapshot.tasks.firstOrNull { it.id == route.taskId }
            if (task == null) {
                ActivityGonePage(tr("This task is no longer available.", "该任务已不存在。"), "sheet-activity-task-detail", onBack)
            } else {
                ActivityTaskPage(
                    task = task,
                    isOffline = activity.isOffline,
                    copied = copied,
                    onBack = onBack,
                    onStop = { coordinator.stopBackgroundTask(activity.cascadeId, task.backgroundTaskId, task.subagentId) },
                )
            }
        }
        is ActivitySheetRoute.WorkerDetail -> {
            val member = board?.members?.firstOrNull { it.name == route.memberName }
            if (board == null || member == null) {
                ActivityGonePage(tr("Agent not found.", "未找到该 Agent。"), "sheet-swarm-worker-detail", onBack)
            } else {
                SwarmWorkerPage(
                    board = board,
                    member = member,
                    activeCascadeId = activity.cascadeId,
                    onBack = onBack,
                    onOpenConversation = onOpenConversation?.let { open ->
                        { workerId ->
                            coordinator.bindWorker(workerId, member.name, activity)
                            open(workerId)
                        }
                    },
                    onMention = { name ->
                        coordinator.mentionInDraft(name)
                        onDismiss()
                    },
                )
            }
        }
        ActivitySheetRoute.DiscussionBoard -> {
            val orchestration by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
            SwarmBoardPage(
                board = board,
                memberFilter = orchestration.swarmMemberFilter,
                onBack = onBack,
                onSelectMember = coordinator.orchestrationStore::setSwarmMemberFilter,
            )
        }
    }
}


/** The conversation of an agent is on the computer of the one that started it. */
private fun AntigravityCoreCoordinator.bindWorker(workerId: String, name: String, activity: ConversationActivity) {
    val parent = withSwarmOwner(activity.cascadeId, activity.summary)
    if (parent == null || parent.isCloud) return
    parent.originInstanceUuid?.let { uuid -> bindSwarmWorker(workerId, name, uuid, parent.originHostName) }
}

private fun AntigravityCoreCoordinator.mentionInDraft(name: String) {
    val existing = chatState.value.draftInputText
    val mention = "@$name "
    chatStore.setDraftInputText(
        when {
            existing.isBlank() -> mention
            existing.contains("@$name") -> existing
            existing.endsWith(" ") -> existing + mention
            else -> "$existing $mention"
        },
    )
}

/** What the open conversation does in the background. */
private class ConversationActivity(
    val cascadeId: String,
    val summary: CascadeSummary?,
    val snapshot: ConversationActivitySnapshot,
    val surroundings: SwarmSurroundings,
    val isOffline: Boolean,
    private val isPhoneOffline: Boolean,
    private val computer: String,
    /** Over the relay nothing can be asked before the next sign-in. */
    private val signInFailure: SheetListFailure?,
    val runningTasks: RunningTasks,
) {
    /** The tasks come from the conversation, which is on the phone already, so they never have grey rows. The swarm does. */
    fun listState(
        failure: SheetListFailure?,
        isAboutSwarm: Boolean,
        isWorking: Boolean,
        language: AppLanguage,
    ): SheetListState = SheetListState.of(
        hasRows = snapshot.hasAnyActivity,
        isLoading = isWorking && (isAboutSwarm || snapshot.hasAnyActivity),
        isOffline = isOffline,
        failure = signInFailure ?: failure,
        what = if (isAboutSwarm) {
            language.t("load the Swarm board", "加载 Swarm 协作看板")
        } else {
            language.t("load background tasks", "加载后台任务")
        },
        computer = computer,
        language = language,
        isPhoneOffline = isPhoneOffline,
    )
}

/** The computer's own list, which knows more than the conversation. `null` until it came. */
private class RunningTasks {
    var items by mutableStateOf<List<BackgroundTaskItem>?>(null)
}

@Composable
private fun rememberConversationActivity(coordinator: AntigravityCoreCoordinator): ConversationActivity {
    val language = LocalAppLanguage.current
    val chat by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId to it.activeSteps }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.let { it.activeCascadeId to it.activeSteps } },
    )
    val (cascadeId, steps) = chat
    val orchestration by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val sync by coordinator.syncState.collectAsStateWithLifecycle()
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val review by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val isVerify = coordinator.isVerificationMode

    val summary = remember(sync.summaries, cascadeId) { sync.summaries.firstOrNull { it.cascadeId == cascadeId } }
    val runningTasks = remember(cascadeId, summary?.originInstanceUuid) { RunningTasks() }
    val canStop by rememberCanStop(coordinator, cascadeId)
    val board = orchestration.swarmBoard?.takeIf {
        val owner = orchestration.swarmBoardCascadeId
        owner.isNullOrBlank() || cascadeId.isBlank() || owner == cascadeId
    }
    val listed = runningTasks.items
    val snapshot = remember(steps, orchestration.overview, board, canStop, listed) {
        ConversationActivitySnapshot.build(
            steps = steps,
            overview = listed?.let { orchestration.overview.copy(backgroundTasks = it) } ?: orchestration.overview,
            fallbackSwarmBoard = board,
            supportsStopSubagent = canStop,
            supportsCancelBackgroundTask = canStop && listed == null,
        )
    }
    val surroundings = remember(summary, board, review.artifacts, orchestration.overview.artifacts) {
        SwarmSurroundings(
            conversationTitle = summary?.title?.trim()?.takeIf { it.isNotEmpty() } ?: board?.title?.trim().orEmpty(),
            repoName = summary?.projectSlug?.trim().orEmpty(),
            branch = summary?.branchName?.trim()?.takeIf { it.isNotEmpty() },
            planTitle = review.artifacts.ifEmpty { orchestration.overview.artifacts }
                .firstOrNull { it.kind == ArtifactKind.IMPLEMENTATION_PLAN }?.title?.takeIf { it.isNotBlank() },
        )
    }
    return ConversationActivity(
        cascadeId = cascadeId,
        summary = summary,
        snapshot = snapshot,
        surroundings = surroundings,
        isOffline = remember(connection, summary) { !isVerify && !coordinator.isHostOnlineForSummary(summary) },
        isPhoneOffline = !isVerify && connection.hasPairedBackend && !connection.isDeviceNetworkReachable,
        computer = connection.conversationComputerName(
            isInCloud = coordinator.isSummaryCloudRuntime(cascadeId, summary),
            originInstanceUuid = summary?.originInstanceUuid,
            originHostName = summary?.originHostName,
            language = language,
        ),
        signInFailure = connection.failureWithoutClient.takeIf { !isVerify && connection.needsGoogleSignIn },
        runningTasks = runningTasks,
    )
}

/** Whether the computer can stop a task: older ones can't. */
@Composable
private fun rememberCanStop(coordinator: AntigravityCoreCoordinator, cascadeId: String): State<Boolean> {
    val isVerify = coordinator.isVerificationMode
    val canStop = remember { mutableStateOf(isVerify) }
    LaunchedEffect(cascadeId, isVerify) {
        canStop.value = isVerify || coordinator.connectionStore.activeClient()?.capabilityProfile()
            ?.supportState(HostCapability.BACKGROUND_TASK_CONTROL) == CapabilitySupportState.SUPPORTED
    }
    return canStop
}

/** @param isWorking somebody waits for it: the first time for a swarm, or after Retry. */
private class ActivityLoad(val failure: SheetListFailure?, val isWorking: Boolean, val retry: () -> Unit)

private val SheetListState.saysThatItLoads: Boolean
    get() = body == SheetListState.Body.Loading || lastRow == SheetListState.LastRow.Loading

/** Asks the computer for its tasks when the sheet stands, after Retry, and when the computer comes back. */
@Composable
private fun rememberRunningTasks(coordinator: AntigravityCoreCoordinator, activity: ConversationActivity): ActivityLoad {
    val cascadeId = activity.cascadeId
    val isCloud = activity.summary?.isCloud
    val computer = activity.summary?.originInstanceUuid
    var attempt by remember(cascadeId) { mutableIntStateOf(0) }
    var failure by remember(cascadeId) { mutableStateOf<SheetListFailure?>(null) }
    var isRetrying by remember(cascadeId) { mutableStateOf(false) }
    val latestIsOffline by rememberUpdatedState(activity.isOffline)

    LaunchedEffect(cascadeId, computer, isCloud, activity.isOffline, attempt) {
        if (coordinator.isVerificationMode || isCloud != false || cascadeId.isBlank()) {
            isRetrying = false
            return@LaunchedEffect
        }
        try {
            if (!isRetrying) delay(LOAD_DELAY_MS) else if (latestIsOffline) coordinator.reconnectNow()
            val client = coordinator.connectionStore.activeClient()
            if (client == null) {
                failure = coordinator.connectionState.value.failureWithoutClient ?: SheetListFailure(SheetListFailure.Kind.NO_ANSWER)
            } else {
                activity.runningTasks.items = client.listRunningTasks(cascadeId, computer)
                failure = null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            failure = SheetListFailure.from(error, coordinator.connectionState.value.activeHost?.channel)
        }
        // Not when it was cancelled: then it runs again, because the computer came back.
        isRetrying = false
    }
    return ActivityLoad(
        failure = failure,
        isWorking = isRetrying,
        retry = {
            isRetrying = true
            attempt += 1
        },
    )
}

/** @param asksAtOnce the swarm is what the sheet is about, or there is nothing else to show. */
@Composable
private fun rememberSwarmLoad(
    coordinator: AntigravityCoreCoordinator,
    activity: ConversationActivity,
    asksAtOnce: Boolean,
): ActivityLoad {
    val scope: CoroutineScope = rememberCoroutineScope()
    val cascadeId = activity.cascadeId
    val orchestration by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val canAsk = !coordinator.isVerificationMode && cascadeId.isNotBlank()
    var hasAsked by remember(cascadeId) { mutableStateOf(false) }
    var isRetrying by remember(cascadeId) { mutableStateOf(false) }
    // How it ended is in the store: a failure there becomes the last row, only a cancelled one is thrown.
    LaunchedEffect(cascadeId, asksAtOnce, canAsk) {
        if (!canAsk || !asksAtOnce) return@LaunchedEffect
        delay(LOAD_DELAY_MS)
        coordinator.refreshSwarmBoard(cascadeId, forceRefresh = false)
        hasAsked = true
    }
    // With a swarm that is stored nobody waits.
    val isFirstTime = canAsk && asksAtOnce && !hasAsked && !activity.isOffline && !activity.snapshot.hasAnyActivity
    return ActivityLoad(
        failure = orchestration.swarmBoardFailure.takeIf { orchestration.swarmBoardCascadeId.let { it.isNullOrBlank() || it == cascadeId } },
        isWorking = orchestration.isLoadingSwarmBoard || isFirstTime || isRetrying,
        retry = {
            if (cascadeId.isNotBlank()) {
                isRetrying = true
                scope.launch {
                    try {
                        if (activity.isOffline) coordinator.reconnectNow()
                        coordinator.refreshSwarmBoard(cascadeId, forceRefresh = true)
                    } finally {
                        isRetrying = false
                    }
                }
            }
        },
    )
}
