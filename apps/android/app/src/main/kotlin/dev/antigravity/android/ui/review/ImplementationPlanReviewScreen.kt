package dev.antigravity.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonMarkdownDocumentLazyList
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.spokenAs
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.InteractionDecision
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
    val embedResolver = LocalEmbedResourceResolver.current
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

    var isLoadingPlan by remember(activeCascadeId) { mutableStateOf(false) }
    var isApprovingHere by remember(activeCascadeId) { mutableStateOf(false) }
    // The approval outlives this screen, so coming back must not offer to send it a second time.
    val isApproving = isApprovingHere || chatState.hasInFlightSend(activeCascadeId) ||
        (waitingStep != null && chatState.isSubmittingApproval(activeCascadeId, waitingStep))
    val haptics = rememberAntigravityHaptics()
    var approvalError by remember(activeCascadeId) { mutableStateOf<String?>(null) }
    var copiedNotice by remember(activeCascadeId) { mutableStateOf<String?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var resolvedLiveContent by remember(livePlanArtifact?.artifactPath) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeCascadeId) {
        if (!isVerify && activeCascadeId.isNotBlank()) {
            isLoadingPlan = true
            try {
                val client = coordinator.connectionStore.activeClient()
                coordinator.reviewStore.refreshArtifacts(
                    client = client,
                    cascadeId = activeCascadeId,
                    fallbackSteps = chatState.activeSteps,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Step-synthesized artifacts remain visible when GetArtifactSnapshots is unavailable.
            } finally {
                isLoadingPlan = false
            }
        }
    }

    LaunchedEffect(livePlanArtifact?.artifactPath, livePlanArtifact?.content, embedResolver) {
        val target = livePlanArtifact ?: return@LaunchedEffect
        if (isVerify || target.content.isNotBlank() || embedResolver == null) return@LaunchedEffect
        isLoadingPlan = true
        try {
            resolvedLiveContent = embedResolver(target.artifactPath)?.textContent
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Unavailable notice shown inline below.
        } finally {
            isLoadingPlan = false
        }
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
    val planVersion = if (isVerify) {
        reviewState.selectedArtifact?.version ?: 2
    } else {
        livePlanArtifact?.version ?: 1
    }
    val planUpdatedAtMs = (if (isVerify) reviewState.selectedArtifact else livePlanArtifact)?.updatedAtEpochMs

    val sharePlan: () -> Unit = {
        if (effectiveMarkdown.isNotBlank()) {
            shareArtifactPlainText(
                context = context,
                subject = livePlanArtifact?.title ?: lang.t("Implementation Plan", "实施计划"),
                body = effectiveMarkdown,
            )
        }
    }

    val copyPlanText: (String, String) -> Unit = { text, notice ->
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText("Implementation Plan", text))
        copiedNotice = notice
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            PocketIonTopAppBar(
                title = tr("Implementation Plan", "实施计划"),
                modifier = Modifier.statusBarsPadding(),
                navigationIcon = {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        onClick = onBack,
                        iconSize = style.iconSizes.androidBar,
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
                                            lang.t("Copied plan to clipboard", "已复制计划到剪贴板"),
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
                                            lang.t("Copied artifact path", "已复制产物路径"),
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
                                    if (activeCascadeId.isNotBlank() && targetWaiting != null) {
                                        coordinator.resolveWaitingInteraction(
                                            cascadeId = activeCascadeId,
                                            stepIndex = targetWaiting.stepIndex,
                                            decision = InteractionDecision.AllowOnce,
                                            workspaceUri = activeSummary?.workspaceUri,
                                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                                            stepOverride = targetWaiting,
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
                                        haptics.ended(hasWorked = true, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
                                        onProceed()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    if (scope.isActive) haptics.failed()
                                    approvalError = t.message?.takeIf { it.isNotBlank() }
                                        ?: lang.t("Failed to approve plan. Please try again.", "批准计划失败，请重试。")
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
        if (!isVerify && livePlanArtifact == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = spacing.s16)
                    .testTag("plan-empty-state"),
                contentAlignment = Alignment.Center,
            ) {
                if (isLoadingPlan) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing.s12),
                    ) {
                        PocketIonBrandRingSpinner(size = style.metrics.progressRingHeroSize)
                        Text(
                            text = tr("Loading implementation plan…", "正在加载实施计划…"),
                            style = style.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    }
                } else {
                    PocketIonStateCard(
                        title = tr("No implementation plan yet", "当前对话暂无实施计划"),
                        subtitle = tr(
                            "When the agent writes an implementation plan for this conversation, it will appear here.",
                            "当代理为此对话生成实施计划时，将显示在这里。",
                        ),
                        icon = Icons.Rounded.Description,
                        iconSlot = PocketIonAccentSlot.VIOLET,
                    )
                }
            }
            return@Scaffold
        }

        if (effectiveMarkdown.isNotBlank()) {
            PocketIonMarkdownDocumentLazyList(
                markdown = effectiveMarkdown,
                contentPadding = PaddingValues(horizontal = spacing.s20, vertical = spacing.s12),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.s20, vertical = spacing.s12),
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

                if (isLoadingPlan) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        PocketIonBrandRingSpinner(size = style.metrics.progressRingInlineSize)
                        Text(
                            text = tr("Loading plan content…", "正在加载计划内容…"),
                            style = style.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    }
                } else {
                    PocketIonStateCard(
                        title = tr("Plan content unavailable", "暂无法加载计划内容"),
                        subtitle = tr(
                            "Plan content is unavailable on this host.",
                            "当前主机暂无法加载此计划内容。",
                        ),
                        icon = Icons.Rounded.Description,
                        iconSlot = PocketIonAccentSlot.NEUTRAL,
                    )
                }
            }
        }
    }
}

internal fun shareArtifactPlainText(
    context: Context,
    subject: String,
    body: String,
) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    val chooser = Intent.createChooser(intent, subject).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(chooser) }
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
