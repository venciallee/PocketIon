package dev.antigravity.android.ui.home

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationSearchMatcher
import dev.antigravity.shared.model.ProjectWorkspace

/** Without a query Search offers this many of the latest conversations. */
private const val RECENT_CONVERSATIONS = 12

/** What Search found on the phone. */
internal data class GlobalSearchResults(
    /** What it was looking for. Until the next one is through, this one is still on the screen. */
    val query: String,
    val conversations: List<CascadeSummary>,
    val projects: List<ProjectWorkspace>,
    val projectNamesById: Map<String, String>,
) {
    val isEmpty: Boolean get() = conversations.isEmpty() && projects.isEmpty()
}

/** Looks through titles and project names. Archived conversations and unsent ones aren't found. */
internal fun searchEverything(
    coordinator: AntigravityCoreCoordinator,
    summaries: List<CascadeSummary>,
    projects: List<ProjectWorkspace>,
    query: String,
): GlobalSearchResults {
    val inOrder = summaries.asSequence()
        .distinctBy { it.cascadeId }
        .filter { !it.isArchived && !coordinator.isUnsentLocalNewConversation(it.cascadeId) }
    val tokens = ConversationSearchMatcher.tokenize(query)
    if (tokens.isEmpty()) {
        val latest = inOrder.take(RECENT_CONVERSATIONS).toList()
        return GlobalSearchResults(query, latest, emptyList(), latest.projectNames(projects))
    }
    val candidates = inOrder.toList()
    val projectNames = candidates.projectNames(projects)
    val normalizedQuery = tokens.joinToString(" ")
    return GlobalSearchResults(
        query = query,
        conversations = candidates.matching(coordinator, projectNames, normalizedQuery, tokens),
        projects = projects.matching(normalizedQuery, tokens),
        projectNamesById = projectNames,
    )
}

private fun List<CascadeSummary>.projectNames(projects: List<ProjectWorkspace>): Map<String, String> = mapNotNull { summary ->
    ConversationSearchMatcher.resolveProjectDisplayName(summary, projects)?.let { summary.cascadeId to it }
}.toMap()

private fun List<CascadeSummary>.matching(
    coordinator: AntigravityCoreCoordinator,
    projectNames: Map<String, String>,
    normalizedQuery: String,
    tokens: List<String>,
): List<CascadeSummary> = mapNotNull { summary ->
    val score = ConversationSearchMatcher.scoreConversationTokens(
        title = coordinator.displayTitleForSummary(summary),
        projectDisplayName = projectNames[summary.cascadeId],
        normalizedQuery = normalizedQuery,
        tokens = tokens,
    ) ?: return@mapNotNull null
    summary to score
}.sortedWith(
    compareByDescending<Pair<CascadeSummary, Int>> { it.second }
        .thenByDescending { it.first.updatedAtEpochMs }
        .thenBy { it.first.cascadeId },
).map { it.first }

private fun List<ProjectWorkspace>.matching(normalizedQuery: String, tokens: List<String>): List<ProjectWorkspace> =
    filterNot { it.isNoProject }.mapNotNull { project ->
        val score = ConversationSearchMatcher.scoreProjectTokens(project.name, normalizedQuery, tokens)
            ?: return@mapNotNull null
        project to score
    }.sortedWith(
        compareByDescending<Pair<ProjectWorkspace, Int>> { it.second }
            .thenBy { it.first.name.lowercase() }
            .thenBy { it.first.id },
    ).map { it.first }
