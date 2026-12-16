package dev.antigravity.shared.model

/**
 * Canonical conversation & project search matcher shared across KMP domain stores and UI search
 * surfaces (Android Global Search, KMP `ConversationSyncStore.filteredSummaries`).
 *
 * Design invariants:
 * - Conversations match on user-facing display title (never transient `statusSubtitle`, raw
 *   internal scope prefixes like `cloud:` / `host:<key>:`, sentinel no-project slugs like
 *   `antigravity` / `outside-of-project`, or stale pre-rename `projectSlug` values).
 * - A single-token query NEVER matches a conversation solely because its project name contains the
 *   query (preventing unrelated chats from flooding search results whenever a folder name matches).
 * - Multi-token queries require every token to match title or resolved project display name, with
 *   at least one token matching the conversation title (supporting queries like `"PocketIon auth"`
 *   or non-contiguous title terms like `"device auth"`).
 * - Projects match strictly on user-facing `ProjectWorkspace.name`, never filesystem boilerplate
 *   like `/Users/.../workspace/...` in `pathDisplay`.
 */
public object ConversationSearchMatcher {

    public const val SCORE_EMPTY_QUERY: Int = 0
    public const val SCORE_EXACT: Int = 500
    public const val SCORE_PREFIX: Int = 400
    public const val SCORE_WORD_BOUNDARY: Int = 350
    public const val SCORE_SUBSTRING: Int = 300
    public const val SCORE_ALL_TOKENS_WORD_BOUNDARY: Int = 270
    public const val SCORE_ALL_TOKENS: Int = 250
    public const val SCORE_TITLE_AND_PROJECT_WORD_BOUNDARY: Int = 170
    public const val SCORE_TITLE_AND_PROJECT: Int = 150

    public fun tokenize(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val result = ArrayList<String>(4)
        var start = -1
        for (i in trimmed.indices) {
            val ch = trimmed[i]
            val isSpace = ch.isWhitespace() || ch == '\u00A0' || ch == '\u3000'
            if (isSpace) {
                if (start >= 0) {
                    result.add(trimmed.substring(start, i).lowercase())
                    start = -1
                }
            } else if (start < 0) {
                start = i
            }
        }
        if (start >= 0) {
            result.add(trimmed.substring(start).lowercase())
        }
        return result
    }

    public fun sanitizeProjectDisplayName(rawName: String?): String? {
        val trimmed = rawName?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val cleaned = AntigravityCloudDetector.stripProjectScopePrefix(trimmed)
        if (cleaned.isEmpty() ||
            AntigravityCloudDetector.isNoProjectSlug(cleaned) ||
            AntigravityCloudDetector.isStandardHyphenatedUuid(cleaned)
        ) {
            return null
        }
        return cleaned
    }

    /**
     * Resolves the current user-facing project display name for [summary] against [projects],
     * ensuring renamed projects use their authoritative `ProjectWorkspace.name` rather than a
     * stale historical `summary.projectSlug`, and returning `null` for standalone/Recents chats.
     */
    public fun resolveProjectDisplayName(
        summary: CascadeSummary,
        projects: List<ProjectWorkspace>,
    ): String? {
        val summaryIsCloud = summary.isCloud
        val summaryUuid = summary.originInstanceUuid?.trim().orEmpty()
        val rawSlug = summary.projectSlug.trim()
        val strippedSlug = AntigravityCloudDetector.stripProjectScopePrefix(rawSlug)
        val lowerSlug = strippedSlug.lowercase()

        fun sameLocalHostIfKnown(proj: ProjectWorkspace): Boolean {
            if (summaryIsCloud) return true
            val projUuid = proj.originInstanceUuid?.trim().orEmpty()
            return projUuid.isEmpty() || summaryUuid.isEmpty() || projUuid == summaryUuid
        }

        val scopedProjects = projects.filter { !it.isNoProject && (it.runtime == ProjectRuntimeTarget.CLOUD) == summaryIsCloud }

        val byId = scopedProjects.firstOrNull { it.id == rawSlug && sameLocalHostIfKnown(it) }
        if (byId != null) return sanitizeProjectDisplayName(byId.name)

        val localId = summary.localProjectId?.trim().orEmpty()
        if (localId.isNotEmpty()) {
            val byLocalId = scopedProjects.firstOrNull { proj ->
                sameLocalHostIfKnown(proj) && (proj.localProjectId == localId || proj.id == localId)
            }
            if (byLocalId != null) return sanitizeProjectDisplayName(byLocalId.name)
        }

        val cloudId = summary.cloudProjectId?.trim().orEmpty()
        if (cloudId.isNotEmpty()) {
            val byCloudId = scopedProjects.firstOrNull { proj ->
                proj.cloudProjectId == cloudId || proj.id == cloudId
            }
            if (byCloudId != null) return sanitizeProjectDisplayName(byCloudId.name)
        }

        if (lowerSlug.isNotEmpty() && !AntigravityCloudDetector.isNoProjectSlug(strippedSlug)) {
            val byName = scopedProjects.firstOrNull { proj ->
                sameLocalHostIfKnown(proj) && proj.name.trim().lowercase() == lowerSlug
            }
            if (byName != null) return sanitizeProjectDisplayName(byName.name)
        }

        return sanitizeProjectDisplayName(rawSlug)
    }

    public fun scoreProject(name: String, query: String): Int? {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return SCORE_EMPTY_QUERY
        val normalizedQuery = tokens.joinToString(" ")
        return scoreProjectTokens(name = name, normalizedQuery = normalizedQuery, tokens = tokens)
    }

    public fun scoreProjectTokens(
        name: String,
        normalizedQuery: String,
        tokens: List<String>,
    ): Int? {
        if (tokens.isEmpty()) return SCORE_EMPTY_QUERY
        val cleanName = sanitizeProjectDisplayName(name) ?: return null
        val lowerName = cleanName.lowercase()
        return scoreSingleField(haystack = lowerName, normalizedQuery = normalizedQuery, tokens = tokens)
    }

    public fun matchesProject(name: String, query: String): Boolean =
        scoreProject(name = name, query = query) != null

    public fun scoreConversation(
        title: String,
        projectDisplayName: String?,
        query: String,
    ): Int? {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return SCORE_EMPTY_QUERY
        val normalizedQuery = tokens.joinToString(" ")
        return scoreConversationTokens(
            title = title,
            projectDisplayName = projectDisplayName,
            normalizedQuery = normalizedQuery,
            tokens = tokens,
        )
    }

    public fun scoreConversationTokens(
        title: String,
        projectDisplayName: String?,
        normalizedQuery: String,
        tokens: List<String>,
    ): Int? {
        if (tokens.isEmpty()) return SCORE_EMPTY_QUERY
        val lowerTitle = title.trim().lowercase()
        if (lowerTitle.isEmpty()) return null

        val pureTitleScore = scoreSingleField(
            haystack = lowerTitle,
            normalizedQuery = normalizedQuery,
            tokens = tokens,
        )
        if (pureTitleScore != null) return pureTitleScore

        // Multi-token cross-field fallback: e.g., `"PocketIon auth"` where one token narrows the
        // project and at least one token matches the conversation title. Single-token queries
        // intentionally never match a conversation via its project name alone.
        if (tokens.size < 2) return null
        val cleanProject = sanitizeProjectDisplayName(projectDisplayName)?.lowercase() ?: return null

        var matchedTitleCount = 0
        var allTitleMatchesAtBoundary = true
        for (token in tokens) {
            val inTitle = lowerTitle.contains(token)
            if (inTitle) {
                matchedTitleCount += 1
                if (!containsAtWordBoundary(lowerTitle, token)) {
                    allTitleMatchesAtBoundary = false
                }
            } else if (!cleanProject.contains(token)) {
                return null
            }
        }
        if (matchedTitleCount == 0) return null
        return if (allTitleMatchesAtBoundary) {
            SCORE_TITLE_AND_PROJECT_WORD_BOUNDARY
        } else {
            SCORE_TITLE_AND_PROJECT
        }
    }

    public fun matchesConversation(
        title: String,
        projectDisplayName: String?,
        query: String,
    ): Boolean = scoreConversation(
        title = title,
        projectDisplayName = projectDisplayName,
        query = query,
    ) != null

    private fun scoreSingleField(
        haystack: String,
        normalizedQuery: String,
        tokens: List<String>,
    ): Int? {
        if (haystack.isEmpty()) return null
        for (token in tokens) {
            if (!haystack.contains(token)) return null
        }
        if (haystack == normalizedQuery) return SCORE_EXACT
        if (haystack.startsWith(normalizedQuery)) return SCORE_PREFIX
        if (containsAtWordBoundary(haystack, normalizedQuery)) return SCORE_WORD_BOUNDARY
        if (haystack.contains(normalizedQuery)) return SCORE_SUBSTRING
        val allAtBoundary = tokens.all { containsAtWordBoundary(haystack, it) }
        return if (allAtBoundary) SCORE_ALL_TOKENS_WORD_BOUNDARY else SCORE_ALL_TOKENS
    }

    internal fun containsAtWordBoundary(haystack: String, needle: String): Boolean {
        if (needle.isEmpty()) return true
        var startIndex = 0
        while (true) {
            val found = haystack.indexOf(needle, startIndex)
            if (found < 0) return false
            if (found == 0 || isWordBoundarySeparator(haystack[found - 1])) {
                return true
            }
            startIndex = found + 1
        }
    }

    private fun isWordBoundarySeparator(ch: Char): Boolean {
        if (ch.isWhitespace() || ch == '\u00A0' || ch == '\u3000') return true
        return when (ch) {
            '/', '-', '_', '.', ':', '(', ')', '[', ']', '{', '}', ',', ';', '|', '·', '•', '@' -> true
            else -> false
        }
    }
}
