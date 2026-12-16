import Foundation

/// Canonical conversation & project search matcher shared across iOS sidebar drawer search,
/// global search sheet, and store-level `filteredSummaries`.
///
/// Design invariants (100% parity with KMP `ConversationSearchMatcher`):
/// - Conversations match on user-facing display title (never transient `statusSubtitle`, raw
///   internal scope prefixes like `cloud:` / `host:<key>:`, sentinel no-project slugs like
///   `antigravity` / `outside-of-project`, or stale pre-rename `projectSlug` values).
/// - A single-token query NEVER matches a conversation solely because its project name contains
///   the query (preventing unrelated chats from flooding search results whenever a folder name
///   matches).
/// - Multi-token queries require every token to match title or resolved project display name, with
///   at least one token matching the conversation title (supporting queries like `"PocketIon auth"`
///   or non-contiguous title terms like `"device auth"`).
/// - Projects match strictly on user-facing `ProjectWorkspace.name`, never filesystem boilerplate
///   like `/Users/.../workspace/...` in `pathDisplay`.
public enum ConversationSearchMatcher: Sendable {
    public static let scoreEmptyQuery = 0
    public static let scoreExact = 500
    public static let scorePrefix = 400
    public static let scoreWordBoundary = 350
    public static let scoreSubstring = 300
    public static let scoreAllTokensWordBoundary = 270
    public static let scoreAllTokens = 250
    public static let scoreTitleAndProjectWordBoundary = 170
    public static let scoreTitleAndProject = 150

    public static func tokenize(_ query: String) -> [String] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        var result: [String] = []
        result.reserveCapacity(4)
        var tokenStart: String.Index? = nil
        var idx = trimmed.startIndex
        while idx < trimmed.endIndex {
            let ch = trimmed[idx]
            let isSpace = ch.isWhitespace || ch == "\u{00A0}" || ch == "\u{3000}"
            if isSpace {
                if let start = tokenStart {
                    result.append(String(trimmed[start..<idx]).lowercased())
                    tokenStart = nil
                }
            } else if tokenStart == nil {
                tokenStart = idx
            }
            idx = trimmed.index(after: idx)
        }
        if let start = tokenStart {
            result.append(String(trimmed[start..<trimmed.endIndex]).lowercased())
        }
        return result
    }

    public static func sanitizeProjectDisplayName(_ rawName: String?) -> String? {
        guard let rawName else { return nil }
        let trimmed = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let cleaned = AntigravityCloudDetector.stripProjectScopePrefix(trimmed)
        guard !cleaned.isEmpty,
              !AntigravityCloudDetector.isNoProjectSlug(cleaned),
              !AntigravityCloudDetector.isStandardHyphenatedUuid(cleaned) else {
            return nil
        }
        return cleaned
    }

    /// Resolves the current user-facing project display name for `summary` against `projects`,
    /// ensuring renamed projects use their authoritative `ProjectWorkspace.name` rather than a
    /// stale historical `summary.projectSlug`, and returning `nil` for standalone/Recents chats.
    public static func resolveProjectDisplayName(
        for summary: CascadeSummary,
        projects: [ProjectWorkspace]
    ) -> String? {
        let summaryIsCloud = summary.isCloud
        let summaryUuid = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let rawSlug = summary.projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        let strippedSlug = AntigravityCloudDetector.stripProjectScopePrefix(rawSlug)
        let lowerSlug = strippedSlug.lowercased()

        func sameLocalHostIfKnown(_ proj: ProjectWorkspace) -> Bool {
            if summaryIsCloud { return true }
            let projUuid = proj.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return projUuid.isEmpty || summaryUuid.isEmpty || projUuid == summaryUuid
        }

        let scopedProjects = projects.filter { !$0.isNoProject && ($0.runtime == .cloud) == summaryIsCloud }

        if let byId = scopedProjects.first(where: { $0.id == rawSlug && sameLocalHostIfKnown($0) }) {
            return sanitizeProjectDisplayName(byId.name)
        }

        let localId = summary.localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !localId.isEmpty,
           let byLocalId = scopedProjects.first(where: { proj in
               sameLocalHostIfKnown(proj) && (proj.localProjectId == localId || proj.id == localId)
           }) {
            return sanitizeProjectDisplayName(byLocalId.name)
        }

        let cloudId = summary.cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !cloudId.isEmpty,
           let byCloudId = scopedProjects.first(where: { proj in
               proj.cloudProjectId == cloudId || proj.id == cloudId
           }) {
            return sanitizeProjectDisplayName(byCloudId.name)
        }

        if !lowerSlug.isEmpty && !AntigravityCloudDetector.isNoProjectSlug(strippedSlug),
           let byName = scopedProjects.first(where: { proj in
               sameLocalHostIfKnown(proj)
                   && proj.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == lowerSlug
           }) {
            return sanitizeProjectDisplayName(byName.name)
        }

        return sanitizeProjectDisplayName(rawSlug)
    }

    public static func scoreProject(name: String, query: String) -> Int? {
        let tokens = tokenize(query)
        guard !tokens.isEmpty else { return scoreEmptyQuery }
        let normalizedQuery = tokens.joined(separator: " ")
        return scoreProjectTokens(name: name, normalizedQuery: normalizedQuery, tokens: tokens)
    }

    public static func scoreProjectTokens(
        name: String,
        normalizedQuery: String,
        tokens: [String]
    ) -> Int? {
        guard !tokens.isEmpty else { return scoreEmptyQuery }
        guard let cleanName = sanitizeProjectDisplayName(name) else { return nil }
        return scoreSingleField(
            haystack: cleanName.lowercased(),
            normalizedQuery: normalizedQuery,
            tokens: tokens
        )
    }

    public static func matchesProject(name: String, query: String) -> Bool {
        scoreProject(name: name, query: query) != nil
    }

    public static func scoreConversation(
        title: String,
        projectDisplayName: String?,
        query: String
    ) -> Int? {
        let tokens = tokenize(query)
        guard !tokens.isEmpty else { return scoreEmptyQuery }
        let normalizedQuery = tokens.joined(separator: " ")
        return scoreConversationTokens(
            title: title,
            projectDisplayName: projectDisplayName,
            normalizedQuery: normalizedQuery,
            tokens: tokens
        )
    }

    public static func scoreConversationTokens(
        title: String,
        projectDisplayName: String?,
        normalizedQuery: String,
        tokens: [String]
    ) -> Int? {
        guard !tokens.isEmpty else { return scoreEmptyQuery }
        let lowerTitle = title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !lowerTitle.isEmpty else { return nil }

        if let pureTitleScore = scoreSingleField(
            haystack: lowerTitle,
            normalizedQuery: normalizedQuery,
            tokens: tokens
        ) {
            return pureTitleScore
        }

        // Multi-token cross-field fallback: e.g., `"PocketIon auth"` where one token narrows the
        // project and at least one token matches the conversation title. Single-token queries
        // intentionally never match a conversation via its project name alone.
        guard tokens.count >= 2,
              let cleanProject = sanitizeProjectDisplayName(projectDisplayName)?.lowercased() else {
            return nil
        }

        var matchedTitleCount = 0
        var allTitleMatchesAtBoundary = true
        for token in tokens {
            if lowerTitle.contains(token) {
                matchedTitleCount += 1
                if !containsAtWordBoundary(haystack: lowerTitle, needle: token) {
                    allTitleMatchesAtBoundary = false
                }
            } else if !cleanProject.contains(token) {
                return nil
            }
        }
        guard matchedTitleCount > 0 else { return nil }
        return allTitleMatchesAtBoundary ? scoreTitleAndProjectWordBoundary : scoreTitleAndProject
    }

    public static func matchesConversation(
        title: String,
        projectDisplayName: String?,
        query: String
    ) -> Bool {
        scoreConversation(title: title, projectDisplayName: projectDisplayName, query: query) != nil
    }

    private static func scoreSingleField(
        haystack: String,
        normalizedQuery: String,
        tokens: [String]
    ) -> Int? {
        guard !haystack.isEmpty else { return nil }
        for token in tokens where !haystack.contains(token) {
            return nil
        }
        if haystack == normalizedQuery { return scoreExact }
        if haystack.hasPrefix(normalizedQuery) { return scorePrefix }
        if containsAtWordBoundary(haystack: haystack, needle: normalizedQuery) { return scoreWordBoundary }
        if haystack.contains(normalizedQuery) { return scoreSubstring }
        let allAtBoundary = tokens.allSatisfy { containsAtWordBoundary(haystack: haystack, needle: $0) }
        return allAtBoundary ? scoreAllTokensWordBoundary : scoreAllTokens
    }

    internal static func containsAtWordBoundary(haystack: String, needle: String) -> Bool {
        guard !needle.isEmpty else { return true }
        var searchStart = haystack.startIndex
        while searchStart < haystack.endIndex,
              let range = haystack.range(of: needle, range: searchStart..<haystack.endIndex) {
            if range.lowerBound == haystack.startIndex {
                return true
            }
            let prevIdx = haystack.index(before: range.lowerBound)
            if isWordBoundarySeparator(haystack[prevIdx]) {
                return true
            }
            searchStart = haystack.index(after: range.lowerBound)
        }
        return false
    }

    private static func isWordBoundarySeparator(_ ch: Character) -> Bool {
        if ch.isWhitespace || ch == "\u{00A0}" || ch == "\u{3000}" {
            return true
        }
        switch ch {
        case "/", "-", "_", ".", ":", "(", ")", "[", "]", "{", "}", ",", ";", "|", "·", "•", "@":
            return true
        default:
            return false
        }
    }
}
