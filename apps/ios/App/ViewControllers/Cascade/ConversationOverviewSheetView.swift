import SwiftUI
import AntigravityData

/// What a conversation made (`v2-ios-artifacts`): documents, changed files, recordings and pull requests, one box each,
/// with tabs above them. A tap opens one inside the same sheet, a pull request opens GitHub.
public struct ConversationOverviewSheetView: View {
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
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.openURL) private var openURL
    /// The computer was asked while it was there, and the answer is in the store.
    @State private var hasAsked = false
    @State private var isRetrying = false
    @State private var isShowingSignIn = false
    @State private var selectedTab: ArtifactTab = .all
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
        if parent.isEmpty || parent == "." {
            return (fileName, "")
        }
        return (fileName, parent.hasSuffix("/") ? parent : "\(parent)/")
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

    /// The kinds that have something, or none when there is nothing to choose between. Pull requests count as documents.
    private var tabs: [ArtifactTab] {
        let kinds: [ArtifactTab] = [.documents, .code, .media].filter { count(of: $0) > 0 }
        return kinds.count > 1 ? [.all] + kinds : []
    }

    private var tab: ArtifactTab {
        tabs.contains(selectedTab) ? selectedTab : .all
    }

    private func count(of tab: ArtifactTab) -> Int {
        switch tab {
        case .all: totalItemCount
        case .documents: documentArtifacts.count + linkedPullRequests.count
        case .code: changedFiles.count
        case .media: mediaArtifacts.count
        case .pullRequests: linkedPullRequests.count
        }
    }

    private func shows(_ kind: ArtifactTab) -> Bool {
        tab == .all || tab == kind
    }

    // MARK: - State

    private struct RefreshKey: Equatable, Sendable {
        let cascadeId: String
        let isOffline: Bool
    }

    private var isLocalDraft: Bool {
        store.activeCascadeId.isEmpty || AntigravitySessionStore.isOptimisticLocalDraftId(store.activeCascadeId)
    }

    private var canAsk: Bool {
        !store.isVerificationMode && !isLocalDraft && (store.hasPairedBackend || store.isLiveBackendConnected)
    }

    private var canPull: Bool { !store.isVerificationMode && !isLocalDraft && store.hasPairedBackend }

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
            failure: failure,
            what: lang.t("load artifacts", "加载产物"),
            computer: store.openConversationComputerName(lang),
            language: lang,
            isPhoneOffline: store.hasPairedBackend && !store.isDeviceNetworkReachable
        )
    }

    private var failure: SheetListFailure? {
        guard !isLocalDraft else { return nil }
        return store.artifactsSheetFailure(hasRows: hasAnyOverviewContent)
    }

    private var signIn: (() -> Void)? {
        store.asksForGoogleSignIn(failure) ? { isShowingSignIn = true } : nil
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
            await store.reachConversationComputer()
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
        // Again when the computer comes back, or when a new conversation upgrades from its local draft ID.
        .pageNow()
        .task(id: RefreshKey(cascadeId: store.activeCascadeId, isOffline: isOffline)) {
            hasAsked = false
            await refresh()
        }
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store, onSignedIn: retry)
    }

    private var sheet: some View {
        let listState = listState
        return PocketIonModalSheet(
            .list,
            header: .title(lang.t("Artifacts", "产物")),
            state: PocketIonSheetState(
                listState.body,
                empty: (
                    PocketIonWords.noneYet(lang.t("artifacts", "产物"), lang),
                    lang.t("Plans, files and recordings show up here.", "计划、文件和录屏会出现在这里。")
                ),
                signIn: signIn,
                retry: retry
            ),
            skeleton: .init(lang.t("artifacts", "产物"), tabs: true, sectionTitle: true),
            lastRow: PocketIonSheetLastRow(listState.lastRow, signIn: signIn, retry: retry),
            identifiers: .init(
                close: "btn-close-overview",
                empty: "overview-empty-state",
                failed: "artifacts-failed"
            ),
            onRefresh: canPull ? { await store.refreshArtifactsFromPull() } : nil,
            onClose: { store.presentedSheet = nil }
        ) {
            if !tabs.isEmpty {
                PocketIonSheetTabs(
                    tabs.map { tab in
                        .init(tab, identifier: Self.identifier(of: tab)) { showsCount in
                            tab.label(count(of: tab), showsCount: showsCount, lang)
                        }
                    },
                    selection: Binding(get: { tab }, set: { selectedTab = $0 }),
                    identifier: "artifacts-filter-strip"
                )
            }
            if !documentArtifacts.isEmpty, shows(.documents) { documentsSection }
            if !changedFiles.isEmpty, shows(.code) {
                codeChangesSection
                reviewAllButton
            }
            if !mediaArtifacts.isEmpty, shows(.media) { mediaSection }
            if !linkedPullRequests.isEmpty, shows(.documents) { pullRequestsSection }
        }
    }

    private static func identifier(of tab: ArtifactTab) -> String {
        switch tab {
        case .all: "artifacts-filter-all"
        case .documents: "artifacts-filter-docs"
        case .code: "artifacts-filter-code"
        case .media: "artifacts-filter-media"
        case .pullRequests: "artifacts-filter-prs"
        }
    }

    // MARK: - Documents and media

    private var documentsSection: some View {
        PocketIonSheetSection(lang.t("Documents", "文档")) {
            ForEach(documentArtifacts) { artifact in
                artifactRow(artifact, slot: .violet) {
                    artifact.kind == .implementationPlan && artifact.requestFeedback
                        ? .planReview(path: artifact.artifactPath)
                        : .artifact(path: artifact.artifactPath)
                }
            }
        }
    }

    private var mediaSection: some View {
        PocketIonSheetSection(lang.t("Media", "媒体")) {
            ForEach(mediaArtifacts) { media in
                artifactRow(media, slot: .cyan) { .artifact(path: media.artifactPath) }
            }
        }
    }

    private func artifactRow(
        _ artifact: ArtifactSnapshot,
        slot: PocketIonAccentSlot,
        opens: @escaping () -> DrilldownRoute
    ) -> some View {
        Button {
            store.selectedArtifactPath = artifact.artifactPath
            navigationPath.append(opens())
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: artifactIconName(for: artifact.kind), slot: slot),
                title: artifact.title,
                line: artifact.rowLine(commentCount: commentCount(of: artifact), lang),
                showsChevron: true
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("artifact-row-\(artifact.id)")
    }

    /// The store keeps the comments of one plan. With more than one there is no telling whose they are.
    private func commentCount(of artifact: ArtifactSnapshot) -> Int {
        guard artifact.kind == .implementationPlan,
              documentArtifacts.filter({ $0.kind == .implementationPlan }).count == 1
        else { return 0 }
        return store.planComments.count
    }

    // MARK: - Code changes

    private var codeChangesSection: some View {
        PocketIonSheetSection(ArtifactCodeChanges.title(changedFiles.count, lang)) {
            ForEach(changedFiles) { file in
                Button {
                    navigationPath.append(.fileDiff(filePath: file.filePath))
                } label: {
                    fileRow(file)
                }
                .buttonStyle(.pocketIonRow)
            }
        } trailing: {
            lineCounts(added: totalAdditions, deleted: totalDeletions)
                .accessibilityIdentifier("artifacts-code-totals")
        }
    }

    private func fileRow(_ file: ChangedFileEntry) -> some View {
        HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
            PocketIonFileIconCapsule(path: file.filePath)

            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: PocketIonSpacing.s4))
                : AnyLayout(HStackLayout(spacing: PocketIonSpacing.rowTextToTrailingGap))
            layout {
                fileTexts(file)
                    .frame(maxWidth: .infinity, alignment: .leading)
                lineCounts(added: file.additions, deleted: file.deletions)
            }

            Image(systemName: "chevron.right")
                .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .accessibilityHidden(true)
        }
        .pocketIonSheetRow()
    }

    private func fileTexts(_ file: ChangedFileEntry) -> some View {
        let lines = dynamicTypeSize.isAccessibilitySize ? nil : 1
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            Text(file.fileName)
                .pocketIonFont(.calloutSemibold)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(lines)
                .truncationMode(.middle)

            if !file.parentDir.isEmpty {
                Text(file.parentDir)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(lines)
                    .truncationMode(.head)
            }
        }
        .multilineTextAlignment(.leading)
    }

    @ViewBuilder
    private func lineCounts(added: Int, deleted: Int) -> some View {
        if let text = ArtifactCodeChanges.lines(additions: added, deletions: deleted) {
            HStack(spacing: PocketIonSpacing.s4) {
                if added > 0 {
                    Text(verbatim: "+\(added)").foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                }
                if deleted > 0 {
                    Text(verbatim: "−\(deleted)").foregroundStyle(PocketIonAccentSlot.coral.textColor)
                }
            }
            .pocketIonFont(.monoRegular)
            .lineLimit(1)
            .fixedSize()
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(text)
        }
    }

    private var reviewAllButton: some View {
        PocketIonSheetInkButton(
            title: lang.t("Review all changes", "审查全部变更"),
            size: .bar,
            isWide: true,
            identifier: "btn-overview-open-diff-review"
        ) {
            store.presentedSheet = nil
            store.clearTurnDiffReviewScope()
            store.activeRoute = .turnDiffReview
        }
        // It belongs to the box above it.
        .padding(.top, PocketIonSpec.Distance.underTitle - PocketIonSpec.Distance.section)
    }

    // MARK: - Pull requests

    private var pullRequestsSection: some View {
        PocketIonSheetSection(lang.t("Pull requests", "拉取请求")) {
            ForEach(linkedPullRequests) { pr in
                if let url = URL(string: pr.url) {
                    Button {
                        store.markPullRequestOpenedExternally(pr)
                        openURL(url)
                    } label: {
                        pullRequestRow(pr, opens: true)
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityLabel(pullRequestVoice(pr))
                    .accessibilityAddTraits(.isLink)
                    .accessibilityIdentifier("btn-overview-open-pull-request-\(pr.number)")
                } else {
                    pullRequestRow(pr, opens: false)
                }
            }
        }
    }

    private func pullRequestRow(_ pr: GitHubPullRequestInfo, opens: Bool) -> some View {
        PocketIonListRow(
            leading: .badge(glyph: pullRequestGlyph(for: pr.state), slot: pullRequestSlot(for: pr.state)),
            title: "\(pr.ownerRepo) #\(pr.number)",
            subtitle: pullRequestLine(pr)
        ) {
            if opens {
                Image(systemName: "arrow.up.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .accessibilityHidden(true)
            }
        }
        .state(pullRequestState(pr.state), color: pullRequestSlot(for: pr.state).textColor)
    }

    private func pullRequestLine(_ pr: GitHubPullRequestInfo) -> String {
        [pr.title, pr.checksSummary].filter { !$0.isEmpty }.joined(separator: SheetRowLine.separator)
    }

    private func pullRequestVoice(_ pr: GitHubPullRequestInfo) -> String {
        [
            lang.t("Open pull request #\(pr.number) on GitHub", "在 GitHub 上打开拉取请求 #\(pr.number)"),
            pr.ownerRepo,
            pullRequestState(pr.state),
            pullRequestLine(pr),
        ].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ", ")
    }

    private func pullRequestState(_ state: GitHubPullRequestInfo.PRState) -> String? {
        switch state {
        case .open: PocketIonWords.prOpen(lang)
        case .merged: PocketIonWords.prMerged(lang)
        case .closed: PocketIonWords.prClosed(lang)
        case .draft: PocketIonWords.draft(lang)
        case .unknown: nil
        }
    }

    // MARK: - Pictures and colours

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

    private func pullRequestGlyph(for state: GitHubPullRequestInfo.PRState) -> PocketIonGlyph {
        switch state {
        case .open, .unknown: return .prOpen
        case .merged: return .prMerged
        case .draft: return .prDraft
        case .closed: return .prClosed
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
