package dev.antigravity.android.ui.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetAction
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.SheetTags
import dev.antigravity.android.core.ui.components.visibleSheetRows
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLocalizationFormatter
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationRowActivity
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** After the last key, before the list changes. */
private const val SEARCH_SETTLES_MS = 120L

/** Up to here the latest conversations are picked without leaving the main thread. */
private const val FEW_CONVERSATIONS = 40

private const val CONVERSATIONS = "conversations"

/**
 * Finds a conversation or a project by its name (`v2-and-sheet-search`). Everything is on the phone, so there is nothing
 * to wait for and nothing that a missing computer changes.
 */
@Composable
internal fun GlobalSearchSheet(
    coordinator: AntigravityCoreCoordinator,
    query: String,
    onQueryChange: (String) -> Unit,
    summaries: List<CascadeSummary>,
    projects: List<ProjectWorkspace>,
    onSelectConversation: (String) -> Unit,
    onSelectProject: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    val activityOf = rememberActivities(coordinator)
    val results by rememberSearchResults(coordinator, summaries, projects, query.trim())
    val isSearching = results.query.isNotEmpty()
    val listState = rememberLazyListState()
    PreloadWhatIsSeen(coordinator, listState)

    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Search(query, onQueryChange, tr("Search conversations & projects", "搜索对话与项目")),
        onDismiss = onDismiss,
        modifier = modifier.testTag("global-search-sheet"),
        state = when {
            !results.isEmpty -> SheetContentState.Content
            isSearching -> SheetContentState.Empty(
                title = UeWords.noMatches(results.query, lang),
                message = tr("Search looks at titles and project names.", "只搜索标题和项目名。"),
                action = SheetAction(UeWords.clearSearch(lang)) { onQueryChange("") },
            )
            else -> SheetContentState.Empty(UeWords.noConversations(lang))
        },
        tags = SheetTags(searchField = "search-input", emptyAction = "btn-clear-search"),
        listState = listState,
    ) {
        section(title = lang.t("Projects", "项目"), key = "projects") {
            items(results.projects, key = { it.id }) { project ->
                PickRow(
                    title = project.name,
                    subtitle = project.pathDisplay,
                    isChosen = false,
                    onClick = { onSelectProject(project.id) },
                    modifier = Modifier.testTag("search-project-${project.id}"),
                )
            }
        }
        section(title = if (isSearching) lang.t("Conversations", "对话") else lang.t("Recent", "最近"), key = CONVERSATIONS) {
            items(results.conversations, key = { it.cascadeId }) { summary ->
                SearchConversationRow(
                    cascadeId = summary.cascadeId,
                    title = coordinator.displayTitleForSummary(summary),
                    project = results.projectNamesById[summary.cascadeId] ?: AntigravityCloudDetector.displayProjectLabel(
                        rawSlug = summary.projectSlug,
                        fallback = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
                    ),
                    relativeTime = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, lang),
                    activity = activityOf(summary),
                    onClick = { onSelectConversation(summary.cascadeId) },
                )
            }
        }
    }
}

/** What was found last stays until the next answer is there, so the list never blinks while someone types. */
@Composable
private fun rememberSearchResults(
    coordinator: AntigravityCoreCoordinator,
    summaries: List<CascadeSummary>,
    projects: List<ProjectWorkspace>,
    query: String,
): State<GlobalSearchResults> = produceState(
    initialValue = remember { searchEverything(coordinator, summaries, projects, query) },
    key1 = summaries,
    key2 = projects,
    key3 = query to coordinator.isVerificationMode,
) {
    if (coordinator.isVerificationMode || (query.isEmpty() && summaries.size <= FEW_CONVERSATIONS)) {
        value = searchEverything(coordinator, summaries, projects, query)
        return@produceState
    }
    if (query.isNotEmpty()) delay(SEARCH_SETTLES_MS)
    value = withContext(Dispatchers.Default) { searchEverything(coordinator, summaries, projects, query) }
}

/** What is going on in a conversation, with the messages of this phone that couldn't be sent. */
@Composable
private fun rememberActivities(coordinator: AntigravityCoreCoordinator): (CascadeSummary) -> ConversationRowActivity? {
    val failed by remember(coordinator) {
        coordinator.chatState.map { it.lastFailedSendByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.lastFailedSendByCascadeId.keys },
    )
    val retrying by remember(coordinator) {
        coordinator.chatState.map { it.retryingOutboxByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.retryingOutboxByCascadeId.keys },
    )
    return { summary ->
        ConversationRowActivity.of(
            summary = summary,
            hasFailedSend = summary.cascadeId in failed,
            isRetryingSend = summary.cascadeId in retrying,
        )
    }
}

/** What someone stops at is likely to be opened next. */
@Composable
private fun PreloadWhatIsSeen(coordinator: AntigravityCoreCoordinator, listState: LazyListState) {
    LaunchedEffect(coordinator, listState) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        snapshotFlow { if (listState.isScrollInProgress) null else listState.visibleSheetRows(CONVERSATIONS) }
            .collect { ids -> ids?.forEach(coordinator::prioritizeConversationPreload) }
    }
}
