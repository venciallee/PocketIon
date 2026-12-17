package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.antigravity.android.ui.review.ArtifactsSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.ConversationActivityTab

/**
 * PocketIon v2 Android Artifacts Sheet (`111_Android_Artifacts.html` / `v2-and-artifacts.png`),
 * delegating directly to [ArtifactsSheet].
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
    ArtifactsSheet(
        coordinator = coordinator,
        onDismiss = onDismiss,
        onOpenDiffReview = onOpenDiffReview,
        onOpenFileDiff = onOpenFileDiff,
        onOpenArtifact = onOpenArtifact,
        modifier = modifier,
    )
}

/**
 * PocketIon v2 Android `/btw` Read-Only Side Question Sheet (`063_Android_SideQuestion.html`),
 * delegating directly to [SideQuestionBottomSheet].
 */
@Composable
fun SideQuestionSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SideQuestionBottomSheet(
        coordinator = coordinator,
        onDismiss = onDismiss,
        modifier = modifier,
    )
}

/**
 * PocketIon v2 Android `/swarm` Agent Swarm Board Sheet (`102_Android_活动_Swarm.html`),
 * backed by the unified Material 3 [ConversationActivitySheet].
 */
@Composable
fun SwarmBoardSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenConversation: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    ConversationActivitySheet(
        coordinator = coordinator,
        onDismiss = onDismiss,
        initialTab = ConversationActivityTab.SWARM,
        onOpenConversation = onOpenConversation,
        rootTestTag = "sheet-swarm-board",
        modifier = modifier,
    )
}
