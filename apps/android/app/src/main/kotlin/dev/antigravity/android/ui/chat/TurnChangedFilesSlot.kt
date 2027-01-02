package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonTurnChangedFilesCard
import dev.antigravity.android.core.ui.components.PocketIonTurnDeliverableCard
import dev.antigravity.android.core.ui.components.PocketIonTurnDeliverablesMoreRow
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.hasAnswerFailed
import dev.antigravity.android.ui.review.couldntBecause
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.TurnChangesKey
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.TurnChangesAnchor
import dev.antigravity.shared.model.TurnChangesSummary
import dev.antigravity.shared.model.TurnDeliverableCard
import dev.antigravity.shared.model.TurnDeliverableKind
import dev.antigravity.shared.model.TurnDeliverablesSlot
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Unified bottom card stack placed between a completed turn's answer and its footer actions
 * (`16dp` above the first card, `UeSpec.Cards.BETWEEN` `8dp` between cards, `8dp` above actions).
 *
 * Renders:
 * 1. Turn deliverable cards (waiting plan with `Proceed`, documents, HTML pages, links) + optional `"N more ›"`.
 * 2. Per-turn Changed Files card (`GetTurnDiff(stats_only = true)` fetched lazily when not flinging).
 */
@Composable
internal fun TurnBottomCardsSlot(
    coordinator: AntigravityCoreCoordinator,
    step: CascadeStep,
    deliverablesSlot: TurnDeliverablesSlot?,
    changesAnchor: TurnChangesAnchor?,
    projectRoot: String?,
    computerName: String,
    isTimelineScrolling: Boolean,
    hasFooterActionsBelow: Boolean,
    onOpenDiffReview: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenArtifact: (ArtifactSnapshot) -> Unit,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val toast = LocalPocketIonToast.current
    val haptics = rememberAntigravityHaptics()
    val scope = rememberCoroutineScope()

    val cascadeId = step.cascadeId.ifBlank { coordinator.chatState.value.activeCascadeId }
    val scopeKey = remember(coordinator, cascadeId) { coordinator.turnChangesScopeKey(cascadeId) }
    val queryStepIndex = changesAnchor?.queryStepIndex
    val initialSummary = remember(coordinator, scopeKey, cascadeId, queryStepIndex) {
        queryStepIndex?.let { idx ->
            coordinator.turnChangesState.value.summaryFor(
                scopeKey = scopeKey,
                cascadeId = cascadeId,
                stepIndex = idx,
            )?.takeUnless { it.isEmpty }
        }
    }
    val summaryFlow = remember(coordinator, scopeKey, cascadeId, queryStepIndex) {
        if (queryStepIndex == null) {
            flowOf(null)
        } else {
            coordinator.turnChangesState
                .map { state ->
                    state.summaryFor(
                        scopeKey = scopeKey,
                        cascadeId = cascadeId,
                        stepIndex = queryStepIndex,
                    )?.takeUnless { it.isEmpty }
                }
                .distinctUntilChanged()
        }
    }
    val summary by summaryFlow.collectAsStateWithLifecycle(initialValue = initialSummary)

    LaunchedEffect(changesAnchor?.turnKey, cascadeId, isTimelineScrolling) {
        if (changesAnchor != null && !isTimelineScrolling && changesAnchor.hasEditOrCommand) {
            coordinator.requestTurnChangesSummary(
                cascadeId = cascadeId,
                stepIndex = changesAnchor.queryStepIndex,
            )
        }
    }

    val pullRequestsInSlot = remember(deliverablesSlot) {
        deliverablesSlot?.visibleCards
            ?.mapNotNull { it.pullRequest }
            ?.distinctBy { it.canonicalKey }
            .orEmpty()
    }
    val pullRequestResolutionKey = remember(pullRequestsInSlot) {
        pullRequestsInSlot.map { it.canonicalKey }.sorted().joinToString("|")
    }
    LaunchedEffect(pullRequestResolutionKey, isTimelineScrolling) {
        if (pullRequestsInSlot.isNotEmpty() && !isTimelineScrolling) {
            val candidates = pullRequestsInSlot.map { pr ->
                coordinator.orchestrationStore.state.value.resolvedPullRequest(pr)
            }
            coordinator.resolveGitHubPullRequests(candidates, forceRefresh = false)
        }
    }

    val hasDeliverables = deliverablesSlot != null && !deliverablesSlot.isEmpty
    val hasAnyCard = hasDeliverables || summary != null

    AnimatedVisibility(
        visible = hasAnyCard,
        enter = fadeIn(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion)),
        exit = fadeOut(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = spacing.s16,
                    bottom = if (hasFooterActionsBelow) spacing.s8 else 0.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(UeSpec.Cards.BETWEEN.dp),
        ) {
            if (deliverablesSlot != null && !deliverablesSlot.isEmpty) {
                for (card in deliverablesSlot.visibleCards) {
                    PocketIonTurnDeliverableCard(
                        card = card,
                        onOpen = {
                            openDeliverableCard(
                                coordinator = coordinator,
                                card = card,
                                onOpenPlanReview = onOpenPlanReview,
                                onOpenArtifact = onOpenArtifact,
                                onOpenLink = onOpenLink,
                            )
                        },
                        onProceed = {
                            val targetPath = card.artifactPath ?: "/brain/implementation_plan.md"
                            val askedAtMs = SystemClock.elapsedRealtime()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    val applied = coordinator.proceedArtifactPlan(
                                        cascadeId = cascadeId,
                                        artifactPath = targetPath,
                                    )
                                    if (scope.isActive && applied) {
                                        haptics.ended(
                                            hasWorked = true,
                                            waitedMs = SystemClock.elapsedRealtime() - askedAtMs,
                                        )
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    if (scope.isActive && coordinator.hasAnswerFailed(cascadeId)) {
                                        haptics.failed()
                                    }
                                    val comp = computerName.ifBlank { UeWords.thisComputer(lang) }
                                    val isRelay = coordinator.connectionState.value.activeHost?.channel ==
                                        RemoteConnectionChannel.CLOUD_RELAY
                                    val textEn = couldntBecause(
                                        what = "start the plan",
                                        error = t,
                                        computerName = comp,
                                        isCloudRelay = isRelay,
                                        lang = dev.antigravity.shared.model.AppLanguage.ENGLISH,
                                    )
                                    val textZh = couldntBecause(
                                        what = "开始执行计划",
                                        error = t,
                                        computerName = comp,
                                        isCloudRelay = isRelay,
                                        lang = dev.antigravity.shared.model.AppLanguage.ZH_HANS,
                                    )
                                    toast.show(
                                        dev.antigravity.shared.model.ActionFeedback(
                                            id = "plan-proceed-err-${SystemClock.elapsedRealtime()}",
                                            kind = dev.antigravity.shared.model.ActionFeedbackKind.GENERAL,
                                            textEn = textEn,
                                            textZh = textZh,
                                            tone = dev.antigravity.shared.model.ActionFeedbackTone.ERROR,
                                        ),
                                    )
                                }
                            }
                        },
                    )
                }
                if (deliverablesSlot.overflowCount > 0) {
                    PocketIonTurnDeliverablesMoreRow(
                        overflowCount = deliverablesSlot.overflowCount,
                        onClick = onOpenOverview,
                    )
                }
            }

            summary?.let { activeSummary ->
                TurnChangedFilesRowSlot(
                    coordinator = coordinator,
                    scopeKey = scopeKey,
                    cascadeId = cascadeId,
                    summary = activeSummary,
                    projectRoot = projectRoot,
                    onOpenDiffReview = onOpenDiffReview,
                )
            }
        }
    }
}

private data class TurnChangedFilesRowUiState(
    val isExpanded: Boolean,
    val offlineComputer: String?,
)

@Composable
private fun TurnChangedFilesRowSlot(
    coordinator: AntigravityCoreCoordinator,
    scopeKey: String,
    cascadeId: String,
    summary: TurnChangesSummary,
    projectRoot: String?,
    onOpenDiffReview: () -> Unit,
) {
    val key = remember(scopeKey, cascadeId, summary.requestStepIndex) {
        TurnChangesKey(scopeKey, cascadeId, summary.requestStepIndex)
    }
    val initialRowState = remember(coordinator, key) {
        val current = coordinator.turnChangesState.value
        TurnChangedFilesRowUiState(
            isExpanded = key in current.expandedKeys,
            offlineComputer = current.offlineNoticeComputerByKey[key],
        )
    }
    val rowStateFlow = remember(coordinator, key) {
        coordinator.turnChangesState
            .map { state ->
                TurnChangedFilesRowUiState(
                    isExpanded = key in state.expandedKeys,
                    offlineComputer = state.offlineNoticeComputerByKey[key],
                )
            }
            .distinctUntilChanged()
    }
    val rowState by rowStateFlow.collectAsStateWithLifecycle(initialValue = initialRowState)

    PocketIonTurnChangedFilesCard(
        summary = summary,
        projectRoot = projectRoot,
        isExpanded = rowState.isExpanded,
        offlineComputerName = rowState.offlineComputer,
        onToggleExpand = { coordinator.turnChangesStore.toggleExpanded(key) },
        onReview = {
            if (coordinator.openTurnDiffReview(summary = summary, focusFileUri = null)) {
                onOpenDiffReview()
            }
        },
        onSelectFile = { uri ->
            if (coordinator.openTurnDiffReview(summary = summary, focusFileUri = uri)) {
                onOpenDiffReview()
            }
        },
    )
}

private fun openDeliverableCard(
    coordinator: AntigravityCoreCoordinator,
    card: TurnDeliverableCard,
    onOpenPlanReview: () -> Unit,
    onOpenArtifact: (ArtifactSnapshot) -> Unit,
    onOpenLink: (String) -> Unit,
) {
    when (card.kind) {
        TurnDeliverableKind.LINK -> {
            val url = card.url?.trim().orEmpty()
            if (url.isNotEmpty()) {
                dev.antigravity.shared.markdown.AntigravityMarkdownParser
                    .extractGitHubPRLinks(url)
                    .firstOrNull()
                    ?.let { pr ->
                        coordinator.markPullRequestOpenedExternally(
                            coordinator.orchestrationStore.state.value.resolvedPullRequest(pr),
                        )
                    }
                onOpenLink(url)
            }
        }

        TurnDeliverableKind.PAGE -> {
            val path = card.artifactPath ?: return
            val existing = coordinator.reviewStore.state.value.artifacts.firstOrNull {
                it.artifactPath.equals(path, ignoreCase = true)
            }
            val snap = existing ?: ArtifactSnapshot(
                artifactPath = path,
                title = card.title,
                summary = "",
                kind = ArtifactKind.GENERATIVE_UI_HTML,
                content = "",
            )
            onOpenArtifact(snap)
        }

        TurnDeliverableKind.DOCUMENT -> {
            val path = card.artifactPath ?: return
            if (card.opensPlanReview) {
                coordinator.reviewStore.selectArtifact(path)
                onOpenPlanReview()
            } else {
                val existing = coordinator.reviewStore.state.value.artifacts.firstOrNull {
                    it.artifactPath.equals(path, ignoreCase = true)
                }
                val snap = existing ?: ArtifactSnapshot(
                    artifactPath = path,
                    title = card.title,
                    summary = "",
                    kind = card.artifactKind ?: ArtifactSnapshot.inferKindFromPath(path).first,
                    content = "",
                )
                onOpenArtifact(snap)
            }
        }
    }
}
