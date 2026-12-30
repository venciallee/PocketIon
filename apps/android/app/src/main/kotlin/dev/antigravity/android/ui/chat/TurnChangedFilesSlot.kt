package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonTurnChangedFilesCard
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.TurnChangesKey
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.TurnChangesAnchor

/**
 * Self-contained timeline slot placed between a completed turn's answer and its footer actions
 * (`16dp` above, `8dp` below).
 *
 * Triggers a serialized `GetTurnDiff(stats_only = true)` fetch when the anchored turn comes into
 * view and the timeline is not being flung, and fades the card in once non-artifact changed files
 * arrive. Renders nothing while unknown, empty, failed, offline, or unsupported.
 */
@Composable
internal fun TurnChangedFilesSlot(
    coordinator: AntigravityCoreCoordinator,
    step: CascadeStep,
    anchor: TurnChangesAnchor?,
    projectRoot: String?,
    isTimelineScrolling: Boolean,
    hasFooterActionsBelow: Boolean,
    onOpenDiffReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (anchor == null) return
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val cascadeId = step.cascadeId.ifBlank { coordinator.chatState.value.activeCascadeId }
    val scopeKey = remember(coordinator, cascadeId) { coordinator.turnChangesScopeKey(cascadeId) }
    val turnChangesState by coordinator.turnChangesState.collectAsStateWithLifecycle()

    LaunchedEffect(anchor.turnKey, cascadeId, isTimelineScrolling) {
        if (!isTimelineScrolling && anchor.hasEditOrCommand) {
            coordinator.requestTurnChangesSummary(
                cascadeId = cascadeId,
                stepIndex = anchor.queryStepIndex,
            )
        }
    }

    val summary = turnChangesState.summaryFor(
        scopeKey = scopeKey,
        cascadeId = cascadeId,
        stepIndex = anchor.queryStepIndex,
    )?.takeUnless { it.isEmpty }

    AnimatedVisibility(
        visible = summary != null,
        enter = fadeIn(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion)),
        exit = fadeOut(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion)),
        modifier = modifier,
    ) {
        val visibleSummary = summary ?: return@AnimatedVisibility
        val key = remember(scopeKey, cascadeId, visibleSummary.requestStepIndex) {
            TurnChangesKey(scopeKey, cascadeId, visibleSummary.requestStepIndex)
        }
        val isExpanded = key in turnChangesState.expandedKeys
        val offlineComputer = turnChangesState.offlineNoticeComputerByKey[key]

        PocketIonTurnChangedFilesCard(
            summary = visibleSummary,
            projectRoot = projectRoot,
            isExpanded = isExpanded,
            offlineComputerName = offlineComputer,
            onToggleExpand = { coordinator.turnChangesStore.toggleExpanded(key) },
            onReview = {
                if (coordinator.openTurnDiffReview(summary = visibleSummary, focusFileUri = null)) {
                    onOpenDiffReview()
                }
            },
            onSelectFile = { uri ->
                if (coordinator.openTurnDiffReview(summary = visibleSummary, focusFileUri = uri)) {
                    onOpenDiffReview()
                }
            },
            modifier = Modifier.padding(
                top = spacing.s16,
                bottom = if (hasFooterActionsBelow) spacing.s8 else 0.dp,
            ),
        )
    }
}
