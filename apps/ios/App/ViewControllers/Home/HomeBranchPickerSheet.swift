import SwiftUI
import AntigravityData

/// Branch & Worktree picker sheet for the Home composer (`v2-ds-branch`, `v2-ios-branch-picker`,
/// `v2-ios-branch-more`, `v2-ios-branch-search`).
///
/// - Displays cached branches immediately on open, with 6 skeleton rows when nothing is cached yet.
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

    private var isInitialLoading: Bool {
        !isCloudProject && cachedSnapshot == nil && store.loadingRepoBranchKeys.contains(cacheKey)
    }

    private var isRefreshingInBackground: Bool {
        !isCloudProject && store.refreshingRepoBranchKeys.contains(cacheKey)
    }

    private var branchLoadError: String? {
        isCloudProject ? nil : store.repoBranchFailureByKey[cacheKey]?.message(computer: project.hostName, language: lang)
    }

    private var allOrderedBranches: [RepoBranchInfo] {
        if let snapshot = cachedSnapshot, !snapshot.branches.isEmpty {
            return snapshot.orderedBranches(defaultBranchHint: project.defaultBranchName)
        }
        // Fallback before live GetRepoInfos resolves (or for Cloud projects / ESDD fixtures without seeded snapshots)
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
    private var compactDetent: PresentationDetent {
        let fitted = headerHeight + listContentHeight + footerHeight + PocketIonSpacing.s16
        guard listContentHeight > 0, !isInitialLoading, fitted < Self.compactDetentMaxHeight else {
            return .medium
        }
        return .height(fitted.rounded(.up))
    }

    private static let compactDetentMaxHeight: CGFloat = 440

    private var availableDetents: [PresentationDetent] {
        [compactDetent, .large]
    }

    var body: some View {
        let allBranches = allOrderedBranches
        let totalCount = allBranches.count
        let trimmedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let filteredBranches = normalizedFilteredBranches(from: allBranches, normalizedQuery: trimmedQuery)
        let displayedBranches = Array(filteredBranches.prefix(visibleLimit))
        let hasMoreChunks = visibleLimit < filteredBranches.count
        let prefetchIndex = max(0, displayedBranches.count - RepoBranchesSnapshot.clientPrefetchThreshold)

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

            ScrollView(.vertical, showsIndicators: true) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if isInitialLoading {
                        ForEach(0..<6, id: \.self) { index in
                            BranchPickerSkeletonRowView(widthRatio: skeletonWidthRatio(for: index))
                        }
                    } else if filteredBranches.isEmpty {
                        emptyStateRow(trimmedQuery: trimmedQuery)
                    } else {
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
                            inlineStatusSpinnerRow(
                                text: lang.t("Loading more...", "加载更多..."),
                                identifier: "branch-picker-loading-more"
                            )
                            .onAppear {
                                scheduleNextChunkReveal(totalFilteredCount: filteredBranches.count)
                            }
                        } else if isRefreshingInBackground && !trimmedQuery.isEmpty {
                            inlineStatusSpinnerRow(
                                text: lang.t("Searching all \(totalCount) branches...", "正在搜索全部 \(totalCount) 个分支..."),
                                identifier: "branch-picker-searching-all"
                            )
                        } else if let errorText = branchLoadError {
                            inlineRetryRow(errorText: errorText)
                        } else if trimmedQuery.isEmpty && totalCount > 0 {
                            Text(lang.t("All \(totalCount) branches", "共 \(totalCount) 个分支"))
                                .pocketIonFont(.caption, maxPointSize: 13)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(maxWidth: .infinity, alignment: .center)
                                .padding(.vertical, PocketIonSpacing.s14)
                                .accessibilityIdentifier("branch-picker-end-footer")
                        }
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
            .frame(maxWidth: .infinity, maxHeight: .infinity)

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
        .presentationDetents(Set(availableDetents), selection: $selectedDetent)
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

    private func emptyStateRow(trimmedQuery: String) -> some View {
        VStack(spacing: PocketIonSpacing.s10) {
            if let errorText = branchLoadError, trimmedQuery.isEmpty {
                inlineRetryRow(errorText: errorText)
            } else {
                Text(
                    trimmedQuery.isEmpty
                        ? lang.t("No branches found", "未找到分支")
                        : lang.t("No branch matches \"\(trimmedQuery)\"", "未找到匹配「\(trimmedQuery)」的分支")
                )
                .pocketIonFont(.subhead, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.vertical, PocketIonSpacing.s24)
                .padding(.horizontal, PocketIonSpacing.s20)
                .accessibilityIdentifier("branch-picker-empty-state")
            }
        }
    }

    private func inlineStatusSpinnerRow(text: String, identifier: String) -> some View {
        HStack(spacing: PocketIonSpacing.s10) {
            AntigravityRunningArcIndicatorView(
                isAnimated: true,
                size: PocketIonMetrics.Progress.inlineRingSize,
                tint: AntigravityTheme.inkSecondary
            )
            Text(text)
                .pocketIonFont(.subhead, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
        .accessibilityIdentifier(identifier)
    }

    private func inlineRetryRow(errorText: String) -> some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Text(lang.t("Couldn't load branches", "分支加载失败"))
                .pocketIonFont(.footnote, maxPointSize: 14)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(2)
            Spacer(minLength: 0)
            Button {
                AntigravityHaptics.selection()
                Task { @MainActor in
                    _ = await store.refreshRepoBranches(
                        repoUri: project.workspaceUri,
                        instanceUuidOverride: instanceUuid,
                        forceRefresh: true
                    )
                }
            } label: {
                Text(lang.t("Retry", "重试"))
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 14)
                    .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.vertical, PocketIonSpacing.s6)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("branch-picker-retry-button")
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
        .accessibilityHint(errorText)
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

    private func skeletonWidthRatio(for index: Int) -> CGFloat {
        switch index % 6 {
        case 0: return 0.34
        case 1: return 0.62
        case 2: return 0.54
        case 3: return 0.70
        case 4: return 0.48
        default: return 0.58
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

private struct BranchPickerSkeletonRowView: View {
    let widthRatio: CGFloat

    var body: some View {
        HStack(spacing: PocketIonSpacing.s12) {
            Circle()
                .fill(AntigravityTheme.surfaceSheetChip)
                .frame(width: 14, height: 14)

            RoundedRectangle(cornerRadius: 6, style: .continuous)
                .fill(AntigravityTheme.surfaceSheetChip)
                .frame(width: max(84, 220 * widthRatio), height: 14)

            Spacer(minLength: 0)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s14)
        .accessibilityHidden(true)
    }
}
