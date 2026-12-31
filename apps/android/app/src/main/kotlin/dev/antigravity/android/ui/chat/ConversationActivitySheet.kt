package dev.antigravity.android.ui.chat

import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.googleSignInFor
import dev.antigravity.android.ui.time.PageSeconds
import dev.antigravity.android.ui.time.rememberPageSeconds
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.ActivityTaskSection
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.BackgroundTaskItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationActivitySnapshot
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SheetListState
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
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
    val failure = activity.signInFailure
        ?: if (isAboutSwarm) swarm.failure else tasks.failure ?: swarm.failure.takeIf { !snapshot.hasAnyActivity }
    val signIn = googleSignInFor(failure)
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
                text = tr("Refresh swarm", "刷新 Swarm"),
                icon = LineGlyphs.Refresh,
                // The grey rows or the ring in the last row say it already.
                isLoading = swarm.isWorking && !listState.saysThatItLoads,
                onClick = swarm.retry,
            )
        } else {
            null
        },
        state = listState.toContentState(
            emptyTitle,
            emptyMessage,
            retry,
            isRetrying = isWorking,
            emptyAction = if (isAboutSwarm) SheetAction(tr("Refresh", "刷新"), onClick = swarm.retry) else null,
            signIn = signIn,
        ),
        skeleton = SheetSkeleton(sectionTitle = true, what = if (isAboutSwarm) "Swarm" else tr("background tasks", "后台任务")),
        lastRow = listState.toLastRow(retry, signIn),
        tags = SheetTags(
            action = "btn-swarm-refresh",
            empty = "activity-empty-state",
            emptyAction = "btn-swarm-empty-refresh",
            failed = "activity-failed",
        ),
        page = route?.let { opened ->
            { ActivityPage(coordinator, activity, opened, onBack = { route = null }, onDismiss, onOpenConversation) }
        },
    ) {
        if (snapshot.showsTabSwitcher) {
            tabs(
                tabs = activityTabs(snapshot, language),
                selected = tab,
                onSelect = { selectedTab = it },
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
        snapshot.swarmBoard?.title?.takeIf { it.isNotBlank() } ?: language.t("Agent swarm", "多 Agent 协作")
    else -> language.t("Background tasks", "后台任务")
}

private fun activityTabs(snapshot: ConversationActivitySnapshot, language: AppLanguage): List<SheetTab<ConversationActivityTab>> {
    fun name(word: String, count: Int): (Boolean) -> String = { showsCount -> if (showsCount) "$word $count" else word }
    return listOf(
        SheetTab(ConversationActivityTab.TASKS, "tab-activity-tasks", name(UeWords.tasksFile(language), snapshot.tasks.size)),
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
            tag = "activity-section-finished".takeIf { closes },
        ) {
            items(tasks, key = { it.id }) { task ->
                ActivityTaskRow(task = task, isOffline = isOffline, seconds = seconds, onOpen = { onOpen(task) })
            }
        }
    }
}

private fun emptyWords(isAboutSwarm: Boolean, language: AppLanguage): Pair<String, String> = if (isAboutSwarm) {
    UeWords.noneYet(language.t("Swarm", " Swarm"), language) to
        language.t("Type /swarm to start one.", "输入 /swarm 即可开始。")
} else {
    UeWords.noneYet(language.t("background tasks", "后台任务"), language) to
        language.t("Commands show up here while they run.", "命令运行时会显示在这里。")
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
    val signInFailure: SheetListFailure?,
    val runningTasks: RunningTasks,
) {
    /** Tasks that are in the conversation are on the phone already, so there is nothing to wait for. */
    fun listState(
        failure: SheetListFailure?,
        isAboutSwarm: Boolean,
        isWorking: Boolean,
        language: AppLanguage,
    ): SheetListState = SheetListState.of(
        hasRows = snapshot.hasAnyActivity,
        isLoading = isWorking,
        isOffline = isOffline,
        failure = failure,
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

/** What the sheet is made from. Two are the same only when they are one object. */
private class ActivityParts(
    private val steps: List<CascadeStep>,
    private val overview: ConversationOverviewSnapshot,
    private val board: SwarmBoardPayload?,
    private val canStopAgent: Boolean,
    private val canStopTask: Boolean,
) {
    fun build(): ConversationActivitySnapshot = ConversationActivitySnapshot.build(
        steps = steps,
        overview = overview,
        fallbackSwarmBoard = board,
        supportsStopSubagent = canStopAgent,
        supportsCancelBackgroundTask = canStopTask,
    )
}

/** Reading more steps than this takes a part of a frame that is felt, and an answer that grows asks for it again and again. */
private const val LONG_CONVERSATION = 120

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
    val parts = remember(steps, orchestration.overview, board, canStop, listed) {
        ActivityParts(
            steps = steps,
            overview = listed?.let { orchestration.overview.copy(backgroundTasks = it) } ?: orchestration.overview,
            board = board,
            canStopAgent = canStop,
            canStopTask = canStop && listed == null,
        )
    }
    val snapshot = if (steps.size > LONG_CONVERSATION) {
        rememberMadeInTurn(cascadeId, parts, ActivityParts::build)
    } else {
        remember(parts) { parts.build() }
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
        isOffline = remember(connection, summary, cascadeId) {
            coordinator.chatOfflinePresentationForSummary(summary = summary, cascadeId = cascadeId).isOfflineShown
        },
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

/** @param isWorking somebody waits for it: the first time with nothing on the phone, or after Retry. */
private class ActivityLoad(val failure: SheetListFailure?, val isWorking: Boolean, val retry: () -> Unit)

private val SheetListState.saysThatItLoads: Boolean
    get() = body == SheetListState.Body.Loading || lastRow == SheetListState.LastRow.Loading

/** With rows on the phone the sheet comes up first and asks the computer once it stands. Without any, somebody waits for it. */
private suspend fun ConversationActivitySnapshot.settleFirst() {
    if (hasAnyActivity) delay(UeSpec.Wait.SETTLE)
}

/** Asks the computer for its tasks when the sheet opens, after Retry, and when the computer comes back. */
@Composable
private fun rememberRunningTasks(coordinator: AntigravityCoreCoordinator, activity: ConversationActivity): ActivityLoad {
    val cascadeId = activity.cascadeId
    val isCloud = activity.summary?.isCloud
    val computer = activity.summary?.originInstanceUuid
    var attempt by remember(cascadeId) { mutableIntStateOf(0) }
    var failure by remember(cascadeId) { mutableStateOf<SheetListFailure?>(null) }
    var isRetrying by remember(cascadeId) { mutableStateOf(false) }
    // Before the computer has answered, nobody knows that there are none.
    var hasAsked by remember(cascadeId) { mutableStateOf(false) }
    val latestIsOffline by rememberUpdatedState(activity.isOffline)
    val latestSnapshot by rememberUpdatedState(activity.snapshot)
    // Only a computer has a list of what runs on it.
    val canAsk = !coordinator.isVerificationMode && isCloud == false && cascadeId.isNotBlank()

    LaunchedEffect(cascadeId, computer, canAsk, activity.isOffline, attempt) {
        if (!canAsk) {
            isRetrying = false
            return@LaunchedEffect
        }
        try {
            if (!isRetrying) latestSnapshot.settleFirst() else if (latestIsOffline) coordinator.reconnectNow()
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
        hasAsked = true
        isRetrying = false
    }
    return ActivityLoad(
        failure = failure,
        isWorking = isRetrying || canAsk && !hasAsked && !activity.isOffline && !activity.snapshot.hasAnyActivity,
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
    val latestSnapshot by rememberUpdatedState(activity.snapshot)
    // How it ended is in the store: a failure there becomes the last row, only a cancelled one is thrown.
    LaunchedEffect(cascadeId, asksAtOnce, canAsk) {
        if (!canAsk || !asksAtOnce) return@LaunchedEffect
        latestSnapshot.settleFirst()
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
