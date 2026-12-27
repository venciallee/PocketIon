package dev.antigravity.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonMarkdownDocumentLazyList
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.components.PocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.PocketIonWaitingRoom
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.components.shareText
import dev.antigravity.android.core.ui.components.spokenAs
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.StateCardRoom
import dev.antigravity.android.ui.answerWaitingStep
import dev.antigravity.android.ui.conversationPageContent
import dev.antigravity.android.ui.hasAnswerFailed
import dev.antigravity.android.ui.isFailure
import dev.antigravity.android.ui.rememberConversationComputer
import dev.antigravity.android.ui.rememberPageRetry
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val VERIFY_PLAN_PREVIEW_MARKDOWN = """### Goal
Per-tenant token bucket on `POST /transfers`, configurable, p99 overhead under 5 ms.

### Changes
1. Add `middleware/ratelimit.go` with a Redis-backed bucket
2. Read limits from `config/limits.yaml`, hot-reload on change
3. Return **429** with `Retry-After`

### Verification
1. Table-driven tests with `-race`
2. Load test at 2000 rps against staging"""

/**
 * Board 113 (`v2-and-plan-review.png`) Implementation Plan Review screen:
 * - Material 3 Top App Bar (`×` Close, `"Implementation Plan"` + conversation title, Share + More)
 * - Clean full-bleed Markdown reading surface with version metadata caption
 * - Docked bottom bar with `"Want changes? Reply in the conversation."` hint and full-width
 *   monochrome `"Approve plan"` capsule CTA wired directly to `coordinator.resolveWaitingInteraction`
 *   (or `coordinator.sendMessage` fallback when no waiting gate is open).
 */
@Composable
fun ImplementationPlanReviewScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    onProceed: () -> Unit = onBack,
    modifier: Modifier = Modifier,
    /** Outlives this screen, so leaving it does not cancel an approval that is being sent. */
    sendScope: CoroutineScope? = null,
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

    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = chatState.activeCascadeId.ifBlank { if (isVerify) "cas-rate-limiter" else "" }

    val visibleArtifacts = remember(reviewState.artifacts) {
        reviewState.artifacts.filter { it.isUserVisibleArtifact }
    }
    val livePlanArtifact = remember(visibleArtifacts, reviewState.selectedArtifactPath, isVerify) {
        if (isVerify) {
            null
        } else {
            visibleArtifacts.firstOrNull {
                it.artifactPath == reviewState.selectedArtifactPath && it.kind == ArtifactKind.IMPLEMENTATION_PLAN
            } ?: visibleArtifacts.firstOrNull {
                it.kind == ArtifactKind.IMPLEMENTATION_PLAN
            } ?: visibleArtifacts.firstOrNull {
                it.artifactPath == reviewState.selectedArtifactPath
            }
        }
    }
    val waitingStep = remember(chatState.activeSteps) {
        // This screen shows the plan, so approving it must not run an action that waits separately.
        chatState.activeSteps.lastOrNull { it.asksOnlyForReview }
    }
    val isAwaitingReview = isVerify || (livePlanArtifact != null && (livePlanArtifact.requestFeedback || waitingStep != null))
    val activeSummary = remember(syncState.summaries, activeCascadeId) {
        syncState.summaries.firstOrNull {
            it.cascadeId == activeCascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
        }
    }

    // Without a computer to ask a read ends at once and says nothing, so only one that got an answer counts.
    var hasReadArtifacts by remember(activeCascadeId) { mutableStateOf(isVerify || activeCascadeId.isBlank()) }
    val computer = rememberConversationComputer(coordinator, activeSummary, activeCascadeId)
    var isApprovingHere by remember(activeCascadeId) { mutableStateOf(false) }
    // The approval outlives this screen, so coming back must not offer to send it a second time.
    val isApproving = isApprovingHere || chatState.hasInFlightSend(activeCascadeId) ||
        (waitingStep != null && chatState.isSubmittingApproval(activeCascadeId, waitingStep))
    val haptics = rememberAntigravityHaptics()
    var approvalError by remember(activeCascadeId) { mutableStateOf<String?>(null) }
    var copiedNotice by remember(activeCascadeId) { mutableStateOf<String?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    // The words of the plan can come with a second read. Until that one has ended nobody can say that it failed.
    var resolvedLiveContent by remember(livePlanArtifact?.artifactPath) { mutableStateOf<String?>(null) }
    var wordsFailure by remember(livePlanArtifact?.artifactPath) { mutableStateOf<SheetListFailure?>(null) }

    val loadPlan: suspend () -> Unit = {
        try {
            val client = coordinator.connectionStore.activeClient()
            coordinator.reviewStore.refreshArtifacts(
                client = client,
                cascadeId = activeCascadeId,
                fallbackSteps = coordinator.chatState.value.activeSteps,
            )
            hasReadArtifacts = hasReadArtifacts ||
                (client != null && coordinator.reviewStore.state.value.artifactsLoadFailure == null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Step-synthesized artifacts remain visible when GetArtifactSnapshots is unavailable.
            coordinator.connectionStore.recordDiagnosticEvent("Plan.failed", e.message.orEmpty())
        }
    }
    // It runs again when there is a computer to ask.
    LaunchedEffect(activeCascadeId, computer.canAnswer) {
        if (!isVerify && activeCascadeId.isNotBlank()) loadPlan()
    }

    val loadPlanWords: suspend () -> Unit = {
        val target = livePlanArtifact
        if (!isVerify && target != null && target.content.isBlank()) {
            wordsFailure = null
            val file = coordinator.readConversationFile(target.artifactPath, activeCascadeId)
            resolvedLiveContent = file.resource?.textContent ?: resolvedLiveContent
            // A plan that came without words can't be used.
            wordsFailure = file.failure ?: SheetListFailure(SheetListFailure.Kind.OTHER).takeIf { file.resource != null }
        }
    }
    LaunchedEffect(livePlanArtifact?.artifactPath, livePlanArtifact?.content, computer.canAnswer) {
        loadPlanWords()
    }

    val headerSubtitle = when {
        isVerify -> "Add rate limiter"
        !activeSummary?.title.isNullOrBlank() -> activeSummary?.title?.trim().orEmpty()
        livePlanArtifact != null -> FilePatchDiff.cleanDisplayFilePath(livePlanArtifact.artifactPath)
        else -> ""
    }

    val effectiveMarkdown = remember(isVerify, livePlanArtifact?.content, resolvedLiveContent) {
        if (isVerify) {
            VERIFY_PLAN_PREVIEW_MARKDOWN
        } else {
            livePlanArtifact?.content?.ifBlank { resolvedLiveContent.orEmpty() }.orEmpty()
        }
    }
    // The plan is known, so an answer without its words is a failure, never "no plan yet".
    val isPlanKnown = livePlanArtifact != null || isVerify
    val loadFailure = if (isPlanKnown) wordsFailure else reviewState.artifactsLoadFailure
    val retry = rememberPageRetry(coordinator, activeCascadeId)
    val pageContent = retry.shown(
        now = conversationPageContent(
            hasContent = effectiveMarkdown.isNotBlank(),
            hasRead = hasReadArtifacts && !isPlanKnown,
            failure = loadFailure,
            computer = if (isPlanKnown) computer.copy(isMissing = false) else computer,
        ),
        computer = computer,
    )
    val loadAgain: () -> Unit = {
        retry.run(computer) {
            loadPlan()
            loadPlanWords()
        }
    }
    val planVersion = if (isVerify) {
        reviewState.selectedArtifact?.version ?: 2
    } else {
        livePlanArtifact?.version ?: 1
    }
    val planUpdatedAtMs = (if (isVerify) reviewState.selectedArtifact else livePlanArtifact)?.updatedAtEpochMs

    val toast = LocalPocketIonToast.current
    val sharePlan: () -> Unit = {
        if (effectiveMarkdown.isNotBlank()) {
            toast.shareArtifactPlainText(
                context = context,
                subject = livePlanArtifact?.title ?: lang.t("Implementation plan", "实施计划"),
                body = effectiveMarkdown,
            )
        }
    }

    val copyPlanText: (String, String) -> Unit = { text, notice ->
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText("Implementation plan", text))
        copiedNotice = notice
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            PocketIonTopAppBar(
                title = tr("Implementation plan", "实施计划"),
                modifier = Modifier.statusBarsPadding(),
                navigationIcon = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = UeWords.close(lang),
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-back-from-plan"),
                    )
                },
                subtitle = headerSubtitle,
                actions = {
                    if (effectiveMarkdown.isNotBlank()) {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.Share,
                            contentDescription = tr("Share", "分享"),
                            onClick = sharePlan,
                            modifier = Modifier.testTag("btn-plan-share"),
                        )
                    }
                    Box {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = tr("More", "更多"),
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("btn-plan-more"),
                        )
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = colors.surfaceMenu,
                        ) {
                            if (effectiveMarkdown.isNotBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Copy plan", "复制计划内容"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        copyPlanText(
                                            effectiveMarkdown,
                                            UeWords.copied(UeWords.planFile(lang), lang),
                                        )
                                    },
                                )
                            }
                            if (livePlanArtifact != null) {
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
                                        copyPlanText(
                                            FilePatchDiff.cleanDisplayFilePath(livePlanArtifact.artifactPath),
                                            UeWords.copied(lang.t("Path", "路径"), lang),
                                        )
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (isVerify || isAwaitingReview) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceElevated)
                        .navigationBarsPadding()
                        .padding(
                            start = spacing.s16,
                            end = spacing.s16,
                            top = spacing.s10,
                            bottom = spacing.s16,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Text(
                        text = tr(
                            "Want changes? Reply in the conversation.",
                            "需要调整？直接在对话中回复即可。",
                        ),
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PocketIonPrimaryButton(
                        text = tr("Approve plan", "批准计划"),
                        onClick = {
                            if (isApproving) return@PocketIonPrimaryButton
                            approvalError = null
                            if (isVerify) {
                                if (coordinator.isInteractiveDemoMode && waitingStep != null) {
                                    coordinator.answerRequestLocally(
                                        cascadeId = activeCascadeId,
                                        stepIndex = waitingStep.stepIndex,
                                        approved = true,
                                        waitingInteractionKey = waitingStep.waitingInteractionKey,
                                    )
                                }
                                coordinator.reviewStore.proceedPlan()
                                onProceed()
                                return@PocketIonPrimaryButton
                            }
                            isApprovingHere = true
                            val askedAtMs = SystemClock.elapsedRealtime()
                            (sendScope ?: scope).launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    coordinator.notifyUserTaskDispatched()
                                    val targetWaiting = waitingStep
                                    var isApplied = true
                                    if (activeCascadeId.isNotBlank() && targetWaiting != null) {
                                        isApplied = coordinator.answerWaitingStep(
                                            cascadeId = activeCascadeId,
                                            step = targetWaiting,
                                            decision = InteractionDecision.AllowOnce,
                                            summary = activeSummary,
                                        )
                                    } else if (activeCascadeId.isNotBlank()) {
                                        coordinator.sendMessage(
                                            cascadeId = activeCascadeId,
                                            message = "Approved. Please proceed with the implementation plan.",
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
                                    }
                                    coordinator.reviewStore.proceedPlan()
                                    // The user may have left already; do not navigate away from where they are now.
                                    if (scope.isActive) {
                                        if (isApplied) {
                                            haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
                                        }
                                        onProceed()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    if (scope.isActive && coordinator.hasAnswerFailed(activeCascadeId)) haptics.failed()
                                    approvalError = couldntBecause(
                                        what = lang.t("approve the plan", "批准计划"),
                                        error = t,
                                        computerName = computer.name,
                                        isCloudRelay = coordinator.connectionState.value.activeHost?.channel ==
                                            RemoteConnectionChannel.CLOUD_RELAY,
                                        lang = lang,
                                    )
                                } finally {
                                    isApprovingHere = false
                                }
                            }
                        },
                        size = PocketIonButtonSize.MEDIUM_56,
                        isLoading = isApproving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn-plan-proceed"),
                    )
                }
            }
        },
    ) { innerPadding ->
        val loading = rememberPocketIonLoadingState(isLoading = pageContent == PageContent.BARS)
        if (loading.isWaiting || livePlanArtifact == null && !isVerify) {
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
                            label = UeWords.loading(tr("the plan", "计划"), lang),
                        )
                    }
                } else {
                    StateCardRoom(
                        modifier = Modifier
                            .graphicsLayer { alpha = loading.contentAlpha }
                            .padding(horizontal = spacing.s16),
                    ) {
                        PlanNothing(
                            content = pageContent,
                            computerName = computer.name,
                            isTryingAgain = retry.isRunning,
                            onRetry = loadAgain,
                            failure = loadFailure,
                        )
                    }
                }
            }
            return@Scaffold
        }

        if (pageContent == PageContent.CONTENT) {
            PocketIonMarkdownDocumentLazyList(
                markdown = effectiveMarkdown,
                contentPadding = PaddingValues(
                    start = spacing.s20,
                    end = spacing.s20,
                    top = TopBarPolicy.contentTop().dp,
                    bottom = spacing.s12,
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .graphicsLayer { alpha = loading.contentAlpha },
                header = {
                    approvalError?.let { errorText ->
                        item(key = "plan-approval-error") {
                            PocketIonStatusBanner(
                                title = errorText,
                                tone = PocketIonBannerTone.ERROR,
                            )
                            Spacer(modifier = Modifier.height(spacing.s10))
                        }
                    }

                    copiedNotice?.let { notice ->
                        item(key = "plan-copied-notice") {
                            PocketIonStatusBanner(
                                title = notice,
                                tone = PocketIonBannerTone.INFO,
                            )
                            Spacer(modifier = Modifier.height(spacing.s10))
                        }
                    }

                    item(key = "plan-meta-caption") {
                        ArtifactVersionCaption(
                            version = planVersion,
                            updatedAtMs = planUpdatedAtMs,
                            textStyle = style.typography.bodySmall,
                            modifier = Modifier.padding(bottom = spacing.s14),
                        )
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .graphicsLayer { alpha = loading.contentAlpha }
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.s20)
                    .padding(top = TopBarPolicy.contentTop().dp, bottom = spacing.s12),
                verticalArrangement = Arrangement.spacedBy(spacing.s10),
            ) {
                approvalError?.let { errorText ->
                    PocketIonStatusBanner(
                        title = errorText,
                        tone = PocketIonBannerTone.ERROR,
                    )
                }

                copiedNotice?.let { notice ->
                    PocketIonStatusBanner(
                        title = notice,
                        tone = PocketIonBannerTone.INFO,
                    )
                }

                ArtifactVersionCaption(
                    version = planVersion,
                    updatedAtMs = planUpdatedAtMs,
                    textStyle = style.typography.bodySmall,
                    modifier = Modifier.padding(bottom = spacing.s4),
                )

                PlanNothing(
                    content = pageContent,
                    computerName = computer.name,
                    isTryingAgain = retry.isRunning,
                    onRetry = loadAgain,
                    failure = loadFailure,
                )
            }
        }
    }
}

/** No plan to read: why, or that there is none yet. */
@Composable
private fun PlanNothing(
    content: PageContent,
    computerName: String,
    isTryingAgain: Boolean,
    onRetry: () -> Unit,
    failure: SheetListFailure?,
) {
    if (content.isFailure) {
        LoadFailedCard(
            content = content,
            computerName = computerName,
            what = tr("load the plan", "加载计划"),
            failure = failure,
            isTryingAgain = isTryingAgain,
            onRetry = onRetry,
            retryTestTag = "btn-plan-retry",
            modifier = Modifier.testTag("plan-load-failed"),
        )
    } else {
        PocketIonStateCard(
            title = UeWords.noneYet(tr("plan", "计划"), LocalAppLanguage.current),
            subtitle = tr("When the agent writes one, it shows up here.", "Agent 写好计划后会显示在这里。"),
            icon = Icons.Rounded.Description,
            iconSlot = PocketIonAccentSlot.VIOLET,
            modifier = Modifier.testTag("plan-empty-state"),
        )
    }
}

internal fun PocketIonToast.shareArtifactPlainText(context: Context, subject: String, body: String) =
    attempt(whatEn = "share this artifact", whatZh = "分享此产物") {
        shareText(context, body, chooserTitle = subject, subject = subject)
    }

/** `v2 · 5m ago`, or only `v2` when nobody knows when it changed. */
@Composable
internal fun ArtifactVersionCaption(
    version: Int,
    updatedAtMs: Long?,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val now = LocalPageNow.current
    val language = LocalAppLanguage.current
    val shown = now.after("v$version", updatedAtMs, language)
    Text(
        text = shown,
        style = textStyle,
        color = LocalPocketIonStyle.current.colors.inkSecondary,
        modifier = modifier.spokenAs(shown, now.spokenAfter("v$version", updatedAtMs, language)),
    )
}
