import SwiftUI
import AntigravityData

/// What a conversation made (`v2-ios-artifacts`): documents, changed files, recordings and pull requests, one box each,
/// with tabs above them. A tap opens one inside the same sheet.
public struct ConversationOverviewSheetView: View {
    private enum FilterTab: String, CaseIterable, Identifiable {
        case all
        case docs
        case code
        case media

        var id: String { rawValue }
    }

    private enum DrilldownRoute: Hashable {
        case artifact(path: String)
        case planReview(path: String)
        case fileDiff(filePath: String)
    }

    private struct ChangedFileEntry: Identifiable {
        let id: String
        let filePath: String
        let displayPath: String
        let fileName: String
        let parentDir: String
        let isTestFile: Bool
        let additions: Int
        let deletions: Int
    }

    /// The states that need a network, for pictures and UI tests.
    public enum Showcase: Sendable {
        case loading
        case offline
    }

    /// With something to show, the refresh waits until the sheet has come up, so that it moves smoothly.
    private static let refreshDelay: Duration = .milliseconds(220)

    @Bindable private var store: AntigravitySessionStore
    private let showcase: Showcase?
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The computer was asked while it was there, and the answer is in the store.
    @State private var hasAsked = false
    @State private var isRetrying = false
    @State private var selectedTab: FilterTab = .all
    @State private var navigationPath: [DrilldownRoute] = []

    public init(store: AntigravitySessionStore, showcase: Showcase? = nil) {
        self.store = store
        self.showcase = showcase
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
                    isTestFile: Self.isTestFileName(split.fileName),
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
                isTestFile: Self.isTestFileName(split.fileName),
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
        if parent.isEmpty || parent == "." {
            return (fileName, "")
        }
        return (fileName, parent.hasSuffix("/") ? parent : "\(parent)/")
    }

    private static func isTestFileName(_ fileName: String) -> Bool {
        let lower = fileName.lowercased()
        let stem = (lower as NSString).deletingPathExtension
        return stem.hasSuffix("_test")
            || stem.hasSuffix(".test")
            || stem.hasSuffix(".spec")
            || stem.hasSuffix("_spec")
            || stem.hasSuffix("test")
            || stem.hasSuffix("tests")
            || stem.hasPrefix("test_")
    }

    private var totalAdditions: Int {
        let sum = changedFiles.reduce(0) { $0 + $1.additions }
        return sum > 0 ? sum : max(0, store.conversationOverview.reviewAdditions)
    }

    private var totalDeletions: Int {
        let sum = changedFiles.reduce(0) { $0 + $1.deletions }
        return sum > 0 ? sum : max(0, store.conversationOverview.reviewDeletions)
    }

    private var allVisibleArtifacts: [ArtifactSnapshot] {
        let primary = store.activeArtifacts.filter(\.isUserVisibleArtifact)
        if !primary.isEmpty { return primary }
        return store.conversationOverview.artifacts.filter(\.isUserVisibleArtifact)
    }

    private var documentArtifacts: [ArtifactSnapshot] {
        allVisibleArtifacts.filter { $0.kind != .imageAsset && $0.kind != .videoAsset }
    }

    private var mediaArtifacts: [ArtifactSnapshot] {
        allVisibleArtifacts.filter { $0.kind == .imageAsset || $0.kind == .videoAsset }
    }

    private var linkedPullRequests: [GitHubPullRequestInfo] {
        store.conversationOverview.pullRequests.map { store.resolvedPullRequest($0) }
    }

    private var totalItemCount: Int {
        documentArtifacts.count + changedFiles.count + mediaArtifacts.count + linkedPullRequests.count
    }

    private var hasAnyOverviewContent: Bool {
        totalItemCount > 0
    }

    private var nonEmptyCategoryCount: Int {
        var count = 0
        if !documentArtifacts.isEmpty || !linkedPullRequests.isEmpty { count += 1 }
        if !changedFiles.isEmpty { count += 1 }
        if !mediaArtifacts.isEmpty { count += 1 }
        return count
    }

    private var availableFilterTabs: [FilterTab] {
        guard nonEmptyCategoryCount >= 2 else { return [] }
        var tabs: [FilterTab] = [.all]
        if !documentArtifacts.isEmpty || !linkedPullRequests.isEmpty { tabs.append(.docs) }
        if !changedFiles.isEmpty { tabs.append(.code) }
        if !mediaArtifacts.isEmpty { tabs.append(.media) }
        return tabs
    }

    private var effectiveSelectedTab: FilterTab {
        guard !availableFilterTabs.isEmpty else { return .all }
        return availableFilterTabs.contains(selectedTab) ? selectedTab : .all
    }

    // MARK: - State

    private var canAsk: Bool {
        !store.isVerificationMode && (store.hasPairedBackend || store.isLiveBackendConnected)
    }

    private var isOffline: Bool {
        showcase == .offline || store.isOpenConversationOffline
    }

    /// Only a load that someone waits for: the first one with nothing to show, or the one after Retry.
    private var isLoading: Bool {
        showcase == .loading || isRetrying || (canAsk && !hasAsked && !hasAnyOverviewContent && !isOffline)
    }

    private var listState: SheetListState {
        .of(
            hasRows: hasAnyOverviewContent,
            isLoading: isLoading,
            isOffline: isOffline,
            failure: store.artifactsSheetFailure(hasRows: hasAnyOverviewContent),
            what: lang.t("load artifacts", "加载产物"),
            computer: store.openConversationComputerName(lang),
            language: lang,
            isPhoneOffline: store.hasPairedBackend && !store.isDeviceNetworkReachable
        )
    }

    private func refresh() async {
        guard canAsk, !isRetrying else { return }
        if hasAnyOverviewContent {
            do {
                try await Task.sleep(for: Self.refreshDelay)
            } catch {
                return // Closed again.
            }
        }
        if !isOffline { hasAsked = false }
        await store.refreshConversationOverview()
        if !Task.isCancelled { hasAsked = true }
    }

    private func retry() {
        guard !isRetrying else { return }
        isRetrying = true
        Task {
            if store.isOpenConversationOffline { await store.reconnectNow() }
            await store.refreshConversationOverview()
            hasAsked = true
            isRetrying = false
        }
    }

    // MARK: - Sheet

    public var body: some View {
        PocketIonSheetStack(path: $navigationPath) {
            sheet
        } destination: { route in
            switch route {
            case .artifact(let path):
                RichArtifactViewerSheet(
                    store: store,
                    artifactPath: path,
                    isEmbeddedInNavigationStack: true
                )
            case .planReview(let path):
                ImplementationPlanReviewViewController(
                    store: store,
                    artifactPathOverride: path,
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
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet_conversation_overview")
        // Again when the computer comes back while the sheet is open.
        .task(id: isOffline) { await refresh() }
    }

    private var sheet: some View {
        let listState = listState
        return PocketIonModalSheet(
            .list,
            header: .title(lang.t("Artifacts", "产物")),
            state: PocketIonSheetState(
                listState.body,
                empty: (
                    lang.t("No artifacts yet", "暂无产物"),
                    lang.t("Plans, files and recordings show up here.", "计划、文件和录屏会出现在这里。")
                ),
                retry: retry
            ),
            skeleton: .init(lang.t("artifacts", "产物"), tabs: true, sectionTitle: true),
            lastRow: PocketIonSheetLastRow(listState.lastRow, retry: retry),
            identifiers: .init(
                close: "btn-close-overview",
                empty: "overview-empty-state",
                failed: "artifacts-failed"
            ),
            onClose: { store.presentedSheet = nil }
        ) {
            if !availableFilterTabs.isEmpty {
                segmentedFilterStrip
            }
            if !documentArtifacts.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .docs) {
                documentsSection
            }
            if !changedFiles.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .code) {
                codeChangesSection
            }
            if !mediaArtifacts.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .media) {
                mediaSection
            }
            if !linkedPullRequests.isEmpty && (effectiveSelectedTab == .all || effectiveSelectedTab == .docs) {
                pullRequestsSection
            }
        }
    }

    // MARK: - Tabs

    /// The strip is lower than a finger needs, so each tab reaches a little over its edge.
    private enum Tabs {
        static let strip: CGFloat = 36
        static let pill: CGFloat = 30
        static let inset: CGFloat = 3
    }

    private var segmentedFilterStrip: some View {
        HStack(spacing: PocketIonSpacing.s2) {
            ForEach(availableFilterTabs) { tab in
                let isSelected = effectiveSelectedTab == tab
                Button {
                    guard selectedTab != tab else { return }
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                        selectedTab = tab
                    }
                } label: {
                    Text(tabLabel(for: tab))
                        .pocketIonFont(isSelected ? .footnoteSemibold : .footnote, maxPointSize: 16)
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .frame(maxWidth: .infinity)
                        .frame(height: Tabs.pill)
                        .padding(.horizontal, PocketIonSpacing.s6)
                        .background {
                            if isSelected {
                                Capsule()
                                    .fill(
                                        colorScheme == .dark
                                            ? AntigravityTheme.glassButtonFill
                                            : AntigravityTheme.surfaceCard
                                    )
                                    .overlay(
                                        Capsule()
                                            .strokeBorder(AntigravityTheme.glassControlBorder, lineWidth: 1)
                                    )
                            }
                        }
                        .frame(height: PocketIonMetrics.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
                .accessibilityIdentifier("artifacts-filter-\(tab.rawValue)")
            }
        }
        .padding(.horizontal, Tabs.inset)
        .frame(height: Tabs.strip)
        .background(AntigravityTheme.surfaceSegmentedTrack, in: Capsule())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("artifacts-filter-strip")
    }

    private func tabLabel(for tab: FilterTab) -> String {
        switch tab {
        case .all:
            return lang.t("All \(totalItemCount)", "全部 \(totalItemCount)")
        case .docs:
            let count = documentArtifacts.count + linkedPullRequests.count
            return lang.t("Docs \(count)", "文档 \(count)")
        case .code:
            return lang.t("Code \(changedFiles.count)", "代码 \(changedFiles.count)")
        case .media:
            return lang.t("Media \(mediaArtifacts.count)", "媒体 \(mediaArtifacts.count)")
        }
    }

    // MARK: - Documents

    private var documentsSection: some View {
        PocketIonSheetSection(lang.t("Documents", "文档")) {
            ForEach(documentArtifacts) { artifact in
                Button {
                    AntigravityHaptics.selection()
                    store.selectedArtifactPath = artifact.artifactPath
                    if artifact.kind == .implementationPlan && artifact.requestFeedback {
                        navigationPath.append(.planReview(path: artifact.artifactPath))
                    } else {
                        navigationPath.append(.artifact(path: artifact.artifactPath))
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(
                            systemName: artifactIconName(for: artifact.kind),
                            slot: artifactAccentSlot(for: artifact)
                        ),
                        title: artifact.title,
                        subtitle: documentSubtitle(for: artifact),
                        showsChevron: true
                    ) {
                        if artifact.requestFeedback { reviewPill }
                    }
                }
                .buttonStyle(.pocketIonRow)
            }
        }
    }

    private var reviewPill: some View {
        Text(lang.t("Review", "审阅"))
            .pocketIonFont(.caption2Bold, maxPointSize: 14)
            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
            .padding(.horizontal, PocketIonSpacing.s8)
            .frame(height: 22)
            .background(PocketIonAccentSlot.amber.swatchColor.opacity(0.16), in: Capsule())
    }

    // MARK: - Code changes

    private var codeChangesSection: some View {
        let title = changedFiles.count == 1
            ? lang.t("Code changes · 1 file", "代码变更 · 1 个文件")
            : lang.t("Code changes · \(changedFiles.count) files", "代码变更 · \(changedFiles.count) 个文件")
        let hasLineCounts = totalAdditions > 0 || totalDeletions > 0

        return PocketIonSheetSection(title) {
            if hasLineCounts {
                PocketIonDiffRatioBar(additions: totalAdditions, deletions: totalDeletions)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s10)
                    .padding(.bottom, PocketIonSpacing.s6)
            }

            ForEach(changedFiles) { file in
                Button {
                    AntigravityHaptics.selection()
                    navigationPath.append(.fileDiff(filePath: file.filePath))
                } label: {
                    fileRow(file, hasLine: file.id != changedFiles.first?.id)
                }
                .buttonStyle(.pocketIonRow)
            }

            reviewAllRow
        } trailing: {
            if hasLineCounts {
                lineCounts(added: totalAdditions, deleted: totalDeletions, showsZero: true)
                    .pocketIonFont(.mono, maxPointSize: 15)
            }
        }
    }

    private func fileRow(_ file: ChangedFileEntry, hasLine: Bool) -> some View {
        HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
            PocketIonFileIconCapsule(path: file.filePath)

            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: PocketIonSpacing.s4))
                : AnyLayout(HStackLayout(spacing: PocketIonSpacing.rowTextToTrailingGap))
            layout {
                fileTexts(file)
                    .frame(maxWidth: .infinity, alignment: .leading)
                lineCounts(added: file.additions, deleted: file.deletions, showsZero: false)
                    .pocketIonFont(.mono)
                    .fontWeight(.medium)
            }

            chevron(AntigravityTheme.inkMuted)
        }
        .pocketIonSheetRow(hasLine: hasLine)
    }

    private func fileTexts(_ file: ChangedFileEntry) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            HStack(spacing: PocketIonSpacing.s6) {
                Text(file.fileName)
                    .pocketIonFont(.monoRegular)
                    .fontWeight(.medium)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                    .truncationMode(.middle)

                if file.isTestFile {
                    Text(lang.t("test", "测试"))
                        .pocketIonFont(.caption2, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, PocketIonSpacing.s6)
                        .frame(height: 18)
                        .background(AntigravityTheme.surfaceWell, in: Capsule())
                }
            }

            if !file.parentDir.isEmpty {
                Text(file.parentDir)
                    .pocketIonFont(.monoSmall)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                    .truncationMode(.head)
            }
        }
    }

    @ViewBuilder
    private func lineCounts(added: Int, deleted: Int, showsZero: Bool) -> some View {
        if added > 0 || deleted > 0 {
            HStack(spacing: PocketIonSpacing.s4) {
                if added > 0 || showsZero {
                    Text("+\(added)").foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                }
                if deleted > 0 || showsZero {
                    Text("−\(deleted)").foregroundStyle(PocketIonAccentSlot.coral.textColor)
                }
            }
        }
    }

    private var reviewAllRow: some View {
        Button {
            AntigravityHaptics.selection()
            store.presentedSheet = nil
            store.activeRoute = .turnDiffReview
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Text(lang.t("Review all changes", "审查全部变更"))
                    .pocketIonFont(.subheadSemibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                chevron(AntigravityTheme.inkSecondary)
            }
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("btn-overview-open-diff-review")
    }

    private func chevron(_ color: Color) -> some View {
        Image(systemName: "chevron.right")
            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
            .foregroundStyle(color)
            .accessibilityHidden(true)
    }

    // MARK: - Media

    private var mediaSection: some View {
        PocketIonSheetSection {
            ForEach(mediaArtifacts) { media in
                Button {
                    AntigravityHaptics.selection()
                    store.selectedArtifactPath = media.artifactPath
                    navigationPath.append(.artifact(path: media.artifactPath))
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: artifactIconName(for: media.kind), slot: .cyan),
                        title: media.title,
                        subtitle: documentSubtitle(for: media),
                        showsChevron: true
                    )
                }
                .buttonStyle(.pocketIonRow)
            }
        }
    }

    // MARK: - Pull requests

    private var pullRequestsSection: some View {
        PocketIonSheetSection(lang.t("Pull requests", "拉取请求")) {
            ForEach(linkedPullRequests) { pr in
                PocketIonListRow(
                    leading: .badge(systemName: "arrow.triangle.pull", slot: pullRequestSlot(for: pr.state)),
                    title: "\(pr.ownerRepo) #\(pr.number)",
                    subtitle: pr.checksSummary.isEmpty ? pr.title : "\(pr.title) · \(pr.checksSummary)"
                ) {
                    pullRequestState(pr)
                    openPullRequest(pr)
                }
            }
        }
    }

    @ViewBuilder
    private func pullRequestState(_ pr: GitHubPullRequestInfo) -> some View {
        if pr.state != .unknown {
            let slot = pullRequestSlot(for: pr.state)
            Text(pr.state.rawValue.uppercased())
                .pocketIonFont(.caption2Bold, maxPointSize: 13)
                .padding(.horizontal, PocketIonSpacing.s6)
                .frame(height: 18)
                .background(slot.softCarrierFill, in: Capsule())
                .foregroundStyle(slot.textColor)
        }
    }

    /// The picture is smaller than a finger needs. What reaches over it takes no room in the row.
    @ViewBuilder
    private func openPullRequest(_ pr: GitHubPullRequestInfo) -> some View {
        let circle: CGFloat = 30
        let touch = PocketIonMetrics.minTouchTargetPt
        if let url = URL(string: pr.url) {
            Link(destination: url) {
                Image(systemName: "arrow.up.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: circle, height: circle)
                    .background(AntigravityTheme.surfaceWell, in: Circle())
                    .frame(width: touch, height: touch)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel(
                lang.t("Open pull request #\(pr.number) on GitHub", "在 GitHub 上打开拉取请求 #\(pr.number)")
            )
            .accessibilityIdentifier("btn-overview-open-pull-request-\(pr.number)")
            .padding((circle - touch) / 2)
            .simultaneousGesture(TapGesture().onEnded {
                store.markPullRequestOpenedExternally(pr)
            })
        }
    }

    // MARK: - Metadata & Semantic Mapping Helpers

    private func documentSubtitle(for artifact: ArtifactSnapshot) -> String {
        let trimmedSummary = artifact.summary.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedSummary.isEmpty {
            return trimmedSummary
        }
        let rel = Self.relativeTimeString(from: artifact.updatedAt, lang: lang)
        if artifact.requestFeedback {
            return lang.t("Draft · updated \(rel)", "草稿 · \(rel)更新")
        }
        if artifact.kind == .implementationPlan {
            return lang.t("v\(artifact.version) · \(rel)", "v\(artifact.version) · \(rel)")
        }
        if artifact.kind == .walkthrough {
            return lang.t("Ready · \(rel)", "已就绪 · \(rel)")
        }
        return FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath)
    }

    private static func relativeTimeString(from date: Date, lang: AppLanguage) -> String {
        let seconds = max(0, Int(Date().timeIntervalSince(date)))
        if seconds < 60 { return lang.t("just now", "刚刚") }
        let minutes = seconds / 60
        if minutes < 60 { return lang.t("\(minutes)m ago", "\(minutes) 分钟前") }
        let hours = minutes / 60
        if hours < 24 { return lang.t("\(hours)h ago", "\(hours) 小时前") }
        let days = hours / 24
        return lang.t("\(days)d ago", "\(days) 天前")
    }

    private func artifactIconName(for kind: ArtifactKind) -> String {
        switch kind {
        case .implementationPlan: return "doc.text.fill"
        case .walkthrough: return "doc.richtext.fill"
        case .taskList: return "checklist"
        case .generativeUIHTML: return "sparkles.rectangle.stack.fill"
        case .urlBookmark: return "globe"
        case .pdfDocument: return "doc.text.fill"
        case .jupyterNotebook: return "chevron.left.forwardslash.chevron.right"
        case .imageAsset: return "photo.fill"
        case .videoAsset: return "play.rectangle.fill"
        case .unsupportedAsset: return "doc.fill"
        }
    }

    private func artifactAccentSlot(for artifact: ArtifactSnapshot) -> PocketIonAccentSlot {
        if artifact.requestFeedback { return .amber }
        switch artifact.kind {
        case .implementationPlan:
            return .violet
        case .walkthrough:
            return .emerald
        case .taskList, .generativeUIHTML, .jupyterNotebook:
            return .cyan
        case .urlBookmark, .pdfDocument:
            return .ionBlue
        case .imageAsset, .videoAsset:
            return .violet
        case .unsupportedAsset:
            return .neutral
        }
    }

    private func pullRequestSlot(for state: GitHubPullRequestInfo.PRState) -> PocketIonAccentSlot {
        switch state {
        case .open: return .emerald
        case .merged: return .violet
        case .closed: return .coral
        case .draft, .unknown: return .neutral
        }
    }
}
