package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonBrandMarkStatus
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonFilterPill
import dev.antigravity.android.core.ui.components.PocketIonGroupedCard
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSheetHeader
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonStatusPill
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.LoadFailedLine
import dev.antigravity.android.ui.StateCardRoom
import dev.antigravity.android.ui.conversationPageContent
import dev.antigravity.android.ui.isFailure
import dev.antigravity.android.ui.rememberConversationComputer
import dev.antigravity.android.ui.rememberPageRetry
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.PageSeconds
import dev.antigravity.android.ui.time.RunningClock
import dev.antigravity.android.ui.time.TimeLabel
import dev.antigravity.android.ui.time.TimeText
import dev.antigravity.android.ui.time.rememberPageSeconds
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.ActivityTaskKind
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ConversationActivitySnapshot
import dev.antigravity.shared.model.ConversationActivityTab
import dev.antigravity.shared.model.ConversationActivityTask
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmBoardPost
import dev.antigravity.shared.model.SwarmMemberItem
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.CapabilitySupportState
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.CancellationException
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

/**
 * PocketIon v2 Android Activity Bottom Sheet (`101_Android_活动_Tasks.html` &
 * `102_Android_活动_Swarm.html` / `v2-and-activity.png` & `v2-and-activity-swarm.png`):
 * - Unified Tasks (`Needs you` / `Running` / `Finished today`) & Swarm (Orchestrator tree + worker
 *   cards + `Shared notes`) strictly backed by live `ConversationActivitySnapshot` & `SwarmBoardPayload`
 * - In-sheet push navigation to Task Detail, Worker Detail, and Discussion Board with Predictive Back.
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
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion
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
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()

    val activeSummary = remember(syncState.summaries, activeCascadeId) {
        syncState.summaries.firstOrNull { it.cascadeId == activeCascadeId }
    }
    val conversationComputer = rememberConversationComputer(coordinator, activeSummary)
    val runtimeBadgeLabel = remember(activeSummary, connectionState.activeHost, language) {
        when {
            activeSummary?.isCloud == true -> language.t("Cloud", "云端")
            else -> connectionState.activeHost?.hostname?.trim()?.takeIf { it.isNotEmpty() }
                ?.substringBefore('.')
                ?: language.t("Local", "本地")
        }
    }
    val conversationTitle = activeSummary?.title?.trim()?.takeIf { it.isNotEmpty() }
        ?: orchState.swarmBoard?.title?.trim().orEmpty()
    val repoName = activeSummary?.projectSlug?.trim().orEmpty()
    val activeGitBranch = activeSummary?.branchName?.trim()?.takeIf { it.isNotEmpty() }
    val planArtifactTitle = remember(reviewState.artifacts, orchState.overview.artifacts) {
        val candidates = reviewState.artifacts.ifEmpty { orchState.overview.artifacts }
        candidates.firstOrNull { it.kind == ArtifactKind.IMPLEMENTATION_PLAN }?.title?.takeIf { it.isNotBlank() }
    }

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

    var runningTasks by remember(activeCascadeId, activeSummary?.originInstanceUuid) {
        mutableStateOf<List<dev.antigravity.shared.model.BackgroundTaskItem>?>(null)
    }
    /** The computer said which commands run. In the cloud there are none to ask for. */
    var hasReadTasks by remember(activeCascadeId, activeSummary?.isCloud) {
        mutableStateOf(coordinator.isVerificationMode || activeSummary?.isCloud != false || activeCascadeId.isBlank())
    }
    var tasksFailure by remember(activeCascadeId) { mutableStateOf<SheetListFailure?>(null) }
    var isTaskListUnsupported by remember(activeCascadeId) { mutableStateOf(false) }
    val loadTasks: suspend () -> Unit = {
        val client = coordinator.connectionStore.activeClient()
        if (client == null) {
            tasksFailure = coordinator.connectionState.value.failureWithoutClient
        } else {
            try {
                runningTasks = client.listRunningTasks(activeCascadeId, activeSummary?.originInstanceUuid)
                hasReadTasks = true
                tasksFailure = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                tasksFailure = SheetListFailure.from(e, client.channel)
                // A computer that can't list them has said all it can.
                isTaskListUnsupported = tasksFailure == null
                hasReadTasks = hasReadTasks || isTaskListUnsupported
            }
        }
    }
    LaunchedEffect(activeCascadeId, activeSummary?.originInstanceUuid, activeSummary?.isCloud, conversationComputer.canAnswer) {
        if (!coordinator.isVerificationMode && activeSummary?.isCloud == false && activeCascadeId.isNotBlank()) {
            delay(SHEET_RISE_MS)
            loadTasks()
        }
    }
    val scopedSwarmBoard = remember(orchState.swarmBoard, orchState.swarmBoardCascadeId, activeCascadeId) {
        val boardCid = orchState.swarmBoardCascadeId
        if (boardCid.isNullOrBlank() || activeCascadeId.isBlank() || boardCid == activeCascadeId) {
            orchState.swarmBoard
        } else {
            null
        }
    }

    val snapshot = remember(activeSteps, orchState.overview, scopedSwarmBoard, hostSupportsBackgroundControl, runningTasks) {
        ConversationActivitySnapshot.build(
            steps = activeSteps,
            overview = runningTasks?.let { orchState.overview.copy(backgroundTasks = it) } ?: orchState.overview,
            fallbackSwarmBoard = scopedSwarmBoard,
            supportsStopSubagent = hostSupportsBackgroundControl,
            supportsCancelBackgroundTask = hostSupportsBackgroundControl && runningTasks == null,
        )
    }

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab ?: snapshot.defaultTab) }
    var route by remember(initialTaskId) {
        mutableStateOf<ActivitySheetRoute>(
            if (!initialTaskId.isNullOrBlank()) ActivitySheetRoute.TaskDetail(initialTaskId) else ActivitySheetRoute.Root,
        )
    }
    var isFinishedExpanded by remember { mutableStateOf(true) }
    var copiedKey by remember { mutableStateOf<String?>(null) }

    val effectiveTab = when {
        snapshot.showsTabSwitcher -> selectedTab
        initialTab == ConversationActivityTab.SWARM && !snapshot.hasTasks -> ConversationActivityTab.SWARM
        snapshot.hasSwarm && !snapshot.hasTasks -> ConversationActivityTab.SWARM
        else -> ConversationActivityTab.TASKS
    }

    val shouldLazyLoadSwarm = initialTab == ConversationActivityTab.SWARM ||
        selectedTab == ConversationActivityTab.SWARM ||
        !snapshot.hasTasks

    // The store keeps why a board could not be read.
    val loadSwarm: suspend (Boolean) -> Unit = { forceRefresh ->
        try {
            coordinator.refreshSwarmBoard(activeCascadeId, forceRefresh = forceRefresh)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            coordinator.connectionStore.recordDiagnosticEvent("Swarm.failed", e.message.orEmpty())
        }
    }
    // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
    LaunchedEffect(activeCascadeId, shouldLazyLoadSwarm, coordinator.isVerificationMode, conversationComputer.canAnswer) {
        if (!coordinator.isVerificationMode && shouldLazyLoadSwarm && activeCascadeId.isNotBlank()) {
            delay(SHEET_RISE_MS)
            loadSwarm(false)
        }
    }

    val isSwarmFocused = effectiveTab == ConversationActivityTab.SWARM || initialTab == ConversationActivityTab.SWARM
    val isSwarmAsked = orchState.swarmBoardCascadeId == activeCascadeId
    val hasReadSwarm = coordinator.isVerificationMode || activeCascadeId.isBlank() ||
        (isSwarmAsked && orchState.swarmBoardUpdatedAtEpochMs != null)
    val failure = if (isSwarmFocused) orchState.swarmBoardFailure.takeIf { isSwarmAsked } else tasksFailure
    val retry = rememberPageRetry(coordinator, activeCascadeId to isSwarmFocused)
    // "None yet" is an answer: before the computer gave one, it is a wait or a failure.
    val content = retry.shown(
        now = conversationPageContent(
            hasContent = snapshot.hasAnyActivity,
            hasRead = if (isSwarmFocused) hasReadSwarm else hasReadTasks,
            failure = failure,
            computer = conversationComputer,
        ),
        computer = conversationComputer,
    )
    val loadAgain: () -> Unit = {
        retry.run(conversationComputer) { if (isSwarmFocused) loadSwarm(true) else loadTasks() }
    }
    val tasksRetry = rememberPageRetry(coordinator, activeCascadeId)

    val density = LocalDensity.current
    val slideOffsetPx = with(density) { AntigravityMotion.Navigation.SharedAxisOffset.roundToPx() }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        sheetModifier = modifier.fillMaxHeight(0.86f).testTag(rootTestTag),
        containerColor = colors.surfaceSheetContainer,
    ) {
        // Inside the sheet, which is a window of its own: Back goes to the list first, then closes it.
        BackHandler(enabled = route != ActivitySheetRoute.Root) { route = ActivitySheetRoute.Root }
        if (snapshot.hasAnyActivity && (tasksFailure != null || tasksRetry.isRunning)) {
            LoadFailedLine(
                text = UeWords.couldnt(tr("load background tasks", "加载后台任务"), language),
                retryTestTag = "btn-activity-tasks-retry",
                onRetry = { tasksRetry.run(conversationComputer, loadTasks) },
                isWorking = tasksRetry.isRunning,
                modifier = Modifier.padding(start = spacing.s12, end = spacing.s12, bottom = spacing.s10),
            )
        } else if (isTaskListUnsupported) {
            Text(language.t("Background tasks unavailable", "暂时无法读取后台任务"))
        }
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                val isPush = targetState != ActivitySheetRoute.Root && initialState == ActivitySheetRoute.Root
                AntigravityMotion.Navigation.sharedAxisXTransition(
                    forward = isPush,
                    slideOffsetPx = slideOffsetPx,
                    reducedMotion = reducedMotion,
                )
            },
            label = "activity-sheet-nav",
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = spacing.s12),
        ) { currentRoute ->
            when (currentRoute) {
                ActivitySheetRoute.Root -> {
                    ActivityRootContent(
                        snapshot = snapshot,
                        effectiveTab = effectiveTab,
                        isSwarmFocused = isSwarmFocused,
                        isRefreshingSwarm = orchState.isLoadingSwarmBoard,
                        content = content,
                        failure = failure,
                        isTryingAgain = retry.isRunning,
                        isFinishedExpanded = isFinishedExpanded,
                        runtimeBadgeLabel = runtimeBadgeLabel,
                        conversationTitle = conversationTitle,
                        repoName = repoName,
                        activeGitBranch = activeGitBranch,
                        planArtifactTitle = planArtifactTitle,
                        computerName = conversationComputer.name,
                        language = language,
                        onDismiss = onDismiss,
                        onRefreshSwarm = { scope.launch { loadSwarm(true) } },
                        onRetry = loadAgain,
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
                        onBack = { route = ActivitySheetRoute.Root },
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
                        activeCascadeId = activeCascadeId,
                        onBack = { route = ActivitySheetRoute.Root },
                        onOpenWorkerConversation = onOpenConversation?.let { open ->
                            { workerId ->
                                val parent = coordinator.withSwarmOwner(activeCascadeId, activeSummary)
                                if (parent != null && !parent.isCloud) {
                                    parent.originInstanceUuid?.let { uuid ->
                                        coordinator.bindSwarmWorker(workerId, currentRoute.memberName, uuid, parent.originHostName)
                                    }
                                }
                                open(workerId)
                            }
                        },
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
                        onBack = { route = ActivitySheetRoute.Root },
                        onSelectMemberFilter = { coordinator.orchestrationStore.setSwarmMemberFilter(it) },
                    )
                }
            }
        }
    }
}

/** The sheet's own way up. What is asked for before it stands makes it stutter. */
private const val SHEET_RISE_MS = 450L

/** Nothing to show in the sheet: no commands or no Swarm yet, or why nobody knows. */
@Composable
internal fun NothingInActivity(
    isSwarm: Boolean,
    content: PageContent,
    failure: SheetListFailure?,
    computerName: String,
    isTryingAgain: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = LocalAppLanguage.current
    PocketIonLoadingContent(
        isLoading = content == PageContent.BARS,
        atOnce = true,
        says = UeWords.connectingTo(computerName, language),
        wayOut = PocketIonWayOut(UeWords.retry(language), onRetry),
        placeholder = {
            PocketIonSkeletonListCard(
                label = if (isSwarm) "Swarm" else tr("background tasks", "后台任务"),
                lines = 2,
                hasLead = true,
                modifier = Modifier.testTag("activity-loading"),
            )
        },
        modifier = modifier,
    ) {
        StateCardRoom {
            when {
                content.isFailure -> LoadFailedCard(
                    content = content,
                    computerName = computerName,
                    what = if (isSwarm) tr("load the Swarm", "加载 Swarm") else tr("load background tasks", "加载后台任务"),
                    place = PocketIonStateCardPlace.SHEET,
                    failure = failure,
                    isTryingAgain = isTryingAgain,
                    onRetry = onRetry,
                    retryTestTag = "btn-activity-retry",
                    modifier = Modifier.testTag("activity-load-failed"),
                )
                isSwarm -> PocketIonStateCard(
                    title = UeWords.noneYet(tr("Swarm", " Swarm"), language),
                    subtitle = tr("Type /swarm to start one.", "输入 /swarm 即可开始。"),
                    place = PocketIonStateCardPlace.SHEET,
                    isWorking = isTryingAgain,
                    actionText = tr("Refresh", "刷新"),
                    actionTestTag = "btn-swarm-empty-refresh",
                    onActionClick = onRetry,
                    modifier = Modifier.testTag("activity-empty-state"),
                )
                else -> PocketIonStateCard(
                    title = UeWords.noneYet(tr("background tasks", "后台任务"), language),
                    subtitle = tr("Commands show up here while they run.", "命令运行时会显示在这里。"),
                    place = PocketIonStateCardPlace.SHEET,
                    modifier = Modifier.testTag("activity-empty-state"),
                )
            }
        }
    }
}

@Composable
private fun ActivityRootContent(
    snapshot: ConversationActivitySnapshot,
    effectiveTab: ConversationActivityTab,
    isSwarmFocused: Boolean,
    isRefreshingSwarm: Boolean,
    content: PageContent,
    failure: SheetListFailure?,
    isTryingAgain: Boolean,
    isFinishedExpanded: Boolean,
    runtimeBadgeLabel: String,
    conversationTitle: String,
    repoName: String,
    activeGitBranch: String?,
    planArtifactTitle: String?,
    computerName: String,
    language: AppLanguage,
    onDismiss: () -> Unit,
    onRefreshSwarm: () -> Unit,
    onRetry: () -> Unit,
    onSelectTab: (ConversationActivityTab) -> Unit,
    onToggleFinished: () -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenWorker: (String) -> Unit,
    onOpenBoard: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val haptics = LocalHapticFeedback.current
    val seconds = rememberPageSeconds()

    val title = when {
        snapshot.showsTabSwitcher -> tr("Activity", "活动")
        effectiveTab == ConversationActivityTab.SWARM -> snapshot.swarmBoard?.title?.takeIf { it.isNotBlank() } ?: tr("Agent Swarm", "多代理协作")
        else -> tr("Activity", "后台任务")
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(spacing.s14),
    ) {
        PocketIonSheetHeader(
            title = title,
            showCloseButton = true,
            onClose = onDismiss,
            closeTestTag = "btn-activity-close",
            trailingContent = if (isSwarmFocused) {
                {
                    // Without a Swarm the page itself says that it waits: never two rings.
                    if (isRefreshingSwarm && snapshot.hasAnyActivity) {
                        Box(
                            modifier = Modifier
                                .size(style.metrics.minTouchTarget)
                                .testTag("btn-swarm-refresh"),
                            contentAlignment = Alignment.Center,
                        ) {
                            PocketIonBrandRingSpinner(label = UeWords.loading("Swarm", language))
                        }
                    } else {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = tr("Refresh", "刷新"),
                            onClick = if (snapshot.hasAnyActivity) onRefreshSwarm else onRetry,
                            enabled = snapshot.hasAnyActivity || (content != PageContent.BARS && !isTryingAgain),
                            modifier = Modifier.testTag("btn-swarm-refresh"),
                        )
                    }
                }
            } else {
                null
            },
        )

        // M3 Outlined Segmented Tab Bar (`Tasks N` | `Swarm M`) — shown when Tasks + Swarm coexist
        if (snapshot.showsTabSwitcher) {
            val tasksLabel = tr("Tasks ${snapshot.tasks.size}", "任务 ${snapshot.tasks.size}")
            PocketIonSegmentedControl(
                options = listOf(ConversationActivityTab.TASKS, ConversationActivityTab.SWARM),
                selectedOption = effectiveTab,
                labelFor = { tab ->
                    if (tab == ConversationActivityTab.TASKS) tasksLabel else "Swarm ${snapshot.swarmMemberCount}"
                },
                onSelect = { tab ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectTab(tab)
                },
                optionTestTag = { tab ->
                    if (tab == ConversationActivityTab.TASKS) "tab-activity-tasks" else "tab-activity-swarm"
                },
            )
        }

        if (!snapshot.hasAnyActivity) {
            NothingInActivity(
                isSwarm = isSwarmFocused,
                content = content,
                failure = failure,
                computerName = computerName,
                isTryingAgain = isTryingAgain,
                onRetry = onRetry,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            val swarmBoardForStrings = snapshot.swarmBoard
            val swarmPlanSubtitle = if (swarmBoardForStrings != null) {
                tr(
                    "${swarmBoardForStrings.members.size} agents in swarm",
                    "${swarmBoardForStrings.members.size} 位协作代理",
                )
            } else {
                ""
            }
            val swarmSharedBoardTitle = tr("Shared board", "共享讨论板")
            val swarmSharedBoardSubtitle = if (swarmBoardForStrings != null) {
                tr(
                    "${swarmBoardForStrings.posts.size} posts · ${swarmBoardForStrings.members.size} agents",
                    "${swarmBoardForStrings.posts.size} 条讨论 · ${swarmBoardForStrings.members.size} 位成员",
                )
            } else {
                ""
            }
            val swarmActiveBranchFallback = tr("Active branch", "当前分支")

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = spacing.s24),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
            ) {
                if (effectiveTab == ConversationActivityTab.SWARM) {
                    val board = snapshot.swarmBoard
                    if (board != null) {
                        val contextSubtitle = listOf(conversationTitle, repoName)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (contextSubtitle.isNotBlank()) {
                            item(key = "swarm-context-subtitle") {
                                Text(
                                    text = contextSubtitle,
                                    style = style.typography.secondary,
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = spacing.s4),
                                )
                            }
                        }

                        // Orchestrator parent card + tree branch connectors + horizontal worker cards (`102`)
                        if (board.members.isNotEmpty()) {
                            item(key = "swarm-tree-hierarchy") {
                                SwarmHierarchyTreeSection(
                                    board = board,
                                    waitingCount = snapshot.waitingSwarmMemberCount,
                                    onOpenWorker = onOpenWorker,
                                )
                            }
                        }

                        // "Shared notes" segmented stack (`102` / `v2-and-activity-swarm.png`)
                        val sharedNoteRows = buildList {
                            if (planArtifactTitle != null) {
                                add(
                                    SharedNoteRowSpec(
                                        key = "plan",
                                        icon = Icons.Rounded.Description,
                                        slot = PocketIonAccentSlot.VIOLET,
                                        title = planArtifactTitle,
                                        subtitle = swarmPlanSubtitle,
                                        testTag = if (board.posts.isEmpty()) "btn-swarm-open-board" else "swarm-note-plan",
                                        onClick = onOpenBoard,
                                    ),
                                )
                            }
                            if (board.posts.isNotEmpty()) {
                                add(
                                    SharedNoteRowSpec(
                                        key = "board",
                                        icon = Icons.Rounded.Description,
                                        slot = PocketIonAccentSlot.VIOLET,
                                        title = swarmSharedBoardTitle,
                                        subtitle = swarmSharedBoardSubtitle,
                                        testTag = "btn-swarm-open-board",
                                        onClick = onOpenBoard,
                                    ),
                                )
                            }
                            if (!activeGitBranch.isNullOrBlank()) {
                                add(
                                    SharedNoteRowSpec(
                                        key = "branch",
                                        icon = Icons.Rounded.AccountTree,
                                        slot = PocketIonAccentSlot.NEUTRAL,
                                        title = activeGitBranch,
                                        subtitle = repoName.ifBlank { swarmActiveBranchFallback },
                                        testTag = "swarm-note-branch",
                                        onClick = onOpenBoard,
                                    ),
                                )
                            }
                        }

                        if (sharedNoteRows.isNotEmpty()) {
                            item(key = "swarm-shared-notes") {
                                Column(verticalArrangement = Arrangement.spacedBy(spacing.s10)) {
                                    Text(
                                        text = tr("Shared notes", "共享记录"),
                                        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkSecondary,
                                        modifier = Modifier.padding(horizontal = spacing.s16),
                                    )
                                    PocketIonSegmentedGroup {
                                        sharedNoteRows.forEachIndexed { idx, row ->
                                            val position = PocketIonSegmentedPosition.forIndex(idx, sharedNoteRows.size)
                                            PocketIonListRow(
                                                title = row.title,
                                                subtitle = row.subtitle,
                                                rhythm = PocketIonRowRhythm.ANDROID_M3,
                                                segmentPosition = position,
                                                containerColor = colors.surfacePopover,
                                                showChevron = true,
                                                onClick = row.onClick,
                                                leadingContent = {
                                                    PocketIonLeadingIconBox(
                                                        icon = row.icon,
                                                        slot = row.slot,
                                                    )
                                                },
                                                modifier = Modifier.testTag(row.testTag),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val waiting = snapshot.waitingTasks
                    val running = snapshot.runningTasks
                    val finished = snapshot.finishedTasks

                    if (waiting.isNotEmpty()) {
                        item(key = "tasks-waiting") {
                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s10)) {
                                Text(
                                    text = tr("Needs you", "需要你处理"),
                                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = spacing.s16),
                                )
                                PocketIonSegmentedGroup {
                                    waiting.forEachIndexed { index, task ->
                                        ActivityWaitingTaskRow(
                                            task = task,
                                            language = language,
                                            position = PocketIonSegmentedPosition.forIndex(index, waiting.size),
                                            onOpenTask = { onOpenTask(task.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (running.isNotEmpty()) {
                        item(key = "tasks-running") {
                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s10)) {
                                Text(
                                    text = tr("Running", "运行中"),
                                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = spacing.s16),
                                )
                                PocketIonSegmentedGroup {
                                    running.forEachIndexed { index, task ->
                                        ActivityRunningTaskRow(
                                            task = task,
                                            runtimeBadgeLabel = runtimeBadgeLabel,
                                            seconds = seconds,
                                            language = language,
                                            position = PocketIonSegmentedPosition.forIndex(index, running.size),
                                            onOpenTask = { onOpenTask(task.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (finished.isNotEmpty()) {
                        item(key = "tasks-finished") {
                            Column(verticalArrangement = Arrangement.spacedBy(spacing.s10)) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(style.radii.sm8))
                                        .clickable(role = Role.Button, onClick = onToggleFinished)
                                        .padding(horizontal = spacing.s16, vertical = spacing.s4),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                                ) {
                                    Text(
                                        text = tr("Finished today", "今日已完成"),
                                        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkSecondary,
                                    )
                                    Icon(
                                        imageVector = if (isFinishedExpanded) LineGlyphs.ChevronDown else LineGlyphs.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.badge),
                                    )
                                }
                                if (isFinishedExpanded) {
                                    PocketIonSegmentedGroup {
                                        finished.forEachIndexed { index, task ->
                                            ActivityFinishedTaskRow(
                                                task = task,
                                                language = language,
                                                position = PocketIonSegmentedPosition.forIndex(index, finished.size),
                                                onOpenTask = { onOpenTask(task.id) },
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

private data class SharedNoteRowSpec(
    val key: String,
    val icon: ImageVector,
    val slot: PocketIonAccentSlot,
    val title: String,
    val subtitle: String,
    val testTag: String,
    val onClick: () -> Unit,
)

internal data class ActivityTaskLeadBadge(
    val icon: ImageVector,
    val slot: PocketIonAccentSlot,
)

internal fun activityTaskKindIcon(kind: ActivityTaskKind): ImageVector = when (kind) {
    ActivityTaskKind.SHELL -> Icons.Rounded.Terminal
    ActivityTaskKind.SUBAGENT -> SolidGlyphs.Sparkle
    ActivityTaskKind.WORKFLOW -> Icons.Rounded.AccountTree
    ActivityTaskKind.BACKGROUND -> Icons.Rounded.Bolt
}

internal fun activityTaskLeadBadge(task: ConversationActivityTask): ActivityTaskLeadBadge = when {
    task.isWaiting -> ActivityTaskLeadBadge(
        icon = activityTaskKindIcon(task.kind),
        slot = PocketIonAccentSlot.AMBER,
    )
    task.isRunning -> ActivityTaskLeadBadge(
        icon = activityTaskKindIcon(task.kind),
        slot = PocketIonAccentSlot.ION_BLUE,
    )
    task.status == CortexStepStatus.ERROR -> ActivityTaskLeadBadge(
        icon = Icons.Rounded.Close,
        slot = PocketIonAccentSlot.CORAL,
    )
    else -> ActivityTaskLeadBadge(
        icon = Icons.Rounded.Check,
        slot = PocketIonAccentSlot.EMERALD,
    )
}

@Composable
private fun ActivityWaitingTaskRow(
    task: ConversationActivityTask,
    language: AppLanguage,
    position: PocketIonSegmentedPosition,
    onOpenTask: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val shape = pocketIonSegmentedShape(position)
    val subtitle = task.waitingApprovalTitle?.trim()?.takeIf { it.isNotEmpty() }
        ?: task.subtitleLine(language)
    val badge = activityTaskLeadBadge(task)

    Surface(
        onClick = onOpenTask,
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
            .testTag("activity-task-row-${task.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s16, vertical = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s16),
        ) {
            PocketIonLeadingIconBox(
                icon = badge.icon,
                slot = badge.slot,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = task.title,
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
            Surface(
                onClick = onOpenTask,
                shape = CircleShape,
                color = colors.monochromeCtaBackground,
                shadowElevation = 0.dp,
                modifier = Modifier.height(spacing.s32 + spacing.s2),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = spacing.s14),
                ) {
                    Text(
                        text = tr("Review", "审批"),
                        style = style.typography.eyebrow,
                        color = colors.monochromeCtaForeground,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityRunningTaskRow(
    task: ConversationActivityTask,
    runtimeBadgeLabel: String,
    seconds: PageSeconds,
    language: AppLanguage,
    position: PocketIonSegmentedPosition,
    onOpenTask: () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val badge = activityTaskLeadBadge(task)
    PocketIonListRow(
        title = task.title,
        subtitleContent = { RunningTaskSubtitle(task, seconds, language) },
        trailingValue = runtimeBadgeLabel,
        rhythm = PocketIonRowRhythm.ANDROID_M3,
        segmentPosition = position,
        containerColor = colors.surfacePopover,
        onClick = onOpenTask,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = badge.icon,
                slot = badge.slot,
            )
        },
        modifier = Modifier.testTag("activity-task-row-${task.id}"),
    )
}

/** `Shell · Running · 0:42`, without the clock when nobody knows when it began. */
@Composable
internal fun RunningTaskSubtitle(task: ConversationActivityTask, seconds: PageSeconds, language: AppLanguage) {
    val style = LocalPocketIonStyle.current
    val textStyle = style.typography.rowSubtitle
    val showsClock = LocalPageNow.current.isKnown(task.startedAtEpochMs)
    Row(horizontalArrangement = Arrangement.spacedBy(style.spacing.s4)) {
        Text(
            text = if (showsClock) "${task.subtitleLine(language)} ·" else task.subtitleLine(language),
            style = textStyle,
            color = style.colors.inkSecondary,
            maxLines = if (showsClock) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
        )
        if (showsClock) {
            // Chinese words are taller than digits: on one baseline they still read as one line.
            RunningClock(
                task.startedAtEpochMs, seconds, Modifier.alignByBaseline().testTag("activity-task-clock-${task.id}"), textStyle,
            )
        }
    }
}

@Composable
private fun ActivityFinishedTaskRow(
    task: ConversationActivityTask,
    language: AppLanguage,
    position: PocketIonSegmentedPosition,
    onOpenTask: () -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val badge = activityTaskLeadBadge(task)
    PocketIonListRow(
        title = task.title,
        subtitle = task.subtitleLine(language),
        rhythm = PocketIonRowRhythm.ANDROID_M3,
        segmentPosition = position,
        containerColor = colors.surfacePopover,
        showChevron = true,
        onClick = onOpenTask,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = badge.icon,
                slot = badge.slot,
            )
        },
        modifier = Modifier.testTag("activity-task-row-${task.id}"),
    )
}

@Composable
internal fun SwarmHierarchyTreeSection(
    board: SwarmBoardPayload,
    waitingCount: Int,
    onOpenWorker: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val doneCount = remember(board.members) {
        board.members.count { it.status == CortexStepStatus.DONE }
    }
    val totalCount = board.members.size
    val orchestratorSummary = if (board.title.isNotBlank()) {
        tr("${board.title} · $doneCount of $totalCount done", "${board.title} · 已完成 $doneCount/$totalCount")
    } else {
        tr("Split into $totalCount tasks · $doneCount of $totalCount done", "拆分为 $totalCount 项任务 · 已完成 $doneCount/$totalCount")
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Parent Orchestrator Card (`102` / `v2-and-activity-swarm.png`)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(radii.card),
            color = colors.surfacePopover,
            border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.s14),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                PocketIonLeadingIconBox(
                    icon = SolidGlyphs.Sparkle,
                    slot = PocketIonAccentSlot.ION_BLUE,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    Text(
                        text = tr("Orchestrator", "编排器"),
                        style = style.typography.bodyEmphasis,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = orchestratorSummary,
                        style = style.typography.secondary,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PocketIonBrandMark(
                    size = style.iconSizes.androidBar + spacing.s2,
                    status = if (waitingCount > 0) PocketIonBrandMarkStatus.NEEDS_YOU else PocketIonBrandMarkStatus.NONE,
                )
            }
        }

        // Tree branch connectors (`16dp` vertical hairlines connecting parent to worker cards)
        val connectorCount = board.members.size.coerceIn(1, 3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.s16),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            repeat(connectorCount) {
                Box(
                    modifier = Modifier
                        .width(style.metrics.dividerThickness)
                        .fillMaxHeight()
                        .background(colors.cardBorder),
                )
            }
        }

        // Horizontal Worker Cards Row (`gap = 8dp`; equal-width up to 3, scrollable when >3)
        if (board.members.size <= 3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                board.members.forEach { member ->
                    SwarmWorkerMiniCard(
                        member = member,
                        onClick = { onOpenWorker(member.name) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                board.members.forEach { member ->
                    SwarmWorkerMiniCard(
                        member = member,
                        onClick = { onOpenWorker(member.name) },
                        modifier = Modifier.width(132.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwarmWorkerMiniCard(
    member: SwarmMemberItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(style.radii.card)

    val markStatus = when (member.status) {
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> PocketIonBrandMarkStatus.NEEDS_YOU
        CortexStepStatus.ERROR -> PocketIonBrandMarkStatus.FAILED
        // Also a finished one: nobody has to read what an agent wrote.
        else -> PocketIonBrandMarkStatus.NONE
    }
    val statusLabel = when (member.status) {
        CortexStepStatus.DONE -> tr("Done", "已完成")
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> tr("Needs you", "待审批")
        CortexStepStatus.ERROR -> tr("Failed", "出错")
        CortexStepStatus.CANCELLED -> tr("Stopped", "已停止")
        else -> tr("Working", "运行中")
    }
    val statusColor = when (member.status) {
        CortexStepStatus.DONE -> colors.slotEmeraldText
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> colors.slotAmberText
        CortexStepStatus.ERROR -> colors.slotCoralText
        CortexStepStatus.CANCELLED -> colors.inkMuted
        else -> colors.slotIonBlueText
    }
    val summaryText = member.currentTask?.trim()?.takeIf { it.isNotEmpty() }
        ?: member.role.trim().ifEmpty { statusLabel }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = shape,
        color = colors.surfacePopover,
        border = if (colors.isDark) null else BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        shadowElevation = 0.dp,
        modifier = modifier
            .antigravityTactilePress(
                interactionSource = interactionSource,
                pressedScale = AntigravityMotion.ModelSwitch.PRESS_SCALE,
            )
            .testTag("swarm-member-${member.name}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.s12),
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                PocketIonBrandMark(size = style.iconSizes.mark, status = markStatus)
                Text(
                    text = member.name,
                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = summaryText,
                style = style.typography.secondary,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusLabel,
                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActivityTaskDetailContent(
    task: ConversationActivityTask?,
    language: AppLanguage,
    copiedKey: String?,
    onBack: () -> Unit,
    onCopy: (key: String, text: String) -> Unit,
    onStop: (ConversationActivityTask) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val seconds = rememberPageSeconds()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("sheet-activity-task-detail"),
        verticalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = style.metrics.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                PocketIonTopBarIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = tr("Back", "返回"),
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-activity-back"),
                )
                Text(
                    text = task?.detailNavigationTitle(language) ?: tr("Details", "详情"),
                    style = style.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (task != null) {
                TaskStatusBadge(task = task)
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
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = spacing.s24),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
            ) {
                item(key = "task-title") {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                        Text(
                            text = task.title,
                            style = style.typography.headline,
                            color = colors.inkReading,
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            task.cwd?.takeIf { it.isNotBlank() }?.let { cwd ->
                                DetailMetadataChip(icon = SolidGlyphs.Folder, text = cwd, monospace = true)
                            }
                            task.modelLabel?.takeIf { it.isNotBlank() }?.let { model ->
                                DetailMetadataChip(icon = SolidGlyphs.Sparkle, text = model, monospace = false)
                            }
                            if (task.isRunning && LocalPageNow.current.isKnown(task.startedAtEpochMs)) {
                                DetailMetadataChip(icon = null) {
                                    RunningClock(task.startedAtEpochMs, seconds, textStyle = style.typography.mono12)
                                }
                            } else {
                                task.durationText(language)?.let { dur ->
                                    DetailMetadataChip(icon = null, text = dur, monospace = true)
                                }
                            }
                        }
                    }
                }

                val waitingTitle = task.waitingApprovalTitle
                if (task.isWaiting && !waitingTitle.isNullOrBlank()) {
                    item(key = "task-waiting-note") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(style.radii.card),
                            color = colors.slotAmber.copy(alpha = if (colors.isDark) 0.14f else 0.12f),
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(spacing.s12),
                                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = colors.slotAmberText,
                                    modifier = Modifier.size(style.iconSizes.badge),
                                )
                                Text(
                                    text = waitingTitle,
                                    style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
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
                        isPlaceholder = task.outputText == null,
                        onCopy = onCopy,
                    )
                }

                if (task.canStop) {
                    item(key = "task-stop-cta") {
                        PocketIonDestructiveButton(
                            text = tr("Stop Task", "停止任务"),
                            onClick = { onStop(task) },
                            leadingIcon = Icons.Rounded.Stop,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-activity-stop-task"),
                        )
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
    activeCascadeId: String,
    onBack: () -> Unit,
    onOpenWorkerConversation: ((String) -> Unit)?,
    onMentionInChat: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("sheet-swarm-worker-detail"),
        verticalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = style.metrics.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                PocketIonTopBarIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = tr("Back", "返回"),
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-activity-back"),
                )
                Text(
                    text = member?.let { "@${it.name}" } ?: tr("Specialist", "成员详情"),
                    style = style.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (member != null) {
                val statusSlot = when (member.status) {
                    CortexStepStatus.DONE -> PocketIonAccentSlot.EMERALD
                    CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> PocketIonAccentSlot.AMBER
                    CortexStepStatus.ERROR -> PocketIonAccentSlot.CORAL
                    CortexStepStatus.CANCELLED -> PocketIonAccentSlot.NEUTRAL
                    else -> PocketIonAccentSlot.ION_BLUE
                }
                val statusLabel = when (member.status) {
                    CortexStepStatus.DONE -> tr("Done", "已完成")
                    CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> tr("Needs you", "待审批")
                    CortexStepStatus.ERROR -> tr("Error", "出错")
                    CortexStepStatus.CANCELLED -> tr("Stopped", "已停止")
                    else -> tr("Working", "运行中")
                }
                PocketIonStatusPill(text = statusLabel, slot = statusSlot)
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
                    style = style.typography.bodyMedium,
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
                contentPadding = PaddingValues(bottom = spacing.s24),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
            ) {
                if (member.role.isNotBlank()) {
                    item(key = "worker-role") {
                        Text(
                            text = member.role,
                            style = style.typography.headline,
                            color = colors.inkReading,
                            modifier = Modifier.padding(horizontal = spacing.s4),
                        )
                    }
                }

                member.currentTask?.trim()?.takeIf { it.isNotEmpty() }?.let { taskText ->
                    item(key = "worker-assignment") {
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.s6)) {
                            Text(
                                text = tr("Assignment", "当前分配"),
                                style = style.typography.eyebrow,
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(horizontal = spacing.s4),
                            )
                            PocketIonGroupedCard(
                                containerColor = colors.surfacePopover,
                                borderColor = if (colors.isDark) Color.Transparent else colors.cardBorder,
                            ) {
                                Text(
                                    text = taskText,
                                    style = style.typography.bodyMedium,
                                    color = colors.inkReading,
                                    modifier = Modifier.padding(spacing.s14),
                                )
                            }
                        }
                    }
                }

                item(key = "worker-posts") {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.s8)) {
                        Text(
                            text = tr("Board Posts (${relatedPosts.size})", "相关讨论 (${relatedPosts.size})"),
                            style = style.typography.eyebrow,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = spacing.s4),
                        )
                        if (relatedPosts.isEmpty()) {
                            PocketIonGroupedCard(
                                containerColor = colors.surfacePopover,
                                borderColor = if (colors.isDark) Color.Transparent else colors.cardBorder,
                            ) {
                                Text(
                                    text = tr(
                                        "No board posts mentioning @${member.name} yet.",
                                        "暂无涉及 @${member.name} 的讨论记录。",
                                    ),
                                    style = style.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(spacing.s14),
                                )
                            }
                        }
                        relatedPosts.forEach { post ->
                            key(post.id) { SwarmPostCard(post = post) }
                        }
                    }
                }

                val openableWorkerConversationId = member.conversationId
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && it != activeCascadeId && onOpenWorkerConversation != null }

                if (openableWorkerConversationId != null) {
                    item(key = "worker-open-conversation-cta") {
                        PocketIonPrimaryButton(
                            text = tr("Open @${member.name} Conversation", "查看 @${member.name} 对话"),
                            onClick = { onOpenWorkerConversation?.invoke(openableWorkerConversationId) },
                            leadingIcon = Icons.Rounded.OpenInNew,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-swarm-open-worker-${member.name}"),
                        )
                    }
                }

                item(key = "worker-mention-cta") {
                    if (openableWorkerConversationId != null) {
                        PocketIonSecondaryButton(
                            text = tr("Message @${member.name} in Chat", "在主对话中 @${member.name}"),
                            onClick = { onMentionInChat(member.name) },
                            leadingIcon = Icons.Rounded.AlternateEmail,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-swarm-mention-${member.name}"),
                        )
                    } else {
                        PocketIonPrimaryButton(
                            text = tr("Message @${member.name} in Chat", "在主对话中 @${member.name}"),
                            onClick = { onMentionInChat(member.name) },
                            leadingIcon = Icons.Rounded.AlternateEmail,
                            size = PocketIonButtonSize.REGULAR_48,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-swarm-mention-${member.name}"),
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
    onBack: () -> Unit,
    onSelectMemberFilter: (String?) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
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
        verticalArrangement = Arrangement.spacedBy(spacing.s10),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = style.metrics.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PocketIonTopBarIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = tr("Back", "返回"),
                onClick = onBack,
                modifier = Modifier.testTag("btn-activity-back"),
            )
            Text(
                text = tr("Discussion Board", "共享讨论板"),
                style = style.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.inkReading,
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = spacing.s24),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            if (board != null && board.members.isNotEmpty()) {
                item(key = "board-filter-strip") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    ) {
                        PocketIonFilterPill(
                            label = tr("All", "全部"),
                            selected = memberFilter == null,
                            onClick = { onSelectMemberFilter(null) },
                        )
                        board.members.forEach { member ->
                            val isSelected = memberFilter == member.name
                            PocketIonFilterPill(
                                label = "@${member.name}",
                                selected = isSelected,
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
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = spacing.s4),
                    )
                }
            } else {
                itemsIndexed(filteredPosts, key = { idx, p -> "board-post-$idx-${p.id}" }) { _, post ->
                    SwarmPostCard(post = post)
                }
            }
        }
    }
}

@Composable
private fun SwarmPostCard(
    post: SwarmBoardPost,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val mentions = remember(post.body) { ConversationActivitySnapshot.extractMentions(post.body) }

    PocketIonGroupedCard(
        containerColor = colors.surfacePopover,
        borderColor = if (colors.isDark) Color.Transparent else colors.cardBorder,
        cornerRadius = style.radii.card,
    ) {
        Column(
            modifier = Modifier.padding(spacing.s14),
            verticalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "@${post.author}",
                        style = style.typography.monoEmphasis,
                        color = colors.slotIonBlueText,
                    )
                    if (mentions.isNotEmpty()) {
                        Text(
                            text = "→ " + mentions.joinToString(" ") { "@$it" },
                            style = style.typography.mono12,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                SwarmPostTime(post)
            }
            Text(
                text = post.body,
                style = style.typography.bodyMedium,
                color = colors.inkBody,
            )
        }
    }
}

/** When it was written, or the computer's own text when that could not be read as a time. */
@Composable
internal fun SwarmPostTime(post: SwarmBoardPost) {
    val tag = Modifier.testTag("swarm-post-time-${post.id}")
    if (LocalPageNow.current.isKnown(post.createdAtEpochMs)) {
        TimeText(thenMs = post.createdAtEpochMs, modifier = tag)
    } else if (post.timestampLabel.isNotBlank()) {
        TimeLabel(text = post.timestampLabel, spoken = null, modifier = tag)
    }
}

@Composable
private fun TaskStatusBadge(task: ConversationActivityTask) {
    val slot = when {
        task.isWaiting -> PocketIonAccentSlot.AMBER
        task.isRunning -> PocketIonAccentSlot.ION_BLUE
        task.status == CortexStepStatus.ERROR -> PocketIonAccentSlot.CORAL
        else -> PocketIonAccentSlot.EMERALD
    }
    val exitCode = task.exitCode
    val label = when {
        task.isWaiting -> tr("Needs you", "待审批")
        task.isRunning -> tr("Running", "运行中")
        exitCode != null -> "exit $exitCode"
        task.status == CortexStepStatus.ERROR -> tr("Failed", "失败")
        task.status == CortexStepStatus.CANCELLED -> tr("Stopped", "已停止")
        else -> tr("Done", "已完成")
    }
    PocketIonStatusPill(text = label, slot = slot)
}

@Composable
private fun DetailMetadataChip(
    icon: ImageVector?,
    text: String,
    monospace: Boolean,
) {
    val style = LocalPocketIonStyle.current
    DetailMetadataChip(icon = icon) {
        Text(
            text = text,
            style = if (monospace) style.typography.mono12 else style.typography.labelMedium,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailMetadataChip(icon: ImageVector?, text: @Composable () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Surface(
        shape = CircleShape,
        color = colors.surfaceWell,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.s10, vertical = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s4),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
            }
            text()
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
    isPlaceholder: Boolean = false,
    onCopy: (key: String, text: String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isCopied = copiedKey == copyKey

    Column(verticalArrangement = Arrangement.spacedBy(spacing.s6)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = style.typography.eyebrow,
                color = colors.inkSecondary,
            )
            if (!isPlaceholder) {
                IconButton(
                    onClick = { onCopy(copyKey, rawText) },
                    modifier = Modifier
                        .size(style.metrics.minTouchTarget)
                        .testTag("btn-copy-$copyKey"),
                ) {
                    Icon(
                        imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = tr("Copy $title", "复制$title"),
                        tint = if (isCopied) colors.slotEmeraldText else colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.row),
                    )
                }
            }
        }

        PocketIonGroupedCard(
            containerColor = colors.surfaceCodeBlock,
            borderColor = colors.cardBorder,
            cornerRadius = style.radii.codeBlock,
        ) {
            SelectionContainer {
                if (isHighlightedShell) {
                    val highlighted = remember(
                        rawText,
                        colors.syntaxFunction,
                        colors.syntaxString,
                        colors.syntaxKeyword,
                        colors.syntaxProperty,
                    ) {
                        highlightShellCommand(
                            command = rawText,
                            cmdColor = colors.syntaxFunction,
                            strColor = colors.syntaxString,
                            kwColor = colors.syntaxKeyword,
                            flagColor = colors.syntaxProperty,
                        )
                    }
                    Text(
                        text = highlighted,
                        style = style.typography.mono,
                        color = colors.inkReading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(spacing.s14),
                    )
                } else {
                    Text(
                        text = rawText,
                        style = style.typography.mono,
                        color = if (isPlaceholder) colors.inkMuted else colors.inkReading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(spacing.s14),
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

private fun highlightShellCommand(
    command: String,
    cmdColor: Color,
    strColor: Color,
    kwColor: Color,
    flagColor: Color,
): AnnotatedString {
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
