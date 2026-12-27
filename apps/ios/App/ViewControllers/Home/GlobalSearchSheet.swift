import AntigravityData
import SwiftUI

/// Search over the conversations and projects of the chosen computer (`v2-ios-sheet-search`). Everything it finds is on
/// the phone, so it never waits, and being offline changes nothing.
struct GlobalSearchSheet: View {
    @Bindable var store: AntigravitySessionStore
    /// For a picture of a search.
    var showcaseQuery = ""
    let onSelectConversation: (String) -> Void
    let onSelectProject: (String) -> Void
    let onDismiss: () -> Void

    @State private var query = ""
    @State private var found: GlobalSearchResults?
    @State private var searchTask: Task<Void, Never>?
    @State private var preloadCoalescer = DrawerScrollPreloadCoalescer()

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var trimmedQuery: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        // The first frame already has rows: the pool is in memory.
        let results = found ?? GlobalSearchPool(store: store).results(for: "")

        PocketIonModalSheet(
            .list,
            header: .search(PocketIonWords.searchEverything(lang), text: $query),
            state: state(of: results),
            identifiers: .init(
                close: "btn-close-global-search",
                searchField: "global-search-input",
                emptyAction: "btn-clear-search"
            ),
            onClose: onDismiss
        ) {
            projectSection(results)
            conversationSection(results)
        }
        .onScrollPhaseChange { _, phase in
            preloadCoalescer.setScrolling(phase != .idle) { ids in
                ids.forEach { store.requestPreloadForVisibleConversation($0) }
            }
        }
        .onAppear {
            if !showcaseQuery.isEmpty { query = showcaseQuery }
            search(immediately: true)
        }
        .onChange(of: query) { search(immediately: false) }
        .onChange(of: store.summaries.count) { search(immediately: trimmedQuery.isEmpty) }
        .onDisappear {
            searchTask?.cancel()
            searchTask = nil
        }
        .accessibilityIdentifier("global-search-sheet")
        .pageNow()
    }

    private func state(of results: GlobalSearchResults) -> PocketIonSheetState {
        guard results.conversations.isEmpty, results.projects.isEmpty else { return .content }
        guard !results.query.isEmpty else {
            return .empty(
                title: PocketIonWords.noConversations(lang),
                message: PocketIonWords.newConversationsShowHere(lang)
            )
        }
        return .empty(
            title: PocketIonWords.noMatches(results.query, lang),
            message: PocketIonWords.searchLooksAt(lang),
            action: PocketIonSheetAction(PocketIonWords.clearSearch(lang)) { query = "" }
        )
    }

    // MARK: Rows

    @ViewBuilder
    private func projectSection(_ results: GlobalSearchResults) -> some View {
        if !results.projects.isEmpty {
            PocketIonSheetSection(lang.t("Projects", "项目")) {
                ForEach(results.projects) { project in
                    Button {
                        onSelectProject(project.id)
                    } label: {
                        PocketIonListRow(title: project.name, subtitle: project.pathDisplay)
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("search-project-\(project.id)")
                    .pocketIonSheetRowFades()
                }
            }
        }
    }

    @ViewBuilder
    private func conversationSection(_ results: GlobalSearchResults) -> some View {
        if !results.conversations.isEmpty {
            PocketIonSheetSection(
                results.query.isEmpty ? lang.t("Recent", "最近") : lang.t("Conversations", "对话")
            ) {
                ForEach(results.conversations) { summary in
                    Button {
                        onSelectConversation(summary.cascadeId)
                    } label: {
                        row(summary, project: results.projectNames[summary.cascadeId])
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("search-result-\(summary.cascadeId)")
                    .pocketIonSheetRowFades()
                    .onAppear {
                        preloadCoalescer.handleVisible(id: summary.cascadeId) {
                            store.requestPreloadForVisibleConversation($0)
                        }
                    }
                }
            }
        }
    }

    private func row(_ summary: CascadeSummary, project: String?) -> some View {
        let second = GlobalSearchSecondLine(
            activity: .of(
                summary,
                hasFailedSend: store.hasFailedSend(for: summary.cascadeId),
                isRetryingSend: store.isRetryingSend(for: summary.cascadeId)
            ),
            project: project ?? AntigravityCloudDetector.displayProjectLabel(
                summary.projectSlug,
                fallback: PocketIonWords.noProject(lang)
            ),
            language: lang
        )
        return AtPageNow { page in
            PocketIonListRow(
                title: store.displayTitle(for: summary),
                subtitle: second.text,
                subtitleDot: second.dot,
                subtitleState: second.state,
                trailingValue: page.ago(summary.updatedAt, .row, lang),
                trailingValueSpoken: page.ago(summary.updatedAt, .voice, lang)
            )
        }
    }

    // MARK: Finding

    private func search(immediately: Bool) {
        searchTask?.cancel()
        let query = trimmedQuery
        guard !query.isEmpty, !immediately, !store.isVerificationMode else {
            found = GlobalSearchPool(store: store).results(for: query)
            return
        }
        searchTask = Task {
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.typingHere))
            guard !Task.isCancelled else { return }
            // Every conversation is prepared for it, so once after the pause and not for each letter.
            let pool = GlobalSearchPool(store: store)
            let results = await Task.detached(priority: .userInitiated) { pool.results(for: query) }.value
            guard !Task.isCancelled else { return }
            found = results
        }
    }
}

/// `Needs approval · ledger-svc`: what is going on comes first, with its dot. Only what waits for the person or went
/// wrong is coloured.
private struct GlobalSearchSecondLine {
    /// The coloured words. What comes after them is `text`.
    let state: String?
    let text: String
    let dot: PocketIonAccentSlot?

    init(activity: ConversationRowActivity?, project: String, language: AppLanguage) {
        guard let activity else {
            state = nil
            text = project
            dot = nil
            return
        }
        let slot: PocketIonAccentSlot? = switch activity {
        case .needsApproval: .amber
        case .failed, .sendFailed: .coral
        case .newReply: .emerald
        case .retryingSend, .backgroundTask, .running: nil
        }
        let words = activity.label(language)
        let isColoured = slot != nil && activity != .newReply
        state = isColoured ? words : nil
        text = isColoured ? project : "\(words) · \(project)"
        dot = slot
    }
}

struct GlobalSearchResults: Sendable {
    /// What was typed when these were found. The words around them follow it, not the field.
    let query: String
    let conversations: [CascadeSummary]
    let projects: [ProjectWorkspace]
    let projectNames: [String: String]
}

/// What a search looks through, copied from the store so that it can look off the main thread.
struct GlobalSearchPool: Sendable {
    private static let recentCount = 12

    private let summaries: [CascadeSummary]
    private let titles: [String: String]
    private let projectNames: [String: String]
    private let projects: [ProjectWorkspace]

    @MainActor
    init(store: AntigravitySessionStore) {
        let isLive = !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
        let projects = store.projects.filter { !$0.isNoProject && (!isLive || store.projectMatchesHostScope($0)) }
        var seen = Set<String>()
        let summaries = store.summaries.filter { summary in
            !summary.isArchived
                && !store.isUnsentLocalNewConversation(summary.cascadeId)
                && (!isLive || store.summaryMatchesHostScope(summary))
                && seen.insert(summary.id).inserted
        }
        self.summaries = summaries
        self.projects = projects
        self.titles = summaries.reduce(into: [:]) { $0[$1.cascadeId] = store.displayTitle(for: $1) }
        self.projectNames = summaries.reduce(into: [:]) { names, summary in
            names[summary.cascadeId] = ConversationSearchMatcher.resolveProjectDisplayName(for: summary, projects: projects)
        }
    }

    /// Without a query the newest ones, with one the best matches first.
    func results(for query: String) -> GlobalSearchResults {
        let tokens = ConversationSearchMatcher.tokenize(query)
        guard !tokens.isEmpty else {
            return GlobalSearchResults(
                query: "", conversations: Array(summaries.prefix(Self.recentCount)), projects: [], projectNames: projectNames
            )
        }
        let normalized = tokens.joined(separator: " ")
        return GlobalSearchResults(
            query: query,
            conversations: conversations(normalized, tokens),
            projects: projects(normalized, tokens),
            projectNames: projectNames
        )
    }

    private func conversations(_ normalized: String, _ tokens: [String]) -> [CascadeSummary] {
        summaries.compactMap { summary -> (summary: CascadeSummary, score: Int)? in
            ConversationSearchMatcher.scoreConversationTokens(
                title: titles[summary.cascadeId] ?? summary.title,
                projectDisplayName: projectNames[summary.cascadeId],
                normalizedQuery: normalized,
                tokens: tokens
            ).map { (summary, $0) }
        }
        .sorted { lhs, rhs in
            if lhs.score != rhs.score { return lhs.score > rhs.score }
            if lhs.summary.updatedAt != rhs.summary.updatedAt { return lhs.summary.updatedAt > rhs.summary.updatedAt }
            return lhs.summary.cascadeId < rhs.summary.cascadeId
        }
        .map(\.summary)
    }

    private func projects(_ normalized: String, _ tokens: [String]) -> [ProjectWorkspace] {
        projects.compactMap { project -> (project: ProjectWorkspace, score: Int)? in
            ConversationSearchMatcher.scoreProjectTokens(name: project.name, normalizedQuery: normalized, tokens: tokens)
                .map { (project, $0) }
        }
        .sorted { lhs, rhs in
            if lhs.score != rhs.score { return lhs.score > rhs.score }
            let order = lhs.project.name.localizedCaseInsensitiveCompare(rhs.project.name)
            return order == .orderedSame ? lhs.project.id < rhs.project.id : order == .orderedAscending
        }
        .map(\.project)
    }
}
