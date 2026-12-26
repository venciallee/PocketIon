import SwiftUI
import AntigravityData

/// Branch & Worktree picker sheet for the Home composer (`v2-ds-branch`, `v2-ios-branch-picker`,
/// `v2-ios-branch-more`, `v2-ios-branch-search`).
///
/// - Displays cached branches immediately on open, with grey rows while the computer has not answered yet.
/// - Performs on-demand single-repository `GetRepoInfos` refresh (deferred past sheet spring settle)
///   and periodic background refresh while open.
/// - Supports instant client-side filtering with match highlighting and progressive 50-row lazy chunking.
/// - Pins the `New worktree` switch at the bottom so it combines with any branch (including branches
///   currently checked out in another worktree).
struct HomeBranchPickerSheet: View {
    @Bindable var store: AntigravitySessionStore
    let project: ProjectWorkspace
    let initialSelectedBranch: String
    let initialCreateNewWorktree: Bool
    let onSelect: (String, Bool) -> Void
    let onDismiss: () -> Void

    @State private var searchQuery: String = ""
    @State private var createNewWorktree: Bool
    @State private var visibleLimit: Int = RepoBranchesSnapshot.clientPageSize
    @State private var selectedDetent: PresentationDetent = .medium
    @State private var headerHeight: CGFloat = 0
    @State private var listContentHeight: CGFloat = 0
    @State private var footerHeight: CGFloat = 0
    @State private var deferredRefreshTask: Task<Void, Never>? = nil
    @State private var expandChunkTask: Task<Void, Never>? = nil
    /// The card whose Retry runs: the store forgets why it was there when the new try starts.
    @State private var retriedContent: PageContent? = nil
    @FocusState private var isSearchFocused: Bool

    init(
        store: AntigravitySessionStore,
        project: ProjectWorkspace,
        initialSelectedBranch: String,
        initialCreateNewWorktree: Bool,
        onSelect: @escaping (String, Bool) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.project = project
        self.initialSelectedBranch = initialSelectedBranch
        self.initialCreateNewWorktree = initialCreateNewWorktree
        self.onSelect = onSelect
        self.onDismiss = onDismiss
        self._createNewWorktree = State(initialValue: initialCreateNewWorktree)
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var isCloudProject: Bool {
        project.runtime == .cloud || AntigravityCloudDetector.isCloudWorkspaceURI(project.workspaceUri)
    }

    private var instanceUuid: String? {
        if let origin = project.originInstanceUuid, !origin.isEmpty {
            return origin
        }
        if case let .localHost(id, _) = store.selectedHostScope, !id.isEmpty, id != "unpaired", id != "auto" {
            return id
        }
        return nil
    }

    private var cacheKey: String {
        RepoBranchesSnapshot.cacheKey(repoUri: project.workspaceUri, instanceUuid: instanceUuid)
    }

    private var cachedSnapshot: RepoBranchesSnapshot? {
        store.cachedRepoBranches(forRepoUri: project.workspaceUri, instanceUuid: instanceUuid)
    }

    private var isRefreshingInBackground: Bool {
        !isCloudProject && store.refreshingRepoBranchKeys.contains(cacheKey)
    }

    private var branchFailure: SheetListFailure? {
        isCloudProject ? nil : store.repoBranchFailureByKey[cacheKey]
    }

    private var allOrderedBranches: [RepoBranchInfo] {
        if let snapshot = cachedSnapshot, !snapshot.branches.isEmpty {
            return snapshot.orderedBranches(defaultBranchHint: project.defaultBranchName)
        }
        // The branch the project starts on is no answer of the computer: it must not hide that there was none.
        guard !isAskingComputer else { return [] }
        var seen = Set<String>()
        var fallback: [RepoBranchInfo] = []
        let active = project.defaultBranchName
        if !active.isEmpty, seen.insert(active).inserted {
            fallback.append(RepoBranchInfo(name: active, isCurrentBranch: true))
        }
        for name in project.worktrees {
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty,
                  trimmed != ProjectWorkspace.newWorktreeOptionKey,
                  trimmed != "Repo default",
                  seen.insert(trimmed).inserted else { continue }
            fallback.append(RepoBranchInfo(name: trimmed, isCurrentBranch: false))
        }
        return fallback
    }

    /// The branches of this project come from a computer. Cloud projects and made-up data have no one to ask.
    private var isAskingComputer: Bool {
        !isCloudProject
            && !store.isVerificationMode
            && !project.workspaceUri.isEmpty
            && (store.hasPairedBackend || store.isLiveBackendConnected)
    }

    private var computer: String {
        store.resolvedHostName(forInstanceUuid: instanceUuid, fallback: project.hostName)
    }

    private func pageContent(filtered: [RepoBranchInfo], all: [RepoBranchInfo], query: String) -> PageContent {
        let answered = !isAskingComputer || cachedSnapshot != nil
        return PageContent.of(
            hasContent: !filtered.isEmpty,
            answered: answered,
            isSearching: !query.isEmpty && !all.isEmpty,
            offline: !answered && !store.isConnectingNow && !store.isProjectHostReachable(project),
            failure: branchFailure
        ).orStays(retriedContent)
    }

    private func normalizedFilteredBranches(
        from allBranches: [RepoBranchInfo],
        normalizedQuery: String
    ) -> [RepoBranchInfo] {
        guard !normalizedQuery.isEmpty else { return allBranches }
        return allBranches.filter { branch in
            branch.name.localizedCaseInsensitiveContains(normalizedQuery)
                || (branch.displayWorktreePath?.localizedCaseInsensitiveContains(normalizedQuery) == true)
        }
    }

    private func scheduleNextChunkReveal(totalFilteredCount: Int) {
        guard visibleLimit < totalFilteredCount else { return }
        if store.isVerificationMode {
            visibleLimit = min(totalFilteredCount, visibleLimit + RepoBranchesSnapshot.clientPageSize)
            return
        }
        guard expandChunkTask == nil else { return }
        expandChunkTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(90))
            guard !Task.isCancelled else { return }
            expandChunkTask = nil
            visibleLimit = min(totalFilteredCount, visibleLimit + RepoBranchesSnapshot.clientPageSize)
        }
    }

    /// Short lists hug their content so the dimmed area right below them dismisses the sheet;
    /// longer lists keep the standard half-height detent.
    private func compactDetent(for content: PageContent) -> PresentationDetent {
        let fitted = headerHeight + listContentHeight + footerHeight + PocketIonSpacing.s16
        guard listContentHeight > 0, content == .content, fitted < Self.compactDetentMaxHeight else {
            return .medium
        }
        return .height(fitted.rounded(.up))
    }

    private static let compactDetentMaxHeight: CGFloat = 440

    var body: some View {
        let allBranches = allOrderedBranches
        let totalCount = allBranches.count
        let trimmedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let filteredBranches = normalizedFilteredBranches(from: allBranches, normalizedQuery: trimmedQuery)
        let displayedBranches = Array(filteredBranches.prefix(visibleLimit))
        let hasMoreChunks = visibleLimit < filteredBranches.count
        let prefetchIndex = max(0, displayedBranches.count - RepoBranchesSnapshot.clientPrefetchThreshold)
        let content = pageContent(filtered: filteredBranches, all: allBranches, query: trimmedQuery)
        let compactDetent = compactDetent(for: content)

        VStack(spacing: 0) {
            VStack(spacing: 0) {
                searchBar(totalCount: totalCount)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s16)
                    .padding(.bottom, PocketIonSpacing.s10)

                repoHeaderRow
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.bottom, PocketIonSpacing.s8)
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { headerHeight = $0 }

            PocketIonLoadingContent(
                isLoading: content == .bars,
                atOnce: true,
                says: PocketIonWords.connectingTo(computer, lang),
                wayOut: (PocketIonWords.retry(lang), { retryLoad(content) })
            ) {
                PocketIonSkeletonListCard(
                    label: lang.t("branches", "分支"),
                    lines: 1,
                    hasLead: false,
                    isInBox: false
                )
            } content: {
                if content == .content {
                    ScrollView(.vertical, showsIndicators: true) {
                        LazyVStack(alignment: .leading, spacing: 0) {
                            ForEach(Array(displayedBranches.enumerated()), id: \.element.name) { idx, branch in
                                let isSelected = branch.name == initialSelectedBranch
                                let isDisabled = branch.isCheckedOutInAnotherWorktree && !createNewWorktree
                                BranchPickerRowView(
                                    branch: branch,
                                    isSelected: isSelected,
                                    isDisabled: isDisabled,
                                    highlightQuery: trimmedQuery,
                                    language: lang,
                                    onTap: {
                                        AntigravityHaptics.selection()
                                        onSelect(branch.name, createNewWorktree)
                                    }
                                )
                                .equatable()
                                .onAppear {
                                    // Pure in-memory client-side chunk reveal (zero network side effects).
                                    if hasMoreChunks && idx >= prefetchIndex {
                                        scheduleNextChunkReveal(totalFilteredCount: filteredBranches.count)
                                    }
                                }
                            }

                            if hasMoreChunks {
                                inlineStatusSpinnerRow(text: nil, identifier: "branch-picker-loading-more")
                                .onAppear {
                                    scheduleNextChunkReveal(totalFilteredCount: filteredBranches.count)
                                }
                            } else if branchFailure != nil {
                                inlineRetryRow
                            } else if isRefreshingInBackground && !trimmedQuery.isEmpty {
                                inlineStatusSpinnerRow(
                                    text: PocketIonWords.searchingBranches(totalCount, lang),
                                    identifier: "branch-picker-searching-all"
                                )
                            } else if trimmedQuery.isEmpty && totalCount > 0 {
                                Text(lang.t("All \(totalCount) branches", "共 \(totalCount) 个分支"))
                                    .pocketIonFont(.caption, maxPointSize: 13)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .frame(maxWidth: .infinity, alignment: .center)
                                    .padding(.vertical, PocketIonSpacing.s14)
                                    .accessibilityIdentifier("branch-picker-end-footer")
                            }
                        }
                        .padding(.bottom, PocketIonSpacing.s8)
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { listContentHeight = $0 }
                    }
                    .onScrollPhaseChange { _, newPhase in
                        if newPhase == .interacting && selectedDetent != .large {
                            selectedDetent = .large
                        }
                    }
                } else {
                    stateCard(content, query: trimmedQuery)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)

            if !isCloudProject {
                VStack(spacing: 0) {
                    Divider()
                        .overlay(AntigravityTheme.cardBorder)

                    newWorktreeFooterRow
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.vertical, PocketIonSpacing.s12)
                }
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { footerHeight = $0 }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home-branch-picker-sheet")
        .presentationDetents([compactDetent, .large], selection: $selectedDetent)
        .onChange(of: compactDetent) { _, newValue in
            // Keep the selection inside the detent set when the fitted height changes.
            if selectedDetent != .large { selectedDetent = newValue }
        }
        .presentationDragIndicator(.visible)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .onChange(of: isSearchFocused) { _, focused in
            if focused && selectedDetent != .large {
                selectedDetent = .large
            }
        }
        .onChange(of: searchQuery) { _, _ in
            expandChunkTask?.cancel()
            expandChunkTask = nil
            visibleLimit = RepoBranchesSnapshot.clientPageSize
            if !searchQuery.isEmpty && selectedDetent != .large {
                selectedDetent = .large
            }
        }
        .onAppear {
            guard !isCloudProject, !project.workspaceUri.isEmpty else { return }
            if store.isVerificationMode {
                return
            }
            deferredRefreshTask?.cancel()
            deferredRefreshTask = Task { @MainActor in
                // Defer background fetch past the sheet presentation spring (~450ms) so the sheet opens at 120fps.
                try? await Task.sleep(for: .milliseconds(450))
                guard !Task.isCancelled else { return }
                store.startPeriodicRepoBranchRefresh(
                    repoUri: project.workspaceUri,
                    instanceUuidOverride: instanceUuid,
                    interval: RepoBranchesSnapshot.defaultSheetRefreshInterval,
                    immediateIfStale: true
                )
            }
        }
        .onDisappear {
            deferredRefreshTask?.cancel()
            deferredRefreshTask = nil
            expandChunkTask?.cancel()
            expandChunkTask = nil
            if !isCloudProject, !project.workspaceUri.isEmpty, !store.isVerificationMode {
                // Return to the lighter Home periodic refresh cadence once the sheet closes.
                store.startPeriodicRepoBranchRefresh(
                    repoUri: project.workspaceUri,
                    instanceUuidOverride: instanceUuid,
                    interval: RepoBranchesSnapshot.defaultPeriodicRefreshInterval,
                    immediateIfStale: false
                )
            }
        }
    }

    private func searchBar(totalCount: Int) -> some View {
        let placeholder = totalCount > 0
            ? lang.t("Search \(totalCount) branches", "搜索 \(totalCount) 个分支")
            : lang.t("Search branches", "搜索分支")
        return HStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)

            TextField(
                placeholder,
                text: $searchQuery,
                prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
            )
                .pocketIonFont(.body, maxPointSize: 17)
                .foregroundStyle(AntigravityTheme.inkReading)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled(true)
                .submitLabel(.search)
                .focused($isSearchFocused)
                .accessibilityIdentifier("branch-picker-search-field")

            if !searchQuery.isEmpty {
                Button {
                    AntigravityHaptics.selection()
                    searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Clear search", "清除搜索"))
                .accessibilityIdentifier("branch-picker-search-clear")
            }
        }
        .padding(.horizontal, PocketIonSpacing.s14)
        .frame(height: 44)
        .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
    }

    private var repoHeaderRow: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Image(systemName: isCloudProject ? "cloud" : "folder")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)
            Text(project.name)
                .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
            Spacer(minLength: 0)
        }
    }

    /// No branches to pick: why, or what fits the search.
    @ViewBuilder
    private func stateCard(_ content: PageContent, query: String) -> some View {
        switch content {
        case .refused, .offline, .failed:
            LoadFailedCard(
                store: store,
                content: content,
                computer: computer,
                what: lang.t("load branches", "加载分支"),
                failure: branchFailure,
                failedLine: [branchFailure?.message(computer: computer, language: lang), startOnDefaultBranch]
                    .compactMap { $0 }
                    .joined(separator: lang.t(" ", "")),
                offlineLine: startOnDefaultBranch,
                place: .sheet,
                isWorking: retriedContent != nil,
                retryIdentifier: "branch-picker-retry-button"
            ) {
                retryLoad(content)
            }
            .accessibilityIdentifier("branch-picker-error-row")
        case .noMatches:
            PocketIonStateCard(
                title: PocketIonWords.noMatches(query, lang),
                actionTitle: PocketIonWords.clearSearch(lang),
                place: .sheet,
                actionIdentifier: "btn-clear-search"
            ) {
                searchQuery = ""
            }
            .accessibilityIdentifier("branch-picker-empty-state")
        case .empty:
            PocketIonStateCard(
                title: PocketIonWords.noneYet(lang.t("branches", "分支"), lang),
                message: PocketIonWords.startsOnCurrentBranch(lang),
                place: .sheet
            )
            .accessibilityIdentifier("branch-picker-empty-state")
        case .content, .bars:
            EmptyView()
        }
    }

    /// The conversation can start without the list: on the branch the project is on.
    private var startOnDefaultBranch: String? {
        let branch = project.defaultBranchName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !branch.isEmpty else { return nil }
        return lang.t("You can start on \(branch).", "可以先从 \(branch) 开始。")
    }

    /// `text` nil: the next rows come by themselves, so only the ring shows.
    private func inlineStatusSpinnerRow(text: String?, identifier: String) -> some View {
        HStack(spacing: PocketIonSpacing.s10) {
            PocketIonRingSpinner(
                size: PocketIonSpec.Ring.row,
                label: text == nil ? PocketIonWords.loading(lang.t("more branches", "更多分支"), lang) : nil
            )
            if let text {
                Text(text)
                    .pocketIonFont(.subhead, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Spacer(minLength: 0)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
        .accessibilityIdentifier(identifier)
    }

    /// The branches stay, and one line at their end says that they may be old.
    private var inlineRetryRow: some View {
        let isWorking = retriedContent != nil
        return HStack(spacing: PocketIonSpacing.s8) {
            Text(PocketIonWords.couldnt(lang.t("load branches", "加载分支"), lang))
                .pocketIonFont(.footnote, maxPointSize: 14)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(2)
            Spacer(minLength: 0)
            Button {
                AntigravityHaptics.selection()
                retryLoad(.content)
            } label: {
                Text(PocketIonWords.retry(lang))
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 14)
                    .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                    .opacity(isWorking ? 0 : 1)
                    .overlay {
                        if isWorking { PocketIonRingSpinner(size: PocketIonSpec.Ring.inline) }
                    }
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.vertical, PocketIonSpacing.s6)
            }
            .buttonStyle(.plain)
            .disabled(isWorking)
            .accessibilityLabel(PocketIonWords.retry(lang))
            .accessibilityValue(isWorking ? PocketIonWords.retrying(lang) : "")
            .accessibilityIdentifier("branch-picker-retry-button")
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
        .accessibilityHint(branchFailure?.message(computer: computer, language: lang) ?? "")
        .accessibilityIdentifier("branch-picker-error-row")
    }

    private var newWorktreeFooterRow: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            Image(systemName: "rectangle.split.2x1")
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: 22)
                .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: 2) {
                Text(lang.t("New worktree", "新建 Worktree"))
                    .pocketIonFont(.subheadSemibold, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkReading)
                Text(lang.t("Keeps your checkout untouched", "保持当前工作区不变"))
                    .pocketIonFont(.caption, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }

            Spacer(minLength: 8)

            Toggle("", isOn: Binding(
                get: { createNewWorktree },
                set: { newValue in
                    AntigravityHaptics.selection()
                    createNewWorktree = newValue
                }
            ))
            .labelsHidden()
            .tint(PocketIonAccentSlot.emerald.swatchColor)
            .accessibilityLabel(lang.t("New worktree", "新建 Worktree"))
            .accessibilityIdentifier("home-branch-new-worktree-toggle")
        }
        .contentShape(Rectangle())
    }

    private func retryLoad(_ content: PageContent) {
        retriedContent = content == .bars ? nil : content
        Task { @MainActor in
            store.askAgainNow(instanceId: instanceUuid)
            if !store.isProjectHostReachable(project) {
                await store.reconnectNow(userInitiated: true)
            }
            _ = await store.refreshRepoBranches(
                repoUri: project.workspaceUri,
                instanceUuidOverride: instanceUuid,
                forceRefresh: true
            )
            retriedContent = nil
        }
    }
}

/// Equatable leaf row so unchanged branch rows skip SwiftUI `body` evaluation while typing/toggling.
private struct BranchPickerRowView: View, Equatable {
    let branch: RepoBranchInfo
    let isSelected: Bool
    let isDisabled: Bool
    let highlightQuery: String
    let language: AppLanguage
    let onTap: () -> Void

    nonisolated static func == (lhs: BranchPickerRowView, rhs: BranchPickerRowView) -> Bool {
        lhs.branch == rhs.branch
            && lhs.isSelected == rhs.isSelected
            && lhs.isDisabled == rhs.isDisabled
            && lhs.highlightQuery == rhs.highlightQuery
            && lhs.language == rhs.language
    }

    var body: some View {
        Button {
            onTap()
        } label: {
            HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                PocketIonGlyphView(.branch, side: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary.opacity(isDisabled ? 0.45 : 0.85))
                    .frame(width: 20, alignment: .center)

                VStack(alignment: .leading, spacing: 2) {
                    branchTitleText
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)

                    if branch.isCheckedOutInAnotherWorktree {
                        let worktreeSubtitle: String = {
                            if let path = branch.displayWorktreePath, !path.isEmpty {
                                return language.t("In another worktree · \(path)", "已在其他 Worktree · \(path)")
                            }
                            return language.t("In another worktree", "已在其他 Worktree")
                        }()
                        Text(worktreeSubtitle)
                            .pocketIonFont(.caption, maxPointSize: 13)
                            .foregroundStyle(AntigravityTheme.inkSecondary.opacity(isDisabled ? 0.72 : 0.90))
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                }

                Spacer(minLength: 8)

                if isSelected {
                    Image(systemName: "checkmark")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .accessibilityHidden(true)
                } else if let age = branch.lastCommitAgeLabel, !age.isEmpty {
                    Text(age)
                        .pocketIonFont(.caption, maxPointSize: 13)
                        .foregroundStyle(AntigravityTheme.inkSecondary.opacity(isDisabled ? 0.60 : 0.85))
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(isDisabled)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier("home-branch-option-\(branch.name)")
    }

    private var branchTitleText: Text {
        if !highlightQuery.isEmpty {
            return Text(highlightedAttributedBranchName)
        }
        if let prefix = branch.prefixSegment {
            var attributed = AttributedString(branch.name)
            attributed.font = .system(size: 16, weight: .regular)
            attributed.foregroundColor = isDisabled
                ? AntigravityTheme.inkSecondary.opacity(0.68)
                : AntigravityTheme.inkReading
            if let prefixRange = attributed.range(of: prefix) {
                attributed[prefixRange].foregroundColor = AntigravityTheme.inkSecondary.opacity(isDisabled ? 0.55 : 0.82)
            }
            return Text(attributed)
        }
        return Text(branch.name)
            .font(.system(size: 16, weight: isSelected ? .medium : .regular))
            .foregroundStyle(
                isDisabled
                    ? AntigravityTheme.inkSecondary.opacity(0.68)
                    : AntigravityTheme.inkReading
            )
    }

    private var highlightedAttributedBranchName: AttributedString {
        var attributed = AttributedString(branch.name)
        attributed.font = .system(size: 16, weight: .regular)
        attributed.foregroundColor = AntigravityTheme.inkSecondary.opacity(isDisabled ? 0.55 : 0.85)
        var searchStart = attributed.startIndex
        while searchStart < attributed.endIndex,
              let range = attributed[searchStart..<attributed.endIndex].range(
                of: highlightQuery,
                options: [.caseInsensitive, .diacriticInsensitive]
              ) {
            attributed[range].foregroundColor = isDisabled
                ? AntigravityTheme.inkSecondary.opacity(0.85)
                : AntigravityTheme.inkReading
            attributed[range].font = .system(size: 16, weight: .semibold)
            searchStart = range.upperBound
        }
        return attributed
    }
}
