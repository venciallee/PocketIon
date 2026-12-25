import SwiftUI
import AntigravityData

/// Native iOS Artifacts sheet (Boards `103_iOS_Artifacts` & `104_iOS_Artifacts_瓷白`):
/// - Floating iOS 26 Liquid Glass partial-detent sheet (`.presentationBackground` omitted on partial detents)
/// - `22pt` Bold `Artifacts` header + `"<conversation> · N items"` subtitle + `38pt` glass `Done` pill
/// - 4-segment filter pill bar (`All N`, `Docs N`, `Code N`, `Media N`)
/// - Solid `r=20pt` grouped cards (`#131416` dark / `#FFFFFF` light) with `62pt` Board 005 inset dividers:
///   - `Documents`: `34×28pt` 7-slot tinted glass capsule badges + Amber `Review` pill when `requestFeedback`
///   - `Code changes · N files`: 4pt proportional emerald/coral bar + MIT Material Icon Theme file capsules
///     + `test` badge + centered `Review all changes >` footer
///   - `Media`: `52×36pt r=9pt` preview thumbnail well + title/subtitle
///   - `Pull requests` (preserved when linked GitHub PRs exist)
/// - In-sheet `NavigationStack` drill-down for artifacts, plan review, and single-file diff.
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

    @Bindable private var store: AntigravitySessionStore
    private let isPresentedAsNativeSheet: Bool
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The card whose Retry runs.
    @State private var retriedContent: PageContent? = nil
    /// The cached list can be partial, so its size is shown only once the live refresh has finished.
    @State private var hasSettledItemCount = false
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

    private var conversationSubtitle: String {
        let title = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let countText = totalItemCount == 1
            ? lang.t("1 item", "1 项")
            : lang.t("\(totalItemCount) items", "\(totalItemCount) 项")
        let showsCount = totalItemCount > 0 && (hasSettledItemCount || store.isVerificationMode)
        if title.isEmpty {
            return showsCount ? countText : ""
        }
        return showsCount ? "\(title) · \(countText)" : title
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
        }
        .accessibilityIdentifier("sheet_conversation_overview")
        // Without a computer to ask the read ends at once and says nothing: it runs again when there is one.
        .task(id: store.canAskConversationComputer) {
            defer { hasSettledItemCount = true }
            guard !store.isVerificationMode,
                  store.hasPairedBackend || store.isLiveBackendConnected else { return }
            if hasAnyOverviewContent {
                // Only defer live refresh briefly when cached artifacts are already visible so the
                // sheet spring finishes cleanly; when empty, begin fetching immediately (0ms delay).
                try? await Task.sleep(for: .milliseconds(220))
            }
            guard !Task.isCancelled else { return }
            await store.refreshConversationOverview()
        }
    }

    private var computer: String { store.conversationComputerName(lang) }

    private var pageContent: PageContent {
        store.artifactsPageContent(hasContent: hasAnyOverviewContent).orStays(retriedContent)
    }

    private func retryLoad() {
        let content = pageContent
        retriedContent = content == .bars || content == .content ? nil : content
        Task {
            await store.reachConversationComputer()
            await store.refreshConversationOverview()
            retriedContent = nil
        }
    }

    /// No artifacts to show: why, or what comes here.
    @ViewBuilder
    private func stateCard(_ content: PageContent) -> some View {
        switch content {
        case .refused:
            failedCard(PocketIonWords.refusedAccess(computer, lang), PocketIonWords.signInThere(lang))
        case .offline:
            failedCard(PocketIonWords.isOffline(computer, lang), nil)
        case .failed:
            failedCard(
                PocketIonWords.couldnt(lang.t("load artifacts", "加载产物"), lang),
                store.artifactsLoadFailure?.reason(computer, lang) ?? PocketIonWords.didntAnswer(computer, lang)
            )
        case .empty:
            PocketIonStateCard(
                title: lang.t("No artifacts yet", "暂无产物"),
                message: lang.t("Plans, files and recordings show up here.", "计划、文件和录屏会出现在这里。"),
                place: .sheet
            )
            .accessibilityIdentifier("overview-empty-state")
        case .content, .noMatches, .bars:
            EmptyView()
        }
    }

    private func failedCard(_ title: String, _ message: String?) -> some View {
        PocketIonStateCard(
            title: title,
            message: message,
            actionTitle: store.artifactsLoadFailure?.kind == .unsupported ? nil : PocketIonWords.retry(lang),
            place: .sheet,
            isWorking: retriedContent != nil,
            actionIdentifier: "btn-overview-retry",
            onAction: retryLoad
        )
        .accessibilityIdentifier("overview-load-failed")
    }

    private var rootSheetContent: some View {
        VStack(spacing: 0) {
            sheetHeader

            if !availableFilterTabs.isEmpty {
                segmentedFilterStrip
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.bottom, PocketIonSpacing.s12)
            }

            let content = pageContent
            PocketIonLoadingContent(
                isLoading: content == .bars,
                atOnce: true,
                says: PocketIonWords.connectingTo(computer, lang),
                wayOut: (PocketIonWords.retry(lang), retryLoad)
            ) {
                PocketIonSkeletonListCard(
                    label: lang.t("artifacts", "产物"),
                    lines: 2,
                    hasLead: true,
                    cornerRadius: 20
                )
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.top, PocketIonSpacing.s2)
            } content: {
                if hasAnyOverviewContent {
                    artifactsList
                } else {
                    stateCard(content)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
    }

    private var artifactsList: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                if store.artifactsLoadFailure != nil {
                    LoadFailedLine(
                        text: PocketIonWords.couldnt(lang.t("load artifacts", "加载产物"), lang),
                        retryIdentifier: "btn-overview-retry",
                        onRetry: retryLoad
                    )
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("overview-load-failed")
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
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.top, PocketIonSpacing.s2)
            .padding(.bottom, PocketIonSpacing.s24)
        }
        .antigravitySoftVerticalScrollEdges()
    }

    // MARK: - 1. Sheet Header & Segmented Filter (Boards 103 & 104)

    private var sheetHeader: some View {
        HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(lang.t("Artifacts", "产物"))
                    .pocketIonFont(.title2, maxPointSize: 26)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .accessibilityAddTraits(.isHeader)

                if !conversationSubtitle.isEmpty {
                    Text(conversationSubtitle)
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            AntigravityGlassCapsuleButton(
                title: lang.t("Done", "完成"),
                height: PocketIonMetrics.GlassControl.donePillHeight,
                accessibilityIdentifier: "btn-close-overview"
            ) {
                AntigravityHaptics.selection()
                store.presentedSheet = nil
                dismiss()
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, isPresentedAsNativeSheet ? PocketIonSpacing.s16 : PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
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
                        .frame(height: 30)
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
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
                .accessibilityIdentifier("artifacts-filter-\(tab.rawValue)")
            }
        }
        .padding(3)
        .background(AntigravityTheme.surfaceSegmentedTrack, in: Capsule())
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

    // MARK: - 3. Documents Section (Boards 103 & 104)

    private var documentsSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            PocketIonSectionEyebrow(lang.t("Documents", "文档"))

            PocketIonGroupedCard(cornerRadius: 20) {
                ForEach(Array(documentArtifacts.enumerated()), id: \.element.id) { index, artifact in
                    Button {
                        AntigravityHaptics.selection()
                        store.selectedArtifactPath = artifact.artifactPath
                        if artifact.kind == .implementationPlan && artifact.requestFeedback {
                            navigationPath.append(.planReview(path: artifact.artifactPath))
                        } else {
                            navigationPath.append(.artifact(path: artifact.artifactPath))
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                            AntigravityIconBadge(
                                systemName: artifactIconName(for: artifact.kind),
                                slot: artifactAccentSlot(for: artifact)
                            )

                            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                Text(artifact.title)
                                    .pocketIonFont(.subheadSemibold, maxPointSize: 19)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)

                                Text(documentSubtitle(for: artifact))
                                    .pocketIonFont(.footnote, maxPointSize: 15)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)

                            if artifact.requestFeedback {
                                Text(lang.t("Review", "审阅"))
                                    .pocketIonFont(.caption2Bold, maxPointSize: 14)
                                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                                    .padding(.horizontal, PocketIonSpacing.s8)
                                    .frame(height: 22)
                                    .background(
                                        PocketIonAccentSlot.amber.swatchColor.opacity(0.16),
                                        in: Capsule()
                                    )
                            }

                            Image(systemName: "chevron.right")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .accessibilityHidden(true)
                        }
                        .padding(.leading, PocketIonSpacing.rowLeadingInset)
                        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                        .frame(minHeight: 56)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if index < documentArtifacts.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
        }
    }

    // MARK: - 4. Code Changes Section (Boards 103 & 104)

    private var codeChangesSection: some View {
        let countLabel = changedFiles.count == 1
            ? lang.t("Code changes · 1 file", "代码变更 · 1 个文件")
            : lang.t("Code changes · \(changedFiles.count) files", "代码变更 · \(changedFiles.count) 个文件")

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            PocketIonSectionEyebrow(countLabel) {
                if totalAdditions > 0 || totalDeletions > 0 {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text("+\(totalAdditions)")
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                        Text("−\(totalDeletions)")
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    }
                    .pocketIonFont(.mono, maxPointSize: 15)
                }
            }

            LazyVStack(alignment: .leading, spacing: 0) {
                if totalAdditions > 0 || totalDeletions > 0 {
                    PocketIonDiffRatioBar(additions: totalAdditions, deletions: totalDeletions)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.top, PocketIonSpacing.s10)
                        .padding(.bottom, PocketIonSpacing.s6)
                }

                ForEach(Array(changedFiles.enumerated()), id: \.element.id) { index, file in
                    Button {
                        AntigravityHaptics.selection()
                        navigationPath.append(.fileDiff(filePath: file.filePath))
                    } label: {
                        HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                            PocketIonFileIconCapsule(path: file.filePath)

                            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                HStack(spacing: PocketIonSpacing.s6) {
                                    Text(file.fileName)
                                        .font(.system(size: 13.5, weight: .medium, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .truncationMode(.middle)

                                    if file.isTestFile {
                                        Text(lang.t("test", "测试"))
                                            .font(.system(size: 11, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .padding(.horizontal, PocketIonSpacing.s6)
                                            .frame(height: 18)
                                            .background(AntigravityTheme.surfaceWell, in: Capsule())
                                    }
                                }

                                if !file.parentDir.isEmpty {
                                    Text(file.parentDir)
                                        .font(.system(size: 11.5, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkMuted)
                                        .lineLimit(1)
                                        .truncationMode(.head)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)

                            if file.additions > 0 || file.deletions > 0 {
                                HStack(spacing: PocketIonSpacing.s4) {
                                    if file.additions > 0 {
                                        Text("+\(file.additions)")
                                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                    }
                                    if file.deletions > 0 {
                                        Text("−\(file.deletions)")
                                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                    }
                                }
                                .font(.system(size: 12.5, weight: .medium, design: .monospaced))
                            }

                            Image(systemName: "chevron.right")
                                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .accessibilityHidden(true)
                        }
                        .padding(.leading, PocketIonSpacing.rowLeadingInset)
                        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                        .frame(minHeight: 52)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if index < changedFiles.count - 1 {
                        PocketIonInsetDivider()
                    }
                }

                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)

                Button {
                    AntigravityHaptics.selection()
                    store.presentedSheet = nil
                    store.activeRoute = .turnDiffReview
                } label: {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Text(lang.t("Review all changes", "审查全部变更"))
                            .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Image(systemName: "chevron.right")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: 46)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-overview-open-diff-review")
            }
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
        }
    }

    // MARK: - 5. Media Section (Boards 103 & 104)

    private var mediaSection: some View {
        PocketIonGroupedCard(cornerRadius: 20) {
            ForEach(Array(mediaArtifacts.enumerated()), id: \.element.id) { index, media in
                Button {
                    AntigravityHaptics.selection()
                    store.selectedArtifactPath = media.artifactPath
                    navigationPath.append(.artifact(path: media.artifactPath))
                } label: {
                    HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                        mediaThumbnailWell(for: media.kind)

                        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                            Text(media.title)
                                .pocketIonFont(.subheadSemibold, maxPointSize: 19)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)

                            Text(documentSubtitle(for: media))
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)

                        Image(systemName: "chevron.right")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .accessibilityHidden(true)
                    }
                    .padding(.leading, PocketIonSpacing.rowLeadingInset)
                    .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                    .frame(minHeight: 58)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if index < mediaArtifacts.count - 1 {
                    PocketIonInsetDivider(leadingInset: 80)
                }
            }
        }
    }

    private func mediaThumbnailWell(for kind: ArtifactKind) -> some View {
        let shape = RoundedRectangle(cornerRadius: 9, style: .continuous)
        return ZStack {
            shape
                .fill(
                    LinearGradient(
                        colors: [AntigravityTheme.surfaceBubble, AntigravityTheme.surfaceWell],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
                .overlay(
                    shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
            Image(systemName: kind == .videoAsset ? "play.fill" : "photo.fill")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
        }
        .frame(width: 52, height: 36)
        .accessibilityHidden(true)
    }

    // MARK: - 6. Linked Pull Requests Section (Preserved When Real PR Data Exists)

    private var pullRequestsSection: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            PocketIonSectionEyebrow(lang.t("Pull requests", "拉取请求"))

            PocketIonGroupedCard(cornerRadius: 20) {
                ForEach(Array(linkedPullRequests.enumerated()), id: \.element.id) { index, pr in
                    let slot = pullRequestSlot(for: pr.state)
                    let detailLine = pr.checksSummary.isEmpty ? pr.title : "\(pr.title) · \(pr.checksSummary)"

                    HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                        AntigravityIconBadge(systemName: "arrow.triangle.pull", slot: slot)

                        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                            HStack(spacing: PocketIonSpacing.s6) {
                                Text("\(pr.ownerRepo) #\(pr.number)")
                                    .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)

                                if pr.state != .unknown {
                                    Text(pr.state.rawValue.uppercased())
                                        .pocketIonFont(.caption2Bold, maxPointSize: 13)
                                        .padding(.horizontal, PocketIonSpacing.s6)
                                        .frame(height: 18)
                                        .background(slot.softCarrierFill, in: Capsule())
                                        .foregroundStyle(slot.textColor)
                                }
                            }

                            Text(detailLine)
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)

                        if let url = URL(string: pr.url) {
                            Link(destination: url) {
                                Image(systemName: "arrow.up.right")
                                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .frame(width: 30, height: 30)
                                    .background(AntigravityTheme.surfaceWell, in: Circle())
                            }
                            .simultaneousGesture(TapGesture().onEnded {
                                store.markPullRequestOpenedExternally(pr)
                            })
                        }
                    }
                    .padding(.leading, PocketIonSpacing.rowLeadingInset)
                    .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                    .frame(minHeight: 56)

                    if index < linkedPullRequests.count - 1 {
                        PocketIonInsetDivider()
                    }
                }
            }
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
