import SwiftUI
import AntigravityData

/// Native iOS Artifacts sheet (backed by `GetConversationOverview` + live turn diffs/artifacts):
/// - Presents as a floating iOS 26 Liquid Glass partial-detent sheet (`.fraction(0.76)` / `.large`)
/// - Capsule-first grouped cards with semantic tinted `34×28pt` icon badges
/// - Adaptive segmented filter (`All` / `Artifacts` / `Changes` / `PRs`) shown only when ≥ 2 categories exist
/// - In-sheet `NavigationStack` drill-down for artifacts and changed files so Back returns to Artifacts
public struct ConversationOverviewSheetView: View {
    private enum FilterTab: String, CaseIterable, Identifiable {
        case all
        case artifacts
        case changes
        case pullRequests

        var id: String { rawValue }
    }

    private enum DrilldownRoute: Hashable {
        case artifact(path: String)
        case fileDiff(filePath: String)
    }

    private struct ChangedFileEntry: Identifiable {
        let id: String
        let filePath: String
        let displayPath: String
        let fileName: String
        let parentDir: String
        let additions: Int
        let deletions: Int
    }

    @Bindable private var store: AntigravitySessionStore
    private let isPresentedAsNativeSheet: Bool
    @Environment(\.dismiss) private var dismiss
    @State private var isRefreshing: Bool = false
    @State private var selectedTab: FilterTab = .all
    @State private var navigationPath: [DrilldownRoute] = []

    public init(
        store: AntigravitySessionStore,
        isPresentedAsNativeSheet: Bool = false
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var changedFiles: [ChangedFileEntry] {
        let diffs = store.isVerificationMode ? store.activeTurnDiffs : store.effectiveLiveTurnDiffs
        if !diffs.isEmpty {
            return diffs.map { diff in
                let display = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
                let split = Self.splitDisplayPath(display)
                return ChangedFileEntry(
                    id: diff.filePath,
                    filePath: diff.filePath,
                    displayPath: display,
                    fileName: split.fileName,
                    parentDir: split.parentDir,
                    additions: max(0, diff.additions),
                    deletions: max(0, diff.deletions)
                )
            }
        }
        return store.conversationOverview.modifiedFiles.map { file in
            let display = FilePatchDiff.cleanDisplayFilePath(file)
            let split = Self.splitDisplayPath(display)
            return ChangedFileEntry(
                id: file,
                filePath: file,
                displayPath: display,
                fileName: split.fileName,
                parentDir: split.parentDir,
                additions: 0,
                deletions: 0
            )
        }
    }

    private static func splitDisplayPath(_ displayPath: String) -> (fileName: String, parentDir: String) {
        let ns = displayPath as NSString
        let fileName = ns.lastPathComponent
        let parent = ns.deletingLastPathComponent
        if fileName.isEmpty {
            return (displayPath, "")
        }
        return (fileName, parent == "." ? "" : parent)
    }

    private var totalAdditions: Int {
        let sum = changedFiles.reduce(0) { $0 + $1.additions }
        return sum > 0 ? sum : max(0, store.conversationOverview.reviewAdditions)
    }

    private var totalDeletions: Int {
        let sum = changedFiles.reduce(0) { $0 + $1.deletions }
        return sum > 0 ? sum : max(0, store.conversationOverview.reviewDeletions)
    }

    private var visibleArtifacts: [ArtifactSnapshot] {
        let primary = store.activeArtifacts.filter(\.isUserVisibleArtifact)
        if !primary.isEmpty { return primary }
        return store.conversationOverview.artifacts.filter(\.isUserVisibleArtifact)
    }

    private var linkedPullRequests: [GitHubPullRequestInfo] {
        store.conversationOverview.pullRequests.map { store.resolvedPullRequest($0) }
    }

    private var hasAnyOverviewContent: Bool {
        !changedFiles.isEmpty || !visibleArtifacts.isEmpty || !linkedPullRequests.isEmpty
    }

    private var availableFilterTabs: [FilterTab] {
        var categories: [FilterTab] = []
        if !visibleArtifacts.isEmpty { categories.append(.artifacts) }
        if !changedFiles.isEmpty { categories.append(.changes) }
        if !linkedPullRequests.isEmpty { categories.append(.pullRequests) }
        guard categories.count >= 2 else { return [] }
        return [.all] + categories
    }

    private var effectiveSelectedTab: FilterTab {
        guard !availableFilterTabs.isEmpty else { return .all }
        return availableFilterTabs.contains(selectedTab) ? selectedTab : .all
    }

    private var summarySubtitle: String {
        var parts: [String] = []
        if !visibleArtifacts.isEmpty {
            parts.append(
                lang.t(
                    visibleArtifacts.count == 1 ? "1 artifact" : "\(visibleArtifacts.count) artifacts",
                    "\(visibleArtifacts.count) 份产物"
                )
            )
        }
        if !changedFiles.isEmpty {
            parts.append(
                lang.t(
                    changedFiles.count == 1 ? "1 file" : "\(changedFiles.count) files",
                    "\(changedFiles.count) 个文件"
                )
            )
        }
        if !linkedPullRequests.isEmpty {
            parts.append(
                lang.t(
                    linkedPullRequests.count == 1 ? "1 PR" : "\(linkedPullRequests.count) PRs",
                    "\(linkedPullRequests.count) 个 PR"
                )
            )
        }
        return parts.joined(separator: " · ")
    }

    public var body: some View {
        NavigationStack(path: $navigationPath) {
            rootSheetContent
                #if os(iOS)
                .toolbar(.hidden, for: .navigationBar)
                #endif
                .navigationDestination(for: DrilldownRoute.self) { route in
                    switch route {
                    case .artifact(let path):
                        RichArtifactViewerSheet(
                            store: store,
                            artifactPath: path,
                            isEmbeddedInNavigationStack: true
                        )
                    case .fileDiff(let filePath):
                        SingleFileDiffSheetView(
                            store: store,
                            filePath: filePath,
                            stepIndex: nil,
                            showsReviewAllFiles: true,
                            isEmbeddedInNavigationStack: true
                        )
                    }
                }
        }
        .accessibilityIdentifier("sheet_conversation_overview")
        .task {
            guard !store.isVerificationMode,
                  store.hasPairedBackend || store.isLiveBackendConnected else { return }
            let hadCachedContent = hasAnyOverviewContent
            if !hadCachedContent {
                isRefreshing = true
            }
            // Defer live network refresh past the sheet presentation spring (~450ms)
            // so network responses never collide with opening or detent expansion.
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled else {
                isRefreshing = false
                return
            }
            defer { isRefreshing = false }
            await store.refreshConversationOverview()
        }
    }

    private var rootSheetContent: some View {
        VStack(spacing: 0) {
            sheetHeader

            if !availableFilterTabs.isEmpty {
                segmentedFilterStrip
                    .padding(.horizontal, 16)
                    .padding(.bottom, 12)
            }

            if !hasAnyOverviewContent && isRefreshing {
                VStack(spacing: 12) {
                    ProgressView()
                        .tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Loading artifacts…", "正在加载产物…"))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if !hasAnyOverviewContent {
                emptyArtifactsState
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 18) {
                        if !visibleArtifacts.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .artifacts) {
                            artifactsSection
                        }
                        if !changedFiles.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .changes) {
                            changedFilesSection
                        }
                        if !linkedPullRequests.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .pullRequests) {
                            pullRequestsSection
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
                    .padding(.bottom, 24)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
    }

    // MARK: - Sheet Header & Segmented Filter

    private var sheetHeader: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(lang.t("Artifacts", "产物"))
                    .font(.system(size: 20, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .accessibilityAddTraits(.isHeader)

                if !summarySubtitle.isEmpty {
                    Text(summarySubtitle)
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 8)

            AntigravityGlassIconButton(
                systemImage: "xmark",
                diameter: 34,
                iconSize: 13,
                iconWeight: .semibold,
                iconTint: AntigravityTheme.inkSecondary,
                accessibilityLabel: lang.t("Done", "完成"),
                accessibilityIdentifier: "btn-close-overview"
            ) {
                store.presentedSheet = nil
                dismiss()
            }
        }
        .padding(.horizontal, 18)
        .padding(.top, isPresentedAsNativeSheet ? 16 : 12)
        .padding(.bottom, 12)
    }

    private var segmentedFilterStrip: some View {
        HStack(spacing: 4) {
            ForEach(availableFilterTabs) { tab in
                let isSelected = effectiveSelectedTab == tab
                Button {
                    guard selectedTab != tab else { return }
                    AntigravityHaptics.selection()
                    withAnimation(.spring(response: 0.28, dampingFraction: 0.84)) {
                        selectedTab = tab
                    }
                } label: {
                    Text(tabLabel(for: tab))
                        .font(.system(size: 12.5, weight: isSelected ? .semibold : .medium))
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 32)
                        .padding(.horizontal, 6)
                        .background {
                            if isSelected {
                                Capsule()
                                    .fill(AntigravityTheme.surfaceSegmentedSelection)
                            }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("artifacts-filter-\(tab.rawValue)")
            }
        }
        .padding(4)
        .background(AntigravityTheme.surfaceSegmentedTrack, in: Capsule())
        .accessibilityIdentifier("artifacts-filter-strip")
    }

    private func tabLabel(for tab: FilterTab) -> String {
        switch tab {
        case .all:
            return lang.t("All", "全部")
        case .artifacts:
            return lang.t("Artifacts \(visibleArtifacts.count)", "产物 \(visibleArtifacts.count)")
        case .changes:
            return lang.t("Changes \(changedFiles.count)", "变更 \(changedFiles.count)")
        case .pullRequests:
            return lang.t("PRs \(linkedPullRequests.count)", "PR \(linkedPullRequests.count)")
        }
    }

    // MARK: - Empty State

    private var emptyArtifactsState: some View {
        VStack(spacing: 12) {
            ZStack {
                Capsule()
                    .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                    .frame(width: 56, height: 44)
                Image(systemName: "square.stack.3d.up")
                    .font(.system(size: 21, weight: .medium))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            }
            .padding(.bottom, 2)

            Text(lang.t("No artifacts yet", "暂无产物"))
                .font(.system(size: 16.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)

            Text(lang.t(
                "Plans, specs, modified files, and linked pull requests from this conversation will appear here.",
                "当前对话生成的文档、修改的文件和关联的 Pull Request 会显示在这里。"
            ))
            .font(.system(size: 13.5))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 32)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityIdentifier("overview-empty-state")
    }

    // MARK: - Grouped Capsule Sections

    private var artifactsSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("ARTIFACTS · \(visibleArtifacts.count)", "产物 · \(visibleArtifacts.count)"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.5)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, 4)

            VStack(spacing: 0) {
                ForEach(Array(visibleArtifacts.enumerated()), id: \.element.id) { index, artifact in
                    Button {
                        AntigravityHaptics.selection()
                        store.selectedArtifactPath = artifact.artifactPath
                        navigationPath.append(.artifact(path: artifact.artifactPath))
                    } label: {
                        HStack(spacing: 12) {
                            capsuleIconBadge(
                                systemImage: artifactIconName(for: artifact.kind),
                                tint: artifactBadgeTint(for: artifact.kind)
                            )

                            VStack(alignment: .leading, spacing: 2) {
                                Text(artifact.title)
                                    .font(.system(size: 14.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)

                                Text(FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath))
                                    .font(.system(size: 12, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                                    .truncationMode(.middle)
                            }

                            Spacer(minLength: 6)

                            Image(systemName: "chevron.right")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 54)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if index < visibleArtifacts.count - 1 {
                        insetRowDivider
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .antigravityGlassSheetCard(cornerRadius: 18)
        }
    }

    private var changedFilesSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text(lang.t("CHANGED FILES · \(changedFiles.count)", "变更文件 · \(changedFiles.count)"))
                    .font(.system(size: 11.5, weight: .semibold))
                    .tracking(0.5)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                if totalAdditions > 0 || totalDeletions > 0 {
                    HStack(spacing: 4) {
                        Text("+\(totalAdditions)")
                            .foregroundStyle(AntigravityTheme.statusDone)
                        Text("-\(totalDeletions)")
                            .foregroundStyle(AntigravityTheme.statusError)
                    }
                    .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                }

                Spacer(minLength: 6)

                Button {
                    AntigravityHaptics.selection()
                    store.presentedSheet = nil
                    store.activeRoute = .turnDiffReview
                } label: {
                    Text(lang.t("Review All", "全部审查"))
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 11)
                        .padding(.vertical, 5)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.14), in: Capsule())
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-overview-open-diff-review")
            }
            .padding(.horizontal, 4)

            VStack(spacing: 0) {
                ForEach(Array(changedFiles.enumerated()), id: \.element.id) { index, file in
                    Button {
                        AntigravityHaptics.selection()
                        navigationPath.append(.fileDiff(filePath: file.filePath))
                    } label: {
                        HStack(spacing: 12) {
                            ZStack {
                                Capsule()
                                    .fill(AntigravityTheme.statusDone.opacity(0.13))
                                    .frame(width: 34, height: 28)
                                AntigravityFileIconView(path: file.filePath, size: 16)
                            }

                            VStack(alignment: .leading, spacing: 2) {
                                Text(file.fileName)
                                    .font(.system(size: 14, weight: .medium, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                                    .truncationMode(.middle)

                                if !file.parentDir.isEmpty {
                                    Text(file.parentDir)
                                        .font(.system(size: 11.5))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .lineLimit(1)
                                        .truncationMode(.head)
                                }
                            }

                            Spacer(minLength: 6)

                            if file.additions > 0 || file.deletions > 0 {
                                HStack(spacing: 4) {
                                    if file.additions > 0 {
                                        Text("+\(file.additions)")
                                            .foregroundStyle(AntigravityTheme.statusDone)
                                    }
                                    if file.deletions > 0 {
                                        Text("-\(file.deletions)")
                                            .foregroundStyle(AntigravityTheme.statusError)
                                    }
                                }
                                .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                            }

                            Image(systemName: "chevron.right")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 54)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if index < changedFiles.count - 1 {
                        insetRowDivider
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .antigravityGlassSheetCard(cornerRadius: 18)
        }
    }

    private var pullRequestsSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("PULL REQUESTS · \(linkedPullRequests.count)", "拉取请求 · \(linkedPullRequests.count)"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.5)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, 4)

            VStack(spacing: 0) {
                ForEach(Array(linkedPullRequests.enumerated()), id: \.element.id) { index, pr in
                    let statusColor = pullRequestTint(for: pr.state)
                    let detailLine = pr.checksSummary.isEmpty ? pr.title : "\(pr.title) · \(pr.checksSummary)"

                    HStack(spacing: 12) {
                        capsuleIconBadge(systemImage: "arrow.triangle.pull", tint: statusColor)

                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Text("\(pr.ownerRepo) #\(pr.number)")
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)

                                if pr.state != .unknown {
                                    Text(pr.state.rawValue.uppercased())
                                        .font(.system(size: 9.5, weight: .bold))
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(statusColor.opacity(0.16), in: Capsule())
                                        .foregroundStyle(statusColor)
                                }
                            }

                            Text(detailLine)
                                .font(.system(size: 12))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                        }

                        Spacer(minLength: 6)

                        if let url = URL(string: pr.url) {
                            Link(destination: url) {
                                Image(systemName: "arrow.up.right")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .frame(width: 30, height: 30)
                                    .background(AntigravityTheme.accentPeriwinkle.opacity(0.12), in: Circle())
                            }
                            .simultaneousGesture(TapGesture().onEnded {
                                store.markPullRequestOpenedExternally(pr)
                            })
                        }
                    }
                    .padding(.horizontal, 14)
                    .frame(minHeight: 56)

                    if index < linkedPullRequests.count - 1 {
                        insetRowDivider
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .antigravityGlassSheetCard(cornerRadius: 18)
        }
    }

    // MARK: - Capsule Visual Helpers

    private func capsuleIconBadge(systemImage: String, tint: Color) -> some View {
        ZStack {
            Capsule()
                .fill(tint.opacity(0.14))
                .frame(width: 34, height: 28)
            Image(systemName: systemImage)
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(tint)
        }
    }

    private var insetRowDivider: some View {
        Rectangle()
            .fill(AntigravityTheme.subtleDivider)
            .frame(height: 0.5)
            .padding(.leading, 60)
    }

    private func artifactIconName(for kind: ArtifactKind) -> String {
        switch kind {
        case .implementationPlan: return "list.bullet.rectangle.portrait"
        case .walkthrough: return "doc.richtext"
        case .taskList: return "checklist"
        case .generativeUIHTML: return "sparkles.rectangle.stack"
        case .urlBookmark: return "globe"
        case .pdfDocument: return "doc.text"
        case .jupyterNotebook: return "chevron.left.forwardslash.chevron.right"
        case .imageAsset: return "photo"
        case .videoAsset: return "play.rectangle"
        case .unsupportedAsset: return "doc"
        }
    }

    private func artifactBadgeTint(for kind: ArtifactKind) -> Color {
        switch kind {
        case .implementationPlan, .walkthrough, .pdfDocument, .unsupportedAsset:
            return AntigravityTheme.accentPeriwinkle
        case .taskList:
            return AntigravityTheme.capsuleTeal
        case .generativeUIHTML, .jupyterNotebook:
            return AntigravityTheme.capsuleIndigo
        case .urlBookmark:
            return AntigravityTheme.statusWaiting
        case .imageAsset, .videoAsset:
            return AntigravityTheme.statusMerged
        }
    }

    private func pullRequestTint(for state: GitHubPullRequestInfo.PRState) -> Color {
        switch state {
        case .open: return AntigravityTheme.statusDone
        case .merged: return AntigravityTheme.statusMerged
        case .closed: return AntigravityTheme.statusError
        case .draft, .unknown: return AntigravityTheme.inkSecondary
        }
    }
}
