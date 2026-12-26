package dev.antigravity.android.ui.review

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetListScope
import dev.antigravity.android.core.ui.components.SheetSkeleton
import dev.antigravity.android.core.ui.components.SheetTab
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.tabs
import dev.antigravity.android.core.ui.components.toContentState
import dev.antigravity.android.core.ui.components.toLastRow
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.links.rememberLinkOpener
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConversationSyncState
import dev.antigravity.shared.domain.ReviewAndVcsState
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.domain.from
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.ArtifactTab
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.SheetListState
import dev.antigravity.shared.model.codeChangesTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val ArtifactTab.tag: String
    get() = when (this) {
        ArtifactTab.ALL -> "artifacts-filter-all"
        ArtifactTab.DOCUMENTS -> "artifacts-filter-artifacts"
        ArtifactTab.CODE -> "artifacts-filter-changes"
        ArtifactTab.MEDIA -> "artifacts-filter-media"
        ArtifactTab.PULL_REQUESTS -> "artifacts-filter-pullRequests"
    }

private sealed interface ArtifactsSheetDrilldown {
    data class Artifact(val artifact: ArtifactSnapshot) : ArtifactsSheetDrilldown
    data class FileDiff(val filePath: String) : ArtifactsSheetDrilldown
}

/** Everything a conversation made, by kind. */
private data class ArtifactsSheetItems(
    val documents: List<ArtifactSnapshot>,
    val changedFiles: List<String>,
    val media: List<ArtifactSnapshot>,
    val pullRequests: List<GitHubPullRequestInfo>,
    val diffs: List<FilePatchDiff>,
    val additions: Int,
    val deletions: Int,
) {
    val count: Int = documents.size + changedFiles.size + media.size + pullRequests.size

    /** The kinds that have something, or none when there is nothing to choose between. */
    val tabs: List<ArtifactTab> = ArtifactTab.entries.filter { it == ArtifactTab.ALL || countOf(it) > 0 }
        .takeIf { it.size > 2 }.orEmpty()

    fun countOf(tab: ArtifactTab): Int = when (tab) {
        ArtifactTab.ALL -> count
        ArtifactTab.DOCUMENTS -> documents.size
        ArtifactTab.CODE -> changedFiles.size
        ArtifactTab.MEDIA -> media.size
        ArtifactTab.PULL_REQUESTS -> pullRequests.size
    }

    /** The store keeps the comments of one plan. With more than one there is no telling whose they are. */
    fun commentsOn(artifact: ArtifactSnapshot, planComments: Int): Int {
        val isOnlyPlan = artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN && documents.count { it.kind == artifact.kind } == 1
        return if (isOnlyPlan) planComments else 0
    }

    companion object {
        fun of(review: ReviewAndVcsState, overview: ConversationOverviewSnapshot, steps: List<CascadeStep>, isVerify: Boolean): ArtifactsSheetItems {
            val diffs = if (review.diffs.isNotEmpty() || isVerify) review.diffs else FilePatchDiff.synthesizeFromSteps(steps)
            val artifacts = review.artifacts.filter { it.isUserVisibleArtifact }
                .ifEmpty { overview.artifacts.filter { it.isUserVisibleArtifact } }
            val (media, documents) = artifacts.partition {
                it.kind == ArtifactKind.IMAGE_ASSET || it.kind == ArtifactKind.VIDEO_ASSET
            }
            val additions = diffs.sumOf { it.additions.coerceAtLeast(0) }
            val deletions = diffs.sumOf { it.deletions.coerceAtLeast(0) }
            return ArtifactsSheetItems(
                documents = documents,
                changedFiles = if (diffs.isNotEmpty()) diffs.map { it.filePath } else overview.modifiedFiles,
                media = media,
                pullRequests = overview.linkedPullRequests,
                diffs = diffs,
                additions = if (additions > 0) additions else overview.totalAdditions.coerceAtLeast(0),
                deletions = if (deletions > 0) deletions else overview.totalDeletions.coerceAtLeast(0),
            )
        }
    }
}

/** With what is there already the sheet comes up first and asks the computer once it stands. */
private const val QUIET_REFRESH_DELAY_MS = 220L

/** Everything a conversation made (`v2-and-artifacts`). A document or a file opens inside the sheet; Back returns to the list. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun ArtifactsSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenDiffReview: () -> Unit = {},
    onOpenFileDiff: (filePath: String) -> Unit = {},
    onOpenArtifact: (artifact: ArtifactSnapshot) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    val haptics = LocalHapticFeedback.current
    val links = rememberLinkOpener()

    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val chatSlice by remember(coordinator) {
        coordinator.chatState
            .map { it.activeCascadeId to it.activeSteps }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.chatState.value.let { it.activeCascadeId to it.activeSteps }
        },
    )
    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = chatSlice.first.ifBlank { if (isVerify) "cas-rate-limiter" else "" }
    val made = remember(reviewState, orchState.overview, chatSlice.second, isVerify) {
        ArtifactsSheetItems.of(reviewState, orchState.overview, chatSlice.second, isVerify)
    }
    val summary by rememberSummary(coordinator, activeCascadeId)
    val conversationTitle = if (isVerify) "Add rate limiter" else summary?.title?.trim().orEmpty()
    val load = rememberArtifactsLoad(coordinator, activeCascadeId, summary, reviewState, hasRows = made.count > 0)

    var selectedTab by remember(activeCascadeId) { mutableStateOf(ArtifactTab.ALL) }
    var drilldownTarget by remember(activeCascadeId) { mutableStateOf<ArtifactsSheetDrilldown?>(null) }
    val tab = selectedTab.takeIf { it in made.tabs } ?: ArtifactTab.ALL

    fun open(target: ArtifactsSheetDrilldown) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (target is ArtifactsSheetDrilldown.Artifact) coordinator.reviewStore.selectArtifact(target.artifact.artifactPath)
        drilldownTarget = target
    }

    val openReview = {
        onDismiss()
        onOpenDiffReview()
    }

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title(tr("Artifacts", "产物")),
        onDismiss = onDismiss,
        modifier = modifier.testTag("sheet-conversation-overview"),
        state = load.state.toContentState(
            emptyTitle = tr("No artifacts yet", "暂无产物"),
            emptyMessage = tr("Plans, files and recordings show up here.", "计划、文件和录屏会出现在这里。"),
            onRetry = load.retry,
        ),
        skeleton = SheetSkeleton(tabs = true, sectionTitle = true, what = tr("artifacts", "产物")),
        lastRow = links.lastRow(lang) ?: load.state.toLastRow(load.retry),
        tags = SheetTags(refresh = "artifacts-pull-refresh", empty = "overview-empty-state", failed = "artifacts-failed"),
        onRefresh = load.pull,
        page = drilldownTarget?.let { target ->
            {
                ArtifactsSheetPage(
                    coordinator = coordinator,
                    target = target,
                    conversationTitle = conversationTitle,
                    onBack = { drilldownTarget = null },
                    onOpenReview = {
                        drilldownTarget = null
                        openReview()
                    },
                )
            }
        },
    ) {
        if (made.tabs.isNotEmpty()) {
            tabs(
                tabs = made.tabs.map { kind -> SheetTab(kind, kind.tag) { showsCount -> kind.label(made.countOf(kind), showsCount, lang) } },
                selected = tab,
                onSelect = {
                    if (selectedTab != it) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    selectedTab = it
                },
                tag = "artifacts-filter-strip",
            )
        }
        if (tab.shows(ArtifactTab.DOCUMENTS)) {
            section(title = lang.t("Documents", "文档"), key = "documents") {
                items(made.documents, key = { it.artifactPath }) { artifact ->
                    ArtifactDocumentRow(
                        artifact = artifact,
                        commentCount = made.commentsOn(artifact, reviewState.planComments.size),
                        onClick = { open(ArtifactsSheetDrilldown.Artifact(artifact)) },
                    )
                }
            }
        }
        if (tab.shows(ArtifactTab.CODE)) {
            changedFiles(
                made = made,
                lang = lang,
                onOpenFile = { open(ArtifactsSheetDrilldown.FileDiff(it)) },
                onReviewAll = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    openReview()
                },
            )
        }
        if (tab.shows(ArtifactTab.MEDIA)) {
            section(title = lang.t("Media", "媒体"), key = "media") {
                items(made.media, key = { it.artifactPath }) { artifact ->
                    ArtifactDocumentRow(
                        artifact = artifact,
                        commentCount = 0,
                        onClick = { open(ArtifactsSheetDrilldown.Artifact(artifact)) },
                    )
                }
            }
        }
        if (tab.shows(ArtifactTab.PULL_REQUESTS)) {
            section(title = lang.t("Pull requests", "拉取请求"), key = "pull-requests") {
                items(made.pullRequests, key = { it.canonicalKey }) { raw ->
                    val pr = orchState.resolvedPullRequest(raw)
                    ArtifactPullRequestRow(
                        pr = pr,
                        onClick = {
                            coordinator.markPullRequestOpenedExternally(pr)
                            links.open(pr.url, name = lang.t("pull request #${pr.number}", "拉取请求 #${pr.number}"))
                        },
                    )
                }
            }
        }
    }
}

private fun ArtifactTab.shows(kind: ArtifactTab): Boolean = this == ArtifactTab.ALL || this == kind

/** The changed files with their lines, and under them the button that reviews them all. */
private fun SheetListScope.changedFiles(
    made: ArtifactsSheetItems,
    lang: AppLanguage,
    onOpenFile: (String) -> Unit,
    onReviewAll: () -> Unit,
) {
    if (made.changedFiles.isEmpty()) return
    section(
        title = codeChangesTitle(made.changedFiles.size, lang),
        trailing = { ChangedLinesText(made.additions, made.deletions, Modifier.testTag("artifacts-code-totals")) },
        key = "code",
    ) {
        items(made.changedFiles, key = { it }) { filePath ->
            val diff = made.diffs.firstOrNull { it.filePath == filePath }
            ArtifactCodeChangeRow(
                filePath = filePath,
                additions = diff?.additions ?: 0,
                deletions = diff?.deletions ?: 0,
                onClick = { onOpenFile(filePath) },
            )
        }
    }
    item(key = "review-all-changes", belongsAbove = true) { ReviewAllChangesButton(onReviewAll) }
}

/** What was opened from the list, in the same sheet. */
@Composable
private fun ArtifactsSheetPage(
    coordinator: AntigravityCoreCoordinator,
    target: ArtifactsSheetDrilldown,
    conversationTitle: String,
    onBack: () -> Unit,
    onOpenReview: () -> Unit,
) {
    when (target) {
        is ArtifactsSheetDrilldown.Artifact -> {
            // Here, inside the sheet's own window; outside it Back would never arrive.
            BackHandler(onBack = onBack)
            RichArtifactViewerSheet(
                artifact = target.artifact,
                conversationTitle = conversationTitle.takeIf { it.isNotBlank() },
                onDismiss = onBack,
            )
        }
        is ArtifactsSheetDrilldown.FileDiff -> SingleFileDiffPage(
            coordinator = coordinator,
            filePath = target.filePath,
            onBack = onBack,
            onOpenFullReview = onOpenReview,
        )
    }
}

@Composable
private fun rememberSummary(coordinator: AntigravityCoreCoordinator, cascadeId: String): State<CascadeSummary?> {
    fun find(sync: ConversationSyncState): CascadeSummary? = sync.summaries.firstOrNull {
        it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
    }
    return remember(coordinator, cascadeId) {
        coordinator.syncState.map(::find).distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, cascadeId) { find(coordinator.syncState.value) },
    )
}

/** @param pull null where the list can't be pulled. */
private class ArtifactsLoad(val state: SheetListState, val retry: () -> Unit, val pull: (suspend () -> Unit)?)

/**
 * Asks the computer for the list when the sheet opens, after Retry, and when the computer comes back. Someone waits for
 * it only while there is nothing to show or after Retry; otherwise it is quiet.
 */
@Composable
private fun rememberArtifactsLoad(
    coordinator: AntigravityCoreCoordinator,
    cascadeId: String,
    summary: CascadeSummary?,
    review: ReviewAndVcsState,
    hasRows: Boolean,
): ArtifactsLoad {
    val lang = LocalAppLanguage.current
    val connection by coordinator.connectionState.collectAsStateWithLifecycle()
    val isOffline = remember(connection, summary) {
        !coordinator.isVerificationMode && !coordinator.isHostOnlineForSummary(summary)
    }
    val canAsk = !coordinator.isVerificationMode && cascadeId.isNotBlank() &&
        (connection.isConnected || connection.hasPairedBackend)

    var isLoading by remember(cascadeId) { mutableStateOf(canAsk && !hasRows && !isOffline) }
    var attempt by remember(cascadeId) { mutableIntStateOf(0) }
    var thrown by remember(cascadeId) { mutableStateOf<SheetListFailure?>(null) }
    val latestIsOffline by rememberUpdatedState(isOffline)
    val latestHasRows by rememberUpdatedState(hasRows)
    val latestCanAsk by rememberUpdatedState(canAsk)
    val latestChannel by rememberUpdatedState(connection.activeHost?.channel)

    LaunchedEffect(cascadeId, attempt) {
        if (!latestCanAsk) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = attempt > 0 || (!latestHasRows && !latestIsOffline)
        try {
            when {
                attempt > 0 && latestIsOffline -> coordinator.reconnectNow()
                attempt == 0 && latestHasRows -> delay(QUIET_REFRESH_DELAY_MS)
            }
            coordinator.refreshConversationOverview(cascadeId)
            thrown = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            thrown = SheetListFailure.from(error, latestChannel)
        }
        // Not when it was cancelled: then the next one is on its way.
        isLoading = false
    }

    fun load() {
        isLoading = true
        attempt += 1
    }

    // Quiet: the ring says that it works, the last row how it ended.
    val pull: suspend () -> Unit = {
        thrown = try {
            coordinator.refreshArtifactsFromPull(cascadeId)
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            SheetListFailure.from(error, latestChannel)
        }
    }

    var wasOffline by remember(cascadeId) { mutableStateOf(isOffline) }
    LaunchedEffect(isOffline) {
        // It opened or stayed without a computer: what is said now would be about nothing.
        if (wasOffline && !isOffline && !isLoading) load()
        wasOffline = isOffline
    }

    val failure = when {
        coordinator.isVerificationMode -> null
        // Over the relay no computer can be asked before the next sign-in, so there is nothing to wait for either.
        connection.needsGoogleSignIn -> connection.failureWithoutClient
        // The changed files come with another request. Without a row its failure counts too: "No artifacts yet" would be a guess.
        else -> review.artifactsLoadFailure ?: review.turnDiffLoadFailure?.listFailure.takeIf { !hasRows } ?: thrown
    }
    val computer = connection.conversationComputerName(
        isInCloud = coordinator.isSummaryCloudRuntime(cascadeId, summary),
        originInstanceUuid = summary?.originInstanceUuid,
        originHostName = summary?.originHostName,
        language = lang,
    )
    return ArtifactsLoad(
        state = SheetListState.of(
            hasRows = hasRows,
            isLoading = isLoading,
            isOffline = isOffline,
            failure = failure,
            what = lang.t("load artifacts", "加载产物"),
            computer = computer,
            language = lang,
            isPhoneOffline = !coordinator.isVerificationMode && !connection.isDeviceNetworkReachable,
        ),
        retry = ::load,
        pull = pull.takeIf { !coordinator.isVerificationMode && connection.hasPairedBackend },
    )
}
